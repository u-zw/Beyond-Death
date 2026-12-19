package dev.deathcam.mixin;

import dev.deathcam.ClipRecorder;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Gives the clip recorder a call at the end of every rendered frame (only used by the Smooth clip quality). */
@Mixin(Minecraft.class)
public class ClipFrameMixin {
	@Inject(method = "runTick", at = @At("TAIL"), require = 0)
	private void deathcam$frame(boolean advance, CallbackInfo ci) {
		try {
			ClipRecorder.frame((Minecraft) (Object) this);
		} catch (RuntimeException ignored) { }
	}
}
