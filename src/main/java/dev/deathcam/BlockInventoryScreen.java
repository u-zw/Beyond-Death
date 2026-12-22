package dev.deathcam;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Anvil, dispenser, dropper and hopper screens that work on your own screen (Second Chance). Dispensers, droppers and
 * hoppers keep what you put in for this session (and start from what you saw there last). The name contains
 * "Inventory" so the gear guard treats it like the inventory screen.
 */
public final class BlockInventoryScreen extends Screen {
    enum Kind { ANVIL, DISPENSER, DROPPER, HOPPER }

    private static final int W = 176, RESULT = 50, INV = 100;
    private static final Map<String, ItemStack[]> STORE = new HashMap<>();

    private final Kind kind;
    private final ItemStack[] top;
    private ItemStack cursor = ItemStack.EMPTY;
    private ItemStack result = ItemStack.EMPTY;
    private AnvilLogic.Out anvil = new AnvilLogic.Out();
    private EditBox nameBox;
    private boolean settingName, returned;
    private Object lastLeft;
    private int px, py, h, invY;

    private BlockInventoryScreen(Kind kind, ItemStack[] top) {
        super(Component.literal(switch (kind) { case ANVIL -> "Repair & Name"; case DISPENSER -> "Dispenser"; case DROPPER -> "Dropper"; case HOPPER -> "Item Hopper"; }));
        this.kind = kind;
        this.top = top;
    }

    /** Opens the screen for the block at pos, or says why not. */
    static void open(Minecraft mc, Kind kind, BlockPos pos) {
        if (!DeathCam.canReceiveItems()) { mc.gui.hud.setOverlayMessage(Component.literal("Your gear is not ready yet"), false); return; }
        ItemStack[] top;
        if (kind == Kind.ANVIL) {
            top = new ItemStack[2];
            java.util.Arrays.fill(top, ItemStack.EMPTY);
        } else {
            String key = mc.level.dimension() + "@" + pos.asLong();
            top = STORE.get(key);
            if (top == null) {
                top = new ItemStack[kind == Kind.HOPPER ? 5 : 9];
                java.util.Arrays.fill(top, ItemStack.EMPTY);
                ContainerMemory.Seen seen = ContainerMemory.get(mc.level, pos);
                if (seen != null) for (int i = 0; i < top.length && i < seen.items.length; i++) if (seen.items[i] != null) top[i] = seen.items[i].copy();
                STORE.put(key, top);
            }
        }
        DeathCam.openLocalScreen(mc, new BlockInventoryScreen(kind, top));
    }

    @Override
    protected void init() {
        h = kind == Kind.HOPPER ? 133 : 166;
        invY = kind == Kind.HOPPER ? 51 : 84;
        px = this.width / 2 - W / 2;
        py = this.height / 2 - h / 2;
        if (kind == Kind.ANVIL) {
            nameBox = new EditBox(this.font, px + 62, py + 24, 103, 12, Component.literal("Name"));
            nameBox.setMaxLength(50);
            nameBox.setResponder(t -> { if (!settingName) recompute(); });
            this.addRenderableWidget(nameBox);
            this.setInitialFocus(nameBox);
            recompute();
        }
    }

    // ---- layout -----------------------------------------------------------------------------------------------

    private int slotX(int id) {
        if (id == RESULT) return px + 134;
        if (id >= INV) return px + 8 + ((id - INV) % 9) * 18;
        return switch (kind) {
            case ANVIL -> px + (id == 0 ? 27 : 76);
            case HOPPER -> px + 44 + id * 18;
            default -> px + 62 + (id % 3) * 18;
        };
    }

    private int slotY(int id) {
        if (id == RESULT) return py + 47;
        if (id >= INV) { int i = id - INV; return i < 9 ? py + invY + 58 : py + invY + ((i - 9) / 9) * 18; }
        return switch (kind) {
            case ANVIL -> py + 47;
            case HOPPER -> py + 20;
            default -> py + 17 + (id / 3) * 18;
        };
    }

    private static Inventory inv() { return DeathCam.owner().getInventory(); }

    private ItemStack get(int id) {
        if (id == RESULT) return result;
        if (id >= INV) return inv().getItem(id - INV);
        return top[id];
    }

    private void set(int id, ItemStack st) {
        if (id == RESULT) return;
        if (id >= INV) inv().setItem(id - INV, st);
        else top[id] = st;
    }


    private int slotAt(double mx, double my) {
        for (int id = 0; id < top.length; id++) if (hit(id, mx, my)) return id;
        if (kind == Kind.ANVIL && hit(RESULT, mx, my)) return RESULT;
        for (int i = 0; i < 36; i++) if (hit(INV + i, mx, my)) return INV + i;
        return -1;
    }

    private boolean hit(int id, double mx, double my) {
        int x = slotX(id), y = slotY(id);
        return mx >= x && mx < x + 18 && my >= y && my < y + 18;
    }

    // ---- anvil ------------------------------------------------------------------------------------------------

    private void recompute() {
        if (kind != Kind.ANVIL) return;
        ItemStack left = top[0];
        Object key = left.isEmpty() ? null : left.getItem();
        if (key != lastLeft) {
            lastLeft = key;
            settingName = true;
            nameBox.setValue(left.isEmpty() ? "" : left.getHoverName().getString());
            settingName = false;
        }
        anvil = AnvilLogic.compute(left, top[1], nameBox == null ? "" : nameBox.getValue());
        result = anvil.stack;
    }

    private void takeResult(boolean shift) {
        if (result.isEmpty()) return;
        ItemStack out = result.copy();
        if (!shift) {
            if (cursor.isEmpty()) cursor = out;
            else if (ItemStack.isSameItemSameComponents(cursor, out) && cursor.getCount() + out.getCount() <= cursor.getMaxStackSize()) cursor.grow(out.getCount());
            else return;
        } else {
            giveOrThrow(Minecraft.getInstance(), out);
        }
        top[0] = ItemStack.EMPTY;
        if (!top[1].isEmpty()) {
            if (anvil.useRight > 0 && anvil.useRight < top[1].getCount()) top[1].shrink(anvil.useRight);
            else top[1] = ItemStack.EMPTY;
        }
        lastLeft = null;
        recompute();
    }

    // ---- clicks -----------------------------------------------------------------------------------------------

    private void click(int id, int button, boolean shift) {
        if (id == RESULT) { takeResult(shift); return; }
        ItemStack s = get(id);
        if (shift) { quickMove(id); recompute(); return; }
        if (button == 0) {
            if (cursor.isEmpty()) { cursor = s; set(id, ItemStack.EMPTY); }
            else if (s.isEmpty()) { set(id, cursor); cursor = ItemStack.EMPTY; }
            else if (ItemStack.isSameItemSameComponents(s, cursor)) {
                int move = Math.min(s.getMaxStackSize() - s.getCount(), cursor.getCount());
                s.grow(move); cursor.shrink(move);
                if (cursor.isEmpty()) cursor = ItemStack.EMPTY;
            } else { set(id, cursor); cursor = s; }
        } else if (button == 1) {
            if (cursor.isEmpty()) {
                if (!s.isEmpty()) { cursor = s.split((s.getCount() + 1) / 2); if (s.isEmpty()) set(id, ItemStack.EMPTY); }
            } else if (s.isEmpty()) { set(id, cursor.split(1)); if (cursor.isEmpty()) cursor = ItemStack.EMPTY; }
            else if (ItemStack.isSameItemSameComponents(s, cursor) && s.getCount() < s.getMaxStackSize()) {
                s.grow(1); cursor.shrink(1);
                if (cursor.isEmpty()) cursor = ItemStack.EMPTY;
            } else { set(id, cursor); cursor = s; }
        }
        recompute();
    }

    /** Shift click: from the block's slots to your inventory; from your inventory into the block's slots (anvil: left, then right). */
    private void quickMove(int id) {
        ItemStack s = get(id);
        if (s.isEmpty()) return;
        if (id < INV) {
            DeathCam.giveLocal(s);
            if (s.isEmpty()) set(id, ItemStack.EMPTY);
            return;
        }
        for (int pass = 0; pass < 2 && !s.isEmpty(); pass++) {
            for (int i = 0; i < top.length && !s.isEmpty(); i++) {
                ItemStack t = top[i];
                if (pass == 0 && !t.isEmpty() && ItemStack.isSameItemSameComponents(t, s)) {
                    int move = Math.min(t.getMaxStackSize() - t.getCount(), s.getCount());
                    t.grow(move); s.shrink(move);
                } else if (pass == 1 && t.isEmpty()) {
                    top[i] = s.copy();
                    s.setCount(0);
                }
            }
        }
        if (s.isEmpty()) set(id, ItemStack.EMPTY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int id = slotAt(event.x(), event.y());
        if (id >= 0 && (event.button() == 0 || event.button() == 1)) {
            click(id, event.button(), Minecraft.getInstance().options.keyShift.isDown());
            return true;
        }
        if (id < 0 && !cursor.isEmpty() && (event.x() < px || event.x() > px + W || event.y() < py || event.y() > py + h)) {
            ItemStack out = event.button() == 1 ? cursor.split(1) : cursor;
            if (event.button() != 1) cursor = ItemStack.EMPTY;
            else if (cursor.isEmpty()) cursor = ItemStack.EMPTY;
            Loot.throwStack(Minecraft.getInstance(), out);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (nameBox != null && nameBox.isFocused()) return super.keyPressed(event); // typing a name: "E" must not close it
        if (Minecraft.getInstance().options.keyInventory.matches(event)) { onClose(); return true; }
        return super.keyPressed(event);
    }

    // ---- drawing ----------------------------------------------------------------------------------------------

    private static void panel(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        g.fill(x0 + 1, y0, x1 - 1, y1, 0xFF000000);
        g.fill(x0, y0 + 1, x1, y1 - 1, 0xFF000000);
        g.fill(x0 + 1, y0 + 1, x1 - 2, y1 - 2, 0xFFFFFFFF);
        g.fill(x0 + 3, y0 + 3, x1 - 1, y1 - 1, 0xFF555555);
        g.fill(x0 + 3, y0 + 3, x1 - 3, y1 - 3, 0xFFC6C6C6);
    }

    private void slot(GuiGraphicsExtractor g, int x, int y, ItemStack st, boolean over) {
        g.fill(x, y, x + 18, y + 18, 0xFF8B8B8B);
        g.fill(x, y, x + 17, y + 17, 0xFF373737);
        g.fill(x + 1, y + 1, x + 18, y + 18, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
        if (st != null && !st.isEmpty()) {
            g.item(st, x + 1, y + 1);
            g.itemDecorations(this.font, st, x + 1, y + 1);
        }
        if (over) g.fill(x + 1, y + 1, x + 17, y + 17, 0x80FFFFFF);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        panel(g, px, py, px + W, py + h);
        g.text(this.font, this.title.getString(), px + 8, py + 6, 0xFF404040, false);
        g.text(this.font, "Inventory", px + 8, py + invY - 12, 0xFF404040, false);
        if (kind == Kind.ANVIL) {
            g.text(this.font, "+", px + 56, py + 52, 0xFF404040, false);
            g.fill(px + 100, py + 53, px + 126, py + 57, 0xFF8B8B8B); // arrow
            if (!result.isEmpty()) g.text(this.font, "Cost: " + anvil.cost + " (free for a ghost)", px + 8, py + 70, 0xFF407040, false);
        }
        super.extractRenderState(g, mouseX, mouseY, partialTick); // the name box
        ItemStack hovered = ItemStack.EMPTY;
        for (int id = 0; id < top.length; id++) hovered = drawSlot(g, id, mouseX, mouseY, hovered);
        if (kind == Kind.ANVIL) hovered = drawSlot(g, RESULT, mouseX, mouseY, hovered);
        for (int i = 0; i < 36; i++) hovered = drawSlot(g, INV + i, mouseX, mouseY, hovered);
        if (!hovered.isEmpty()) {
            String t = hovered.getHoverName().getString() + (hovered.getCount() > 1 ? " x" + hovered.getCount() : "");
            g.text(this.font, t, Math.min(mouseX + 10, this.width - this.font.width(t) - 4), Math.max(4, mouseY - 12), 0xFFFFFFFF, true);
        }
        if (!cursor.isEmpty()) {
            g.item(cursor, mouseX - 8, mouseY - 8);
            g.itemDecorations(this.font, cursor, mouseX - 8, mouseY - 8);
        }
    }

    private ItemStack drawSlot(GuiGraphicsExtractor g, int id, int mx, int my, ItemStack hovered) {
        int x = slotX(id), y = slotY(id);
        boolean over = mx >= x && mx < x + 18 && my >= y && my < y + 18;
        ItemStack st = get(id);
        slot(g, x, y, st, over);
        return over && !st.isEmpty() ? st : hovered;
    }

    // ---- closing ----------------------------------------------------------------------------------------------

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void removed() {
        if (!returned) {
            returned = true;
            Minecraft mc = Minecraft.getInstance();
            if (kind == Kind.ANVIL) for (int i = 0; i < top.length; i++) if (!top[i].isEmpty()) { giveOrThrow(mc, top[i]); top[i] = ItemStack.EMPTY; }
            if (!cursor.isEmpty()) { giveOrThrow(mc, cursor); cursor = ItemStack.EMPTY; }
        }
        super.removed();
    }

    private static void giveOrThrow(Minecraft mc, ItemStack st) {
        DeathCam.giveLocal(st);
        if (!st.isEmpty()) Loot.throwStack(mc, st);
    }

    @Override
    public void onClose() { Minecraft.getInstance().gui.setScreen(null); }
}
