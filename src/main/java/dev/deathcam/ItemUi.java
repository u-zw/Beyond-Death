package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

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
            try { // the game's own editor (sign or hanging sign, front or back by where you stand)
                boolean front = true;
                try { front = (Boolean) sign.getClass().getMethod("isFacingFrontText", net.minecraft.world.entity.player.Player.class).invoke(sign, owner); }
                catch (ReflectiveOperationException | RuntimeException ignored) { }
                owner.getClass().getMethod("openTextEdit", SignBlockEntity.class, boolean.class).invoke(owner, sign, front);
                signCheck = 3;
                signAt = sign;
            } catch (ReflectiveOperationException | RuntimeException e) {
                mc.gui.setScreen(new SignTextScreen(sign));
            }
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
        if (sign == null || mc.gui.screen() != null && mc.gui.screen().getClass().getSimpleName().endsWith("SignEditScreen")) return;
        if (mc.gui.screen() == null) mc.gui.setScreen(new SignTextScreen(sign));
    }

    /** Right click with a book or map in hand. Returns true when the click was used. */
    public static boolean useItem(Minecraft mc, LocalPlayer owner, ItemStack held) {
        if (owner == null || mc.level == null) return false;
        try {
            if (held.is(Items.WRITABLE_BOOK)) {
                owner.getClass().getMethod("openItemGui", ItemStack.class, InteractionHand.class).invoke(owner, held, InteractionHand.MAIN_HAND);
                return true;
            }
            if (held.is(Items.WRITTEN_BOOK)) {
                Class<?> access = Class.forName("net.minecraft.client.gui.screens.inventory.BookViewScreen$BookAccess");
                Object a = access.getMethod("fromItem", ItemStack.class).invoke(null, held);
                Class<?> screen = Class.forName("net.minecraft.client.gui.screens.inventory.BookViewScreen");
                mc.gui.setScreen((Screen) screen.getConstructor(access).newInstance(a));
                return true;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            tell(mc, "Could not open the book.");
            return true;
        }
        if (held.is(Items.FILLED_MAP)) {
            var id = held.get(DataComponents.MAP_ID);
            if (id == null) return false;
            mc.gui.setScreen(new MapViewScreen(id, held.getHoverName().getString()));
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
        String n = packet.getClass().getSimpleName();
        try {
            if (n.equals("ServerboundSignUpdatePacket")) { applySign(packet); return true; }
            if (n.equals("ServerboundEditBookPacket")) { applyBook(packet); return true; }
        } catch (RuntimeException e) {
            System.err.println("[deathcam] could not apply a sign or book edit: " + e);
            return true;
        }
        return false;
    }

    private static void applySign(Object p) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = (BlockPos) read(p, "getPos", "pos");
        Object frontObj = read(p, "isFrontText", "frontText");
        String[] lines = (String[]) read(p, "getLines", "lines");
        if (mc.level == null || pos == null || lines == null) return;
        boolean front = frontObj == null || (Boolean) frontObj;
        if (mc.level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            SignText text = sign.getText(front);
            for (int i = 0; i < 4 && i < lines.length; i++) text = text.setMessage(i, Component.literal(lines[i]));
            sign.setText(text, front);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void applyBook(Object p) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = DeathCam.owner();
        Object slotObj = read(p, "slot", "getSlot");
        List<String> pages = (List<String>) read(p, "pages", "getPages");
        Optional<String> title = (Optional<String>) read(p, "title", "getTitle");
        if (me == null || slotObj == null || pages == null) return;
        int slot = (Integer) slotObj;
        if (slot < 0 || slot >= me.getInventory().getContainerSize()) return;
        ItemStack st = me.getInventory().getItem(slot);
        if (!st.is(Items.WRITABLE_BOOK)) return;
        try {
            List<Object> textPages = new ArrayList<>();
            for (String s : pages) textPages.add(filterable(s));
            Object writable = Class.forName("net.minecraft.world.item.component.WritableBookContent").getConstructor(List.class).newInstance(textPages);
            if (title != null && title.isPresent()) { // "Sign and close": it becomes a written book
                List<Object> componentPages = new ArrayList<>();
                for (String s : pages) componentPages.add(filterable(Component.literal(s)));
                Class<?> wc = Class.forName("net.minecraft.world.item.component.WrittenBookContent");
                Object written = wc.getConstructors()[0].newInstance(filterable(title.get()), me.getName().getString(), 0, componentPages, true);
                ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
                book.set((DataComponentType) DataComponents.WRITTEN_BOOK_CONTENT, written);
                me.getInventory().setItem(slot, book);
            } else {
                st.set((DataComponentType) DataComponents.WRITABLE_BOOK_CONTENT, writable);
            }
        } catch (ReflectiveOperationException e) {
            tell(mc, "Could not save the book.");
        }
    }

    private static Object filterable(Object value) throws ReflectiveOperationException {
        ReflectiveOperationException last = null;
        for (String cn : new String[] {"net.minecraft.server.network.Filterable", "net.minecraft.network.Filterable"}) {
            try {
                return Class.forName(cn).getMethod("passThrough", Object.class).invoke(null, value);
            } catch (ReflectiveOperationException e) { last = e; }
        }
        throw last;
    }

    private static Object read(Object o, String... names) {
        for (String n : names) {
            try { return o.getClass().getMethod(n).invoke(o); } catch (ReflectiveOperationException ignored) { }
        }
        return null;
    }

    private static void tell(Minecraft mc, String msg) {
        mc.gui.hud.setOverlayMessage(Component.literal(msg), false);
    }
}
