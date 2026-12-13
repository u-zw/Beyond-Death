package dev.deathcam;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;

/**
 * Plays a saved clip inside the game. The picture is drawn as a grid of coloured blocks (the GUI can draw rectangles
 * everywhere, so this works on any version), which is a preview: open the .avi file for full quality.
 * Space pauses, the arrow keys jump 5 seconds, Esc goes back.
 */
public final class ClipPlayerScreen extends Screen {
    private static final int GRID_W = 480; // the in-game picture is drawn as coloured blocks; more blocks = sharper (the file itself is always full quality)

    private final Screen parent;
    private final Path path;
    private ClipFile clip;
    private String error;
    private volatile boolean running = true;
    private volatile int wanted = 0;
    private volatile int[] grid;
    private volatile int gridW, gridH;
    private volatile int[] frame; // the decoded picture (ARGB), shown as a real texture when the game allows it
    private volatile int frameW, frameH, frameSeq;
    private int shownSeq = -1;
    private final ClipTexture texture = new ClipTexture();
    private Thread decoder;
    private boolean playing = true;
    private int barX, barY, barW;     // where the progress bar was drawn this frame, for clicking and dragging on it
    private boolean scrubbing, resumeAfterScrub;
    private double base;           // seconds into the clip when playback last (re)started
    private long startNano = System.nanoTime();
    private double speed = 1.0;   // playback speed: 1x, 0.5x or 0.25x (slow motion)
    private Button playButton, deleteButton;
    private boolean shareOpen, trimOpen;
    private int trimStart, trimEnd = -1;
    private final java.util.List<Button> shareRow = new java.util.ArrayList<>(), trimRow = new java.util.ArrayList<>();
    private volatile boolean trimBusy;
    private volatile String status = "";
    private volatile long statusUntil;

    public ClipPlayerScreen(Screen parent, Path path) {
        super(Component.literal("Clip"));
        this.parent = parent;
        this.path = path;
    }

    @Override
    protected void init() {
        if (clip == null && error == null) {
            try {
                running = true; // the decoder was stopped when this screen was last left
                clip = ClipFile.open(path);
                decoder = new Thread(this::decodeLoop, "deathcam-clip-player");
                decoder.setDaemon(true);
                decoder.start();
            } catch (IOException | RuntimeException e) {
                error = "Could not open this clip: " + e.getMessage();
            }
        }
        int cx = this.width / 2, y = this.height - 28;
        this.addRenderableWidget(Button.builder(Component.literal("-5 s"), b -> seek(-5)).bounds(cx - 155, y, 50, 20).build());
        playButton = Button.builder(Component.literal(playing ? "Pause" : "Play"), b -> togglePlay()).bounds(cx - 102, y, 60, 20).build();
        this.addRenderableWidget(playButton);
        this.addRenderableWidget(Button.builder(Component.literal("+5 s"), b -> seek(5)).bounds(cx - 38, y, 50, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(cx + 20, y, 60, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(speedLabel()), b -> { // 1x -> 0.5x -> 0.25x -> 1x
            double at = elapsed();
            speed = speed == 1.0 ? 0.5 : speed == 0.5 ? 0.25 : 1.0;
            base = at;
            startNano = System.nanoTime();
            b.setMessage(Component.literal(speedLabel()));
        }).bounds(cx + 84, y, 52, 20).build());

        // the toolbar along the top: Delete, Share (which opens Save to files and Copy to clipboard)
        deleteButton = Button.builder(Component.literal("Delete"), b -> deleteClicked()).bounds(6, 4, 58, 20).build();
        this.addRenderableWidget(deleteButton);
        this.addRenderableWidget(Button.builder(Component.literal("Rename"), b -> renameClicked()).bounds(68, 4, 58, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Share"), b -> { shareOpen = !shareOpen; if (shareOpen) trimOpen = false; updateRows(); })
                .bounds(130, 4, 58, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Trim"), b -> { trimOpen = !trimOpen; if (trimOpen) shareOpen = false; updateRows(); })
                .bounds(192, 4, 50, 20).build());

        // second row (only one panel open at a time)
        shareRow.clear();
        trimRow.clear();
        shareRow.add(Button.builder(Component.literal("Save to files"), b -> saveToFiles()).bounds(6, 32, 92, 20).build());
        shareRow.add(Button.builder(Component.literal("Copy path"), b -> copyToClipboard()).bounds(102, 32, 116, 20).build());
        trimRow.add(Button.builder(Component.literal("Set start"), b -> { if (clip != null) trimStart = Math.min(wanted, trimEndOr()); }).bounds(6, 32, 60, 20).build());
        trimRow.add(Button.builder(Component.literal("Set end"), b -> { if (clip != null) trimEnd = Math.max(wanted, trimStart); }).bounds(70, 32, 60, 20).build());
        trimRow.add(Button.builder(Component.literal("Reset"), b -> { trimStart = 0; trimEnd = clip == null ? -1 : clip.frames - 1; }).bounds(134, 32, 50, 20).build());
        trimRow.add(Button.builder(Component.literal("Save trimmed copy"), b -> saveTrimmed()).bounds(188, 32, 116, 20).build());
        for (Button b : shareRow) this.addRenderableWidget(b);
        for (Button b : trimRow) this.addRenderableWidget(b);
        updateRows();
    }

    private void updateRows() {
        for (Button b : shareRow) b.visible = shareOpen;
        for (Button b : trimRow) b.visible = trimOpen;
    }

    private String speedLabel() { return speed == 1.0 ? "1x" : speed == 0.5 ? "0.5x" : "0.25x"; }

    private int trimEndOr() { return trimEnd < 0 && clip != null ? clip.frames - 1 : trimEnd; }

    /** Cuts the chosen part into a new file next to the original, copying the stored frames as they are (no quality loss). */
    private void saveTrimmed() {
        if (clip == null || trimBusy) return;
        final int from = trimStart, to = trimEndOr();
        if (to <= from) { say("Pick a start before the end first."); return; }
        trimBusy = true;
        Thread t = new Thread(() -> {
            try (ClipFile c = ClipFile.open(path)) { // its own handle: the player's one is closed when you leave this screen
                java.util.List<byte[]> jpgs = new java.util.ArrayList<>();
                for (int i = from; i <= to; i++) jpgs.add(c.raw(i));
                String base = path.getFileName().toString().replaceAll("(?i)\\.avi$", "");
                Path out = path.resolveSibling(base + "-trim.avi");
                for (int n = 2; java.nio.file.Files.exists(out); n++) out = path.resolveSibling(base + "-trim" + n + ".avi");
                ClipRecorder.writeRaw(out, jpgs, c.width, c.height, c.fps);
                say("Saved " + out.getFileName());
            } catch (IOException | RuntimeException e) {
                say("Could not trim: " + e.getMessage());
            } finally {
                trimBusy = false;
            }
        }, "deathcam-clip-trim");
        t.setDaemon(true);
        t.start();
    }

    private void say(String text) {
        status = text;
        statusUntil = System.currentTimeMillis() + 5000;
    }

    /** Asks "are you sure" first; confirming deletes the clip and goes back to the list. */
    private void renameClicked() {
        Minecraft.getInstance().gui.setScreen(new ClipRenameScreen(this, parent, path, this::stop));
    }

    private void deleteClicked() {
        String file = path.getFileName().toString();
        Minecraft.getInstance().gui.setScreen(new ClipDeleteScreen(this, file.substring(0, file.length() - 4), () -> {
            stop(); // close the file first: Windows will not delete a file that is still open
            try {
                Files.deleteIfExists(path);
                Files.deleteIfExists(path.resolveSibling(file.substring(0, file.length() - 4) + ".mp4"));
            } catch (IOException ignored) { }
            Minecraft.getInstance().gui.setScreen(parent);
        }));
    }

    /** Opens the system's "save as" dialog on its own thread (it blocks until you pick a place) and copies the clip there. */
    private void saveToFiles() {
        say("Choose where to save...");
        Thread t = new Thread(() -> {
            String chosen = null;
            try {
                Class<?> c = Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs");
                Method m = null;
                for (Method x : c.getMethods()) {
                    if (x.getName().equals("tinyfd_saveFileDialog") && x.getParameterCount() == 4 && x.getParameterTypes()[0] == CharSequence.class) m = x;
                }
                if (m == null) throw new NoSuchMethodException("tinyfd_saveFileDialog");
                chosen = (String) m.invoke(null, "Save clip", System.getProperty("user.home") + File.separator + path.getFileName(), null, null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                say("No file dialog here. The clip is in " + ClipRecorder.clipsDir().getFileName() + ".");
                return;
            }
            if (chosen == null || chosen.isBlank()) { say("Save cancelled."); return; }
            Path dest = Path.of(chosen);
            if (!dest.getFileName().toString().toLowerCase().endsWith(".avi")) dest = dest.resolveSibling(dest.getFileName() + ".avi");
            try {
                Files.copy(path, dest, StandardCopyOption.REPLACE_EXISTING);
                say("Saved to " + dest.getFileName());
            } catch (IOException e) {
                say("Could not save: " + e.getMessage());
            }
        }, "deathcam-clip-save");
        t.setDaemon(true);
        t.start();
    }

    /** Copies the clip's file path to the clipboard (no external program is run). */
    private void copyToClipboard() {
        final String file = path.toAbsolutePath().toString();
        try {
            Minecraft mc = Minecraft.getInstance();
            Object kh = Minecraft.class.getField("keyboardHandler").get(mc);
            kh.getClass().getMethod("setClipboard", String.class).invoke(kh, file);
            say("Copied the clip's path to the clipboard.");
        } catch (ReflectiveOperationException | RuntimeException e) {
            say("Could not copy to the clipboard.");
        }
    }

    private double elapsed() {
        return playing ? base + (System.nanoTime() - startNano) / 1.0E9 * speed : base;
    }

    private void seek(double seconds) {
        if (clip == null) return;
        double length = (double) clip.frames / clip.fps;
        base = Math.max(0, Math.min(length - 0.05, elapsed() + seconds));
        startNano = System.nanoTime();
    }

    /** Jumps to the point of the clip under the mouse, as a fraction of the progress bar. */
    private void seekToMouse(double mouseX) {
        if (clip == null || barW <= 0) return;
        double length = (double) clip.frames / clip.fps;
        double f = Math.max(0.0, Math.min(1.0, (mouseX - barX) / barW));
        base = Math.max(0, Math.min(length - 0.05, f * length));
        startNano = System.nanoTime();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0 && clip != null && barW > 0
                && event.x() >= barX - 3 && event.x() <= barX + barW + 3 && event.y() >= barY - 6 && event.y() <= barY + 10) {
            scrubbing = true;
            resumeAfterScrub = playing;
            if (playing) { base = elapsed(); playing = false; } // hold still while dragging
            seekToMouse(event.x());
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (scrubbing) {
            seekToMouse(event.x());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (scrubbing && event.button() == 0) {
            scrubbing = false;
            if (resumeAfterScrub) { playing = true; startNano = System.nanoTime(); }
            return true;
        }
        return super.mouseReleased(event);
    }

    private void togglePlay() {
        if (clip == null) return;
        base = elapsed();
        double length = (double) clip.frames / clip.fps;
        if (!playing && base >= length - 0.1) base = 0; // play again from the start after the end
        playing = !playing;
        startNano = System.nanoTime();
        if (playButton != null) playButton.setMessage(Component.literal(playing ? "Pause" : "Play"));
    }

    /** Decodes whichever frame is wanted now; frames are skipped when decoding falls behind. */
    private void decodeLoop() {
        final ClipFile source = clip;
        if (source == null) return;
        int last = -1;
        while (running) {
            int w = wanted;
            if (w != last) {
                try {
                    BufferedImage img = source.frame(w);
                    if (img != null) {
                        int gw = Math.min(GRID_W, img.getWidth());
                        int gh = Math.max(1, img.getHeight() * gw / img.getWidth());
                        int[] src = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
                        int[] out = new int[gw * gh];
                        for (int y = 0; y < gh; y++) {
                            int row = (int) ((long) y * img.getHeight() / gh) * img.getWidth();
                            for (int x = 0; x < gw; x++) {
                                int p = src[row + (int) ((long) x * img.getWidth() / gw)];
                                // 5 bits a channel: close colours merge into one rectangle, without visible banding
                                int r = (p >> 16) & 0xF8, g = (p >> 8) & 0xF8, b = p & 0xF8;
                                out[y * gw + x] = 0xFF000000 | ((r | r >> 5) << 16) | ((g | g >> 5) << 8) | (b | b >> 5);
                            }
                        }
                        gridW = gw; gridH = gh; grid = out;
                        int fw = Math.min(960, img.getWidth());
                        int fh = Math.max(1, img.getHeight() * fw / img.getWidth());
                        int[] pic = new int[fw * fh];
                        for (int y = 0; y < fh; y++) {
                            int row = (int) ((long) y * img.getHeight() / fh) * img.getWidth();
                            for (int x = 0; x < fw; x++) pic[y * fw + x] = 0xFF000000 | src[row + (int) ((long) x * img.getWidth() / fw)];
                        }
                        frameW = fw; frameH = fh; frame = pic; frameSeq++;
                    }
                } catch (IOException | RuntimeException e) {
                    if (running) error = "Could not read this clip: " + e.getMessage(); // not when the screen was just left
                    return;
                }
                last = w;
            } else {
                try { Thread.sleep(4); } catch (InterruptedException e) { return; }
            }
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_SPACE) { togglePlay(); return true; }
        if (event.key() == InputConstants.KEY_LEFT) { seek(-5); return true; }
        if (event.key() == InputConstants.KEY_RIGHT) { seek(5); return true; }
        return super.keyPressed(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.fill(0, 28, this.width, 29, 0xFF606060); // the line under the toolbar
        if (System.currentTimeMillis() < statusUntil) {
            g.text(this.font, status, (this.width - this.font.width(status)) / 2, this.height - 40, 0xFFFFFFFF, true); // above the bottom buttons, clear of every button
        }
        if (error != null || clip == null) {
            String msg = error == null ? "Loading..." : error;
            g.text(this.font, msg, (this.width - this.font.width(msg)) / 2, this.height / 2, 0xFFFF7777, true);
            return;
        }
        double length = (double) clip.frames / clip.fps;
        double t = elapsed();
        if (playing && t >= length) { playing = false; base = length - 0.05; t = base; if (playButton != null) playButton.setMessage(Component.literal("Play")); }
        wanted = Math.max(0, Math.min(clip.frames - 1, (int) (t * clip.fps)));

        int availW = this.width - 40, availH = this.height - 122;
        int drawW = Math.min(availW, availH * clip.width / clip.height), drawH = drawW * clip.height / clip.width;
        int x0 = (this.width - drawW) / 2, y0 = 58;
        g.fill(x0 - 2, y0 - 2, x0 + drawW + 2, y0 + drawH + 2, 0xFF303030);
        g.fill(x0, y0, x0 + drawW, y0 + drawH, 0xFF000000);
        boolean drawn = false;
        int[] pic = frame;
        if (pic != null && ClipTexture.usable()) {
            Minecraft mc = Minecraft.getInstance();
            int seq = frameSeq;
            if (seq != shownSeq && texture.update(mc, pic, frameW, frameH)) shownSeq = seq;
            drawn = shownSeq >= 0 && texture.draw(g, x0, y0, x0 + drawW, y0 + drawH);
        }
        int[] pixels = grid;
        int gw = gridW, gh = gridH;
        if (!drawn && pixels != null) {
            for (int y = 0; y < gh; y++) {
                int py0 = y0 + y * drawH / gh, py1 = y0 + (y + 1) * drawH / gh;
                if (py1 <= py0) continue;
                int c = 0;
                while (c < gw) {
                    int color = pixels[y * gw + c];
                    int j = c + 1;
                    while (j < gw && pixels[y * gw + j] == color) j++; // one rectangle per run of the same colour
                    g.fill(x0 + c * drawW / gw, py0, x0 + j * drawW / gw, py1, color);
                    c = j;
                }
            }
        }
        // progress bar and time
        if (trimOpen) {
            int ts = trimStart, te = trimEndOr();
            int sx = x0 + (int) ((long) drawW * ts / Math.max(1, clip.frames)), ex = x0 + (int) ((long) drawW * (te + 1) / Math.max(1, clip.frames));
            g.fill(sx, y0 + drawH + 3, ex, y0 + drawH + 6, 0xFFFFD040); // the part that will be kept
            g.fill(sx - 1, y0 + drawH + 1, sx + 1, y0 + drawH + 12, 0xFFFFD040);
            g.fill(ex - 1, y0 + drawH + 1, ex + 1, y0 + drawH + 12, 0xFFFFD040);
        }
        int by = y0 + drawH + 6;
        g.fill(x0, by, x0 + drawW, by + 4, 0xFF404040);
        g.fill(x0, by, x0 + (int) (drawW * Math.min(1.0, t / length)), by + 4, 0xFFE0E0E0);
        int knob = x0 + (int) (drawW * Math.min(1.0, t / length));
        g.fill(knob - 2, by - 2, knob + 2, by + 6, 0xFFFFFFFF); // the handle you can drag
        barX = x0; barY = by; barW = drawW;
        String time = clock(t) + " / " + clock(length) + "   " + path.getFileName();
        if (trimOpen) time += "   keep " + clock((double) trimStart / clip.fps) + " - " + clock((double) (trimEndOr() + 1) / clip.fps);
        g.text(this.font, time, x0, by + 8, 0xFFE0E0E0, true);
    }

    private static String clock(double s) {
        int sec = (int) s;
        return sec / 60 + ":" + (sec % 60 < 10 ? "0" : "") + sec % 60;
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    private void stop() {
        running = false;
        if (clip != null) { clip.close(); clip = null; } // init() opens it again if this screen is shown again
    }

    @Override
    public void removed() {
        stop();
        texture.close(Minecraft.getInstance());
        super.removed();
    }

    @Override
    public void onClose() {
        stop();
        Minecraft.getInstance().gui.setScreen(parent);
    }
}
