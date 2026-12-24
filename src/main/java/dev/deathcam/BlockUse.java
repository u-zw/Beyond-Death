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

/** Note blocks and item frames used locally in Second Chance. */
final class BlockUse {
    private BlockUse() { }

    /** A note block like vanilla: optionally step the note up (0..24, then back to 0), then play it if there is air above. Local only. */
    static void playNote(Minecraft mc, BlockPos pos, boolean tune) {
        try {
            BlockState st = mc.level.getBlockState(pos);
            if (tune) {
                st = st.cycle(BlockStateProperties.NOTE);
                mc.level.setBlock(pos, st, 11);
                BlockPhysics.recordEdit(pos, st);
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
    static net.minecraft.world.entity.decoration.ItemFrame aimedFrame(Minecraft mc) {
        if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr
                && ehr.getEntity() instanceof net.minecraft.world.entity.decoration.ItemFrame fr && !fr.isRemoved()) return fr;
        return null;
    }

    /** Item frames, local only: right click puts in / rotates, left click takes the item out, then breaks the frame. */
    static boolean frameAction(Minecraft mc, ItemStack held, boolean use) {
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
                    DeathCam.sfx("ITEM_FRAME_ADD_ITEM", SoundSource.BLOCKS, 1.0F, 1.0F, x, y, z);
                } else {
                    fr.setRotation((fr.getRotation() + 1) % 8);
                    DeathCam.sfx("ITEM_FRAME_ROTATE_ITEM", SoundSource.BLOCKS, 1.0F, 1.0F, x, y, z);
                }
            } else if (!in.isEmpty()) {
                Loot.spawnLoot(mc, x, y, z, in.copy());
                fr.setItem(ItemStack.EMPTY);
                DeathCam.sfx("ITEM_FRAME_REMOVE_ITEM", SoundSource.BLOCKS, 1.0F, 1.0F, x, y, z);
            } else {
                boolean glow = fr.getClass().getSimpleName().contains("Glow");
                Loot.spawnLoot(mc, x, y, z, new ItemStack(glow ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME));
                DeathCam.sfx("ITEM_FRAME_BREAK", SoundSource.BLOCKS, 1.0F, 1.0F, x, y, z);
                mc.level.removeEntity(fr.getId(), Entity.RemovalReason.DISCARDED);
            }
            DeathCam.startSwing();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
