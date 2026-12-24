package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import dev.deathcam.DeathCamConfig;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps the dead player's first-person hands visible only while the hand-render
 * method is building this frame. The real equip-progress fields are restored
 * immediately afterward, so vanilla attack/swing animation remains untouched.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class ItemInHandRendererMixin {
    @Shadow private ItemStack mainHandItem;
    @Shadow private ItemStack offHandItem;
    @Shadow private float mainHandHeight;
    @Shadow private float oMainHandHeight;
    @Shadow private float offHandHeight;
    @Shadow private float oOffHandHeight;

    @Unique private float deathcam$savedMainHandHeight;
    @Unique private float deathcam$savedOldMainHandHeight;
    @Unique private float deathcam$savedOffHandHeight;
    @Unique private float deathcam$savedOldOffHandHeight;
    @Unique private ItemStack deathcam$savedMainHandItem;
    @Unique private boolean deathcam$swappedItem;
    @Unique private boolean deathcam$restoreAfterRender;
    @Unique private boolean deathcam$usedOwner;
    @Unique private ItemStack deathcam$savedOffItem;
    @Unique private boolean deathcam$swappedOff;

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void deathcam$showHandsForThisFrame(CallbackInfo ci) {
        deathcam$restoreAfterRender = DeathCam.isActive();
        if (!deathcam$restoreAfterRender) return;

        if (!DeathCamConfig.showHand && !DeathCam.isGhost() && DeathCam.spectated() == null) { // the menu's "Hand" switch is off: no hand in plain freecam (Reanimate / Second Chance always show it)
            deathcam$restoreAfterRender = false;
            ci.cancel();
            return;
        }

        if (DeathCam.isSuperLife()) DeathCam.mirrorPuppetSwing();
        DeathCam.neutralizeHandSway(); // otherwise held items slide sideways as you turn (see DeathCam)
        deathcam$usedOwner = (DeathCam.isSuperLife() && DeathCam.beginOwnerUse()) // eating / drinking / bow-pull pose for this frame
                | DeathCam.beginSpectatorMirror(); // spectating: their swings and item use

        // Second Chance: the game's own hand animation (swing, dip while the attack recharges, equip). The attack
        // recharge is fed to the player by DeathCam, so nothing needs forcing here.
        if (DeathCam.isSuperLife()) {
            // If the game's own equip animation is stuck lowered (the hand sits off screen), borrow the mod's own
            // equip animation for this frame so the hand always comes up. Otherwise the game's animation is used.
            // The mod's own pull-out (lower, swap, raise) runs whenever it is mid-animation, so switching items always shows it
            // even when the game's own animation does not play for the dead player. Once it has settled the game's takes over.
            boolean modMid = DeathCam.handHeight() < 0.99F || DeathCam.oldHandHeight() < 0.99F;
            if (!modMid) { // the game's own equip animation loses items for the dead player, so draw what is held, fully raised
                // eating / drinking: the hand never dips or re-equips while an item is in use (vanilla does not either),
                // whatever the game's own equip animation does for the dead player; show what is really in hand, fully raised
                deathcam$savedMainHandHeight = mainHandHeight;
                deathcam$savedOldMainHandHeight = oMainHandHeight;
                deathcam$savedOffHandHeight = offHandHeight;
                deathcam$savedOldOffHandHeight = oOffHandHeight;
                try {
                    deathcam$savedMainHandItem = mainHandItem;
                    mainHandItem = DeathCam.currentHandItem();
                    deathcam$swappedItem = true;
                } catch (RuntimeException e) {
                    deathcam$swappedItem = false;
                }
                // the recharge dip after a swing; not while eating or drawing, and a spear would sink out of view
                boolean raised = DeathCam.usingPose() || DeathCam.heldIsSpear();
                mainHandHeight = raised ? 1.0F : DeathCam.maceHeight();
                oMainHandHeight = raised ? 1.0F : DeathCam.oldMaceHeight();
                deathcam$restoreAfterRender = true;
                return;
            }
            if (DeathCam.handAnimating() && (modMid || (mainHandHeight < 0.05F && oMainHandHeight < 0.05F && !DeathCam.attackRecharging()))) {
                deathcam$savedMainHandHeight = mainHandHeight;
                deathcam$savedOldMainHandHeight = oMainHandHeight;
                deathcam$savedOffHandHeight = offHandHeight;
                deathcam$savedOldOffHandHeight = oOffHandHeight;
                try {
                    deathcam$savedMainHandItem = mainHandItem;
                    mainHandItem = DeathCam.handShown();
                    deathcam$swappedItem = true;
                } catch (RuntimeException e) {
                    deathcam$swappedItem = false;
                }
                mainHandHeight = DeathCam.handHeight();
                oMainHandHeight = DeathCam.oldHandHeight();
                return; // restored after rendering
            }
            deathcam$restoreAfterRender = false;
            if (DeathCam.heldIsMace()) {
                deathcam$savedMainHandHeight = mainHandHeight;
                deathcam$savedOldMainHandHeight = oMainHandHeight;
                deathcam$savedOffHandHeight = offHandHeight;
                deathcam$savedOldOffHandHeight = oOffHandHeight;
                deathcam$swappedItem = false;
                deathcam$swappedOff = false;
                mainHandHeight = DeathCam.maceHeight();
                oMainHandHeight = DeathCam.oldMaceHeight();
                deathcam$restoreAfterRender = true;
                return;
            }
            if (DeathCam.heldIsSpear()) { // the long recharge dip would hold a spear below the screen after a jab
                deathcam$savedMainHandHeight = mainHandHeight;
                deathcam$savedOldMainHandHeight = oMainHandHeight;
                deathcam$savedOffHandHeight = offHandHeight;
                deathcam$savedOldOffHandHeight = oOffHandHeight;
                deathcam$swappedItem = false;
                deathcam$swappedOff = false;
                mainHandHeight = 1.0F;
                oMainHandHeight = 1.0F;
                deathcam$restoreAfterRender = true;
            }
            return;
        }

        deathcam$savedMainHandHeight = mainHandHeight;
        deathcam$savedOldMainHandHeight = oMainHandHeight;
        deathcam$savedOffHandHeight = offHandHeight;
        deathcam$savedOldOffHandHeight = oOffHandHeight;

        // Use fully equipped values only for this render pass. Swing progress
        // is still read from the player normally and therefore animates as usual.
        deathcam$swappedItem = false;
        if (DeathCam.spectated() != null) { // their hand: dips when they place or throw, lowers when they switch
            try {
                deathcam$savedMainHandItem = mainHandItem;
                mainHandItem = DeathCam.spectShown();
                mainHandHeight = DeathCam.spectHeight();
                oMainHandHeight = DeathCam.oldSpectHeight();
                deathcam$swappedItem = true;
            } catch (RuntimeException e) {
            }
        } else if (DeathCam.handAnimating()) { // our own equip animation: lower, swap, raise
            try {
                deathcam$savedMainHandItem = mainHandItem;
                mainHandItem = DeathCam.handShown();
                mainHandHeight = DeathCam.handHeight();
                oMainHandHeight = DeathCam.oldHandHeight();
                deathcam$swappedItem = true;
            } catch (RuntimeException e) {
            }
        }
        if (!deathcam$swappedItem) {
            mainHandHeight = 1.0F;
            oMainHandHeight = 1.0F;
            { // plain freecam: show what is really in hand, never a stale item
                try {
                    deathcam$savedMainHandItem = mainHandItem;
                    mainHandItem = DeathCam.currentHandItem();
                    deathcam$swappedItem = true;
                } catch (RuntimeException e) {
                }
            }
        }
        offHandHeight = 1.0F;
        oOffHandHeight = 1.0F;
        if (DeathCam.spectated() != null) { offHandHeight = DeathCam.spectOffHeight(); oOffHandHeight = DeathCam.oldSpectOffHeight(); }
        ItemStack theirOff = DeathCam.spectatedOffhand(); // spectating: their off hand as well
        if (theirOff != null) {
            try {
                deathcam$savedOffItem = offHandItem;
                offHandItem = theirOff;
                deathcam$swappedOff = true;
            } catch (RuntimeException e) {
            }
        }
    }

    @Inject(method = "renderHandsWithItems", at = @At("RETURN"))
    private void deathcam$restoreHandStateAfterRender(CallbackInfo ci) {
        if (deathcam$usedOwner) { DeathCam.endOwnerUse(); DeathCam.endSpectatorMirror(); deathcam$usedOwner = false; }
        if (!deathcam$restoreAfterRender) return;

        mainHandHeight = deathcam$savedMainHandHeight;
        oMainHandHeight = deathcam$savedOldMainHandHeight;
        if (deathcam$swappedItem) {
            try { mainHandItem = deathcam$savedMainHandItem; } catch (RuntimeException ignored) { }
        }
        deathcam$swappedItem = false;
        if (deathcam$swappedOff) {
            try { offHandItem = deathcam$savedOffItem; } catch (RuntimeException ignored) { }
        }
        deathcam$swappedOff = false;
        offHandHeight = deathcam$savedOffHandHeight;
        oOffHandHeight = deathcam$savedOldOffHandHeight;
        deathcam$restoreAfterRender = false;
    }
}
