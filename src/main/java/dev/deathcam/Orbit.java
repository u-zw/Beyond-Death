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

/**
 * Freecam orbit: the camera circles the place you died and keeps looking at it. Self-contained; DeathCam only asks it to
 * register its key, poll the key, stop, and move the camera for a tick while it is on.
 */
public final class Orbit {
    private Orbit() { }

    private static KeyMapping key;
    private static boolean on;
    private static double angle, radius = 6.0, height = 2.0, speed = 0.03;

    static void register() {
        key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.deathcam.orbit", InputConstants.UNKNOWN.getValue(), KeyMapping.Category.MISC));
    }

    public static KeyMapping key() { return key; }
    public static boolean active() { return on; }
    static void stop() { on = false; }

    /** Orbit works in plain freecam (not while walking as a ghost or spectating). */
    public static boolean can() {
        return DeathCam.camera() != null && DeathCam.owner() != null && !DeathCam.isGhost() && DeathCam.spectated() == null;
    }

    /** Handles the key, and ends the orbit when it can no longer run. Called once a tick while in freecam. */
    static void pollKey(Minecraft mc) {
        while (key != null && key.consumeClick()) if (mc.gui.screen() == null) toggle(mc);
        if (on && !can()) on = false;
    }

    public static void toggle(Minecraft mc) {
        if (on) {
            on = false;
            mc.gui.hud.setOverlayMessage(Component.literal("Orbit off"), false);
            return;
        }
        if (!can()) return;
        Marker camera = DeathCam.camera();
        Vec3 ctr = DeathCam.owner().position().add(0, 0.9, 0);
        double dx = camera.getX() - ctr.x, dz = camera.getZ() - ctr.z;
        double r = Math.sqrt(dx * dx + dz * dz);
        radius = r < 2.0 ? 6.0 : Math.min(30.0, r); // from where the camera is now, or a comfortable distance
        angle = r < 0.01 ? 0.0 : Math.atan2(dz, dx);
        height = Math.max(-5.0, Math.min(12.0, camera.getY() - ctr.y));
        speed = 0.03;
        on = true;
        DeathCam.stopDrift();
        mc.gui.hud.setOverlayMessage(Component.literal("Orbit: W/S distance, Space/Shift height, A/D speed and direction"), false);
    }

    /** One tick of the orbit: W/S distance, Space/Shift height, A/D speed and direction. */
    static void tick(Minecraft mc, Marker c) {
        double f = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
        double s = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
        double v = (mc.options.keyJump.isDown() ? 1 : 0) - (mc.options.keyShift.isDown() ? 1 : 0);
        radius = Math.max(1.5, Math.min(40.0, radius - f * 0.2));
        height = Math.max(-6.0, Math.min(15.0, height + v * 0.12));
        speed = Math.max(-0.12, Math.min(0.12, speed + s * 0.0012));
        angle += speed;
        Vec3 ctr = DeathCam.owner().position().add(0, 0.9, 0);
        double x = ctr.x + Math.cos(angle) * radius, z = ctr.z + Math.sin(angle) * radius, y = ctr.y + height;
        c.setPos(x, y, z);
        double dx = ctr.x - x, dy = ctr.y - y, dz = ctr.z - z;
        float yawTo = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitchTo = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        float cur = c.getYRot(), dyaw = ((yawTo - cur) % 360.0F + 540.0F) % 360.0F - 180.0F; // turn the short way, so no spin at the wrap
        c.setYRot(cur + dyaw);
        c.setXRot(pitchTo);
        DeathCam.stopDrift();
    }
}
