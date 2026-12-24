package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** The 2x2 crafting grid of the vanilla inventory screen while you are a ghost. The server does not craft for a dead player, so the result is worked out here every tick and taking it is noticed afterwards. */
final class InvCrafting {
    private InvCrafting() { }

    private static final ItemStack[] last = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
    private static ItemStack lastResult = ItemStack.EMPTY;
    private static ItemStack lastCarried = ItemStack.EMPTY;
    private static boolean open;

    static boolean applies(Minecraft mc) {
        return mc.screen != null && mc.screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen;
    }

    /** Called every tick while the vanilla inventory screen is open. */
    static void tick(Minecraft mc, LocalPlayer o) {
        if (o == null || !applies(mc)) return;
        try {
            AbstractContainerMenu m = o.inventoryMenu;
            if (m.slots.size() < 5) return;
            open = true;
            ItemStack[] grid = new ItemStack[4];
            for (int i = 0; i < 4; i++) grid[i] = m.getSlot(i + 1).getItem();
            if (!lastResult.isEmpty() && m.getSlot(0).getItem().isEmpty()) { // the result was taken (by click or shift-click)
                ItemStack[] g = new ItemStack[4];
                for (int i = 0; i < 4; i++) g[i] = last[i].copy();
                for (int i = 0; i < 4; i++) {
                    ItemStack st = g[i];
                    if (st.isEmpty()) continue;
                    ItemStack rem = CraftingInventoryScreen.remainder(st);
                    st.shrink(1);
                    if (st.isEmpty()) st = rem;
                    else if (!rem.isEmpty()) { DeathCam.giveLocal(rem); if (!rem.isEmpty()) Loot.throwStack(mc, rem); }
                    m.getSlot(i + 1).set(st);
                    grid[i] = st;
                }
            }
            ItemStack res = Recipes.craft(grid, 2, 2);
            m.getSlot(0).set(res.isEmpty() ? ItemStack.EMPTY : res.copy());
            lastResult = res.isEmpty() ? ItemStack.EMPTY : res.copy();
            for (int i = 0; i < 4; i++) last[i] = grid[i].copy();
            lastCarried = m.getCarried().copy();
        } catch (RuntimeException | LinkageError ignored) { }
    }

    /** The screen closed: give back what was in the grid and on the cursor (the game would drop them on the server, which never hears of it). */
    static void closed(Minecraft mc, LocalPlayer o) {
        if (!open) return;
        open = false;
        try {
            if (o == null) return;
            AbstractContainerMenu m = o.inventoryMenu;
            for (int i = 0; i < 4; i++) m.getSlot(i + 1).set(ItemStack.EMPTY);
            m.getSlot(0).set(ItemStack.EMPTY);
            m.setCarried(ItemStack.EMPTY);
            for (int i = 0; i < 4; i++) give(mc, last[i]);
            give(mc, lastCarried);
        } catch (RuntimeException | LinkageError ignored) { }
        for (int i = 0; i < 4; i++) last[i] = ItemStack.EMPTY;
        lastResult = ItemStack.EMPTY;
        lastCarried = ItemStack.EMPTY;
    }

    private static void give(Minecraft mc, ItemStack st) {
        if (st.isEmpty()) return;
        ItemStack c = st.copy();
        DeathCam.giveLocal(c);
        if (!c.isEmpty()) Loot.throwStack(mc, c);
    }
}
