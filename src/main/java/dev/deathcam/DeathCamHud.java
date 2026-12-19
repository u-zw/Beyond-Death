package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Freecam information panel plus the Second Chance hearts, hunger, air bubbles and hotbar. These are drawn by
 * the mod itself (from DeathCam's own values and your local gear) because vanilla's versions read the camera
 * entity's player data, which does not work reliably for the client-only ghost body.
 */
public final class DeathCamHud {
    private DeathCamHud() {}

    private static String line1, line2, line3;
    private static long key1;
    private static int key2, key3, lineWidth;
    private static boolean renderErrorLogged;

    public static void render(GuiGraphicsExtractor graphics, net.minecraft.client.DeltaTracker deltaTracker) {
        try {
            renderInner(graphics, deltaTracker.getGameTimeDeltaPartialTick(false));
        } catch (RuntimeException e) { // a HUD bug must never crash the game
            if (!renderErrorLogged) {
                renderErrorLogged = true;
                System.err.println("[deathcam] HUD drawing failed and was skipped: " + e);
                e.printStackTrace();
            }
        }
    }

    private static void renderInner(GuiGraphicsExtractor graphics, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() == null) ClipRecorder.drawToast(graphics, mc); // "Clip saved" (on the death screen the mixin draws it)
        if (!DeathCam.isActive()) return;
        if (mc.gui.screen() == null) KillerDuel.drawTag(graphics, mc, partial); // the rematch copy's name and hearts

        if (DeathCamConfig.deathMarker && mc.gui.screen() == null) drawDeathMarker(graphics, mc, partial);
        if (DeathCamConfig.itemTimer && mc.gui.screen() == null) drawItemTimer(graphics, mc);

        if (DeathCam.isSuperLife()) {
            drawSuperLife(graphics, mc);
        }
        if (DeathCam.spectated() != null) drawSpectated(graphics, mc);

        if (!DeathCamConfig.showHud || mc.gui.screen() != null) return;

        Vec3 pos = DeathCam.camera().position();
        Vec3 origin = DeathCam.owner() == null ? pos : DeathCam.owner().position();
        double distance = pos.distanceTo(origin);
        double speed = DeathCam.speed();

        // The text only changes when the rounded numbers do, so format it then instead of three times every frame.
        long k1 = Math.round(pos.x * 10) * 31 + Math.round(pos.y * 10) * 17 + Math.round(pos.z * 10);
        int k2 = (int) Math.round(distance);
        int k3 = (int) Math.round(speed * 100) * 4 + (DeathCam.isGhost() ? 1 : 0) + (DeathCam.isCrouching() ? 2 : 0);
        if (line1 == null || k1 != key1 || k2 != key2 || k3 != key3) {
            key1 = k1; key2 = k2; key3 = k3;
            String mode = DeathCam.isGhost() ? (DeathCam.isCrouching() ? " (ghost, crouching)" : " (ghost)") : "";
            line1 = String.format(java.util.Locale.ROOT, "XYZ: %.1f, %.1f, %.1f", pos.x, pos.y, pos.z);
            line2 = String.format(java.util.Locale.ROOT, "From death: %.0f m", distance);
            line3 = String.format(java.util.Locale.ROOT, "Speed: %.2f%s", speed, mode);
            lineWidth = Math.max(mc.font.width(line1), Math.max(mc.font.width(line2), mc.font.width(line3))) + 12;
        }
        int x = 8;
        int y = 8;
        int width = lineWidth;
        graphics.fill(x - 4, y - 4, x + width, y + 48, 0x90000000);
        graphics.text(mc.font, line1, x, y, 0xFFFFFFFF, true);
        graphics.text(mc.font, line2, x, y + 13, 0xFFFFFFFF, true);
        graphics.text(mc.font, line3, x, y + 26, 0xFFFFFFFF, true);
    }

    private static double smoothLx = Double.NaN, smoothLy = Double.NaN, smoothDist = Double.NaN;

    private static int argb(double alpha, int rgb) {
        int a = (int) Math.max(0, Math.min(255, Math.round(alpha * 255.0)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /** One horizontal slice of the beam with soft, anti-aliased left and right edges (partial pixels get partial alpha). */
    private static void softSpan(GuiGraphicsExtractor g, double left, double right, int y, double alpha, int rgb) {
        if (right - left <= 0.0 || alpha <= 0.004) return;
        int l = (int) Math.floor(left), r = (int) Math.ceil(right);
        if (r - l <= 1) { // thinner than a pixel: one pixel, dimmed by its coverage
            g.fill(l, y, l + 1, y + 1, argb(alpha * Math.max(0.15, right - left), rgb));
            return;
        }
        double covL = 1.0 - (left - l), covR = 1.0 - (r - right);
        if (l + 1 < r - 1) g.fill(l + 1, y, r - 1, y + 1, argb(alpha, rgb));
        g.fill(l, y, l + 1, y + 1, argb(alpha * covL, rgb));
        g.fill(r - 1, y, r, y + 1, argb(alpha * covR, rgb));
    }

    /**
     * A soft red beam that shoots up forever from your dead body, with the distance on it. It is drawn on the HUD from
     * the camera's position and angles, so it shows through walls and from any distance. The beam is drawn one pixel
     * row at a time with anti-aliased edges, a wide soft glow, a bright core and a fade towards the sky, and it
     * breathes gently. The label and the marker at the body glide instead of jumping.
     */
    private static void drawItemTimer(GuiGraphicsExtractor g, Minecraft mc) {
        int w = mc.getWindow().getGuiScaledWidth();
        int sec = DeathCam.itemSecondsLeft();
        String t = sec <= 0 ? "Your items have despawned" : "Items despawn in " + (sec / 60) + ":" + (sec % 60 < 10 ? "0" : "") + (sec % 60);
        boolean loaded = DeathCam.itemChunkLoaded();
        String c = sec <= 0 ? "" : loaded ? "Chunk loaded" : "Chunk unloaded - timer paused";
        int color = sec <= 0 ? 0xFFFF5555 : sec <= 30 ? 0xFFFFAA00 : 0xFFFFFFFF;
        g.text(mc.font, t, (w - mc.font.width(t)) / 2, 6, color, true);
        if (!c.isEmpty()) g.text(mc.font, c, (w - mc.font.width(c)) / 2, 17, loaded ? 0xFF55FF55 : 0xFFFF5555, true);
    }

    private static void drawDeathMarker(GuiGraphicsExtractor g, Minecraft mc, float partial) {
        LocalPlayer body = DeathCam.owner();
        Entity cam = mc.getCameraEntity();
        if (body == null || cam == null) return;
        // the real camera, so the marker stays anchored in third person (F5) too; the camera entity is only a fallback
        boolean real = CameraInfo.fresh();
        Vec3 eye = real ? CameraInfo.position() : cam.getEyePosition(partial);
        double yaw = Math.toRadians(real ? CameraInfo.yaw() : cam.getViewYRot(partial));
        double pitch = Math.toRadians(real ? CameraInfo.pitch() : cam.getViewXRot(partial));
        double fx = -Math.sin(yaw) * Math.cos(pitch), fy = -Math.sin(pitch), fz = Math.cos(yaw) * Math.cos(pitch);
        double rx = -Math.cos(yaw), ry = 0.0, rz = -Math.sin(yaw);
        double ux = ry * fz - rz * fy, uy = rz * fx - rx * fz, uz = rx * fy - ry * fx;

        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        double fov = Math.toRadians(mc.options.fov().get());
        double f = (h / 2.0) / Math.tan(fov / 2.0);
        final double near = 0.05;
        final double beamHeight = 2048.0;

        long ms = System.currentTimeMillis();
        double pulse = 0.5 + 0.5 * Math.sin(ms / 500.0); // slow breathing, 0..1

        Vec3 base = body.position();
        double[] a = toCamera(base.subtract(eye), rx, ry, rz, ux, uy, uz, fx, fy, fz);
        double[] b = toCamera(base.add(0.0, beamHeight, 0.0).subtract(eye), rx, ry, rz, ux, uy, uz, fx, fy, fz);
        double distance = base.distanceTo(eye);
        smoothDist = Double.isNaN(smoothDist) || Math.abs(smoothDist - distance) > 30.0
                ? distance : smoothDist + (distance - smoothDist) * 0.3;

        // beam: the part of the line in front of the camera
        if (!(a[2] < near && b[2] < near)) {
            double[] p = a.clone(), q = b.clone();
            if (p[2] < near) { double t = (near - p[2]) / (q[2] - p[2]); for (int i = 0; i < 3; i++) p[i] += (q[i] - p[i]) * t; }
            else if (q[2] < near) { double t = (near - q[2]) / (p[2] - q[2]); for (int i = 0; i < 3; i++) q[i] += (p[i] - q[i]) * t; }
            double sx0 = w / 2.0 + p[0] / p[2] * f, sy0 = h / 2.0 - p[1] / p[2] * f, iz0 = 1.0 / p[2];
            double sx1 = w / 2.0 + q[0] / q[2] * f, sy1 = h / 2.0 - q[1] / q[2] * f, iz1 = 1.0 / q[2];
            double dy = sy1 - sy0;
            if (Math.abs(dy) >= 1.0) {
                double span = b[2] - a[2];
                int ya = (int) Math.floor(Math.max(-2.0, Math.min(sy0, sy1)));
                int yb = (int) Math.ceil(Math.min(h + 2.0, Math.max(sy0, sy1)));
                for (int y = ya; y < yb; y++) {
                    double t = (y + 0.5 - sy0) / dy;
                    if (t < 0.0 || t > 1.0) continue;
                    double sx = sx0 + (sx1 - sx0) * t;
                    double iz = iz0 + (iz1 - iz0) * t;
                    // how high above the body this row is: perspective-correct, from the depth of the row
                    double height;
                    if (Math.abs(span) > 1.0E-6) height = Math.max(0.0, Math.min(1.0, ((1.0 / iz) - a[2]) / span)) * beamHeight;
                    else height = t * beamHeight;
                    double fade = 1.0 - 0.6 * smooth(height / 160.0);   // thins out into the sky
                    double bw = Math.max(1.5, 0.5 * f * iz);            // a beacon beam is about half a block wide
                    double gl = bw * 2.4 + 2.0;                         // outer glow
                    double mid = bw * 1.25;
                    double core = Math.max(1.0, bw * 0.4);
                    double breathe = 0.85 + 0.15 * pulse;
                    softSpan(g, sx - gl / 2, sx + gl / 2, y, 0.10 * fade * breathe, 0xFF2020);
                    softSpan(g, sx - mid / 2, sx + mid / 2, y, 0.38 * fade * breathe, 0xFF2A2A);
                    softSpan(g, sx - core / 2, sx + core / 2, y, 0.85 * fade, 0xFFB0B0);
                }
            }
        }

        // a small glowing diamond where the body lies, when it is in front of you
        if (a[2] > near) {
            double bx = w / 2.0 + a[0] / a[2] * f, by = h / 2.0 - a[1] / a[2] * f;
            int r = 5 + (int) Math.round(pulse);
            if (bx > -20 && bx < w + 20 && by > -20 && by < h + 20) drawDiamond(g, (int) Math.round(bx), (int) Math.round(by), r);
        }

        // the distance, on the beam a few blocks up, or at the edge of the screen when the body is out of view
        double[] label = toCamera(base.add(0.0, 4.0, 0.0).subtract(eye), rx, ry, rz, ux, uy, uz, fx, fy, fz);
        String text = String.format(java.util.Locale.ROOT, "%.0f m", smoothDist);
        int tw = mc.font.width(text);
        double tx, ty;
        boolean offscreen = false;
        if (label[2] > near) {
            tx = w / 2.0 + label[0] / label[2] * f;
            ty = h / 2.0 - label[1] / label[2] * f;
        } else { // behind you: along the bottom edge, on the side it is on
            tx = label[0] >= 0 ? w - 30 : 30;
            ty = h - 30;
            offscreen = true;
        }
        double minX = tw / 2.0 + 8, maxX = w - tw / 2.0 - 8, minY = 14, maxY = h - 28;
        if (tx < minX || tx > maxX || ty < minY || ty > maxY) offscreen = true;
        tx = Math.max(minX, Math.min(maxX, tx));
        ty = Math.max(minY, Math.min(maxY, ty));
        if (Double.isNaN(smoothLx) || Math.abs(smoothLx - tx) > w / 2.0 || Math.abs(smoothLy - ty) > h / 2.0) { smoothLx = tx; smoothLy = ty; }
        else { smoothLx += (tx - smoothLx) * 0.35; smoothLy += (ty - smoothLy) * 0.35; }
        int lx = (int) Math.round(smoothLx), ly = (int) Math.round(smoothLy);

        // label: a soft dark pill with a red accent, so it stays readable over any background
        int x0 = lx - tw / 2 - 5, x1 = lx + tw / 2 + 6, y0 = ly - 3, y1 = ly + 11;
        g.fill(x0 + 1, y0, x1 - 1, y1, 0x88000000);
        g.fill(x0, y0 + 1, x1, y1 - 1, 0x88000000);
        g.fill(x0 + 1, y1 - 1, x1 - 1, y1, argb(0.55 + 0.25 * pulse, 0xFF3030));
        g.text(mc.font, text, lx - tw / 2, ly, 0xFFFFFFFF, true);
        if (offscreen) { // a tiny pointer: which way to turn
            int dir = label[2] > near ? 0 : (label[0] >= 0 ? 1 : -1);
            if (dir != 0) {
                int ax = dir > 0 ? x1 + 3 : x0 - 4;
                g.fill(ax, ly + 2, ax + 1, ly + 7, 0xCCFF4040);
                g.fill(ax + dir, ly + 3, ax + dir + 1, ly + 6, 0xCCFF4040);
            }
        }
    }

    private static double smooth(double x) {
        x = Math.max(0.0, Math.min(1.0, x));
        return x * x * (3.0 - 2.0 * x);
    }

    /** A filled diamond with a soft glow, drawn as one-pixel rows. */
    private static void drawDiamond(GuiGraphicsExtractor g, int cx, int cy, int r) {
        for (int dy = -r - 3; dy <= r + 3; dy++) {
            int glow = r + 3 - Math.abs(dy);
            if (glow > 0) g.fill(cx - glow, cy + dy, cx + glow + 1, cy + dy + 1, 0x22FF2020);
            int half = r - Math.abs(dy);
            if (half < 0) continue;
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, 0xDDFF3030);
            int inner = half - 2;
            if (inner >= 0) g.fill(cx - inner, cy + dy, cx + inner + 1, cy + dy + 1, 0xEEFF9090);
        }
        g.fill(cx, cy, cx + 1, cy + 1, 0xFFFFFFFF);
    }

    /** A world-space offset in camera space: x right, y up, z forward. */
    private static double[] toCamera(Vec3 d, double rx, double ry, double rz, double ux, double uy, double uz, double fx, double fy, double fz) {
        return new double[] {
                d.x * rx + d.y * ry + d.z * rz,
                d.x * ux + d.y * uy + d.z * uz,
                d.x * fx + d.y * fy + d.z * fz };
    }

    // The heart from your picture, 9x9. K = black outline, R = bright red, M = mid red, D = dark red.
    private static final String[] HEART = {
        "..KK.KK..",
        ".KRRKRRK.",
        "KRDRRRDRK",
        "KRDDRDDRK",
        "KMRDRDRMK",
        ".KMRRRMK.",
        "..KMRMK..",
        "...KMK...",
        "....K...."
    };
    private static final int BLACK = 0xFF000000;
    private static final int RED = 0xFFFF1313;
    private static final int MID_RED = 0xFFBB1313;
    private static final int DARK_RED = 0xFF600707;
    private static final int EMPTY = 0xFF2A2A2A;
    private static final int PALE = 0xFFFFC8C8;
    private static long lastHealthTime, blinkUntil;
    private static int lastHealth, displayHealth;

    private static void drawSuperLife(GuiGraphicsExtractor g, Minecraft mc) {
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();

        if (DeathCam.isBlind()) g.fill(0, 0, w, h, 0xB0000000); // Blindness: the world goes dark

        int hurt = DeathCam.hurtTicks();
        if (hurt > 0) { // brief red flash when you take damage
            int alpha = Math.min(100, hurt * 10);
            g.fill(0, 0, w, h, (alpha << 24) | 0xC01010);
        }

        // Vanilla's hit animation on the old heart textures: the heart outlines blink white for a second, the hearts you
        // just lost show pale until the blink ends, and the whole bar jitters while you are at two hearts or less.
        long now = mc.level == null ? 0L : mc.level.getGameTime();
        int health = (int) Math.ceil(DeathCam.superHealth());
        if (health < lastHealth && hurt > 0) { lastHealthTime = now; blinkUntil = now + 20; }
        else if (health > lastHealth && hurt > 0) { lastHealthTime = now; blinkUntil = now + 10; }
        if (now - lastHealthTime > 20L) { lastHealth = health; displayHealth = health; lastHealthTime = now; }
        lastHealth = health;
        boolean blink = blinkUntil > now && ((blinkUntil - now) / 3L) % 2L == 1L;
        int hearts = (int) Math.round(DeathCam.superMaxHealth() / 2.0);
        double hp = Math.ceil(DeathCam.superHealth()); // vanilla rounds up: 0.4 health is still half a heart
        int x0 = w / 2 - 91;
        int y0 = h - 39;
        boolean shake = health <= 4;
        for (int i = 0; i < hearts; i++) {
            double filled = Math.max(0, Math.min(2, hp - i * 2)); // 0, 1 (half) or 2 (full)
            int redCols = filled >= 2 ? 9 : filled >= 1 ? 5 : 0;
            int paleCols = 0;
            if (blink) { // the part of this heart you had a moment ago
                double before = Math.max(0, Math.min(2, displayHealth - i * 2));
                paleCols = before >= 2 ? 9 : before >= 1 ? 5 : 0;
            }
            int rowY = y0 - (i / 10) * 10; // more than ten hearts (Health Boost) wrap onto a row above
            int y = shake ? rowY + (int) (Math.random() * 2.0) : rowY;
            drawHeart(g, x0 + (i % 10) * 8, y, redCols, paleCols, blink);
        }
        // Absorption: golden hearts on the rows above your health
        double absorb = DeathCam.superAbsorb();
        if (absorb > 0.0) {
            int goldHearts = (int) Math.ceil(absorb / 2.0);
            int firstRow = (hearts + 9) / 10;
            for (int i = 0; i < goldHearts; i++) {
                boolean half = i == goldHearts - 1 && absorb - i * 2 < 2.0;
                drawArt(g, HEART, x0 + (i % 10) * 8, y0 - (firstRow + i / 10) * 10, 0, half ? 5 : 9, DeathCamHud::goldHeart);
            }
        }
        drawEffects(g, mc, w);
        // The reload indicator is the game's own now (see DeathCam#tickAttackRecharge).
        // the hunger bar is vanilla's own now (see DeathCam#syncFoodData)
        // The hotbar and the drowning bubbles are vanilla's own now (see ReanimateHudMixin and DeathCam#endTick).
    }

    // ---- shared drawing helper ------------------------------------------------------------------------

    private interface Shade { int at(char ch, boolean filled); }

    // Air bubbles, drawn after the vanilla look: black outline, bright blue ring with lighter right/bottom edge,
    // dark blue middle, white highlight top left. Burst slots are small dark circles.
    /** Draws a 9x9 pixel picture. Columns from fromCol on (up to toCol) are "filled"; the rest use the empty look. */
    private static void drawArt(GuiGraphicsExtractor g, String[] art, int x, int y, int fromCol, int toCol, Shade shade) {
        for (int row = 0; row < art.length; row++) {
            String line = art[row];
            int col = 0;
            while (col < line.length()) {
                char ch = line.charAt(col);
                if (ch == '.') { col++; continue; }
                boolean filled = col >= fromCol && col < toCol;
                int color = shade.at(ch, filled);
                int start = col;
                while (col < line.length() && line.charAt(col) != '.'
                        && shade.at(line.charAt(col), col >= fromCol && col < toCol) == color) col++;
                g.fill(x + start, y + row, x + col, y + row + 1, color);
            }
        }
    }

    /** redCols = columns (from the left) shown red; paleCols = extra columns shown pale (hearts just lost); the rest are empty. */
    static void drawHeart(GuiGraphicsExtractor g, int x, int y, int redCols, int paleCols, boolean flash) {
        int empty = flash ? 0xFFFFFFFF : EMPTY;
        for (int row = 0; row < HEART.length; row++) {
            String line = HEART[row];
            for (int col = 0; col < line.length(); col++) {
                char ch = line.charAt(col);
                if (ch == '.') continue;
                int color = col < redCols ? colorOf(ch, true, empty) : (col < paleCols && ch != 'K' ? PALE : colorOf(ch, false, empty));
                g.fill(x + col, y + row, x + col + 1, y + row + 1, color);
            }
        }
    }

    /** The spectated player's hearts, drawn where vanilla draws yours (their health and absorption are synced to us). */
    private static void drawSpectatedHearts(GuiGraphicsExtractor g, Minecraft mc, net.minecraft.world.entity.LivingEntity t) {
        int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        double hp = Math.max(0.0, t.getHealth()), max = Math.max(2.0, t.getMaxHealth()), absorb = Math.max(0.0, t.getAbsorptionAmount());
        int hearts = (int) Math.ceil(max / 2.0);
        int x0 = w / 2 - 91, y0 = h - 39;
        boolean shake = hp <= 4.0 && hp > 0.0;
        for (int i = 0; i < hearts; i++) {
            double filled = Math.max(0, Math.min(2, hp - i * 2));
            int redCols = filled >= 2 ? 9 : filled >= 1 ? 5 : 0;
            int rowY = y0 - (i / 10) * 10;
            drawHeart(g, x0 + (i % 10) * 8, shake ? rowY + (int) (Math.random() * 2.0) : rowY, redCols, 0, false);
        }
        if (absorb > 0.0) {
            int gold = (int) Math.ceil(absorb / 2.0), firstRow = (hearts + 9) / 10;
            for (int i = 0; i < gold; i++) {
                boolean half = i == gold - 1 && absorb - i * 2 < 2.0;
                drawArt(g, HEART, x0 + (i % 10) * 8, y0 - (firstRow + i / 10) * 10, 0, half ? 5 : 9, DeathCamHud::goldHeart);
            }
        }
    }

    /** An empty experience bar with level 0 where vanilla draws it (the spectated player's XP is not synced to us, so it is not guessed). */
    private static void drawSpectatedXp(GuiGraphicsExtractor g, Minecraft mc) {
        int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        int x = w / 2 - 91, y = h - 29;
        if (!sprite(g, "hud/experience_bar_background", x, y, 182, 5)) { // the game's own bar; a plain one only if it cannot be drawn
            g.fill(x - 1, y - 1, x + 183, y + 6, 0xFF000000);
            g.fill(x, y, x + 182, y + 5, 0xFF3A3A3A);
            g.fill(x, y, x + 182, y + 1, 0xFF555555);
        }
        String lvl = "0";
        int tx = w / 2 - mc.font.width(lvl) / 2, ty = h - 35;
        g.text(mc.font, lvl, tx + 1, ty, 0xFF000000, false);
        g.text(mc.font, lvl, tx - 1, ty, 0xFF000000, false);
        g.text(mc.font, lvl, tx, ty + 1, 0xFF000000, false);
        g.text(mc.font, lvl, tx, ty - 1, 0xFF000000, false);
        g.text(mc.font, lvl, tx, ty, 0xFF80FF20, false);
    }

    /** What the player you are spectating holds: their name, the item's name and both hands as item icons. */
    private static void drawSpectated(GuiGraphicsExtractor g, Minecraft mc) {
        var target = DeathCam.spectated();
        int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        net.minecraft.world.item.ItemStack main = target.getMainHandItem(), off = target.getOffhandItem();
        String name = "Spectating " + target.getName().getString();
        String item = main.isEmpty() ? "Empty hand" : main.getHoverName().getString();
        drawSpectatedHearts(g, mc, target);
        drawSpectatedXp(g, mc);
        int cx = w / 2, y = h - 92;
        // what is near them: the closest other player and how far away, plus where they sit in the cycle list
        String near = "";
        double nd = 1.0E9;
        String nn = "";
        if (mc.level != null) {
            for (var p : mc.level.players()) {
                if (p == target || p == mc.player || p.isRemoved()) continue;
                double dd = p.distanceToSqr(target);
                if (dd < nd && !p.getName().getString().equals(mc.player == null ? "" : mc.player.getName().getString())) { nd = dd; nn = p.getName().getString(); }
            }
        }
        String idx = DeathCam.spectateIndex(mc);
        near = String.format(java.util.Locale.ROOT, "HP %.1f", target.getHealth()) + (nn.isEmpty() ? "" : "  |  " + nn + " " + String.format(java.util.Locale.ROOT, "%.1f", Math.sqrt(nd)) + " m")
                + (idx.isEmpty() ? "" : "  |  " + idx);
        int tw = Math.max(Math.max(mc.font.width(name), mc.font.width(item)), mc.font.width(near));
        g.fill(cx - tw / 2 - 6, y - 4, cx + tw / 2 + 6, y + 33, 0x90000000);
        g.text(mc.font, near, cx - mc.font.width(near) / 2, y + 22, 0xFFB0D8FF, true);
        // their armor (the server does tell us this), with durability bars
        net.minecraft.world.entity.EquipmentSlot[] slots = { net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
                net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET };
        int ax = cx - slots.length * 9;
        for (int i = 0; i < slots.length; i++) {
            net.minecraft.world.item.ItemStack st = target.getItemBySlot(slots[i]);
            if (st.isEmpty()) continue;
            g.item(st, ax + i * 18, y - 24);
            g.itemDecorations(mc.font, st, ax + i * 18, y - 24);
        }
        g.text(mc.font, name, cx - mc.font.width(name) / 2, y, 0xFFFFFFFF, true);
        g.text(mc.font, item, cx - mc.font.width(item) / 2, y + 11, main.isEmpty() ? 0xFFAAAAAA : 0xFFFFE080, true);
        // previous / next player arrows on either side of the hotbar, with the keys that do it
        var pk = DeathCam.prevPlayerKey();
        var nk = DeathCam.nextPlayerKey();
        if (pk != null && nk != null) {
            String l = "< " + pk.getTranslatedKeyMessage().getString(), r = nk.getTranslatedKeyMessage().getString() + " >";
            int ay = h - 19;
            int lx = cx - 91 - 6 - mc.font.width(l), rx = cx + 91 + 6;
            g.fill(lx - 3, ay - 3, lx + mc.font.width(l) + 3, ay + 11, 0x90000000);
            g.fill(rx - 3, ay - 3, rx + mc.font.width(r) + 3, ay + 11, 0x90000000);
            g.text(mc.font, l, lx, ay, 0xFFFFE080, true);
            g.text(mc.font, r, rx, ay, 0xFFFFE080, true);
        }
    }

    private static int goldHeart(char ch, boolean filled) {
        if (ch == 'K') return BLACK;
        if (!filled) return EMPTY;
        return switch (ch) {
            case 'M' -> 0xFFC49A00;
            case 'D' -> 0xFF7A5A00;
            default -> 0xFFF2C800;
        };
    }

    /** The potion-effect list, top right like vanilla: a colour chip, the name with its level, and the time left. */
    private static java.lang.reflect.Method spriteMethod;
    private static Object guiPipeline;
    private static boolean spriteLooked, spriteBroken;

    /** Draws one of the game's own GUI sprites (the potion icons). Returns false if this version's drawing call was not found. */
    private static boolean sprite(GuiGraphicsExtractor g, String path, int x, int y, int size, float alpha) {
        return sprite(g, path, x, y, size, size);
    }

    private static boolean sprite(GuiGraphicsExtractor g, String path, int x, int y, int sw, int sh) {
        if (spriteBroken) return false;
        try {
            if (!spriteLooked) {
                spriteLooked = true;
                try { guiPipeline = Class.forName("net.minecraft.client.renderer.RenderPipelines").getField("GUI_TEXTURED").get(null); }
                catch (ReflectiveOperationException | RuntimeException e) { guiPipeline = null; }
                for (java.lang.reflect.Method m : g.getClass().getMethods()) {
                    Class<?>[] t = m.getParameterTypes();
                    if (m.getName().equals("blitSprite") && t.length == 6 && t[1].getSimpleName().equals("Identifier") && t[2] == int.class) { spriteMethod = m; break; }
                }
            }
            if (spriteMethod == null || guiPipeline == null) { spriteBroken = true; return false; }
            Object id = net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", path);
            spriteMethod.invoke(g, guiPipeline, id, x, y, sw, sh);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            spriteBroken = true;
            return false;
        }
    }

    /** Potion effects the way vanilla shows them: the game's own icon on its own background, top right (good on the top row). */
    private static void drawEffects(GuiGraphicsExtractor g, Minecraft mc, int w) {
        java.util.List<DeathCam.EffectLine> lines = DeathCam.effectLines();
        if (lines.isEmpty()) return;
        boolean dim = (System.currentTimeMillis() / 300L) % 2L == 0L;
        int good = 0, bad = 0;
        boolean usedSprites = true;
        for (DeathCam.EffectLine line : lines) {
            int slot = line.good ? good++ : bad++;
            int x = w - 25 * (slot + 1), y = line.good ? 1 : 26;
            if (!(sprite(g, "hud/effect_background", x, y, 24, 1.0F) && sprite(g, "mob_effect/" + line.id, x + 3, y + 3, 18, 1.0F))) { usedSprites = false; break; }
            if (line.expiring && dim) g.fill(x + 3, y + 3, x + 21, y + 21, 0x60000000); // vanilla blinks an effect that is about to run out
            String t = line.time;
            g.text(mc.font, t, x + 12 - mc.font.width(t) / 2, y + 25 - 6, 0xFFFFFFFF, true);
        }
        if (usedSprites) return;
        int y = 6; // fallback: the old text list
        for (DeathCam.EffectLine line : lines) {
            int tw = mc.font.width(line.text);
            int x1 = w - 6, x0 = x1 - tw - 15;
            g.fill(x0, y, x1, y + 13, 0x90000000);
            g.fill(x0 + 3, y + 3, x0 + 10, y + 10, 0xFF000000);
            g.fill(x0 + 4, y + 4, x0 + 9, y + 9, 0xFF000000 | line.rgb);
            int color = line.expiring && dim ? 0xFF909090 : line.good ? 0xFFFFFFFF : 0xFFFFB4B4;
            g.text(mc.font, line.text, x0 + 13, y + 3, color, true);
            y += 15;
        }
    }

    private static int colorOf(char ch, boolean filled, int empty) {
        if (ch == 'K') return BLACK;
        if (!filled) return empty;
        return switch (ch) {
            case 'M' -> MID_RED;
            case 'D' -> DARK_RED;
            default -> RED;
        };
    }
}
