package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Shown the first time Clipping is switched on. */
public final class ClipWarningScreen extends Screen {
    private final Screen parent;

    public ClipWarningScreen(Screen parent) {
        super(Component.literal("Clipping warning"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2, y = this.height / 2 + 28;
        this.addRenderableWidget(Button.builder(Component.literal("Enable anyway"), b -> {
            DeathCamConfig.clipping = true;
            DeathCamConfig.clipWarned = true;
            DeathCamConfig.save();
            Minecraft.getInstance().gui.setScreen(parent);
        }).bounds(cx - 102, y, 100, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
                .bounds(cx + 2, y, 100, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String[] lines = {
                "WARNING: high chance of crashing",
                "Clipping watches the game picture all the time. It is experimental,",
                "uses a lot of memory and can crash the game.",
                "A clip is saved automatically every time you die."
        };
        int y = this.height / 2 - 40;
        for (int i = 0; i < lines.length; i++) {
            g.text(this.font, lines[i], (this.width - this.font.width(lines[i])) / 2, y + i * 12 + (i > 0 ? 6 : 0),
                    i == 0 ? 0xFFFF5555 : 0xFFE0E0E0, true);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }
}
