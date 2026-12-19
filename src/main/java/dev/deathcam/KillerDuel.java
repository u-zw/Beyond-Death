package dev.deathcam;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Second Chance rematch. While you are alive the mod remembers who hurt you (name, held item, armor): players and mobs,
 * up to three. After you die and switch Second Chance on, a copy of each of them appears around you with their skin and
 * gear and fights you. It
 * exists only on your screen: the real player is not affected, nothing is sent to the server, and you cannot be hurt
 * for real. The copy's attacks use the same Second Chance damage as any mob; your hits on it use your Second Chance gear.
 */
public final class KillerDuel {
    private KillerDuel() {}

    private static final int ID = -1_200_000;
    private static int lv() { return Math.max(0, Math.min(3, DeathCamConfig.rematchLevel)); } // 0 low .. 3 extreme
    private static int startDelay() { return new int[] { 100, 80, 60, 20 }[lv()]; } // time to get ready
    private static final int MAX_FOES = 3;
    private static final java.util.Set<String> NEVER = java.util.Set.of("ender_dragon", "wither", "warden", "elder_guardian", "giant");

    /** What was seen of one attacker. */
    private static final class Snap {
        UUID uuid;
        String name;
        ItemStack main = ItemStack.EMPTY, off = ItemStack.EMPTY;
        ItemStack[] armor = { ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY };
        net.minecraft.world.entity.EntityType<?> type;
        long seen;
        boolean crystals; // they were seen holding end crystals
        boolean shield, pearl, splash;
        int bow;          // 1 = bow, 2 = crossbow seen
        int heal;         // 1 = seen holding a golden apple, 2 = an enchanted one
        Object skin;      // the real skin, taken from the live player
        boolean player;   // a player (otherwise a mob)
    }

    /** One copy that fights you. */
    private static final class Foe {
        LivingEntity e;
        boolean mob, creeper, useCrystals, beaten;
        boolean provoked; // you hit it before the countdown ended: it fights now
        int fuse, attackCooldown, strafeTicks, strafeSign = 1, crystalId, crystalCooldown;
        long crystalFire, jumpTime;
        double hx, hz, vy;
        Vec3 lastSet = Vec3.ZERO;
        boolean swingWasCrit, whiffNext; // whiffNext: the swing in progress is a miss (it hits for nothing)
        double skill = 0.5, critChance = 1.0, strafeScale = 1.0; // from scouting (neutral when nothing was watched)
        boolean shield, blocking, pearl, hasBow, splash;
        int blockTicks, shieldDown, bowKind, bowCooldown, pearlCooldown, potUses, drawTicks;
        int healKind, healUses, eatTicks, retreat, retreatCooldown, regenTimer;
        double regenLeft;
        ItemStack realMain = ItemStack.EMPTY; // what it holds when not handling a crystal
        int totems; // Totems of Undying it was seen holding (main hand and off hand); each one saves it once
        float noiseYaw, noisePitch;  // slow wobble in its aim
        double wantDist = 2.5;       // the fighting distance it is holding for now
        int wantTicks;
        int tap, aimedFor; boolean sprintHit;           // whether its next hit is a sprinting one
        long lastSwing;
        float charge = 1.0F;         // how charged its current swing is (an early swing hits for less)
    }

    private static final java.util.Map<UUID, Snap> seen = new java.util.LinkedHashMap<>(); // attackers while you are alive
    private static java.util.List<Snap> frozen = null;                                      // taken when you died
    private static final java.util.List<Foe> foes = new java.util.ArrayList<>();
    private static boolean spawnedThisLife;
    private static boolean noCopies; // Second Chance started on its own (Extras button): the extra life without anyone to fight
    private static int deadWait; // ticks spent dead looking for the killer
    private static int causeSeqAlive; // death-message counter as of the last tick you were alive
    private static long spawnTime;
    private static int shownSec; // the countdown number on screen (0 = no countdown running)
    private static String fightNames = "";
    private static double meX, meZ, meVX, meVZ; // your recent movement, to aim ahead of you
    private static final java.util.ArrayDeque<double[]> meTrail = new java.util.ArrayDeque<>(); // where you were, newest first
    private static java.lang.reflect.Method lastHurtBy;
    private static boolean lastHurtByLooked;
    private static final java.util.Random rng = new java.util.Random();

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(KillerDuel::tick);
    }

    /** True when something hurt you recently (or a copy is already fighting), so a rematch has someone to fight. */
    /** The player who most recently hurt you (known once you have died), or null. */
    public static String killerName() {
        java.util.List<Snap> f = frozen;
        return f != null && !f.isEmpty() && f.get(0).player ? f.get(0).name : null;
    }

    /** Whoever (or whatever) hurt you last: its id and whether it is a player. Null when nothing is known. */
    public static UUID killerId() {
        java.util.List<Snap> f = frozen;
        return f != null && !f.isEmpty() ? f.get(0).uuid : null;
    }

    public static boolean killerIsPlayer() {
        java.util.List<Snap> f = frozen;
        return f != null && !f.isEmpty() && f.get(0).player;
    }

    public static boolean noCopies() { return noCopies; }
    public static void setNoCopies(boolean on) { noCopies = on; }

    public static boolean hasFoes() {
        if (!foes.isEmpty()) return true;
        if (frozen != null && !frozen.isEmpty()) return true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        long now = mc.level.getGameTime();
        for (Snap s : seen.values()) if (now - s.seen <= 200) return true;
        return false;
    }

    /** The first copy, or null when there is none. */
    public static Entity entity() { return foes.isEmpty() ? null : foes.get(0).e; }
    public static boolean owns(Entity e) {
        if (e == null) return false;
        for (Foe f : foes) if (f.e == e) return true;
        return false;
    }

    private static Foe foeOf(Entity e) {
        for (Foe f : foes) if (f.e == e) return f;
        return null;
    }

    // ---- who hurt me ------------------------------------------------------------------------------------------

    private static LivingEntity lastAttacker(Minecraft mc) {
        if (!lastHurtByLooked) {
            lastHurtByLooked = true;
            try { lastHurtBy = LivingEntity.class.getMethod("getLastHurtByMob"); } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
        if (lastHurtBy == null) return null;
        try { return (LivingEntity) lastHurtBy.invoke(mc.player); } catch (ReflectiveOperationException | RuntimeException e) { lastHurtBy = null; return null; }
    }

    private static void note(Minecraft mc, LivingEntity who) {
        long now = mc.level.getGameTime();
        Snap old = seen.get(who.getUUID());
        if (old != null && now - old.seen < 4) return; // copy gear every few ticks only
        Snap s = snap(mc, who, old);
        seen.remove(s.uuid); // newest last
        seen.put(s.uuid, s);
    }

    private static Snap snap(Minecraft mc, LivingEntity who, Snap old) {
        long now = mc.level.getGameTime();
        Snap s = new Snap();
        s.uuid = who.getUUID();
        s.type = who.getType();
        s.player = who instanceof Player;
        if (who instanceof net.minecraft.client.player.AbstractClientPlayer acp) {
            try { s.skin = acp.getSkin(); } catch (RuntimeException ignored) { }
        }
        if (s.skin == null && old != null) s.skin = old.skin;
        s.name = who.getName().getString();
        s.main = who.getMainHandItem().copy();
        s.off = who.getOffhandItem().copy();
        s.armor[0] = who.getItemBySlot(EquipmentSlot.HEAD).copy();
        s.armor[1] = who.getItemBySlot(EquipmentSlot.CHEST).copy();
        s.armor[2] = who.getItemBySlot(EquipmentSlot.LEGS).copy();
        s.armor[3] = who.getItemBySlot(EquipmentSlot.FEET).copy();
        s.seen = now;
        boolean cr = s.main.is(net.minecraft.world.item.Items.END_CRYSTAL) || s.off.is(net.minecraft.world.item.Items.END_CRYSTAL);
        s.crystals = cr || (old != null && old.crystals);
        s.heal = old == null ? 0 : old.heal;
        s.shield = old != null && old.shield; s.pearl = old != null && old.pearl; s.splash = old != null && old.splash; s.bow = old == null ? 0 : old.bow;
        for (ItemStack h : new ItemStack[] { s.main, s.off }) {
            if (h.is(net.minecraft.world.item.Items.SHIELD)) s.shield = true;
            if (h.is(net.minecraft.world.item.Items.ENDER_PEARL)) s.pearl = true;
            if (h.is(net.minecraft.world.item.Items.SPLASH_POTION)) s.splash = true;
            if (h.is(net.minecraft.world.item.Items.BOW)) s.bow = Math.max(s.bow, 1);
            if (h.is(net.minecraft.world.item.Items.CROSSBOW)) s.bow = 2;
        }
        if (s.main.is(net.minecraft.world.item.Items.ENCHANTED_GOLDEN_APPLE) || s.off.is(net.minecraft.world.item.Items.ENCHANTED_GOLDEN_APPLE)) s.heal = 2;
        else if (s.heal == 0 && (s.main.is(net.minecraft.world.item.Items.GOLDEN_APPLE) || s.off.is(net.minecraft.world.item.Items.GOLDEN_APPLE))) s.heal = 1;
        return s;
    }

    // ---- practice: players seen recently, any of whom you can fight a copy of --------------------------------
    private static final java.util.LinkedHashMap<UUID, Snap> recent = new java.util.LinkedHashMap<>();
    private static boolean practiceOn;

    public record Entry(UUID id, String name, int skill) { }

    /** Players seen near you lately, newest first; skill is a percentage, or -1 when not enough was watched. */
    public static java.util.List<Entry> recentPlayers() {
        java.util.List<Entry> out = new java.util.ArrayList<>();
        for (Snap s : recent.values()) {
            double[] r = rate(profs.get(s.uuid));
            out.add(0, new Entry(s.uuid, s.name, r[1] >= 0.3 ? (int) Math.round(r[0] * 100) : -1));
        }
        return out;
    }

    /** Chooses who the next Rematch fights: a copy of this player. */
    public static boolean practice(UUID id) {
        Snap s = recent.get(id);
        if (s == null) return false;
        stop(Minecraft.getInstance()); // any fight in progress ends
        frozen = new java.util.ArrayList<>(java.util.List.of(s));
        practiceOn = true;
        noCopies = false;
        spawnedThisLife = false;
        return true;
    }

    // ---- scouting: while you are near other players, their fighting style is measured (kept in memory only) -------
    private static final class Prof {
        long nearTicks, swings, closeSwings, critSwings, sprintTicks, strafeFlips, lastSeen;
        double lastX, lastY, lastZ;
        int lastSide;
        boolean hadPos;
    }
    private static final java.util.Map<String, Integer> scouted = new java.util.HashMap<>();
    private static final java.util.Map<UUID, Prof> profs = new java.util.HashMap<>();

    /** Skill 0..1 and how sure we are (0..1), from what was watched. */
    private static double[] rate(Prof p) {
        if (p == null || p.nearTicks < 60) return new double[] { 0.5, 0.0 };
        double secs = p.nearTicks / 20.0;
        double cps = p.closeSwings / secs;
        double crit = p.closeSwings > 3 ? (double) p.critSwings / p.closeSwings : 0.0;
        double strafe = p.strafeFlips / secs;
        double sprint = (double) p.sprintTicks / p.nearTicks;
        double skill = 0.30 * Math.min(1.0, crit / 0.5) + 0.25 * Math.min(1.0, strafe / 0.8)
                + 0.20 * Math.min(1.0, sprint / 0.6) + 0.25 * Math.min(1.0, cps / 4.0);
        return new double[] { Math.max(0.0, Math.min(1.0, skill)), Math.min(1.0, p.nearTicks / 400.0) };
    }

    private static void scan(Minecraft mc) {
        long now = mc.level.getGameTime();
        for (Player p : mc.level.players()) {
            if (p == mc.player || p.isRemoved() || owns(p)) continue;
            double d = p.distanceTo(mc.player);
            Prof pr = profs.get(p.getUUID());
            if (d > 24.0) { if (pr != null) pr.hadPos = false; continue; }
            if (pr == null) { if (profs.size() > 60) continue; pr = new Prof(); profs.put(p.getUUID(), pr); }
            pr.lastSeen = now;
            if ((now & 7) == 0 && d <= 24.0) {
                Snap prev = recent.remove(p.getUUID()); // newest last
                recent.put(p.getUUID(), snap(mc, p, prev));
                while (recent.size() > 12) recent.remove(recent.keySet().iterator().next());
            }
            double vx = pr.hadPos ? p.getX() - pr.lastX : 0, vy = pr.hadPos ? p.getY() - pr.lastY : 0, vz = pr.hadPos ? p.getZ() - pr.lastZ : 0;
            pr.lastX = p.getX(); pr.lastY = p.getY(); pr.lastZ = p.getZ(); pr.hadPos = true;
            if (d > 8.0) continue; // only a fight-sized distance says anything about style
            pr.nearTicks++;
            if (p.isSprinting()) pr.sprintTicks++;
            if (p.swinging && p.swingTime == 0) {
                pr.swings++;
                if (d < 5.0) {
                    pr.closeSwings++;
                    if (!p.onGround() && vy < -0.02) pr.critSwings++; // swung while falling: a jump-crit
                }
            }
            double sp = Math.sqrt(vx * vx + vz * vz);
            if (sp > 0.06 && d < 6.0) { // circling: the side it moves relative to the line to you flips
                double tx = mc.player.getX() - p.getX(), tz = mc.player.getZ() - p.getZ();
                int side = (vx * tz - vz * tx) > 0 ? 1 : -1;
                if (pr.lastSide != 0 && side != pr.lastSide) pr.strafeFlips++;
                pr.lastSide = side;
            }
        }
        if ((now & 255) == 0) { profs.values().removeIf(x -> now - x.lastSeen > 12000); recent.values().removeIf(x -> now - x.seen > 12000); }
    }

    private static void observe(Minecraft mc) {
        if (DeathCamConfig.extras) scan(mc);
        LivingEntity a = lastAttacker(mc);
        if (a != null && a != mc.player && !a.isRemoved() && !owns(a)) note(mc, a); // a player or a mob
        if (mc.player.hurtTime > 0) { // also the nearest player who is swinging right now
            Player best = null;
            double bd = 49.0;
            for (Player p : mc.level.players()) {
                if (p == mc.player || p.isRemoved() || !p.swinging || owns(p)) continue;
                double d = p.distanceToSqr(mc.player);
                if (d < bd) { bd = d; best = p; }
            }
            if (best != null && best != a) note(mc, best);
        }
        long now = mc.level.getGameTime();
        seen.values().removeIf(s -> now - s.seen > 200); // only the last 10 seconds count
    }

    // ---- per tick ---------------------------------------------------------------------------------------------

    private static void tick(Minecraft mc) {
        try {
            tickInner(mc);
        } catch (RuntimeException e) {
            System.err.println("[deathcam] killer duel stopped: " + e);
            stop(mc);
        }
    }

    private static void tickInner(Minecraft mc) {
        if (mc.player == null || mc.level == null) { seen.clear(); recent.clear(); profs.clear(); frozen = null; practiceOn = false; stop(mc); wins = 0; losses = 0; return; }
        if (!DeathCamConfig.extras) { // Extras off: no scouting, no copies, nothing kept
            if (DeathCam.isSuperLife()) DeathCam.setSuperLife(false);
            if (!foes.isEmpty()) stop(mc);
            recent.clear(); profs.clear(); practiceOn = false;
            seen.clear(); frozen = null; return;
        }
        if (foes.isEmpty()) sweep(mc);
        if (!arrows.isEmpty()) cleanArrows(mc, false);
        if (!mc.player.isDeadOrDying()) { // alive: keep watching who hurts you; drop any leftover copy
            frozen = null;
            practiceOn = false;
            if (!foes.isEmpty()) stop(mc);
            spawnedThisLife = false;
            causeSeqAlive = DeathCam.deathCauseSeq(); // a death message stored after this is from the death that follows
            deadWait = 0;
            observe(mc);
            return;
        }
        if (frozen == null) { // died: the attackers of the last 10 seconds, newest first, at most three
            long now = mc.level.getGameTime();
            java.util.List<Snap> list = new java.util.ArrayList<>();
            for (Snap s : seen.values()) if (now - s.seen <= 200) list.add(0, s);
            frozen = list.size() > MAX_FOES ? new java.util.ArrayList<>(list.subList(0, MAX_FOES)) : list;
        }
        if (frozen.isEmpty() && foes.isEmpty() && !spawnedThisLife) findKillerFromDeath(mc); // nothing was seen while alive (a ranged or one-hit death)
        if (!DeathCamConfig.extras) return; // (the killer is known now; that is all a clip needs)
        if (!DeathCam.isSuperLife() || (!DeathCamConfig.fightKiller && !practiceOn)) {
            if (!foes.isEmpty()) stop(mc);
            if (!DeathCam.isSuperLife()) spawnedThisLife = false;
            return;
        }
        Entity me = DeathCam.duelPuppet();
        if (foes.isEmpty() && !spawnedThisLife && !frozen.isEmpty() && !noCopies && me != null) spawn(mc);
        if (foes.isEmpty() || me == null) return;
        countdown(mc);

        // your own speed (smoothed), so the copies lead their aim and their chase
        meVX = meVX * 0.6 + (me.getX() - meX) * 0.4;
        meVZ = meVZ * 0.6 + (me.getZ() - meZ) * 0.4;
        meX = me.getX(); meZ = me.getZ();
        meTrail.addFirst(new double[] { me.getX(), me.getY(), me.getZ() });
        while (meTrail.size() > 8) meTrail.removeLast();

        java.util.Iterator<Foe> it = foes.iterator();
        while (it.hasNext()) {
            Foe f = it.next();
            if (!think(mc, f, me)) { dispose(mc, f); it.remove(); }
        }
    }

    /** True when the death message names this entity (whole-word match, so \"Bat\" does not match \"Battle\"). */
    private static boolean mentions(String msg, String name) {
        if (msg == null || name == null || name.isEmpty()) return false;
        return java.util.regex.Pattern.compile("(?<![A-Za-z0-9_])" + java.util.regex.Pattern.quote(name) + "(?![A-Za-z0-9_])",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(msg).find();
    }

    /**
     * Nothing was recorded while you were alive (an arrow from far away, a hit that killed you in one go, a kill on the
     * very tick you died). Find the killer from the death message instead: a player or mob it names that is loaded near
     * you, or failing that a player swinging right next to you. Tried again every tick until the message arrives.
     */
    private static void findKillerFromDeath(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        String msg = DeathCam.deathCauseSeq() != causeSeqAlive ? DeathCam.deathCause() : ""; // ignore the previous death's message
        LivingEntity best = null;
        double bd = Double.MAX_VALUE;
        if (msg != null && !msg.isEmpty()) {
            for (Player p : mc.level.players()) {
                if (p == mc.player || p.isRemoved() || owns(p)
                        || !(mentions(msg, p.getName().getString()) || mentions(msg, p.getDisplayName().getString()))) continue;
                double d = p.distanceToSqr(mc.player);
                if (d < bd) { bd = d; best = p; }
            }
            if (best == null) {
                for (Entity e : mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(48.0))) {
                    if (!(e instanceof LivingEntity le) || e instanceof Player || le.isRemoved() || owns(le)
                            || !mentions(msg, le.getName().getString())) continue;
                    double d = le.distanceToSqr(mc.player);
                    if (d < bd) { bd = d; best = le; }
                }
            }
        }
        if (best == null && (msg == null || msg.isEmpty()) && ++deadWait < 20) return; // wait a moment for the death message before guessing
        if (best == null) {
            for (Player p : mc.level.players()) {
                if (p == mc.player || p.isRemoved() || owns(p) || !p.swinging) continue;
                double d = p.distanceToSqr(mc.player);
                if (d < 100.0 && d < bd) { bd = d; best = p; }
            }
        }
        if (best == null && msg != null) { // the message blames someone ("blown up by", "shot by"...) or a crystal, but no loaded player has that name (nicknames, display names): the nearest player
            String m = msg.toLowerCase();
            if (m.contains(" by ") || m.contains("crystal") || m.contains("blew up") || m.contains("blown up")) {
                for (Player p : mc.level.players()) {
                    if (p == mc.player || p.isRemoved() || owns(p)) continue;
                    double d = p.distanceToSqr(mc.player);
                    if (d < 576.0 && d < bd) { bd = d; best = p; } // within 24 blocks
                }
            }
        }
        if (best != null) frozen.add(0, snap(mc, best, seen.get(best.getUUID())));
    }

    // ---- the copies -------------------------------------------------------------------------------------------

    private static void spawn(Minecraft mc) {
        spawnedThisLife = true;
        Entity me = DeathCam.duelPuppet();
        scouted.clear();
        StringBuilder names = new StringBuilder();
        for (Snap s : frozen) {
            if (foes.size() >= MAX_FOES) break;
            Foe f = make(mc, s, me, foes.size());
            if (f == null) continue;
            foes.add(f);
            if (names.length() > 0) names.append(" + ");
            names.append(s.name);
            if (scouted.containsKey(s.name)) names.append(" [skill ").append(scouted.get(s.name)).append("%]");
        }
        spawnTime = mc.level.getGameTime();
        fightNames = names.toString();
        shownSec = (int) Math.ceil(startDelay() / 20.0);
        if (!foes.isEmpty()) mc.gui.hud.setOverlayMessage(Component.literal("Rematch: " + fightNames + " starts in " + shownSec), false);
    }

    /** The real countdown: the seconds left until the copies start, ending in "Fight!" (also when you hit one first). */
    private static void countdown(Minecraft mc) {
        if (shownSec <= 0) return;
        long left = startDelay() - (mc.level.getGameTime() - spawnTime);
        boolean waiting = false;
        for (Foe f : foes) if (!f.provoked) { waiting = true; break; }
        if (left > 0 && waiting) {
            int sec = (int) Math.ceil(left / 20.0);
            if (sec != shownSec) {
                shownSec = sec;
                mc.gui.hud.setOverlayMessage(Component.literal("Rematch: " + fightNames + " starts in " + sec), false);
            }
        } else {
            shownSec = 0;
            mc.gui.hud.setOverlayMessage(Component.literal("Fight!"), false);
        }
    }

    /** You hit this copy: if the countdown is still running it starts fighting now. */
    public static void provoke(LivingEntity c) {
        if (!owns(c)) return;
        for (Foe f : foes) if (f.e == c) f.provoked = true;
    }

    private static Foe make(Minecraft mc, Snap s, Entity me, int index) {
        boolean player = s.player || s.type == null;
        String path = player ? "player" : BuiltInRegistries.ENTITY_TYPE.getKey(s.type).getPath();
        if (NEVER.contains(path)) return null; // too big to fight like this
        LivingEntity c;
        if (player) {
            RemotePlayer rp = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), s.name));
            GhostPeers.lendSkin(rp, s.uuid);
            GhostPeers.lendSkinObject(rp, s.skin);
            DeathCam.showAllSkinLayers(rp); // jacket, sleeves, hat...
            c = rp;
        } else {
            Entity made = s.type.create(mc.level, net.minecraft.world.entity.EntitySpawnReason.SPAWN_ITEM_USE);
            if (!(made instanceof LivingEntity le)) return null;
            c = le;
            if (c instanceof net.minecraft.world.entity.Mob m) { m.setNoAi(true); m.setAggressive(true); } // the server runs no AI for it: we drive it
        }
        c.setId(ID - index);
        c.setHealth(c.getMaxHealth()); // a fresh client entity starts at 1 health: give it its full health bar
        c.setGlowingTag(true); // red outline (the colour comes from EntityMixin)
        c.setItemSlot(EquipmentSlot.MAINHAND, s.main.copy());
        c.setItemSlot(EquipmentSlot.OFFHAND, s.off.copy());
        c.setItemSlot(EquipmentSlot.HEAD, s.armor[0].copy());
        c.setItemSlot(EquipmentSlot.CHEST, s.armor[1].copy());
        c.setItemSlot(EquipmentSlot.LEGS, s.armor[2].copy());
        c.setItemSlot(EquipmentSlot.FEET, s.armor[3].copy());
        // a free spot a few blocks away from you (each copy starts on a different side)
        double[][] spots = { { 6, 0 }, { -6, 0 }, { 0, 6 }, { 0, -6 }, { 4, 4 }, { -4, -4 }, { 4, -4 }, { -4, 4 }, { 3, 0 } };
        boolean placed = false;
        for (int k = 0; k < spots.length && !placed; k++) {
            double[] o = spots[(k + index * 3) % spots.length];
            c.setPos(me.getX() + o[0], me.getY() + 0.1, me.getZ() + o[1]);
            if (mc.level.noCollision(c)) placed = true;
        }
        if (!placed) c.setPos(me.getX() + 3 + index, me.getY() + 0.1, me.getZ());
        c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ();
        mc.level.addEntity(c);
        Foe f = new Foe();
        f.e = c;
        f.mob = !player;
        f.creeper = path.equals("creeper");
        if (player) {
            double[] r = rate(profs.get(s.uuid));
            double k = (r[0] - 0.5) * r[1]; // -0.5..0.5, faded by how long it was watched
            f.skill = 0.5 + k;
            f.critChance = Math.max(0.08, Math.min(0.7, new double[] { 0.0, 0.18, 0.28, 0.9 }[lv()] * (0.6 + 0.8 * (0.5 + k)))); // recorded players crit on about a quarter of their hits
            f.strafeScale = Math.max(0.5, Math.min(1.6, 1.0 - k * 1.2)); // a skilled strafer changes direction sooner
            if (r[1] >= 0.3) scouted.put(s.name, (int) Math.round(r[0] * 100));
        }
        if (player && lv() >= 1) {
            f.shield = s.shield; f.pearl = s.pearl; f.bowKind = s.bow; f.hasBow = s.bow > 0;
            f.splash = s.splash; f.potUses = s.splash ? 3 : 0;
            f.bowCooldown = 60; f.pearlCooldown = 300;
            if (f.shield && c.getOffhandItem().isEmpty()) c.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(net.minecraft.world.item.Items.SHIELD));
        }
        f.healKind = player && lv() >= 1 ? s.heal : 0;
        f.healUses = f.healKind == 2 ? 1 : f.healKind == 1 ? 2 : 0;
        f.realMain = s.main.copy();
        f.totems = (s.main.is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING) ? 1 : 0) + (s.off.is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING) ? 1 : 0);
        f.useCrystals = player && lv() >= 1 && (s.crystals || DeathCam.deathCause().toLowerCase().contains("crystal"));
        f.crystalCooldown = 40 + index * 20;
        f.strafeSign = index % 2 == 0 ? 1 : -1;
        return f;
    }

    /** Where you were this many ticks ago: it reacts to what it saw, not to where you are now. */
    private static double[] lagged(int lag, Entity me) {
        int i = 0;
        for (double[] p : meTrail) if (i++ == lag) return p;
        return new double[] { me.getX(), me.getY(), me.getZ() };
    }

    private static float wrap180(float d) {
        while (d > 180.0F) d -= 360.0F;
        while (d < -180.0F) d += 360.0F;
        return d;
    }

    /**
     * Ticks until its next swing. Recorded real players swing with a spread: about 15% a little early, about half timed to the
     * charge, and the rest late or after regrouping (the middle of the gaps is about 14 ticks, the slowest tenth over 25).
     */
    private static int nextSwingGap(ItemStack weapon) {
        int base = cooldownFor(weapon);
        double r = rng.nextDouble();
        int gap;
        if (lv() == 3) return Math.max(4, base + rng.nextInt(2)); // Extreme times every swing to the full charge        if (r < 0.15) gap = base - 3 - rng.nextInt(2);
        else if (r < 0.62) gap = base - 1 + rng.nextInt(3);
        else if (r < 0.82) gap = base + 3 + rng.nextInt(6);
        else gap = base + 8 + rng.nextInt(16);
        return Math.max(4, gap + new int[] { 4, 2, 0, 0 }[lv()]);
    }

    private static int cooldownFor(ItemStack held) {
        String p = held.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(held.getItem()).getPath();
        if (p.endsWith("_sword")) return 13;
        if (p.endsWith("_axe")) return 20;
        if (p.equals("mace")) return 34;
        if (p.equals("trident")) return 18;
        return 6;
    }

    /** Damage multiplier for the swing of this copy that is being resolved now: 1.5 for a falling (critical) hit. */
    public static double hitBonus(Entity attacker) {
        Foe f = foeOf(attacker);
        if (f == null) return 1.0;
        if (f.whiffNext) { f.whiffNext = false; f.swingWasCrit = false; return 0.0; } // a miss: the swing is seen, nothing lands
        double charge = Math.max(0.0, Math.min(1.0, f.charge));
        double b = f.swingWasCrit && charge > 0.9 ? 1.5 : 1.0; // like vanilla, only a (nearly) fully charged swing can crit
        f.swingWasCrit = false;
        return b * (0.2 + 0.8 * charge * charge);               // and an early swing hits for less
    }

    private static int wins, losses;

    /** You died during a rematch. */
    public static void lost() { if (!foes.isEmpty()) losses++; }

    private static void beat(Minecraft mc, Foe f) {
        if (f.beaten) return;
        f.beaten = true;
        boolean all = true;
        for (Foe o : foes) if (!o.beaten) all = false;
        if (all) wins++;
        mc.gui.hud.setOverlayMessage(Component.literal("You beat " + f.e.getName().getString() + "!"), false);
    }

    /** One tick of one copy. Returns false when it is gone and should be forgotten. */
    private static boolean think(Minecraft mc, Foe f, Entity me) {
        LivingEntity c = f.e;
        if (c.isRemoved() || c.level() != mc.level) {
            if (DeathCam.mobDying(c.getId())) beat(mc, f);
            return false;
        }
        if (DeathCam.mobDying(c.getId())) { beat(mc, f); return true; } // you won: it falls over
        if (c.getY() < mc.level.getMinY() - 8) return false;
        long now = mc.level.getGameTime();

        // knockback from your hits arrives as a change of its motion: it reacts by changing its strafe
        Vec3 dm = c.getDeltaMovement();
        if (dm.distanceToSqr(f.lastSet) > 0.01) {
            f.hx = dm.x; f.hz = dm.z; f.vy = dm.y;
            f.strafeSign = f.strafeSign == 0 ? (rng.nextBoolean() ? 1 : -1) : -f.strafeSign;
            f.strafeTicks = 4 + rng.nextInt(8);
            // a jump reset: some real players jump right after a hit to take less knockback
            if (!f.mob && lv() >= 1 && c.onGround() && rng.nextDouble() < 0.04 + 0.16 * f.skill) f.vy = 0.42; // (recorded players jump after about 1 hit in 10)
        }

        boolean ready = f.provoked || now - spawnTime >= startDelay();
        double dx = me.getX() - c.getX(), dz = me.getZ() - c.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        double nx = dist > 1.0E-4 ? dx / dist : 0, nz = dist > 1.0E-4 ? dz / dist : 0;
        if (!f.mob && ready && lv() >= 2) { // practice bots watch whether they are being aimed at, and dodge after a reaction delay
            Vec3 lk = me.getLookAngle();
            double ll = Math.sqrt(lk.x * lk.x + lk.z * lk.z);
            boolean aimed = dist < 5.5 && ll > 0.2 && (lk.x * -nx + lk.z * -nz) / ll > 0.99;
            f.aimedFor = aimed ? f.aimedFor + 1 : 0;
            if (f.aimedFor == (lv() == 2 ? 7 : 3) && rng.nextDouble() < 0.7) {
                f.strafeSign = f.strafeSign == 0 ? (rng.nextBoolean() ? 1 : -1) : -f.strafeSign;
                f.strafeTicks = 5 + rng.nextInt(6);
            }
        }
        double ey;
        float wantYaw, wantPitch, diff;
        if (f.mob) {
            // aim a little ahead of where you are heading
            double ax0 = me.getX() + meVX * 3.0 - c.getX(), az0 = me.getZ() + meVZ * 3.0 - c.getZ();
            ey = me.getY() + 0.9 - (c.getY() + 1.62);
            wantYaw = (float) Math.toDegrees(Math.atan2(-ax0, az0));
            wantPitch = (float) -Math.toDegrees(Math.atan2(ey, Math.sqrt(dx * dx + dz * dz)));
            diff = wrap180(wantYaw - c.getYRot());
            float yaw = c.getYRot() + Math.max(-45.0F, Math.min(45.0F, diff));
            c.setYRot(yaw);
            c.setXRot(Math.max(-60.0F, Math.min(60.0F, wantPitch)));
            c.setYHeadRot(yaw);
            c.setYBodyRot(yaw);
        } else {
            // a player copy sees where you were a couple of ticks ago, its aim wobbles a little and it turns at a human speed
            int lag = (int) Math.max(1, Math.round(new double[] { 4, 3, 2, 1 }[lv()] * (1.3 - f.skill)));
            double[] lagPos = lagged(lag, me);
            double ax0 = lagPos[0] + meVX - c.getX(), az0 = lagPos[2] + meVZ - c.getZ();
            ey = lagPos[1] + 0.9 - (c.getY() + 1.62);
            double hd0 = Math.sqrt(ax0 * ax0 + az0 * az0);
            wantYaw = (float) Math.toDegrees(Math.atan2(-ax0, az0));
            wantPitch = (float) -Math.toDegrees(Math.atan2(ey, Math.max(0.5, hd0)));
            // the recordings showed the copy tracking you to within 1-8 degrees where real players are 15-50 off: the aim now drifts
            // by several degrees (a slow wobble), so some swings really miss, more on the easier levels
            double wob = new double[] { 9.0, 9.0, 7.0, 1.8 }[lv()] * (1.3 - f.skill) / 0.8 / 0.95;
            f.noiseYaw = f.noiseYaw * 0.85F + (float) (rng.nextGaussian() * wob * 0.5);
            f.noisePitch = f.noisePitch * 0.85F + (float) (rng.nextGaussian() * wob * 0.35);
            wantYaw += f.noiseYaw;
            wantPitch += f.noisePitch;
            diff = wrap180(wantYaw - c.getYRot());
            // recorded real players turn a few degrees a tick, with flicks up to about 25
            float maxTurn = (float) (new double[] { 14, 18, 22, 40 }[lv()] * (0.8 + 0.4 * f.skill));
            float newYaw = c.getYRot() + Math.max(-maxTurn, Math.min(maxTurn, diff * 0.35F));
            float newPitch = c.getXRot() + Math.max(-maxTurn * 0.6F, Math.min(maxTurn * 0.6F, (wantPitch - c.getXRot()) * 0.3F));
            c.setYRot(newYaw);
            c.setXRot(Math.max(-60.0F, Math.min(60.0F, newPitch)));
            c.setYHeadRot(newYaw);
            c.setYBodyRot(newYaw);
        }

        double ax = 0, az = 0;
        boolean sprint = false;
        boolean ground = c.onGround();
        boolean busy = false; // eating or backing away: no attacking
        if (!f.mob && ready && lv() >= 1) {
            double hpFrac = health(c) / Math.max(1.0F, c.getMaxHealth());
            if (f.regenLeft > 0 && ++f.regenTimer >= 25) { f.regenTimer = 0; double h = Math.min(1.0, f.regenLeft); f.regenLeft -= h; DeathCam.healCopy(mc, c, h); }
            if (f.retreatCooldown > 0) f.retreatCooldown--;
            if (f.eatTicks > 0) {
                busy = true;
                if (++f.eatTicks >= 33) { // finished: regeneration starts, the weapon comes back
                    f.regenLeft += f.healKind == 2 ? 16.0 : 4.0;
                    f.healUses--;
                    f.eatTicks = 0;
                    c.setItemSlot(EquipmentSlot.MAINHAND, f.realMain.copy());
                }
            } else if (f.crystalId == 0 && f.retreat <= 0 && f.healUses > 0 && hpFrac < 0.5 && dist > 5.5) {
                f.eatTicks = 1; // far enough away: eat
                c.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(f.healKind == 2 ? net.minecraft.world.item.Items.ENCHANTED_GOLDEN_APPLE : net.minecraft.world.item.Items.GOLDEN_APPLE));
                busy = true;
            } else if (f.retreat <= 0 && f.retreatCooldown <= 0 && hpFrac < (f.healUses > 0 ? 0.5 : 0.25) && dist < 8.0 && f.crystalId == 0
                    && (f.healUses > 0 || rng.nextDouble() < 0.5)) {
                f.retreat = 50 + rng.nextInt(30); // low on health: back away (to eat, or just to make you chase)
                f.retreatCooldown = 160;
            }
            if (f.retreat > 0) {
                f.retreat--;
                if (c.horizontalCollision || dist < 1.6) f.retreat = 0; // cornered: fight
                else busy = true;
            }
        }
        boolean ranged = false;
        if (!f.mob && ready && lv() >= 1) {
            double hpFrac2 = health(c) / Math.max(1.0F, c.getMaxHealth());
            // shield: raised when you swing at it, an axe knocks it down for 5 seconds
            if (f.shield) {
                if (f.shieldDown > 0) { f.shieldDown--; f.blocking = false; }
                else if (f.blockTicks > 0) {
                    if (--f.blockTicks == 0) { f.blocking = false; try { c.stopUsingItem(); } catch (RuntimeException ignored) { } }
                } else if (f.eatTicks == 0 && dist < 4.5 && me instanceof LivingEntity ml && ml.swinging
                        && f.attackCooldown > 3 && rng.nextDouble() < 0.3 + 0.5 * f.skill) {
                    f.blockTicks = 3 + rng.nextInt(10); // recorded blocks last a median of 7 ticks
                    f.blocking = true;
                    try { c.startUsingItem(InteractionHand.OFF_HAND); } catch (RuntimeException ignored) { }
                }
                if (f.blocking) busy = true;
            }
            // splash healing potion: thrown at its own feet when hurt
            if (f.potUses > 0 && f.eatTicks == 0 && f.crystalId == 0 && hpFrac2 < 0.45 && dist > 3.5 && f.retreat <= 0 && rng.nextInt(10) == 0) {
                f.potUses--;
                c.swing(InteractionHand.MAIN_HAND);
                DeathCam.healCopy(mc, c, 6.0);
                DeathCam.copyBurst(mc, c.position());
            }
            // ender pearl: closes a big gap in one jump (it costs 5 health, like vanilla)
            if (f.pearl && --f.pearlCooldown <= 0 && dist > 16.0 && hpFrac2 > 0.6 && f.eatTicks == 0 && f.crystalId == 0) {
                f.pearlCooldown = 600;
                Vec3 from = c.position();
                double k = Math.max(1.0E-3, dist);
                double tx = me.getX() - dx / k * 3.0, tz = me.getZ() - dz / k * 3.0;
                c.setPos(tx, me.getY() + 0.1, tz);
                if (!mc.level.noCollision(c)) c.setPos(from.x, from.y, from.z);
                else { c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ(); f.hx = f.hz = 0; DeathCam.copyBurst(mc, from); DeathCam.copyBurst(mc, c.position()); DeathCam.hurtCopy(mc, c, 5.0); }
            }
            // bow / crossbow: shoots from a distance instead of running in
            if (f.hasBow && f.eatTicks == 0 && f.crystalId == 0 && f.retreat <= 0 && dist > 9.0 && dist < 26.0) {
                ranged = true;
                ItemStack bowStack = new ItemStack(f.bowKind == 2 ? net.minecraft.world.item.Items.CROSSBOW : net.minecraft.world.item.Items.BOW);
                if (!c.getMainHandItem().is(bowStack.getItem())) c.setItemSlot(EquipmentSlot.MAINHAND, bowStack);
                if (f.bowCooldown > 0) f.bowCooldown--;
                else if (f.drawTicks < (f.bowKind == 2 ? 25 : 20)) f.drawTicks++;
                else {
                    f.drawTicks = 0;
                    f.bowCooldown = 8 + rng.nextInt(20) + new int[] { 20, 10, 4, 0 }[lv()];
                    shootArrow(mc, c, me, f, dist, now);
                }
            } else if (f.drawTicks > 0 || (f.hasBow && c.getMainHandItem().is(net.minecraft.world.item.Items.BOW)) || c.getMainHandItem().is(net.minecraft.world.item.Items.CROSSBOW)) {
                f.drawTicks = 0;
                if (f.eatTicks == 0 && f.crystalId == 0 && !c.getMainHandItem().is(f.realMain.getItem())) c.setItemSlot(EquipmentSlot.MAINHAND, f.realMain.copy());
            }
        }
        if (ranged) busy = true;
        double reach = f.mob ? 2.4 : new double[] { 2.7, 2.9, 3.0, 3.0 }[lv()];
        double speedAttr = f.mob ? Math.max(0.5, Math.min(1.6, c.getAttributeValue(Attributes.MOVEMENT_SPEED) / 0.23)) : 1.0;
        if (ready && f.mob) {
            // mobs just walk straight at you (creepers stop and hiss, then blow up)
            if (f.creeper) {
                if (f.fuse > 0) {
                    if (dist > 7.0) f.fuse = 0; // you got away
                    else if (--f.fuse == 0) { Vec3 at = c.position(); DeathCam.blastAt(mc, at, 3.0); return false; }
                } else if (dist < 3.0) f.fuse = 30;
            }
            if (f.fuse == 0 && dist > 1.8) { ax += nx; az += nz; }
        } else if (ready && ranged && f.retreat <= 0 && f.eatTicks == 0) {
            if (--f.strafeTicks <= 0) { f.strafeTicks = (int) ((10 + rng.nextInt(20)) * f.strafeScale); f.strafeSign = rng.nextBoolean() ? 1 : -1; }
            ax += -nz * 0.8 * f.strafeSign; az += nx * 0.8 * f.strafeSign;      // keeps moving sideways while it shoots
            if (dist > 20.0) { ax += nx * 0.5; az += nz * 0.5; }
            else if (dist < 12.0) { ax -= nx * 0.4; az -= nz * 0.4; }
        } else if (ready && busy) {
            if (f.eatTicks > 0) { if (dist < 4.0) { ax -= nx * 0.6; az -= nz * 0.6; } } // eats on the move, keeping its distance
            else { ax -= nx; az -= nz; sprint = true; if (ground && rng.nextInt(14) == 0) f.vy = 0.42; }
        } else if (ready) {
            if (--f.strafeTicks <= 0) {
                // recorded real players strafe in short bursts (about 5 ticks in the middle) with pauses between, and almost never flip direct
                if (f.strafeSign != 0 && rng.nextDouble() < 0.93) { f.strafeSign = 0; f.strafeTicks = 3 + rng.nextInt(10); }
                else { f.strafeSign = rng.nextBoolean() ? 1 : -1; f.strafeTicks = (int) Math.max(2, (3 + rng.nextInt(9)) * f.strafeScale); }
            }
            // recorded real players hold a steady distance of about 2.5 blocks and do not back off after each swing
            if (--f.wantTicks <= 0) {
                // recorded players are inside sword reach only about a third of the time: they hold 2-3 blocks, then now and then
                // give ground to 3.5-5.5 for a moment (spacing, a reset) and rush back in
                if (lv() >= 1 && lv() <= 2 && rng.nextDouble() < 0.3) { f.wantDist = 3.5 + rng.nextDouble() * 2.0; f.wantTicks = 12 + rng.nextInt(18); }
                else { f.wantDist = 2.0 + rng.nextDouble(); f.wantTicks = 25 + rng.nextInt(35); }
            }
            if (dist > f.wantDist + 0.6) { ax += nx; az += nz; sprint = dist > 3.4; }
            else if (dist > f.wantDist + 0.15) { ax += nx * 0.5; az += nz * 0.5; }
            else if (dist < f.wantDist - 0.7) { ax -= nx * 0.6; az -= nz * 0.6; }
            if (dist < 5.0) { ax += -nz * 0.7 * f.strafeSign; az += nx * 0.7 * f.strafeSign; }
            // bunny hop while closing in from far away
            if (ground && dist > 5.5 && rng.nextInt(12) == 0) { f.vy = 0.42; sprint = true; }
        }
        // copies push each other apart instead of standing in one spot
        for (Foe o : foes) {
            if (o == f || o.e.isRemoved()) continue;
            double ox = c.getX() - o.e.getX(), oz = c.getZ() - o.e.getZ();
            double od = Math.sqrt(ox * ox + oz * oz);
            if (od < 1.2 && od > 1.0E-4) { ax += ox / od * 0.8; az += oz / od * 0.8; }
        }
        if (f.tap > 0) { // W-tap / S-tap: releases forward for a moment after a hit, which also opens the gap a little
            f.tap--; sprint = false; ax *= 0.3; az *= 0.3;
            if (f.tap == 1 && lv() >= 2) { ax -= nx * 0.5; az -= nz * 0.5; }
        }
        double acc = (ground ? (sprint ? 0.127 : 0.098) : 0.02) * speedAttr * (f.mob ? 0.85 : 1.0);
        if (c.isInWater()) { // water: it floats and swims toward you, with vanilla's slow, damped movement
            f.hx = f.hx * 0.8 + ax * (sprint ? 0.05 : 0.03) * speedAttr;
            f.hz = f.hz * 0.8 + az * (sprint ? 0.05 : 0.03) * speedAttr;
            f.vy = f.vy * 0.8 - 0.02;
            if (c.isUnderWater() || c.horizontalCollision || me.getY() > c.getY() + 0.4) f.vy += 0.04; // swims up
            if (c.horizontalCollision && !c.isUnderWater()) f.vy = 0.3; // climbs out over the edge
        } else {
            double fr = ground ? 0.546 : 0.91;
            f.hx = f.hx * fr + ax * acc;
            f.hz = f.hz * fr + az * acc;
            f.vy = (f.vy - 0.08) * 0.98;
            if (ground && f.vy < 0) f.vy = -0.0784;
        }
        if (ready && ground && c.horizontalCollision && (ax != 0 || az != 0)) f.vy = 0.42; // hop over a block
        // critical hits: jump just before the weapon is charged and swing on the way down
        if (!busy && !f.mob && lv() >= 1 && rng.nextDouble() < f.critChance && ready && ground && f.attackCooldown <= 2 && dist < 3.9 && now - f.jumpTime > 14) { f.vy = 0.42; f.jumpTime = now; }
        c.setSprinting(!f.mob && f.tap <= 0 && (sprint || (ready && dist < 3.2 && f.attackCooldown <= 2 && f.sprintHit)));

        c.move(MoverType.SELF, new Vec3(f.hx, f.vy, f.hz));
        if (c.onGround() && f.vy < 0) f.vy = 0;
        f.lastSet = new Vec3(f.hx, f.vy, f.hz);
        c.setDeltaMovement(f.lastSet);
        walkAnimation(c); // normal walking legs and arms

        if (f.useCrystals && !busy) tickCrystals(mc, f, me, ready, dist, now);

        if (f.attackCooldown > 0) f.attackCooldown--;
        boolean falling = !c.onGround() && f.vy < 0;
        boolean wantCrit = !f.mob && lv() >= 1 && now - f.jumpTime <= 14; // it jumped for this swing: wait until it is falling, but not for ever
        boolean whiff = !f.mob && dist > reach && dist <= 4.6 && rng.nextInt(1000) < 25 + 10 * lv(); // now and then a swing from too far, like a real player
        if (ready && !busy && f.attackCooldown <= 0 && (dist <= reach || whiff) && Math.abs(ey) < (lv() >= 2 ? 2.3 : 1.6) && Math.abs(diff) < 18.0F && !f.creeper && (!wantCrit || falling || now - f.jumpTime > (lv() >= 3 ? 6 : 9))
                && (!f.useCrystals || dist < 2.2 || rng.nextInt(3) == 0)) { // a crystal fighter mostly works its crystals; recorded crystal fights have almost no melee
            // recorded players land about half of their swings (the rest miss, or are thrown from too far); a miss is still a swing
            double missChance = new double[] { 0.40, 0.28, 0.18, 0.02 }[lv()] + (0.5 - f.skill) * 0.2; // (aim drift misses on top of this)
            boolean miss = !f.mob && (dist > reach || rng.nextDouble() < Math.max(0.05, Math.min(0.7, missChance)));
            {
                f.whiffNext = miss;
                f.swingWasCrit = falling && rng.nextDouble() < new double[] { 0.0, 0.3, 0.4, 1.0 }[lv()]; // recordings: 60% of its hits were crits (real players: about 25%)
                if (!f.mob) f.charge = (float) Math.min(1.0, (now - f.lastSwing) / (double) cooldownFor(c.getMainHandItem()));
                f.lastSwing = now;
                c.swing(InteractionHand.MAIN_HAND); // a swing the Second Chance code treats like any mob's attack
            }
            f.attackCooldown = f.mob ? 20 + rng.nextInt(2) : nextSwingGap(c.getMainHandItem());
            if (!miss && !f.mob && lv() >= 1 && rng.nextDouble() < new double[] { 0, 0.35, 0.55, 0.8 }[lv()]) {
                f.tap = 2 + rng.nextInt(3);
            }
            f.sprintHit = rng.nextDouble() < 0.4; // recorded hits: about 4 in 10 sprinting
        }
        return true;
    }

    private static final java.util.List<Entity> arrows = new java.util.ArrayList<>();
    private static final java.util.List<Long> arrowTime = new java.util.ArrayList<>();
    private static int arrowSeq;

    private static void shootArrow(Minecraft mc, LivingEntity c, Entity me, Foe f, double dist, long now) {
        try {
            // looked up by its id: the EntityType.ARROW constant is not there in this game version
            var arrowType = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                    .getOptional(net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", "arrow")).orElse(null);
            if (arrowType == null) return;
            Entity a = arrowType.create(mc.level, net.minecraft.world.entity.EntitySpawnReason.SPAWN_ITEM_USE);
            if (!(a instanceof net.minecraft.world.entity.projectile.Projectile pr)) return;
            double speed = 2.6;
            Vec3 from = c.getEyePosition().subtract(0.0, 0.1, 0.0);
            double t = Math.max(1.0, dist / speed);
            Vec3 aim = new Vec3(me.getX() + meVX * t, me.getY() + 0.9 + 0.5 * 0.05 * t * t, me.getZ() + meVZ * t).subtract(from);
            pr.setPos(from.x, from.y, from.z);
            pr.setOwner(c);
            pr.shoot(aim.x, aim.y, aim.z, (float) speed, (float) (0.5 + (1.0 - f.skill) * 3.5));
            pr.setId(-1_300_000 - (arrowSeq++ % 500));
            mc.level.addEntity(pr);
            arrows.add(pr);
            arrowTime.add(now);
            c.swing(InteractionHand.MAIN_HAND);
        } catch (RuntimeException ignored) { }
    }

    private static void cleanArrows(Minecraft mc, boolean all) {
        long now = mc.level == null ? 0 : mc.level.getGameTime();
        for (int i = arrows.size() - 1; i >= 0; i--) {
            Entity a = arrows.get(i);
            if (all || a.isRemoved() || now - arrowTime.get(i) > 100) {
                if (!a.isRemoved() && mc.level != null) mc.level.removeEntity(a.getId(), Entity.RemovalReason.DISCARDED);
                arrows.remove(i); arrowTime.remove(i);
            }
        }
    }

    /** Rough damage an end crystal (power 6) does at this distance to something with a bit of armor (vanilla formula, no exposure loss). */
    private static double blastEstimate(double d) {
        double impact = Math.max(0.0, 1.0 - d / 12.0);
        return ((impact * impact + impact) / 2.0 * 42.0 + 1.0) * 0.6;
    }

    /** Crystal PvP: place a crystal next to you, then hit it. You can punch it first. */
    private static void tickCrystals(Minecraft mc, Foe f, Entity me, boolean ready, double dist, long now) {
        LivingEntity c = f.e;
        if (f.crystalId != 0) {
            if (!DeathCam.aiCrystalAlive(mc, f.crystalId)) { f.crystalId = 0; c.setItemSlot(EquipmentSlot.MAINHAND, f.realMain.copy()); return; } // you punched it (and it blew up) or it was removed
            if (now >= f.crystalFire) {
                Entity cr = mc.level.getEntity(f.crystalId);
                double selfD = c.position().distanceTo(cr.position());
                if (selfD <= 6.0 && blastEstimate(selfD) > health(c) - 2.0) { // it would blow itself up: take the crystal back instead
                    DeathCam.dropAiCrystal(mc, f.crystalId);
                    f.crystalId = 0;
                    c.setItemSlot(EquipmentSlot.MAINHAND, f.realMain.copy());
                    f.crystalCooldown = 60;
                    return;
                }
                if (c.distanceToSqr(cr) <= 36.0) {
                    c.swing(InteractionHand.MAIN_HAND);
                    DeathCam.detonateAiCrystal(mc, f.crystalId);
                } else {
                    DeathCam.dropAiCrystal(mc, f.crystalId); // out of reach: pick it up and try again
                }
                f.crystalId = 0;
                c.setItemSlot(EquipmentSlot.MAINHAND, f.realMain.copy());
                f.crystalCooldown = (int) ((30 + rng.nextInt(30)) * new double[] { 2.0, 1.4, 1.0, 0.5 }[lv()]);
            }
            return;
        }
        if (!ready) return;
        if (f.crystalCooldown > 0) { f.crystalCooldown--; return; }
        if (dist > 8.0) return;
        // a spot on the far side of you, next to your feet
        double dx = me.getX() - c.getX(), dz = me.getZ() - c.getZ();
        double len = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        double px = Math.floor(me.getX() + dx / len * 1.5) + 0.5, pz = Math.floor(me.getZ() + dz / len * 1.5) + 0.5;
        double py = Math.floor(me.getY() + 0.05);
        net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(px, py, pz);
        if (!mc.level.getBlockState(bp).isAir()) { f.crystalCooldown = 10; return; }
        if (c.position().distanceTo(new Vec3(px, py, pz)) < 4.5 && blastEstimate(c.position().distanceTo(new Vec3(px, py, pz))) > health(c) - 2.0) { f.crystalCooldown = 15; return; } // too close to itself
        int id = DeathCam.placeAiCrystal(mc, px, py, pz);
        if (id == 0) { f.crystalCooldown = 40; return; }
        f.crystalId = id;
        c.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(net.minecraft.world.item.Items.END_CRYSTAL)); // it holds the crystal while it works
        f.crystalFire = now + new int[] { 10, 7, 4, 2 }[lv()] + rng.nextInt(new int[] { 5, 4, 4, 2 }[lv()]); // its reaction time before it hits the crystal
        c.swing(InteractionHand.MAIN_HAND);
    }

    /** Health of a copy as shown on your screen. */
    private static float health(LivingEntity c) {
        return Math.max(0.0F, DeathCam.mobHealth(c.getId(), c.getMaxHealth()));
    }

    /** Draws every copy's name and hearts above its head. */
    public static void drawTag(net.minecraft.client.gui.GuiGraphicsExtractor g, Minecraft mc, float partial) {
        Entity cam = mc.getCameraEntity();
        if (DeathCam.isSuperLife() && !noCopies) { // 0 - 0 from the very start
            String score = "Rematch  " + wins + " - " + losses;
            g.text(mc.font, score, mc.getWindow().getGuiScaledWidth() / 2 - mc.font.width(score) / 2, 8, 0xFFFFFFFF, true);
        }
        if (foes.isEmpty() || cam == null) return;
        for (Foe f : foes) {
            LivingEntity c = f.e;
            if (c.isRemoved()) continue;
            Vec3 eye = cam.getEyePosition(partial);
            Vec3 top = c.getPosition(partial).add(0.0, c.getBbHeight() + 0.55, 0.0);
            Vec3 v = top.subtract(eye);
            double yaw = Math.toRadians(cam.getViewYRot(partial)), pitch = Math.toRadians(cam.getViewXRot(partial));
            Vec3 fw = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
            Vec3 r = new Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
            Vec3 u = r.cross(fw);
            double z = v.dot(fw);
            if (z < 0.3 || z > 48.0) continue;
            int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
            double tan = Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0);
            double nx = v.dot(r) / (z * tan * ((double) w / h)), ny = v.dot(u) / (z * tan);
            int sx = (int) (w / 2.0 * (1.0 + nx)), sy = (int) (h / 2.0 * (1.0 - ny));
            String name = c.getName().getString();
            g.text(mc.font, name, sx - mc.font.width(name) / 2, sy, 0xFFFFFFFF, true);
            double hp = Math.ceil(Math.max(0.0, health(c))), max = Math.max(2.0, c.getMaxHealth());
            int hearts = Math.min(30, (int) Math.ceil(max / 2.0));
            int perRow = Math.min(10, hearts);
            int x0 = sx - (perRow * 8 + 1) / 2;
            for (int i = 0; i < hearts; i++) { // vanilla hearts: 2 health each, 10 to a row, extra rows above
                double filled = Math.max(0, Math.min(2, hp - i * 2));
                DeathCamHud.drawHeart(g, x0 + (i % 10) * 8, sy - 10 - (i / 10) * 10, filled >= 2 ? 9 : filled >= 1 ? 5 : 0, 0, false);
            }
        }
    }

    private static java.lang.reflect.Method walkMethod;
    private static boolean walkLooked;

    /**
     * Legs and arms swing from how far the entity moved since its last tick. We move it after the game's own entity tick,
     * so the game never sees that movement: feed it in ourselves (twice, because the game's tick then decays it once).
     */
    private static void walkAnimation(LivingEntity c) {
        if (!walkLooked) {
            walkLooked = true;
            try {
                walkMethod = LivingEntity.class.getMethod("calculateEntityAnimation", boolean.class);
            } catch (ReflectiveOperationException | RuntimeException e) {
                try {
                    walkMethod = LivingEntity.class.getDeclaredMethod("calculateEntityAnimation", boolean.class);
                    walkMethod.setAccessible(true);
                } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
        }
        if (walkMethod == null) return;
        try {
            walkMethod.invoke(c, false);
            walkMethod.invoke(c, false);
        } catch (ReflectiveOperationException | RuntimeException e) {
            walkMethod = null;
        }
    }

    /** Your hit on a copy, reduced by its armor like vanilla. */
    /** Totem of Undying: if it holds one, it is used up and the copy survives (client-side, like the rest). */
    public static boolean totem(LivingEntity c) {
        if (!owns(c)) return false;
        net.minecraft.world.item.Item t = net.minecraft.world.item.Items.TOTEM_OF_UNDYING;
        for (Foe f : foes) {
            if (f.e != c) continue;
            // It counts if it was seen holding one (what it holds right now changes while it handles crystals, apples...) or holds one now.
            boolean inOff = c.getOffhandItem().is(t), inMain = c.getMainHandItem().is(t);
            if (f.totems <= 0 && !inOff && !inMain && !f.realMain.is(t)) return false;
            if (inOff) c.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            else if (inMain) { c.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); if (f.realMain.is(t)) f.realMain = ItemStack.EMPTY; }
            else if (f.realMain.is(t)) f.realMain = ItemStack.EMPTY; // holding a crystal at the moment
            if (f.totems > 0) f.totems--;
            c.handleEntityEvent((byte) 35); // the game's own totem pop: particles and sound
            return true;
        }
        return false;
    }

    /** Vanilla explosion damage to every copy in range, reduced by its armor. */
    public static void blast(Minecraft mc, Vec3 center, double power) {
        if (foes.isEmpty() || mc.level == null) return;
        for (Foe f : foes) {
            LivingEntity c = f.e;
            if (c.isRemoved() || DeathCam.mobDying(c.getId())) continue;
            Vec3 mid = c.position().add(0.0, c.getBbHeight() * 0.5, 0.0);
            double dist = mid.distanceTo(center) / (power * 2.0);
            if (dist > 1.0) continue;
            var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(center, mid, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, c));
            double exposure = hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? 0.25 : 1.0;
            double impact = (1.0 - dist) * exposure;
            double dmg = Math.floor((impact * impact + impact) / 2.0 * 7.0 * power * 2.0 + 1.0);
            DeathCam.hurtCopy(mc, c, reduce(c, dmg));
        }
    }

    public static double reduce(Entity target, double damage) {
        if (!(target instanceof LivingEntity c) || !owns(c)) return damage;
        for (Foe f : foes) {
            if (f.e != c || !f.blocking) continue;
            Entity me = DeathCam.duelPuppet();
            if (me == null) break;
            Vec3 to = me.position().subtract(c.position());
            Vec3 look = c.getLookAngle();
            if (to.lengthSqr() > 1.0E-6 && look.x * to.x + look.z * to.z > 0.0) { // you hit it from the front: the shield takes it
                if (me instanceof LivingEntity ml && ml.getMainHandItem().getItem().toString().contains("_axe")) {
                    f.shieldDown = 100; f.blocking = false; f.blockTicks = 0; // an axe disables the shield for 5 seconds
                    try { c.stopUsingItem(); } catch (RuntimeException ignored) { }
                }
                return 0.0;
            }
        }
        try {
            double[] armor = {0.0};
            double[] tough = {0.0};
            for (EquipmentSlot slot : new EquipmentSlot[] { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET }) {
                ItemStack worn = c.getItemBySlot(slot);
                if (worn.isEmpty()) continue;
                worn.forEachModifier(slot, (attribute, modifier) -> {
                    if (attribute.equals(Attributes.ARMOR)) armor[0] += modifier.amount();
                    if (attribute.equals(Attributes.ARMOR_TOUGHNESS)) tough[0] += modifier.amount();
                });
            }
            if (armor[0] > 0.0) {
                double f = 2.0 + tough[0] / 4.0;
                double g = Math.max(armor[0] * 0.2, Math.min(20.0, armor[0] - damage / f));
                return damage * (1.0 - g / 25.0);
            }
        } catch (RuntimeException ignored) { }
        return damage;
    }

    /** Nothing of a finished rematch may stay in the world: remove any copy left behind (a dead one hanging in the air, say). */
    private static void sweep(Minecraft mc) {
        for (int i = 0; i < MAX_FOES + 2; i++) {
            Entity e = mc.level.getEntity(ID - i);
            if (e != null) { GhostPeers.dropSkin(e); mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED); }
        }
    }

    private static void dispose(Minecraft mc, Foe f) {
        GhostPeers.dropSkin(f.e);
        if (f.crystalId != 0) DeathCam.dropAiCrystal(mc, f.crystalId);
        f.crystalId = 0;
        try { if (mc.level != null) mc.level.removeEntity(f.e.getId(), Entity.RemovalReason.DISCARDED); } catch (RuntimeException ignored) { }
    }

    /** Removes every copy (Second Chance ended, you left the world...). */
    public static void stop(Minecraft mc) {
        java.util.List<Foe> all = new java.util.ArrayList<>(foes);
        foes.clear();
        for (Foe f : all) dispose(mc, f);
        cleanArrows(mc, true);
        wins = 0; losses = 0; // the score belongs to one rematch
    }
}
