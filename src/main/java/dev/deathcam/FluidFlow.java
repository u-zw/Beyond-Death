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

/** Poured water and lava: local flowing and spreading, the way vanilla does it. */
final class FluidFlow {
    private FluidFlow() { }

    // ---- poured water and lava flow (local only, vanilla-like spreading) ---------------------------------------
    static final ArrayList<BlockPos> flowActive = new ArrayList<>();
    static int flowTick;

    static boolean flowCanEnter(BlockState st) {
        return st.isAir() || (st.canBeReplaced() && !(st.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock));
    }

    /** Puts a flowing level of 'fluid' at 'to'. Returns true if it is now a (new) flowing block that must keep spreading. */
    static boolean flowInto(Minecraft mc, BlockPos to, Block fluid, int level) {
        BlockState target = mc.level.getBlockState(to);
        boolean targetIsFluid = target.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock;
        if (targetIsFluid && !target.is(fluid)) { // water meets lava: stone, cobblestone or obsidian
            boolean source = target.getValue(BlockStateProperties.LEVEL) == 0;
            BlockState result = fluid == Blocks.WATER
                    ? (source ? Blocks.OBSIDIAN : Blocks.COBBLESTONE).defaultBlockState()
                    : Blocks.STONE.defaultBlockState();
            mc.level.setBlock(to, result, 11);
            BlockPhysics.recordEdit(to, result);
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
        BlockPhysics.recordEdit(to, next);
        return true;
    }

    static void tickFlow(Minecraft mc) {
        if (mc.level == null) { DeathCam.drains.clear(); return; }
        DeathCam.tickDrain(mc);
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
}
