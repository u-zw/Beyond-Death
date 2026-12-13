package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin {
	// The ghost body has a made-up UUID, so the game cannot look its skin up by itself: borrow the real player's skin.
	@SuppressWarnings({"rawtypes", "unchecked"})
	@Inject(method = "getSkin", at = @At("HEAD"), cancellable = true, require = 0)
	private void deathcam$borrowRealSkin(CallbackInfoReturnable cir) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null && DeathCam.puppet() != null && (Object) this == DeathCam.puppet()) {
			cir.setReturnValue(mc.player.getSkin());
			return;
		}
		// spectating: the first-person arm is drawn with the real player's skin, so lend it the spectated player's
		if (mc.player != null && DeathCam.spectated() != null && (Object) this == mc.player) {
			cir.setReturnValue(DeathCam.spectated().getSkin());
			return;
		}
		// another DeathCam user's ghost: borrow the skin of the real player it stands for (from the tab list)
		Object lent = dev.deathcam.GhostPeers.skinObject(this);
		if (lent != null) { cir.setReturnValue(lent); return; }
		java.util.UUID real = dev.deathcam.GhostPeers.realUuid(this);
		if (real != null && mc.getConnection() != null) {
			var info = mc.getConnection().getPlayerInfo(real);
			if (info != null) cir.setReturnValue(info.getSkin());
		}
	}
}
