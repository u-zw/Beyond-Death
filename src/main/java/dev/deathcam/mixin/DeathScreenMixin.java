package dev.deathcam.mixin;

import dev.deathcam.DeathCam;
import dev.deathcam.LostItemsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DeathScreen.class)
public abstract class DeathScreenMixin extends Screen {
	protected DeathScreenMixin(Component title) { super(title); }

	// After a second chance runs out the title reads "You died, again." instead of "You died!".
	@ModifyArg(method = "<init>",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;<init>(Lnet/minecraft/network/chat/Component;)V"),
		index = 0, require = 0)
	private static Component deathcam$diedAgainTitle(Component original) {
		return DeathCam.diedAgain() ? Component.literal("You died, again.") : original;
	}

	// First death ever: a short note on what this mod adds.
	@Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
	private void deathcam$introTips(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
		if (introNow) { // first death ever: a short note on what this mod adds
			String[] lines = {
				"Beyond Death tips (shown once)",
				"Freecam: look around from where you died",
				"Lost items: what you dropped, and where",
				"Copy coords: save your death location"
			};
			int w = 0;
			for (String l : lines) w = Math.max(w, this.font.width(l));
			int x = 6, y = 6;
			graphics.fill(x - 3, y - 3, x + w + 3, y + lines.length * 11 + 1, 0xA0000000);
			for (int i = 0; i < lines.length; i++) graphics.text(this.font, lines[i], x, y + i * 11, i == 0 ? 0xFFFFE080 : 0xFFFFFFFF, true);
		}
	}

	// The server's death message ("X was slain by Y using [Sword]") is stored on the death screen: keep it for the Lost items menu.
	@Inject(method = "init", at = @At("HEAD"), require = 0)
	private void deathcam$readCause(CallbackInfo ci) {
		try {
			for (var f : DeathScreen.class.getDeclaredFields()) {
				if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) && f.getType() == Component.class && f.getName().equals("causeOfDeath")) {
					f.setAccessible(true);
					Component c = (Component) f.get(this);
					if (c != null) dev.deathcam.DeathCam.setDeathCause(c.getString());
					return;
				}
			}
		} catch (ReflectiveOperationException | RuntimeException ignored) { }
	}

	@Unique private boolean introNow;

	@Inject(method = "init", at = @At("TAIL"))
	private void deathcam$addButton(CallbackInfo ci) {
		if (!dev.deathcam.DeathCamConfig.introShown) { // first death ever: show the tips on this screen, never again
			introNow = true;
			dev.deathcam.DeathCamConfig.introShown = true;
			dev.deathcam.DeathCamConfig.save();
		}
		this.addRenderableWidget(Button.builder(Component.literal("Freecam"),
				b -> DeathCam.enter(Minecraft.getInstance()))
			.bounds(this.width / 2 - 100, this.height / 4 + 120, 200, 20).build());
		int nextY = this.height / 4 + 144; // the buttons that are switched on stack up under Freecam with no gaps
		if (dev.deathcam.DeathCamConfig.deathLostItems) this.addRenderableWidget(Button.builder(Component.literal("Lost items"),
				b -> Minecraft.getInstance().gui.setScreen(new LostItemsScreen(this)))
			.bounds(this.width / 2 - 100, nextY, 200, 20).build());
		if (dev.deathcam.DeathCamConfig.deathLostItems) nextY += 24;
		if (dev.deathcam.DeathCamConfig.deathCopyCoords) {
		Button copy = Button.builder(Component.literal("Copy coords"), b -> {
				if (DeathCam.copyDeathCoords(Minecraft.getInstance())) b.setMessage(Component.literal("Copied!"));
			}).bounds(this.width / 2 - 100, nextY, 200, 20).build();
		copy.active = DeathCam.hasDeathCoords();
		this.addRenderableWidget(copy);
		}
	}
}
