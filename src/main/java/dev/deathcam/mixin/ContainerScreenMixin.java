package dev.deathcam.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.deathcam.DeathCam;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A container screen closes itself every tick when its player is dead; DeathCam's local inventory must stay open. */
@Mixin(AbstractContainerScreen.class)
public abstract class ContainerScreenMixin {
	@WrapOperation(method = "tick",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;closeContainer()V"), require = 0)
	private void deathcam$stayOpen(LocalPlayer player, Operation<Void> original) {
		if (DeathCam.keepAlive(player)) return;
		original.call(player);
	}
}
