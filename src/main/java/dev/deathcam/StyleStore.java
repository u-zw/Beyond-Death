package dev.deathcam;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.UUID;

/**
 * Remembered play styles of other players (Extras: "Record play styles"): how often they crit, sprint, strafe and swing when
 * close. Kept in one local file (config/deathcam-styles.properties) and never sent anywhere; it only makes the Rematch copy of
 * that player fight more like them. Only counts are stored, no positions, chat or server names.
 */
final class StyleStore {
    private StyleStore() { }

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("deathcam-styles.properties");
    private static Properties data;

    private static Properties data() {
        if (data == null) {
            data = new Properties();
            if (Files.exists(FILE)) {
                try (InputStream in = Files.newInputStream(FILE)) { data.load(in); } catch (IOException | IllegalArgumentException ignored) { }
            }
        }
        return data;
    }

    /** Copies what is remembered about this player into the counters; returns false when nothing is stored. */
    static boolean fill(UUID id, long[] c) {
        String v = data().getProperty(id.toString());
        if (v == null) return false;
        String[] p = v.split(",", -1);
        if (p.length < 7) return false;
        try {
            for (int i = 0; i < 6; i++) c[i] = Math.max(0L, Long.parseLong(p[i + 1].trim()));
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** counters: nearTicks, swings, closeSwings, critSwings, sprintTicks, strafeFlips */
    static void put(UUID id, String name, long[] c) {
        long scale = c[0] > 24000 ? 2 : 1; // an old, long record fades a little so a changed style can show
        StringBuilder sb = new StringBuilder(name.replace(",", "").replace("\n", ""));
        for (int i = 0; i < 6; i++) sb.append(',').append(c[i] / scale);
        data().setProperty(id.toString(), sb.toString());
    }

    static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) { data().store(out, "Beyond Death play styles of other players (local only; delete this file to forget them)"); }
        } catch (IOException ignored) { }
    }

    static int count() { return data().size(); }

    static void clear() {
        data().clear();
        try { Files.deleteIfExists(FILE); } catch (IOException ignored) { }
    }
}
