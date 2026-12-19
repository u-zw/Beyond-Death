package dev.deathcam;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Small client-side settings file stored in config/deathcam.properties. */
public final class DeathCamConfig {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("deathcam.properties");

    public static final double MIN_SPEED = 0.0;
    public static final double MAX_SPEED = 5.0;

    public static double speed = 0.35;
    public static boolean smoothMovement = true;
    public static boolean showHud = true;
    public static boolean clipping = false;     // F12 can record clips (experimental: off until you switch it on in the menu)
    public static int rematchLevel = 2;          // Rematch difficulty: 0 low, 1 medium, 2 high, 3 extreme
    public static boolean extras = false;       // Rematch and Practice (combat training); off = the mod is only the death camera
    public static boolean fightKiller = true;   // Second Chance: a copy of the player who killed you fights you (on your screen only)
    public static boolean returnKeyDefaulted = false; // the return key was moved to R once
    public static boolean introShown = false;   // the first-death tips were shown once
    public static boolean clipWarned = false;   // the "high chance of crashing" warning was accepted once
    public static int clipSeconds = 60;         // how far back a clip goes
    public static int clipFps = 30;             // pictures a second (capped at 30)
    public static int clipWidth = 3840;          // clip picture width in pixels
    public static boolean itemTimer = false; // 5 minute despawn countdown for your dropped items
    public static boolean deathMarker = false; // red beam over your dead body, with the distance to it
    public static boolean showHand = true; // first-person hand and held item while in freecam
    /** Animated hotbar selector: 0 = off, 1 = opacity pulse, 2 = size pulse, 3 = both. */

    /** Clips are always full window size at 60 fps, captured every rendered frame ("high and smooth"). */
    public static void applyClipQuality() {
        clipWidth = 3840;
        clipFps = 30;
    }

    private DeathCamConfig() {}

    public static void load() {
        if (!Files.exists(FILE)) {
            save();
            return;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(FILE)) {
            p.load(in);
            speed = clamp(parseDouble(p.getProperty("speed"), 0.35), MIN_SPEED, MAX_SPEED);
            smoothMovement = Boolean.parseBoolean(p.getProperty("smoothMovement", "true"));
            showHud = Boolean.parseBoolean(p.getProperty("showHud", "true"));
            showHand = Boolean.parseBoolean(p.getProperty("showHand", "true"));
            deathMarker = Boolean.parseBoolean(p.getProperty("deathMarker", "false"));
            itemTimer = Boolean.parseBoolean(p.getProperty("itemTimer", "false"));
            clipping = Boolean.parseBoolean(p.getProperty("clipping", "false"));
            clipWarned = Boolean.parseBoolean(p.getProperty("clipWarned", "false"));
            introShown = Boolean.parseBoolean(p.getProperty("introShown", "false"));
            returnKeyDefaulted = Boolean.parseBoolean(p.getProperty("returnKeyDefaulted", "false"));
            extras = Boolean.parseBoolean(p.getProperty("extras", "false"));
            fightKiller = Boolean.parseBoolean(p.getProperty("fightKiller", "true"));
            try { rematchLevel = Math.max(0, Math.min(3, Integer.parseInt(p.getProperty("rematchLevel", "2").trim()))); } catch (NumberFormatException ignored) { }
            try { clipSeconds = Math.max(5, Math.min(300, Integer.parseInt(p.getProperty("clipSeconds", "60").trim()))); } catch (NumberFormatException ignored) { }
            applyClipQuality();
        } catch (IOException | IllegalArgumentException ignored) {
            // Defaults remain active if the config cannot be read. Properties#load throws
            // IllegalArgumentException for a malformed unicode escape, which must not crash the game at startup.
        }
    }

    public static void save() {
        Properties p = new Properties();
        p.setProperty("speed", Double.toString(speed));
        p.setProperty("smoothMovement", Boolean.toString(smoothMovement));
        p.setProperty("showHud", Boolean.toString(showHud));
        p.setProperty("showHand", Boolean.toString(showHand));
        p.setProperty("deathMarker", Boolean.toString(deathMarker));
        p.setProperty("itemTimer", Boolean.toString(itemTimer));
        p.setProperty("clipping", Boolean.toString(clipping));
        p.setProperty("clipWarned", Boolean.toString(clipWarned));
        p.setProperty("introShown", Boolean.toString(introShown));
        p.setProperty("returnKeyDefaulted", Boolean.toString(returnKeyDefaulted));
        p.setProperty("extras", Boolean.toString(extras));
        p.setProperty("fightKiller", Boolean.toString(fightKiller));
        p.setProperty("rematchLevel", Integer.toString(rematchLevel));
        p.setProperty("clipSeconds", Integer.toString(clipSeconds));
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                p.store(out, "DeathCam client settings");
            }
        } catch (IOException ignored) {
            // The mod continues to work with in-memory settings.
        }
    }

    private static double parseDouble(String value, double fallback) {
        try {
            if (value == null) return fallback;
            double d = Double.parseDouble(value.trim());
            // "NaN" parses fine and would poison the camera position, so treat it (and infinities) as invalid
            return Double.isFinite(d) ? d : fallback;
        } catch (NumberFormatException ignored) { return fallback; }
    }

    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
