package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * A crafting table that works on your own screen: a 3x3 grid and your Second Chance inventory. Recipes come from
 * {@link Recipes}. (The class name contains "Inventory" so the gear guard treats it like the inventory screen.)
 */
public final class CraftingInventoryScreen extends Screen {
    private static final int W = 176, H = 166;
    private static final int RESULT = 9, INV = 100;

    private final ItemStack[] grid = new ItemStack[9];
    private ItemStack cursor = ItemStack.EMPTY;
    private ItemStack result = ItemStack.EMPTY;
    private int px, py;
    private boolean returned;

    public CraftingInventoryScreen() {
        super(Component.literal("Crafting"));
        java.util.Arrays.fill(grid, ItemStack.EMPTY);
    }

    /** Opens it, or says why not. */
    static void open(Minecraft mc) {
        if (!DeathCam.canReceiveItems()) { mc.gui.hud.setOverlayMessage(Component.literal("Crafting table: your gear is not ready yet"), false); return; }
        if (Recipes.all().isEmpty()) { mc.gui.hud.setOverlayMessage(Component.literal("Crafting table: no recipes found (" + Recipes.error() + ")"), false); return; }
        DeathCam.openLocalScreen(mc, new CraftingInventoryScreen());
    }

    // ---- slots ------------------------------------------------------------------------------------------------

    @Override
    protected void init() {
        px = this.width / 2 - W / 2;
        py = this.height / 2 - H / 2;
    }

    private int slotX(int id) {
        if (id < 9) return px + 30 + (id % 3) * 18;
        if (id == RESULT) return px + 124;
        int i = id - INV;
        return px + 8 + (i % 9) * 18;
    }

    private int slotY(int id) {
        if (id < 9) return py + 17 + (id / 3) * 18;
        if (id == RESULT) return py + 35;
        int i = id - INV;
        return i < 9 ? py + 142 : py + 84 + ((i - 9) / 9) * 18;
    }

    private static Inventory inv() { return DeathCam.owner().getInventory(); }

    private ItemStack get(int id) {
        if (id < 9) return grid[id];
        if (id == RESULT) return result;
        return inv().getItem(id - INV);
    }

    private void set(int id, ItemStack st) {
        if (id < 9) grid[id] = st;
        else if (id >= INV) inv().setItem(id - INV, st);
    }

    private int slotAt(double mx, double my) {
        for (int id = 0; id <= RESULT; id++) if (hit(id, mx, my)) return id;
        for (int i = 0; i < 36; i++) if (hit(INV + i, mx, my)) return INV + i;
        return -1;
    }

    private boolean hit(int id, double mx, double my) {
        int x = slotX(id), y = slotY(id);
        return mx >= x && mx < x + 18 && my >= y && my < y + 18;
    }

    // ---- crafting ---------------------------------------------------------------------------------------------

    private void recompute() { result = Recipes.craft(grid, 3, 3); }

    /** What a crafted-with item leaves behind (an empty bucket for a milk bucket, an empty bottle for honey). */
    static ItemStack remainder(ItemStack st) {
        String p = BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
        if (p.endsWith("_bucket") && !p.equals("bucket")) return new ItemStack(Items.BUCKET);
        if (p.equals("honey_bottle")) return new ItemStack(Items.GLASS_BOTTLE);
        return ItemStack.EMPTY;
    }

    private void consume(Minecraft mc) {
        for (int i = 0; i < 9; i++) {
            ItemStack st = grid[i];
            if (st.isEmpty()) continue;
            ItemStack rem = remainder(st);
            st.shrink(1);
            if (st.isEmpty()) grid[i] = rem;
            else if (!rem.isEmpty()) giveOrThrow(mc, rem);
        }
    }

    private static void giveOrThrow(Minecraft mc, ItemStack st) {
        DeathCam.giveLocal(st);
        if (!st.isEmpty()) Loot.throwStack(mc, st);
    }

    private void takeResult(boolean shift) {
        Minecraft mc = Minecraft.getInstance();
        for (int guard = 0; guard < 64 && !result.isEmpty(); guard++) {
            ItemStack out = result.copy();
            if (!shift) {
                if (cursor.isEmpty()) cursor = out;
                else if (ItemStack.isSameItemSameComponents(cursor, out) && cursor.getCount() + out.getCount() <= cursor.getMaxStackSize()) cursor.grow(out.getCount());
                else return;
                consume(mc);
                recompute();
                return;
            }
            giveOrThrow(mc, out); // shift: keep crafting into your inventory while the grid still makes it
            consume(mc);
            recompute();
        }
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
                int room = s.getMaxStackSize() - s.getCount();
                int move = Math.min(room, cursor.getCount());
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

    /** Shift click: grid items go to your inventory; inventory items swap between the main part and the hotbar. */
    private void quickMove(int id) {
        ItemStack s = get(id);
        if (s.isEmpty()) return;
        if (id < 9) {
            DeathCam.giveLocal(s);
            if (s.isEmpty()) set(id, ItemStack.EMPTY);
            return;
        }
        int from = id - INV;
        int lo = from < 9 ? 9 : 0, hi = from < 9 ? 36 : 9;
        for (int pass = 0; pass < 2 && !s.isEmpty(); pass++) {
            for (int i = lo; i < hi && !s.isEmpty(); i++) {
                ItemStack t = inv().getItem(i);
                if (pass == 0 && !t.isEmpty() && ItemStack.isSameItemSameComponents(t, s)) {
                    int move = Math.min(t.getMaxStackSize() - t.getCount(), s.getCount());
                    t.grow(move); s.shrink(move);
                } else if (pass == 1 && t.isEmpty()) {
                    inv().setItem(i, s.copy());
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
        if (id < 0 && !cursor.isEmpty() && (event.x() < px || event.x() > px + W || event.y() < py || event.y() > py + H)) { // outside the window: throw what you hold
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
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        panel(g, px, py, px + W, py + H);
        g.text(this.font, "Crafting", px + 28, py + 6, 0xFF404040, false);
        g.text(this.font, "Inventory", px + 8, py + 72, 0xFF404040, false);
        g.fill(px + 92, py + 40, px + 114, py + 48, 0xFF8B8B8B); // the arrow between grid and result
        g.fill(px + 106, py + 36, px + 112, py + 52, 0xFF8B8B8B);
        ItemStack hovered = ItemStack.EMPTY;
        for (int id = 0; id <= RESULT; id++) {
            int x = slotX(id), y = slotY(id);
            boolean over = mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18;
            slot(g, x, y, get(id), over);
            if (over && !get(id).isEmpty()) hovered = get(id);
        }
        for (int i = 0; i < 36; i++) {
            int x = slotX(INV + i), y = slotY(INV + i);
            boolean over = mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18;
            ItemStack st = inv().getItem(i);
            slot(g, x, y, st, over);
            if (over && !st.isEmpty()) hovered = st;
        }
        if (!hovered.isEmpty()) {
            String t = hovered.getHoverName().getString() + (hovered.getCount() > 1 ? " x" + hovered.getCount() : "");
            g.text(this.font, t, Math.min(mouseX + 10, this.width - this.font.width(t) - 4), Math.max(4, mouseY - 12), 0xFFFFFFFF, true);
        }
        if (!cursor.isEmpty()) {
            g.item(cursor, mouseX - 8, mouseY - 8);
            g.itemDecorations(this.font, cursor, mouseX - 8, mouseY - 8);
        }
    }

    // ---- closing ----------------------------------------------------------------------------------------------

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    /** Whatever is still in the grid or on the cursor goes back to your inventory (or to the floor). */
    @Override
    public void removed() {
        if (!returned) {
            returned = true;
            Minecraft mc = Minecraft.getInstance();
            for (int i = 0; i < 9; i++) if (!grid[i].isEmpty()) { giveOrThrow(mc, grid[i]); grid[i] = ItemStack.EMPTY; }
            if (!cursor.isEmpty()) { giveOrThrow(mc, cursor); cursor = ItemStack.EMPTY; }
        }
        super.removed();
    }

    @Override
    public void onClose() { Minecraft.getInstance().gui.setScreen(null); }
}
