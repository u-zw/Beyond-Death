package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** "Are you sure you want to delete this clip?" with Delete and Cancel. Cancel (or Esc) goes back to where it came from. */
public final class ClipDeleteScreen extends Screen {
    private final Screen back;
    private final String clipName;
    private final Runnable onConfirm;
    private final String question;

    public ClipDeleteScreen(Screen back, String clipName, Runnable onConfirm) {
        this(back, clipName, "Are you sure you want to delete this clip?", onConfirm);
    }

    public ClipDeleteScreen(Screen back, String clipName, String question, Runnable onConfirm) {
        super(Component.literal("Delete clip"));
        this.back = back;
        this.clipName = clipName;
        this.question = question;
        this.onConfirm = onConfirm;
    }

    @Override
    protected void init() {
        int cx = this.width / 2, y = this.height / 2 + 14;
        this.addRenderableWidget(Button.builder(Component.literal("Delete"), b -> onConfirm.run()).bounds(cx - 102, y, 100, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(cx + 2, y, 100, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String[] lines = { question, clipName, "This cannot be undone." };
        int y = this.height / 2 - 30;
        for (int i = 0; i < lines.length; i++) {
            g.text(this.font, lines[i], (this.width - this.font.width(lines[i])) / 2, y + i * 12, i == 0 ? 0xFFFF5555 : i == 1 ? 0xFFFFFFFF : 0xFFAAAAAA, true);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(back);
    }
}
