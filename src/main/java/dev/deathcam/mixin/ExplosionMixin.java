package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ExplosionMixin {
	// TAIL, not HEAD: the handler first hops onto the main thread, and only the second run reaches the end.
	@Inject(method = "handleExplosion", at = @At("TAIL"), require = 0)
	private void deathcam$explosion(ClientboundExplodePacket packet, CallbackInfo ci) {
		DeathCam.onExplosion(packet.center());
	}
}
