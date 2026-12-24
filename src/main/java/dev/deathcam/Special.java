package dev.deathcam;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Recipes the game code makes on the fly (no JSON): tipped arrows, firework rockets, dyed leather armor. Everything is reflective or guarded; a failure just means "no result". */
final class Special {
    private Special() { }

    static ItemStack craft(List<ItemStack> flat) {
        try {
            ItemStack r = tipped(flat);
            if (r.isEmpty()) r = rocket(flat);
            if (r.isEmpty()) r = dye(flat);
            return r;
        } catch (RuntimeException | LinkageError e) {
            return ItemStack.EMPTY;
        }
    }

    private static String id(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).getPath(); }

    /** Eight arrows around a lingering potion. */
    private static ItemStack tipped(List<ItemStack> flat) {
        if (flat.size() != 9) return ItemStack.EMPTY;
        ItemStack potion = null;
        int arrows = 0;
        for (ItemStack s : flat) {
            if (s.is(Items.ARROW)) arrows++;
            else if (s.is(Items.LINGERING_POTION) && potion == null) potion = s;
            else return ItemStack.EMPTY;
        }
        if (arrows != 8 || potion == null) return ItemStack.EMPTY;
        ItemStack out = new ItemStack(Items.TIPPED_ARROW, 8);
        copyComponent(potion, out, DataComponents.POTION_CONTENTS);
        return out;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void copyComponent(ItemStack from, ItemStack to, net.minecraft.core.component.DataComponentType type) {
        Object v = from.get(type);
        if (v != null) to.set(type, v);
    }

    /** Paper and one to three gunpowder (stars are not added). Flight duration is the gunpowder count. */
    private static ItemStack rocket(List<ItemStack> flat) {
        int paper = 0, powder = 0;
        for (ItemStack s : flat) {
            if (s.is(Items.PAPER)) paper++;
            else if (s.is(Items.GUNPOWDER)) powder++;
            else return ItemStack.EMPTY;
        }
        if (paper != 1 || powder < 1 || powder > 3) return ItemStack.EMPTY;
        ItemStack out = new ItemStack(Items.FIREWORK_ROCKET, 3);
        try {
            Class<?> c = Class.forName("net.minecraft.world.item.component.Fireworks");
            for (Constructor<?> k : c.getConstructors()) {
                Class<?>[] t = k.getParameterTypes();
                if (t.length == 2 && t[0] == int.class && t[1] == List.class) {
                    Object fw = k.newInstance(powder, new ArrayList<>());
                    setRaw(out, DataComponents.FIREWORKS, fw);
                    return out;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return out;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void setRaw(ItemStack st, net.minecraft.core.component.DataComponentType type, Object v) { st.set(type, v); }

    private static final String[] DYES = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
        "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
    private static final int[] RGB = {0xF9FFFE, 0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x474F52,
        0x9D9D97, 0x169C9C, 0x8932B8, 0x3C44AA, 0x835432, 0x5E7C16, 0xB02E26, 0x1D1D21};

    private static int dyeIndex(ItemStack s) {
        String p = id(s);
        if (!p.endsWith("_dye")) return -1;
        String n = p.substring(0, p.length() - 4);
        for (int i = 0; i < DYES.length; i++) if (DYES[i].equals(n)) return i;
        return -1;
    }

    /** One leather armor piece (or leather horse armor) with any dyes: colours are averaged like vanilla. */
    private static ItemStack dye(List<ItemStack> flat) {
        ItemStack armor = null;
        List<Integer> dyes = new ArrayList<>();
        for (ItemStack s : flat) {
            if (dyeIndex(s) >= 0) dyes.add(dyeIndex(s));
            else if (armor == null && id(s).startsWith("leather_") && !id(s).equals("leather")) armor = s;
            else return ItemStack.EMPTY;
        }
        if (armor == null || dyes.isEmpty() || armor.getCount() != 1) return ItemStack.EMPTY;
        int r = 0, g = 0, b = 0, max = 0, n = 0;
        Object old = armor.get(DataComponents.DYED_COLOR);
        if (old != null) {
            int c = colorOf(old);
            if (c >= 0) {
                float fr = (c >> 16 & 255), fg = (c >> 8 & 255), fb = (c & 255);
                max += (int) (Math.max(fr, Math.max(fg, fb)));
                r += (int) fr; g += (int) fg; b += (int) fb; n++;
            }
        }
        for (int d : dyes) {
            int c = RGB[d];
            int cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255;
            max += Math.max(cr, Math.max(cg, cb));
            r += cr; g += cg; b += cb; n++;
        }
        int ar = r / n, ag = g / n, ab = b / n;
        float avgMax = (float) max / n;
        float top = Math.max(ar, Math.max(ag, ab));
        if (top <= 0) top = 1;
        ar = (int) (ar * avgMax / top); ag = (int) (ag * avgMax / top); ab = (int) (ab * avgMax / top);
        int rgb = (Math.min(255, ar) << 16) | (Math.min(255, ag) << 8) | Math.min(255, ab);
        ItemStack out = armor.copy();
        try {
            Class<?> c = Class.forName("net.minecraft.world.item.component.DyedItemColor");
            for (Constructor<?> k : c.getConstructors()) {
                Class<?>[] t = k.getParameterTypes();
                if (t.length == 1 && t[0] == int.class) {
                    setRaw(out, DataComponents.DYED_COLOR, k.newInstance(rgb));
                    return out;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return ItemStack.EMPTY;
    }

    private static int colorOf(Object dyed) {
        try {
            for (String n : new String[]{"rgb", "getRgb", "color"}) {
                try {
                    Method m = dyed.getClass().getMethod(n);
                    if (m.getReturnType() == int.class) return (Integer) m.invoke(dyed) & 0xFFFFFF;
                } catch (NoSuchMethodException ignored) { }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return -1;
    }
}
