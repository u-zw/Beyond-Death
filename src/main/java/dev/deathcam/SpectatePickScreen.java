package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The Spectate player list: every player your client has loaded nearby. Picking one chooses them and goes back to the menu. */
public final class SpectatePickScreen extends Screen {
    private final Screen back;
    private final Consumer<String> onPick;

    public SpectatePickScreen(Screen back, Consumer<String> onPick) {
        super(Component.literal("Spectate"));
        this.back = back;
        this.onPick = onPick;
    }

    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        List<String> names = new ArrayList<>();
        if (mc.level != null) {
            for (var p : mc.level.players()) {
                if (p == mc.player || p.isRemoved() || p.getName().getString().isEmpty()) continue;
                if (mc.player != null && p.getName().getString().equals(mc.player.getName().getString())) continue; // your own ghost body
                names.add(p.getName().getString());
            }
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        int cols = this.width >= 440 ? 2 : 1, w = 150, rows = Math.max(1, (this.height - 90) / 22);
        int max = rows * cols, shown = Math.min(names.size(), max);
        int cx = this.width / 2, top = 36;
        for (int i = 0; i < shown; i++) {
            int col = i / rows, row = i % rows;
            int x = cols == 1 ? cx - w / 2 : cx - w - 2 + col * (w + 4);
            String n = names.get(i);
            this.addRenderableWidget(Button.builder(Component.literal(n), b -> { onPick.accept(n); onClose(); })
                    .bounds(x, top + row * 22, w, 20).build());
        }
        this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(cx - 50, this.height - 28, 100, 20).build());
        empty = names.isEmpty();
    }

    private boolean empty;

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String t = "Players nearby";
        g.text(this.font, t, (this.width - this.font.width(t)) / 2, 18, 0xFFFFFFFF, true);
        if (empty) {
            String m = "Nobody else is loaded near you.";
            g.text(this.font, m, (this.width - this.font.width(m)) / 2, this.height / 2, 0xFFFF7777, true);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() { Minecraft.getInstance().gui.setScreen(back); }
}
