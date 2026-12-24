package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;

/**
 * Signs, books and maps while you are a ghost. The editor screens are vanilla's own; what they would send to the
 * server is caught here and applied to your local copy instead, so everything stays on your screen.
 */
public final class ItemUi {
    private ItemUi() {}

    /** Opens vanilla's sign editor for a sign block entity (front side). */
    public static void editSignAt(Minecraft mc, LocalPlayer owner, BlockPos pos) {
        if (mc.level == null || owner == null) return;
        if (mc.level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            if (sign.isWaxed()) { tell(mc, "This sign is waxed."); return; }
            // the game's own editor (sign or hanging sign, front or back by where you stand)
            owner.openTextEdit(sign, sign.isFacingFrontText(owner));
            signCheck = 3;
            signAt = sign;
        }
    }

    private static int signCheck;
    private static SignBlockEntity signAt;

    /** Every tick: if the game closed its own sign editor right away, show the simple one instead. */
    public static void tickSignFallback(Minecraft mc) {
        if (signCheck <= 0) return;
        if (--signCheck > 0) return;
        SignBlockEntity sign = signAt;
        signAt = null;
        if (sign == null || mc.screen != null && mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen) return;
        if (mc.screen == null) mc.setScreen(new SignTextScreen(sign));
    }

    /** Right click with a book or map in hand. Returns true when the click was used. */
    public static boolean useItem(Minecraft mc, LocalPlayer owner, ItemStack held) {
        if (owner == null || mc.level == null) return false;
        if (held.is(Items.WRITABLE_BOOK)) {
            owner.openItemGui(held, InteractionHand.MAIN_HAND);
            return true;
        }
        if (held.is(Items.WRITTEN_BOOK)) {
            var access = net.minecraft.client.gui.screens.inventory.BookViewScreen.BookAccess.fromItem(held);
            if (access != null) mc.setScreen(new net.minecraft.client.gui.screens.inventory.BookViewScreen(access));
            return true;
        }
        if (held.is(Items.FILLED_MAP)) {
            var id = held.get(DataComponents.MAP_ID);
            if (id == null) return false;
            mc.setScreen(new MapViewScreen(id, held.getHoverName().getString()));
            return true;
        }
        return false;
    }

    /**
     * Called for every packet the client is about to send. While you are dead, sign and book edits are applied to your
     * local copy and never sent (the server has no such sign or book). Returns true to cancel the packet.
     */
    public static boolean onOutgoingPacket(Object packet) {
        if (packet == null || !DeathCam.isActive()) return false;
        try {
            if (packet instanceof net.minecraft.network.protocol.game.ServerboundSignUpdatePacket sign) { applySign(sign); return true; }
            if (packet instanceof net.minecraft.network.protocol.game.ServerboundEditBookPacket book) { applyBook(book); return true; }
        } catch (RuntimeException e) {
            System.err.println("[deathcam] could not apply a sign or book edit: " + e);
            return true;
        }
        return false;
    }

    private static void applySign(net.minecraft.network.protocol.game.ServerboundSignUpdatePacket p) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = p.getPos();
        boolean front = p.isFrontText();
        String[] lines = p.getLines();
        if (mc.level == null || pos == null || lines == null) return;
        if (mc.level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            SignText text = sign.getText(front);
            for (int i = 0; i < 4 && i < lines.length; i++) text = text.setMessage(i, Component.literal(lines[i]));
            sign.setText(text, front);
        }
    }

    private static void applyBook(net.minecraft.network.protocol.game.ServerboundEditBookPacket p) {
        LocalPlayer me = DeathCam.owner();
        int slot = p.slot();
        if (me == null || slot < 0 || slot >= me.getInventory().getContainerSize()) return;
        ItemStack st = me.getInventory().getItem(slot);
        if (!st.is(Items.WRITABLE_BOOK)) return;
        if (p.title().isPresent()) { // "Sign and close": it becomes a written book
            ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
            book.set(DataComponents.WRITTEN_BOOK_CONTENT, new net.minecraft.world.item.component.WrittenBookContent(
                    Filterable.passThrough(p.title().get()), me.getName().getString(), 0,
                    p.pages().stream().map(s -> Filterable.passThrough((Component) Component.literal(s))).toList(), true));
            me.getInventory().setItem(slot, book);
        } else {
            st.set(DataComponents.WRITABLE_BOOK_CONTENT, new net.minecraft.world.item.component.WritableBookContent(
                    p.pages().stream().map(Filterable::passThrough).toList()));
        }
    }

    private static void tell(Minecraft mc, String msg) {
        mc.gui.setOverlayMessage(Component.literal(msg), false);
    }
}
