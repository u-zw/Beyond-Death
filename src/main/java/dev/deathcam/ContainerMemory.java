package dev.deathcam;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A client cannot read a container's contents unless the server sends them, which only happens when you open it.
 * So whenever you open a chest, barrel, shulker box and so on, the contents are remembered here (until you leave the
 * server). In Second Chance you can right-click a remembered container to look inside, and take items locally.
 */
public final class ContainerMemory {
    private ContainerMemory() {}

    public static final class Seen {
        public final String title;
        public final ItemStack[] items;
        Seen(String title, ItemStack[] items) { this.title = title; this.items = items; }
    }

    private static final Map<String, Seen> SEEN = new java.util.LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Seen> eldest) { return size() > 512; }
    };
    /** Ender chests all show the same inventory, so one snapshot per server serves every ender chest. Kept until the game closes. */
    private static final Map<String, Seen> ENDER = new java.util.HashMap<>();
    private static String serverKey() {
        try {
            var sv = Minecraft.getInstance().getCurrentServer();
            return sv == null ? "singleplayer" : sv.ip;
        } catch (RuntimeException e) { return "?"; }
    }
    private static BlockPos lastUse;
    private static String lastUseDim = "";
    private static int tickCounter, lastUseTick = -1000;

    private static String key(Level level, BlockPos pos) { return level.dimension() + "@" + pos.asLong(); }

    public static void init() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide()) {
                lastUse = hit.getBlockPos().immutable();
                lastUseDim = level.dimension().toString();
                lastUseTick = tickCounter;
            }
            return InteractionResult.PASS;
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try { snapshot(mc); } catch (RuntimeException e) { /* never let this break a tick */ }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> { SEEN.clear(); lastUse = null; });
    }

    private static void snapshot(Minecraft mc) {
        tickCounter++;
        if (tickCounter % 5 != 0) return; // contents only change when you click, a few checks a second is plenty
        if (mc.player == null || mc.level == null || lastUse == null || DeathCam.isActive()) return;
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> screen)) return;
        if (tickCounter - lastUseTick > 400 || !lastUseDim.equals(mc.level.dimension().toString())) return;
        AbstractContainerMenu menu = mc.player.containerMenu;
        if (menu == null || menu == mc.player.inventoryMenu) return;

        List<ItemStack> items = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (slot.container == mc.player.getInventory()) continue; // your own inventory is not the container
            items.add(slot.getItem().copy());
        }
        if (items.isEmpty()) return;
        BlockEntity be = mc.level.getBlockEntity(lastUse);
        if (be == null) return; // only real block containers
        Seen seen = new Seen(screen.getTitle().getString(), items.toArray(new ItemStack[0]));
        SEEN.put(key(mc.level, lastUse), seen);
        if (mc.level.getBlockState(lastUse).is(net.minecraft.world.level.block.Blocks.ENDER_CHEST)) ENDER.put(serverKey(), seen);
        try { // a double chest is one inventory seen from both halves
            BlockState st = mc.level.getBlockState(lastUse);
            if (st.getBlock() instanceof ChestBlock && st.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                SEEN.put(key(mc.level, lastUse.relative(ChestBlock.getConnectedDirection(st))), seen);
            }
        } catch (RuntimeException ignored) {
            // a single chest entry is still useful
        }
    }

    /** What you last saw inside the container at this position, or null (also null if the block is gone). */
    public static Seen get(Level level, BlockPos pos) {
        if (level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.ENDER_CHEST)) {
            Seen e = ENDER.get(serverKey());
            if (e != null) return e; // any ender chest shows your one ender chest
        }
        Seen s = SEEN.get(key(level, pos));
        if (s == null) return null;
        if (level.getBlockEntity(pos) == null) { SEEN.remove(key(level, pos)); return null; }
        return s;
    }
}
