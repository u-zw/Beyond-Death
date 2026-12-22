package dev.deathcam;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Death history for the Death map: where, when and how you died, per world or server. Kept in one local file
 * (config/deathcam-deaths.txt) and never sent anywhere; delete the file, or use "Clear history", to forget it.
 */
final class DeathLog {
    private DeathLog() { }

    static final class Entry {
        final long time;
        final String world, dim;
        final int x, y, z;
        String cause;
        int baseSeq;

        Entry(long time, String world, String dim, int x, int y, int z, String cause) {
            this.time = time; this.world = world; this.dim = dim; this.x = x; this.y = y; this.z = z; this.cause = cause;
        }

        /** Same shape as the copied death coordinates: "x y z (dimension)". */
        String coords() { return x + " " + y + " " + z + (dim.isEmpty() ? "" : " (" + dim + ")"); }
    }

    private static final int MAX = 60;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("deathcam-deaths.txt");
    private static List<Entry> all;

    private static boolean wasDead;
    private static int lastSeq;
    private static Entry open; // the death still waiting for its death message

    private static List<Entry> all() {
        if (all == null) {
            all = new ArrayList<>();
            try {
                if (Files.exists(FILE)) {
                    for (String line : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                        String[] p = line.split("\t", -1);
                        if (p.length < 8) continue;
                        try {
                            all.add(new Entry(Long.parseLong(p[0]), p[1], p[2], Integer.parseInt(p[3]), Integer.parseInt(p[4]),
                                    Integer.parseInt(p[5]), p[6]));
                        } catch (NumberFormatException ignored) { }
                    }
                }
            } catch (IOException | RuntimeException ignored) { }
        }
        return all;
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            StringBuilder sb = new StringBuilder();
            for (Entry e : all()) {
                sb.append(e.time).append('\t').append(e.world).append('\t').append(e.dim).append('\t')
                        .append(e.x).append('\t').append(e.y).append('\t').append(e.z).append('\t').append(e.cause).append("\t.\n");
            }
            Files.writeString(FILE, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) { }
    }

    private static String clean(String s) {
        if (s == null) return "";
        s = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() > 140 ? s.substring(0, 140) : s;
    }

    /** Newest first, only deaths from the world or server you are in now. */
    static List<Entry> here(Minecraft mc) {
        String w = world(mc);
        List<Entry> out = new ArrayList<>();
        for (Entry e : all()) if (e.world.equals(w)) out.add(e);
        return out;
    }

    static void clearHere(Minecraft mc) {
        String w = world(mc);
        all().removeIf(e -> e.world.equals(w));
        open = null;
        save();
    }

    static String dim(Minecraft mc) {
        if (mc.level == null) return "";
        String d = String.valueOf(mc.level.dimension());
        int a = d.lastIndexOf(':'), b = d.lastIndexOf(']');
        return a >= 0 && b > a ? d.substring(a + 1, b) : d;
    }

    /** A label for the server or single-player world, so deaths in one place are not mixed with another. */
    static String world(Minecraft mc) {
        try {
            Object sd = Minecraft.class.getMethod("getCurrentServer").invoke(mc);
            if (sd != null) {
                Object ip = sd.getClass().getField("ip").get(sd);
                if (ip != null) return "server:" + clean(String.valueOf(ip));
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        try {
            Object srv = Minecraft.class.getMethod("getSingleplayerServer").invoke(mc);
            if (srv != null) {
                Object wd = srv.getClass().getMethod("getWorldData").invoke(srv);
                Object n = wd.getClass().getMethod("getLevelName").invoke(wd);
                if (n != null) return "world:" + clean(String.valueOf(n));
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return "unknown";
    }

    /** Called every client tick: writes a new entry the moment you die, then fills in the death message when it arrives. */
    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { wasDead = false; open = null; return; }
        boolean dead = p.isDeadOrDying();
        int seq = DeathCam.deathCauseSeq();
        if (dead && !wasDead) {
            boolean haveCause = seq != lastSeq;
            Entry e = new Entry(System.currentTimeMillis(), world(mc), dim(mc), (int) Math.floor(p.getX()), (int) Math.floor(p.getY()),
                    (int) Math.floor(p.getZ()), haveCause ? clean(DeathCam.deathCause()) : "");
            e.baseSeq = lastSeq;
            all().add(0, e);
            while (all().size() > MAX) all().remove(all().size() - 1);
            open = haveCause ? null : e;
            save();
        } else if (dead && open != null && seq != open.baseSeq) {
            open.cause = clean(DeathCam.deathCause());
            open = null;
            save();
        }
        if (!dead) { lastSeq = seq; open = null; }
        wasDead = dead;
    }
}
