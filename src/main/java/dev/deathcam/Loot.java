package dev.deathcam;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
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

/** Dropped items and loot that only you can see: block drops, leaf decay, thrown stacks, and picking them up. */
final class Loot {
    private Loot() { }

    // ---- block drops: broken blocks drop an item that only you can see and pick up ------------------------------
    static final int LOOT_ID_BASE = -700000;
    static final int MAX_LOOT = 120;
    static final java.util.ArrayDeque<ItemEntity> loot = new java.util.ArrayDeque<>();
    static int lootSeq;

    /** What a block drops. The client has no loot tables, so this covers the common cases by hand. Null means nothing. */
    static ItemStack dropFor(BlockState st, java.util.Random r) {
        Block b = st.getBlock();
        if (b == Blocks.BEDROCK || b == Blocks.GLASS || b == Blocks.ICE || b == Blocks.SPAWNER) return null;
        if (isGrassPlant(b)) return r.nextDouble() < 0.125 ? new ItemStack(Items.WHEAT_SEEDS) : null; // vanilla: grass and ferns drop wheat seeds 1 time in 8
        if (b == Blocks.GRAVEL) return r.nextDouble() < 0.1 ? new ItemStack(Items.FLINT) : new ItemStack(Items.GRAVEL); // and gravel flint 1 time in 10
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

    /** Short and tall grass and ferns: the plants that drop wheat seeds. */
    static boolean isGrassPlant(Block b) {
        String p = BuiltInRegistries.BLOCK.getKey(b).getPath();
        return p.equals("short_grass") || p.equals("grass") || p.equals("tall_grass") || p.equals("fern") || p.equals("large_fern");
    }

    static ItemStack dropTool; // the tool that broke the block being dropped (enchantments change the drops); null for explosions

    static boolean controlDown() {
        try { return (Boolean) net.minecraft.client.gui.screens.Screen.class.getMethod("hasControlDown").invoke(null); }
        catch (ReflectiveOperationException | RuntimeException e) { return false; }
    }

    /** The drop key: throws one item (or the whole stack) of the slot you hold, the way vanilla does. */
    static void dropHeld(Minecraft mc, boolean whole) {
        ItemStack held = DeathCam.owner.getMainHandItem();
        if (held.isEmpty()) return;
        ItemStack thrown = held.split(whole ? held.getCount() : 1);
        if (held.isEmpty()) DeathCam.owner.getInventory().setItem(DeathCam.owner.getInventory().getSelectedSlot(), ItemStack.EMPTY);
        throwStack(mc, thrown);
        DeathCam.startSwing();
        var from = DeathCam.owner.getInventory();
        var to = DeathCam.puppet.getInventory();
        for (int i = 0; i < 36 && i < from.getContainerSize(); i++) to.setItem(i, from.getItem(i));
    }

    /** Throws a stack from your eyes with vanilla's velocity; it cannot be picked up again for two seconds. */
    static void throwStack(Minecraft mc, ItemStack stack) {
        if (mc.level == null || DeathCam.puppet == null || stack.isEmpty()) return;
        try {
            ItemEntity drop = new ItemEntity(mc.level, DeathCam.puppet.getX(), DeathCam.puppet.getEyeY() - 0.3, DeathCam.puppet.getZ(), stack);
            drop.setPickUpDelay(40);
            float xr = DeathCam.puppet.getXRot() * ((float) Math.PI / 180F), yr = DeathCam.puppet.getYRot() * ((float) Math.PI / 180F);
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
    static void mergeLoot(Minecraft mc) {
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

    static ItemStack namedItem(String path, int count) {
        return BuiltInRegistries.ITEM.getOptional(Identifier.fromNamespaceAndPath("minecraft", path)).map(i -> new ItemStack(i, count)).orElse(ItemStack.EMPTY);
    }

    /**
     * Vanilla leaf drops. Each of these is rolled on its own, so one leaf can give a sapling and sticks together:
     * sapling 1/20 (jungle 1/40, mangrove: propagule), sticks 2%, oak and dark oak apples 0.5%; Fortune raises all
     * of them. Silk Touch and shears give the leaf block itself.
     */
    static java.util.List<ItemStack> leafDrops(BlockState st, ItemStack tool, java.util.Random r) {
        ArrayList<ItemStack> out = new ArrayList<>();
        Block b = st.getBlock();
        String p = BuiltInRegistries.BLOCK.getKey(b).getPath();
        if (DeathCam.enchLevel(tool, "silk_touch") > 0 || tool.is(Items.SHEARS)) {
            out.add(new ItemStack(b.asItem()));
            return out;
        }
        int f = Math.min(DeathCam.enchLevel(tool, "fortune"), 3);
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
    static final ArrayList<long[]> decaying = new ArrayList<>(); // {packed position, ticks left}

    static boolean leafSupported(Minecraft mc, BlockPos start) {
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
    static void scheduleLeafDecay(Minecraft mc, BlockPos log) {
        if (mc.level == null || decaying.size() > 600) return;
        for (int dx = -6; dx <= 6; dx++) for (int dy = -6; dy <= 6; dy++) for (int dz = -6; dz <= 6; dz++) {
            BlockPos p = log.offset(dx, dy, dz);
            BlockState st = mc.level.getBlockState(p);
            if (!st.is(BlockTags.LEAVES)) continue;
            if (st.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT) && st.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) continue;
            decaying.add(new long[] { p.asLong(), 40 + (long) (Math.random() * 400) });
        }
    }

    static void tickLeafDecay(Minecraft mc) {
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
            BlockPhysics.recordEdit(p, mc.level.getBlockState(p));
        }
    }

    /** Drops that depend on the tool: Silk Touch, Fortune, shears on leaves, saplings, flint. Null means "no special rule". */
    static ItemStack toolDrop(BlockState st, ItemStack tool, java.util.Random r) {
        Block b = st.getBlock();
        String p = BuiltInRegistries.BLOCK.getKey(b).getPath();
        int fortune = DeathCam.enchLevel(tool, "fortune");
        boolean silk = DeathCam.enchLevel(tool, "silk_touch") > 0;
        if (b == Blocks.BEDROCK || b == Blocks.SPAWNER) return ItemStack.EMPTY;
        if (isGrassPlant(b)) { // shears and Silk Touch keep the plant; otherwise seeds (Fortune can give more)
            if ((silk || tool.is(Items.SHEARS)) && b.asItem() != Items.AIR) return new ItemStack(b.asItem());
            return r.nextDouble() < 0.125 ? new ItemStack(Items.WHEAT_SEEDS, 1 + (fortune > 0 ? r.nextInt(2 * fortune + 1) : 0)) : ItemStack.EMPTY;
        }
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

    static void spawnLoot(Minecraft mc, double x, double y, double z, ItemStack stack) {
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
    static void dropBlock(Minecraft mc, BlockPos pos, BlockState st, boolean explosion, double power) {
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
    static void tickLoot(Minecraft mc) {
        if (loot.isEmpty()) return;
        if (mc.level.getGameTime() % 5 == 0) mergeLoot(mc);
        boolean can = DeathCam.canReceiveItems() && DeathCam.puppet != null;
        net.minecraft.world.phys.AABB box = can ? DeathCam.puppet.getBoundingBox().inflate(1.0, 0.5, 1.0) : null;
        java.util.Iterator<ItemEntity> it = loot.iterator();
        while (it.hasNext()) {
            ItemEntity e = it.next();
            if (e.isRemoved() || e.getAge() >= 6000) { // picked up elsewhere or five minutes old
                mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
                it.remove();
                continue;
            }
            boolean fireproof = DeathCam.pathOf(e.getItem()).startsWith("netherite_") || e.getItem().is(Items.NETHER_STAR);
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
            DeathCam.giveLocal(stack);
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
}
