package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** The Rematch kit list: left click chooses a kit, right click shows everything in it. */
public final class KitScreen extends Screen {
    private final Screen back;
    private final int preview;
    private final boolean forYou; // true: choosing YOUR kit for Second Chance; false: the killer copy's kit
    private final List<int[]> rowBox = new ArrayList<>(); // x, y, w, h of each kit button

    public KitScreen(Screen back) { this(back, -1, false); }

    public KitScreen(Screen back, boolean forYou) { this(back, -1, forYou); }

    private KitScreen(Screen back, int preview, boolean forYou) {
        super(Component.literal(forYou ? "Your kit" : "Killer's kit"));
        this.back = back;
        this.preview = preview;
        this.forYou = forYou;
    }

    @Override
    protected void init() {
        rowBox.clear();
        List<Kits.Kit> kits = Kits.all();
        int rowH = Math.max(14, Math.min(22, (this.height - 100) / Math.max(1, kits.size())));
        int x = this.width / 2 - 190, w = 180, top = 34;
        for (int i = 0; i < kits.size(); i++) {
            final int idx = i;
            Kits.Kit k = kits.get(i);
            boolean on = i == Math.max(0, Math.min(kits.size() - 1, forYou ? DeathCamConfig.yourKit : DeathCamConfig.rematchKit));
            int y = top + i * rowH;
            this.addRenderableWidget(Button.builder(Component.literal((on ? "\u25B6 " : "") + k.name), b -> {
                if (forYou) DeathCamConfig.yourKit = idx; else DeathCamConfig.rematchKit = idx;
                DeathCamConfig.save();
                Minecraft.getInstance().gui.setScreen(new KitScreen(back, preview, forYou));
            }).bounds(x, y, w, rowH - 2).build());
            rowBox.add(new int[] { x, y, w, rowH - 2 });
        }
        int by = this.height - 28;
        this.addRenderableWidget(Button.builder(Component.literal("Kit builder"), b ->
                Minecraft.getInstance().gui.setScreen(new KitBuilderScreen(this.back, -1, forYou))).bounds(this.width / 2 - 155, by, 100, 20).build());
        // which kit you are choosing and building: the killer's (Rematch) or your own (Second Chance)
        this.addRenderableWidget(Button.builder(Component.literal(forYou ? "Building: your kit" : "Building: killer's kit"), b ->
                Minecraft.getInstance().gui.setScreen(new KitScreen(back, -1, !forYou))).bounds(this.width / 2 - 51, by, 102, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(this.width / 2 + 55, by, 100, 20).build());
        if (preview >= Kits.builtinCount() && preview < kits.size()) { // your own kits can be edited or deleted
            int px = this.width / 2 + 10;
            this.addRenderableWidget(Button.builder(Component.literal("Edit"), b ->
                    Minecraft.getInstance().gui.setScreen(new KitBuilderScreen(this.back, preview - Kits.builtinCount(), forYou))).bounds(px, top + 172, 88, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal("Delete"), b -> {
                int ci = preview - Kits.builtinCount();
                if (ci >= 0 && ci < DeathCamConfig.customKits.size()) DeathCamConfig.customKits.remove(ci);
                if (DeathCamConfig.rematchKit >= Kits.builtinCount() + DeathCamConfig.customKits.size()) DeathCamConfig.rematchKit = 0;
                if (DeathCamConfig.yourKit >= Kits.builtinCount() + DeathCamConfig.customKits.size()) DeathCamConfig.yourKit = 0;
                DeathCamConfig.save();
                Minecraft.getInstance().gui.setScreen(new KitScreen(back, -1, forYou));
            }).bounds(px + 92, top + 172, 88, 20).build());
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 1) { // right click: preview the kit under the mouse
            double mx = event.x(), my = event.y();
            for (int i = 0; i < rowBox.size(); i++) {
                int[] r = rowBox.get(i);
                if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                    Minecraft.getInstance().gui.setScreen(new KitScreen(back, i, forYou));
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String t = forYou ? "Your kit (Second Chance)" : "Killer's kit (Rematch)";
        g.text(this.font, t, (this.width - this.font.width(t)) / 2, 14, 0xFFFFFFFF, true);
        int px = this.width / 2 + 10, top = 34;
        List<Kits.Kit> kits = Kits.all();
        if (preview < 0 || preview >= kits.size()) {
            g.text(this.font, "Left click: choose a kit", px, top + 4, 0xFFAAAAAA, true);
            g.text(this.font, "Right click: see what is in it", px, top + 18, 0xFFAAAAAA, true);
            g.text(this.font, "Kit builder: make your own", px, top + 32, 0xFFAAAAAA, true);
            return;
        }
        Kits.Kit k = kits.get(preview);
        g.fill(px - 4, top - 4, px + 184, top + 196, 0xC0000000);
        g.text(this.font, k.name, px, top, 0xFFFFFFFF, true);
        g.text(this.font, k.note, px, top + 12, 0xFFAAAAAA, true);
        String[] labels = { "Main hand", "Off hand", "Helmet", "Chestplate", "Leggings", "Boots" };
        String[] slots = k.slots();
        if (k.isDefault()) {
            g.text(this.font, "No items of its own:", px, top + 34, 0xFFCCCCCC, true);
            g.text(this.font, forYou ? "you get what you lost." : "it keeps the killer's gear.", px, top + 46, 0xFFCCCCCC, true);
            return;
        }
        for (int i = 0; i < 6; i++) {
            int y = top + 28 + i * 20;
            ItemStack st = Kits.stack(slots[i]);
            g.fill(px, y, px + 18, y + 18, 0xFF373737);
            g.fill(px + 1, y + 1, px + 17, y + 17, 0xFF8B8B8B);
            if (!st.isEmpty()) g.item(st, px + 1, y + 1);
            g.text(this.font, labels[i] + ": " + (st.isEmpty() ? "empty" : st.getHoverName().getString()), px + 24, y + 5, 0xFFFFFFFF, true);
        }
        if (k.crystals) g.text(this.font, forYou ? "(crystals are not given to you)" : "Fights with end crystals", px, top + 152, 0xFFFFCC66, true);
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() { Minecraft.getInstance().gui.setScreen(back); }
}
