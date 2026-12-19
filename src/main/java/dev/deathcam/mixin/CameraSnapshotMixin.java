package dev.deathcam.mixin;

import dev.deathcam.CameraInfo;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records where the camera ended up this frame (including the third-person offset of F5), for the death marker. */
@Mixin(value = Camera.class, priority = 2000)
public abstract class CameraSnapshotMixin {
	@Inject(method = "alignWithEntity", at = @At("TAIL"), require = 0)
	private void deathcam$snapshot(float partialTick, CallbackInfo ci) {
		CameraInfo.capture(this);
	}
}
