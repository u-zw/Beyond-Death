package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Practice: pick a player you saw recently and fight a copy of them (client-side only, like Rematch). */
public final class PracticePickScreen extends Screen {
    private final Screen back;
    private boolean empty;

    public PracticePickScreen(Screen back) {
        super(Component.literal("Practice"));
        this.back = back;
    }

    @Override
    protected void init() {
        List<KillerDuel.Entry> list = KillerDuel.recentPlayers();
        int w = 200, cx = this.width / 2, top = 40, rows = Math.max(1, (this.height - 100) / 22);
        for (int i = 0; i < Math.min(list.size(), rows); i++) {
            KillerDuel.Entry e = list.get(i);
            String label = e.name() + (e.skill() >= 0 ? "  (skill " + e.skill() + "%)" : "  (not enough seen)");
            this.addRenderableWidget(Button.builder(Component.literal(label), b -> start(e)).bounds(cx - w / 2, top + i * 22, w, 20).build());
        }
        this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(cx - 50, this.height - 28, 100, 20).build());
        empty = list.isEmpty();
    }

    private void start(KillerDuel.Entry e) {
        Minecraft mc = Minecraft.getInstance();
        if (DeathCam.isSuperLife()) DeathCam.setSuperLife(false); // end the current fight first
        if (!KillerDuel.practice(e.id())) return;
        if (!DeathCam.isGhost()) DeathCam.setGhostMode(mc, true);
        DeathCam.setSuperLife(true);
        mc.gui.setScreen(null); // the fight starts after a 3 second countdown
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String t = "Practice: fight a copy of...";
        g.text(this.font, t, (this.width - this.font.width(t)) / 2, 18, 0xFFFFFFFF, true);
        if (empty) {
            String m = "Nobody has been near you lately.";
            g.text(this.font, m, (this.width - this.font.width(m)) / 2, this.height / 2, 0xFFFF7777, true);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() { Minecraft.getInstance().gui.setScreen(back); }
}
