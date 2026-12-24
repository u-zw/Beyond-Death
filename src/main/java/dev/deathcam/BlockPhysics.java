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

/** Block physics for the blocks you change in Second Chance (sand falls, unsupported plants and torches break) and the record of those local edits. */
final class BlockPhysics {
    private BlockPhysics() { }

    // ---- block physics: sand falls, unsupported plants and torches break ----------------------------------------------
    // The server decides this for real; here it is done on your screen for the blocks you change in Second Chance.
    static final java.util.LinkedHashSet<BlockPos> physicsQueue = new java.util.LinkedHashSet<>();
    static final ArrayList<Entity> fallingBlocks = new ArrayList<>();
    static final HashMap<Integer, BlockState> fallingStates = new HashMap<>();
    static java.lang.reflect.Constructor<?> fallingCtor;
    static boolean fallingCtorLooked;
    static int fallingSeq;

    static void queuePhysics(BlockPos pos, BlockState state) {
        if (!DeathCam.superLife || physicsQueue.size() > 4000) return;
        if (state.is(Blocks.WATER) || state.is(Blocks.LAVA)) return; // flowing liquid changes constantly and supports nothing
        physicsQueue.add(pos.immutable());
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) physicsQueue.add(pos.relative(d).immutable());
    }

    static Entity newFallingBlock(Minecraft mc, BlockPos pos, BlockState state) {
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

    static void tickPhysics(Minecraft mc) {
        if (mc.level == null) return;
        Loot.tickLeafDecay(mc);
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
                    Loot.dropBlock(mc, at, st, false, 0.0); // nowhere to land: it breaks into an item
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
                Loot.dropBlock(mc, p, st, false, 0.0);
                recordEdit(p, mc.level.getBlockState(p));
            }
        }
    }

    static void clearPhysics(Minecraft mc) {
        physicsQueue.clear();
        Loot.decaying.clear();
        if (mc.level != null) for (Entity e : fallingBlocks) if (!e.isRemoved()) mc.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
        fallingBlocks.clear();
        fallingStates.clear();
    }

    static void recordEdit(BlockPos pos, BlockState state) {
        queuePhysics(pos, state);
        BlockPos key = pos.immutable();
        DeathCam.localEdits.remove(key);
        DeathCam.localEdits.put(key, state);
        if (DeathCam.localEdits.size() > 8192) { // forget the oldest
            var it = DeathCam.localEdits.keySet().iterator();
            it.next();
            it.remove();
        }
    }

    static void reapplyLocalEdits(Minecraft mc) {
        if (mc.level == null || DeathCam.localEdits.isEmpty()) return;
        for (Map.Entry<BlockPos, BlockState> e : DeathCam.localEdits.entrySet()) {
            BlockPos pos = e.getKey();
            if (mc.level.hasChunkAt(pos) && mc.level.getBlockState(pos) != e.getValue()) {
                mc.level.setBlock(pos, e.getValue(), 11);
            }
        }
    }
}
