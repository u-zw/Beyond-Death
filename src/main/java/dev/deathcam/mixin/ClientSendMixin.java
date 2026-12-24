package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import dev.deathcam.ItemUi;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientSendMixin {
	// Sign and book edits made while dead are applied locally instead of being sent for a sign or book the server does not have.
	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true, require = 0)
	private void deathcam$keepEditsLocal(Packet<?> packet, CallbackInfo ci) {
		if (ItemUi.onOutgoingPacket(packet) || DeathCam.keepContainerLocal(packet)) ci.cancel();
	}
}
