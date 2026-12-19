package dev.deathcam;

import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Where the game's camera really is this frame (position and angles). In third person (F5) the camera sits behind or in
 * front of the player and may be turned round, so the HUD cannot work it out from the camera entity alone. The numbers are
 * read from the Camera by shape through reflection; when that is not possible {@link #fresh()} stays false and the old
 * calculation from the entity is used.
 */
public final class CameraInfo {
    private static Method posMethod, xMethod, yMethod;
    private static Field posField, xField, yField;
    private static boolean probed;

    private static volatile Vec3 pos;
    private static volatile float yaw, pitch;
    private static volatile long stamp;

    private CameraInfo() {}

    /** Called by a mixin after the camera has been placed for the frame. */
    public static void capture(Object camera) {
        try {
            if (!probed) probe(camera.getClass());
            Vec3 p = posMethod != null ? (Vec3) posMethod.invoke(camera) : posField != null ? (Vec3) posField.get(camera) : null;
            Float x = xMethod != null ? (Float) xMethod.invoke(camera) : xField != null ? (Float) xField.get(camera) : null;
            Float y = yMethod != null ? (Float) yMethod.invoke(camera) : yField != null ? (Float) yField.get(camera) : null;
            if (p == null || x == null || y == null) return;
            pos = p;
            pitch = x;
            yaw = y;
            stamp = System.nanoTime();
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private static void probe(Class<?> c) {
        probed = true;
        for (Method m : c.getMethods()) {
            if (m.getParameterCount() != 0) continue;
            String n = m.getName();
            if (m.getReturnType() == Vec3.class && (n.equals("position") || n.equals("getPosition"))) posMethod = m;
            if (m.getReturnType() == float.class && (n.equals("xRot") || n.equals("getXRot"))) xMethod = m;
            if (m.getReturnType() == float.class && (n.equals("yRot") || n.equals("getYRot"))) yMethod = m;
        }
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                try {
                    if (posMethod == null && posField == null && f.getType() == Vec3.class && f.getName().equals("position")) { f.setAccessible(true); posField = f; }
                    if (xMethod == null && xField == null && f.getType() == float.class && f.getName().equals("xRot")) { f.setAccessible(true); xField = f; }
                    if (yMethod == null && yField == null && f.getType() == float.class && f.getName().equals("yRot")) { f.setAccessible(true); yField = f; }
                } catch (RuntimeException ignored) { }
            }
        }
    }

    /** True when the camera was captured during the last few frames. */
    public static boolean fresh() { return pos != null && System.nanoTime() - stamp < 250_000_000L; }

    public static Vec3 position() { return pos; }

    /** Camera yaw in degrees, the same convention as an entity's. */
    public static float yaw() { return yaw; }

    public static float pitch() { return pitch; }
}
