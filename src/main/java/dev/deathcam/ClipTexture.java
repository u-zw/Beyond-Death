package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.Supplier;

/**
 * Shows one clip frame as a real texture (full colour, smooth) instead of coloured blocks. Every game class it touches
 * is looked up by shape through reflection, so if a game update changes something, {@link #usable()} turns false and the
 * player falls back to the block picture instead of breaking.
 */
final class ClipTexture {
    private static boolean probed, ok;
    private static int counter;
    private static Constructor<?> imageCtor, textureCtor;
    private static boolean textureTakesLabel;
    private static MethodHandle setPixel;
    private static Method upload, blit, register, release, textureManager;

    private Object image, texture;
    private Identifier id;
    private int w, h;

    static synchronized boolean usable() {
        if (!probed) {
            probed = true;
            try {
                Class<?> imageCls = Class.forName("com.mojang.blaze3d.platform.NativeImage");
                imageCtor = imageCls.getConstructor(int.class, int.class, boolean.class);
                setPixel = MethodHandles.publicLookup().unreflect(imageCls.getMethod("setPixel", int.class, int.class, int.class))
                        .asType(MethodType.methodType(void.class, Object.class, int.class, int.class, int.class));

                Class<?> dynCls = Class.forName("net.minecraft.client.renderer.texture.DynamicTexture");
                for (Constructor<?> c : dynCls.getConstructors()) {
                    Class<?>[] p = c.getParameterTypes();
                    if (p.length == 2 && p[0] == Supplier.class && p[1] == imageCls) { textureCtor = c; textureTakesLabel = true; break; }
                    if (p.length == 1 && p[0] == imageCls && textureCtor == null) textureCtor = c;
                }
                if (textureCtor == null) throw new NoSuchMethodException("DynamicTexture constructor");
                upload = dynCls.getMethod("upload");

                Class<?> tmCls = Class.forName("net.minecraft.client.renderer.texture.TextureManager");
                for (Method m : tmCls.getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (m.getName().equals("register") && p.length == 2 && p[0] == Identifier.class && p[1].isAssignableFrom(dynCls)) register = m;
                    if (m.getName().equals("release") && p.length == 1 && p[0] == Identifier.class) release = m;
                }
                if (register == null) throw new NoSuchMethodException("TextureManager.register");
                for (Method m : Minecraft.class.getMethods()) {
                    if (m.getParameterCount() == 0 && m.getReturnType() == tmCls) textureManager = m;
                }
                if (textureManager == null) throw new NoSuchMethodException("Minecraft texture manager");

                for (Method m : GuiGraphicsExtractor.class.getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (m.getName().equals("blit") && p.length == 9 && p[0] == Identifier.class && p[1] == int.class && p[4] == int.class
                            && p[5] == float.class && p[8] == float.class) blit = m;
                }
                if (blit == null) throw new NoSuchMethodException("GuiGraphicsExtractor.blit(Identifier, 4 ints, 4 floats)");
                ok = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                ok = false;
                System.err.println("[deathcam] clip picture as a texture is not available, using blocks instead: " + e);
            }
        }
        return ok;
    }

    /** Puts a frame (ARGB pixels) on the texture. Must run on the render thread. */
    boolean update(Minecraft mc, int[] argb, int fw, int fh) {
        if (!usable()) return false;
        try {
            Object tm = textureManager.invoke(mc);
            if (texture == null || fw != w || fh != h) {
                close(mc);
                image = imageCtor.newInstance(fw, fh, false);
                id = Identifier.fromNamespaceAndPath("deathcam", "clip_view_" + (counter++));
                texture = textureTakesLabel ? textureCtor.newInstance((Supplier<String>) () -> "deathcam clip", image) : textureCtor.newInstance(image);
                register.invoke(tm, id, texture);
                w = fw;
                h = fh;
            }
            for (int y = 0; y < fh; y++) {
                int row = y * fw;
                for (int x = 0; x < fw; x++) setPixel.invokeExact(image, x, y, argb[row + x]);
            }
            upload.invoke(texture);
            return true;
        } catch (Throwable t) {
            synchronized (ClipTexture.class) { ok = false; }
            System.err.println("[deathcam] clip texture failed, using blocks instead: " + t);
            return false;
        }
    }

    boolean draw(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        if (texture == null || id == null || !ok) return false;
        try {
            blit.invoke(g, id, x0, y0, x1, y1, 0.0F, 1.0F, 0.0F, 1.0F);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            synchronized (ClipTexture.class) { ok = false; }
            return false;
        }
    }

    void close(Minecraft mc) {
        if (texture == null) return;
        try {
            Object tm = textureManager.invoke(mc);
            if (release != null) release.invoke(tm, id);
            else texture.getClass().getMethod("close").invoke(texture);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        texture = null;
        image = null;
        id = null;
    }
}
