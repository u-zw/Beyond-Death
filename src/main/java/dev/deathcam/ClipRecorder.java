package dev.deathcam;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Clips. With Clipping switched on, the game picture is captured a few times a second while you play (normal play and
 * Second Chance), shrunk and kept as JPEGs in a rolling buffer of the last N seconds. Every time you die, in a normal
 * game or in Second Chance, that buffer is saved as a clip and "Clip saved" appears in the top right. Clips go to
 * .minecraft/deathcam-clips as MJPEG .avi files (the Clips screen in the F10 menu plays them, VLC opens them too, and
 * no external programs are run). No sound.
 *
 * Capturing uses the game's own screenshot code through reflection, so if a game update changes it, recording turns
 * itself off with a message instead of breaking the game.
 */
public final class ClipRecorder {
    private static final class Frame {
        final long ms;
        final byte[] jpg;
        final int w, h;
        Frame(long ms, byte[] jpg, int w, int h) { this.ms = ms; this.jpg = jpg; this.w = w; this.h = h; }
    }

    private static final long MAX_BYTES = 160L * 1024 * 1024;
    private static final Object LOCK = new Object();
    private static final ArrayDeque<Frame> ring = new ArrayDeque<>();
    private static long ringBytes;
    private static final java.util.concurrent.ConcurrentLinkedQueue<int[]> POOL = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static BufferedImage encImg; // reused by the single encoder thread, so no picture is allocated per frame
    private static ImageWriter encWriter;
    private static final ByteArrayOutputStream encBos = new ByteArrayOutputStream(96 * 1024);
    private static final AtomicInteger pending = new AtomicInteger();
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> { Thread t = daemon(r, "deathcam-clip-encoder"); t.setPriority(Thread.MIN_PRIORITY); return t; });
    private static final ExecutorService saver = Executors.newSingleThreadExecutor(r -> daemon(r, "deathcam-clip-saver"));

    private static boolean unavailable, prevDead;
    private static int failures;
    private static volatile long toastUntil;
    private static volatile String toastText = "Clip saved";
    private static volatile int toastColor = 0xFFFFFFFF;
    private static volatile String lastError = "none";
    private static volatile int captured, encoded;
    private static String methodUsed = "not looked up yet";
    private static Class<?>[] shotParams = new Class<?>[0];
    private static MethodHandle pixelAt;

    // reflection handles into the game's screenshot code
    private static boolean looked;
    private static java.util.function.Function<Minecraft, Object> getTarget;
    private static Method shot, pixels, width, height, close;
    private static boolean shotUsesCallback;

    private ClipRecorder() {}

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    public static void init() {
        System.setProperty("java.awt.headless", "true"); // ImageIO only; never start a window toolkit next to the game
        ClientTickEvents.END_CLIENT_TICK.register(ClipRecorder::tick);
    }

    // ---- recording -------------------------------------------------------------------------------------------

    private static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            clearRing();
            prevDead = false;
            postDeath = 0;
            deathScreenSeen = false;
            inFlight.set(0);
            return;
        }
        boolean dead = mc.player.isDeadOrDying();
        boolean secondChance = DeathCam.isSuperLife();
        if (dead && !prevDead && !secondChance) onDeath(mc); // an ordinary death (Second Chance deaths call onDeath themselves)
        prevDead = dead;

        if (!DeathCamConfig.clipping) { clearRing(); postDeath = 0; return; }
        if (unavailable) return;
        if (postDeath > 0) {
            // the clip ends a moment after the death screen appears, so it stops (pauses) right there
            if (!deathScreenSeen && mc.gui.screen() instanceof net.minecraft.client.gui.screens.DeathScreen) {
                deathScreenSeen = true;
                postDeath = Math.min(postDeath, 8);
            }
            if (--postDeath == 0) { deathScreenSeen = false; saveNow(mc); }
        }
        // If the per-frame hook never fires (the game refused the mixin), fall back to capturing once per game tick.
        long now = System.nanoTime() / 1_000_000L;
        if (now - lastFrameCall > 1500 && (canCapture(mc) || postDeath > 0)) capture(mc);
    }

    private static volatile long lastFrameCall;

    /** Watch the game while you are alive or in Second Chance, but not while dead in plain freecam or reanimate. */
    private static boolean canCapture(Minecraft mc) {
        if (mc.level == null || mc.player == null) return false;
        boolean dead = mc.player.isDeadOrDying();
        boolean secondChance = DeathCam.isSuperLife();
        boolean playing = (!dead || secondChance) && (!DeathCam.isActive() || secondChance);
        return playing && mc.gui.screen() == null && !mc.isPaused();
    }

    private static long lastFrameMs;
    private static volatile double costMs = 2.0;       // recent render-thread cost of one capture, smoothed
    private static volatile double invokeMs;
    private static final AtomicInteger inFlight = new AtomicInteger();
    private static long inFlightSince;

    /**
     * How long to wait between captures: the wanted frame rate, but never so often that capturing eats more than about a
     * third of the game's time. A heavy picture (big window) therefore records fewer frames per second instead of making the
     * game stutter; the clip is still played back at real speed.
     */
    private static double minIntervalMs() {
        double base = Math.max(1000.0 / Math.max(1, Math.min(30, DeathCamConfig.clipFps)), costMs * 3.0);
        if (gameFrameMs > 40.0) base = Math.max(base, gameFrameMs * 1.5); // the game is already struggling: capture less
        return base;
    }

    private static long lastFrameNano;
    private static volatile double gameFrameMs = 16.0; // smoothed time between rendered frames

    private static void noteFrameTime() {
        long n = System.nanoTime();
        if (lastFrameNano != 0) {
            double d = (n - lastFrameNano) / 1e6;
            if (d < 1000) gameFrameMs = gameFrameMs * 0.9 + d * 0.1;
        }
        lastFrameNano = n;
    }

    /** Called at the end of every rendered frame (from a mixin): this is where the picture is captured, at up to 60 fps. */
    public static void frame(Minecraft mc) {
        if (!DeathCamConfig.clipping || unavailable) return;
        long now = System.nanoTime() / 1_000_000L;
        lastFrameCall = now;
        noteFrameTime();
        if (now - lastFrameMs < minIntervalMs()) return;
        if (!canCapture(mc) && postDeath <= 0) return;
        lastFrameMs = now;
        capture(mc);
    }

    /** You died: the buffer becomes a saved clip. Called for every death, in a normal game and in Second Chance. */
    public static void onDeath(Minecraft mc) {
        if (!DeathCamConfig.clipping) return;
        if (unavailable) { fail("clip recording is off: " + lastError); return; }
        if (postDeath <= 0) postDeath = POST_DEATH_TICKS; // keep recording for a moment so the death itself is in the clip
    }

    private static final int POST_DEATH_TICKS = 30; // 1.5 seconds after dying
    private static volatile int postDeath;
    private static boolean deathScreenSeen;

    private static void saveNow(Minecraft mc) {
        worker.execute(() -> { // queued behind the frames still being encoded, so the last ones are in
            List<Frame> frames = snapshot();
            clearRing();
            if (frames.size() >= 2) save(mc, frames, "death");
            else fail("no frames were captured (" + status() + ")");
        });
    }

    /** What the recorder has been doing, for the Clips screen and the log. */
    public static String status() {
        return "captured " + captured + ", encoded " + encoded + ", capture method " + methodUsed + ", last error: " + lastError;
    }

    private static void fail(String why) {
        toastText = "Clip failed: " + why.split("\\(")[0].trim();
        toastColor = 0xFFFF5555;
        toastUntil = System.currentTimeMillis() + 8000;
        log("FAILED: " + why);
    }

    private static void log(String line) {
        System.err.println("[deathcam] " + line);
        try {
            Path dir = clipsDir();
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("clip-log.txt"), LocalDateTime.now() + "  " + line + "\n",
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignored) { }
    }

    /** "Clip saved" in white, top right, for a few seconds after a clip was written (red text if it failed). */
    public static void drawToast(net.minecraft.client.gui.GuiGraphicsExtractor g, Minecraft mc) {
        if (System.currentTimeMillis() > toastUntil) return;
        String text = toastText;
        g.text(mc.font, text, mc.getWindow().getGuiScaledWidth() - mc.font.width(text) - 6, 6, toastColor, true);
    }

    /**
     * Finds the game's main render target by shape, because its home moved between versions: Minecraft had
     * getMainRenderTarget() up to 26.1 and in 26.2 it lives on the GameRenderer. Looks for a no-argument method
     * returning a RenderTarget on Minecraft first, then on the GameRenderer the game holds.
     */
    private static java.util.function.Function<Minecraft, Object> findTargetGetter() throws ReflectiveOperationException {
        Method direct = noArgTarget(Minecraft.class);
        if (direct != null) return mc -> invokeQuiet(direct, mc);
        for (java.lang.reflect.Field f : Minecraft.class.getFields()) { // a public gameRenderer field
            if (!f.getType().getSimpleName().equals("GameRenderer")) continue;
            Method viaField = noArgTarget(f.getType());
            if (viaField != null) return mc -> { try { return invokeQuiet(viaField, f.get(mc)); } catch (IllegalAccessException e) { throw new IllegalStateException(e); } };
        }
        for (Method m : Minecraft.class.getMethods()) { // ...or a getter for it
            if (m.getParameterCount() != 0 || !m.getReturnType().getSimpleName().equals("GameRenderer")) continue;
            Method viaGetter = noArgTarget(m.getReturnType());
            if (viaGetter != null) return mc -> invokeQuiet(viaGetter, invokeQuiet(m, mc));
        }
        throw new NoSuchMethodException("no main render target accessor on Minecraft or GameRenderer");
    }

    private static Method noArgTarget(Class<?> c) {
        for (Method m : c.getMethods()) {
            if (m.getParameterCount() == 0 && !Modifier.isStatic(m.getModifiers()) && m.getReturnType().getSimpleName().equals("RenderTarget")) return m;
        }
        return null;
    }

    private static Object invokeQuiet(Method m, Object on) {
        try { return m.invoke(on); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private static boolean lookup() {
        if (looked) return shot != null;
        looked = true;
        try {
            getTarget = findTargetGetter();
            Class<?> sc = Class.forName("net.minecraft.client.Screenshot");
            Method best = null;
            int bestScore = Integer.MAX_VALUE;
            for (Method m : sc.getDeclaredMethods()) { // any static method that turns a render target into an image
                if (!Modifier.isStatic(m.getModifiers())) continue;
                boolean hasTarget = false, hasCb = false, other = false;
                for (Class<?> c : m.getParameterTypes()) {
                    if (c.getSimpleName().equals("RenderTarget")) hasTarget = true;
                    else if (c == Consumer.class) hasCb = true;
                    else if (c != int.class && c != boolean.class) other = true;
                }
                boolean returnsImage = m.getReturnType().getSimpleName().equals("NativeImage");
                if (!hasTarget || other || (!returnsImage && !hasCb)) continue;
                boolean hasInt = false;
                for (Class<?> c : m.getParameterTypes()) if (c == int.class) hasInt = true;
                int score = (returnsImage ? 0 : 100) + (hasInt ? 0 : 50) + m.getParameterCount(); // the int overload shrinks the picture on the GPU: a far smaller readback
                if (score < bestScore) { bestScore = score; best = m; }
            }
            if (best == null) throw new NoSuchMethodException("net.minecraft.client.Screenshot has no method taking a RenderTarget; it has " + Arrays.stream(sc.getDeclaredMethods()).filter(m -> Modifier.isStatic(m.getModifiers())).map(m -> m.getName() + Arrays.toString(Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName).toArray())).toList());
            shot = best;
            shot.setAccessible(true);
            shotParams = best.getParameterTypes();
            shotUsesCallback = !best.getReturnType().getSimpleName().equals("NativeImage");
            methodUsed = best.getName() + Arrays.toString(Arrays.stream(shotParams).map(Class::getSimpleName).toArray());

            Class<?> ni = Class.forName("com.mojang.blaze3d.platform.NativeImage");
            for (String n : new String[] {"getPixelsABGR", "getPixelsRGBA", "makePixelArray"}) {
                try { pixels = ni.getMethod(n); break; } catch (NoSuchMethodException ignored) { }
            }
            if (pixels == null) { // no whole-image reader: read pixel by pixel instead
                for (String n : new String[] {"getPixelABGR", "getPixel", "getPixelRGBA"}) {
                    try {
                        Method px = ni.getMethod(n, int.class, int.class);
                        pixelAt = MethodHandles.publicLookup().unreflect(px).asType(MethodType.methodType(int.class, Object.class, int.class, int.class));
                        break;
                    } catch (NoSuchMethodException ignored) { }
                }
            }
            if (pixels == null && pixelAt == null) throw new NoSuchMethodException("NativeImage has no way to read its pixels");
            width = ni.getMethod("getWidth");
            height = ni.getMethod("getHeight");
            close = ni.getMethod("close");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            shot = null;
            lastError = e.toString();
            log("clip recording is not supported by this game version: " + e);
        }
        return shot != null;
    }

    private static void capture(Minecraft mc) {
        try {
            if (!lookup()) { unavailable = true; return; }
            if (pending.get() >= 2) return; // the encoder is behind: skip this frame
            long nowMs = System.nanoTime() / 1_000_000L;
            if (inFlight.get() >= 3) {
                if (nowMs - inFlightSince < 2000) return; // requests are still being answered
                inFlight.set(0); // never answered: forget them rather than stop recording for good
            }
            if (inFlight.getAndIncrement() == 0) inFlightSince = nowMs;
            long t0 = System.nanoTime();
            Object target = getTarget.apply(mc);
            Consumer<Object> cb = ClipRecorder::accept;
            Object[] args = new Object[shotParams.length];
            for (int i = 0; i < args.length; i++) {
                Class<?> c = shotParams[i];
                args[i] = c.getSimpleName().equals("RenderTarget") ? target : c == Consumer.class ? cb : c == int.class ? (Object) downscale(mc) : (Object) Boolean.FALSE;
            }
            Object result = shot.invoke(null, args);
            invokeMs = (System.nanoTime() - t0) / 1e6;
            if (!shotUsesCallback) accept(result);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            inFlight.updateAndGet(v -> Math.max(0, v - 1));
            noteFailure(e);
        }
    }

    /** How many times smaller the GPU should make the picture, so the readback is about the size the clip is stored at. */
    private static int downscale(Minecraft mc) {
        try {
            int ww = mc.getWindow().getWidth(), wh = mc.getWindow().getHeight();
            int want = Math.max(1, Math.min(8, ww / Math.max(320, DeathCamConfig.clipWidth))); // never below the width asked for
            if (costMs > 12.0 && ww / (want + 1) >= 1280) want++; // capture is costing too much: one step smaller, still sharp
            for (int f = want; f > 1; f--) { // the game only accepts a factor that divides both sides exactly
                if (ww % f == 0 && wh % f == 0) return f;
            }
            return 1;
        } catch (RuntimeException e) { return 1; }
    }

    private static void noteFailure(Throwable e) {
        Throwable t = e.getCause() != null ? e.getCause() : e;
        lastError = t.toString();
        if (++failures >= 5) {
            unavailable = true;
            log("clip recording turned itself off after repeated errors: " + t);
        }
    }

    /** Copies the pixels out of the game's image and hands them to the encoder. The image is always closed here. */
    private static void accept(Object img) {
        inFlight.updateAndGet(v -> Math.max(0, v - 1));
        if (img == null) return;
        long a0 = System.nanoTime();
        try {
            int w = (Integer) width.invoke(img), h = (Integer) height.invoke(img);
            int sw = w, sh = h;
            int[] px;
            if (pixels != null) {
                px = (int[]) pixels.invoke(img); // a copy
            } else { // pixel by pixel, straight into the size the clip is stored at
                sw = Math.max(16, Math.min(w, DeathCamConfig.clipWidth));
                sh = Math.max(16, (int) ((long) h * sw / w));
                px = POOL.poll();
                if (px == null || px.length != sw * sh) px = new int[sw * sh];
                for (int y = 0; y < sh; y++) {
                    int srcY = (int) ((long) y * h / sh);
                    for (int x = 0; x < sw; x++) px[y * sw + x] = (int) pixelAt.invokeExact(img, (int) ((long) x * w / sw), srcY);
                }
            }
            long ms = System.nanoTime() / 1_000_000L;
            costMs = costMs * 0.8 + (invokeMs + (System.nanoTime() - a0) / 1e6) * 0.2;
            final int fw = sw, fh = sh;
            final int[] frame = px; // px is assigned in two branches above, so the lambda needs its own final copy
            captured++;
            pending.incrementAndGet();
            worker.execute(() -> {
                try { encode(frame, fw, fh, ms); }
                catch (Throwable t) { lastError = "encoding: " + t; }
                finally { pending.decrementAndGet(); if (frame.length <= 1920 * 1080 && POOL.size() < 3) POOL.offer(frame); }
            });
        } catch (Throwable t) {
            noteFailure(t);
        } finally {
            try { close.invoke(img); } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
    }

    /** Shrinks one frame (nearest neighbour), turns the game's ABGR into RGB and stores it as a JPEG. */
    private static void encode(int[] px, int w, int h, long ms) throws IOException {
        int dw = Math.max(16, Math.min(w, DeathCamConfig.clipWidth));
        int dh = Math.max(16, (int) ((long) h * dw / w));
        if (encImg == null || encImg.getWidth() != dw || encImg.getHeight() != dh) encImg = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_RGB);
        BufferedImage img = encImg;
        int[] out = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < dh; y++) {
            int row = (int) ((long) y * h / dh) * w;
            for (int x = 0; x < dw; x++) {
                int p = px[row + (int) ((long) x * w / dw)];
                out[y * dw + x] = ((p & 0xFF) << 16) | (p & 0xFF00) | ((p >> 16) & 0xFF);
            }
        }
        ByteArrayOutputStream bos = encBos;
        bos.reset();
        if (encWriter == null) encWriter = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriter writer = encWriter;
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(bos)) {
            ImageWriteParam prm = writer.getDefaultWriteParam();
            prm.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            prm.setCompressionQuality(0.75F);
            writer.setOutput(ios);
            writer.write(null, new IIOImage(img, null, null), prm);
        }
        Frame f = new Frame(ms, bos.toByteArray(), dw, dh);
        synchronized (LOCK) {
            ring.addLast(f);
            encoded++;
            ringBytes += f.jpg.length;
            long keepMs = DeathCamConfig.clipSeconds * 1000L;
            while (ring.size() > 1 && (f.ms - ring.peekFirst().ms > keepMs || ringBytes > MAX_BYTES)) {
                ringBytes -= ring.pollFirst().jpg.length;
            }
        }
    }

    private static List<Frame> snapshot() {
        synchronized (LOCK) { return new ArrayList<>(ring); }
    }

    private static void clearRing() {
        synchronized (LOCK) { ring.clear(); ringBytes = 0; }
    }

    // ---- saving ----------------------------------------------------------------------------------------------

    /** The folder the clips are saved in. */
    public static Path clipsDir() {
        return FabricLoader.getInstance().getGameDir().resolve("deathcam-clips");
    }

    private static void save(Minecraft mc, List<Frame> frames, String prefix) {
        // The frames were captured at uneven moments (the game lags, the encoder skips frames). Play them back at a steady
        // rate by repeating the last frame where there was a gap, so the clip runs at real speed, never in slow motion.
        long spanMs = frames.get(frames.size() - 1).ms - frames.get(0).ms;
        final int fps = spanMs <= 0 ? Math.max(1, DeathCamConfig.clipFps)
                : (int) Math.max(10, Math.min(60, Math.round((frames.size() - 1) * 1000.0 / spanMs)));
        final List<Frame> steady = new ArrayList<>();
        if (spanMs > 0) {
            double stepMs = 1000.0 / fps;
            int idx = 0;
            for (double t = frames.get(0).ms; t <= frames.get(frames.size() - 1).ms; t += stepMs) {
                while (idx + 1 < frames.size() && frames.get(idx + 1).ms <= t) idx++;
                steady.add(frames.get(idx));
            }
        } else {
            steady.addAll(frames);
        }
        saver.execute(() -> {
            try {
                Path dir = clipsDir();
                Files.createDirectories(dir);
                String base = prefix + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
                Path avi = dir.resolve(base + ".avi");
                writeAvi(avi, steady, fps);
                toastText = "Clip saved";
                toastColor = 0xFFFFFFFF;
                toastUntil = System.currentTimeMillis() + 4000;
            } catch (IOException | RuntimeException e) {
                System.err.println("[deathcam] could not save the clip: " + e);
                say(mc, "Could not save the clip: " + e.getMessage());
            }
        });
    }

    private static void say(Minecraft mc, String text) {
        mc.execute(() -> { if (mc.gui != null) mc.gui.hud.setOverlayMessage(Component.literal(text), false); });
    }

    // ---- MJPEG AVI -------------------------------------------------------------------------------------------

    private static void writeAvi(Path file, List<Frame> frames, int fps) throws IOException {
        int n = frames.size(), w = frames.get(0).w, h = frames.get(0).h, maxLen = 0;
        long moviData = 4; // the 'movi' tag
        for (Frame f : frames) {
            maxLen = Math.max(maxLen, f.jpg.length);
            moviData += 8 + pad(f.jpg.length);
        }
        long hdrlSize = 4 + (8 + 56) + (8 + (4 + (8 + 56) + (8 + 40)));
        long riffSize = 4 + (8 + hdrlSize) + (8 + moviData) + (8 + 16L * n);
        if (riffSize > 0x7FFFFFFFL) throw new IOException("clip is too large for one AVI file");

        try (OutputStream os = new BufferedOutputStream(Files.newOutputStream(file), 1 << 16)) {
            ByteBuffer b = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
            tag(b, "RIFF"); b.putInt((int) riffSize); tag(b, "AVI ");
            tag(b, "LIST"); b.putInt((int) hdrlSize); tag(b, "hdrl");
            tag(b, "avih"); b.putInt(56);
            b.putInt(1_000_000 / fps).putInt(maxLen * fps).putInt(0).putInt(0x10).putInt(n).putInt(0).putInt(1).putInt(maxLen)
                    .putInt(w).putInt(h).putInt(0).putInt(0).putInt(0).putInt(0);
            tag(b, "LIST"); b.putInt(4 + (8 + 56) + (8 + 40)); tag(b, "strl");
            tag(b, "strh"); b.putInt(56);
            tag(b, "vids"); tag(b, "MJPG");
            b.putInt(0).putShort((short) 0).putShort((short) 0).putInt(0).putInt(1).putInt(fps).putInt(0).putInt(n).putInt(maxLen)
                    .putInt(-1).putInt(0).putShort((short) 0).putShort((short) 0).putShort((short) w).putShort((short) h);
            tag(b, "strf"); b.putInt(40);
            b.putInt(40).putInt(w).putInt(h).putShort((short) 1).putShort((short) 24);
            tag(b, "MJPG");
            b.putInt(w * h * 3).putInt(0).putInt(0).putInt(0).putInt(0);
            tag(b, "LIST"); b.putInt((int) moviData); tag(b, "movi");
            os.write(b.array(), 0, b.position());

            byte[] zero = new byte[1];
            for (Frame f : frames) {
                ByteBuffer c = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
                tag(c, "00dc"); c.putInt(f.jpg.length);
                os.write(c.array());
                os.write(f.jpg);
                if ((f.jpg.length & 1) != 0) os.write(zero);
            }

            ByteBuffer idx = ByteBuffer.allocate(8 + 16 * n).order(ByteOrder.LITTLE_ENDIAN);
            tag(idx, "idx1"); idx.putInt(16 * n);
            long offset = 4;
            for (Frame f : frames) {
                tag(idx, "00dc"); idx.putInt(0x10).putInt((int) offset).putInt(f.jpg.length);
                offset += 8 + pad(f.jpg.length);
            }
            os.write(idx.array());
        }
    }

    /** Writes already-encoded JPEG frames as a clip at a steady frame rate (used by the player's Trim). */
    public static void writeRaw(Path file, List<byte[]> jpgs, int w, int h, int fps) throws IOException {
        List<Frame> list = new java.util.ArrayList<>(jpgs.size());
        for (int i = 0; i < jpgs.size(); i++) list.add(new Frame(i * 1000L / fps, jpgs.get(i), w, h));
        writeAvi(file, list, fps);
    }

    private static int pad(int len) { return (len + 1) & ~1; }

    private static void tag(ByteBuffer b, String s) {
        for (int i = 0; i < 4; i++) b.put((byte) s.charAt(i));
    }
}
