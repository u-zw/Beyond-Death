package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Camera mods (Freelook, Perspective...) only act when the camera's entity is the LocalPlayer. While you are a ghost the
 * camera follows the ghost body instead, so those mods did nothing and the view froze. At the point where the
 * third-person camera is positioned, this lends the camera your LocalPlayer (priority 500, runs before such mods) and
 * CameraLendRestoreMixin (priority 1500, runs after them) gives the ghost body back. The camera's position was already
 * set from the ghost body by then, so only the rotation a camera mod applies in between is affected.
 */
@Mixin(value = Camera.class, priority = 500)
public abstract class CameraLendMixin {
	@Shadow private Entity entity;

	@Inject(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), require = 0)
	private void deathcam$lendPlayer(CallbackInfo ci) {
		DeathCam.cameraLent = null;
		if (DeathCam.owner() == null) return;
		boolean ghostBody = DeathCam.isGhost() && this.entity == DeathCam.puppet();
		boolean spectated = DeathCam.spectated() != null && this.entity == DeathCam.spectated(); // Freelook works while spectating too
		if (ghostBody || spectated) {
			DeathCam.cameraLent = this.entity;
			this.entity = DeathCam.owner();
		}
	}

	// Many freelook mods hook right after the camera's rotation is set, so your player is lent around that call too.
	@Inject(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"), require = 0)
	private void deathcam$lendForRotation(CallbackInfo ci) {
		deathcam$lendPlayer(ci);
	}
}
