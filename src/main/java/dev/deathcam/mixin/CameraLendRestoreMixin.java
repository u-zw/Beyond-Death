package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Second half of CameraLendMixin: runs after other camera mods and gives the camera its ghost body back. */
@Mixin(value = Camera.class, priority = 1500)
public abstract class CameraLendRestoreMixin {
	@Shadow private Entity entity;

	@Inject(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), require = 0)
	private void deathcam$returnBody(CallbackInfo ci) {
		Entity lent = DeathCam.cameraLent;
		if (lent != null) {
			this.entity = lent;
			DeathCam.cameraLent = null;
		}
	}

	// Many freelook mods hook right after the camera's rotation is set, so your player is lent around that call too.
	@Inject(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V", shift = At.Shift.AFTER), require = 0)
	private void deathcam$returnAfterRotation(CallbackInfo ci) {
		deathcam$returnBody(ci);
	}
}
