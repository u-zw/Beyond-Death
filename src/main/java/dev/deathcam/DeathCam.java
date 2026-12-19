package dev.deathcam;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class DeathCam implements ClientModInitializer {
    private static final double SPRINT_MULT = 3.0;
    private static final double SMOOTHING = 0.22;

    private static Marker camera;      // client-only, never added to the world
    private static LocalPlayer owner;  // the dead player we are spectating from
    private static Vec3 velocity = Vec3.ZERO;
    private static double movedSpeed;                    // measured movement for the HUD readout
    private static KeyMapping menuKey;
    private static KeyMapping lostItemsKey;
    private static KeyMapping prevPlayerKey, nextPlayerKey; // spectating: previous / next player
    public static KeyMapping prevPlayerKey() { return prevPlayerKey; }
    public static KeyMapping nextPlayerKey() { return nextPlayerKey; }
    private static KeyMapping returnKey; // R by default. Unbound = legacy: the vanilla inventory key leaves instead and no inventory opens

    // Vanilla "smart" cave culling assumes the camera is somewhere you could actually stand. A noclip camera
    // inside rock confuses it and the terrain/caves flash, so we switch it off while freecam is active.
    private static boolean savedSmartCull;
    private static boolean smartCullSaved;

    // "Reanimate": walk around on the ground like a living player (client-side only, nobody else sees it).
    private static final double GRAVITY = 0.08;
    private static final double WALK_SPEED = 0.2158;   // blocks/tick, vanilla walking speed
    private static final double JUMP_POWER = 0.42;
    private static final double STEP_HEIGHT = 0.6;
    // Blocks you placed/mined/poured locally. Re-applied if the server's version of the spot is drawn over them.
    private static final Map<BlockPos, BlockState> localEdits = new LinkedHashMap<>();


    private static int editTick;
    private static boolean ghostMode;
    private static double ghostVy;
    private static Vec3 ghostH = Vec3.ZERO;            // horizontal velocity (x, z)
    private static final int PUPPET_ID = -123456;       // client-only entity id, never used by the server
    // "Second Chance": a client-side extra life while reanimated (hearts + fall damage). Nothing here touches the server.
    private static final double SUPER_MAX_HEALTH = 20.0; // 10 hearts
    private static boolean superLife;
    private static double superHealth;
    private static int hurtTicks;
    private static int invulnTicks;                      // vanilla-style 10 tick grace period after a hit
    // Second Chance gear: a local copy of your lost items/XP on the (client-only) dead player so the vanilla hotbar,
    // held item and XP bar work, plus local-only mining and block placing.
    private static ItemStack[] ownerBackup;
    private static int savedLevel;
    private static float savedProgress;
    private static boolean gearGiven;
    private static BlockPos miningPos;
    private static float miningProgress;
    private static int miningCooldown;
    private static int placeCooldown;
    private static int eatTicks;
    private static final int GHOST_ID_BASE = -300000;   // client-only entity ids for ghost items
    private static final int MAX_GHOSTS = 48;
    private static final ArrayDeque<Integer> ghostIds = new ArrayDeque<>();
    private static int ghostSeq;
    private static final Map<Integer, Vec3> ghostCrystalPos = new HashMap<>(); // ghost id -> where a placed end crystal sits
    private static net.minecraft.client.multiplayer.ClientLevel ghostCrystalLevel;
    private static final Map<Integer, ItemStack> ghostItems = new LinkedHashMap<>(); // ghost id -> the item to hand back
    private static boolean attackWasDown;
    private static boolean attackClick;   // a click was consumed this tick (also catches taps shorter than one tick)
    private static boolean invWasOpen;    // the local-only vanilla inventory is (or just was) open
    private static int invCooldown;
    private static boolean diedAgainPending;  // the second chance just ran out
    private static boolean diedAgain;         // the death screen should say "You died, again."
    private static boolean toolErrorLogged;

    // Second Chance keeps its own air supply (the client-only body does not reliably tick its own down).
    private static final int AIR_MAX = 300;
    private static int superAir = AIR_MAX;
    private static boolean headUnderwater;
    private static int fireDamageTicks;
    private static int burnTicks;
    private static boolean ghostCrouching;               // Shift while reanimated and out of the water
    // Second Chance has its own client-side hunger meter; normal Reanimate remains hunger-free.
    private static int superFood = 20;
    private static float superSaturation = 5.0F;
    private static float superExhaustion;
    private static int hungerTick;
    private static int regenTick;
    private static final Set<Integer> hitProjectiles = new HashSet<>();
    private static double fallDistance;
    private static boolean ghostSprintOnGround;
    private static boolean ghostSwimming;               // drives the swimming pose of the ghost body

    private static double stepX, stepZ;                // how far the ghost moved this tick (drives leg animation)
    private static RemotePlayer puppet;                 // the visible ghost body (red outline), ghost mode only
    private static String puppetError;                  // why the ghost body could not be created, shown in the info panel

    // Our own punch animation: the dead player's entity never advances its swing, so we drive it ourselves.
    private static final int SWING_DURATION = 6; // vanilla fist swing length in ticks
    private static boolean swinging;
    private static int swingCooldown, swingCooldownMax; // Second Chance only: ticks until the next punch is allowed
    private static int swingTicks;
    private static float swingProgress, oSwingProgress;

    public static boolean isActive() { return camera != null; }
    /** True from the moment a second chance runs out until you respawn: the death screen then says "You died, again." */
    public static boolean diedAgain() { return diedAgain; }
    public static Marker camera() { return camera; }
    public static boolean isGhost() { return ghostMode; }
    public static boolean isSwimming() { return ghostSwimming; }
    public static RemotePlayer puppet() { return puppet; }
    /** Set by the camera mixins while the ghost body's camera is lent a LocalPlayer identity (see CameraLendMixin). */
    public static net.minecraft.client.player.AbstractClientPlayer spectated() { return spectating; }
    public static Entity cameraLent;
    public static boolean isSuperLife() { return superLife; }
    public static boolean isCrouching() { return ghostCrouching; }
    public static double superHealth() { return superHealth; }
    /** Your visible Second Chance body (what the rematch copy fights), or null. */
    public static Entity duelPuppet() { return superLife && !puppetGone() ? puppet : null; }
    private static boolean puppetGone() { return puppet == null || puppet.isRemoved(); }
    /** True once a mob (or the rematch copy) you hit has been killed on your screen. */
    public static float mobHealth(int id, float def) { MobState m = mobs.get(id); return m == null ? def : m.health; }
    public static boolean mobDying(int id) { MobState m = mobs.get(id); return m != null && m.dyingTicks >= 0; }
    public static double superMaxHealth() { return maxHealth(); }
    public static double superAbsorb() { return superAbsorb; }
    public static boolean isBlind() { return effects.containsKey("blindness"); }
    /** One line of the potion-effect list on the HUD. */
    public static final class EffectLine {
        public final String text, id, time; public final int rgb; public final boolean good, expiring;
        EffectLine(String text, int rgb, boolean good, boolean expiring, String id, String time) { this.text = text; this.rgb = rgb; this.good = good; this.expiring = expiring; this.id = id; this.time = time; }
    }
    public static java.util.List<EffectLine> effectLines() {
        java.util.List<EffectLine> out = new ArrayList<>();
        for (Fx fx : new ArrayList<>(effects.values())) {
            String level = fx.amp <= 0 ? "" : fx.amp <= 5 ? " " + Component.translatable("potion.potency." + fx.amp).getString() : " " + (fx.amp + 1);
            String time;
            if (fx.ticks == FOREVER || fx.ticks >= 72000) time = "**:**";
            else { int sec = (fx.ticks + 19) / 20; time = (sec / 60) + ":" + (sec % 60 < 10 ? "0" : "") + (sec % 60); }
            out.add(new EffectLine(fx.name + level + "  " + time, effectColor(fx.id), isGood(fx.id), fx.ticks != FOREVER && fx.ticks < 200, fx.id, time));
        }
        return out;
    }
    public static int hurtTicks() { return hurtTicks; }
    public static int superFood() { return superFood; }
    public static int superSaturation() { return (int) superSaturation; }
    public static int superAir() { return superAir; }
    public static int superAirMax() { return AIR_MAX; }
    public static boolean isHeadUnderwater() { return headUnderwater; }
    /** 0..1 while the swing cooldown is recharging (1 = ready); only meaningful during Second Chance. */
    public static float swingCharge() {
        return swingCooldown <= 0 || swingCooldownMax <= 0 ? 1.0F : 1.0F - (float) swingCooldown / swingCooldownMax;
    }

    /** Turns the extra life on or off. It only works while reanimated. */
    public static void setSuperLife(boolean on) {
        if (on && !ghostMode) return;
        boolean was = superLife;
        superLife = on;
        superHealth = on ? SUPER_MAX_HEALTH : 0;
        hurtTicks = 0;
        invulnTicks = 0;
        swingCooldown = 0;
        localEdits.clear();
        flowActive.clear();
        drains.clear();
        heldKey = "";
        fireDamageTicks = 0;
        burnTicks = 0;
        superFood = on ? 20 : 0;                 // vanilla starting values: full food, 5 saturation
        superSaturation = on ? 5.0F : 0.0F;
        superExhaustion = 0.0F;
        hungerTick = 0;
        regenTick = 0;
        hitProjectiles.clear();
        fallDistance = 0;
        superAir = AIR_MAX;                      // start with a full air supply
        headUnderwater = false;
        clearEffects();
        clouds.clear();
        if (on && !was) giveGear(Minecraft.getInstance());
        if (!on) takeGear(Minecraft.getInstance());
    }

    /** Ends Second Chance and takes the local gear back. */
    private static void endSuperLife() {
        superLife = false;
        KillerDuel.stop(Minecraft.getInstance()); // the copies go at once, dead or alive
        clearEffects();
        clouds.clear();
        localEdits.clear();
        flowActive.clear();
        takeGear(Minecraft.getInstance());
    }

    // ---- gear guard: nothing but this mod may change your Second Chance hotbar -------------------------------------
    private static final ItemStack[] gearRef = new ItemStack[36];
    private static final int[] gearCount = new int[36];
    private static boolean gearShadowValid;
    private static ItemStack offhandRef;     // the offhand item as this mod left it
    private static ItemStack offhandBackup = ItemStack.EMPTY;
    private static boolean gearGuardLogged;

    /** Remembers the hotbar/inventory exactly as this mod left it at the end of its own work for this tick. */
    private static void refreshGear() {
        LocalPlayer o = owner;
        if (!gearGiven || o == null) { gearShadowValid = false; return; }
        var inv = o.getInventory();
        int n = Math.min(36, inv.getContainerSize());
        for (int i = 0; i < 36; i++) {
            ItemStack st = i < n ? inv.getItem(i) : ItemStack.EMPTY;
            gearRef[i] = st;
            gearCount[i] = st.isEmpty() ? 0 : st.getCount();
            if (!st.isEmpty()) tickPop(st);
        }
        offhandRef = o.getOffhandItem();
        if (!offhandRef.isEmpty()) tickPop(offhandRef);
        gearShadowValid = true;
    }

    private static java.lang.reflect.Method popGet, popSet;
    private static boolean popLooked;

    /**
     * A freshly added item "pops" in the hotbar for 5 ticks. The game counts that down while it ticks the inventory,
     * which a dead player's inventory never does, so the hotbar kept bobbing forever after you picked something up.
     */
    private static void tickPop(ItemStack st) {
        if (!popLooked) {
            popLooked = true;
            try {
                popGet = ItemStack.class.getMethod("getPopTime");
                popSet = ItemStack.class.getMethod("setPopTime", int.class);
            } catch (ReflectiveOperationException | RuntimeException ignored) { popGet = popSet = null; }
        }
        if (popGet == null) return;
        try {
            int pop = (Integer) popGet.invoke(st);
            if (pop > 0) popSet.invoke(st, pop - 1);
        } catch (ReflectiveOperationException | RuntimeException ignored) { popGet = popSet = null; }
    }

    /**
     * If anything else changed your local inventory since this mod last touched it (a server inventory update, another
     * mod), put it back: the Second Chance hotbar must only change through what you do with it.
     */
    private static void guardGear() {
        LocalPlayer o = owner;
        if (invGuard(Minecraft.getInstance(), o)) return;
        if (!gearShadowValid || !gearGiven || o == null) return;
        var inv = o.getInventory();
        int n = Math.min(36, inv.getContainerSize());
        boolean fixed = false;
        for (int i = 0; i < n; i++) {
            ItemStack ref = gearRef[i];
            ItemStack current = inv.getItem(i);

            // Server-side item pickups can update the dead player's inventory before the
            // next client tick. Keep those non-empty additions instead of restoring the
            // previous snapshot (which made the picked-up item disappear).
            if (current != ref) {
                boolean pickupUpdate = !current.isEmpty()
                        && (ref.isEmpty()
                        || !ItemStack.isSameItemSameComponents(current, ref)
                        || current.getCount() > gearCount[i]);
                if (pickupUpdate) {
                    gearRef[i] = current;
                    gearCount[i] = current.getCount();
                    if (puppet != null) puppet.getInventory().setItem(i, current);
                    continue;
                }
                inv.setItem(i, ref);
                if (puppet != null) puppet.getInventory().setItem(i, ref);
                fixed = true;
            }

            // Preserve a count increase caused by a pickup, but still undo unexpected
            // reductions (for example, a server update clearing the dead player's gear).
            if (!ref.isEmpty() && gearCount[i] > 0 && ref.getCount() != gearCount[i]) {
                if (ref.getCount() > gearCount[i]) {
                    gearCount[i] = ref.getCount();
                    if (puppet != null) puppet.getInventory().setItem(i, ref);
                } else {
                    ref.setCount(gearCount[i]);
                    fixed = true;
                }
            }
        }
        if (offhandRef != null && o.getOffhandItem() != offhandRef) { // the offhand too
            o.setItemSlot(EquipmentSlot.OFFHAND, offhandRef);
            if (puppet != null) puppet.setItemSlot(EquipmentSlot.OFFHAND, offhandRef);
            fixed = true;
        }
        if (fixed && !gearGuardLogged) {
            gearGuardLogged = true;
            System.err.println("[deathcam] something outside DeathCam changed the Second Chance inventory; it was put back");
        }
    }

    private static void giveGear(Minecraft mc) {
        if (gearGiven || owner == null) return;
        ItemStack[] lost = LostItems.lost();
        var ownerInv = owner.getInventory();
        var bodyInv = puppet == null ? null : puppet.getInventory(); // the body may be missing; the hotbar uses YOUR inventory
        int size = ownerInv.getContainerSize();
        ownerBackup = new ItemStack[size];
        for (int i = 0; i < size; i++) ownerBackup[i] = ownerInv.getItem(i).copy();
        savedLevel = owner.experienceLevel;
        savedProgress = owner.experienceProgress;
        if (lost != null) {
            // the SAME stack objects go to both inventories, so using one up shows in the hotbar and in your hand
            int n = Math.min(Math.min(36, lost.length), size);
            for (int i = 0; i < n; i++) {
                ItemStack stack = lost[i] == null ? ItemStack.EMPTY : lost[i].copy();
                ownerInv.setItem(i, stack);
                if (bodyInv != null) bodyInv.setItem(i, stack);
            }
            owner.experienceLevel = LostItems.lostLevel();
            owner.experienceProgress = LostItems.lostProgress();
        }
        if (puppet != null && lost != null && lost.length > 39) { // the armor you wore comes back too
            EquipmentSlot[] arm = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
            for (int i = 0; i < 4; i++) puppet.setItemSlot(arm[i], lost[36 + i] == null ? ItemStack.EMPTY : lost[36 + i].copy());
        }
        offhandBackup = owner.getOffhandItem().copy();
        ItemStack lostOffhand = lost != null && lost.length > 40 && lost[40] != null ? lost[40].copy() : ItemStack.EMPTY;
        owner.setItemSlot(EquipmentSlot.OFFHAND, lostOffhand);
        if (puppet != null) puppet.setItemSlot(EquipmentSlot.OFFHAND, lostOffhand);
        offhandRef = lostOffhand;
        if (bodyInv != null) bodyInv.setSelectedSlot(ownerInv.getSelectedSlot());
        gearGiven = true;
    }

    private static void takeGear(Minecraft mc) {
        clearAttackRecharge();
        clearGhosts(mc);
        cancelMining(mc);
        eatTicks = 0;
        setEatingAnimation(false);
        foreignSeen = null;
        drinkTicks = 0; bowCharge = 0; spearTicks = 0;
        if (!gearGiven) return;
        gearGiven = false;
        if (owner != null && ownerBackup != null) {
            var ownerInv = owner.getInventory();
            for (int i = 0; i < ownerBackup.length && i < ownerInv.getContainerSize(); i++) {
                ownerInv.setItem(i, ownerBackup[i]);
            }
            owner.experienceLevel = savedLevel;
            owner.experienceProgress = savedProgress;
        }
        ownerBackup = null;
        if (owner != null) owner.setItemSlot(EquipmentSlot.OFFHAND, offhandBackup);
        offhandBackup = ItemStack.EMPTY;
        offhandRef = null;
        if (puppet != null) { puppet.getInventory().clearContent(); puppet.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY); }
    }

    // ---- block physics: sand falls, unsupported plants and torches break ----------------------------------------------
    // The server decides this for real; here it is done on your screen for the blocks you change in Second Chance.
    private static final java.util.LinkedHashSet<BlockPos> physicsQueue = new java.util.LinkedHashSet<>();
    private static final ArrayList<Entity> fallingBlocks = new ArrayList<>();
    private static final HashMap<Integer, BlockState> fallingStates = new HashMap<>();
    private static java.lang.reflect.Constructor<?> fallingCtor;
    private static boolean fallingCtorLooked;
    private static int fallingSeq;

    private static void queuePhysics(BlockPos pos, BlockState state) {
        if (!superLife || physicsQueue.size() > 4000) return;
        if (state.is(Blocks.WATER) || state.is(Blocks.LAVA)) return; // flowing liquid changes constantly and supports nothing
        physicsQueue.add(pos.immutable());
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) physicsQueue.add(pos.relative(d).immutable());
    }

    private static Entity newFallingBlock(Minecraft mc, BlockPos pos, BlockState state) {
        if (!fallingCtorLooked) {
            fallingCtorLooked = true;
            try {
                for (java.lang.reflect.Constructor<?> c : net.minecraft.world.entity.item.FallingBlockEntity.class.getDeclaredConstructors()) {
                    Class<?>[] t = c.getParameterTypes();
                    if (t.length == 5 && t[1] == double.class && t[4] == BlockState.class) { c.setAccessible(true); fallingCtor = c; break; }
                }
            } catch (RuntimeException ignored) { }
        }
        if (fallingCtor == null) return null;
        try {
            Entity e = (Entity) fallingCtor.newInstance(mc.level, pos.getX() + 0.5, (double) pos.getY(), pos.getZ() + 0.5, state);
            e.setId(-800000 - (fallingSeq++ % 100000));
            e.setDeltaMovement(Vec3.ZERO);
            return e;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            fallingCtor = null;
            return null;
        }
    }

    private static void tickPhysics(Minecraft mc) {
        if (mc.level == null) return;
        tickLeafDecay(mc);
        // blocks in the air: when one lands it becomes a block again
        for (java.util.Iterator<Entity> it = fallingBlocks.iterator(); it.hasNext(); ) {
            Entity e = it.next();
            BlockState st = fallingStates.get(e.getId());
            boolean gone = e.isRemoved() || st == null;
            if (!gone && (e.onGround() || e.tickCount > 400)) {
                BlockPos at = BlockPos.containing(e.getX(), e.getY() + 0.01, e.getZ());
                BlockState there = mc.level.getBlockState(at);
                if (there.isAir() || there.canBeReplaced()) {
                    mc.level.setBlock(at, st, 11);
                    recordEdit(at, st);
                } else {
                    dropBlock(mc, at, st, false, 0.0); // nowhere to land: it breaks into an item
                }
                gone = true;
            }
            if (gone) {
                if (!e.isRemoved()) mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
                fallingStates.remove(e.getId());
                it.remove();
            }
        }
        // check the blocks next to what you changed (a few per tick, so a big blast spreads out instead of freezing)
        int budget = 24;
        java.util.Iterator<BlockPos> qi = physicsQueue.iterator();
        ArrayList<BlockPos> batch = new ArrayList<>();
        while (qi.hasNext() && budget-- > 0) { batch.add(qi.next()); qi.remove(); }
        for (BlockPos p : batch) {
            if (!mc.level.hasChunkAt(p)) continue;
            BlockState st = mc.level.getBlockState(p);
            if (st.isAir()) continue;
            if (st.getBlock() instanceof net.minecraft.world.level.block.FallingBlock && p.getY() > -64) {
                BlockState below = mc.level.getBlockState(p.below());
                if ((below.isAir() || below.canBeReplaced()) && fallingBlocks.size() < 64) {
                    Entity fb = newFallingBlock(mc, p, st);
                    if (fb != null) {
                        BlockState air = Blocks.AIR.defaultBlockState();
                        mc.level.setBlock(p, air, 11);
                        recordEdit(p, air);
                        mc.level.addEntity(fb);
                        fallingStates.put(fb.getId(), st);
                        fallingBlocks.add(fb);
                    }
                }
                continue;
            }
            if (!st.canSurvive(mc.level, p)) { // a plant, torch, rail, carpet... that lost what it stood on
                mc.level.destroyBlock(p, false);
                dropBlock(mc, p, st, false, 0.0);
                recordEdit(p, mc.level.getBlockState(p));
            }
        }
    }

    private static void clearPhysics(Minecraft mc) {
        physicsQueue.clear();
        decaying.clear();
        if (mc.level != null) for (Entity e : fallingBlocks) if (!e.isRemoved()) mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
        fallingBlocks.clear();
        fallingStates.clear();
    }

    private static void recordEdit(BlockPos pos, BlockState state) {
        queuePhysics(pos, state);
        BlockPos key = pos.immutable();
        localEdits.remove(key);
        localEdits.put(key, state);
        if (localEdits.size() > 8192) { // forget the oldest
            var it = localEdits.keySet().iterator();
            it.next();
            it.remove();
        }
    }

    private static void reapplyLocalEdits(Minecraft mc) {
        if (mc.level == null || localEdits.isEmpty()) return;
        for (Map.Entry<BlockPos, BlockState> e : localEdits.entrySet()) {
            BlockPos pos = e.getKey();
            if (mc.level.hasChunkAt(pos) && mc.level.getBlockState(pos) != e.getValue()) {
                mc.level.setBlock(pos, e.getValue(), 11);
            }
        }
    }

    // ---- poured water and lava flow (local only, vanilla-like spreading) ---------------------------------------
    private static final ArrayList<BlockPos> flowActive = new ArrayList<>();
    private static int flowTick;

    private static boolean flowCanEnter(BlockState st) {
        return st.isAir() || (st.canBeReplaced() && !(st.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock));
    }

    /** Puts a flowing level of 'fluid' at 'to'. Returns true if it is now a (new) flowing block that must keep spreading. */
    private static boolean flowInto(Minecraft mc, BlockPos to, Block fluid, int level) {
        BlockState target = mc.level.getBlockState(to);
        boolean targetIsFluid = target.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock;
        if (targetIsFluid && !target.is(fluid)) { // water meets lava: stone, cobblestone or obsidian
            boolean source = target.getValue(BlockStateProperties.LEVEL) == 0;
            BlockState result = fluid == Blocks.WATER
                    ? (source ? Blocks.OBSIDIAN : Blocks.COBBLESTONE).defaultBlockState()
                    : Blocks.STONE.defaultBlockState();
            mc.level.setBlock(to, result, 11);
            recordEdit(to, result);
            return false;
        }
        if (targetIsFluid) {
            int existing = target.getValue(BlockStateProperties.LEVEL);
            if (existing == 0 || existing == 8 || (level != 8 && existing <= level)) return false; // source, falling, or already as strong
        } else if (!flowCanEnter(target)) {
            return false;
        }
        BlockState next = fluid.defaultBlockState().setValue(BlockStateProperties.LEVEL, level);
        mc.level.setBlock(to, next, 11);
        recordEdit(to, next);
        return true;
    }

    /** True while Second Chance has you on fire (the flames are drawn on your screen and on your body). */
    public static boolean isBurning() { return superLife && burnTicks > 0 && camera != null; }

    private static void tickFlow(Minecraft mc) {
        if (mc.level == null) { drains.clear(); return; }
        tickDrain(mc);
        if (flowActive.isEmpty()) return;
        if (flowActive.size() > 4000) flowActive.clear(); // runaway flow (huge open caves): stop spreading rather than lag
        flowTick++;
        boolean waterPhase = flowTick % 5 == 0;   // vanilla: water moves every 5 ticks
        boolean lavaPhase = flowTick % 30 == 0;   // lava every 30 (overworld)
        if (!waterPhase && !lavaPhase) return;
        ArrayList<BlockPos> current = new ArrayList<>(flowActive);
        flowActive.clear();
        int budget = 300;
        for (BlockPos pos : current) {
            BlockState st = mc.level.getBlockState(pos);
            if (!(st.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) continue;
            boolean water = st.is(Blocks.WATER);
            if (water ? !waterPhase : !lavaPhase) { flowActive.add(pos); continue; }
            if (budget-- <= 0) { flowActive.add(pos); continue; }
            Block fluid = water ? Blocks.WATER : Blocks.LAVA;
            int level = st.getValue(BlockStateProperties.LEVEL);

            BlockPos below = pos.below();
            BlockState belowState = mc.level.getBlockState(below);
            if (flowCanEnter(belowState) || (belowState.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock && !belowState.is(fluid))) {
                if (flowInto(mc, below, fluid, 8)) flowActive.add(below);
                continue; // falls instead of spreading sideways
            }
            if (belowState.is(fluid)) continue; // landed in a pool
            int step = water ? 1 : 2;
            int next = (level >= 8 ? 0 : level) + step;
            if (next > (water ? 7 : 6)) continue;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos side = pos.relative(d);
                if (flowInto(mc, side, fluid, next)) flowActive.add(side);
            }
        }
    }

    /** A note block like vanilla: optionally step the note up (0..24, then back to 0), then play it if there is air above. Local only. */
    private static void playNote(Minecraft mc, BlockPos pos, boolean tune) {
        try {
            BlockState st = mc.level.getBlockState(pos);
            if (tune) {
                st = st.cycle(BlockStateProperties.NOTE);
                mc.level.setBlock(pos, st, 11);
                recordEdit(pos, st);
            }
            if (!mc.level.getBlockState(pos.above()).isAir()) return; // something on top mutes it
            int note = st.getValue(BlockStateProperties.NOTE);
            Object inst = st.getValue(BlockStateProperties.NOTEBLOCK_INSTRUMENT);
            Object snd = inst.getClass().getMethod("getSoundEvent").invoke(inst);
            if (snd instanceof net.minecraft.core.Holder<?> h) snd = h.value();
            if (snd instanceof net.minecraft.sounds.SoundEvent ev) {
                float pitch = (float) Math.pow(2.0, (note - 12) / 12.0);
                mc.level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, ev, SoundSource.RECORDS, 3.0F, pitch, false);
            }
            mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.NOTE, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, note / 24.0, 0.0, 0.0);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    /** The item frame you are aiming at, or null. */
    private static net.minecraft.world.entity.decoration.ItemFrame aimedFrame(Minecraft mc) {
        if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr
                && ehr.getEntity() instanceof net.minecraft.world.entity.decoration.ItemFrame fr && !fr.isRemoved()) return fr;
        return null;
    }

    /** Item frames, local only: right click puts in / rotates, left click takes the item out, then breaks the frame. */
    private static boolean frameAction(Minecraft mc, ItemStack held, boolean use) {
        try {
            var fr = aimedFrame(mc);
            if (fr == null || mc.level == null) return false;
            ItemStack in = fr.getItem();
            double x = fr.getX(), y = fr.getY(), z = fr.getZ();
            if (use) {
                if (in.isEmpty()) {
                    if (held.isEmpty()) return false;
                    fr.setItem(held.copyWithCount(1));
                    held.shrink(1);
                    sfx("ITEM_FRAME_ADD_ITEM", SoundSource.BLOCKS, 1.0F, 1.0F, x, y, z);
                } else {
                    fr.setRotation((fr.getRotation() + 1) % 8);
                    sfx("ITEM_FRAME_ROTATE_ITEM", SoundSource.BLOCKS, 1.0F, 1.0F, x, y, z);
                }
            } else if (!in.isEmpty()) {
                spawnLoot(mc, x, y, z, in.copy());
                fr.setItem(ItemStack.EMPTY);
                sfx("ITEM_FRAME_REMOVE_ITEM", SoundSource.BLOCKS, 1.0F, 1.0F, x, y, z);
            } else {
                boolean glow = fr.getClass().getSimpleName().contains("Glow");
                spawnLoot(mc, x, y, z, new ItemStack(glow ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME));
                sfx("ITEM_FRAME_BREAK", SoundSource.BLOCKS, 1.0F, 1.0F, x, y, z);
                mc.level.removeEntity(fr.getId(), Entity.RemovalReason.DISCARDED);
            }
            startSwing();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void cancelMining(Minecraft mc) {
        if (miningPos != null && mc.level != null) mc.level.destroyBlockProgress(PUPPET_ID, miningPos, -1);
        miningPos = null;
        miningProgress = 0;
    }

    // ---- sounds: the game's own, played locally at the ghost body ------------------------------------------------
    private static final Map<String, net.minecraft.sounds.SoundEvent> soundCache = new HashMap<>();

    /** Looks a vanilla sound up by its SoundEvents field name, so a renamed one only costs that one sound. */
    private static net.minecraft.sounds.SoundEvent soundNamed(String name) {
        if (soundCache.containsKey(name)) return soundCache.get(name);
        net.minecraft.sounds.SoundEvent found = null;
        try {
            Object o = SoundEvents.class.getField(name).get(null);
            if (o instanceof net.minecraft.core.Holder<?> h && h.value() instanceof net.minecraft.sounds.SoundEvent ev) found = ev;
            else if (o instanceof net.minecraft.sounds.SoundEvent ev) found = ev;
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        soundCache.put(name, found);
        return found;
    }

    private static void sfx(String name, SoundSource source, float volume, float pitch, double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.sounds.SoundEvent ev = soundNamed(name);
        if (ev == null || mc.level == null) return;
        try { mc.level.playLocalSound(x, y, z, ev, source, volume, pitch, false); } catch (RuntimeException ignored) { }
    }

    /** A vanilla sound at the ghost body. */
    private static void sfx(String name, float volume, float pitch) {
        if (camera == null) return;
        sfx(name, SoundSource.PLAYERS, volume, pitch, camera.getX(), camera.getY(), camera.getZ());
    }

    private static float jitter() { return (float) ((Math.random() - Math.random()) * 0.2 + 1.0); }

    /** A block's own sound (step, place, hit, fall) at a position. */
    private static void blockSfx(BlockState st, int kind, float volMul, float pitchMul, double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || st == null || st.isAir()) return;
        try {
            net.minecraft.world.level.block.SoundType t = st.getSoundType();
            net.minecraft.sounds.SoundEvent ev = switch (kind) {
                case 0 -> t.getStepSound();
                case 1 -> t.getPlaceSound();
                case 2 -> t.getHitSound();
                default -> t.getFallSound();
            };
            mc.level.playLocalSound(x, y, z, ev, SoundSource.BLOCKS, t.getVolume() * volMul, t.getPitch() * pitchMul, false);
        } catch (RuntimeException ignored) { }
    }

    private static int mineSoundTick;
    /** Vanilla's totem pop: the big totem that wobbles across the screen (GameRenderer#displayItemActivation). */
    private static void showTotemActivation(Minecraft mc) {
        try {
            for (Object host : new Object[] { mc.gameRenderer, mc.gui }) { // the method moved between versions
                if (host == null) continue;
                for (java.lang.reflect.Method m : host.getClass().getMethods()) {
                    if (m.getName().equals("displayItemActivation") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == ItemStack.class) {
                        m.invoke(host, new ItemStack(Items.TOTEM_OF_UNDYING));
                        return;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private static String hurtSound; // set just before hurt() when the damage has its own sound (falling)
    private static double stepDist, nextStep = 1.0;
    private static boolean wasInWaterSfx;

    // ---- dropped-items despawn timer ---------------------------------------------------------------------------
    private static final int ITEM_LIFETIME = 6000; // vanilla: dropped items live 5 minutes (ticks in a loaded chunk)
    private static LocalPlayer timerPlayer;
    private static int itemAge, timerChunkX, timerChunkZ;
    private static boolean itemChunkLoaded = true;

    /** Seconds until the items you dropped when you died despawn (counts only while their chunk is loaded). */
    public static int itemSecondsLeft() { return Math.max(0, (ITEM_LIFETIME - itemAge + 19) / 20); }
    public static boolean itemChunkLoaded() { return itemChunkLoaded; }

    private static void tickItemTimer(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || p != timerPlayer || !p.isDeadOrDying()) return;
        itemChunkLoaded = mc.level.hasChunk(timerChunkX, timerChunkZ);
        if (itemChunkLoaded && itemAge < ITEM_LIFETIME) itemAge++; // an unloaded chunk does not tick, so neither do the items
    }

    // ---- vanilla death messages (shown only in your own chat) -------------------------------------------------
    private static Component pendingCause;

    private static Component selfName() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null ? mc.player.getDisplayName() : Component.literal("You");
    }

    /** Remembers what is about to hurt you, using vanilla's own "death.attack.<key>" wording. */
    private static void cause(String key, Object... more) {
        Object[] args = new Object[1 + more.length];
        args[0] = selfName();
        System.arraycopy(more, 0, args, 1, more.length);
        pendingCause = Component.translatable("death.attack." + key, args);
    }

    /** "was blown up by <player>" when another player is close to the blast, otherwise "blew up". */
    private static void explosionCause(Minecraft mc, Vec3 center) {
        Player near = null;
        double best = 20.0 * 20.0;
        if (KillerDuel.entity() instanceof Player kd && kd.position().distanceToSqr(center) < best) { near = kd; best = kd.position().distanceToSqr(center) - 1.0; } // the rematch copy gets the blame
        if (mc.level != null) {
            for (Player pl : mc.level.players()) {
                if (pl == mc.player || pl == puppet || ghostIds.contains(pl.getId()) || GhostPeers.realUuid(pl) != null) continue;
                double d = pl.position().distanceToSqr(center);
                if (d < best) { best = d; near = pl; }
            }
        }
        if (near != null) cause("explosion.player", near.getDisplayName());
        else cause("explosion");
    }

    private static void projectileCause(Projectile pr) {
        Entity who = pr.getOwner();
        if (who == null) { cause("generic"); return; }
        String type = BuiltInRegistries.ENTITY_TYPE.getKey(pr.getType()).getPath();
        String key = type.contains("fireball") ? "fireball" : type.equals("trident") ? "trident"
                : type.contains("arrow") ? "arrow" : "thrown";
        cause(key, who.getDisplayName());
    }

    private static void meleeCause(LivingEntity le) {
        cause(le instanceof Player ? "player" : "mob", le.getDisplayName());
    }

    /** Prints the vanilla death message in your chat, on your screen only. */
    private static void announceDeath(Component why) {
        try {
            Minecraft mc = Minecraft.getInstance();
            Component msg = why != null ? why : Component.translatable("death.attack.generic", selfName());
            if (mc.player == null) return;
            boolean sent = false;
            try { // the client's own "show this line in my chat" call: nothing is sent to the server or other players
                mc.player.getClass().getMethod("displayClientMessage", Component.class, boolean.class).invoke(mc.player, msg, false);
                sent = true;
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
            if (!sent) mc.player.sendSystemMessage(msg);
        } catch (RuntimeException ignored) { }
    }

    private static void hurt(Minecraft mc, double amount) {
        if (!superLife) return; // already dead this tick (e.g. drowning then fire): don't end the extra life twice
        String kind = dmgKind;
        dmgKind = "";
        Component why = pendingCause;
        pendingCause = null;
        if (!bypassResistance) { // vanilla Resistance: 20% less damage per level, none at level 5
            int res = effectLevel("resistance");
            if (res > 0) amount = amount * Math.max(0.0, 1.0 - 0.2 * res);
        }
        if (!bypassResistance) amount = protect(amount, kind);
        if (amount <= 0.0) return;
        if (superAbsorb > 0.0) { // Absorption hearts take the hit first
            double soak = Math.min(superAbsorb, amount);
            superAbsorb -= soak;
            amount -= soak;
        }
        superHealth -= amount;
        String hs = hurtSound; hurtSound = null;
        if (hs == null) hs = headUnderwater && superAir <= 0 ? "PLAYER_HURT_DROWN" : burnTicks > 0 ? "PLAYER_HURT_ON_FIRE" : "PLAYER_HURT";
        sfx(hs, 1.0F, jitter());
        hurtTicks = 10;
        invulnTicks = 10;
        superExhaustion += 0.1F; // vanilla: taking damage costs a little hunger
        if (superHealth <= 0) {
            ItemStack totem = ItemStack.EMPTY;
            if (owner != null) {
                if (owner.getMainHandItem().is(Items.TOTEM_OF_UNDYING)) totem = owner.getMainHandItem();
                else if (owner.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) totem = owner.getOffhandItem();
            }
            if (!totem.isEmpty()) { // a totem in your hand saves you, like vanilla (health back to half a heart)
                totem.shrink(1);
                superHealth = 1.0;
                // vanilla Totem of Undying: clears every effect, then Regeneration II (45 s), Absorption II (5 s) and Fire Resistance (40 s)
                clearEffects();
                applyFx(mc, quickFx("regeneration", 1, 900), 1.0, 1.0, 1);
                applyFx(mc, quickFx("absorption", 1, 100), 1.0, 1.0, 1);
                applyFx(mc, quickFx("fire_resistance", 0, 800), 1.0, 1.0, 1);
                sfx("TOTEM_USE", 1.0F, 1.0F);
                showTotemActivation(mc); // the game's own floating totem on screen
                if (camera != null) { // the totem's golden burst
                    for (int i = 0; i < 40; i++) {
                        mc.level.addParticle(ParticleTypes.TOTEM_OF_UNDYING, camera.getX() + (Math.random() - 0.5) * 0.8,
                                camera.getY() + Math.random() * 1.8, camera.getZ() + (Math.random() - 0.5) * 0.8,
                                (Math.random() - 0.5) * 0.6, Math.random() * 0.6, (Math.random() - 0.5) * 0.6);
                    }
                }
                return;
            }
            superHealth = 0;
            KillerDuel.lost(); // the scoreboard
            sfx("PLAYER_DEATH", 1.0F, jitter());
            announceDeath(why);
            ClipRecorder.onDeath(Minecraft.getInstance()); // a Second Chance death is clipped too
            endSuperLife();
            diedAgainPending = true; // handled at the start of the next tick, outside the physics code
        }
    }

    public static double stepX() { return stepX; }
    public static double stepZ() { return stepZ; }

    /**
     * Living entities take their camera yaw from the head rotation, not from yRot, so after turning the ghost
     * body its head has to be turned by the same amount (current and previous value, like Entity.turn does).
     */
    public static void syncHeadYaw(Entity e, float delta) {
        if (e instanceof LivingEntity living) {
            living.yHeadRot += delta;
            living.yHeadRotO += delta;
        }
    }

    /** The entity that mouse-look should rotate: the ghost body when walking, otherwise the freecam. */
    public static Entity lookEntity() { return puppet != null ? puppet : camera; }
    public static LocalPlayer owner() { return owner; }
    public static Vec3 velocity() { return velocity; }
    /** How far the camera or ghost actually moved last tick, in blocks per tick (0 when standing still). */
    public static double speed() { return movedSpeed; }
    public static KeyMapping menuKey() { return menuKey; }
    public static KeyMapping lostItemsKey() { return lostItemsKey; }
    public static KeyMapping returnKey() { return returnKey; }

    /** True if this key press is the (possibly rebound) DeathCam menu key. */
    public static boolean isMenuKey(KeyEvent event) { return menuKey != null && menuKey.matches(event); }

    private static java.lang.reflect.Field[] bobFields; // xBob, xBobO, yBob, yBobO of the dead player (null until looked up)
    private static boolean bobLookedUp;

    /**
     * Vanilla sways the first-person hands by (look direction - "bob" direction). The bob values are only updated
     * while the player is alive, but Second Chance keeps turning the dead player's look direction to follow you, so the
     * difference grows with every turn and pushes held items sideways off the screen. Called every frame the hands
     * are drawn: it makes the bob values equal to the look direction, so there is no sway offset.
     * Fields are found by reflection, so a rename just leaves the old behaviour instead of breaking the mod.
     */
    public static void neutralizeHandSway() {
        LocalPlayer o = owner;
        if (o == null) return;
        if (!bobLookedUp) {
            bobLookedUp = true;
            String[] names = {"xBob", "xBobO", "yBob", "yBobO"};
            java.lang.reflect.Field[] found = new java.lang.reflect.Field[names.length];
            boolean all = true;
            for (int i = 0; i < names.length; i++) {
                for (Class<?> k = o.getClass(); k != null && found[i] == null; k = k.getSuperclass()) {
                    try {
                        java.lang.reflect.Field f = k.getDeclaredField(names[i]);
                        if (f.getType() == float.class) { f.setAccessible(true); found[i] = f; }
                    } catch (ReflectiveOperationException | RuntimeException ignored) {
                        // not in this class: try its parent
                    }
                }
                if (found[i] == null) all = false;
            }
            bobFields = all ? found : null;
        }
        if (bobFields == null) return;
        try {
            bobFields[0].setFloat(o, o.getXRot());
            bobFields[1].setFloat(o, o.getXRot());
            bobFields[2].setFloat(o, o.getYRot());
            bobFields[3].setFloat(o, o.getYRot());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            bobFields = null;
        }
    }

    // ---- first-person equip animation (the item lowers, swaps, and rises like vanilla) ----------------------
    private static LocalPlayer handFor;
    private static ItemStack handShown = ItemStack.EMPTY;
    private static float handHeight, oHandHeight;

    private static void tickHand() {
        LocalPlayer o = owner;
        if (o == null) { handFor = null; return; }
        if (handFor != o) { // fresh start: the first item rises into view
            handFor = o;
            handShown = ItemStack.EMPTY;
            handHeight = oHandHeight = 0.0F;
        }
        ItemStack cur = o.getMainHandItem();
        boolean same = sameForHand(handShown, cur);
        oHandHeight = handHeight;
        handHeight += Math.max(-0.4F, Math.min(0.4F, (same ? 1.0F : 0.0F) - handHeight)); // vanilla's step
        if (handHeight < 0.1F || same) handShown = cur;
    }

    /** Same item for the equip animation; two maps are the same item but not the same map. */
    private static boolean sameForHand(ItemStack shown, ItemStack cur) {
        if (!ItemStack.isSameItem(shown, cur)) return false;
        if (cur.is(Items.FILLED_MAP)) return java.util.Objects.equals(shown.get(DataComponents.MAP_ID), cur.get(DataComponents.MAP_ID));
        return true;
    }

    /** What is really in your hand right now (empty once the Second Chance gear has been taken back). */
    public static ItemStack currentHandItem() {
        if (spectating != null) return spectating.getMainHandItem(); // you are looking through their eyes: their hand
        if (!isGhost() && !superLife) return ItemStack.EMPTY; // plain freecam: you do not keep what you held when you died
        return owner == null ? ItemStack.EMPTY : owner.getMainHandItem();
    }

    /** The off-hand item to draw: the spectated player's, or null to leave the game's own. */
    public static ItemStack spectatedOffhand() {
        if (spectating != null) return sane(spectating.getOffhandItem());
        return isActive() && !isGhost() && !superLife ? ItemStack.EMPTY : null; // plain freecam: empty off hand too
    }

    /**
     * Safety check for what other players are shown holding: a stack can never hold more than its item allows (a sword,
     * spear or other tool is always exactly one), whatever count a server or a glitch sent. Returns the stack itself
     * when it is fine, otherwise a corrected copy (the real stack is never touched).
     */
    public static ItemStack sane(ItemStack st) {
        if (st == null || st.isEmpty()) return st;
        try {
            int max = Math.max(1, st.getMaxStackSize());
            if (st.getCount() > max) { ItemStack fixed = st.copy(); fixed.setCount(max); return fixed; }
        } catch (RuntimeException ignored) { }
        return st;
    }

    /** True while your attack is still recharging: the hand is meant to be lowered then (vanilla's reload dip), not stuck. */
    public static boolean attackRecharging() { return owner != null && owner.getAttackStrengthScale(0.0F) < 1.0F; }
    public static boolean heldIsSpear() { return owner != null && BuiltInRegistries.ITEM.getKey(owner.getMainHandItem().getItem()).getPath().endsWith("_spear"); }
    public static boolean handAnimating() { return handFor != null && handFor == owner; }
    public static float handHeight() { return handHeight; }
    public static float oldHandHeight() { return oHandHeight; }
    public static ItemStack handShown() { return handShown; }

    /**
     * True while another mod (Freecam, Replay-style cameras...) has put its own entity in charge of the view. DeathCam
     * then leaves the camera alone and stops moving the ghost body from your keys, so those mods work in Second Chance.
     */
    private static Entity foreignSeen;

    public static boolean foreignCamera(Minecraft mc) {
        Entity e = mc.getCameraEntity();
        return ghostMode && e != null && e != puppet && e != camera && e != owner;
    }

    /** True while Second Chance has local gear, so items taken from a remembered container can be received. */
    public static boolean canReceiveItems() { return superLife && gearGiven && owner != null; }

    /** Adds a stack to your local Second Chance inventory. Whatever does not fit stays in the stack. */
    public static void giveLocal(ItemStack stack) {
        if (!canReceiveItems()) return;
        owner.getInventory().add(stack);
        if (puppet != null) {
            var from = owner.getInventory();
            var to = puppet.getInventory();
            for (int i = 0; i < 36 && i < from.getContainerSize(); i++) to.setItem(i, from.getItem(i));
        }
    }

    /** Same interpolation vanilla's LivingEntity#getAttackAnim uses, fed by our own swing state. */
    public static float attackAnim(float partialTick) {
        if (spectating != null) { // their swing, not ours
            try { return spectating.getAttackAnim(partialTick); } catch (RuntimeException ignored) { }
        }
        if (superLife && puppet != null) { // the ghost body swings with the item's real swing length (spear jab, mace...)
            try {
                float p = puppet.getAttackAnim(partialTick);
                if (p > 0.0F) return p;
            } catch (RuntimeException ignored) { }
        }
        float diff = swingProgress - oSwingProgress;
        if (diff < 0.0F) diff += 1.0F;
        return oSwingProgress + diff * partialTick;
    }

    private static void resetSwing() {
        swinging = false; swingTicks = 0; swingProgress = 0; oSwingProgress = 0;
        swingCooldown = 0; swingCooldownMax = 0;
    }

    /** Vanilla attack speeds (attacks per second) by item: fist 4, sword 1.6, pickaxe 1.2, axes and hoes by tier, etc. */
    private static double heldAttackSpeed() {
        if (owner == null || !gearGiven) return 4.0;
        ItemStack held = owner.getMainHandItem();
        if (held.isEmpty()) return 4.0;
        String id = held.getItem().getDescriptionId();
        id = id.substring(id.lastIndexOf('.') + 1); // e.g. "item.minecraft.diamond_sword" -> "diamond_sword"
        if (id.endsWith("_sword")) return 1.6;
        if (id.endsWith("_pickaxe")) return 1.2;
        if (id.endsWith("_shovel")) return 1.0;
        if (id.endsWith("_axe")) {
            if (id.startsWith("wooden_") || id.startsWith("stone_")) return 0.8;
            return id.startsWith("iron_") ? 0.9 : 1.0;
        }
        if (id.endsWith("_hoe")) {
            if (id.startsWith("stone_")) return 2.0;
            if (id.startsWith("iron_")) return 3.0;
            if (id.startsWith("diamond_") || id.startsWith("netherite_")) return 4.0;
            return 1.0; // wooden, golden
        }
        if (id.equals("trident")) return 1.1;
        if (id.equals("mace")) return 0.6;
        return 4.0;
    }

    /** Vanilla's recharge time: 20 / attack speed ticks, and the attack is ready once (ticks + 0.5) reaches that. */
    private static int swingCooldownTicks() {
        double delay = 20.0 / heldAttackSpeed();
        return Math.max(1, (int) Math.ceil(delay - 0.5));
    }

    private static String heldKey = ""; // kept for compatibility; slot swaps no longer touch the attack cooldown

    private static java.lang.reflect.Field attackTickerField;
    private static int lastAttackTicker;
    private static final ArrayList<AttributeModifier> appliedSpeedMods = new ArrayList<>();

    /**
     * Feeds the dead player the data vanilla's own attack recharge uses, so the crosshair indicator and the hand
     * dipping and rising after a swing are vanilla's, not imitations: the weapon's attack-speed modifiers go onto
     * the player's attack-speed attribute (the client normally only gets those from the server), and the recharge
     * timer is advanced here if the game is not already advancing it for a dead player.
     */
    private static void tickAttackRecharge() {
        if (owner == null) return;
        try {
            AttributeInstance speed = owner.getAttribute(Attributes.ATTACK_SPEED);
            if (speed != null) {
                ArrayList<AttributeModifier> wanted = new ArrayList<>();
                ItemStack held = owner.getMainHandItem();
                if (!held.isEmpty()) {
                    held.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                        if (attribute.equals(Attributes.ATTACK_SPEED)) wanted.add(modifier);
                    });
                }
                if (!wanted.equals(appliedSpeedMods)) {
                    for (AttributeModifier m : appliedSpeedMods) speed.removeModifier(m.id());
                    appliedSpeedMods.clear();
                    for (AttributeModifier m : wanted) {
                        speed.addOrReplacePermanentModifier(m);
                        appliedSpeedMods.add(m);
                    }
                }
            }
            if (attackTickerField == null) {
                for (Class<?> k = owner.getClass(); k != null && attackTickerField == null; k = k.getSuperclass()) {
                    try {
                        java.lang.reflect.Field f = k.getDeclaredField("attackStrengthTicker");
                        f.setAccessible(true);
                        attackTickerField = f;
                    } catch (NoSuchFieldException ignored) {
                        // try the parent class
                    }
                }
            }
            if (attackTickerField != null) {
                int now = attackTickerField.getInt(owner);
                if (now == lastAttackTicker) { // nobody advanced it since last tick: do it
                    now++;
                    attackTickerField.setInt(owner, now);
                }
                lastAttackTicker = now;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            attackTickerField = null;
        }
    }

    /** Takes the borrowed attack-speed modifiers off again when Second Chance ends. */
    private static void clearAttackRecharge() {
        try {
            if (owner != null) {
                AttributeInstance speed = owner.getAttribute(Attributes.ATTACK_SPEED);
                if (speed != null) for (AttributeModifier m : appliedSpeedMods) speed.removeModifier(m.id());
            }
        } catch (RuntimeException ignored) {
            // the attribute is only cosmetic bookkeeping
        }
        appliedSpeedMods.clear();
    }

    private static void landingDust(Minecraft mc, Marker c, double fall) {
        BlockState below = mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() - 0.2, c.getZ()));
        if (below.isAir()) return;
        int count = (int) Math.min(24.0, fall * 5.0);
        for (int i = 0; i < count; i++) {
            mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, below),
                    c.getX() + (Math.random() - 0.5) * 0.7, c.getY() + 0.1, c.getZ() + (Math.random() - 0.5) * 0.7,
                    (Math.random() - 0.5) * 0.4, 0.15, (Math.random() - 0.5) * 0.4);
        }
    }

    public static void copyBurst(Minecraft mc, Vec3 at) { portalBurst(mc, at); }

    private static void portalBurst(Minecraft mc, Vec3 at) {
        for (int i = 0; i < 32; i++) {
            mc.level.addParticle(ParticleTypes.PORTAL, at.x + (Math.random() - 0.5) * 0.6, at.y + Math.random() * 1.8,
                    at.z + (Math.random() - 0.5) * 0.6, (Math.random() - 0.5) * 1.5, (Math.random() - 0.5) * 1.5,
                    (Math.random() - 0.5) * 1.5);
        }
    }

    /** Swaps the item in your hand with the offhand item. Both inventories share the same stacks. */
    private static void swapOffhand() {
        if (owner == null) return;
        var inv = owner.getInventory();
        int slot = inv.getSelectedSlot();
        ItemStack main = inv.getItem(slot);
        ItemStack off = owner.getOffhandItem();
        if (main.isEmpty() && off.isEmpty()) return;
        inv.setItem(slot, off);
        owner.setItemSlot(EquipmentSlot.OFFHAND, main);
        if (puppet != null) {
            puppet.getInventory().setItem(slot, off);
            puppet.setItemSlot(EquipmentSlot.OFFHAND, main);
        }
        offhandRef = main;
        eatTicks = 0; drinkTicks = 0; bowCharge = 0; spearTicks = 0; // what you were using is not in your hand any more
        sfx("ARMOR_EQUIP_GENERIC", 0.3F, 1.2F);
    }

    private static void startSwing() {
        // The swing animation always plays when you swing. (It used to be skipped while the attack cooldown was
        // still recharging, so swords and tools only animated once the reload bar was full.) Like in vanilla, a
        // swing simply restarts the cooldown instead of being ignored.
        // vanilla rule: allow a new swing if idle or already past the halfway point
        if (!swinging || swingTicks >= SWING_DURATION / 2 || swingTicks < 0) {
            swingTicks = -1;
            swinging = true;
            if (puppet != null) puppet.swing(InteractionHand.MAIN_HAND); // visible in third person
        }
    }

    /** Vanilla restarts the attack recharge only when you attack or swing at nothing (not when mining, placing or using items). */
    private static void resetAttackRecharge() {
        if (!superLife) return;
        swingCooldownMax = swingCooldownTicks();
        swingCooldown = swingCooldownMax;
        if (owner != null) { owner.resetAttackStrengthTicker(); lastAttackTicker = 0; }
    }

    private static void tickSwing() {
        if (swingCooldown > 0) swingCooldown--;
        oSwingProgress = swingProgress;
        if (swinging) {
            swingTicks++;
            if (swingTicks >= SWING_DURATION) { swingTicks = 0; swinging = false; }
        } else {
            swingTicks = 0;
        }
        swingProgress = (float) swingTicks / SWING_DURATION;
    }

    @Override
    public void onInitializeClient() {
        DeathCamConfig.load();
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.deathcam.open_menu", InputConstants.KEY_F10, Category.MISC));
        lostItemsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.deathcam.lost_items", InputConstants.KEY_F12, Category.MISC));
        // "Back to the death screen". Left unbound it simply follows the vanilla inventory key (E unless you changed it),
        // exactly like before. Binding it to its own key avoids two actions sharing one key.
        returnKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.deathcam.return_to_death", InputConstants.KEY_R, Category.MISC));
        prevPlayerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.deathcam.prev_player", InputConstants.KEY_LBRACKET, Category.MISC));
        nextPlayerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.deathcam.next_player", InputConstants.KEY_RBRACKET, Category.MISC));
        copyCoordsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.deathcam.copy_coords", InputConstants.UNKNOWN.getValue(), Category.MISC));
        ContainerMemory.init();
        ClipRecorder.init();
        KillerDuel.init();
        PacketGuard.init();
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            try { migrateReturnKey(mc); guardGear(); tick(mc); refreshGear(); } catch (RuntimeException e) { failSafe(mc, e); }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try { guardGear(); endTick(mc); refreshGear(); } catch (RuntimeException e) { failSafe(mc, e); }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("deathcam", "freecam_hud"), DeathCamHud::render);
    }

    public static void enter(Minecraft mc) {
        ItemSupport.writeReportOnce();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || !p.isDeadOrDying()) return;
        if (p != timerPlayer) { // a new death: the 5 minutes start now
            timerPlayer = p;
            itemAge = 0;
            timerChunkX = p.chunkPosition().x();
            timerChunkZ = p.chunkPosition().z();
            itemChunkLoaded = true;
        }
        Marker m = new Marker(p.getType(), mc.level);
        m.setPos(p.getX(), p.getY(), p.getZ());
        m.setYRot(p.getYRot());
        m.setXRot(p.getXRot());
        m.xo = m.getX(); m.yo = m.getY(); m.zo = m.getZ();
        m.yRotO = m.getYRot(); m.xRotO = m.getXRot();
        m.setSilent(true);
        ghostMode = false;
        ghostH = Vec3.ZERO;
        ghostVy = 0;
        superLife = false;
        ghostSwimming = false;
        ghostCrouching = false;
        camera = m;
        owner = p;
        spectating = null;
        velocity = Vec3.ZERO;
        resetSwing();
        mc.setCameraEntity(m);
        if (!smartCullSaved) {
            savedSmartCull = mc.smartCull;
            smartCullSaved = true;
        }
        mc.smartCull = false;
        mc.gui.setScreen(null); // GuiMixin stops this from reopening the death screen
    }

    /** Leaves freecam without touching any screen (used when the game state changed under us). */
    private static void stop(Minecraft mc) {
        KillerDuel.stop(mc);
        endSpectatorMirror();
        movedSpeed = 0;
        takeGear(mc);
        removePuppet(mc);
        spectating = null;
        camera = null;
        owner = null;
        velocity = Vec3.ZERO;
        ghostMode = false;
        ghostH = Vec3.ZERO;
        ghostVy = 0;
        superLife = false;
        localEdits.clear();
        flowActive.clear();
        drains.clear();
        heldKey = "";
        headUnderwater = false;
        superAir = AIR_MAX;
        hitProjectiles.clear();
        ghostSwimming = false;
        ghostCrouching = false;
        resetSwing();
        if (smartCullSaved) {
            mc.smartCull = savedSmartCull;
            smartCullSaved = false;
        }
        if (mc.player != null) mc.setCameraEntity(mc.player);
    }

    /** @param showDeathScreen true when the player is still dead and wants the respawn buttons back */
    public static void exit(Minecraft mc, boolean showDeathScreen) {
        if (camera == null) return;
        stop(mc);
        if (showDeathScreen) mc.gui.setScreen(null); // player is dead -> vanilla reopens DeathScreen
    }

    /** Switches between flying freecam and walking as a ghost. */
    public static void setGhostMode(Minecraft mc, boolean on) {
        Marker c = camera;
        if (c == null || mc.level == null) return;
        ghostH = Vec3.ZERO;
        ghostVy = 0;
        stepX = stepZ = 0;
        velocity = Vec3.ZERO;
        endSuperLife();    // the extra life only exists while reanimated
        ghostSwimming = false;
        ghostCrouching = false;
        fallDistance = 0;
        superAir = AIR_MAX;
        headUnderwater = false;

        if (on) {
            if (owner != null && (!mc.level.hasChunkAt(c.blockPosition()) || !mc.level.noCollision(c))) {
                // started inside rock or past the loaded area: drop back at the death spot
                c.setPos(owner.getX(), owner.getY(), owner.getZ());
            }
            c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ();
            c.noPhysics = false; // Marker starts with collisions off; ghost mode turns them on
            ghostMode = true;
            spawnPuppet(mc, c);
        } else {
            ghostMode = false;
            c.noPhysics = true;
            if (puppet != null) { // keep looking the same way when going back to flying
                c.setYRot(puppet.getYRot());
                c.setXRot(puppet.getXRot());
                c.yRotO = c.getYRot();
                c.xRotO = c.getXRot();
            }
            removePuppet(mc);
            mc.setCameraEntity(c);
        }
    }

    /** Creates the visible ghost body: a client-only player entity with a red glow outline. */
    private static void spawnPuppet(Minecraft mc, Marker c) {
        try {
            spawnPuppetUnchecked(mc, c);
            puppetError = null;
        } catch (RuntimeException | LinkageError e) {
            puppet = null;
            puppetError = e.getClass().getSimpleName() + ": " + e.getMessage();
            System.err.println("[DeathCam] could not create the ghost body: " + puppetError);
            e.printStackTrace();
            mc.gui.hud.setOverlayMessage(Component.literal("DeathCam: could not create the body (" + puppetError + ")"), false);
        }
    }

    private static void spawnPuppetUnchecked(Minecraft mc, Marker c) {
        removePuppet(mc);
        // Different UUID from the real player, otherwise the level refuses the duplicate.
        RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), mc.getUser().getName()));
        // Copy the authenticated player's skin/cape texture properties onto the client-only ghost profile.
        // Keep a distinct UUID so the level can contain both the dead player and the reanimated body.
        // The property map of a GameProfile is immutable in current versions and putAll throws, which used to abort
        // the whole spawn (no body, no gear). The skin is also borrowed by AbstractClientPlayerMixin, so this is optional.
        if (mc.player != null) {
            try {
                p.getGameProfile().properties().putAll(mc.player.getGameProfile().properties());
            } catch (RuntimeException ignored) {
                // keep going without copied texture properties
            }
        }
        showAllSkinLayers(p);
        p.setId(PUPPET_ID);
        p.setPos(c.getX(), c.getY(), c.getZ());
        p.setYRot(c.getYRot());
        p.setXRot(c.getXRot());
        p.xo = p.getX(); p.yo = p.getY(); p.zo = p.getZ();
        p.yRotO = p.getYRot(); p.xRotO = p.getXRot();
        p.yHeadRot = p.yHeadRotO = p.getYRot();
        p.yBodyRot = p.yBodyRotO = p.getYRot();
        p.setNoGravity(true);
        p.setGlowingTag(true); // outline colour comes from EntityMixin (red)
        mc.level.addEntity(p);
        puppet = p;
        if (gearGiven && owner != null) { // a re-created body must hold the same local gear again
            int n = Math.min(36, Math.min(owner.getInventory().getContainerSize(), p.getInventory().getContainerSize()));
            for (int i = 0; i < n; i++) p.getInventory().setItem(i, owner.getInventory().getItem(i));
            p.getInventory().setSelectedSlot(owner.getInventory().getSelectedSlot());
        }
        mc.setCameraEntity(p); // vanilla hides the camera entity in first person and shows it in F5 view
    }

    /**
     * A client-only player never receives the "which skin layers are visible" setting from a server, so it
     * defaults to none: no jacket, sleeves, pants or hat, which makes most skins look thin and wrong. Turn all
     * seven layers on. Done by reflection so a renamed field simply leaves the layers off instead of breaking the mod.
     */
    static void showAllSkinLayers(RemotePlayer p) {
        try {
            for (Class<?> k = p.getClass(); k != null; k = k.getSuperclass()) {
                java.lang.reflect.Field f;
                try {
                    f = k.getDeclaredField("DATA_PLAYER_MODE_CUSTOMISATION");
                } catch (NoSuchFieldException e) {
                    continue;
                }
                f.setAccessible(true);
                Object accessor = f.get(null);
                Object data = p.getEntityData();
                for (java.lang.reflect.Method m : data.getClass().getMethods()) {
                    if (m.getName().equals("set") && m.getParameterCount() == 2) {
                        m.invoke(data, accessor, (byte) 0x7F);
                        return;
                    }
                }
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // leave the layers off
        }
    }

    private static void removePuppet(Minecraft mc) {
        if (puppet != null && mc.level != null) {
            mc.level.removeEntity(PUPPET_ID, Entity.RemovalReason.DISCARDED);
        }
        puppet = null;
    }

    /** After the world has ticked, move the ghost body to where the physics put it (keeps it smooth). */
    private static void endTick(Minecraft mc) {
        Marker c = camera;
        RemotePlayer p = puppet;
        if (c == null || p == null) return;
        // The ghost body must exist in the level to be drawn: put it back if it was lost, and never let it go invisible.
        if (mc.level != null && mc.level.getEntity(PUPPET_ID) != p) {
            if (p.isRemoved()) { spawnPuppet(mc, c); return; }
            mc.level.addEntity(p);
        }
        p.setInvisible(ghostInvisible); // the Invisibility potion hides the body
        p.setGlowingTag(!ghostInvisible);
        syncFoodData(p);
        p.setAirSupply(superAir); // vanilla's bubble bar reads the body's air, which never changes by itself
        // Fire ticks only count down on a server, so a body that was lit (it spawns where you died: lava, fire) would burn for
        // ever on this client-only entity; put it out unless Second Chance itself has set you on fire.
        if (!isBurning()) p.setRemainingFireTicks(0);
        if (owner != null && ghostMode) { // your dead body keeps whatever it died with: no leftover flames, no drowning bubbles
            if (!isBurning()) owner.setRemainingFireTicks(0);
            if (!headUnderwater) owner.setAirSupply(owner.getMaxAirSupply());
        }
        if (ghostMode && !foreignCamera(mc) && mc.getCameraEntity() != p) mc.setCameraEntity(p); // something reset the camera: take it back
        // A camera mod (Freecam...) starts its camera where YOUR player is, which in Second Chance is the dead body. The
        // first time one takes over, move its camera to the ghost body and face the way you were looking.
        Entity foreign = foreignCamera(mc) ? mc.getCameraEntity() : null;
        if (foreign != foreignSeen) {
            foreignSeen = foreign;
            if (foreign != null && foreign.position().distanceToSqr(p.position()) > 0.25) {
                foreign.setPos(p.getX(), p.getY(), p.getZ());
                foreign.xo = foreign.getX(); foreign.yo = foreign.getY(); foreign.zo = foreign.getZ();
                foreign.setYRot(p.getYRot()); foreign.setXRot(p.getXRot());
                foreign.yRotO = p.getYRot(); foreign.xRotO = p.getXRot();
            }
        }

        Entity ridden = mountedBoat;
        if (ridden != null && !ridden.isRemoved()) { // the world tick reset the boat's old position to its new one: glide, don't step
            ridden.xo = boatPrevX; ridden.yo = boatPrevY; ridden.zo = boatPrevZ;
            ridden.yRotO = boatPrevYaw;
        }
        p.xo = c.xo; p.yo = c.yo; p.zo = c.zo;
        p.setPos(c.getX(), c.getY(), c.getZ());
        // Force the same entity state vanilla uses for sprint-swimming. The renderer's swim
        // animation amount is supplied by LivingEntityMixin so the arms actually stroke.
        // The sprint flag is only set while swimming. Setting it on the ground made the camera body change speed
        // attributes and FOV mid-jump, which made the view jitter, so sprint dust is spawned by hand below.
        if (p.isSprinting() != ghostSwimming) p.setSprinting(ghostSwimming);
        if (ghostMode && ghostSprintOnGround && mc.level != null) { // vanilla's sprint dust: crumbs of the block under your feet
            BlockState under = mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() - 0.2, c.getZ()));
            if (!under.isAir()) {
                mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, under),
                        c.getX() + (Math.random() - 0.5) * c.getBbWidth(), c.getY() + 0.1, c.getZ() + (Math.random() - 0.5) * c.getBbWidth(),
                        velocity.x * -4.0, 1.5, velocity.z * -4.0);
            }
        }
        p.setDeltaMovement(velocity);                                         // splashes and dust use the real movement
        p.setSwimming(ghostSwimming);
        if (p.isShiftKeyDown() != ghostCrouching) p.setShiftKeyDown(ghostCrouching);
        // Set the pose directly. The renderer draws vanilla's crouch from it (bent body, lowered head and name,
        // slower leg swing) and the camera takes its lowered eye height from it. Relying on the game's own pose
        // update was not enough for this client-only body, so crouching only showed up as text.
        Pose wanted = gliding ? Pose.FALL_FLYING : ghostSwimming ? Pose.SWIMMING : (ghostCrouching ? Pose.CROUCHING : Pose.STANDING);
        if (p.getPose() != wanted) p.setPose(wanted);
        if (gearGiven && owner != null) { // hotbar keys and the scroll wheel change YOUR selection; mirror it onto the body
            p.getInventory().setSelectedSlot(owner.getInventory().getSelectedSlot());
        }
        if (superLife) { // vanilla's hunger bar draws these values (real textures, shaking, flashing)
            p.getFoodData().setFoodLevel(superFood);
            p.getFoodData().setSaturation(superSaturation);
        }
        // vanilla (LivingEntity#tick): the body turns toward the way you move, the head may be up to 75 degrees off it
        double bdx = p.getX() - bodyLastX, bdz = p.getZ() - bodyLastZ;
        bodyLastX = p.getX(); bodyLastZ = p.getZ();
        float bodyTarget = p.yBodyRot;
        if (bdx * bdx + bdz * bdz > 0.0025) bodyTarget = (float) (Math.atan2(bdz, bdx) * 57.2957763671875) - 90.0F;
        if (swinging || ghostSwimming || gliding) bodyTarget = p.getYRot(); // vanilla: attacking faces the look direction
        p.yBodyRotO = p.yBodyRot;
        p.yBodyRot += net.minecraft.util.Mth.wrapDegrees(bodyTarget - p.yBodyRot) * 0.3F;
        float headOff = net.minecraft.util.Mth.wrapDegrees(p.getYRot() - p.yBodyRot);
        headOff = net.minecraft.util.Mth.clamp(headOff, -75.0F, 75.0F);
        p.yBodyRot = p.getYRot() - headOff;
        if (headOff * headOff > 2500.0F) p.yBodyRot += headOff * 0.2F;
        Entity boat = mountedBoat;
        if (boat != null && !boat.isRemoved() && p.isPassenger()) { // seated: the body faces along the boat, the head turns up to 105 degrees
            float boatYaw = boat.getYRot();
            float turn = net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(p.getYRot() - boatYaw), -105.0F, 105.0F);
            p.yBodyRotO = p.yBodyRot = boatYaw;
            p.yHeadRotO = p.yHeadRot;
            p.yHeadRot = boatYaw + turn;
            stopLimbs(p); // no walking legs while sitting
        }
    }

    private static double bodyLastX, bodyLastZ;

    /** Stops the walk animation (reflection: the field's type changed between versions). */
    private static void stopLimbs(RemotePlayer p) {
        try {
            Object w = net.minecraft.world.entity.LivingEntity.class.getField("walkAnimation").get(p);
            w.getClass().getMethod("stop").invoke(w);
        } catch (ReflectiveOperationException | RuntimeException ignored) { /* the legs may swing a little */ }
    }

    /** One line describing the ghost body's state, shown in the info panel to help track down visibility problems. */
    public static String bodyDebug(Minecraft mc) {
        RemotePlayer p = puppet;
        if (p == null) return puppetError == null ? "Body: none" : "Body: none (" + puppetError + ")";
        boolean inLevel = mc.level != null && mc.level.getEntity(PUPPET_ID) == p;
        return "Body: inLevel=" + inLevel + " invis=" + p.isInvisible() + " removed=" + p.isRemoved()
                + " cam=" + (mc.getCameraEntity() == p) + " pose=" + p.getPose();
    }

    private static final double CROUCH_HEIGHT = 1.5; // vanilla's crouching hitbox height

    private static void shrinkBox(Marker c) {
        AABB box = c.getBoundingBox();
        c.setBoundingBox(new AABB(box.minX, box.minY, box.minZ, box.maxX, box.minY + CROUCH_HEIGHT, box.maxZ));
    }

    private static boolean waterAt(Minecraft mc, double x, double y, double z) {
        return mc.level.getFluidState(BlockPos.containing(x, y, z)).is(FluidTags.WATER);
    }

    private static boolean lavaAt(Minecraft mc, double x, double y, double z) {
        return mc.level.getFluidState(BlockPos.containing(x, y, z)).is(FluidTags.LAVA);
    }

    private static double horizSq(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    /** Vanilla's crouch edge safety: shorten the horizontal movement until there is ground within step height below. */
    private static Vec3 backOffFromEdge(Minecraft mc, Marker c, Vec3 m) {
        double dx = m.x, dz = m.z;
        AABB box = c.getBoundingBox();
        while (dx != 0 && mc.level.noCollision(c, box.move(dx, -STEP_HEIGHT, 0))) {
            if (dx < 0.05 && dx >= -0.05) dx = 0; else if (dx > 0) dx -= 0.05; else dx += 0.05;
        }
        while (dz != 0 && mc.level.noCollision(c, box.move(0, -STEP_HEIGHT, dz))) {
            if (dz < 0.05 && dz >= -0.05) dz = 0; else if (dz > 0) dz -= 0.05; else dz += 0.05;
        }
        while (dx != 0 && dz != 0 && mc.level.noCollision(c, box.move(dx, -STEP_HEIGHT, dz))) {
            if (dx < 0.05 && dx >= -0.05) dx = 0; else if (dx > 0) dx -= 0.05; else dx += 0.05;
            if (dz < 0.05 && dz >= -0.05) dz = 0; else if (dz > 0) dz -= 0.05; else dz += 0.05;
        }
        return new Vec3(dx, m.y, dz);
    }

    /**
     * One tick of walking physics for the ghost, using vanilla's numbers: ground acceleration 0.1 (x1.3 sprinting)
     * with 0.546 ground friction, 0.02 air acceleration with 0.91 drag, gravity 0.08 with 0.98 drag, jump 0.42.
     */
    private static void tickGhost(Minecraft mc, Marker c, boolean allowInput) {
        boolean wasOnGround = c.onGround();
        Vec3 start = c.position();

        double f = 0, st = 0;
        boolean jump = false, sneak = false, sprint = false;
        if (allowInput) {
            f = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
            st = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
            jump = mc.options.keyJump.isDown();
            sneak = mc.options.keyShift.isDown();
            sprint = mc.options.keySprint.isDown();
        }

        double yaw = Math.toRadians(c.getYRot());
        Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3 wish = forward.scale(f).add(right.scale(st));
        wish = wish.lengthSqr() > 1.0E-6 ? wish.normalize().scale(0.98) : Vec3.ZERO; // vanilla scales input by 0.98
        boolean canSprint = !superLife || superFood > 6; // vanilla: no sprinting at 6 food or less
        boolean usingItem = eatTicks > 0 || drinkTicks > 0 || bowCharge > 0;
        boolean sprinting = sprint && f > 0 && !sneak && canSprint && !usingItem; // vanilla: using an item ends sprinting
        double speedMul = (sprinting ? 1.3 : 1.0) * (sneak ? 0.3 : 1.0) * (usingItem ? 0.2 : 1.0) * moveEffectMul(); // and slows you to a fifth

        // In water or lava if the feet or the body are in it. Only WATER can be swum in: lava is thick and slow, you
        // wade through it (Space still pushes you up a little) but you cannot sprint-swim, like vanilla.
        boolean inWater = waterAt(mc, c.getX(), c.getY() + 0.1, c.getZ()) || waterAt(mc, c.getX(), c.getY() + 0.9, c.getZ());
        boolean inLava = !inWater && (lavaAt(mc, c.getX(), c.getY() + 0.1, c.getZ()) || lavaAt(mc, c.getX(), c.getY() + 0.9, c.getZ()));
        boolean inLiquid = inWater || inLava;
        boolean swimming = inWater && sprinting; // sprint + forward = swim where you look, like vanilla
        ghostSwimming = swimming;
        ghostSprintOnGround = sprinting && wasOnGround && !swimming; // vanilla sprint dust comes from the sprinting flag
        boolean crouching = sneak && !swimming;  // Shift crouches everywhere, in water too (where it also dives); swimming has its own pose
        // like vanilla: if you let go of Shift under a low ceiling you stay crouched until there is room to stand
        if (!crouching && ghostCrouching && !swimming && !mc.level.noCollision(c)) crouching = true;
        ghostCrouching = crouching;

        Vec3 v = ghostH;
        double vy = ghostVy;
        double drag;
        BlockState belowSt = mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() - 0.5000001, c.getZ()));
        boolean bubble = mc.level.getBlockState(c.blockPosition()).is(Blocks.BUBBLE_COLUMN);
        boolean jumpPressed = jump && !prevJump;
        prevJump = jump;
        ItemStack chest = puppet == null ? ItemStack.EMPTY : puppet.getItemBySlot(EquipmentSlot.CHEST);
        boolean canGlide = chest.is(Items.ELYTRA) && chest.getMaxDamage() - chest.getDamageValue() > 1;
        if (gliding && (wasOnGround || inLiquid || !canGlide)) gliding = false;
        else if (!gliding && jumpPressed && canGlide && !wasOnGround && !inLiquid && vy < 0 && !hasEffect("levitation")) gliding = true;
        if (gliding) { if (++glideTicks % 20 == 0) damageItem(chest, 1); } else glideTicks = 0;

        if (gliding) {
            // vanilla elytra flight (LivingEntity#travelFallFlying)
            Vec3 look = c.getLookAngle();
            double pr = Math.toRadians(c.getXRot());
            double hLook = Math.sqrt(look.x * look.x + look.z * look.z);
            double hVel = Math.sqrt(v.x * v.x + v.z * v.z);
            double cs = Math.cos(pr) * Math.cos(pr);
            vy += GRAVITY * (-1.0 + cs * 0.75);
            if (vy < 0 && hLook > 0) { double d = vy * -0.1 * cs; vy += d; v = v.add(look.x * d / hLook, 0, look.z * d / hLook); }
            if (pr < 0 && hLook > 0) { double d = hVel * -Math.sin(pr) * 0.04; vy += d * 3.2; v = v.add(-look.x * d / hLook, 0, -look.z * d / hLook); }
            if (hLook > 0) v = v.add((look.x / hLook * hVel - v.x) * 0.1, 0, (look.z / hLook * hVel - v.z) * 0.1);
            if (rocketTicks > 0) { // firework boost
                rocketTicks--;
                v = v.add(look.x * 0.1 + (look.x * 1.5 - v.x) * 0.5, 0, look.z * 0.1 + (look.z * 1.5 - v.z) * 0.5);
                vy += look.y * 0.1 + (look.y * 1.5 - vy) * 0.5;
            }
            v = new Vec3(v.x * 0.99, v.y, v.z * 0.99);
            vy *= 0.98;
            drag = 1.0;
        } else if (inLiquid) {
            if (swimming) {
                // Sprint-swimming follows the camera look direction, like vanilla.
                // Space and Shift remain usable to explicitly rise or dive.
                // vanilla Player#travel: horizontal push 0.02, and the look pitch steers the vertical speed
                double lookY = c.getLookAngle().y;
                v = v.add(wish.scale(0.02));
                if (lookY <= 0 || jump || !mc.level.getFluidState(c.blockPosition().above()).isEmpty()) vy += (lookY - vy) * (lookY < -0.2 ? 0.085 : 0.06);
                if (jump) vy += 0.04;
                if (sneak) vy -= 0.04;
                drag = hasEffect("dolphins_grace") ? 0.96 : 0.9;
            } else if (inWater) {
                v = v.add(wish.scale(0.02));
                if (jump) vy += 0.04;   // Space = swim up
                if (sneak) vy -= 0.04;  // Shift = dive
                drag = hasEffect("dolphins_grace") ? 0.96 : 0.8;
            } else {                    // lava: slow wading, Space rises slowly, no diving
                v = v.add(wish.scale(0.02));
                if (jump) vy += 0.04;
                drag = 0.5;
            }
            // pushing into a ledge with open space above it: hop out of the water (vanilla does this too)
            if (c.horizontalCollision && v.lengthSqr() > 1.0E-8
                    && mc.level.noCollision(c, c.getBoundingBox().move(v.x, STEP_HEIGHT, v.z))) {
                vy = 0.3;
            }
        } else if (wasOnGround) {
            double f91 = belowSt.getBlock().getFriction() * 0.91; // ice is slippery, slime is sticky
            v = v.add(wish.scale(0.1 * speedMul * Math.pow(0.546 / f91, 3)));
            if (jump) {
                vy = JUMP_POWER * (belowSt.is(Blocks.HONEY_BLOCK) ? 0.5 : 1.0) + 0.1 * effectLevel("jump_boost");
                if (sprinting) v = v.add(forward.scale(0.2)); // vanilla sprint-jump boost
                if (superLife) superExhaustion += sprinting ? 0.2F : 0.05F; // vanilla jump hunger cost
            }
            drag = f91;
        } else {
            v = v.add(wish.scale(0.02 * (sprinting ? 1.3 : 1.0)));
            drag = 0.91;
        }

        if (!gliding && mc.level.getBlockState(c.blockPosition()).is(BlockTags.CLIMBABLE)) { // ladders, vines, scaffolding
            v = new Vec3(Math.max(-0.15, Math.min(0.15, v.x)), v.y, Math.max(-0.15, Math.min(0.15, v.z)));
            vy = Math.max(vy, -0.15);
            fallDistance = 0;
            if (sneak && vy < 0) vy = 0;
            if (c.horizontalCollision || jump) vy = 0.2;
        }
        if (bubble) { // bubble columns: soul sand drags down, magma pushes up
            boolean down = mc.level.getBlockState(c.blockPosition()).getValue(BlockStateProperties.DRAG);
            boolean surface = mc.level.getBlockState(c.blockPosition().above()).isAir();
            vy = surface ? (down ? Math.max(-0.9, vy - 0.03) : Math.min(1.8, vy + 0.1))
                         : (down ? Math.max(-0.3, vy - 0.03) : Math.min(0.7, vy + 0.06));
            fallDistance = 0;
        }

        // crouching on the ground: don't walk off ledges (vanilla's "safe walk")
        if (crouching && wasOnGround) v = backOffFromEdge(mc, c, v);

        // move once with everything combined, like vanilla (crouched = the 1.5 block tall hitbox)
        if (crouching) shrinkBox(c);
        Vec3 before = c.position();
        double vyIn = vy;
        double hBefore = Math.sqrt(v.x * v.x + v.z * v.z); // speed going into the move (elytra wall crashes)
        Vec3 stuck = stuckMul(mc, c); // cobwebs and berry bushes
        if (stuck != null) fallDistance = 0;
        c.move(MoverType.SELF, stuck == null ? new Vec3(v.x, vy, v.z) : new Vec3(v.x * stuck.x, vy * stuck.y, v.z * stuck.z));

        // automatic step-up for slabs, stairs and the like
        if (stuck == null && c.horizontalCollision && wasOnGround && (Math.abs(v.x) > 1.0E-5 || Math.abs(v.z) > 1.0E-5)) {
            Vec3 flat = c.position();
            boolean flatGround = c.onGround();
            boolean flatVertical = c.verticalCollision;
            c.setPos(before);
            if (crouching) shrinkBox(c); // setPos rebuilt the full-height box
            c.move(MoverType.SELF, new Vec3(0, STEP_HEIGHT, 0));
            c.move(MoverType.SELF, new Vec3(v.x, 0, v.z));
            c.move(MoverType.SELF, new Vec3(0, -STEP_HEIGHT - 0.01, 0));
            if (horizSq(before, c.position()) <= horizSq(before, flat) + 1.0E-6) {
                c.setPos(flat);               // step didn't help: keep the plain result and its flags
                c.setOnGround(flatGround);
                c.verticalCollision = flatVertical;
                c.horizontalCollision = true;
            }
        }

        c.setPos(c.getX(), c.getY(), c.getZ()); // back to the full-height box for everything outside the move

        // a blocked axis loses its speed, like vanilla
        Vec3 moved = c.position().subtract(before);
        if (Math.abs(moved.x) < Math.abs(v.x) - 1.0E-6) v = new Vec3(0, v.y, v.z);
        if (Math.abs(moved.z) < Math.abs(v.z) - 1.0E-6) v = new Vec3(v.x, v.y, 0);
        if (gliding && c.horizontalCollision) { // flying into a wall hurts
            double k = (hBefore - Math.sqrt(v.x * v.x + v.z * v.z)) * 10.0 - 3.0;
            if (k > 0) { cause("flyIntoWall"); hurt(mc, k); }
        }
        if (c.verticalCollision) {
            vy = 0;
            if (vyIn < 0 && !sneak) { // slime blocks and beds bounce you
                BlockState lb = mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() - 0.2, c.getZ()));
                if (lb.is(Blocks.SLIME_BLOCK)) vy = -vyIn;
                else if (lb.is(BlockTags.BEDS)) vy = -vyIn * 0.66;
            }
        }
        if (stuck != null) { v = Vec3.ZERO; vy = 0; }
        boolean honeySlide = false;
        if (!c.onGround() && c.horizontalCollision && vy < -0.08 && honeyAdjacent(mc, c)) { vy = -0.05; honeySlide = true; fallDistance = 0; }

        // friction / drag / gravity for next tick (applied after the move, like vanilla)
        v = v.scale(drag);
        if (belowSt.is(Blocks.SOUL_SAND) || belowSt.is(Blocks.HONEY_BLOCK)) v = new Vec3(v.x * 0.4, v.y, v.z * 0.4);
        if (inLiquid) {
            if (inLava) { // vanilla: deep lava drags 0.5; below the knees it drags like water, then gravity / 4
                boolean shallow = !lavaAt(mc, c.getX(), c.getY() + 0.5, c.getZ());
                vy = shallow ? vy * 0.8 - 0.005 - 0.02 : vy * 0.5 - 0.02;
            } else if (swimming) vy *= 0.8;            // vanilla: vertical drag 0.8, no sinking while sprint-swimming
            else vy = vy * 0.8 - 0.005;                // vanilla water gravity (0.08 / 16)
        } else if (gliding) {
            // gravity and drag were applied in the glide step
        } else if (hasEffect("levitation")) {
            vy += (0.05 * effectLevel("levitation") - vy) * 0.2; // vanilla: drift upwards, no gravity
        } else if (hasEffect("slow_falling")) {
            vy = (vy - 0.01) * 0.98;                              // vanilla: gravity drops from 0.08 to 0.01
        } else {
            vy = (vy - GRAVITY) * 0.98;
        }
        if (v.lengthSqr() < 1.0E-8) v = Vec3.ZERO;
        ghostH = new Vec3(v.x, 0, v.z);
        ghostVy = vy;

        // safety nets: never walk off into unloaded chunks, never fall forever
        if (!mc.level.hasChunkAt(c.blockPosition())) {
            c.setPos(start);
            ghostH = Vec3.ZERO;
            ghostVy = 0;
            fallDistance = 0;
        } else if (owner != null && c.getY() < owner.getY() - 300) {
            if (superLife) { cause("outOfWorld"); hurtBypass(mc, 4.0); } // vanilla: the void hurts (nothing protects you from it)
            c.setPos(owner.getX(), owner.getY(), owner.getZ());
            c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ();
            ghostH = Vec3.ZERO;
            ghostVy = 0;
            fallDistance = 0;
        }

        Vec3 net = c.position().subtract(start);

        // vanilla footsteps (not while sneaking), swimming and the splash when you dive in
        double stepFlat = Math.sqrt(net.x * net.x + net.z * net.z);
        if (inWater && !wasInWaterSfx) {
            float splash = (float) Math.min(1.0, Math.sqrt(ghostVy * ghostVy * 0.2 + stepFlat * stepFlat * 0.2) * 2.0);
            sfx("PLAYER_SPLASH", Math.max(0.1F, splash), 1.0F + (float) ((Math.random() - Math.random()) * 0.4));
        }
        wasInWaterSfx = inWater;
        if (inWater && stepFlat > 0.01) {
            stepDist += stepFlat * 0.6;
            if (stepDist > nextStep) {
                nextStep = (int) stepDist + 1;
                sfx("PLAYER_SWIM", (float) Math.min(1.0, stepFlat * 0.35 * 4.0), 1.0F + (float) ((Math.random() - Math.random()) * 0.4));
            }
        } else if (c.onGround() && !crouching && !inLiquid && stepFlat > 0.0) {
            stepDist += stepFlat * 0.6;
            if (stepDist > nextStep) {
                nextStep = (int) stepDist + 1;
                blockSfx(mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() - 0.2, c.getZ())), 0, 0.15F, 1.0F,
                        c.getX(), c.getY(), c.getZ());
            }
        }

        // vanilla movement hunger: 0.1 per metre sprinting on land, 0.01 per metre in water
        if (superLife) {
            double dist = Math.sqrt(net.x * net.x + net.z * net.z);
            if (inWater) superExhaustion += (float) (0.01 * dist);
            else if (c.onGround() && sprinting) superExhaustion += (float) (0.1 * dist);
        }

        // fall damage (vanilla rule: ceil(distance - 3) when you land; water cancels it)
        if (inWater) {
            fallDistance = 0;
        } else if (inLava) {
            fallDistance *= 0.5; // vanilla halves the fall distance every tick in lava
        } else if (!c.onGround()) {
            if (net.y < 0 && !honeySlide) fallDistance -= net.y;
            if (gliding && ghostVy > -0.5) fallDistance = Math.min(fallDistance, 1.0);
        } else {
            if (fallDistance > 1.0) landingDust(mc, c, fallDistance);
            if (fallDistance > 1.0) {
                BlockState landed = mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() - 0.2, c.getZ()));
                blockSfx(landed, 3, 0.5F, 0.75F, c.getX(), c.getY(), c.getZ());
            }
            if (hasEffect("slow_falling") || hasEffect("levitation")) fallDistance = 0;
            if (!sneak && mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() - 0.2, c.getZ())).is(Blocks.SLIME_BLOCK)) fallDistance = 0;
            double safeFall = 3.0 + effectLevel("jump_boost"); // vanilla: Jump Boost makes small falls safe
            if (superLife && fallDistance > safeFall) {
                double fallDamage = Math.ceil(fallDistance - safeFall);
                hurtSound = fallDamage > 4.0 ? "PLAYER_BIG_FALL" : "PLAYER_SMALL_FALL";
                dmgKind = "fall";
                cause("fall");
                hurt(mc, fallDamage);
                hurtSound = null;
            }
            fallDistance = 0;
        }
        stepX = net.x;
        stepZ = net.z;
        velocity = new Vec3(ghostH.x, ghostVy, ghostH.z); // lets the HUD show a speed
    }

    /**
     * Second Chance hunger, following vanilla's FoodData rules: exhaustion above 4 uses up saturation first, then
     * food. At full food with saturation you heal fast; at 18+ food you heal 1 every 4 seconds (costing 6
     * exhaustion); at 0 food you starve (1 damage every 4 seconds, limited by difficulty). Peaceful keeps you fed.
     */
    private static void tickSuperHunger(Minecraft mc) {
        if (!superLife || mc.level == null || camera == null) return;
        hungerTick++;
        Difficulty difficulty = mc.level.getDifficulty();

        if (superExhaustion > 4.0F) {
            superExhaustion -= 4.0F;
            if (superSaturation > 0.0F) {
                superSaturation = Math.max(superSaturation - 1.0F, 0.0F);
            } else if (difficulty != Difficulty.PEACEFUL) {
                superFood = Math.max(superFood - 1, 0);
            }
        }

        if (difficulty == Difficulty.PEACEFUL) {
            if (superHealth < maxHealth() && hungerTick % 20 == 0) {
                superHealth = Math.min(maxHealth(), superHealth + 1.0);
            }
            if (superFood < 20 && hungerTick % 10 == 0) superFood++;
            regenTick = 0;
            return;
        }

        boolean hurtState = superHealth < maxHealth();
        if (superSaturation > 0.0F && hurtState && superFood >= 20) {
            // Vanilla natural regeneration: restore 1 health point every 10 ticks
            // while saturation is available, consuming 6 exhaustion.
            if (++regenTick >= 10) {
                superHealth = Math.min(maxHealth(), superHealth + 1.0);
                superExhaustion += 6.0F;
                regenTick = 0;
            }
        } else if (superFood >= 18 && hurtState) {
            if (++regenTick >= 80) {
                superHealth = Math.min(maxHealth(), superHealth + 1.0);
                superExhaustion += 6.0F;
                regenTick = 0;
            }
        } else if (superFood <= 0) {
            if (++regenTick >= 80) {
                if (superHealth > 10.0 || difficulty == Difficulty.HARD
                        || (difficulty == Difficulty.NORMAL && superHealth > 1.0)) {
                    cause("starve");
                    hurtBypass(mc, 1.0); // starvation ignores Resistance
                }
                regenTick = 0;
            }
        } else {
            regenTick = 0;
        }
    }

    // ---- damage from other living things (arrows, sword swings, ...), judged on your client -----------

    private static double projectileDamage(Projectile p, double speed) {
        String n = p.getClass().getSimpleName();
        if (n.contains("Trident")) return 8.0;
        if (n.contains("WitherSkull")) return 8.0;
        if (n.contains("Fireball")) return 6.0;
        if (n.contains("ShulkerBullet")) return 4.0;
        if (n.contains("Arrow")) return speed > 0.6 ? Math.ceil(speed * 2.0) : 0; // arrows stuck in blocks do nothing
        return 0; // snowballs, eggs, etc. don't hurt
    }

    /**
     * Vanilla melee damage for whatever just swung at you. The client does not know other entities' real attack
     * damage (the attribute is not sent to clients, and equipment bonuses are only applied by the server), so it
     * is rebuilt here the way vanilla does: the attacker's base attack damage plus the attack-damage modifiers of
     * the item in their main hand (a diamond sword is 7, an axe 9, a fist 1, ...). Mobs hit harder or softer
     * depending on difficulty, like in vanilla. Not included: enchantments, potion effects, critical hits and
     * the weapon-cooldown scaling, none of which the client can see.
     */
    private static double meleeDamage(Minecraft mc, LivingEntity attacker) {
        try {
            double base = attacker.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)
                    ? attacker.getAttributeBaseValue(Attributes.ATTACK_DAMAGE) : 1.0;
            double[] add = {0.0};
            double[] multiplyBase = {0.0};
            double[] multiplyTotal = {1.0};
            ItemStack weapon = attacker.getMainHandItem();
            if (!weapon.isEmpty()) {
                weapon.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                    if (!attribute.equals(Attributes.ATTACK_DAMAGE)) return;
                    switch (modifier.operation()) {
                        case ADD_VALUE -> add[0] += modifier.amount();
                        case ADD_MULTIPLIED_BASE -> multiplyBase[0] += modifier.amount();
                        case ADD_MULTIPLIED_TOTAL -> multiplyTotal[0] *= 1.0 + modifier.amount();
                    }
                });
            }
            double damage = (base + add[0]) * (1.0 + multiplyBase[0]) * multiplyTotal[0];
            return scaleByDifficulty(mc, Math.max(0.0, damage), attacker);
        } catch (RuntimeException ignored) {
            // fall through to the default
        }
        return scaleByDifficulty(mc, 2.0, attacker);
    }

    /** Vanilla scales damage caused by living non-players with difficulty: Easy about half (+1), Hard 1.5x. */
    private static double scaleByDifficulty(Minecraft mc, double amount, Entity cause) {
        if (mc.level == null || !(cause instanceof LivingEntity) || cause instanceof Player) return amount;
        Difficulty difficulty = mc.level.getDifficulty();
        if (difficulty == Difficulty.PEACEFUL) return 0.0;
        if (difficulty == Difficulty.EASY) return Math.min(amount / 2.0 + 1.0, amount);
        if (difficulty == Difficulty.HARD) return amount * 3.0 / 2.0;
        return amount;
    }

    /**
     * The air supply, with vanilla's numbers: 300 air, -1 per tick with the eyes in water, +4 per tick otherwise,
     * and at -20 the air resets to 0 and you take 2 damage (once a second while you keep drowning). It runs for every
     * reanimated state so the bubbles always move; only Second Chance can actually be hurt by it.
     */
    private static void tickAir(Minecraft mc, Marker c) {
        if (mc.level == null) return;
        double eyeY = puppet != null ? puppet.getEyeY() : c.getY() + 1.62;
        BlockPos eyePos = BlockPos.containing(c.getX(), eyeY, c.getZ());
        var eyeFluid = mc.level.getFluidState(eyePos);
        headUnderwater = eyeFluid.is(FluidTags.WATER) && eyeY < eyePos.getY() + eyeFluid.getHeight(mc.level, eyePos);
        if (headUnderwater && !hasEffect("water_breathing") && !hasEffect("conduit_power")) {
            superAir--;
            if (superAir <= -20) {
                superAir = 0;
                if (superLife) { cause("drown"); hurt(mc, 2.0); }
            }
        } else if (superAir < AIR_MAX) {
            superAir = Math.min(AIR_MAX, superAir + 4);
        }
    }

    /** Applies client-side fire/lava damage to the reanimated body. */
    private static void tickEnvironmentalDamage(Minecraft mc, Marker c) {
        BlockPos feetPos = BlockPos.containing(c.getX(), c.getY() + 0.1, c.getZ());
        BlockPos bodyPos = BlockPos.containing(c.getX(), c.getY() + 0.9, c.getZ());

        boolean inLava = mc.level.getFluidState(feetPos).is(FluidTags.LAVA)
                || mc.level.getFluidState(bodyPos).is(FluidTags.LAVA);
        boolean inFire = mc.level.getBlockState(feetPos).is(BlockTags.FIRE)
                || mc.level.getBlockState(bodyPos).is(BlockTags.FIRE);
        boolean inWater = mc.level.getFluidState(feetPos).is(FluidTags.WATER)
                || mc.level.getFluidState(bodyPos).is(FluidTags.WATER);

        if (hasEffect("fire_resistance") || inWater) { // water and fire resistance put you out
            burnTicks = 0;
            fireDamageTicks = 0;
            return;
        }
        if (inLava) {
            burnTicks = 300;                    // set on fire for 15 seconds, like vanilla
            if (fireDamageTicks <= 0) { dmgKind = "fire"; cause("lava"); hurt(mc, 4.0); fireDamageTicks = 10; }
        } else if (inFire) {
            burnTicks = Math.max(burnTicks, 160); // 8 seconds
        }
        if (fireDamageTicks > 0) fireDamageTicks--;

        if (burnTicks > 0) {                    // continuous burning: 1 heart-half per second
            burnTicks--;
            if (!inLava && burnTicks % 20 == 0) { dmgKind = "fire"; cause("onFire"); hurt(mc, 1.0); }
        }
    }

    // ---- explosions and other hazards ---------------------------------------------------------------------

    private static final Map<Integer, double[]> explosiveMemory = new HashMap<>(); // entity id -> x, y, z, power

    /** Explosion power of things that blow up (0 if the entity is not explosive). Matched by class name. */
    private static double explosivePower(Entity e) {
        String n = e.getClass().getSimpleName();
        switch (n) {
            case "EndCrystal": return 6.0;
            case "PrimedTnt": case "MinecartTNT": case "TntMinecart": return 4.0;
            case "LargeFireball": case "WitherSkull": return 1.0;
            case "Creeper":
                try { // a charged creeper explodes twice as hard
                    return Boolean.TRUE.equals(e.getClass().getMethod("isPowered").invoke(e)) ? 6.0 : 3.0;
                } catch (ReflectiveOperationException | RuntimeException ex) {
                    return 3.0;
                }
            default: return 0.0;
        }
    }

    /** The server tells the client about an explosion but not how strong it was, so remember what could have caused it. */
    private static int explosiveScan;
    private static void rememberExplosives(Minecraft mc, Marker c) {
        if (++explosiveScan % 4 != 0) return; // an explosion only needs a recent snapshot, not one every tick
        explosiveMemory.clear();
        for (Entity e : mc.level.getEntities((Entity) null, c.getBoundingBox().inflate(48.0))) {
            double power = explosivePower(e);
            if (power > 0) explosiveMemory.put(e.getId(), new double[] {e.getX(), e.getY(), e.getZ(), power});
        }
    }

    /** Called by ExplosionMixin when the server announces an explosion (end crystals, TNT, creepers, beds...). */
    public static void onExplosion(Vec3 center) {
        Minecraft mc = Minecraft.getInstance();
        try {
            if (!superLife || camera == null || mc.level == null || center == null) return;
            double power = 4.0; // unknown source (a bed, a respawn anchor...): treat it like TNT
            double best = 2.5 * 2.5;
            for (double[] m : explosiveMemory.values()) {
                double dx = m[0] - center.x, dy = m[1] - center.y, dz = m[2] - center.z;
                double d = dx * dx + dy * dy + dz * dz;
                if (d < best) { best = d; power = m[3]; }
            }
            for (Entity e : mc.level.getEntities((Entity) null, new AABB(center, center).inflate(3.0))) {
                double p = explosivePower(e);
                double d = e.position().distanceToSqr(center);
                if (p > 0 && d < best) { best = d; power = p; }
            }
            explosionDamage(mc, center, power);
        } catch (RuntimeException e) {
            logToolError(e);
        }
    }

    /** Vanilla explosion damage: falls off with distance, depends on how exposed you are, scales with difficulty. */
    private static void explosionDamage(Minecraft mc, Vec3 center, double power) {
        Marker c = camera;
        double diameter = power * 2.0;
        double distance = c.position().distanceTo(center) / diameter;
        if (distance > 1.0) return;
        double exposure = explosionExposure(mc, center, c);
        double impact = (1.0 - distance) * exposure;
        double damage = (impact * impact + impact) / 2.0 * 7.0 * diameter + 1.0;
        System.out.println(String.format(java.util.Locale.ROOT,
                "[deathcam] blast power %.1f: distance %.2f blocks, exposure %.0f%%, damage %.1f (before difficulty/armor), difficulty %s",
                power, distance * diameter, exposure * 100.0, damage, mc.level.getDifficulty()));
        if (mc.level.getDifficulty() == Difficulty.PEACEFUL) return;
        if (mc.level.getDifficulty() == Difficulty.EASY) damage = Math.min(damage / 2.0 + 1.0, damage);
        if (mc.level.getDifficulty() == Difficulty.HARD) damage = damage * 3.0 / 2.0;
        dmgKind = "blast";
        explosionCause(mc, center);
        hurtArmored(mc, damage);
        // vanilla: the blast adds (1 - distance) * exposure along the line from its centre to your eyes
        Vec3 away = c.position().add(0.0, c.getEyeHeight(), 0.0).subtract(center);
        if (away.lengthSqr() > 1.0E-8) {
            away = away.normalize().scale(impact);
            ghostH = ghostH.add(away.x, 0.0, away.z);
            ghostVy += away.y;
        }
    }

    /** Vanilla-style knockback: shoves you away from a point (horizontal speed halves first, a small hop if grounded). */
    private static void knockback(Vec3 from, double strength) {
        if (!superLife || camera == null) return;
        double dx = camera.getX() - from.x, dz = camera.getZ() - from.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4) { dx = Math.random() - 0.5; dz = Math.random() - 0.5; len = Math.sqrt(dx * dx + dz * dz); }
        ghostH = new Vec3(ghostH.x / 2.0 + dx / len * strength, 0, ghostH.z / 2.0 + dz / len * strength);
        ghostVy = Math.min(0.4, ghostVy / 2.0 + strength);
    }

    /**
     * Vanilla's "seen percent": a grid of points over your whole body (finer for bigger bodies), each tested with a
     * ray to the blast centre; the share that reach it unobstructed is your exposure. A crystal on a platform
     * above you therefore hits you far less, because the platform is in the way of most rays.
     */
    private static double explosionExposure(Minecraft mc, Vec3 center, Marker c) {
        AABB b = c.getBoundingBox();
        double dx = 1.0 / ((b.maxX - b.minX) * 2.0 + 1.0);
        double dy = 1.0 / ((b.maxY - b.minY) * 2.0 + 1.0);
        double dz = 1.0 / ((b.maxZ - b.minZ) * 2.0 + 1.0);
        double offX = (1.0 - Math.floor(1.0 / dx) * dx) / 2.0;
        double offZ = (1.0 - Math.floor(1.0 / dz) * dz) / 2.0;
        if (dx < 0.0 || dy < 0.0 || dz < 0.0) return 0.0;
        int clear = 0, total = 0;
        for (double fx = 0.0; fx <= 1.0; fx += dx) {
            for (double fy = 0.0; fy <= 1.0; fy += dy) {
                for (double fz = 0.0; fz <= 1.0; fz += dz) {
                    Vec3 point = new Vec3(b.minX + (b.maxX - b.minX) * fx + offX,
                            b.minY + 0.02 + (b.maxY - b.minY - 0.04) * fy, // a hair inside the body: a ray along the floor plane must not count as blocked
                            b.minZ + (b.maxZ - b.minZ) * fz + offZ);
                    BlockHitResult r = mc.level.clip(new ClipContext(point, center,
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, c));
                    if (r.getType() == HitResult.Type.MISS) clear++;
                    total++;
                }
            }
        }
        return total == 0 ? 0.0 : clear / (double) total;
    }

    /** Contact hazards: cactus, magma, lit campfires, berry bushes, wither roses, lightning and evoker fangs. */
    private static void tickHazards(Minecraft mc, Marker c) {
        if (!superLife || invulnTicks > 0) return;
        AABB box = c.getBoundingBox();

        for (int bx = (int) Math.floor(box.minX - 0.001); bx <= (int) Math.floor(box.maxX + 0.001); bx++) {
            for (int by = (int) Math.floor(box.minY - 0.001); by <= (int) Math.floor(box.maxY + 0.001); by++) {
                for (int bz = (int) Math.floor(box.minZ - 0.001); bz <= (int) Math.floor(box.maxZ + 0.001); bz++) {
                    BlockState st = mc.level.getBlockState(new BlockPos(bx, by, bz));
                    if (st.is(Blocks.CACTUS) || st.is(Blocks.WITHER_ROSE)) { cause(st.is(Blocks.CACTUS) ? "cactus" : "wither"); hurtArmored(mc, 1.0); return; }
                    if (st.is(Blocks.SWEET_BERRY_BUSH) && (Math.abs(stepX) >= 0.003 || Math.abs(stepZ) >= 0.003)) {
                        cause("sweetBerryBush");
                        hurtArmored(mc, 1.0);
                        return;
                    }
                    if ((st.is(Blocks.CAMPFIRE) || st.is(Blocks.SOUL_CAMPFIRE)) && st.getValue(BlockStateProperties.LIT)) {
                        cause("inFire");
                        hurtArmored(mc, st.is(Blocks.SOUL_CAMPFIRE) ? 2.0 : 1.0);
                        return;
                    }
                }
            }
        }

        BlockState below = mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() - 0.05, c.getZ()));
        if (below.is(Blocks.MAGMA_BLOCK) && c.onGround() && !ghostCrouching) { // crouching protects you, like vanilla
            cause("hotFloor");
            hurtArmored(mc, 1.0);
            return;
        }

        for (Entity e : mc.level.getEntities((Entity) null, box.inflate(4.0))) {
            String n = e.getClass().getSimpleName();
            if (n.equals("LightningBolt") && e.distanceTo(c) < 4.0) { cause("lightningBolt"); hurtArmored(mc, 5.0); return; }
            if (n.equals("EvokerFangs") && box.inflate(0.3).intersects(e.getBoundingBox())) { cause("magic"); hurtArmored(mc, 6.0); return; }
        }
    }

    // ---- client-side use of items: explosions, TNT, fire, ender pearls --------------------------------------

    private static final ArrayList<double[]> primedTnt = new ArrayList<>(); // x, y, z, fuse ticks left, entity id (-1 = none)

    /**
     * A local explosion: you are hurt by the same formula as a real one (using the world as it is, so blocks shield
     * you), then it plays the particles and sound and removes the nearby breakable blocks on your screen. Only
     * you see it; the server never hears about it.
     */
    private static void explodeLocally(Minecraft mc, Vec3 center, double power) {
        if (mc.level == null) return;
        System.out.println("[deathcam] local explosion at " + center + ", second chance=" + superLife + ", body=" + (camera != null));
        if (superLife && camera != null) {
            try { explosionDamage(mc, center, power); }
            catch (RuntimeException e) { System.err.println("[deathcam] blast damage failed: " + e); e.printStackTrace(); }
        }
        KillerDuel.blast(mc, center, power); // the rematch copies feel it too
        mc.level.addParticle(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1.0, 0.0, 0.0);
        for (int i = 0; i < (int) (power * 14); i++) { // the smoke and dust cloud of a real explosion
            double a = Math.random() * Math.PI * 2.0, u = Math.random() * 2.0 - 1.0, rr = Math.sqrt(1.0 - u * u);
            double dx = rr * Math.cos(a), dz = rr * Math.sin(a);
            double reach = power * Math.random() * 0.8;
            mc.level.addParticle(i % 2 == 0 ? ParticleTypes.POOF : ParticleTypes.SMOKE,
                    center.x + dx * reach, center.y + u * reach, center.z + dz * reach, dx * 0.2, u * 0.2, dz * 0.2);
        }
        mc.level.playLocalSound(center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 4.0F, 0.9F, false);

        BlockState air = Blocks.AIR.defaultBlockState();
        int r = (int) Math.ceil(power);
        int debris = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos p = BlockPos.containing(center.x + dx, center.y + dy, center.z + dz);
                    if (center.distanceTo(Vec3.atCenterOf(p)) > power * 0.85) continue;
                    BlockState st = mc.level.getBlockState(p);
                    if (st.isAir() || st.getBlock().getExplosionResistance() >= 50.0F) continue; // obsidian, bedrock, water...
                    if (debris++ % 3 == 0) mc.level.addParticle(ParticleTypes.POOF, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 0.0, 0.1, 0.0); // debris puff
                    dropBlock(mc, p, st, true, power);
                    mc.level.setBlock(p, air, 11);
                    recordEdit(p, air);
                }
            }
        }
    }

    /** Counts down lit TNT and sets it off. */
    private static void tickPrimedTnt(Minecraft mc) {
        for (int i = primedTnt.size() - 1; i >= 0; i--) {
            double[] t = primedTnt.get(i);
            if (--t[3] > 0) continue;
            primedTnt.remove(i);
            if ((int) t[4] != -1) mc.level.removeEntity((int) t[4], Entity.RemovalReason.DISCARDED);
            explodeLocally(mc, new Vec3(t[0], t[1] + 0.5, t[2]), 4.0);
        }
    }

    /** Flint and steel or a fire charge: lights a TNT block (4 second fuse), otherwise starts a fire on the face you hit. */
    private static void lightWithFire(Minecraft mc, ItemStack held, BlockHitResult hit) {
        if (hit == null) return;
        BlockPos pos = hit.getBlockPos();
        boolean charge = held.is(Items.FIRE_CHARGE);
        if (mc.level.getBlockState(pos).is(Blocks.TNT)) {
            BlockState air = Blocks.AIR.defaultBlockState();
            mc.level.setBlock(pos, air, 11);
            recordEdit(pos, air);
            int id = -1;
            Entity tnt = createGhostEntity(mc, "tnt"); // the flashing primed TNT, drawn client-side
            if (tnt != null) {
                tnt.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                id = GHOST_ID_BASE - (ghostSeq++ % 100000);
                tnt.setId(id);
                mc.level.addEntity(tnt);
            }
            primedTnt.add(new double[] {pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 80.0, id});
            sfx("TNT_PRIMED", SoundSource.BLOCKS, 1.0F, 1.0F, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        } else {
            BlockPos at = pos.relative(hit.getDirection());
            if (!mc.level.getBlockState(at).isAir()) return;
            BlockState fire = Blocks.FIRE.defaultBlockState();
            mc.level.setBlock(at, fire, 11);
            recordEdit(at, fire);
        }
        sfx(charge ? "FIRECHARGE_USE" : "FLINTANDSTEEL_USE", 1.0F, charge ? (float) (Math.random() * 0.4 + 0.8) : (float) (Math.random() * 0.4 + 0.8));
        if (charge) held.shrink(1);
        placeCooldown = 4;
        startSwing();
    }

    /** Empties the game's own item-cooldown table (the pearl's overlay on the hotbar); this mod has its own timers. */
    private static java.util.List<java.lang.reflect.Field> cooldownMaps;

    private static void clearVanillaCooldowns() {
        try {
            if (owner == null) return;
            Object cd = owner.getCooldowns();
            if (cooldownMaps == null) { // looked up once
                cooldownMaps = new java.util.ArrayList<>();
                for (Class<?> k = cd.getClass(); k != null; k = k.getSuperclass()) {
                    for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                        if (java.util.Map.class.isAssignableFrom(f.getType()) && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                            f.setAccessible(true);
                            cooldownMaps.add(f);
                        }
                    }
                }
            }
            for (java.lang.reflect.Field f : cooldownMaps) {
                Object m = f.get(cd);
                if (m instanceof java.util.Map<?, ?> map && !map.isEmpty()) map.clear();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    /** Ender pearl: teleports you to the first solid thing you are looking at (up to 48 blocks), for 5 damage. */
    private static void throwPearl(Minecraft mc, ItemStack held) {
        if (camera == null || puppet == null || pearlCd > 0) return; // vanilla: 1 second between pearls
        // A real throw: the pearl flies (vanilla speed and gravity) and you teleport where it lands. It can be thrown
        // from anywhere, with or without a block below or in front of you.
        shoot(mc, "ender_pearl", "pearl", 1.5, 0.03, "ender pearl");
        held.shrink(1);
        placeCooldown = 20;
        pearlCd = 20;
        startSwing();
    }

    private static int pearlCd;

    /** The pearl hit a block: you teleport there (backed off the surface) for 5 damage, like vanilla. */
    private static void pearlLanded(Minecraft mc, Shot s) {
        Marker c = camera;
        if (c == null) return;
        Vec3 dir = s.vel.lengthSqr() > 1.0E-6 ? s.vel.normalize() : Vec3.ZERO;
        Vec3 dest = s.pos.subtract(dir.scale(0.4));
        Vec3 before = c.position();
        c.setPos(dest.x, dest.y, dest.z);
        if (!mc.level.hasChunkAt(c.blockPosition()) || !mc.level.noCollision(c)) {
            c.setPos(dest.x, dest.y + 1.0, dest.z);
            if (!mc.level.hasChunkAt(c.blockPosition()) || !mc.level.noCollision(c)) {
                c.setPos(before.x, before.y, before.z); // no room where it landed
                return;
            }
        }
        c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ();
        ghostH = Vec3.ZERO;
        ghostVy = 0;
        fallDistance = 0;
        portalBurst(mc, before);       // the purple swirl where you left...
        portalBurst(mc, c.position()); // ...and where you land
        sfx("PLAYER_TELEPORT", 1.0F, 1.0F);
        cause("fall");
        hurtArmored(mc, 5.0); // vanilla: a pearl landing costs 5 damage
    }

    // ---- the rest of the items, used client-side ----------------------------------------------------------

    private static final int SHOT_ID_BASE = -500000;
    private static int shotSeq;
    private static final class Shot {
        Entity entity;
        Vec3 pos, vel;
        double gravity;
        String kind, label = "";
        java.util.List<Fx> effects;   // splash and lingering potions: what they carry
        boolean lingering;
        int life, stuckTicks;
        boolean stuck;
    }
    private static final ArrayList<Shot> shots = new ArrayList<>();
    private static int bowCharge, drinkTicks, spearTicks;
    // ---- potion effects state (see the "drinking, XP, potions" section) ----
    private static final int FOREVER = Integer.MAX_VALUE;
    /** One potion effect: either a recipe read from a potion item (spec) or one that is running on you now. */
    private static final class Fx {
        String id = "", name = "";
        int amp, ticks, total, age;
    }
    private static final class Cloud {
        Vec3 pos;
        double radius = 3.0;
        int age, used;
        java.util.List<Fx> fx;
    }
    private static final LinkedHashMap<String, Fx> effects = new LinkedHashMap<>();
    private static final ArrayList<Cloud> clouds = new ArrayList<>();
    private static double superAbsorb;
    private static boolean bypassResistance, ghostInvisible;
    private static net.minecraft.client.player.AbstractClientPlayer spectating; // the player whose view you are watching, or null
    private static boolean gliding, prevJump, blocking;
    private static int glideTicks, rocketTicks, shieldCooldown, lootBonus;
    private static String dmgKind = ""; // "fire", "blast", "projectile" or "fall": picks the enchantment that applies in hurt()
    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static Entity mountedBoat;
    private static float boatSpeed;
    private static double boatVy;
    private static double boatPrevX, boatPrevY, boatPrevZ;
    private static float boatPrevYaw;

    private static String pathOf(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    }

    /** Right click with an item that has a local use. Returns true if it did something. */
    private static boolean useLocally(Minecraft mc, ItemStack held, BlockHitResult hit) {
        String p = pathOf(held);
        switch (p) {
            case "snowball": return throwItem(mc, held, "snowball", "snowball", 1.5, 0.03, true);
            case "egg": case "blue_egg": case "brown_egg": return throwItem(mc, held, p, "egg", 1.5, 0.03, true);
            case "splash_potion": case "lingering_potion": return throwItem(mc, held, p, "splash", 0.5, 0.05, true);
            case "experience_bottle": return throwItem(mc, held, p, "xp", 0.7, 0.07, true);
            case "trident": return throwItem(mc, held, p, "trident", 2.5, 0.05, false); // it sticks where it lands
            case "wind_charge": return throwItem(mc, held, p, "wind", 1.5, 0.0, true);
            case "fishing_rod": return useFishingRod(mc, held);
            case "firework_rocket": {
                if (!gliding) return false;
                var fw = held.get(DataComponents.FIREWORKS);
                rocketTicks = 10 * ((fw == null ? 1 : fw.flightDuration()) + 1) + 3;
                held.shrink(1);
                placeCooldown = 8;
                startSwing();
                sfx("FIREWORK_ROCKET_LAUNCH", 1.0F, 1.0F);
                return true;
            }
            default: break;
        }
        if (p.endsWith("_hoe") || p.endsWith("_shovel") || p.endsWith("_axe")) return useTool(mc, p, hit);
        return equipArmor(mc, held);
    }

    // ---- fishing rod -------------------------------------------------------------------------------------------
    // Right click casts a bobber, it flies, lands and floats; after a while a fish bites (the bobber dips with a
    // splash) and right clicking within that window reels in a catch (fish, junk or treasure, with Luck of the Sea and
    // Lure). Right click at any other time reels the line in. Everything is local: the loot is a local item.
    private static final class Hook {
        Entity entity;
        Vec3 pos = Vec3.ZERO, vel = Vec3.ZERO;
        int state; // 0 flying, 1 floating in water, 2 resting on the ground
        int life, wait, nibble, luck, lure;
        double surface;
    }
    private static Hook hook;
    private static int fishCooldown;
    private static final int HOOK_ID = -950001;

    private static boolean useFishingRod(Minecraft mc, ItemStack held) {
        if (fishCooldown > 0) return true;
        fishCooldown = 6;
        if (hook != null) reelIn(mc, held);
        else castHook(mc, held);
        return true;
    }

    private static void castHook(Minecraft mc, ItemStack held) {
        Vec3 look = puppet.getViewVector(1.0F);
        Hook h = new Hook();
        h.pos = puppet.getEyePosition().add(look.scale(0.3));
        double speed = 1.1 + (Math.random() - 0.5) * 0.02;
        h.vel = look.scale(speed).add((Math.random() - 0.5) * 0.02, (Math.random() - 0.5) * 0.02, (Math.random() - 0.5) * 0.02);
        h.luck = enchLevel(held, "luck_of_the_sea");
        h.lure = enchLevel(held, "lure");
        Entity e = createGhostEntity(mc, "fishing_bobber"); // drawn as the real bobber, with its line to your hand
        if (e != null) {
            try { if (e instanceof Projectile pr) pr.setOwner(puppet); } catch (RuntimeException ignored) { }
            e.setNoGravity(true);
            e.setDeltaMovement(Vec3.ZERO);
            e.setPos(h.pos.x, h.pos.y, h.pos.z);
            e.setId(HOOK_ID);
            mc.level.addEntity(e);
            h.entity = e;
        }
        hook = h;
        sfx("FISHING_BOBBER_THROW", 0.5F, 0.4F / ((float) Math.random() * 0.4F + 0.8F));
        startSwing();
    }

    private static int biteWait(Hook h) {
        return Math.max(20, 100 + (int) (Math.random() * 500) - 100 * h.lure) + 20 + (int) (Math.random() * 60);
    }

    private static void removeHook(Minecraft mc) {
        Hook h = hook;
        hook = null;
        if (h != null && h.entity != null && mc != null && mc.level != null) mc.level.removeEntity(h.entity.getId(), Entity.RemovalReason.DISCARDED);
    }

    private static double waterSurface(Minecraft mc, Vec3 p) {
        BlockPos b = BlockPos.containing(p);
        for (int i = 0; i < 8 && mc.level.getFluidState(b.above()).is(FluidTags.WATER); i++) b = b.above();
        return b.getY() + mc.level.getFluidState(b).getHeight(mc.level, b);
    }

    private static void tickFishing(Minecraft mc) {
        if (fishCooldown > 0) fishCooldown--;
        Hook h = hook;
        if (h == null) return;
        ItemStack held = owner == null ? ItemStack.EMPTY : owner.getMainHandItem();
        if (!superLife || puppet == null || !held.is(Items.FISHING_ROD) || h.pos.distanceToSqr(puppet.position()) > 1024.0 || ++h.life > 12000) {
            removeHook(mc);
            return;
        }
        if (h.state == 0) { // flying
            Vec3 next = h.pos.add(h.vel);
            BlockHitResult hit = mc.level.clip(new ClipContext(h.pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, puppet));
            if (hit.getType() == HitResult.Type.BLOCK) { next = hit.getLocation(); h.vel = Vec3.ZERO; h.state = 2; }
            h.pos = next;
            if (waterAt(mc, next.x, next.y, next.z)) {
                h.state = 1;
                h.vel = Vec3.ZERO;
                h.surface = waterSurface(mc, next);
                h.wait = biteWait(h);
                sfx("FISHING_BOBBER_SPLASH", 0.25F, 1.0F);
            } else if (h.state == 0) {
                h.vel = h.vel.scale(0.92).add(0.0, -0.03, 0.0);
            }
        } else if (h.state == 1) { // floating: sinks a little when a fish bites
            double bob = Math.sin(h.life * 0.3) * 0.015;
            if (h.nibble > 0) {
                bob -= 0.2;
                if (--h.nibble == 0) h.wait = biteWait(h); // too slow: the fish got away
            } else if (--h.wait <= 0) {
                h.nibble = 20 + (int) (Math.random() * 21);
                sfx("FISHING_BOBBER_SPLASH", 0.25F, 1.0F + (float) (Math.random() - Math.random()) * 0.4F);
                for (int i = 0; i < 6; i++) {
                    mc.level.addParticle(ParticleTypes.SPLASH, h.pos.x + (Math.random() - 0.5) * 0.4, h.surface + 0.05, h.pos.z + (Math.random() - 0.5) * 0.4, 0.0, 0.1, 0.0);
                }
            }
            h.pos = new Vec3(h.pos.x, h.surface - 0.1 + bob, h.pos.z);
        }
        if (h.entity != null) {
            Entity e = h.entity;
            e.xo = e.getX(); e.yo = e.getY(); e.zo = e.getZ();
            e.setPos(h.pos.x, h.pos.y, h.pos.z);
            e.setDeltaMovement(Vec3.ZERO);
        }
    }

    private static void reelIn(Minecraft mc, ItemStack held) {
        Hook h = hook;
        boolean caught = h != null && h.state == 1 && h.nibble > 0;
        sfx("FISHING_BOBBER_RETRIEVE", 1.0F, 0.4F / ((float) Math.random() * 0.4F + 0.8F));
        if (caught) {
            ItemStack prize = rollFishing(h.luck);
            Vec3 at = h.pos;
            try {
                ItemEntity drop = new ItemEntity(mc.level, at.x, at.y, at.z, prize);
                Vec3 to = puppet.position().subtract(at); // vanilla: the catch is pulled towards you
                drop.setDeltaMovement(to.x * 0.1, to.y * 0.1 + Math.sqrt(to.length()) * 0.08, to.z * 0.1);
                drop.setPickUpDelay(10);
                drop.setId(LOOT_ID_BASE - (lootSeq++ % 100000));
                mc.level.addEntity(drop);
                loot.add(drop);
            } catch (RuntimeException ignored) { }
            addXp(1 + (int) (Math.random() * 6));
            damageItem(held, 1);
        }
        removeHook(mc);
        startSwing();
    }

    /** Vanilla's fishing loot: mostly fish, some junk and a little treasure. Luck of the Sea shifts it towards treasure. */
    private static ItemStack rollFishing(int luck) {
        double wf = Math.max(0.0, 85.0 - luck), wj = Math.max(0.0, 10.0 - 2.0 * luck), wt = 5.0 + 2.0 * luck;
        double r = Math.random() * (wf + wj + wt);
        if (r < wf) {
            double f = Math.random() * 100.0;
            return new ItemStack(f < 60 ? Items.COD : f < 85 ? Items.SALMON : f < 87 ? Items.TROPICAL_FISH : Items.PUFFERFISH);
        }
        if (r < wf + wj) {
            net.minecraft.world.item.Item[] junk = { Items.LILY_PAD, Items.LEATHER_BOOTS, Items.LEATHER, Items.BONE, Items.STRING, Items.BOWL,
                    Items.STICK, Items.INK_SAC, Items.TRIPWIRE_HOOK, Items.ROTTEN_FLESH, Items.FISHING_ROD };
            ItemStack junkItem = new ItemStack(junk[(int) (Math.random() * junk.length)]);
            if (junkItem.is(Items.FISHING_ROD) || junkItem.is(Items.LEATHER_BOOTS)) junkItem.setDamageValue((int) (junkItem.getMaxDamage() * (0.1 + Math.random() * 0.8)));
            return junkItem;
        }
        net.minecraft.world.item.Item[] treasure = { Items.BOW, Items.ENCHANTED_BOOK, Items.FISHING_ROD, Items.NAME_TAG, Items.NAUTILUS_SHELL, Items.SADDLE };
        return new ItemStack(treasure[(int) (Math.random() * treasure.length)]);
    }

    private static boolean throwItem(Minecraft mc, ItemStack held, String entityId, String kind, double speed, double gravity, boolean consume) {
        shoot(mc, entityId, kind, speed, gravity, held.getHoverName().getString());
        if (kind.equals("splash") && !shots.isEmpty()) { // the potion carries its real effects
            Shot thrown = shots.get(shots.size() - 1);
            thrown.effects = readEffects(held);
            thrown.lingering = held.is(Items.LINGERING_POTION);
        }
        if (consume) held.shrink(1);
        placeCooldown = kind.equals("trident") ? 0 : 8; // tridents have no cooldown
        startSwing();
        return true;
    }

    /** Launches a client-side projectile. It is moved by this mod (no server involved) and drawn as the real entity. */
    private static void shoot(Minecraft mc, String entityId, String kind, double speed, double gravity, String label) {
        Vec3 look = puppet.getViewVector(1.0F);
        switch (kind) {
            case "snowball" -> sfx("SNOWBALL_THROW", 0.5F, 0.4F / ((float) Math.random() * 0.4F + 0.8F));
            case "egg" -> sfx("EGG_THROW", 0.5F, 0.4F / ((float) Math.random() * 0.4F + 0.8F));
            case "splash" -> sfx(entityId.contains("lingering") ? "LINGERING_POTION_THROW" : "SPLASH_POTION_THROW", 0.5F, 0.4F / ((float) Math.random() * 0.4F + 0.8F));
            case "xp" -> sfx("EXPERIENCE_BOTTLE_THROW", 0.5F, 0.4F / ((float) Math.random() * 0.4F + 0.8F));
            case "trident" -> sfx("TRIDENT_THROW", 1.0F, 1.0F);
            case "pearl" -> sfx("ENDER_PEARL_THROW", 0.5F, 0.4F / ((float) Math.random() * 0.4F + 0.8F));
            case "wind" -> sfx("WIND_CHARGE_THROW", 0.5F, 0.4F / ((float) Math.random() * 0.4F + 0.8F));
            case "arrow" -> sfx(speed > 3.1 ? "CROSSBOW_SHOOT" : "ARROW_SHOOT", 1.0F, 1.0F / ((float) Math.random() * 0.4F + 1.2F) + (float) Math.min(1.0, speed / 3.0) * 0.5F);
            default -> { }
        }
        Shot s = new Shot();
        s.pos = puppet.getEyePosition().add(look.scale(0.6)).subtract(0.0, 0.15, 0.0);
        s.vel = look.scale(speed);
        s.gravity = gravity;
        s.kind = kind;
        s.label = label.toLowerCase();
        Entity e = createGhostEntity(mc, entityId);
        if (e == null && entityId.contains("potion")) e = createGhostEntity(mc, "potion");
        if (e != null) {
            e.setNoGravity(true);
            e.setDeltaMovement(Vec3.ZERO);
            e.setPos(s.pos.x, s.pos.y, s.pos.z);
            ItemStack shown = switch (kind) { // a thrown item is drawn from its item: without one it is an empty white box
                case "pearl" -> new ItemStack(Items.ENDER_PEARL);
                case "snowball" -> new ItemStack(Items.SNOWBALL);
                case "egg" -> new ItemStack(Items.EGG);
                case "xp" -> new ItemStack(Items.EXPERIENCE_BOTTLE);
                default -> ItemStack.EMPTY;
            };
            if (!shown.isEmpty()) {
                try { e.getClass().getMethod("setItem", ItemStack.class).invoke(e, shown); } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
            e.setId(SHOT_ID_BASE - (shotSeq++ % 100000));
            mc.level.addEntity(e);
            s.entity = e;
        }
        shots.add(s);
    }

    private static void removeShot(Minecraft mc, Shot s) {
        if (s.entity != null && mc.level != null) mc.level.removeEntity(s.entity.getId(), Entity.RemovalReason.DISCARDED);
    }

    private static void tickShots(Minecraft mc) {
        for (int i = shots.size() - 1; i >= 0; i--) {
            Shot s = shots.get(i);
            if (s.stuck) {
                if (++s.stuckTicks > 100) { removeShot(mc, s); shots.remove(i); }
                continue;
            }
            Vec3 next = s.pos.add(s.vel);
            BlockHitResult hit = mc.level.clip(new ClipContext(s.pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, puppet));
            boolean landed = hit.getType() == HitResult.Type.BLOCK;
            if (landed) next = hit.getLocation();
            if (s.entity != null) {
                Entity e = s.entity;
                e.xo = e.getX(); e.yo = e.getY(); e.zo = e.getZ();
                e.setPos(next.x, next.y, next.z);
                double flat = Math.sqrt(s.vel.x * s.vel.x + s.vel.z * s.vel.z);
                e.setYRot((float) Math.toDegrees(Math.atan2(s.vel.x, s.vel.z)));
                e.setXRot((float) Math.toDegrees(Math.atan2(s.vel.y, flat)));
                e.yRotO = e.getYRot();
                e.xRotO = e.getXRot();
            }
            s.pos = next;
            if (landed) {
                onShotLanded(mc, s);
                if (s.stuck) continue;
                removeShot(mc, s);
                shots.remove(i);
                continue;
            }
            s.vel = s.vel.scale(0.99).add(0.0, -s.gravity, 0.0);
            if (++s.life > 400) { removeShot(mc, s); shots.remove(i); }
        }
    }

    private static void puff(Minecraft mc, Vec3 at) {
        for (int i = 0; i < 8; i++) {
            mc.level.addParticle(ParticleTypes.POOF, at.x, at.y, at.z,
                    (Math.random() - 0.5) * 0.2, Math.random() * 0.2, (Math.random() - 0.5) * 0.2);
        }
    }

    private static void onShotLanded(Minecraft mc, Shot s) {
        Vec3 body = camera == null ? s.pos : camera.position().add(0.0, 0.9, 0.0);
        switch (s.kind) {
            case "arrow": case "trident":
                s.stuck = true;
                return;
            case "splash": {
                puff(mc, s.pos);
                potionBurst(mc, s.pos);
                if (s.lingering) { // a lingering cloud stays on the ground and keeps dosing whoever stands in it
                    Cloud cl = new Cloud();
                    cl.pos = s.pos;
                    cl.fx = s.effects == null ? new ArrayList<>() : s.effects;
                    clouds.add(cl);
                    return;
                }
                double d = body.distanceTo(s.pos);
                if (superLife && d < 4.0) {
                    double scale = 1.0 - d / 4.0; // vanilla: the closer, the stronger and the longer
                    applyEffects(mc, s.effects, scale, scale * 0.75, 21);
                }
                return;
            }
            case "pearl":
                pearlLanded(mc, s);
                return;
            case "xp":
                puff(mc, s.pos);
                addXp(3 + (int) (Math.random() * 9));
                return;
            case "wind": {
                puff(mc, s.pos);
                double d = body.distanceTo(s.pos);
                if (superLife && d < 3.0) { // a wind charge launches you away from where it burst
                    Vec3 push = body.subtract(s.pos).normalize().scale(0.9 * (1.0 - d / 3.0));
                    ghostH = ghostH.add(push.x, 0.0, push.z);
                    ghostVy = Math.max(ghostVy, 0.55 * (1.0 - d / 3.0) + push.y);
                    fallDistance = 0;
                }
                return;
            }
            default:
                puff(mc, s.pos);
        }
    }

    // ---- bows -----------------------------------------------------------------------------------------------

    /** The arrows a bow would use: the off hand first, then the inventory (like vanilla). */
    private static ItemStack findAmmo() {
        if (owner == null) return ItemStack.EMPTY;
        ItemStack off = owner.getOffhandItem();
        if (!off.isEmpty() && pathOf(off).endsWith("arrow")) return off;
        var inv = owner.getInventory();
        for (int i = 0; i < 36 && i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && pathOf(st).endsWith("arrow")) return st;
        }
        return ItemStack.EMPTY;
    }

    private static void tickBow(Minecraft mc, ItemStack held, boolean useDown) {
        boolean bow = held.is(Items.BOW) || held.is(Items.CROSSBOW);
        if (bow && useDown) {
            if (findAmmo().isEmpty()) { bowCharge = 0; return; } // vanilla: without an arrow the bow cannot even be drawn
            bowCharge = Math.min(bowCharge + 1, 40);
            return;
        }
        if (bow && bowCharge >= 3) shootBow(mc, held, bowCharge);
        bowCharge = 0;
    }

    private static void shootBow(Minecraft mc, ItemStack bowStack, int charge) {
        ItemStack ammo = findAmmo();
        if (ammo.isEmpty()) return; // the last arrow went while you were drawing: nothing to shoot
        double pull = Math.min(1.0, charge / 20.0);
        double power = (pull * pull + pull * 2.0) / 3.0; // vanilla bow power curve
        if (power < 0.1) return;
        boolean crossbow = bowStack.is(Items.CROSSBOW);
        if (crossbow && charge < 25) return; // a crossbow needs its full loading time
        shoot(mc, pathOf(ammo).equals("spectral_arrow") ? "spectral_arrow" : "arrow", "arrow",
                (crossbow ? 3.15 : 3.0) * Math.min(1.0, power), 0.05, "arrow");
        ammo.shrink(1);
        damageItem(bowStack, 1);
        placeCooldown = 4;
        startSwing();
    }

    // ---- drinking, XP, potions ------------------------------------------------------------------------------

    private static void tickDrinking(Minecraft mc, ItemStack held, boolean useDown) {
        if (shieldCooldown > 0) shieldCooldown--;
        blocking = useDown && shieldCooldown <= 0 && (held.is(Items.SHIELD) || (owner != null && owner.getOffhandItem().is(Items.SHIELD)));
        boolean milk = held.is(Items.MILK_BUCKET);
        if (!useDown || !(held.is(Items.POTION) || milk)) { drinkTicks = 0; return; }
        if (drinkTicks == 0) startSwing();
        drinkTicks++;
        if (drinkTicks < 32) return;
        drinkTicks = 0;
        if (milk) {
            clearEffects(); // milk clears every effect
        } else {
            applyEffects(mc, readEffects(held), 1.0, 1.0, 1);
        }
        ItemStack empty = new ItemStack(milk ? Items.BUCKET : Items.GLASS_BOTTLE);
        if (held.getCount() <= 1 && owner != null) { // the container takes the drunk item's own slot
            int sel = owner.getInventory().getSelectedSlot();
            owner.getInventory().setItem(sel, empty);
            if (puppet != null) puppet.getInventory().setItem(sel, empty);
        } else {
            held.shrink(1);
            giveBack(empty);
        }
        refreshGear(); // the guard must not see the swap as someone else's change
    }

    // ---- potion effects -------------------------------------------------------------------------------------
    // Effects are read from the potion item itself (its real effect list, amplifiers and durations), so every vanilla
    // potion, tipped potion made with commands, and modded potion works. Effects are kept in a small local table and
    // modelled the way vanilla does it; effects that do nothing without a server (Luck, Bad Omen, ...) are still
    // tracked and shown in the effect list.

    private static final Set<String> GOOD_EFFECTS = Set.of("speed", "haste", "strength", "instant_health", "jump_boost",
            "regeneration", "resistance", "fire_resistance", "water_breathing", "invisibility", "night_vision", "health_boost",
            "absorption", "saturation", "luck", "slow_falling", "conduit_power", "dolphins_grace", "hero_of_the_village");

    private static boolean isGood(String id) { return GOOD_EFFECTS.contains(id); }

    private static int effectColor(String id) {
        return switch (id) {
            case "speed" -> 0x7CAFC6; case "slowness" -> 0x5A6C81; case "haste" -> 0xD9C043; case "mining_fatigue" -> 0x4A4217;
            case "strength" -> 0x932423; case "instant_health" -> 0xF82423; case "instant_damage" -> 0x430A09;
            case "jump_boost" -> 0x22FF4C; case "nausea" -> 0x551D4A; case "regeneration" -> 0xCD5CAB; case "resistance" -> 0x9146F0;
            case "fire_resistance" -> 0xE49A3A; case "water_breathing" -> 0x2E5299; case "invisibility" -> 0x7F8392;
            case "blindness" -> 0x1F1F23; case "night_vision" -> 0xC2FF66; case "hunger" -> 0x587653; case "weakness" -> 0x484D48;
            case "poison" -> 0x87A363; case "wither" -> 0x352A27; case "health_boost" -> 0xF87D23; case "absorption" -> 0x2552A5;
            case "saturation" -> 0xF82420; case "glowing" -> 0x94A061; case "levitation" -> 0xCEFFFF; case "luck" -> 0x339900;
            case "unluck" -> 0xC0A44D; case "slow_falling" -> 0xF3CFB9; case "conduit_power" -> 0x1DC2D1; case "dolphins_grace" -> 0x88A3BE;
            case "bad_omen" -> 0x0B6138; case "hero_of_the_village" -> 0x44FF44; case "darkness" -> 0x292721; case "trial_omen" -> 0x16A6A6;
            case "raid_omen" -> 0xDE4058; case "wind_charged" -> 0xBDC9FF; case "weaving" -> 0x78695A; case "oozing" -> 0x99FFA3;
            case "infested" -> 0x8C9B8C;
            default -> 0xAAAAAA;
        };
    }

    private static boolean hasEffect(String id) { return effects.containsKey(id); }

    /** The effect's level (amplifier + 1), or 0 when you do not have it. */
    private static int effectLevel(String id) {
        Fx fx = effects.get(id);
        return fx == null ? 0 : fx.amp + 1;
    }

    private static double maxHealth() { return SUPER_MAX_HEALTH + 4.0 * effectLevel("health_boost"); }

    private static Fx quickFx(String id, int amp, int ticks) {
        Fx fx = new Fx();
        fx.id = id; fx.amp = amp; fx.ticks = ticks; fx.total = ticks;
        fx.name = prettyName(id);
        return fx;
    }

    private static String prettyName(String id) {
        StringBuilder sb = new StringBuilder();
        for (String part : id.split("_")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    /** Reads the effects a potion, splash potion or lingering potion carries. */
    private static java.util.List<Fx> readEffects(ItemStack stack) {
        java.util.List<Fx> out = new ArrayList<>();
        try {
            PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            if (contents == null) return out;
            for (MobEffectInstance inst : contents.getAllEffects()) {
                var key = BuiltInRegistries.MOB_EFFECT.getKey(inst.getEffect().value());
                if (key == null) continue;
                Fx fx = new Fx();
                fx.id = key.getPath();
                fx.amp = Math.max(0, inst.getAmplifier());
                fx.ticks = inst.getDuration() < 0 ? FOREVER : inst.getDuration();
                fx.total = fx.ticks;
                String translated = Component.translatable("effect." + key.getNamespace() + "." + key.getPath()).getString();
                fx.name = translated.startsWith("effect.") ? prettyName(fx.id) : translated;
                out.add(fx);
            }
        } catch (RuntimeException e) {
            System.err.println("[deathcam] could not read potion effects: " + e);
        }
        return out;
    }

    private static void applyEffects(Minecraft mc, java.util.List<Fx> list, double scale, double durationMul, int minTicks) {
        if (list == null) return;
        for (Fx spec : list) {
            if (!superLife) return; // a harming potion can end the extra life
            applyFx(mc, spec, scale, durationMul, minTicks);
        }
    }

    /**
     * Applies one effect. Instant effects (healing, harming, saturation) use scale; the others run for
     * duration * durationMul ticks (splash potions: 0.75 * distance falloff, lingering clouds: 0.25) and are skipped
     * when that is not longer than minTicks. A weaker effect never replaces a stronger one; the same level only
     * replaces a shorter one, like vanilla.
     */
    private static void applyFx(Minecraft mc, Fx spec, double scale, double durationMul, int minTicks) {
        switch (spec.id) {
            case "instant_health" -> { heal((int) (scale * (4 << Math.min(spec.amp, 10)) + 0.5)); return; }
            case "instant_damage" -> {
                int dmg = (int) (scale * (6 << Math.min(spec.amp, 10)) + 0.5);
                if (dmg > 0) { cause("magic"); hurt(mc, dmg); }
                return;
            }
            case "saturation" -> {
                superFood = Math.min(20, superFood + spec.amp + 1);
                superSaturation = Math.min((float) superFood, superSaturation + spec.amp + 1);
                return;
            }
            default -> { }
        }
        int ticks = spec.ticks == FOREVER ? FOREVER : (int) (spec.ticks * durationMul + 0.5);
        if (ticks < minTicks) return;
        Fx old = effects.get(spec.id);
        if (old != null) {
            if (old.amp > spec.amp) return;
            if (old.amp == spec.amp && old.ticks != FOREVER && ticks != FOREVER && old.ticks >= ticks) return;
        }
        Fx fx = new Fx();
        fx.id = spec.id; fx.name = spec.name; fx.amp = spec.amp; fx.ticks = ticks; fx.total = ticks;
        fx.age = old == null ? 0 : old.age;
        effects.put(fx.id, fx);
        if (fx.id.equals("absorption")) superAbsorb = Math.max(superAbsorb, 4.0 * (fx.amp + 1));
    }

    private static void clearEffects() {
        effects.clear();
        superAbsorb = 0.0;
        if (ghostInvisible && puppet != null) puppet.setInvisible(false);
        ghostInvisible = false;
        superHealth = Math.min(superHealth, SUPER_MAX_HEALTH);
    }

    private static void hurtBypass(Minecraft mc, double amount) {
        bypassResistance = true;
        try { hurt(mc, amount); } finally { bypassResistance = false; }
    }

    /** Walking speed from Speed (+20% a level) and Slowness (-15% a level). */
    private static double moveEffectMul() {
        if (effects.isEmpty()) return 1.0;
        double m = 1.0 + 0.2 * effectLevel("speed");
        m *= Math.max(0.0, 1.0 - 0.15 * effectLevel("slowness"));
        return m;
    }

    /** Block breaking speed from Haste (+20% a level), Conduit Power (like Haste II) and Mining Fatigue. */
    private static double miningEffectMul() {
        if (effects.isEmpty()) return 1.0;
        int haste = Math.max(effectLevel("haste"), hasEffect("conduit_power") ? 2 : 0);
        double m = 1.0 + 0.2 * haste;
        int fatigue = effectLevel("mining_fatigue");
        if (fatigue > 0) m *= switch (fatigue) { case 1 -> 0.3; case 2 -> 0.09; case 3 -> 0.0027; default -> 0.00081; };
        return m;
    }

    /** Vanilla's rule for effects that pulse: every (base >> amplifier) ticks, every tick once that reaches 0. */
    private static boolean pulses(Fx fx, int base) {
        int k = base >> Math.min(fx.amp, 30);
        return k <= 0 || fx.age % k == 0;
    }

    private static void tickPotionEffects(Minecraft mc) {
        tickClouds(mc);
        if (effects.isEmpty()) {
            if (ghostInvisible) { if (puppet != null) puppet.setInvisible(false); ghostInvisible = false; }
            return;
        }
        for (Fx fx : new ArrayList<>(effects.values())) {
            if (!superLife) return; // a wither tick can end the extra life; the table was cleared with it
            fx.age++;
            switch (fx.id) {
                case "regeneration" -> { if (pulses(fx, 50) && superHealth < maxHealth()) heal(1.0); }
                case "poison" -> {
                    if (pulses(fx, 25) && superHealth > 1.0) { // poison never kills
                        superHealth = Math.max(1.0, superHealth - 1.0);
                        hurtTicks = Math.max(hurtTicks, 4);
                    }
                }
                case "wither" -> { if (pulses(fx, 40)) { cause("wither"); hurt(mc, 1.0); } }
                case "hunger" -> superExhaustion += 0.005F * (fx.amp + 1);
                case "water_breathing" -> superAir = AIR_MAX;
                case "conduit_power" -> { if (headUnderwater) superAir = AIR_MAX; }
                default -> { }
            }
            if (fx.ticks != FOREVER && --fx.ticks <= 0) {
                effects.remove(fx.id);
                if (fx.id.equals("absorption")) superAbsorb = 0.0;
                if (fx.id.equals("health_boost")) superHealth = Math.min(superHealth, maxHealth());
            }
        }
        if (!hasEffect("absorption") && superAbsorb > 0.0) superAbsorb = 0.0;
        boolean invisible = hasEffect("invisibility");
        if (invisible != ghostInvisible && puppet != null) {
            puppet.setInvisible(invisible);
            ghostInvisible = invisible;
        }
    }

    /** Lingering potions: a cloud that shrinks over 30 seconds and applies a quarter-length dose once a second. */
    private static void tickClouds(Minecraft mc) {
        if (clouds.isEmpty() || mc.level == null) return;
        for (int i = clouds.size() - 1; i >= 0; i--) {
            Cloud cl = clouds.get(i);
            cl.age++;
            cl.radius = 3.0 * (1.0 - cl.age / 600.0) - 0.5 * cl.used;
            if (cl.radius <= 0.1 || cl.age >= 600) { clouds.remove(i); continue; }
            if (cl.age % 2 == 0) {
                double ang = Math.random() * Math.PI * 2.0, r = Math.sqrt(Math.random()) * cl.radius;
                mc.level.addParticle(ParticleTypes.WITCH, cl.pos.x + Math.cos(ang) * r, cl.pos.y + 0.1, cl.pos.z + Math.sin(ang) * r, 0.0, 0.02, 0.0);
            }
            if (superLife && camera != null && cl.age % 20 == 0) {
                double dx = camera.getX() - cl.pos.x, dz = camera.getZ() - cl.pos.z, dy = camera.getY() - cl.pos.y;
                if (dx * dx + dz * dz <= cl.radius * cl.radius && dy > -1.0 && dy < 1.8) {
                    cl.used++;
                    applyEffects(mc, cl.fx, 0.5, 0.25, 1);
                }
            }
        }
    }

    private static void potionBurst(Minecraft mc, Vec3 at) {
        for (int i = 0; i < 16; i++) {
            mc.level.addParticle(ParticleTypes.WITCH, at.x + (Math.random() - 0.5) * 0.6, at.y + 0.1, at.z + (Math.random() - 0.5) * 0.6,
                    (Math.random() - 0.5) * 0.3, Math.random() * 0.3, (Math.random() - 0.5) * 0.3);
        }
    }

    private static void heal(double amount) {
        superHealth = Math.min(maxHealth(), superHealth + amount);
    }

    // ---- terrain, enchantments, durability, shields ------------------------------------------------------------

    /** Movement multiplier inside cobwebs (0.25, 0.05, 0.25) and sweet berry bushes (0.8, 0.75, 0.8), or null. */
    private static Vec3 stuckMul(Minecraft mc, Marker c) {
        for (double dy : new double[] {0.1, 0.9}) {
            BlockState st = mc.level.getBlockState(BlockPos.containing(c.getX(), c.getY() + dy, c.getZ()));
            if (st.is(Blocks.COBWEB)) return new Vec3(0.25, 0.05, 0.25);
            if (st.is(Blocks.SWEET_BERRY_BUSH)) return new Vec3(0.8, 0.75, 0.8);
        }
        return null;
    }

    /** True when a honey block touches the body on a side (you slide down it slowly instead of falling). */
    private static boolean honeyAdjacent(Minecraft mc, Marker c) {
        BlockPos p = c.blockPosition();
        for (int dy = 0; dy <= 1; dy++) {
            for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                if (mc.level.getBlockState(p.above(dy).relative(d)).is(Blocks.HONEY_BLOCK)) return true;
            }
        }
        return false;
    }

    private static int enchLevel(ItemStack st, String name) {
        try {
            var e = st == null ? null : st.get(DataComponents.ENCHANTMENTS);
            if (e == null) return 0;
            for (var en : e.entrySet()) {
                if (en.getKey().getRegisteredName().endsWith(":" + name)) return en.getIntValue();
            }
        } catch (RuntimeException ignored) { }
        return 0;
    }

    /** Vanilla enchantment protection: Protection 1/level, Fire/Blast/Projectile 2/level, Feather Falling 3/level; capped at 20, each point is 4%. */
    private static double protect(double amount, String kind) {
        if (puppet == null) return amount;
        int epf = 0;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack st = puppet.getItemBySlot(slot);
            if (st.isEmpty()) continue;
            epf += enchLevel(st, "protection");
            switch (kind) {
                case "fire" -> epf += 2 * enchLevel(st, "fire_protection");
                case "blast" -> epf += 2 * enchLevel(st, "blast_protection");
                case "projectile" -> epf += 2 * enchLevel(st, "projectile_protection");
                case "fall" -> epf += 3 * enchLevel(st, "feather_falling");
                default -> { }
            }
        }
        return amount * (1.0 - Math.min(20, epf) / 25.0);
    }

    /** Wears the item down (Unbreaking aware); it breaks at zero durability. */
    private static void damageItem(ItemStack st, int n) {
        if (st == null || st.isEmpty() || !st.isDamageableItem()) return;
        int unb = enchLevel(st, "unbreaking"), real = 0;
        for (int i = 0; i < n; i++) if (unb == 0 || Math.random() < 1.0 / (unb + 1)) real++;
        if (real == 0) return;
        st.setDamageValue(st.getDamageValue() + real);
        if (st.getDamageValue() >= st.getMaxDamage()) { sfx("ITEM_BREAK", 0.8F, 0.8F + (float) Math.random() * 0.4F); st.shrink(1); }
    }

    /** Vanilla: every armor piece takes max(1, damage / 4) wear from a hit. */
    private static void damageArmor(double amount) {
        if (puppet == null) return;
        int wear = Math.max(1, (int) (amount / 4.0));
        for (EquipmentSlot slot : ARMOR_SLOTS) damageItem(puppet.getItemBySlot(slot), wear);
    }

    private static void thorns(Minecraft mc, LivingEntity attacker) {
        if (puppet == null) return;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack st = puppet.getItemBySlot(slot);
            int lvl = enchLevel(st, "thorns");
            if (lvl > 0 && Math.random() < 0.15 * lvl) {
                damageMob(mc, attacker, lvl > 10 ? lvl - 10 : 1 + (int) (Math.random() * 4));
                damageItem(st, 2);
                return;
            }
        }
    }

    /** Hurts a mob on your screen only (same bookkeeping as your own hits). */
    /** Healing for a rematch copy (golden apple regeneration). */
    public static void healCopy(Minecraft mc, LivingEntity le, double amt) {
        MobState st = mobs.get(le.getId());
        if (st == null || st.dyingTicks >= 0) return;
        st.health = (float) Math.min(le.getMaxHealth(), st.health + amt);
    }

    /** Explosion or other damage to a rematch copy. */
    public static void hurtCopy(Minecraft mc, LivingEntity le, double dmg) { damageMob(mc, le, dmg); }

    /** Damage on a copy's or mob's health: absorption hearts take it first, like vanilla. */
    private static void takeDamage(MobState st, float dmg) {
        if (st.absorb > 0.0F) {
            float soaked = Math.min(st.absorb, dmg);
            st.absorb -= soaked;
            dmg -= soaked;
        }
        st.health -= dmg;
    }

    /** Vanilla Totem of Undying on a copy: 1 health, then Regeneration II for 45 s and Absorption II for 5 s, and the fire goes out. */
    private static void popTotem(MobState st, LivingEntity le) {
        st.health = 1.0F;
        st.regenTicks = 900;
        st.absorb = 8.0F;
        st.absorbTicks = 100;
        st.burnTicks = 0;
        le.setRemainingFireTicks(0);
    }

    private static void damageMob(Minecraft mc, LivingEntity le, double dmg) {
        MobState st = mobs.computeIfAbsent(le.getId(), k -> {
            MobState m = new MobState();
            m.mob = (LivingEntity) mc.level.getEntity(k);
            m.original = m.mob.getHealth();
            m.health = m.original;
            return m;
        });
        if (st.dyingTicks >= 0) return;
        KillerDuel.provoke(le); // an explosion or arrow before the countdown ended: it starts fighting now
        takeDamage(st, (float) dmg);
        if (st.health <= 0.0F && KillerDuel.totem(le)) popTotem(st, le); // a held totem saves it
        if (st.health > 0.0F) {
            le.handleEntityEvent((byte) 2);
        } else {
            le.handleEntityEvent((byte) 3);
            st.dyingTicks = 0;
            mobDrops(mc, le);
        }
    }

    /** A raised shield stops melee hits and arrows from the front (source to you, against where you look), like vanilla. */
    private static boolean shieldBlocks(Vec3 source, double dmg, LivingEntity attacker) {
        if (!blocking || puppet == null || camera == null) return false;
        Vec3 to = camera.position().subtract(source);
        Vec3 flat = new Vec3(to.x, 0.0, to.z);
        if (flat.lengthSqr() < 1.0E-6 || flat.normalize().dot(puppet.getViewVector(1.0F)) >= 0.0) return false;
        ItemStack shield = puppet.getMainHandItem().is(Items.SHIELD) ? puppet.getMainHandItem() : puppet.getOffhandItem();
        sfx("SHIELD_BLOCK", 1.0F, 0.8F + (float) Math.random() * 0.4F);
        if (dmg >= 3.0) damageItem(shield, 1 + (int) Math.floor(dmg));
        if (attacker != null && attacker.getMainHandItem().getItem().toString().contains("_axe")) { // axes disable shields for 5 seconds
            shieldCooldown = 100;
            blocking = false;
            sfx("SHIELD_BREAK", 0.8F, 0.8F + (float) Math.random() * 0.4F);
        }
        return true;
    }

    private static int xpNeeded(int level) {
        return level >= 30 ? 112 + (level - 30) * 9 : level >= 15 ? 37 + (level - 15) * 5 : 7 + level * 2;
    }

    /** Adds XP to the local XP bar the way vanilla does (progress carries over into the next level). */
    private static void addXp(int amount) {
        if (owner == null) return;
        int level = owner.experienceLevel;
        float progress = owner.experienceProgress + amount / (float) xpNeeded(level);
        while (progress >= 1.0F) {
            progress = (progress - 1.0F) * xpNeeded(level) / xpNeeded(level + 1);
            level++;
        }
        owner.experienceLevel = level;
        owner.experienceProgress = progress;
    }

    // ---- armor ------------------------------------------------------------------------------------------------

    private static double armorStat(Object wanted) {
        double[] total = {0.0};
        if (puppet == null) return 0.0;
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack worn = puppet.getItemBySlot(slot);
            if (worn.isEmpty()) continue;
            worn.forEachModifier(slot, (attribute, modifier) -> {
                if (attribute.equals(wanted)) total[0] += modifier.amount();
            });
        }
        return total[0];
    }

    /** Damage that armor reduces (melee, arrows, explosions, contact hazards), with vanilla's armor formula. */
    private static void hurtArmored(Minecraft mc, double amount) {
        try {
            double armor = armorStat(Attributes.ARMOR);
            if (armor > 0.0) {
                double toughness = armorStat(Attributes.ARMOR_TOUGHNESS);
                double f = 2.0 + toughness / 4.0;
                double g = Math.max(armor * 0.2, Math.min(20.0, armor - amount / f));
                amount = amount * (1.0 - g / 25.0);
            }
        } catch (RuntimeException ignored) {
            // no armor reduction if the stats cannot be read
        }
        damageArmor(amount);
        hurt(mc, amount);
    }

    /** Right click with armor: wear it (swapping with what you had on). Visible on the ghost body in third person. */
    private static boolean equipArmor(Minecraft mc, ItemStack held) {
        var equippable = held.get(DataComponents.EQUIPPABLE);
        if (equippable == null) return false;
        EquipmentSlot slot = equippable.slot();
        if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR) return false;
        int selected = owner.getInventory().getSelectedSlot();
        ItemStack worn = puppet.getItemBySlot(slot);
        try { sfx("ARMOR_EQUIP_GENERIC", 1.0F, 1.0F); var eq = equippable.equipSound(); if (eq != null && eq.value() != null && camera != null) mc.level.playLocalSound(camera.getX(), camera.getY(), camera.getZ(), eq.value(), SoundSource.PLAYERS, 1.0F, 1.0F, false); } catch (RuntimeException ignored) { }
        puppet.setItemSlot(slot, held);
        ItemStack back = worn.isEmpty() ? ItemStack.EMPTY : worn;
        owner.getInventory().setItem(selected, back);
        puppet.getInventory().setItem(selected, back);
        placeCooldown = 8;
        startSwing();
        mc.gui.hud.setOverlayMessage(Component.literal("Armor: " + (int) armorStat(Attributes.ARMOR) + " points"), false);
        return true;
    }

    // ---- hoes, shovels and axes -------------------------------------------------------------------------------

    private static boolean useTool(Minecraft mc, String toolPath, BlockHitResult hit) {
        if (hit == null) return false;
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        boolean airAbove = mc.level.getBlockState(pos.above()).isAir();
        BlockState result = null;
        if (toolPath.endsWith("_hoe")) {
            if (airAbove && (block.equals("grass_block") || block.equals("dirt") || block.equals("dirt_path"))) {
                result = Blocks.FARMLAND.defaultBlockState();
            } else if (block.equals("coarse_dirt") || block.equals("rooted_dirt")) {
                result = Blocks.DIRT.defaultBlockState();
            }
        } else if (toolPath.endsWith("_shovel")) {
            if (airAbove && (block.equals("grass_block") || block.equals("dirt") || block.equals("coarse_dirt")
                    || block.equals("podzol") || block.equals("mycelium") || block.equals("rooted_dirt"))) {
                result = Blocks.DIRT_PATH.defaultBlockState();
            }
        } else if (toolPath.endsWith("_axe") && !block.startsWith("stripped_")
                && (block.endsWith("_log") || block.endsWith("_wood") || block.endsWith("_stem")
                || block.endsWith("_hyphae") || block.equals("bamboo_block"))) {
            Identifier key = Identifier.fromNamespaceAndPath("minecraft", "stripped_" + block);
            if (BuiltInRegistries.BLOCK.containsKey(key)) {
                result = BuiltInRegistries.BLOCK.getValue(key).defaultBlockState();
                if (state.hasProperty(BlockStateProperties.AXIS) && result.hasProperty(BlockStateProperties.AXIS)) {
                    result = result.setValue(BlockStateProperties.AXIS, state.getValue(BlockStateProperties.AXIS));
                }
            }
        }
        if (result == null) return false;
        mc.level.setBlock(pos, result, 11);
        recordEdit(pos, result);
        sfx(toolPath.endsWith("_hoe") ? "HOE_TILL" : toolPath.endsWith("_shovel") ? "SHOVEL_FLATTEN" : "AXE_STRIP", SoundSource.BLOCKS, 1.0F, 1.0F, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        placeCooldown = 4;
        startSwing();
        return true;
    }

    // ---- boats ------------------------------------------------------------------------------------------------

    /** The ghost under your crosshair (within reach), or null. */
    private static Integer ghostAtCrosshair(Minecraft mc) {
        if (ghostIds.isEmpty()) return null;
        Vec3 eye = puppet.getEyePosition();
        Vec3 end = eye.add(puppet.getViewVector(1.0F).scale(4.5));
        Integer bestId = null;
        double best = Double.MAX_VALUE;
        for (int id : ghostIds) {
            Entity e = mc.level.getEntity(id);
            if (e == null) continue;
            var hit = e.getBoundingBox().inflate(0.25).clip(eye, end);
            if (hit.isPresent()) {
                double d = eye.distanceToSqr(hit.get());
                if (d < best) { best = d; bestId = id; }
            }
        }
        return bestId;
    }

    private static boolean tryMountBoat(Minecraft mc) {
        if (mountedBoat != null) return false;
        Integer id = ghostAtCrosshair(mc);
        ItemStack item = id == null ? null : ghostItems.get(id);
        if (item == null) return false;
        String p = pathOf(item);
        if (!(p.endsWith("_boat") || p.endsWith("_raft"))) return false;
        Entity boat = mc.level.getEntity(id);
        if (boat == null || boat instanceof ItemEntity) return false; // only a real boat can be sailed
        mountedBoat = boat;
        boatSpeed = 0.0F;
        boatVy = 0.0;
        seatPuppet(boat);
        return true;
    }

    /** Seats the ghost body in the boat (the renderer then draws the sitting pose). Done by reflection; harmless if it fails. */
    private static void seatPuppet(Entity boat) {
        RemotePlayer p = puppet;
        if (p == null) return;
        try {
            for (java.lang.reflect.Method m : Entity.class.getMethods()) {
                if (!m.getName().equals("startRiding") || m.getParameterCount() < 2) continue;
                Class<?>[] t = m.getParameterTypes();
                if (t[0] != Entity.class) continue;
                Object[] args = new Object[t.length];
                args[0] = boat;
                for (int i = 1; i < t.length; i++) args[i] = (i == 1);
                m.invoke(p, args);
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // no sitting pose, the body just floats in the boat
        }
    }

    /** Gets out of the boat: the body stops riding and the boat is released. */
    private static void leaveBoat() {
        mountedBoat = null;
        RemotePlayer p = puppet;
        if (p != null) {
            try { if (p.isPassenger()) p.stopRiding(); } catch (RuntimeException ignored) { /* nothing to undo */ }
        }
    }

    /** Sails the boarded ghost boat: float on the water, steer, stop at solid blocks. Returns false once you are off it. */
    private static boolean tickBoatRide(Minecraft mc, Marker c, boolean allowInput) {
        Entity boat = mountedBoat;
        if (boat == null || boat.isRemoved() || mc.level.getEntity(boat.getId()) != boat) {
            leaveBoat();
            return false;
        }
        if (allowInput && mc.options.keyShift.isDown()) { // get out
            leaveBoat();
            c.setPos(boat.getX(), boat.getY() + 0.7, boat.getZ());
            c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ();
            ghostH = Vec3.ZERO;
            ghostVy = 0;
            return false;
        }
        double forward = 0.0, turn = 0.0;
        if (allowInput) {
            forward = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
            turn = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
        }
        BlockPos at = BlockPos.containing(boat.getX(), boat.getY() + 0.1, boat.getZ());
        BlockPos waterPos = !mc.level.getFluidState(at).isEmpty() ? at
                : (!mc.level.getFluidState(at.below()).isEmpty() ? at.below() : null);
        boolean onWater = waterPos != null;

        float yaw = boat.getYRot() + (float) (turn * 3.0);
        float boatFriction = onWater ? 0.93F : mc.level.getBlockState(BlockPos.containing(boat.getX(), boat.getY() - 0.5, boat.getZ())).getBlock().getFriction();
        boatSpeed = (float) (boatSpeed * boatFriction + forward * 0.04); // vanilla: slow on land, very fast on ice
        boatSpeed = Math.max(-0.12F, Math.min(onWater ? 0.42F : 3.0F, boatSpeed));
        double rad = Math.toRadians(yaw);
        Vec3 move = new Vec3(-Math.sin(rad) * boatSpeed, 0.0, Math.cos(rad) * boatSpeed);
        if (!mc.level.noCollision(boat, boat.getBoundingBox().move(move.x, 0.0, move.z))) {
            boatSpeed = 0.0F;
            move = Vec3.ZERO;
        }
        double y = boat.getY();
        if (onWater) { // ride the surface
            y = waterPos.getY() + mc.level.getFluidState(waterPos).getHeight(mc.level, waterPos);
            boatVy = 0.0;
        } else { // driven off the shore: fall like vanilla (gravity 0.04) until something solid is underneath
            boatVy = (boatVy - 0.04) * 0.98;
            double dy = Math.max(-3.0, boatVy);
            if (mc.level.noCollision(boat, boat.getBoundingBox().move(move.x, dy, move.z))) {
                y += dy;
            } else { // land on the ground below, in small steps
                double step = 0.0;
                while (step > dy && mc.level.noCollision(boat, boat.getBoundingBox().move(move.x, step - 0.05, move.z))) step -= 0.05;
                y += step;
                boatVy = 0.0;
            }
        }
        boatPrevX = boat.getX(); boatPrevY = boat.getY(); boatPrevZ = boat.getZ(); boatPrevYaw = boat.getYRot();
        boat.xo = boatPrevX; boat.yo = boatPrevY; boat.zo = boatPrevZ;
        boat.setPos(boat.getX() + move.x, y, boat.getZ() + move.z);
        boat.yRotO = boat.getYRot();
        boat.setYRot(yaw);

        c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ();
        c.setPos(boat.getX(), boat.getY() - 0.04, boat.getZ()); // a player's seat height in a vanilla boat
        ghostH = Vec3.ZERO;
        ghostVy = 0;
        ghostCrouching = false;
        ghostSwimming = false;       // tickGhost does not run while sailing: clear its leftovers
        ghostSprintOnGround = false; // (a stale flag made sprint dust puff under the boat every tick)
        fallDistance = 0;
        velocity = new Vec3(move.x, 0.0, move.z);
        return true;
    }

    /** Checks whether projectiles or swinging mobs/players hit the ghost this tick. One hit per tick, with grace time. */
    private static void tickSuperLife(Minecraft mc, Marker c) {
        if (invulnTicks > 0) invulnTicks--;
        clearVanillaCooldowns(); // a dead player's item cooldowns never run down: the hotbar would keep a white box (ender pearl)
        if (mc.level != null) tickPrimedTnt(mc);
        if (mc.level != null && puppet != null) { tickShots(mc); tickFishing(mc); }
        if (mc.level != null) { tickLoot(mc); tickMobs(mc); tickPhysics(mc); }
        if (!superLife || mc.level == null) return;
        tickEnvironmentalDamage(mc, c);
        tickFlow(mc);
        tickSuperHunger(mc);
        tickPotionEffects(mc);
        rememberExplosives(mc, c);
        tickAttackRecharge();
        mc.level.animateTick(c.getBlockX(), c.getBlockY(), c.getBlockZ()); // torches, lava, campfires... around you, not your corpse
        tickHazards(mc, c);
        if (++editTick % (localEdits.size() > 256 ? 20 : 10) == 0) reapplyLocalEdits(mc);
        if (!superLife || invulnTicks > 0) return;
        if (hitProjectiles.size() > 512) hitProjectiles.clear();

        AABB box = c.getBoundingBox();
        Vec3 body = c.position().add(0, 0.9, 0);
        for (Entity e : mc.level.getEntities((Entity) null, box.inflate(4.0))) {
            if (e == puppet || e == mc.player || e == c) continue;

            if (e instanceof Projectile pr) {
                if (pr.getOwner() == mc.player || hitProjectiles.contains(pr.getId())) continue;
                if (!box.inflate(0.3).intersects(pr.getBoundingBox())) continue;
                double dmg = projectileDamage(pr, pr.getDeltaMovement().length());
                if (dmg <= 0) continue;
                hitProjectiles.add(pr.getId());
                if (shieldBlocks(pr.position(), dmg, null)) continue;
                dmgKind = "projectile";
                projectileCause(pr);
                hurtArmored(mc, scaleByDifficulty(mc, dmg, pr.getOwner()));
                knockback(c.position().subtract(pr.getDeltaMovement()), 0.4);
                return;
            }

            // melee: someone starts a swing while you are within reach and in front of them
            if (e instanceof LivingEntity le && le.swinging && le.swingTime == 0) {
                Vec3 eye = le.getEyePosition();
                if (eye.distanceTo(body) > 3.5) continue;
                Vec3 to = body.subtract(eye);
                if (to.lengthSqr() < 1.0E-6) continue;
                if (le instanceof Player && KillerDuel.owns(le)) {
                    // a copied player has to be aiming at you: its look ray must pass through your hitbox, like a real hit
                    if (box.inflate(0.1).clip(eye, eye.add(le.getLookAngle().scale(3.2))).isEmpty()) continue;
                } else if (le.getLookAngle().dot(to.normalize()) < 0.6) continue;
                double md = meleeDamage(mc, le);
                if (le instanceof Player && KillerDuel.owns(le)) { // a copied player: vanilla weapon damage plus Sharpness
                    ItemStack w = le.getMainHandItem();
                    md = weaponDamage(w);
                    int sh = enchLevel(w, "sharpness");
                    if (sh > 0) md += 0.5 * sh + 0.5;
                }
                if (KillerDuel.owns(le)) { md *= KillerDuel.hitBonus(le); if (md <= 0) return; } // the rematch copy lands critical hits, or misses
                if (shieldBlocks(le.position(), md, le)) return;
                meleeCause(le);
                hurtArmored(mc, md);
                thorns(mc, le);
                knockback(le.position(), le.isSprinting() ? 0.9 : 0.4); // vanilla: a sprinting hit adds 0.5
                return;
            }
        }
    }

    /**
     * Second Chance tools, purely local: hold left click to mine the block you look at (vanilla break time for the
     * item in hand), right click to place a block item. Only YOUR screen changes; the server never hears of it,
     * so blocks you break or place come back if the server resends that spot.
     */
    /** Pours a water or lava source where you point (local only) and leaves you an empty bucket. */
    private static void pourBucket(Minecraft mc, BlockHitResult hit, ItemStack held) {
        BlockPos clickedPos = hit.getBlockPos();
        BlockPos at = mc.level.getBlockState(clickedPos).canBeReplaced() ? clickedPos : clickedPos.relative(hit.getDirection());
        BlockState existing = mc.level.getBlockState(at);
        if (!existing.isAir() && !existing.canBeReplaced()) return;
        BlockState fluid = (held.is(Items.WATER_BUCKET) ? Blocks.WATER : Blocks.LAVA).defaultBlockState();
        mc.level.setBlock(at, fluid, 11);
        recordEdit(at, fluid);
        flowActive.add(at.immutable());
        sfx(held.is(Items.WATER_BUCKET) ? "BUCKET_EMPTY" : "BUCKET_EMPTY_LAVA", SoundSource.BLOCKS, 1.0F, 1.0F, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
        int slot = owner.getInventory().getSelectedSlot();
        ItemStack empty = new ItemStack(Items.BUCKET);
        owner.getInventory().setItem(slot, empty);
        if (puppet != null) puppet.getInventory().setItem(slot, empty);
        placeCooldown = 4;
        startSwing();
    }

    /**
     * Crystal-speed mods (FastCrystal, MarlowCrystal, BetterHitReg...) remove a punched end crystal themselves, before
     * this mod's own punch handling runs, so the ghost crystal vanished without ever blowing up. If a placed ghost
     * crystal has disappeared and you are close to it, it was punched: set it off like vanilla does.
     */
    private static void explodeVanishedCrystals(Minecraft mc) {
        if (ghostCrystalPos.isEmpty() || mc.level == null || camera == null) return;
        if (ghostCrystalLevel != mc.level) { ghostCrystalPos.clear(); return; } // different world: forget them
        for (Integer id : new ArrayList<>(ghostCrystalPos.keySet())) {
            if (mc.level.getEntity(id) != null) continue;
            Vec3 pos = ghostCrystalPos.remove(id);
            ghostIds.remove(id);
            ghostItems.remove(id);
            if (pos != null && camera.position().distanceToSqr(pos) < 8.0 * 8.0) {
                System.out.println("[deathcam] a placed end crystal was removed by something else, exploding it at " + pos);
                explodeLocally(mc, pos, 6.0);
            }
        }
    }

    private static void tickTools(Minecraft mc, Marker c, boolean useClicked) {
        if (miningCooldown > 0) miningCooldown--;
        if (placeCooldown > 0) placeCooldown--;
        if (pearlCd > 0) pearlCd--;
        if (!superLife || !gearGiven || owner == null || puppet == null || mc.level == null || mc.gui.screen() != null) {
            cancelMining(mc);
            attackWasDown = false;
            eatTicks = 0; drinkTicks = 0; bowCharge = 0; spearTicks = 0;
            setEatingAnimation(false);
            return;
        }

        explodeVanishedCrystals(mc);

        HitResult result = mc.hitResult;
        BlockHitResult hit = (result instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) ? b : null;
        ItemStack held = owner.getMainHandItem();

        // right click on a container you have opened before: look inside (and take items, locally)
        if (hit != null && useClicked) {
            ContainerMemory.Seen seen = ContainerMemory.get(mc.level, hit.getBlockPos());
            if (seen != null) {
                mc.gui.setScreen(new ContainerPeekScreen(seen));
                return;
            }
        }

        if (useClicked && frameAction(mc, held, true)) return; // item frames: put in / rotate

        // right click (or hold): place the block in hand
        boolean useDown = mc.options.keyUse.isDown();
        // buckets act once per click: while the button is still held they used to pour again right after scooping
        if (hit != null && useClicked && (held.is(Items.WATER_BUCKET) || held.is(Items.LAVA_BUCKET))) {
            pourBucket(mc, hit, held);
            if (owner.getMainHandItem() != held) useClicked = false; // the click is used up
        }
        // signs: click one to edit its text; placing one opens the editor straight away
        if (hit != null && useClicked && !ghostCrouching && mc.level.getBlockState(hit.getBlockPos()).is(BlockTags.ALL_SIGNS)) {
            ItemUi.editSignAt(mc, owner, hit.getBlockPos());
            useClicked = false;
        }
        if (hit != null && useClicked && !ghostCrouching && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.NOTE_BLOCK)) { // vanilla: right click tunes it up one note
            playNote(mc, hit.getBlockPos(), true);
            startSwing();
            useClicked = false;
        }
        if (hit != null && (useClicked || (useDown && placeCooldown == 0)) && !held.isEmpty()
                && held.getItem() instanceof BlockItem signItem && signItem.getBlock().defaultBlockState().is(BlockTags.ALL_SIGNS)) {
            BlockPlaceContext signContext = new BlockPlaceContext(owner, InteractionHand.MAIN_HAND, held, hit);
            if (signContext.canPlace() && signItem.place(signContext).consumesAction()) {
                BlockPos signAt = signContext.getClickedPos();
                recordEdit(signAt, mc.level.getBlockState(signAt));
                placeCooldown = 4;
                startSwing();
                useClicked = false;
                ItemUi.editSignAt(mc, owner, signAt);
            }
        }
        // doors, trapdoors and fence gates open and close when you click them (Shift keeps placing blocks)
        if (hit != null && (!ghostCrouching || held.isEmpty()) && (useClicked || useDown)) {
            net.minecraft.world.level.block.Block ob = mc.level.getBlockState(hit.getBlockPos()).getBlock();
            boolean openable = (ob instanceof net.minecraft.world.level.block.DoorBlock || ob instanceof net.minecraft.world.level.block.TrapDoorBlock
                    || ob instanceof net.minecraft.world.level.block.FenceGateBlock) && ob != Blocks.IRON_DOOR && ob != Blocks.IRON_TRAPDOOR;
            if (openable) {
                placeCooldown = Math.max(placeCooldown, 1); // never place a block against it while it is being worked
                if (useClicked) { if (toggleOpenable(mc, hit.getBlockPos())) { useClicked = false; openRepeat = 3; } }
                else if (openRepeat > 0) openRepeat--;
                else if (toggleOpenable(mc, hit.getBlockPos())) openRepeat = 3; // vanilla: holding repeats every 4 ticks
            }
        } else if (!useDown) openRepeat = 3;
        // writable and written books open their screens, filled maps open a full-screen view
        if (useClicked && !ghostCrouching && !held.isEmpty() && ItemUi.useItem(mc, owner, held)) useClicked = false;
        if (hit != null && (useClicked || (useDown && placeCooldown == 0))
                && !held.isEmpty() && held.getItem() instanceof BlockItem blockItem && !blockItem.getBlock().defaultBlockState().is(BlockTags.ALL_SIGNS)) {
            BlockPlaceContext context = new BlockPlaceContext(owner, InteractionHand.MAIN_HAND, held, hit);
            int topY = mc.level.getMinY() + mc.level.getHeight() - 1;
            if (hit.getDirection() == net.minecraft.core.Direction.UP && hit.getBlockPos().getY() >= topY) {
                // vanilla: a block placed on top of the highest block gets "Height limit for building is 319 blocks" (red, above the hotbar)
                mc.gui.hud.setOverlayMessage(Component.translatable("build.tooHigh", topY).withStyle(net.minecraft.ChatFormatting.RED), false);
                placeCooldown = 4;
            } else if (context.canPlace()) {
                BlockState state = blockItem.getBlock().getStateForPlacement(context);
                BlockPos at = context.getClickedPos();
                boolean insideYou = state != null && !state.getCollisionShape(mc.level, at).isEmpty()
                        && c.getBoundingBox().intersects(new AABB(at));
                if (state != null && !insideYou) {
                    BlockPos[] around = { at.above(), at.north(), at.south(), at.east(), at.west() };
                    BlockState[] before = new BlockState[around.length];
                    for (int i = 0; i < around.length; i++) before[i] = mc.level.getBlockState(around[i]);
                    mc.level.setBlock(at, state, 11);
                    try { blockItem.getBlock().setPlacedBy(mc.level, at, state, owner, held); } catch (RuntimeException ignored) { } // the other half of doors, tall plants and beds
                    recordEdit(at, state);
                    for (int i = 0; i < around.length; i++) {
                        BlockState now = mc.level.getBlockState(around[i]);
                        if (now != before[i]) recordEdit(around[i], now);
                    }
                    blockSfx(state, 1, 1.0F, 0.8F, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
                    held.shrink(1);
                    placeCooldown = 4;
                    startSwing();
                }
            }
        }

        // a click on one of your ghost boats boards it (Shift gets you out again)
        if (useClicked && tryMountBoat(mc)) useClicked = false;

        // bows and crossbows: hold right click to draw, let go to shoot; potions and milk: hold to drink
        tickBow(mc, held, useDown);
        tickDrinking(mc, held, useDown);

        // flint and steel / fire charge, ender pearl, throwables, hoes/axes/shovels, armor (Shift places ghosts instead)
        boolean tridentSpam = useDown && held.is(Items.TRIDENT); // trident: no cooldown, hold right click to throw every tick
        if ((useClicked || tridentSpam) && !held.isEmpty() && !ghostCrouching) {
            if (held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE)) lightWithFire(mc, held, hit);
            else if (held.is(Items.ENDER_PEARL)) throwPearl(mc, held);
            else useLocally(mc, held, hit);
        }

        // empty bucket: scoop up a water or lava source (including ones you placed yourself)
        if (useClicked && held.is(Items.BUCKET)) {
            int before = held.getCount();
            scoopBucket(mc, held);
            if (owner.getMainHandItem() != held || held.getCount() != before) useClicked = false; // the click is used up
        }

        // everything else: place a client-side ghost copy where you aim (Shift+right click for ANY item)
        if (useClicked && !held.isEmpty() && ItemSupport.ghostPlaceable(held.getItem(), ghostCrouching)) {
            placeGhost(mc, held);
        }

        // food: hold right click for 32 ticks to eat it (refills Super Death hunger, uses up the local copy)
        tickEating(mc, held, hit != null, useDown);
        if (eatTicks > 0) { useElapsed = eatTicks; useDuration = 32; try { useDuration = Math.max(1, held.getUseDuration(owner)); } catch (RuntimeException ignored) { } }
        else if (drinkTicks > 0) { useElapsed = drinkTicks; useDuration = 32; }
        else if (bowCharge > 0) { useElapsed = bowCharge; useDuration = 72000; }
        boolean spearHeld = !held.isEmpty() && BuiltInRegistries.ITEM.getKey(held.getItem()).getPath().endsWith("_spear");
        spearTicks = useDown && spearHeld && mc.gui.screen() == null ? spearTicks + 1 : 0; // the spear's charge / joust pose
        if (spearTicks > 0 && eatTicks == 0 && drinkTicks == 0 && bowCharge == 0) { useElapsed = spearTicks; useDuration = 72000; }
        setEatingAnimation(eatTicks > 0 || drinkTicks > 0 || bowCharge > 0 || spearTicks > 0); // vanilla's eat / drink / bow-pull animation and sounds
        keepPuppetUsing();

        // tell the player why an item does nothing instead of failing silently
        if (useClicked && !held.isEmpty()) {
            String reason = ItemSupport.serverReason(held.getItem());
            if (reason != null) {
                mc.gui.hud.setOverlayMessage(Component.literal(held.getHoverName().getString() + ": " + reason), false);
            }
        }

        // left click (hold): mine. A fresh click on one of your ghosts picks it back up instead.
        boolean attackDown = mc.options.keyAttack.isDown();
        boolean attackPressed = (attackDown && !attackWasDown) || attackClick;
        if (attackPressed && hit != null && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.NOTE_BLOCK)) playNote(mc, hit.getBlockPos(), false); // vanilla: a punch plays it
        attackWasDown = attackDown;
        attackClick = false;
        if (attackPressed && pickUpGhost(mc)) {
            cancelMining(mc);
            return;
        }
        if (attackPressed && frameAction(mc, held, false)) {
            cancelMining(mc);
            return;
        }
        if (attackPressed && attackMob(mc, held, c)) {
            cancelMining(mc);
            return;
        }
        if (hit == null || !attackDown) {
            if (attackPressed && hit == null) resetAttackRecharge(); // vanilla: a swing at nothing restarts the recharge
            cancelMining(mc);
            return;
        }
        if (miningCooldown > 0) return;

        BlockPos pos = hit.getBlockPos();
        BlockState target = mc.level.getBlockState(pos);
        float hardness = target.isAir() ? -1.0F : target.getDestroySpeed(mc.level, pos);
        if (hardness < 0.0F) { // air, bedrock and the like
            cancelMining(mc);
            return;
        }
        if (!pos.equals(miningPos)) {
            cancelMining(mc);
            miningPos = pos;
        }
        startSwing(); // vanilla swings the arm every tick you keep mining

        float speed = held.getDestroySpeed(target);
        if (speed > 1.0F) { int eff = enchLevel(held, "efficiency"); if (eff > 0) speed += eff * eff + 1; } // vanilla Efficiency
        boolean canHarvest = !target.requiresCorrectToolForDrops() || held.isCorrectToolForDrops(target);
        if (!c.onGround()) speed /= 5.0F;                              // vanilla: slower in the air
        if (headUnderwater && (puppet == null || enchLevel(puppet.getItemBySlot(EquipmentSlot.HEAD), "aqua_affinity") == 0)) speed /= 5.0F; // and with your head underwater (Aqua Affinity)
        speed *= (float) miningEffectMul();                             // Haste, Conduit Power and Mining Fatigue
        miningProgress += hardness == 0.0F ? 1.0F : speed / hardness / (canHarvest ? 30.0F : 100.0F);

        if (miningProgress >= 1.0F) {
            mc.level.destroyBlockProgress(PUPPET_ID, pos, -1);
            BlockState dropState = target; // doors and tall plants: breaking either half gives one drop, from the lower half
            BlockPos dropPos = pos;
            if (target.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && target.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) {
                BlockState lo = mc.level.getBlockState(pos.below());
                if (lo.is(target.getBlock())) { dropState = lo; dropPos = pos.below(); }
            }
            BlockPos bedOther = null; // beds are two blocks too: the head half is the one that drops the bed
            if (target.getBlock() instanceof net.minecraft.world.level.block.BedBlock) {
                try {
                    var facing = target.getValue(net.minecraft.world.level.block.BedBlock.FACING);
                    boolean head = target.getValue(net.minecraft.world.level.block.BedBlock.PART) == net.minecraft.world.level.block.state.properties.BedPart.HEAD;
                    bedOther = head ? pos.relative(facing.getOpposite()) : pos.relative(facing);
                    BlockState os = mc.level.getBlockState(bedOther);
                    if (os.is(target.getBlock())) {
                        if (!head) { dropState = os; dropPos = bedOther; }
                    } else bedOther = null;
                } catch (RuntimeException e) { bedOther = null; }
            }
            BlockPos[] vertical = { pos.above(), pos.below() };
            BlockState[] vBefore = { mc.level.getBlockState(vertical[0]), mc.level.getBlockState(vertical[1]) };
            mc.level.destroyBlock(pos, false); // local only; plays the break sound and particles
            if (target.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) { // tall grass, flowers, doors: the other half goes too
                boolean upper = target.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER;
                BlockPos otherHalf = upper ? pos.below() : pos.above();
                if (mc.level.getBlockState(otherHalf).is(target.getBlock())) mc.level.setBlock(otherHalf, Blocks.AIR.defaultBlockState(), 11);
            }
            if (bedOther != null) { mc.level.setBlock(bedOther, Blocks.AIR.defaultBlockState(), 11); recordEdit(bedOther, Blocks.AIR.defaultBlockState()); }
            ItemStack toolUsed = held.copy(); // the drops depend on the tool as it was, even if this swing broke it
            if (hardness > 0.0F) damageItem(held, 1);
            if (canHarvest) { dropTool = toolUsed; try { dropBlock(mc, dropPos, dropState, false, 0.0); } finally { dropTool = null; } }
            recordEdit(pos, mc.level.getBlockState(pos));
            for (int i = 0; i < 2; i++) { // the other half of a door or plant went with it
                BlockState nowState = mc.level.getBlockState(vertical[i]);
                if (nowState != vBefore[i]) recordEdit(vertical[i], nowState);
            }
            miningPos = null;
            miningProgress = 0;
            miningCooldown = 5;
        } else {
            mc.level.destroyBlockProgress(PUPPET_ID, pos, Math.min(9, (int) (miningProgress * 10.0F)));
            if (mineSoundTick++ % 4 == 0) blockSfx(target, 2, 0.25F, 0.5F, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5); // vanilla's hit tick
        }
    }

    /**
     * Applies the small set of vanilla-style neighbor physics needed by Second Chance.
     * These edits are local-only, like its mining and block placement.
     */
    /**
     * Ghost items: right click places a client-side copy of the item where you aim, visible only on your screen.
     * Boats, rafts, minecarts, armor stands, end crystals and spawn eggs are drawn as the real entity (a boat on
     * the water, the mob from the egg); everything else (potions, ingots, books, ...) is drawn as an item drop.
     * Nothing is sent to the server. Punch a ghost to pick it back up; they all vanish when Second Chance ends.
     */
    /** Opens or closes a door, trapdoor or fence gate (both halves of a door). Iron ones need redstone, so they stay shut. */
    private static int openRepeat = 3;

    private static boolean toggleOpenable(Minecraft mc, BlockPos pos) {
        BlockState st = mc.level.getBlockState(pos);
        net.minecraft.world.level.block.Block b = st.getBlock();
        boolean door = b instanceof net.minecraft.world.level.block.DoorBlock;
        boolean trap = b instanceof net.minecraft.world.level.block.TrapDoorBlock;
        boolean gate = b instanceof net.minecraft.world.level.block.FenceGateBlock;
        if (!door && !trap && !gate) return false;
        if (b == Blocks.IRON_DOOR || b == Blocks.IRON_TRAPDOOR) return false;
        BlockState now = st.cycle(BlockStateProperties.OPEN);
        mc.level.setBlock(pos, now, 11);
        recordEdit(pos, now);
        boolean open = now.getValue(BlockStateProperties.OPEN);
        if (door) {
            boolean lower = st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER;
            BlockPos other = lower ? pos.above() : pos.below();
            BlockState os = mc.level.getBlockState(other);
            if (os.is(b)) {
                BlockState on = os.setValue(BlockStateProperties.OPEN, open);
                mc.level.setBlock(other, on, 11);
                recordEdit(other, on);
            }
        }
        sfx(door ? (open ? "WOODEN_DOOR_OPEN" : "WOODEN_DOOR_CLOSE") : trap ? (open ? "WOODEN_TRAPDOOR_OPEN" : "WOODEN_TRAPDOOR_CLOSE")
                : (open ? "FENCE_GATE_OPEN" : "FENCE_GATE_CLOSE"), 1.0F, 0.9F + (float) Math.random() * 0.1F);
        startSwing();
        return true;
    }

    private static void placeGhost(Minecraft mc, ItemStack held) {
        Vec3 eye = puppet.getEyePosition();
        Vec3 end = eye.add(puppet.getViewVector(1.0F).scale(4.5));
        // look through water as well, so a boat can be placed on the surface
        BlockHitResult surface = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, puppet));
        if (surface.getType() != HitResult.Type.BLOCK) return;

        String name = held.getHoverName().getString();
        Vec3 spot = surface.getLocation();
        var face = surface.getDirection();

        Entity ghost = null;
        String entityId = ItemSupport.entityIdFor(held.getItem());
        boolean crystal = "end_crystal".equals(entityId);
        if (crystal) { // vanilla rule: only on top of obsidian, crying obsidian or bedrock, with two free blocks above
            BlockPos basePos = surface.getBlockPos();
            BlockState base = mc.level.getBlockState(basePos);
            boolean validBase = base.is(Blocks.OBSIDIAN) || base.is(Blocks.CRYING_OBSIDIAN) || base.is(Blocks.BEDROCK);
            if (!validBase || surface.getDirection() != net.minecraft.core.Direction.UP
                    || !mc.level.getBlockState(basePos.above()).isAir() || !mc.level.getBlockState(basePos.above(2)).isAir()) {
                return; // not a valid spot: do nothing (no message)
            }
        }
        if (entityId != null) ghost = createGhostEntity(mc, entityId);
        if (ghost != null && "end_crystal".equals(entityId)) hideCrystalBase(ghost);
        if (ghost != null) {
            ghost.setPos(spot.x + face.getStepX() * 0.05, spot.y + face.getStepY() * 0.05, spot.z + face.getStepZ() * 0.05);
            ghost.setYRot(puppet.getYRot());
            if (crystal) { // sits in the middle of its block, like the real item places it
                BlockPos b = surface.getBlockPos();
                ghost.setPos(b.getX() + 0.5, b.getY() + 1.0, b.getZ() + 0.5);
            }
            if (ghost instanceof LivingEntity living) {
                living.yHeadRot = puppet.getYRot();
                living.yBodyRot = puppet.getYRot();
            }
        } else {
            return; // ordinary items are not placed on the ground
        }
        ghost.setGlowingTag(true); // white outline: reads as a ghost
        int id = GHOST_ID_BASE - (ghostSeq++ % 100000);
        ghost.setId(id);
        mc.level.addEntity(ghost);
        ghostIds.add(id);
        ghostItems.put(id, held.copyWithCount(1));
        if (held.is(Items.END_CRYSTAL)) { ghostCrystalPos.put(id, ghost.position()); ghostCrystalLevel = mc.level; }
        while (ghostIds.size() > MAX_GHOSTS) {
            int oldest = ghostIds.poll();
            ghostItems.remove(oldest);
            ghostCrystalPos.remove(oldest);
            mc.level.removeEntity(oldest, Entity.RemovalReason.DISCARDED);
        }

        held.shrink(1);
        placeCooldown = 8;
        startSwing();
    }

    /** The rematch copy places an end crystal. It is a normal ghost crystal, so you can punch it (and it blows up) like your own. Returns its id, or 0. */
    public static int placeAiCrystal(Minecraft mc, double x, double y, double z) {
        if (mc.level == null) return 0;
        Entity e = createGhostEntity(mc, "end_crystal");
        if (e == null) return 0;
        hideCrystalBase(e);
        e.setPos(x, y, z);
        int id = GHOST_ID_BASE - (ghostSeq++ % 100000);
        e.setId(id);
        mc.level.addEntity(e);
        ghostIds.add(id);
        ghostItems.put(id, new ItemStack(Items.END_CRYSTAL));
        ghostCrystalPos.put(id, e.position());
        ghostCrystalLevel = mc.level;
        while (ghostIds.size() > MAX_GHOSTS) {
            int oldest = ghostIds.poll();
            ghostItems.remove(oldest);
            ghostCrystalPos.remove(oldest);
            mc.level.removeEntity(oldest, Entity.RemovalReason.DISCARDED);
        }
        return id;
    }

    /** A blast made by the rematch copy (a creeper): damage and effects like any local explosion. */
    public static void blastAt(Minecraft mc, Vec3 at, double power) { explodeLocally(mc, at, power); }

    /** True while that crystal still exists. */
    public static boolean aiCrystalAlive(Minecraft mc, int id) { return mc.level != null && mc.level.getEntity(id) != null; }

    /** The copy hits its crystal: it blows up (power 6) and hurts you with the normal blast damage. */
    public static void detonateAiCrystal(Minecraft mc, int id) {
        Entity e = mc.level == null ? null : mc.level.getEntity(id);
        if (e == null) return;
        Vec3 at = e.position();
        ghostIds.remove((Integer) id);
        ghostCrystalPos.remove(id);
        ghostItems.remove(id);
        mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
        explodeLocally(mc, at, 6.0);
    }

    /** Removes the copy's crystal without a blast (the rematch ended). */
    public static void dropAiCrystal(Minecraft mc, int id) {
        ghostIds.remove((Integer) id);
        ghostCrystalPos.remove(id);
        ghostItems.remove(id);
        if (mc.level != null) mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
    }

    /** A freshly created end crystal shows its bedrock base; crystals placed from the item do not, so turn it off. */
    private static void hideCrystalBase(Entity crystal) {
        try {
            crystal.getClass().getMethod("setShowBottom", boolean.class).invoke(crystal, false);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // keep the default look if the method is not there
        }
    }

    /** Creates the real entity for a ghost (a boat, a mob, ...) without adding it anywhere; null if it cannot be made. */
    private static Entity createGhostEntity(Minecraft mc, String entityId) {
        try {
            Identifier key = Identifier.fromNamespaceAndPath("minecraft", entityId);
            if (!BuiltInRegistries.ENTITY_TYPE.containsKey(key)) return null;
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(key);
            return type.create(mc.level, EntitySpawnReason.SPAWN_ITEM_USE);
        } catch (RuntimeException e) {
            return null; // fall back to the item drop
        }
    }

    // ---- local-only vanilla inventory (Second Chance / Rematch) -------------------------------------

    private static boolean isInvScreen(Minecraft mc) {
        return mc != null && mc.gui.screen() != null && mc.gui.screen().getClass().getSimpleName().contains("Inventory");
    }

    /** True while the inventory screen is open (or just closed): the gear guard must not undo what you do in it. */
    private static int invOpenCheck;
    private static String invClosedBy = "";

    /** Called whenever the game switches screens: if our inventory is being replaced, remember who asked. */
    public static void onScreenSet(Object screen) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (!invWasOpen || mc == null || !isInvScreen(mc) || screen != null && isInvScreen(mc) && screen.getClass() == mc.gui.screen().getClass()) return;
            StringBuilder sb = new StringBuilder(), full = new StringBuilder();
            int shown = 0;
            for (StackTraceElement e : new Throwable().getStackTrace()) {
                String cls = e.getClassName(), simple = cls.substring(cls.lastIndexOf('.') + 1);
                full.append("\n  at ").append(e);
                if (e.getMethodName().contains("deathcam$") || e.getMethodName().equals("onScreenSet") || e.getMethodName().equals("setScreen") || cls.startsWith("java.") || cls.contains("GuiMixin")) continue;
                if (shown++ < 4) sb.append(sb.length() == 0 ? "" : " < ").append(simple).append('.').append(e.getMethodName());
            }
            invClosedBy = " by " + sb + " -> " + (screen == null ? "no screen" : screen.getClass().getSimpleName());
            System.out.println("[deathcam] inventory screen replaced:" + invClosedBy + full);
        } catch (RuntimeException ignored) { }
    }

    private static void invNote(Minecraft mc, String text) {
        try { mc.gui.hud.setOverlayMessage(Component.literal("Inventory: " + text), false); } catch (RuntimeException ignored) { }
    }

    private static boolean invGuard(Minecraft mc, LocalPlayer o) {
        ItemUi.tickSignFallback(mc);
        if (invOpenCheck > 0) { // did the game keep the screen we just opened?
            invOpenCheck = 0;
            if (!isInvScreen(mc)) invNote(mc, "the game closed it right away" + invClosedBy + " (now: " + (mc.gui.screen() == null ? "no screen" : mc.gui.screen().getClass().getSimpleName()) + ")");
        }
        if (isInvScreen(mc)) { invWasOpen = true; return true; }
        if (invWasOpen) {
            invWasOpen = false;
            invCooldown = 3;
            if (o != null && puppet != null && gearGiven) {
                var oi = o.getInventory();
                var pi = puppet.getInventory();
                int n = Math.min(36, Math.min(oi.getContainerSize(), pi.getContainerSize()));
                for (int i = 0; i < n; i++) pi.setItem(i, oi.getItem(i));
                puppet.setItemSlot(EquipmentSlot.OFFHAND, o.getOffhandItem());
                for (EquipmentSlot sl : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                    puppet.setItemSlot(sl, o.getItemBySlot(sl));
                    o.setItemSlot(sl, ItemStack.EMPTY);
                }
                refreshGear();
            }
            return true;
        }
        return false;
    }

    private static void openInventory(Minecraft mc) {
        try {
            for (EquipmentSlot sl : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                owner.setItemSlot(sl, puppet.getItemBySlot(sl));
            }
            Object screen = Class.forName("net.minecraft.client.gui.screens.inventory.InventoryScreen")
                    .getConstructor(net.minecraft.world.entity.player.Player.class).newInstance(owner);
            invWasOpen = true;
            invOpenCheck = 2;
            invClosedBy = "";
            mc.gui.setScreen((net.minecraft.client.gui.screens.Screen) screen);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            invWasOpen = false;
            mc.gui.hud.setOverlayMessage(Component.literal("Inventory could not open: " + e.getClass().getSimpleName()), false);
        }
    }

    public static boolean keepAlive(Object e) {
        if (e != owner || owner == null) return false;
        if (invWasOpen) return true;
        var scr = Minecraft.getInstance().gui.screen(); // the game's sign editor also closes itself for a dead player
        return scr != null && scr.getClass().getSimpleName().endsWith("SignEditScreen");
    }

    /** Inventory clicks while dead stay on your computer: the server never gets container packets from a dead player. */
    public static boolean keepContainerLocal(net.minecraft.network.protocol.Packet<?> packet) {
        if (!invWasOpen && invCooldown <= 0) return false;
        String n = packet.getClass().getSimpleName();
        return n.startsWith("ServerboundContainer") || n.startsWith("ServerboundPlaceRecipe") || n.startsWith("ServerboundRecipeBook");
    }

    /** One time: move the return key from "unbound" to R for existing installs. */
    private static void migrateReturnKey(Minecraft mc) {
        if (DeathCamConfig.returnKeyDefaulted || returnKey == null) return;
        DeathCamConfig.returnKeyDefaulted = true;
        try {
            if (returnKey.isUnbound()) {
                returnKey.setKey(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_R));
                KeyMapping.resetMapping();
                mc.options.save();
            }
            DeathCamConfig.save();
        } catch (RuntimeException ignored) { }
    }

    /** Left click on a ghost you placed: remove it and give the item back. Returns true if one was picked up. */
    private static boolean pickUpGhost(Minecraft mc) {
        if (ghostIds.isEmpty()) return false;
        Integer bestId = null;
        // vanilla: what the crosshair is on
        if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr && ghostIds.contains(ehr.getEntity().getId())
                && puppet.getEyePosition().distanceToSqr(ehr.getLocation()) <= 9.0) {
            bestId = ehr.getEntity().getId();
        }
        if (bestId == null) {
            Vec3 eye = puppet.getEyePosition();
            Vec3 end = eye.add(puppet.getViewVector(1.0F).scale(3.0)); // survival attack reach, exact box
            double best = Double.MAX_VALUE;
            for (int id : ghostIds) {
                Entity e = mc.level.getEntity(id);
                if (e == null) continue;
                var hit = e.getBoundingBox().clip(eye, end);
                if (hit.isPresent()) {
                    double d = eye.distanceToSqr(hit.get());
                    if (d < best
                            && mc.level.clip(new ClipContext(eye, hit.get(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, puppet)).getType() == HitResult.Type.MISS) {
                        best = d; bestId = id;
                    }
                }
            }
        }
        if (bestId == null) return false;
        Entity target = mc.level.getEntity(bestId);
        Vec3 at = target == null ? null : target.position(); // a crystal explodes from its own position, like vanilla
        ghostIds.remove(bestId);
        ghostCrystalPos.remove(bestId);
        ItemStack back = ghostItems.remove(bestId);
        mc.level.removeEntity(bestId, Entity.RemovalReason.DISCARDED);
        startSwing();
        if (back != null && back.is(Items.END_CRYSTAL) && at != null) {
            explodeLocally(mc, at, 6.0); // hitting an end crystal sets it off, like vanilla
            return true;
        }
        if (back != null) giveBack(back);
        return true;
    }

    /** Right click with an empty bucket: turn a water or lava source block into a full bucket (local only). */
    private static void scoopBucket(Minecraft mc, ItemStack held) {
        Vec3 eye = puppet.getEyePosition();
        Vec3 end = eye.add(puppet.getViewVector(1.0F).scale(4.5));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.SOURCE_ONLY, puppet));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        boolean water = state.is(Blocks.WATER);
        if (!(water || state.is(Blocks.LAVA)) || !state.getFluidState().isSource()) return;

        BlockState air = Blocks.AIR.defaultBlockState();
        mc.level.setBlock(pos, air, 11);
        recordEdit(pos, air); // so the server resending the area does not put the fluid back
        drainFlow(mc, pos, water ? Blocks.WATER : Blocks.LAVA); // the liquid that flowed from it disappears too

        sfx(water ? "BUCKET_FILL" : "BUCKET_FILL_LAVA", SoundSource.BLOCKS, 1.0F, 1.0F, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        ItemStack filled = new ItemStack(water ? Items.WATER_BUCKET : Items.LAVA_BUCKET);
        int slot = owner.getInventory().getSelectedSlot();
        if (held.getCount() <= 1) {
            owner.getInventory().setItem(slot, filled);
            if (puppet != null) puppet.getInventory().setItem(slot, filled);
        } else {
            held.shrink(1);
            giveBack(filled);
        }
        placeCooldown = 4;
        startSwing();
    }

    /**
     * After a source is scooped up, the liquid that flowed out of it goes away too. Everything connected to the spot
     * through the same flowing liquid is removed, unless it touches another source, which keeps it alive.
     */
    private static void drainFlow(Minecraft mc, BlockPos origin, Block fluid) {
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        HashSet<BlockPos> seen = new HashSet<>();
        ArrayList<BlockPos> flowing = new ArrayList<>();
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            BlockPos n = origin.relative(d).immutable();
            if (seen.add(n)) queue.add(n);
        }
        while (!queue.isEmpty()) {
            if (seen.size() > 3000) return; // too big to be sure: leave it alone
            BlockPos p = queue.poll();
            BlockState st = mc.level.getBlockState(p);
            if (!st.is(fluid)) continue;
            if (st.getValue(BlockStateProperties.LEVEL) == 0) return; // another source feeds this liquid
            flowing.add(p);
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos n = p.relative(d).immutable();
                if (seen.add(n)) queue.add(n);
            }
        }
        // the flow recedes from its far ends back toward the source, one ring at a time (see tickDrain)
        java.util.TreeMap<Integer, ArrayList<BlockPos>> rings = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        for (BlockPos p : flowing) rings.computeIfAbsent(Math.abs(p.getX() - origin.getX()) + Math.abs(p.getY() - origin.getY()) + Math.abs(p.getZ() - origin.getZ()), k -> new ArrayList<>()).add(p);
        if (!rings.isEmpty()) drains.add(new Drain(fluid, new ArrayList<>(rings.values())));
    }

    private static final class Drain {
        final Block fluid; final ArrayList<ArrayList<BlockPos>> rings; int timer;
        Drain(Block fluid, ArrayList<ArrayList<BlockPos>> rings) { this.fluid = fluid; this.rings = rings; this.timer = 1; }
    }
    private static final ArrayList<Drain> drains = new ArrayList<>();

    private static void tickDrain(Minecraft mc) {
        if (drains.isEmpty()) return;
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int i = drains.size() - 1; i >= 0; i--) {
            Drain dr = drains.get(i);
            if (--dr.timer > 0) continue;
            dr.timer = dr.fluid == Blocks.WATER ? 5 : 30; // vanilla flow speed
            ArrayList<BlockPos> ring = dr.rings.remove(0);
            for (BlockPos p : ring) {
                BlockState st = mc.level.getBlockState(p);
                if (!st.is(dr.fluid) || st.getValue(BlockStateProperties.LEVEL) == 0) continue; // changed meanwhile, or a source now
                mc.level.setBlock(p, air, 11);
                recordEdit(p, air);
            }
            if (dr.rings.isEmpty()) drains.remove(i);
        }
    }

    /** Puts an item into your local inventory and mirrors the change onto the ghost body's hotbar copy. */
    private static void giveBack(ItemStack stack) {
        if (owner == null) return;
        owner.getInventory().add(stack);
        if (!stack.isEmpty() && puppet != null && Minecraft.getInstance().level != null) throwStack(Minecraft.getInstance(), stack); // no room: it drops
        if (puppet == null) return;
        var from = owner.getInventory();
        var to = puppet.getInventory();
        for (int i = 0; i < 36 && i < from.getContainerSize(); i++) to.setItem(i, from.getItem(i));
    }

    // ---- block drops: broken blocks drop an item that only you can see and pick up ------------------------------
    private static final int LOOT_ID_BASE = -700000;
    private static final int MAX_LOOT = 120;
    private static final java.util.ArrayDeque<ItemEntity> loot = new java.util.ArrayDeque<>();
    private static int lootSeq;

    /** What a block drops. The client has no loot tables, so this covers the common cases by hand. Null means nothing. */
    private static ItemStack dropFor(BlockState st, java.util.Random r) {
        Block b = st.getBlock();
        if (b == Blocks.BEDROCK || b == Blocks.GLASS || b == Blocks.ICE || b == Blocks.SPAWNER) return null;
        if (st.is(BlockTags.LEAVES) || st.is(BlockTags.REPLACEABLE) || st.is(BlockTags.FIRE)) return null;
        if (b == Blocks.STONE) return new ItemStack(Items.COBBLESTONE);
        if (b == Blocks.DEEPSLATE) return new ItemStack(Items.COBBLED_DEEPSLATE);
        if (b == Blocks.GRASS_BLOCK || b == Blocks.PODZOL || b == Blocks.MYCELIUM || b == Blocks.FARMLAND
                || b == Blocks.DIRT_PATH || b == Blocks.ROOTED_DIRT) return new ItemStack(Items.DIRT);
        if (b == Blocks.COAL_ORE || b == Blocks.DEEPSLATE_COAL_ORE) return new ItemStack(Items.COAL);
        if (b == Blocks.IRON_ORE || b == Blocks.DEEPSLATE_IRON_ORE) return new ItemStack(Items.RAW_IRON);
        if (b == Blocks.GOLD_ORE || b == Blocks.DEEPSLATE_GOLD_ORE) return new ItemStack(Items.RAW_GOLD);
        if (b == Blocks.COPPER_ORE || b == Blocks.DEEPSLATE_COPPER_ORE) return new ItemStack(Items.RAW_COPPER, 2 + r.nextInt(4));
        if (b == Blocks.DIAMOND_ORE || b == Blocks.DEEPSLATE_DIAMOND_ORE) return new ItemStack(Items.DIAMOND);
        if (b == Blocks.EMERALD_ORE || b == Blocks.DEEPSLATE_EMERALD_ORE) return new ItemStack(Items.EMERALD);
        if (b == Blocks.LAPIS_ORE || b == Blocks.DEEPSLATE_LAPIS_ORE) return new ItemStack(Items.LAPIS_LAZULI, 4 + r.nextInt(6));
        if (b == Blocks.REDSTONE_ORE || b == Blocks.DEEPSLATE_REDSTONE_ORE) return new ItemStack(Items.REDSTONE, 4 + r.nextInt(2));
        net.minecraft.world.item.Item item = b.asItem();
        if (item == Items.AIR) return null;
        return new ItemStack(item);
    }

    private static ItemStack dropTool; // the tool that broke the block being dropped (enchantments change the drops); null for explosions

    private static boolean controlDown() {
        try { return (Boolean) net.minecraft.client.gui.screens.Screen.class.getMethod("hasControlDown").invoke(null); }
        catch (ReflectiveOperationException | RuntimeException e) { return false; }
    }

    /** The drop key: throws one item (or the whole stack) of the slot you hold, the way vanilla does. */
    private static void dropHeld(Minecraft mc, boolean whole) {
        ItemStack held = owner.getMainHandItem();
        if (held.isEmpty()) return;
        ItemStack thrown = held.split(whole ? held.getCount() : 1);
        if (held.isEmpty()) owner.getInventory().setItem(owner.getInventory().getSelectedSlot(), ItemStack.EMPTY);
        throwStack(mc, thrown);
        startSwing();
        var from = owner.getInventory();
        var to = puppet.getInventory();
        for (int i = 0; i < 36 && i < from.getContainerSize(); i++) to.setItem(i, from.getItem(i));
    }

    /** Throws a stack from your eyes with vanilla's velocity; it cannot be picked up again for two seconds. */
    private static void throwStack(Minecraft mc, ItemStack stack) {
        if (mc.level == null || puppet == null || stack.isEmpty()) return;
        try {
            ItemEntity drop = new ItemEntity(mc.level, puppet.getX(), puppet.getEyeY() - 0.3, puppet.getZ(), stack);
            drop.setPickUpDelay(40);
            float xr = puppet.getXRot() * ((float) Math.PI / 180F), yr = puppet.getYRot() * ((float) Math.PI / 180F);
            float angle = (float) (Math.random() * Math.PI * 2.0), spread = 0.02F * (float) Math.random();
            drop.setDeltaMovement(-Math.sin(yr) * Math.cos(xr) * 0.3 + Math.cos(angle) * spread,
                    -Math.sin(xr) * 0.3 + 0.1 + (Math.random() - Math.random()) * 0.1,
                    Math.cos(yr) * Math.cos(xr) * 0.3 + Math.sin(angle) * spread);
            drop.setId(LOOT_ID_BASE - (lootSeq++ % 100000));
            mc.level.addEntity(drop);
            loot.add(drop);
            while (loot.size() > MAX_LOOT) {
                ItemEntity old = loot.poll();
                mc.level.removeEntity(old.getId(), Entity.RemovalReason.DISCARDED);
            }
        } catch (RuntimeException ignored) { }
    }

    /** Merges dropped stacks that lie close together (vanilla: within half a block), up to the stack limit. */
    private static void mergeLoot(Minecraft mc) {
        ItemEntity[] all = loot.toArray(new ItemEntity[0]);
        for (int i = 0; i < all.length; i++) {
            ItemEntity a = all[i];
            for (int j = i + 1; j < all.length && !a.isRemoved(); j++) {
                ItemEntity b = all[j];
                if (b.isRemoved() || Math.abs(a.getX() - b.getX()) >= 0.5 || Math.abs(a.getZ() - b.getZ()) >= 0.5 || Math.abs(a.getY() - b.getY()) >= 0.5) continue;
                ItemStack sa = a.getItem(), sb = b.getItem();
                if (!ItemStack.isSameItemSameComponents(sa, sb)) continue;
                int room = sa.getMaxStackSize() - sa.getCount();
                if (room <= 0) break;
                int move = Math.min(room, sb.getCount());
                a.setItem(sa.copyWithCount(sa.getCount() + move));
                if (move >= sb.getCount()) {
                    mc.level.removeEntity(b.getId(), Entity.RemovalReason.DISCARDED);
                    loot.remove(b);
                } else {
                    b.setItem(sb.copyWithCount(sb.getCount() - move));
                }
            }
        }
    }

    private static ItemStack namedItem(String path, int count) {
        return BuiltInRegistries.ITEM.getOptional(Identifier.fromNamespaceAndPath("minecraft", path)).map(i -> new ItemStack(i, count)).orElse(ItemStack.EMPTY);
    }

    /**
     * Vanilla leaf drops. Each of these is rolled on its own, so one leaf can give a sapling and sticks together:
     * sapling 1/20 (jungle 1/40, mangrove: propagule), sticks 2%, oak and dark oak apples 0.5%; Fortune raises all
     * of them. Silk Touch and shears give the leaf block itself.
     */
    private static java.util.List<ItemStack> leafDrops(BlockState st, ItemStack tool, java.util.Random r) {
        ArrayList<ItemStack> out = new ArrayList<>();
        Block b = st.getBlock();
        String p = BuiltInRegistries.BLOCK.getKey(b).getPath();
        if (enchLevel(tool, "silk_touch") > 0 || tool.is(Items.SHEARS)) {
            out.add(new ItemStack(b.asItem()));
            return out;
        }
        int f = Math.min(enchLevel(tool, "fortune"), 3);
        boolean jungle = p.equals("jungle_leaves");
        double sapling = jungle ? new double[] {0.025, 0.02778, 0.03125, 0.04167}[f] : new double[] {0.05, 0.0625, 0.0833, 0.1}[f];
        if (!p.equals("azalea_leaves") && !p.equals("flowering_azalea_leaves") && r.nextDouble() < sapling) {
            ItemStack s = p.equals("mangrove_leaves") ? namedItem("mangrove_propagule", 1) : namedItem(p.replace("_leaves", "_sapling"), 1);
            if (s != null && !s.isEmpty()) out.add(s);
        }
        if (r.nextDouble() < new double[] {0.02, 0.0222, 0.025, 0.0333}[f]) out.add(new ItemStack(Items.STICK, 1 + r.nextInt(2)));
        if ((p.equals("oak_leaves") || p.equals("dark_oak_leaves")) && r.nextDouble() < new double[] {0.005, 0.0056, 0.00625, 0.0083}[f]) {
            out.add(new ItemStack(Items.APPLE));
        }
        return out;
    }

    // ---- leaf decay: leaves with no log within six blocks rot away on their own, like vanilla ---------------------
    private static final ArrayList<long[]> decaying = new ArrayList<>(); // {packed position, ticks left}

    private static boolean leafSupported(Minecraft mc, BlockPos start) {
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        java.util.HashSet<BlockPos> seen = new java.util.HashSet<>();
        java.util.HashMap<BlockPos, Integer> dist = new java.util.HashMap<>();
        queue.add(start);
        seen.add(start);
        dist.put(start, 0);
        while (!queue.isEmpty()) {
            BlockPos cur = queue.poll();
            int d = dist.get(cur);
            for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
                BlockPos n = cur.relative(dir);
                if (!seen.add(n)) continue;
                BlockState ns = mc.level.getBlockState(n);
                if (ns.is(BlockTags.LOGS)) return d + 1 <= 6;
                if (ns.is(BlockTags.LEAVES) && d + 1 < 6) { dist.put(n, d + 1); queue.add(n); }
            }
        }
        return false;
    }

    /** A log was removed: find the leaves around it that lost their tree and set them to decay over the next few seconds. */
    private static void scheduleLeafDecay(Minecraft mc, BlockPos log) {
        if (mc.level == null || decaying.size() > 600) return;
        for (int dx = -6; dx <= 6; dx++) for (int dy = -6; dy <= 6; dy++) for (int dz = -6; dz <= 6; dz++) {
            BlockPos p = log.offset(dx, dy, dz);
            BlockState st = mc.level.getBlockState(p);
            if (!st.is(BlockTags.LEAVES)) continue;
            if (st.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT) && st.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) continue;
            decaying.add(new long[] { p.asLong(), 40 + (long) (Math.random() * 400) });
        }
    }

    private static void tickLeafDecay(Minecraft mc) {
        if (decaying.isEmpty() || mc.level == null) return;
        int budget = 8;
        for (int i = decaying.size() - 1; i >= 0; i--) {
            long[] e = decaying.get(i);
            if (--e[1] > 0) continue;
            decaying.remove(i);
            if (budget-- <= 0) { decaying.add(new long[] { e[0], 5 }); continue; }
            BlockPos p = BlockPos.of(e[0]);
            if (!mc.level.hasChunkAt(p)) continue;
            BlockState st = mc.level.getBlockState(p);
            if (!st.is(BlockTags.LEAVES) || leafSupported(mc, p)) continue; // already gone, or another tree holds it
            if (st.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT) && st.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) continue;
            mc.level.destroyBlock(p, false);
            dropBlock(mc, p, st, false, 0.0);
            recordEdit(p, mc.level.getBlockState(p));
        }
    }

    /** Drops that depend on the tool: Silk Touch, Fortune, shears on leaves, saplings, flint. Null means "no special rule". */
    private static ItemStack toolDrop(BlockState st, ItemStack tool, java.util.Random r) {
        Block b = st.getBlock();
        String p = BuiltInRegistries.BLOCK.getKey(b).getPath();
        int fortune = enchLevel(tool, "fortune");
        boolean silk = enchLevel(tool, "silk_touch") > 0;
        if (b == Blocks.BEDROCK || b == Blocks.SPAWNER) return ItemStack.EMPTY;
        if (st.is(BlockTags.LEAVES)) {
            if (silk || tool.is(Items.SHEARS)) return new ItemStack(b.asItem());
            int f = Math.min(fortune, 3);
            if (!p.equals("mangrove_leaves") && !p.equals("azalea_leaves") && !p.equals("flowering_azalea_leaves")
                    && r.nextDouble() < new double[] {0.05, 0.0625, 0.0833, 0.1}[f]) return namedItem(p.replace("_leaves", "_sapling"), 1);
            if (r.nextDouble() < new double[] {0.02, 0.0222, 0.025, 0.0333}[f]) return new ItemStack(Items.STICK, 1 + r.nextInt(2));
            if ((p.equals("oak_leaves") || p.equals("dark_oak_leaves")) && r.nextDouble() < new double[] {0.005, 0.0056, 0.00625, 0.0083}[f]) return new ItemStack(Items.APPLE);
            return ItemStack.EMPTY;
        }
        if (silk && b != Blocks.FARMLAND && b != Blocks.DIRT_PATH && b.asItem() != Items.AIR) return new ItemStack(b.asItem());
        if (b == Blocks.GRAVEL) return r.nextDouble() < new double[] {0.1, 0.14, 0.25, 1.0}[Math.min(fortune, 3)] ? new ItemStack(Items.FLINT) : new ItemStack(Items.GRAVEL);
        if (b == Blocks.CLAY) return new ItemStack(Items.CLAY_BALL, 4);
        if (b == Blocks.GLOWSTONE) return new ItemStack(Items.GLOWSTONE_DUST, Math.min(4, 2 + r.nextInt(3) + fortune));
        if (b == Blocks.MELON) return new ItemStack(Items.MELON_SLICE, Math.min(9, 3 + r.nextInt(5) + fortune));
        if (b == Blocks.BOOKSHELF) return new ItemStack(Items.BOOK, 3);
        if (b == Blocks.SEA_LANTERN) return new ItemStack(Items.PRISMARINE_CRYSTALS, Math.min(5, 2 + r.nextInt(2) + fortune));
        if (fortune > 0) { // vanilla ore formula: the count is multiplied by 1 plus a random bonus of up to the level
            int mult = 1 + Math.max(0, r.nextInt(fortune + 2) - 1);
            if (b == Blocks.COAL_ORE || b == Blocks.DEEPSLATE_COAL_ORE) return new ItemStack(Items.COAL, mult);
            if (b == Blocks.DIAMOND_ORE || b == Blocks.DEEPSLATE_DIAMOND_ORE) return new ItemStack(Items.DIAMOND, mult);
            if (b == Blocks.EMERALD_ORE || b == Blocks.DEEPSLATE_EMERALD_ORE) return new ItemStack(Items.EMERALD, mult);
            if (b == Blocks.IRON_ORE || b == Blocks.DEEPSLATE_IRON_ORE) return new ItemStack(Items.RAW_IRON, mult);
            if (b == Blocks.GOLD_ORE || b == Blocks.DEEPSLATE_GOLD_ORE) return new ItemStack(Items.RAW_GOLD, mult);
            if (b == Blocks.COPPER_ORE || b == Blocks.DEEPSLATE_COPPER_ORE) return new ItemStack(Items.RAW_COPPER, (2 + r.nextInt(4)) * mult);
            if (b == Blocks.LAPIS_ORE || b == Blocks.DEEPSLATE_LAPIS_ORE) return new ItemStack(Items.LAPIS_LAZULI, (4 + r.nextInt(6)) * mult);
            if (b == Blocks.REDSTONE_ORE || b == Blocks.DEEPSLATE_REDSTONE_ORE) return new ItemStack(Items.REDSTONE, 4 + r.nextInt(2) + r.nextInt(fortune + 1));
        }
        return null;
    }

    private static void spawnLoot(Minecraft mc, double x, double y, double z, ItemStack stack) {
        try {
            ItemEntity drop = new ItemEntity(mc.level, x, y, z, stack);
            drop.setPickUpDelay(10);
            drop.setId(LOOT_ID_BASE - (lootSeq++ % 100000));
            mc.level.addEntity(drop);
            loot.add(drop);
            while (loot.size() > MAX_LOOT) {
                ItemEntity old = loot.poll();
                mc.level.removeEntity(old.getId(), Entity.RemovalReason.DISCARDED);
            }
        } catch (RuntimeException ignored) { }
    }

    /** Spawns a local-only item drop that moves with the game's own item physics (gravity, drag, bounce on blocks). */
    private static void dropBlock(Minecraft mc, BlockPos pos, BlockState st, boolean explosion, double power) {
        // Drops must still spawn even when the local inventory is unavailable.
        // Pickup is handled separately by tickLoot/canReceiveItems().
        if (mc.level == null) return;
        try {
            java.util.Random r = new java.util.Random();
            if (explosion && r.nextDouble() > 1.0 / Math.max(1.0, power)) return; // vanilla: only 1 in <power> blocks drops
            if (explosion && st.getBlock() == Blocks.TNT) return;
            if (st.is(BlockTags.LOGS)) scheduleLeafDecay(mc, pos); // leaves that lose their tree start to decay
            if (st.is(BlockTags.LEAVES)) { // leaves can drop several things at once: sapling, sticks and (oak) apples
                for (ItemStack leafItem : leafDrops(st, dropTool == null ? ItemStack.EMPTY : dropTool, r)) {
                    spawnLoot(mc, pos.getX() + 0.5 + (r.nextDouble() - 0.5) * 0.5, pos.getY() + 0.375 + (r.nextDouble() - 0.5) * 0.5,
                            pos.getZ() + 0.5 + (r.nextDouble() - 0.5) * 0.5, leafItem);
                }
                return;
            }
            if (st.getBlock() instanceof net.minecraft.world.level.block.FlowerPotBlock && st.getBlock() != Blocks.FLOWER_POT) { // a potted plant: the pot and the plant
                double px = pos.getX() + 0.5, py = pos.getY() + 0.375, pz = pos.getZ() + 0.5;
                spawnLoot(mc, px, py, pz, new ItemStack(Items.FLOWER_POT));
                Object content = null;
                for (String m : new String[] { "getPotted", "getContent" }) {
                    try { content = st.getBlock().getClass().getMethod(m).invoke(st.getBlock()); break; } catch (ReflectiveOperationException ignored) { }
                }
                if (content instanceof Block cb && cb.asItem() != Items.AIR) spawnLoot(mc, px, py, pz, new ItemStack(cb.asItem()));
                return;
            }
            ItemStack stack = null;
            if (dropTool != null) stack = toolDrop(st, dropTool, r);
            if (stack == null) stack = dropFor(st, r);
            if (stack == null || stack.isEmpty()) return;
            ItemEntity drop = new ItemEntity(mc.level, pos.getX() + 0.5 + (r.nextDouble() - 0.5) * 0.5,
                    pos.getY() + 0.5 + (r.nextDouble() - 0.5) * 0.5 - 0.125, pos.getZ() + 0.5 + (r.nextDouble() - 0.5) * 0.5, stack);
            drop.setPickUpDelay(10);
            drop.setId(LOOT_ID_BASE - (lootSeq++ % 100000));
            mc.level.addEntity(drop);
            loot.add(drop);
            while (loot.size() > MAX_LOOT) {
                ItemEntity old = loot.poll();
                mc.level.removeEntity(old.getId(), Entity.RemovalReason.DISCARDED);
            }
        } catch (RuntimeException ignored) { }
    }

    /** Picks up nearby drops (vanilla's pickup box) into your local inventory and clears the ones that despawned. */
    private static void tickLoot(Minecraft mc) {
        if (loot.isEmpty()) return;
        if (mc.level.getGameTime() % 5 == 0) mergeLoot(mc);
        boolean can = canReceiveItems() && puppet != null;
        net.minecraft.world.phys.AABB box = can ? puppet.getBoundingBox().inflate(1.0, 0.5, 1.0) : null;
        java.util.Iterator<ItemEntity> it = loot.iterator();
        while (it.hasNext()) {
            ItemEntity e = it.next();
            if (e.isRemoved() || e.getAge() >= 6000) { // picked up elsewhere or five minutes old
                mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
                it.remove();
                continue;
            }
            boolean fireproof = pathOf(e.getItem()).startsWith("netherite_") || e.getItem().is(Items.NETHER_STAR);
            if (e.getY() < -128.0 || (!fireproof && (e.isInLava() || mc.level.getFluidState(e.blockPosition()).is(FluidTags.LAVA)
                    || mc.level.getFluidState(BlockPos.containing(e.getX(), e.getY() - 0.25, e.getZ())).is(FluidTags.LAVA)))) { // void and lava destroy items
                if (e.getY() >= -128.0) {
                    mc.level.playLocalSound(e.getX(), e.getY(), e.getZ(), SoundEvents.GENERIC_BURN, SoundSource.AMBIENT, 0.4F, 2.0F + (float) Math.random() * 0.4F, false);
                    mc.level.addParticle(ParticleTypes.LARGE_SMOKE, e.getX(), e.getY() + 0.2, e.getZ(), 0.0, 0.05, 0.0);
                }
                mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
                it.remove();
                continue;
            }
            if (!can || e.hasPickUpDelay() || !e.getBoundingBox().intersects(box)) continue;
            ItemStack stack = e.getItem();
            int before = stack.getCount();
            giveLocal(stack);
            if (stack.getCount() != before) {
                mc.level.playLocalSound(e.getX(), e.getY(), e.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F,
                        (float) ((Math.random() - Math.random()) * 1.4 + 2.0), false);
            }
            if (stack.isEmpty()) {
                mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
                it.remove();
            }
        }
    }

    // ---- killing mobs: they play the game's hurt and death animation, then drop their items and experience ----------
    // The mobs are the server's, so none of this reaches the server: the mob is only changed on your screen, and it is
    // put back the way it was when Second Chance ends.
    private static final class MobState {
        LivingEntity mob;
        float original;      // its real health
        float health;        // health on your screen
        float absorb;        // absorption hearts from a Totem of Undying
        int absorbTicks, regenTicks; // what is left of the totem's Absorption and Regeneration II
        int hitCooldown;     // ticks before it can be hit again (vanilla: 10)
        int dyingTicks = -1; // counts up once it is dead
        int burnTicks;       // Fire Aspect: burns for 1 damage a second
    }
    private static final Map<Integer, MobState> mobs = new HashMap<>();
    private static final ArrayList<net.minecraft.world.entity.ExperienceOrb> orbs = new ArrayList<>();
    private static final java.util.Random mobRandom = new java.util.Random();

    private static int toolTier(String p) {
        if (p.startsWith("wooden_")) return 0;
        if (p.startsWith("golden_")) return 0;
        if (p.startsWith("stone_")) return 1;
        if (p.startsWith("iron_")) return 2;
        if (p.startsWith("diamond_")) return 3;
        if (p.startsWith("netherite_")) return 4;
        return 0;
    }

    /** Vanilla melee damage of what you hold (the attribute table of the weapons). */
    private static double weaponDamage(ItemStack stack) {
        try { // the item's own attack-damage modifiers are exact for every weapon; the table below is the fallback
            double[] add = {0.0};
            boolean[] found = {false};
            if (!stack.isEmpty()) stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (attribute.equals(Attributes.ATTACK_DAMAGE) && modifier.operation() == AttributeModifier.Operation.ADD_VALUE) { add[0] += modifier.amount(); found[0] = true; }
            });
            if (found[0]) return 1.0 + add[0];
        } catch (RuntimeException ignored) { }
        String p = pathOf(stack);
        int t = toolTier(p);
        if (p.endsWith("_sword")) return new double[] {4, 5, 6, 7, 8}[t];
        if (p.endsWith("_axe")) return new double[] {7, 9, 9, 9, 10}[t] - (p.startsWith("wooden_") || p.startsWith("golden_") ? 0 : 0);
        if (p.endsWith("_pickaxe")) return new double[] {2, 3, 4, 5, 6}[t];
        if (p.endsWith("_shovel")) return new double[] {2.5, 3.5, 4.5, 5.5, 6.5}[t];
        if (p.endsWith("_hoe")) return 1.0;
        if (p.equals("trident")) return 9.0;
        if (p.equals("mace")) return 6.0;
        return 1.0;
    }

    private static int slimeSize(LivingEntity mob) {
        try { return (Integer) mob.getClass().getMethod("getSize").invoke(mob); } catch (ReflectiveOperationException | RuntimeException e) { return 1; }
    }

    private static void setMobField(Object o, String name, Object value) {
        try {
            java.lang.reflect.Field fld = LivingEntity.class.getDeclaredField(name);
            fld.setAccessible(true);
            if (value instanceof Integer i) fld.setInt(o, i); else if (value instanceof Boolean b) fld.setBoolean(o, b);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    /** What a mob drops. The client has no loot tables, so the common mobs are listed by hand. */
    private static void mobDrops(Minecraft mc, LivingEntity mob) {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        boolean baby = mob.isBaby();
        java.util.ArrayList<ItemStack> out = new java.util.ArrayList<>();
        java.util.Random r = mobRandom;
        switch (id) {
            case "zombie", "husk", "drowned", "zombie_villager" -> out.add(new ItemStack(Items.ROTTEN_FLESH, r.nextInt(3)));
            case "zombified_piglin" -> { out.add(new ItemStack(Items.ROTTEN_FLESH, r.nextInt(2))); out.add(new ItemStack(Items.GOLD_NUGGET, r.nextInt(2))); }
            case "skeleton", "stray" -> { out.add(new ItemStack(Items.BONE, r.nextInt(3))); out.add(new ItemStack(Items.ARROW, r.nextInt(3))); }
            case "wither_skeleton" -> { out.add(new ItemStack(Items.BONE, r.nextInt(3))); out.add(new ItemStack(Items.COAL, r.nextInt(2))); }
            case "creeper" -> out.add(new ItemStack(Items.GUNPOWDER, r.nextInt(3)));
            case "spider", "cave_spider" -> { out.add(new ItemStack(Items.STRING, r.nextInt(3))); if (id.equals("spider") && r.nextInt(3) == 0) out.add(new ItemStack(Items.SPIDER_EYE)); }
            case "enderman" -> out.add(new ItemStack(Items.ENDER_PEARL, r.nextInt(2)));
            case "blaze" -> out.add(new ItemStack(Items.BLAZE_ROD, r.nextInt(2)));
            case "ghast" -> { out.add(new ItemStack(Items.GHAST_TEAR, r.nextInt(2))); out.add(new ItemStack(Items.GUNPOWDER, r.nextInt(3))); }
            case "witch" -> { out.add(new ItemStack(Items.STICK, r.nextInt(3))); out.add(new ItemStack(Items.GLOWSTONE_DUST, r.nextInt(3))); out.add(new ItemStack(Items.REDSTONE, r.nextInt(3))); }
            case "slime" -> { if (slimeSize(mob) == 1) out.add(new ItemStack(Items.SLIME_BALL, r.nextInt(3))); }
            case "magma_cube" -> { if (slimeSize(mob) > 1 && r.nextInt(4) == 0) out.add(new ItemStack(Items.MAGMA_CREAM)); }
            case "phantom" -> { if (r.nextInt(2) == 0) out.add(new ItemStack(Items.PHANTOM_MEMBRANE)); }
            case "guardian" -> { out.add(new ItemStack(Items.PRISMARINE_SHARD, r.nextInt(3))); }
            case "iron_golem" -> { out.add(new ItemStack(Items.IRON_INGOT, 3 + r.nextInt(3))); out.add(new ItemStack(Items.POPPY, r.nextInt(3))); }
            case "cow", "mooshroom" -> { if (!baby) { out.add(new ItemStack(Items.LEATHER, r.nextInt(3))); out.add(new ItemStack(Items.BEEF, 1 + r.nextInt(3))); } }
            case "pig" -> { if (!baby) out.add(new ItemStack(Items.PORKCHOP, 1 + r.nextInt(3))); }
            case "sheep" -> {
                if (!baby) {
                    out.add(new ItemStack(Items.MUTTON, 1 + r.nextInt(2)));
                    String color = "white";
                    try { color = String.valueOf(mob.getClass().getMethod("getColor").invoke(mob).getClass().getMethod("getName").invoke(mob.getClass().getMethod("getColor").invoke(mob))); } catch (ReflectiveOperationException | RuntimeException ignored) { }
                    var wool = BuiltInRegistries.ITEM.getOptional(Identifier.fromNamespaceAndPath("minecraft", color + "_wool"));
                    wool.ifPresent(item -> out.add(new ItemStack(item)));
                }
            }
            case "chicken" -> { if (!baby) { out.add(new ItemStack(Items.FEATHER, r.nextInt(3))); out.add(new ItemStack(Items.CHICKEN)); } }
            case "rabbit" -> { if (!baby) { out.add(new ItemStack(Items.RABBIT_HIDE, r.nextInt(2))); if (r.nextInt(2) == 0) out.add(new ItemStack(Items.RABBIT)); } }
            case "horse", "donkey", "mule" -> { if (!baby) out.add(new ItemStack(Items.LEATHER, r.nextInt(3))); }
            case "squid" -> out.add(new ItemStack(Items.INK_SAC, 1 + r.nextInt(3)));
            case "glow_squid" -> out.add(new ItemStack(Items.GLOW_INK_SAC, 1 + r.nextInt(3)));
            case "cod" -> out.add(new ItemStack(Items.COD));
            case "salmon" -> out.add(new ItemStack(Items.SALMON));
            case "pufferfish" -> out.add(new ItemStack(Items.PUFFERFISH));
            default -> { }
        }
        if (lootBonus > 0) for (ItemStack st : out) st.setCount(st.getCount() + r.nextInt(lootBonus + 1)); // Looting
        for (ItemStack st : out) {
            if (st.isEmpty()) continue;
            spawnLoot(mc, mob.getX(), mob.getY() + 0.3, mob.getZ(), st);
        }
        // experience: hostile mobs 5, adult animals and squid 1-3, babies and everything else none
        int xp = 0;
        net.minecraft.world.entity.MobCategory cat = mob.getType().getCategory();
        if (cat == net.minecraft.world.entity.MobCategory.MONSTER) xp = baby ? 12 : 5;
        else if (!baby && (cat == net.minecraft.world.entity.MobCategory.CREATURE || cat == net.minecraft.world.entity.MobCategory.WATER_CREATURE)) xp = 1 + r.nextInt(3);
        if (id.equals("slime")) xp = Math.max(0, slimeSize(mob));
        if (xp > 0) {
            try {
                var orb = new net.minecraft.world.entity.ExperienceOrb(mc.level, mob.getX(), mob.getY() + 0.3, mob.getZ(), xp);
                orb.setId(LOOT_ID_BASE - 100000 - (lootSeq++ % 100000));
                mc.level.addEntity(orb);
                orbs.add(orb);
            } catch (RuntimeException ignored) { }
        }
    }

    /** Hit the mob under your crosshair (reach 3 blocks). Returns true if a mob was hit, so the click is used up. */
    private static float preSwingScale = 1.0F; // attack charge read each tick before the click's swing resets it

    private static boolean attackMob(Minecraft mc, ItemStack held, Marker c) {
        if (mc.level == null || puppet == null || owner == null) return false;
        Vec3 eye = puppet.getEyePosition();
        Vec3 end = eye.add(puppet.getViewVector(1.0F).scale(3.0));
        BlockHitResult wall = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, puppet));
        double limit = wall.getType() == HitResult.Type.BLOCK ? eye.distanceToSqr(wall.getLocation()) : Double.MAX_VALUE;
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.level.getEntities(puppet, new AABB(eye, end).inflate(1.0))) {
            if (!(e instanceof LivingEntity le) || (e instanceof net.minecraft.world.entity.player.Player && !KillerDuel.owns(e)) || e == owner
                    || ghostIds.contains(e.getId()) || e.isRemoved()) continue;
            MobState known = mobs.get(e.getId());
            if (known != null && known.dyingTicks >= 0) continue;
            var hit = e.getBoundingBox().inflate(e.getPickRadius()).clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = eye.distanceToSqr(hit.get());
            if (d < bestD && d < limit) { bestD = d; best = le; }
        }
        if (best == null) return false;

        MobState st = mobs.computeIfAbsent(best.getId(), k -> {
            MobState m = new MobState();
            m.mob = (LivingEntity) mc.level.getEntity(k);
            m.original = m.mob.getHealth();
            m.health = m.original;
            return m;
        });
        float scale = preSwingScale; // the charge from before this attack restarts the recharge
        startSwing();
        resetAttackRecharge();
        if (st.hitCooldown > 0) return true; // vanilla: a mob ignores hits for half a second after being hurt

        double dmg = Math.max(0.0, weaponDamage(held) + 3.0 * effectLevel("strength") - 4.0 * effectLevel("weakness")) * (0.2 + scale * scale * 0.8);
        boolean crit = scale > 0.9F && fallDistance > 0.0 && !c.onGround() && !headUnderwater && !ghostSprintOnGround;
        if (crit) dmg *= 1.5;
        int sharp = enchLevel(held, "sharpness");
        if (sharp > 0) dmg += (0.5 * sharp + 0.5) * scale;
        boolean sprintHit = ghostSprintOnGround && scale > 0.9F;
        boolean sweep = !crit && !sprintHit && scale > 0.9F && c.onGround() && pathOf(held).endsWith("_sword");
        double baseDmg = dmg;
        sfx(sprintHit ? "PLAYER_ATTACK_KNOCKBACK" : crit ? "PLAYER_ATTACK_CRIT" : scale > 0.9F ? "PLAYER_ATTACK_STRONG" : "PLAYER_ATTACK_WEAK", 1.0F, 1.0F);
        if (crit) {
            for (int i = 0; i < 10; i++) {
                mc.level.addParticle(ParticleTypes.CRIT, best.getX() + (Math.random() - 0.5), best.getY() + best.getBbHeight() * 0.5 + Math.random() * 0.5,
                        best.getZ() + (Math.random() - 0.5), (Math.random() - 0.5) * 0.5, Math.random() * 0.5, (Math.random() - 0.5) * 0.5);
            }
        }
        if (KillerDuel.owns(best)) dmg = KillerDuel.reduce(best, dmg); // the rematch copy wears armor
        KillerDuel.provoke(best); // hit before the countdown ended: it starts fighting now
        takeDamage(st, (float) dmg);
        if (st.health <= 0.0F && KillerDuel.totem(best)) popTotem(st, best); // a held totem saves it
        st.hitCooldown = 10;
        double kb = 0.4 + (sprintHit ? 0.5 : 0.0) + 0.5 * enchLevel(held, "knockback"); // vanilla sprint hits add knockback
        if (sprintHit) ghostH = ghostH.scale(0.6);
        int fireAsp = enchLevel(held, "fire_aspect");
        if (fireAsp > 0) { st.burnTicks = 80 * fireAsp; best.setRemainingFireTicks(80 * fireAsp); }
        if (sweep) { // sword sweep: 1 damage (more with Sweeping Edge) to mobs next to the target
            int sl = enchLevel(held, "sweeping_edge");
            double sd = sl > 0 ? 1.0 + baseDmg * sl / (sl + 1.0) : 1.0;
            for (Entity o : mc.level.getEntities(puppet, best.getBoundingBox().inflate(1.0, 0.25, 1.0))) {
                if (!(o instanceof LivingEntity ol) || o == best || o == owner || o instanceof Player || ghostIds.contains(o.getId())
                        || o.isRemoved() || puppet.distanceToSqr(o) >= 9.0) continue;
                damageMob(mc, ol, sd);
            }
            sfx("PLAYER_ATTACK_SWEEP", 1.0F, 1.0F);
            // vanilla draws the slash one block in front of you, at body height, not on the target
            double yaw = Math.toRadians(puppet.getYRot());
            mc.level.addParticle(ParticleTypes.SWEEP_ATTACK, c.getX() - Math.sin(yaw), c.getY() + c.getBbHeight() * 0.5, c.getZ() + Math.cos(yaw), 0.0, 0.0, 0.0);
        }
        String wp = pathOf(held);
        damageItem(held, wp.endsWith("_sword") || wp.endsWith("_axe") || wp.equals("trident") || wp.equals("mace") ? 1 : 2);
        // knock it back from you, like vanilla (0.4)
        Vec3 away = best.position().subtract(c.position());
        double len = Math.sqrt(away.x * away.x + away.z * away.z);
        if (len > 1.0E-4) {
            Vec3 m = best.getDeltaMovement();
            best.setDeltaMovement(m.x / 2.0 + away.x / len * kb, Math.min(0.4, m.y / 2.0 + kb), m.z / 2.0 + away.z / len * kb);
        }
        if (st.health > 0.0F) {
            if (dmg > 0.0) best.handleEntityEvent((byte) 2); // the game's own red flash, hurt sound and walk shake (not when a shield took the hit)
        } else {
            best.handleEntityEvent((byte) 3); // the game's own death sound, then it falls over
            st.dyingTicks = 0;
            lootBonus = enchLevel(held, "looting");
            mobDrops(mc, best);
            lootBonus = 0;
        }
        return true;
    }

    private static void tickMobs(Minecraft mc) {
        if (mobs.isEmpty() && orbs.isEmpty()) return;
        java.util.Iterator<MobState> it = mobs.values().iterator();
        while (it.hasNext()) {
            MobState m = it.next();
            if (m.mob == null || m.mob.level() != mc.level) { it.remove(); continue; }
            if (m.hitCooldown > 0) m.hitCooldown--;
            if (m.absorbTicks > 0 && --m.absorbTicks == 0) m.absorb = 0.0F;
            if (m.regenTicks > 0 && m.dyingTicks < 0) { // Regeneration II: one health every 25 ticks
                m.regenTicks--;
                if (m.regenTicks % 25 == 0) m.health = Math.min(m.mob.getMaxHealth(), m.health + 1.0F);
            }
            if (m.burnTicks > 0 && m.dyingTicks < 0 && --m.burnTicks % 20 == 0) damageMob(mc, m.mob, 1.0);
            if (m.dyingTicks >= 0 && m.dyingTicks < 1000) { // (1000 = already gone: no more puffs)
                m.mob.setHealth(0.0F); // the server still says it is alive: keep it dead on your screen
                if (++m.dyingTicks >= 20) { // vanilla: after the fall-over, the puff of smoke and it is gone
                    m.mob.handleEntityEvent((byte) 60);
                    mc.level.removeEntity(m.mob.getId(), Entity.RemovalReason.KILLED);
                    m.dyingTicks = 1000; // gone; restored when Second Chance ends
                }
            }
        }
        if (!orbs.isEmpty() && puppet != null) {
            net.minecraft.world.phys.AABB box = puppet.getBoundingBox().inflate(0.5);
            java.util.Iterator<net.minecraft.world.entity.ExperienceOrb> oi = orbs.iterator();
            while (oi.hasNext()) {
                var orb = oi.next();
                if (orb.isRemoved()) { oi.remove(); continue; }
                if (!box.intersects(orb.getBoundingBox())) continue;
                if (owner != null) owner.giveExperiencePoints(orb.getValue());
                sfx("EXPERIENCE_ORB_PICKUP", SoundSource.PLAYERS, 0.1F, 0.5F * ((float) Math.random() - (float) Math.random()) * 0.7F + 1.8F,
                        orb.getX(), orb.getY(), orb.getZ());
                mc.level.removeEntity(orb.getId(), Entity.RemovalReason.DISCARDED);
                oi.remove();
            }
        }
    }

    /** Second Chance is over: every mob you hurt or killed on your screen is put back as the server has it. */
    private static void restoreMobs(Minecraft mc) {
        for (MobState m : mobs.values()) {
            try {
                LivingEntity mob = m.mob;
                if (mob == null || mc.level == null || mob.level() != mc.level || KillerDuel.owns(mob)) continue;
                if (mob.isRemoved()) {
                    try {
                        var unsetRemoved = Entity.class.getDeclaredMethod("unsetRemoved");
                        unsetRemoved.setAccessible(true);
                        unsetRemoved.invoke(mob);
                    } catch (ReflectiveOperationException ignored) { }
                    mc.level.addEntity(mob);
                }
                setMobField(mob, "deathTime", 0);
                setMobField(mob, "hurtTime", 0);
                setMobField(mob, "dead", false);
                mob.setHealth(m.original);
            } catch (RuntimeException ignored) { }
        }
        mobs.clear();
        if (mc.level != null) for (var orb : orbs) mc.level.removeEntity(orb.getId(), Entity.RemovalReason.DISCARDED);
        orbs.clear();
    }

    private static void clearLoot(Minecraft mc) {
        restoreMobs(mc);
        clearPhysics(mc);
        if (mc.level != null) for (ItemEntity e : loot) mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
        loot.clear();
    }

    private static void clearGhosts(Minecraft mc) {
        if (mc.level != null) {
            for (int id : ghostIds) mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
        }
        ghostIds.clear();
        ghostItems.clear();
        ghostCrystalPos.clear();
        clearLoot(mc);
        if (mc.level != null) {
            for (double[] t : primedTnt) mc.level.removeEntity((int) t[4], Entity.RemovalReason.DISCARDED);
        }
        primedTnt.clear();
        for (Shot shot : shots) if (shot.entity != null && mc.level != null) {
            mc.level.removeEntity(shot.entity.getId(), Entity.RemovalReason.DISCARDED);
        }
        shots.clear();
        removeHook(mc);
        leaveBoat();
        bowCharge = 0;
        drinkTicks = 0;
    }

    private static boolean tickErrorLogged;

    /**
     * Last line of defence: if anything in the per-tick code throws, log it once and leave freecam cleanly instead
     * of letting the exception crash the game (or repeat every tick).
     */
    private static void failSafe(Minecraft mc, RuntimeException e) {
        if (!tickErrorLogged) {
            tickErrorLogged = true;
            System.err.println("[deathcam] unexpected error, leaving freecam: " + e);
            e.printStackTrace();
        }
        try {
            stop(mc);
            reopenDeathScreenIfStuck(mc);
        } catch (RuntimeException ignored) {
            // nothing more we can do
        }
    }

    /**
     * Freecam ended on its own while you are still dead: put the death screen back, so you are never left with a dead
     * player, no screen and no buttons (just the empty hearts bar).
     */
    private static void reopenDeathScreenIfStuck(Minecraft mc) {
        if (mc.player != null && mc.player.isDeadOrDying() && mc.gui.screen() == null && camera == null && !otherModCamera(mc)) mc.gui.setScreen(null);
    }

    /** Another mod (an external Freecam mod, a replay camera) has its own entity in charge of the view: leave it alone. */
    private static boolean otherModCamera(Minecraft mc) {
        Entity e = mc.getCameraEntity();
        return e != null && mc.player != null && e != mc.player;
    }

    private static java.lang.reflect.Method extFreecamOff;
    private static boolean extFreecamLooked;

    /** Easy Freecam (if installed) keeps its own camera on while its toggle key is pressed, which freezes our view. Turn it off. */
    private static void offExternalFreecam(Minecraft mc) {
        if (!extFreecamLooked) {
            extFreecamLooked = true;
            try {
                extFreecamOff = Class.forName("dev.elpu7.easyFreecam.client.FreecamController").getMethod("disableImmediately", Minecraft.class);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        }
        if (extFreecamOff == null) return;
        try { extFreecamOff.invoke(null, mc); }
        catch (ReflectiveOperationException | RuntimeException e) { extFreecamOff = null; }
    }

    private static int stuckTicks;
    private static String lastLeaveReason = "";

    private static void leaveByItself(Minecraft mc, String why) {
        if (!why.equals(lastLeaveReason)) { // one line in latest.log saying why freecam ended, so a repeat bug can be traced
            lastLeaveReason = why;
            System.err.println("[deathcam] freecam ended by itself: " + why);
        }
        stop(mc);
        reopenDeathScreenIfStuck(mc);
    }

    private static boolean eatingAnim;
    private static java.lang.reflect.Method useFlagMethod;
    private static boolean useFlagLooked;

    /** LivingEntity#setLivingEntityFlag is protected; the "using an item" bit normally arrives from the server. */
    private static void setUseFlag(LivingEntity e, int bit, boolean on) {
        if (!useFlagLooked) {
            useFlagLooked = true;
            try {
                useFlagMethod = LivingEntity.class.getDeclaredMethod("setLivingEntityFlag", int.class, boolean.class);
                useFlagMethod.setAccessible(true);
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
        if (useFlagMethod == null) return;
        try { useFlagMethod.invoke(e, bit, on); } catch (ReflectiveOperationException | RuntimeException ignored) { useFlagMethod = null; }
    }

    /**
     * Puts the real player (first-person hand) and the ghost body (third person, sound, crumbs) into vanilla's
     * "using an item" state, so the game's own eating animation, sound and particles play for every food.
     */
    private static void setEatingAnimation(boolean on) {
        if (on == eatingAnim) return;
        eatingAnim = on;
        // Only the ghost body is really put into the using state: it plays the sounds and crumbs and raises its arm.
        // The real player is only put into it for the moment its hand is drawn (beginOwnerUse), because the game
        // swallows mouse clicks and sends a "release item" packet while the real player is using an item.
        for (LivingEntity e : new LivingEntity[] { puppet }) {
            if (e == null) continue;
            try {
                if (on) {
                    e.startUsingItem(InteractionHand.MAIN_HAND);
                    setUseFlag(e, 1, true);
                } else {
                    e.stopUsingItem();
                    setUseFlag(e, 1, false);
                    setUseFlag(e, 2, false);
                }
            } catch (RuntimeException ignored) { }
        }
    }

    private static int useElapsed, useDuration = 32;

    /**
     * The ghost body must never finish "using" the item on its own: vanilla would then consume the shared stack and
     * swap in the empty bottle itself, fighting our own handling (the hotbar flickers like a hologram, items vanish
     * twice). Every tick its remaining time is set to a little more than we need, so only this mod ends the use.
     */
    private static void keepPuppetUsing() {
        if (!eatingAnim || puppet == null) return;
        if (!useRemainingLooked) {
            useRemainingLooked = true;
            try {
                useRemainingField = LivingEntity.class.getDeclaredField("useItemRemaining");
                useRemainingField.setAccessible(true);
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
        if (useRemainingField == null) return;
        try { useRemainingField.setInt(puppet, Math.max(3, useDuration - useElapsed + 2)); }
        catch (ReflectiveOperationException | RuntimeException e) { useRemainingField = null; }
    }
    private static java.lang.reflect.Field useRemainingField;
    private static boolean useRemainingLooked, ownerUseOn;

    /** Called right before the first-person hand is drawn: the real player "uses" the item for this frame only. */
    public static boolean beginOwnerUse() {
        if (!eatingAnim || owner == null || ownerUseOn) return false;
        try {
            if (owner.isUsingItem()) return false;
            owner.startUsingItem(InteractionHand.MAIN_HAND);
            setUseFlag(owner, 1, true);
            if (!useRemainingLooked) {
                useRemainingLooked = true;
                try {
                    useRemainingField = LivingEntity.class.getDeclaredField("useItemRemaining");
                    useRemainingField.setAccessible(true);
                } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
            if (useRemainingField != null) {
                try { useRemainingField.setInt(owner, Math.max(1, useDuration - useElapsed)); }
                catch (ReflectiveOperationException | RuntimeException e) { useRemainingField = null; }
            }
            ownerUseOn = true;
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---- spectating: the first-person arm plays the spectated player's own animations ---------------------------
    private static boolean spectMirrorOn;
    private static ItemStack spectSavedMain = ItemStack.EMPTY;
    private static final java.util.HashMap<String, java.lang.reflect.Field> swingFields = new java.util.HashMap<>();
    private static boolean swingFieldsLooked;

    /**
     * Called right before the hand is drawn while spectating. For this frame only, the real player takes on what the
     * spectated player is doing: the item in their hand, their swing (punching, throwing XP bottles, placing) and
     * what they are using (eating, drinking, drawing a bow), so the game's own first-person animations play.
     */
    /** Second Chance, right before the hand is drawn: the player takes on the ghost body's swing state for this frame. */
    public static void mirrorPuppetSwing() {
        LocalPlayer o = owner;
        if (o == null || puppet == null) return;
        if (!swingFieldsLooked) {
            swingFieldsLooked = true;
            for (String n : new String[] { "swinging", "swingTime", "swingingArm", "attackAnim", "oAttackAnim" }) {
                try {
                    java.lang.reflect.Field f = LivingEntity.class.getDeclaredField(n);
                    f.setAccessible(true);
                    swingFields.put(n, f);
                } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
        }
        for (var f : swingFields.values()) {
            try { f.set(o, f.get(puppet)); } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
    }

    public static boolean beginSpectatorMirror() {
        var t = spectating;
        LocalPlayer o = owner;
        if (t == null || o == null || spectMirrorOn) return false;
        try {
            var inv = o.getInventory();
            int sel = inv.getSelectedSlot();
            spectSavedMain = inv.getItem(sel);
            inv.setItem(sel, sane(t.getMainHandItem()));
            spectMirrorOn = true;
            if (!swingFieldsLooked) {
                swingFieldsLooked = true;
                for (String n : new String[] { "swinging", "swingTime", "swingingArm", "attackAnim", "oAttackAnim" }) {
                    try {
                        java.lang.reflect.Field f = LivingEntity.class.getDeclaredField(n);
                        f.setAccessible(true);
                        swingFields.put(n, f);
                    } catch (ReflectiveOperationException | RuntimeException ignored) { }
                }
            }
            for (var f : swingFields.values()) {
                try { f.set(o, f.get(t)); } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
            if (t.isUsingItem() && !o.isUsingItem()) {
                o.startUsingItem(InteractionHand.MAIN_HAND);
                setUseFlag(o, 1, true);
                if (!useRemainingLooked) {
                    useRemainingLooked = true;
                    try {
                        useRemainingField = LivingEntity.class.getDeclaredField("useItemRemaining");
                        useRemainingField.setAccessible(true);
                    } catch (ReflectiveOperationException | RuntimeException ignored) { }
                }
                if (useRemainingField != null) {
                    try { useRemainingField.setInt(o, Math.max(1, t.getUseItemRemainingTicks())); }
                    catch (ReflectiveOperationException | RuntimeException e) { useRemainingField = null; }
                }
            }
            return true;
        } catch (RuntimeException e) {
            endSpectatorMirror();
            return false;
        }
    }

    /** Called right after the hand is drawn: the real player gets its own (empty) hand back. */
    public static void endSpectatorMirror() {
        if (!spectMirrorOn) return;
        spectMirrorOn = false;
        LocalPlayer o = owner;
        if (o == null) return;
        try {
            o.stopUsingItem();
            setUseFlag(o, 1, false);
            setUseFlag(o, 2, false);
            var inv = o.getInventory();
            inv.setItem(inv.getSelectedSlot(), spectSavedMain);
        } catch (RuntimeException ignored) { }
        spectSavedMain = ItemStack.EMPTY;
    }

    /** Called right after the hand is drawn. */
    public static void endOwnerUse() {
        if (!ownerUseOn) return;
        ownerUseOn = false;
        try {
            if (owner != null) {
                owner.stopUsingItem();
                setUseFlag(owner, 1, false);
                setUseFlag(owner, 2, false);
            }
        } catch (RuntimeException ignored) { }
    }

    private static void tickEating(Minecraft mc, ItemStack held, boolean aimingAtBlock, boolean useDown) {
        var food = held.isEmpty() ? null : held.get(DataComponents.FOOD);
        // blocks that are also food (sweet berries) are planted when you aim at a block, eaten otherwise
        boolean placesInstead = held.getItem() instanceof BlockItem && aimingAtBlock;
        if (food == null || !useDown || placesInstead || (superFood >= 20 && !food.canAlwaysEat())) {
            eatTicks = 0;
            return;
        }
        eatTicks++;
        int need = 32;
        try { need = Math.max(1, held.getUseDuration(owner)); } catch (RuntimeException ignored) { } // dried kelp 16, honey 40...
        if (eatTicks >= need) {
            superFood = Math.min(20, superFood + food.nutrition());
            superSaturation = Math.min((float) superFood, superSaturation + food.saturation());
            boolean chorus = held.is(Items.CHORUS_FRUIT);
            setEatingAnimation(false); // the body stops "using" first, so it never finishes the shared stack on its own
            held.shrink(1);
            eatTicks = 0;
            sfx("PLAYER_BURP", 0.5F, (float) Math.random() * 0.1F + 0.9F);
            if (chorus) chorusTeleport(mc);
        }
    }

    /** Chorus fruit: a random hop up to 8 blocks away to a free spot, like vanilla. */
    private static void chorusTeleport(Minecraft mc) {
        Marker c = camera;
        if (c == null || mc.level == null) return;
        Vec3 before = c.position();
        for (int i = 0; i < 16; i++) {
            double x = before.x + (Math.random() - 0.5) * 16.0, z = before.z + (Math.random() - 0.5) * 16.0;
            double y = Math.max(mc.level.getMinY(), Math.min(mc.level.getMinY() + mc.level.getHeight() - 1, before.y + Math.round((Math.random() - 0.5) * 16.0)));
            c.setPos(x, y, z);
            boolean ground = false;
            for (int d = 0; d < 6 && !ground; d++) {
                if (!mc.level.getBlockState(BlockPos.containing(x, y - d - 0.5, z)).isAir()) { c.setPos(x, y - d + 0.0, z); ground = true; }
            }
            if (ground && mc.level.hasChunkAt(c.blockPosition()) && mc.level.noCollision(c)) {
                c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ();
                ghostH = Vec3.ZERO; ghostVy = 0; fallDistance = 0;
                portalBurst(mc, before);
                portalBurst(mc, c.position());
                sfx("CHORUS_FRUIT_TELEPORT", 1.0F, 1.0F);
                return;
            }
        }
        c.setPos(before.x, before.y, before.z); // nowhere to land
    }

    /** Optional features must never be able to take the game down: swallow and log (once) anything they throw. */
    private static void logToolError(RuntimeException e) {
        if (toolErrorLogged) return;
        toolErrorLogged = true;
        System.err.println("[deathcam] a Super Death tool action failed and was skipped: " + e);
    }

    private static java.lang.reflect.Method foodLevelSetter, foodSaturationSetter;
    private static boolean foodLooked;

    /** Vanilla's hunger bar reads the ghost body's food data, so keep that equal to Second Chance's hunger. */
    private static void syncFoodData(RemotePlayer p) {
        try {
            Object food = p.getFoodData();
            if (!foodLooked) {
                foodLooked = true;
                try {
                    foodLevelSetter = food.getClass().getMethod("setFoodLevel", int.class);
                    foodSaturationSetter = food.getClass().getMethod("setSaturation", float.class);
                } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
            if (foodLevelSetter != null) foodLevelSetter.invoke(food, superFood);
            if (foodSaturationSetter != null) foodSaturationSetter.invoke(food, superSaturation);
        } catch (ReflectiveOperationException | RuntimeException e) {
            foodLevelSetter = foodSaturationSetter = null;
        }
    }

    // ---- spectating other players ---------------------------------------------------------------------------
    // From plain freecam, the F10 menu's Spectate button looks through a named player's eyes. Your screen shows what that player holds (the server only tells us their hands and armor).

    /** Spectating: jumps to the next (+1) or previous (-1) player loaded near you, in name order. */
    private static void cycleSpectate(Minecraft mc, int dir) {
        java.util.List<net.minecraft.client.player.AbstractClientPlayer> list = new java.util.ArrayList<>();
        String mine = mc.player == null ? "" : mc.player.getName().getString();
        for (var p : mc.level.players()) {
            if (p == mc.player || p == puppet || p.isRemoved() || p.getName().getString().equals(mine)) continue;
            list.add(p);
        }
        if (list.size() < 2) return;
        list.sort((a, b) -> a.getName().getString().compareToIgnoreCase(b.getName().getString()));
        int i = list.indexOf(spectating);
        var next = list.get(((i < 0 ? 0 : i) + dir + list.size()) % list.size());
        if (next == spectating) return;
        endSpectatorMirror();
        spectating = next;
        mc.setCameraEntity(next);
    }

    /** The loaded player (not you, not {@code skip}) closest to this point, or null. */
    private static net.minecraft.client.player.AbstractClientPlayer nearestSpectatable(Minecraft mc, double x, double y, double z, Object skip) {
        String mine = mc.player == null ? "" : mc.player.getName().getString();
        net.minecraft.client.player.AbstractClientPlayer best = null;
        double bd = 1.0E9;
        for (var p : mc.level.players()) {
            if (p == skip || p == mc.player || p == puppet || p.isRemoved() || p.getName().getString().equals(mine)) continue;
            double dd = p.distanceToSqr(x, y, z);
            if (dd < bd) { bd = dd; best = p; }
        }
        return best;
    }

    /** Spectating: "2/5" style position of the spectated player among those you can cycle through (name order), or "". */
    public static String spectateIndex(Minecraft mc) {
        if (true) return ""; // the counter was removed
        if (spectating == null || mc.level == null) return "";
        java.util.List<String> names = new java.util.ArrayList<>();
        String mine = mc.player == null ? "" : mc.player.getName().getString();
        for (var p : mc.level.players()) {
            if (p == mc.player || p == puppet || p.isRemoved() || p.getName().getString().equals(mine)) continue;
            names.add(p.getName().getString());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        int i = names.indexOf(spectating.getName().getString());
        return i < 0 ? "" : (i + 1) + "/" + names.size();
    }

    private static void tickSpectate(Minecraft mc) {
        if (spectating == null) { while (prevPlayerKey.consumeClick()) { } while (nextPlayerKey.consumeClick()) { } }
        if (!isActive() || ghostMode || camera == null || mc.level == null) { spectating = null; return; }
        if (spectating != null) {
            while (prevPlayerKey.consumeClick()) cycleSpectate(mc, -1);
            while (nextPlayerKey.consumeClick()) cycleSpectate(mc, 1);
        }
        if (spectating != null) {
            if (spectating.isRemoved() || mc.level.getEntity(spectating.getId()) != spectating) {
                // they died, left or went out of range: carry on with whoever is nearest to where they were, else back to freecam
                var nxt = nearestSpectatable(mc, camera.getX(), camera.getY(), camera.getZ(), spectating);
                if (nxt != null) { endSpectatorMirror(); spectating = nxt; mc.setCameraEntity(nxt); }
                else leaveSpectate(mc);
            } else { // the hidden freecam body rides along, so leaving puts you where they are
                camera.setPos(spectating.getX(), spectating.getY(), spectating.getZ());
                camera.xo = camera.getX(); camera.yo = camera.getY(); camera.zo = camera.getZ();
                camera.setYRot(spectating.getYRot()); camera.setXRot(spectating.getXRot()); // leaving continues from their view
                camera.yRotO = camera.getYRot(); camera.xRotO = camera.getXRot();
                velocity = Vec3.ZERO;
                guessHotbar(spectating);
                tickSpectHand(spectating, mc);
                if (owner != null) { // camera mods (Freelook...) turn the view relative to the player: that is the spectated player now
                    owner.setYRot(spectating.getYRot()); owner.setXRot(spectating.getXRot());
                    owner.yRotO = spectating.yRotO; owner.xRotO = spectating.xRotO;
                }
            }
        }
    }

    // The server never sends other players' hotbars, only what is in their hands. So the spectated player's hotbar is a
    // guess: every item seen in their hand is remembered in a slot (a known item returns to its slot, a new one takes
    // the first free slot), and vanilla's own hotbar then draws that for them.
    private static final java.util.HashMap<java.util.UUID, ItemStack[]> guessedBars = new java.util.HashMap<>();
    private static final java.util.HashMap<java.util.UUID, Integer> guessedSel = new java.util.HashMap<>();

    private static Object observeLevel;

    /** Learns every nearby player's items all the time (alive or dead), so their hotbar is already filled in when you spectate them. */
    private static void observePlayers(Minecraft mc) {
        if (mc.level == null) { guessedBars.clear(); guessedSel.clear(); observeLevel = null; return; }
        if (observeLevel != mc.level) { guessedBars.clear(); guessedSel.clear(); observeLevel = mc.level; }
        if ((mc.level.getGameTime() & 1L) != 0L) return; // every other tick is plenty
        if (guessedBars.size() > 300) { guessedBars.clear(); guessedSel.clear(); }
        for (var p : mc.level.players()) {
            if (p == mc.player || p == puppet || p.isRemoved()) continue;
            learnHotbar(p);
        }
    }

    private static void guessHotbar(net.minecraft.client.player.AbstractClientPlayer t) {
        learnHotbar(t);
        try {
            ItemStack[] bar = guessedBars.get(t.getUUID());
            if (bar == null) return;
            int sel = guessedSel.getOrDefault(t.getUUID(), 0);
            ItemStack cur = t.getMainHandItem();
            var inv = t.getInventory();
            for (int i = 0; i < 9; i++) inv.setItem(i, i == sel ? (cur.isEmpty() ? ItemStack.EMPTY : bar[i]) : bar[i]);
            inv.setSelectedSlot(sel);
        } catch (RuntimeException ignored) { }
    }

    private static void learnHotbar(net.minecraft.client.player.AbstractClientPlayer t) {
        try {
            ItemStack[] bar = guessedBars.computeIfAbsent(t.getUUID(), k -> {
                ItemStack[] a = new ItemStack[9];
                java.util.Arrays.fill(a, ItemStack.EMPTY);
                return a;
            });
            int sel = guessedSel.getOrDefault(t.getUUID(), 0);
            ItemStack cur = t.getMainHandItem();
            if (cur.isEmpty() && bar[sel].isEmpty()) {
                // nothing held, nothing remembered here
            } else if (ItemStack.isSameItemSameComponents(cur, bar[sel])) {
                bar[sel] = cur.copy(); // same item: just the count may have changed
            } else {
                int j = -1;
                if (!cur.isEmpty()) {
                    for (int i = 0; i < 9 && j < 0; i++) if (ItemStack.isSameItemSameComponents(bar[i], cur)) j = i;
                }
                if (j < 0) { // a new item (or an empty hand): the first free slot
                    for (int i = 0; i < 9 && j < 0; i++) if (bar[i].isEmpty()) j = i;
                    if (j < 0) j = sel;
                }
                sel = j;
                if (!cur.isEmpty()) bar[j] = cur.copy();
            }
            guessedSel.put(t.getUUID(), sel);
        } catch (RuntimeException ignored) { }
    }

    // ---- spectating: the hand dips and rises like vanilla's when they place something or switch items ----------
    private static ItemStack spectShown = ItemStack.EMPTY;
    private static float spectHeight = 1.0F, oSpectHeight = 1.0F, prevAttack;
    private static long lastSpectSwing = -100;
    private static net.minecraft.client.player.AbstractClientPlayer spectHandFor;

    private static boolean dipsWhenUsed(ItemStack s) {
        return s.getItem() instanceof net.minecraft.world.item.BlockItem || s.is(Items.END_CRYSTAL) || s.is(Items.ENDER_PEARL)
                || s.is(Items.EXPERIENCE_BOTTLE) || s.is(Items.SNOWBALL) || s.is(Items.EGG) || s.is(Items.FLINT_AND_STEEL)
                || s.is(Items.FIREWORK_ROCKET) || s.is(Items.WATER_BUCKET) || s.is(Items.LAVA_BUCKET)
                || s.is(Items.SPLASH_POTION) || s.is(Items.LINGERING_POTION);
    }

    private static float spectOffHeight = 1.0F, oSpectOffHeight = 1.0F;

    /** Which hand the spectated player is swinging (crystals are often placed from the off hand). */
    private static boolean swingsOffHand(net.minecraft.client.player.AbstractClientPlayer t) {
        try {
            java.lang.reflect.Field f = LivingEntity.class.getDeclaredField("swingingArm");
            f.setAccessible(true);
            return f.get(t) == InteractionHand.OFF_HAND;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static void tickSpectHand(net.minecraft.client.player.AbstractClientPlayer t, Minecraft mc) {
        if (spectHandFor != t) { spectHandFor = t; spectShown = sane(t.getMainHandItem()); spectHeight = oSpectHeight = 1.0F; spectOffHeight = oSpectOffHeight = 1.0F; prevAttack = 0; }
        boolean off = swingsOffHand(t);
        ItemStack cur = sane(t.getMainHandItem());
        ItemStack swung = off ? sane(t.getOffhandItem()) : cur; // the item that is really being placed or thrown
        // Both samples count: the game's swing progress now and a step ago, so a swing that restarts between two ticks is not missed.
        float a = t.getAttackAnim(1.0F), a0 = t.getAttackAnim(0.0F);
        long now = mc.level == null ? 0 : mc.level.getGameTime();
        boolean started = a > 0.0F && (prevAttack <= 0.0F || a < prevAttack || a0 > a);
        if (started) { // a new swing started
            boolean block = swung.getItem() instanceof net.minecraft.world.item.BlockItem;
            if (dipsWhenUsed(swung) && (!block || now - lastSpectSwing > 8)) { // placing / throwing: vanilla lowers the hand
                if (off) spectOffHeight = 0.0F; else spectHeight = 0.0F;
            }
            lastSpectSwing = now;
        }
        prevAttack = a;
        oSpectOffHeight = spectOffHeight;
        spectOffHeight += Math.max(-0.4F, Math.min(0.4F, 1.0F - spectOffHeight));
        boolean same = sameForHand(spectShown, cur);
        oSpectHeight = spectHeight;
        spectHeight += Math.max(-0.4F, Math.min(0.4F, (same ? 1.0F : 0.0F) - spectHeight)); // vanilla's step
        if (spectHeight < 0.1F || same) spectShown = cur; // switched item: it lowers, swaps and rises
    }

    public static ItemStack spectShown() { return spectShown; }
    public static float spectHeight() { return spectHeight; }
    public static float oldSpectHeight() { return oSpectHeight; }
    public static float spectOffHeight() { return spectOffHeight; }
    public static float oldSpectOffHeight() { return oSpectOffHeight; }

    /** Spectating works from plain freecam only (not while walking as a ghost). */
    public static boolean canSpectate() { return camera != null && !ghostMode; }

    /** Follows the player with this name (a start of the name is enough). Returns false if nobody by it is loaded near you. */
    public static boolean spectateByName(Minecraft mc, String name) {
        if (!canSpectate() || mc.level == null || name == null || name.isBlank()) return false;
        String want = name.trim().toLowerCase(java.util.Locale.ROOT);
        net.minecraft.client.player.AbstractClientPlayer found = null;
        for (var p : mc.level.players()) {
            if (p == mc.player || p == puppet || p.isRemoved()) continue;
            String n = p.getName().getString().toLowerCase(java.util.Locale.ROOT);
            if (n.equals(want)) { found = p; break; }
            if (found == null && n.startsWith(want)) found = p;
        }
        if (found == null) return false;
        spectating = found;
        mc.setCameraEntity(found);
        return true;
    }

    public static void stopSpectating(Minecraft mc) { if (spectating != null) leaveSpectate(mc); }

    private static void leaveSpectate(Minecraft mc) {
        endSpectatorMirror(); // never leave the real player holding the spectated player's item or pose
        spectating = null;
        velocity = Vec3.ZERO;
        movedSpeed = 0;
        if (camera != null) {
            camera.xo = camera.getX(); camera.yo = camera.getY(); camera.zo = camera.getZ(); // no glide from an old position
            camera.yRotO = camera.getYRot(); camera.xRotO = camera.getXRot();
            mc.setCameraEntity(camera);
        }
    }

    // ---- death coordinates: copy to the clipboard, or drop them into chat once you are alive again ----------
    private static String lastDeathCoords = "";
    private static String deathCause = "";
    public static String deathCause() { return deathCause; }
    private static int deathCauseSeq;
    /** Changes every time a death message is stored, so a caller can tell whether the current one is from this death. */
    public static int deathCauseSeq() { return deathCauseSeq; }
    public static void setDeathCause(String s) { deathCause = s == null ? "" : s; deathCauseSeq++; }
    private static KeyMapping copyCoordsKey;
    public static KeyMapping copyCoordsKey() { return copyCoordsKey; }

    private static String coordText(LocalPlayer p, Minecraft mc) {
        String dim = "";
        if (mc.level != null) {
            String d = String.valueOf(mc.level.dimension());
            int a = d.lastIndexOf(':'), b = d.lastIndexOf(']');
            dim = a >= 0 && b > a ? d.substring(a + 1, b) : d;
        }
        return Math.round(Math.floor(p.getX())) + " " + Math.round(Math.floor(p.getY())) + " " + Math.round(Math.floor(p.getZ()))
                + (dim.isEmpty() ? "" : " (" + dim + ")");
    }

    public static String deathCoords() { return lastDeathCoords; }
    public static boolean hasDeathCoords() { return !lastDeathCoords.isEmpty(); }

    public static boolean copyDeathCoords(Minecraft mc) {
        if (lastDeathCoords.isEmpty()) return false;
        try {
            Object kh = Minecraft.class.getField("keyboardHandler").get(mc);
            kh.getClass().getMethod("setClipboard", String.class).invoke(kh, lastDeathCoords);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
        mc.gui.hud.setOverlayMessage(Component.literal("Copied death coords: " + lastDeathCoords), false);
        return true;
    }

    private static void tickDeathCoords(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        if (p.isDeadOrDying()) { lastDeathCoords = coordText(p, mc); return; }
        while (copyCoordsKey.consumeClick()) copyDeathCoords(mc);
    }

    private static void tick(Minecraft mc) {
        tickDeathCoords(mc);
        observePlayers(mc);
        tickSpectate(mc);
        tickItemTimer(mc);
        endOwnerUse(); // never let the real player stay in the using pose between frames
        endSpectatorMirror(); // ...or holding a spectated player's item, even if a frame failed half way
        LostItems.tick(mc);

        // back among the living (or left the world): the next death screen is a normal one again
        if (diedAgain && (mc.player == null || !mc.player.isDeadOrDying())) diedAgain = false;

        // the second chance ran out: leave freecam and go back to the death screen
        if (diedAgainPending) {
            diedAgainPending = false;
            if (camera != null) {
                diedAgain = true; // must be set before the screen is created
                exit(mc, true);
                return;
            }
        }

        // Lost-items key (F12 by default): works in freecam or after respawning; pressing it again closes the screen.
        while (lostItemsKey.consumeClick()) {
            if (mc.player != null && mc.gui.screen() == null) {
                mc.gui.setScreen(new LostItemsScreen(null));
            } else if (mc.gui.screen() instanceof LostItemsScreen lost) {
                lost.onClose();
            }
        }

        if (camera == null) {
            // dead, not in freecam and no screen for a while: bring the death screen back (never leave a stuck, empty screen)
            if (mc.player != null && mc.player.isDeadOrDying() && mc.gui.screen() == null && !otherModCamera(mc)) {
                if (++stuckTicks > 10) { stuckTicks = 0; mc.gui.setScreen(null); }
            } else {
                stuckTicks = 0;
            }
            // Throw away menu-key presses made outside freecam, or the menu would pop open the moment you enter it.
            while (menuKey.consumeClick()) { /* discard */ }
            while (returnKey.consumeClick()) { /* discard */ }
            return;
        }

        // respawned, died elsewhere, changed dimension, or left the world
        if (mc.player == null || mc.player != owner || !mc.player.isDeadOrDying() || camera.level() != mc.level) {
            leaveByItself(mc, mc.player == null ? "no player" : mc.player != owner ? "player object changed" : !mc.player.isDeadOrDying() ? "player no longer dead" : "level changed");
            return;
        }

        // Another freecam mod (Easy Freecam...) must not fight ours while you are dead: switch it off, and take the camera back
        // if anything moved it away from our body.
        if (!ghostMode) offExternalFreecam(mc); // (Second Chance keeps working with such mods)
        if (!ghostMode && spectating == null && camera != null && mc.getCameraEntity() != camera) mc.setCameraEntity(camera);

        // The swap-hands key (F by default) swaps the held item with the offhand, here and now. Taking the click first
        // also stops the game sending a swap packet for the dead body.
        if (superLife && gearGiven && owner != null) {
            while (mc.options.keySwapOffhand.consumeClick()) {
                if (mc.gui.screen() == null) swapOffhand();
            }
        }

        // The drop key (Q, Ctrl+Q for the whole stack) is always taken here so the game never tells the server that a dead
        // player dropped something. In Second Chance it throws the item you hold, like vanilla.
        while (mc.options.keyDrop.consumeClick()) {
            if (mc.gui.screen() == null && superLife && gearGiven && owner != null && puppet != null) dropHeld(mc, controlDown());
        }

        while (menuKey.consumeClick()) {
            if (mc.gui.screen() == null) mc.gui.setScreen(new DeathCamSettingsScreen());
            else if (mc.gui.screen() instanceof DeathCamSettingsScreen) mc.gui.setScreen(null);
        }

        // The return key (E, the inventory key, unless rebound in the menu) goes back to the death screen. Presses made
        // while a menu was open are discarded so closing a menu can't kick you out of freecam afterwards.
        // The inventory key is always swallowed so it can never open an inventory for a dead player.
        boolean leave = false;
        boolean inventoryPressed = false;
        while (mc.options.keyInventory.consumeClick()) inventoryPressed = true;
        if (invCooldown > 0) invCooldown--;
        if (returnKey.isUnbound()) {
            leave = inventoryPressed;
        } else {
            while (returnKey.consumeClick()) leave = true;
            if (inventoryPressed && !leave) {
                if (!superLife) { /* plain freecam: no inventory */ }
                else if (mc.gui.screen() != null) invNote(mc, "another screen is open (" + mc.gui.screen().getClass().getSimpleName() + ")");
                else if (invCooldown > 0) invNote(mc, "wait a moment");
                else if (!gearGiven || owner == null || puppet == null) invNote(mc, "your gear is not ready yet");
                else openInventory(mc);
            } else if (inventoryPressed && superLife) invNote(mc, "this key is also your return key; set the return key to R");
        }
        if (leave && mc.gui.screen() == null) { exit(mc, true); return; }

        // Left click = swing the fist. We consume the clicks so vanilla never tries to attack/mine as a dead player.
        boolean clicked = false;
        while (mc.options.keyAttack.consumeClick()) clicked = true;
        preSwingScale = owner != null ? owner.getAttackStrengthScale(0.5F) : 1.0F; // read BEFORE startSwing() restarts the recharge
        attackClick = clicked && mc.gui.screen() == null;
        if (mc.gui.screen() == null && clicked) startSwing(); // one swing per click; holding only swings while mining (below)
        tickSwing();

        // Right click: consumed here so vanilla never sends "use item / place block" packets for a dead player.
        boolean useClicked = false;
        while (mc.options.keyUse.consumeClick()) useClicked = true;

        mc.smartCull = false; // keep it off even if something else flipped it back
        if (hurtTicks > 0) hurtTicks--;

        Marker c = camera;
        c.xo = c.getX(); c.yo = c.getY(); c.zo = c.getZ();
        c.xRotO = c.getXRot(); c.yRotO = c.getYRot();

        if (!ghostMode) handFor = null; // back in plain freecam: forget the Second Chance hand animation and its item
        if (ghostMode) {
            tickHand();
            if (puppet != null) {
                c.setYRot(puppet.getYRot());
                c.setXRot(puppet.getXRot());
                if (owner != null) { // block placement and camera mods (Freelook...) read the player's facing
                    owner.setYRot(puppet.getYRot());
                    owner.setXRot(puppet.getXRot());
                    owner.yRotO = puppet.getYRot();
                    owner.xRotO = puppet.getXRot();
                }
                if (gearGiven && owner != null) neutralizeHandSway();
            }
            if (mountedBoat == null || !tickBoatRide(mc, c, mc.gui.screen() == null)) {
                tickGhost(mc, c, mc.gui.screen() == null && !foreignCamera(mc)); // body stands still while a camera mod detaches the view
            }
            try {
                tickAir(mc, c);
                tickSuperLife(mc, c);
                tickTools(mc, c, useClicked);
            } catch (RuntimeException e) {
                logToolError(e);
            }
        } else if (mc.gui.screen() == null && spectating == null) { // (no flying around while you follow someone)
            double f = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
            double s = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
            double v = (mc.options.keyJump.isDown() ? 1 : 0) - (mc.options.keyShift.isDown() ? 1 : 0);

            double yaw = Math.toRadians(c.getYRot());
            Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
            Vec3 move = c.getLookAngle().scale(f).add(right.scale(s)).add(0, v, 0);
            double speed = DeathCamConfig.speed * (mc.options.keySprint.isDown() ? SPRINT_MULT : 1.0);
            Vec3 targetVelocity = move.lengthSqr() > 1.0E-6
                    ? move.normalize().scale(speed)
                    : Vec3.ZERO;

            if (DeathCamConfig.smoothMovement) {
                velocity = velocity.add(targetVelocity.subtract(velocity).scale(SMOOTHING));
                if (velocity.lengthSqr() < 0.00001 && targetVelocity.lengthSqr() < 0.00001) velocity = Vec3.ZERO;
            } else {
                velocity = targetVelocity;
            }
            c.setPos(c.position().add(velocity));
        } else {
            velocity = Vec3.ZERO;
        }

        // The readout shows real movement. (It used to show the internal velocity, which includes gravity pushing
        // a ghost into the floor every tick, so a ghost standing still read about 0.08 instead of 0.)
        movedSpeed = c.position().distanceTo(new Vec3(c.xo, c.yo, c.zo));
    }
}
