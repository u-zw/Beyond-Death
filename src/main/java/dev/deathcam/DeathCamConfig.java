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
    public static final java.util.List<String> customKits = new java.util.ArrayList<>(); // kits made in the kit builder
    public static boolean deathLostItems = true, deathCopyCoords = true; // the extra buttons on the death screen
    public static boolean recordStyles = false;   // Extras: remember other players' play styles (local file) for the Rematch copy
    public static int yourKit = 0;               // Your kit in Second Chance: 0 = what you lost, otherwise a kit from the kit list
    public static int rematchKit = 0;            // Rematch kit: 0 the killer's own, 1 sword, 2 crystal, 3 axe, 4 mace
    public static int rematchLevel = 2;          // Rematch difficulty: 0 low, 1 medium, 2 high, 3 extreme
    public static boolean extras = true;        // Rematch and Practice (combat training): always available now
    public static boolean fightKiller = true;   // Second Chance: a copy of the player who killed you fights you (on your screen only)
    public static boolean returnKeyDefaulted = false; // the return key was moved to R once
    public static boolean introShown = false;   // the first-death tips were shown once
    public static boolean itemTimer = false; // 5 minute despawn countdown for your dropped items
    public static boolean deathMarker = false; // red beam over your dead body, with the distance to it
    public static boolean showHand = false; // first-person hand and held item while in freecam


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
            showHand = Boolean.parseBoolean(p.getProperty("showHand", "false"));
            deathMarker = Boolean.parseBoolean(p.getProperty("deathMarker", "false"));
            itemTimer = Boolean.parseBoolean(p.getProperty("itemTimer", "false"));
            introShown = Boolean.parseBoolean(p.getProperty("introShown", "false"));
            returnKeyDefaulted = Boolean.parseBoolean(p.getProperty("returnKeyDefaulted", "false"));
            fightKiller = Boolean.parseBoolean(p.getProperty("fightKiller", "true"));
            deathLostItems = Boolean.parseBoolean(p.getProperty("deathLostItems", "true"));
            deathCopyCoords = Boolean.parseBoolean(p.getProperty("deathCopyCoords", "true"));
            recordStyles = Boolean.parseBoolean(p.getProperty("recordStyles", "false"));
            customKits.clear();
            for (String k : p.getProperty("customKits", "").split(";")) if (!k.isBlank() && customKits.size() < 6) customKits.add(k);
            try { yourKit = Math.max(0, Math.min(99, Integer.parseInt(p.getProperty("yourKit", "0").trim()))); } catch (NumberFormatException ignored) { }
            try { rematchKit = Math.max(0, Math.min(99, Integer.parseInt(p.getProperty("rematchKit", "0").trim()))); } catch (NumberFormatException ignored) { }
            try { rematchLevel = Math.max(0, Math.min(3, Integer.parseInt(p.getProperty("rematchLevel", "2").trim()))); } catch (NumberFormatException ignored) { }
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
        p.setProperty("introShown", Boolean.toString(introShown));
        p.setProperty("returnKeyDefaulted", Boolean.toString(returnKeyDefaulted));
        p.setProperty("fightKiller", Boolean.toString(fightKiller));
        p.setProperty("rematchLevel", Integer.toString(rematchLevel));
        p.setProperty("rematchKit", Integer.toString(rematchKit));
        p.setProperty("yourKit", Integer.toString(yourKit));
        p.setProperty("deathLostItems", Boolean.toString(deathLostItems));
        p.setProperty("deathCopyCoords", Boolean.toString(deathCopyCoords));
        p.setProperty("recordStyles", Boolean.toString(recordStyles));
        p.setProperty("customKits", String.join(";", customKits));
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                p.store(out, "Beyond Death client settings");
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
