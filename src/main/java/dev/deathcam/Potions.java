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

/** Potion and food effects in Second Chance: reading effects from items, applying them, and what they do each tick. */
final class Potions {
    private Potions() { }

    // ---- potion effects -------------------------------------------------------------------------------------
    // Effects are read from the potion item itself (its real effect list, amplifiers and durations), so every vanilla
    // potion, tipped potion made with commands, and modded potion works. Effects are kept in a small local table and
    // modelled the way vanilla does it; effects that do nothing without a server (Luck, Bad Omen, ...) are still
    // tracked and shown in the effect list.

    static final Set<String> GOOD_EFFECTS = Set.of("speed", "haste", "strength", "instant_health", "jump_boost",
            "regeneration", "resistance", "fire_resistance", "water_breathing", "invisibility", "night_vision", "health_boost",
            "absorption", "saturation", "luck", "slow_falling", "conduit_power", "dolphins_grace", "hero_of_the_village");

    static boolean isGood(String id) { return GOOD_EFFECTS.contains(id); }

    static int effectColor(String id) {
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

    static boolean hasEffect(String id) { return DeathCam.effects.containsKey(id); }

    /** The effect's level (amplifier + 1), or 0 when you do not have it. */
    static int effectLevel(String id) {
        DeathCam.Fx fx = DeathCam.effects.get(id);
        return fx == null ? 0 : fx.amp + 1;
    }

    static double maxHealth() { return DeathCam.SUPER_MAX_HEALTH + 4.0 * effectLevel("health_boost"); }

    static DeathCam.Fx quickFx(String id, int amp, int ticks) {
        DeathCam.Fx fx = new DeathCam.Fx();
        fx.id = id; fx.amp = amp; fx.ticks = ticks; fx.total = ticks;
        fx.name = prettyName(id);
        return fx;
    }

    static String prettyName(String id) {
        StringBuilder sb = new StringBuilder();
        for (String part : id.split("_")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    /** Reads the effects a potion, splash potion or lingering potion carries. */
    static java.util.List<DeathCam.Fx> readEffects(ItemStack stack) {
        java.util.List<DeathCam.Fx> out = new ArrayList<>();
        try {
            PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            if (contents == null) return out;
            for (MobEffectInstance inst : contents.getAllEffects()) {
                var key = BuiltInRegistries.MOB_EFFECT.getKey(inst.getEffect().value());
                if (key == null) continue;
                DeathCam.Fx fx = new DeathCam.Fx();
                fx.id = key.getPath();
                fx.amp = Math.max(0, inst.getAmplifier());
                fx.ticks = inst.getDuration() < 0 ? DeathCam.FOREVER : inst.getDuration();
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

    /** The status effects a food carries (golden apples, suspicious stew, pufferfish...), from its own consume effects. */
    static java.util.List<DeathCam.Fx> readConsumeEffects(ItemStack stack) {
        java.util.List<DeathCam.Fx> out = new ArrayList<>();
        try {
            Object cons = stack.get(DataComponents.CONSUMABLE);
            if (cons == null) return out;
            Object list = cons.getClass().getMethod("onConsumeEffects").invoke(cons);
            if (!(list instanceof java.util.List<?> effectsList)) return out;
            for (Object ce : effectsList) {
                java.lang.reflect.Method em;
                try { em = ce.getClass().getMethod("effects"); } catch (NoSuchMethodException skip) { continue; } // (teleport, clear and other consume effects have none)
                double chance = 1.0;
                try { chance = ((Number) ce.getClass().getMethod("probability").invoke(ce)).doubleValue(); } catch (NoSuchMethodException ignored) { }
                if (Math.random() >= chance) continue;
                if (!(em.invoke(ce) instanceof java.util.List<?> inner)) continue;
                for (Object o : inner) {
                    if (!(o instanceof MobEffectInstance inst)) continue;
                    var key = BuiltInRegistries.MOB_EFFECT.getKey(inst.getEffect().value());
                    if (key == null) continue;
                    DeathCam.Fx fx = new DeathCam.Fx();
                    fx.id = key.getPath();
                    fx.amp = Math.max(0, inst.getAmplifier());
                    fx.ticks = inst.getDuration() < 0 ? DeathCam.FOREVER : inst.getDuration();
                    fx.total = fx.ticks;
                    String translated = Component.translatable("effect." + key.getNamespace() + "." + key.getPath()).getString();
                    fx.name = translated.startsWith("effect.") ? prettyName(fx.id) : translated;
                    out.add(fx);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            System.err.println("[deathcam] could not read food effects: " + e);
        }
        return out;
    }

    static void applyEffects(Minecraft mc, java.util.List<DeathCam.Fx> list, double scale, double durationMul, int minTicks) {
        if (list == null) return;
        for (DeathCam.Fx spec : list) {
            if (!DeathCam.superLife) return; // a harming potion can end the extra life
            applyFx(mc, spec, scale, durationMul, minTicks);
        }
    }

    /**
     * Applies one effect. Instant effects (healing, harming, saturation) use scale; the others run for
     * duration * durationMul ticks (splash potions: 0.75 * distance falloff, lingering clouds: 0.25) and are skipped
     * when that is not longer than minTicks. A weaker effect never replaces a stronger one; the same level only
     * replaces a shorter one, like vanilla.
     */
    static void applyFx(Minecraft mc, DeathCam.Fx spec, double scale, double durationMul, int minTicks) {
        switch (spec.id) {
            case "instant_health" -> { heal((int) (scale * (4 << Math.min(spec.amp, 10)) + 0.5)); return; }
            case "instant_damage" -> {
                int dmg = (int) (scale * (6 << Math.min(spec.amp, 10)) + 0.5);
                if (dmg > 0) { DeathCam.cause("magic"); DeathCam.hurt(mc, dmg); }
                return;
            }
            case "saturation" -> {
                DeathCam.superFood = Math.min(20, DeathCam.superFood + spec.amp + 1);
                DeathCam.superSaturation = Math.min((float) DeathCam.superFood, DeathCam.superSaturation + spec.amp + 1);
                return;
            }
            default -> { }
        }
        int ticks = spec.ticks == DeathCam.FOREVER ? DeathCam.FOREVER : (int) (spec.ticks * durationMul + 0.5);
        if (ticks < minTicks) return;
        DeathCam.Fx old = DeathCam.effects.get(spec.id);
        if (old != null) {
            if (old.amp > spec.amp) return;
            if (old.amp == spec.amp && old.ticks != DeathCam.FOREVER && ticks != DeathCam.FOREVER && old.ticks >= ticks) return;
        }
        DeathCam.Fx fx = new DeathCam.Fx();
        fx.id = spec.id; fx.name = spec.name; fx.amp = spec.amp; fx.ticks = ticks; fx.total = ticks;
        fx.age = old == null ? 0 : old.age;
        DeathCam.effects.put(fx.id, fx);
        if (fx.id.equals("absorption")) DeathCam.superAbsorb = Math.max(DeathCam.superAbsorb, 4.0 * (fx.amp + 1));
    }

    static void clearEffects() {
        DeathCam.effects.clear();
        DeathCam.superAbsorb = 0.0;
        if (DeathCam.ghostInvisible && DeathCam.puppet != null) DeathCam.puppet.setInvisible(false);
        DeathCam.ghostInvisible = false;
        DeathCam.superHealth = Math.min(DeathCam.superHealth, DeathCam.SUPER_MAX_HEALTH);
    }

    static void hurtBypass(Minecraft mc, double amount) {
        DeathCam.bypassResistance = true;
        try { DeathCam.hurt(mc, amount); } finally { DeathCam.bypassResistance = false; }
    }

    /** Walking speed from Speed (+20% a level) and Slowness (-15% a level). */
    static double moveEffectMul() {
        if (DeathCam.effects.isEmpty()) return 1.0;
        double m = 1.0 + 0.2 * effectLevel("speed");
        m *= Math.max(0.0, 1.0 - 0.15 * effectLevel("slowness"));
        return m;
    }

    /** Block breaking speed from Haste (+20% a level), Conduit Power (like Haste II) and Mining Fatigue. */
    static double miningEffectMul() {
        if (DeathCam.effects.isEmpty()) return 1.0;
        int haste = Math.max(effectLevel("haste"), hasEffect("conduit_power") ? 2 : 0);
        double m = 1.0 + 0.2 * haste;
        int fatigue = effectLevel("mining_fatigue");
        if (fatigue > 0) m *= switch (fatigue) { case 1 -> 0.3; case 2 -> 0.09; case 3 -> 0.0027; default -> 0.00081; };
        return m;
    }

    /** Vanilla's rule for effects that pulse: every (base >> amplifier) ticks, every tick once that reaches 0. */
    static boolean pulses(DeathCam.Fx fx, int base) {
        int k = base >> Math.min(fx.amp, 30);
        return k <= 0 || fx.age % k == 0;
    }

    static void tickPotionEffects(Minecraft mc) {
        tickClouds(mc);
        if (DeathCam.effects.isEmpty()) {
            if (DeathCam.ghostInvisible) { if (DeathCam.puppet != null) DeathCam.puppet.setInvisible(false); DeathCam.ghostInvisible = false; }
            return;
        }
        for (DeathCam.Fx fx : new ArrayList<>(DeathCam.effects.values())) {
            if (!DeathCam.superLife) return; // a wither tick can end the extra life; the table was cleared with it
            fx.age++;
            switch (fx.id) {
                case "regeneration" -> { if (pulses(fx, 50) && DeathCam.superHealth < maxHealth()) heal(1.0); }
                case "poison" -> {
                    if (pulses(fx, 25) && DeathCam.superHealth > 1.0) { // poison never kills
                        DeathCam.superHealth = Math.max(1.0, DeathCam.superHealth - 1.0);
                        DeathCam.hurtTicks = Math.max(DeathCam.hurtTicks, 4);
                    }
                }
                case "wither" -> { if (pulses(fx, 40)) { DeathCam.cause("wither"); DeathCam.hurt(mc, 1.0); } }
                case "hunger" -> DeathCam.superExhaustion += 0.005F * (fx.amp + 1);
                case "water_breathing" -> DeathCam.superAir = DeathCam.AIR_MAX;
                case "conduit_power" -> { if (DeathCam.headUnderwater) DeathCam.superAir = DeathCam.AIR_MAX; }
                default -> { }
            }
            if (fx.ticks != DeathCam.FOREVER && --fx.ticks <= 0) {
                DeathCam.effects.remove(fx.id);
                if (fx.id.equals("absorption")) DeathCam.superAbsorb = 0.0;
                if (fx.id.equals("health_boost")) DeathCam.superHealth = Math.min(DeathCam.superHealth, maxHealth());
            }
        }
        if (!hasEffect("absorption") && DeathCam.superAbsorb > 0.0) DeathCam.superAbsorb = 0.0;
        boolean invisible = hasEffect("invisibility");
        if (invisible != DeathCam.ghostInvisible && DeathCam.puppet != null) {
            DeathCam.puppet.setInvisible(invisible);
            DeathCam.ghostInvisible = invisible;
        }
    }

    /** Lingering potions: a cloud that shrinks over 30 seconds and applies a quarter-length dose once a second. */
    static void tickClouds(Minecraft mc) {
        if (DeathCam.clouds.isEmpty() || mc.level == null) return;
        for (int i = DeathCam.clouds.size() - 1; i >= 0; i--) {
            DeathCam.Cloud cl = DeathCam.clouds.get(i);
            cl.age++;
            cl.radius = 3.0 * (1.0 - cl.age / 600.0) - 0.5 * cl.used;
            if (cl.radius <= 0.1 || cl.age >= 600) { DeathCam.clouds.remove(i); continue; }
            if (cl.age % 2 == 0) {
                double ang = Math.random() * Math.PI * 2.0, r = Math.sqrt(Math.random()) * cl.radius;
                mc.level.addParticle(ParticleTypes.WITCH, cl.pos.x + Math.cos(ang) * r, cl.pos.y + 0.1, cl.pos.z + Math.sin(ang) * r, 0.0, 0.02, 0.0);
            }
            if (DeathCam.superLife && DeathCam.camera != null && cl.age % 20 == 0) {
                double dx = DeathCam.camera.getX() - cl.pos.x, dz = DeathCam.camera.getZ() - cl.pos.z, dy = DeathCam.camera.getY() - cl.pos.y;
                if (dx * dx + dz * dz <= cl.radius * cl.radius && dy > -1.0 && dy < 1.8) {
                    cl.used++;
                    applyEffects(mc, cl.fx, 0.5, 0.25, 1);
                }
            }
        }
    }

    static void potionBurst(Minecraft mc, Vec3 at) {
        for (int i = 0; i < 16; i++) {
            mc.level.addParticle(ParticleTypes.WITCH, at.x + (Math.random() - 0.5) * 0.6, at.y + 0.1, at.z + (Math.random() - 0.5) * 0.6,
                    (Math.random() - 0.5) * 0.3, Math.random() * 0.3, (Math.random() - 0.5) * 0.3);
        }
    }

    static void heal(double amount) {
        DeathCam.superHealth = Math.min(maxHealth(), DeathCam.superHealth + amount);
    }
}
