package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Entity#isAlive, in case the game's LivingEntity does not override it: the dead player counts as alive while the inventory is open. */
@Mixin(Entity.class)
public abstract class EntityAliveMixin {
	@Inject(method = "isAlive", at = @At("HEAD"), cancellable = true, require = 0)
	private void deathcam$aliveWhileInventory(CallbackInfoReturnable<Boolean> cir) {
		if (DeathCam.keepAlive(this)) cir.setReturnValue(Boolean.TRUE);
	}
}
