package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Priority above the default (1000) so other camera mods (Freecam, Freelook...) that hook the same method run first and win.
@Mixin(value = Entity.class, priority = 1500)
public abstract class EntityMixin {
	// Mouse look calls player.turn(). Instead of cancelling it (which fought with camera mods such as Freelook and
	// Freecam that handle the mouse themselves), let it run on the dead player and move whatever rotation it caused
	// onto the freecam / ghost body afterwards. If another mod swallowed the turn, nothing changed and nothing moves.
	@Unique private boolean deathcam$tracking;
	@Unique private float deathcam$y, deathcam$x, deathcam$yo, deathcam$xo;

	// The Second Chance rematch copy has a red outline.
	@Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true, require = 0)
	private void deathcam$redOutline(CallbackInfoReturnable<Integer> cir) {
		if (dev.deathcam.KillerDuel.owns((Entity) (Object) this)) cir.setReturnValue(0xFF2020);
	}

	@Inject(method = "turn", at = @At("HEAD"), require = 0)
	private void deathcam$turnStart(double yRot, double xRot, CallbackInfo ci) {
		deathcam$tracking = DeathCam.isActive() && (Object) this == Minecraft.getInstance().player;
		if (deathcam$tracking) {
			Entity self = (Entity) (Object) this;
			deathcam$y = self.getYRot(); deathcam$x = self.getXRot();
			deathcam$yo = self.yRotO; deathcam$xo = self.xRotO;
		}
	}

	@Inject(method = "turn", at = @At("TAIL"), require = 0)
	private void deathcam$turnEnd(double yRot, double xRot, CallbackInfo ci) {
		if (!deathcam$tracking) return;
		deathcam$tracking = false;
		Entity self = (Entity) (Object) this;
		float dy = self.getYRot() - deathcam$y;
		float dx = self.getXRot() - deathcam$x;
		self.setYRot(deathcam$y); self.setXRot(deathcam$x); // the corpse itself never turns
		self.yRotO = deathcam$yo; self.xRotO = deathcam$xo;
		if (dy == 0.0F && dx == 0.0F) return;
		Entity look = DeathCam.lookEntity();
		if (look == null) return;
		float oldX = look.getXRot();
		look.setYRot(look.getYRot() + dy);
		look.setXRot(Math.max(-90.0F, Math.min(90.0F, oldX + dx)));
		look.yRotO += dy;
		look.xRotO += look.getXRot() - oldX;
		DeathCam.syncHeadYaw(look, dy);
	}

	// The ghost body's glow outline is red instead of the default white.
	@Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
	private void deathcam$ghostOutlineColor(CallbackInfoReturnable<Integer> cir) {
		if (DeathCam.puppet() != null && (Object) this == DeathCam.puppet()) {
			cir.setReturnValue(0xFFFF2020);
		}
	}

	// Burning in Second Chance: vanilla's screen flames (drawn for the player) and the flames on the ghost body (F5).
	@Inject(method = "isOnFire", at = @At("HEAD"), cancellable = true, require = 0)
	private void deathcam$burning(CallbackInfoReturnable<Boolean> cir) {
		Object self = this;
		// The ghost body, and your dead body while you walk as a ghost, burn only when Second Chance has set you on fire
		// (a death on fire must not leave the body lit).
		if (self == DeathCam.puppet() || (DeathCam.isGhost() && self == Minecraft.getInstance().player)) cir.setReturnValue(DeathCam.isBurning());
	}
}
