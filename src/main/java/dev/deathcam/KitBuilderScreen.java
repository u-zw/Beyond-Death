package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Builds your own Rematch kit: pick an item for each slot with the arrows, then save it. */
public final class KitBuilderScreen extends Screen {
    private static final String[][] OPTS = { Kits.MAIN, Kits.OFF, Kits.HEAD, Kits.CHEST, Kits.LEGS, Kits.FEET };
    private static final String[] LABELS = { "Main hand", "Off hand", "Helmet", "Chestplate", "Leggings", "Boots" };

    private final Screen back;
    private final int editing; // index among your own kits, or -1 for a new one
    private final int[] sel = new int[6];
    private boolean crystals;
    private String name;
    private final Button[] labels = new Button[6];
    private Button crystalButton;

    private final boolean forYou;

    public KitBuilderScreen(Screen back, int editing) { this(back, editing, false); }

    public KitBuilderScreen(Screen back, int editing, boolean forYou) {
        super(Component.literal("Kit builder"));
        this.back = back;
        this.editing = editing;
        this.forYou = forYou;
        this.name = "Custom " + (Kits.customCount() + 1);
        if (editing >= 0 && editing < Kits.customCount()) {
            Kits.Kit k = Kits.get(Kits.builtinCount() + editing);
            this.name = k.name;
            this.crystals = k.crystals;
            String[] s = k.slots();
            for (int i = 0; i < 6; i++) {
                String id = s[i] == null ? "none" : s[i];
                for (int j = 0; j < OPTS[i].length; j++) if (OPTS[i][j].equals(id)) sel[i] = j;
            }
        }
    }

    private Component labelFor(int i) {
        ItemStack st = Kits.stack(OPTS[i][sel[i]]);
        return Component.literal(LABELS[i] + ": " + (st.isEmpty() ? "empty" : st.getHoverName().getString()));
    }

    private Component crystalLabel() { return Component.literal("Fights with end crystals: " + (crystals ? "ON" : "OFF")); }

    @Override
    protected void init() {
        int cx = this.width / 2, top = 34;
        for (int i = 0; i < 6; i++) {
            final int row = i;
            int y = top + i * 24;
            this.addRenderableWidget(Button.builder(Component.literal("<"), b -> step(row, -1)).bounds(cx - 120, y, 20, 20).build());
            labels[i] = Button.builder(labelFor(i), b -> step(row, 1)).bounds(cx - 98, y, 196, 20).build();
            this.addRenderableWidget(labels[i]);
            this.addRenderableWidget(Button.builder(Component.literal(">"), b -> step(row, 1)).bounds(cx + 100, y, 20, 20).build());
        }
        crystalButton = Button.builder(crystalLabel(), b -> { crystals = !crystals; b.setMessage(crystalLabel()); })
                .bounds(cx - 98, top + 6 * 24, 196, 20).build();
        this.addRenderableWidget(crystalButton);
        Button save = Button.builder(Component.literal(editing >= 0 ? "Save changes" : "Save kit"), b -> save()).bounds(cx - 100, this.height - 28, 96, 20).build();
        save.active = editing >= 0 || Kits.customCount() < Kits.MAX_CUSTOM;
        this.addRenderableWidget(save);
        this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(cx + 4, this.height - 28, 96, 20).build());
    }

    private void step(int row, int d) {
        int n = OPTS[row].length;
        sel[row] = (sel[row] + d + n) % n;
        if (labels[row] != null) labels[row].setMessage(labelFor(row));
    }

    private void save() {
        String[] slots = new String[6];
        for (int i = 0; i < 6; i++) slots[i] = OPTS[i][sel[i]];
        String enc = Kits.encode(name, slots, crystals);
        if (editing >= 0 && editing < DeathCamConfig.customKits.size()) {
            DeathCamConfig.customKits.set(editing, enc);
            if (forYou) DeathCamConfig.yourKit = Kits.builtinCount() + editing; else DeathCamConfig.rematchKit = Kits.builtinCount() + editing;
        } else if (DeathCamConfig.customKits.size() < Kits.MAX_CUSTOM) {
            DeathCamConfig.customKits.add(enc);
            int created = Kits.builtinCount() + DeathCamConfig.customKits.size() - 1; // the new kit is chosen right away
            if (forYou) DeathCamConfig.yourKit = created; else DeathCamConfig.rematchKit = created;
        }
        DeathCamConfig.save();
        Minecraft.getInstance().gui.setScreen(new KitScreen(back, forYou));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String t = "Kit builder: " + name;
        g.text(this.font, t, (this.width - this.font.width(t)) / 2, 14, 0xFFFFFFFF, true);
        int cx = this.width / 2, top = 34;
        for (int i = 0; i < 6; i++) {
            ItemStack st = Kits.stack(OPTS[i][sel[i]]);
            if (!st.isEmpty()) g.item(st, cx - 142, top + i * 24 + 2);
        }
        if (editing < 0 && Kits.customCount() >= Kits.MAX_CUSTOM) {
            String m = "You already have " + Kits.MAX_CUSTOM + " own kits: delete one first.";
            g.text(this.font, m, (this.width - this.font.width(m)) / 2, top + 6 * 24 + 28, 0xFFFF7777, true);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() { Minecraft.getInstance().gui.setScreen(new KitScreen(back, forYou)); }
}
