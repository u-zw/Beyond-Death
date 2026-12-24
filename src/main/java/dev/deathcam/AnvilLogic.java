package dev.deathcam;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What an anvil makes of its two inputs: renaming, repairing with the material, joining two tools and merging enchantments. Levels are shown but not charged (a ghost has none). */
final class AnvilLogic {
    private AnvilLogic() { }

    static final class Out {
        ItemStack stack = ItemStack.EMPTY;
        int cost;
        int useRight; // how many of the right stack are used up
    }

    static Out compute(ItemStack left, ItemStack right, String name) {
        Out o = new Out();
        if (left.isEmpty()) return o;
        ItemStack out = left.copy();
        int cost = 0, penalty = penaltyOf(left), used = 0;
        boolean changed = false;
        if (!right.isEmpty()) penalty += penaltyOf(right);
        boolean book = right.is(Items.ENCHANTED_BOOK);
        if (!right.isEmpty()) {
            if (out.isDamageableItem() && validRepair(left, right)) {
                int dmg = Math.min(out.getDamageValue(), out.getMaxDamage() / 4);
                if (dmg <= 0) return o;
                int n;
                for (n = 0; dmg > 0 && n < right.getCount(); n++) {
                    out.setDamageValue(out.getDamageValue() - dmg);
                    cost++;
                    dmg = Math.min(out.getDamageValue(), out.getMaxDamage() / 4);
                }
                used = n;
                changed = true;
            } else {
                boolean sameTool = left.getItem() == right.getItem();
                if (!sameTool && !book) return o;
                if (out.isDamageableItem() && sameTool && left.getCount() == 1 && right.getCount() == 1 && !hasEnchants(right, book)) {
                    int max = out.getMaxDamage();
                    int rem = (max - left.getDamageValue()) + (max - right.getDamageValue()) + max * 12 / 100;
                    int nd = Math.max(0, max - rem);
                    if (nd < out.getDamageValue()) { out.setDamageValue(nd); cost += 2; changed = true; }
                }
                int ench = mergeEnchants(out, right, book);
                if (ench < 0 && !changed) return o;
                if (ench >= 0) { cost += ench; changed = true; }
                used = right.getCount() > 0 ? 1 : 0;
                if (!changed) return o;
            }
        }
        String shown = name == null ? "" : name.trim();
        if (!shown.isEmpty() && !shown.equals(left.getHoverName().getString())) {
            out.set(DataComponents.CUSTOM_NAME, Component.literal(shown));
            cost++;
            changed = true;
        }
        if (!changed) return o;
        if (!right.isEmpty() || cost > 0) setPenalty(out, penaltyOf(left) * 2 + 1);
        o.stack = out;
        o.cost = cost + penalty;
        o.useRight = used;
        return o;
    }

    // ---- repair cost ("prior work") ------------------------------------------------------------------------------

    private static int penaltyOf(ItemStack s) {
        try {
            Object v = s.get(DataComponents.REPAIR_COST);
            if (v instanceof Integer i) return i;
        } catch (RuntimeException | LinkageError ignored) { }
        return 0;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void setPenalty(ItemStack s, int v) {
        try { s.set((net.minecraft.core.component.DataComponentType) DataComponents.REPAIR_COST, (Object) Integer.valueOf(Math.min(v, 1 << 20))); }
        catch (RuntimeException | LinkageError ignored) { }
    }

    // ---- repair material ------------------------------------------------------------------------------------------

    private static boolean validRepair(ItemStack tool, ItemStack mat) {
        try {
            Object rep = tool.get(DataComponents.REPAIRABLE);
            if (rep != null) {
                Method m = find(rep.getClass(), "isValidRepairItem", 1);
                if (m != null) return (Boolean) m.invoke(rep, mat);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        try {
            Method m = find(tool.getItem().getClass(), "isValidRepairItem", 2);
            if (m != null) return (Boolean) m.invoke(tool.getItem(), tool, mat);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        return false;
    }

    private static Method find(Class<?> c, String n, int params) {
        for (Method m : c.getMethods()) if (m.getName().equals(n) && m.getParameterCount() == params) return m;
        return null;
    }

    // ---- enchantments (reflective: the enchantment classes changed a lot between versions) -------------------------

    private static Object call(Object o, String n, Object... a) throws ReflectiveOperationException {
        for (Method m : o.getClass().getMethods()) {
            if (m.getName().equals(n) && m.getParameterCount() == a.length) {
                try { return m.invoke(o, a); } catch (IllegalArgumentException ignored) { }
            }
        }
        throw new NoSuchMethodException(n);
    }

    private static Object callStatic(Class<?> c, String n, Object... a) throws ReflectiveOperationException {
        for (Method m : c.getMethods()) {
            if (m.getName().equals(n) && m.getParameterCount() == a.length && java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                try { return m.invoke(null, a); } catch (IllegalArgumentException ignored) { }
            }
        }
        throw new NoSuchMethodException(n);
    }

    private static Class<?> helper() throws ClassNotFoundException { return Class.forName("net.minecraft.world.item.enchantment.EnchantmentHelper"); }

    private static boolean hasEnchants(ItemStack s, boolean book) {
        try {
            Object ie = callStatic(helper(), "getEnchantmentsForCrafting", s);
            return !(Boolean) call(ie, "isEmpty");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return false; }
    }

    /** Merges the right item's enchantments into out. Returns the level cost, or -1 when nothing could be merged. */
    @SuppressWarnings("unchecked")
    private static int mergeEnchants(ItemStack out, ItemStack right, boolean book) {
        try {
            Class<?> h = helper();
            Object mine = callStatic(h, "getEnchantmentsForCrafting", out);
            Object theirs = callStatic(h, "getEnchantmentsForCrafting", right);
            if ((Boolean) call(theirs, "isEmpty")) return -1;
            Class<?> ieC = mine.getClass();
            Class<?> mutC = Class.forName(ieC.getName() + "$Mutable");
            Object mut = mutC.getConstructor(ieC).newInstance(mine);
            boolean bookTarget = out.is(Items.ENCHANTED_BOOK);
            int cost = 0;
            boolean any = false;
            for (Object holder : new ArrayList<>((java.util.Set<Object>) call(theirs, "keySet"))) {
                int lvlR = (Integer) call(theirs, "getLevel", holder);
                int lvlL = (Integer) call(mine, "getLevel", holder);
                Object ench = call(holder, "value");
                int max = (Integer) call(ench, "getMaxLevel");
                boolean can = bookTarget || (Boolean) call(ench, "canEnchant", out);
                boolean clash = false;
                for (Object other : new ArrayList<>((java.util.Set<Object>) call(mine, "keySet"))) {
                    if (other.equals(holder)) continue;
                    boolean ok = (Boolean) callStatic(ench.getClass(), "areCompatible", holder, other);
                    if (!ok) { clash = true; break; }
                }
                if (!can || clash) { cost++; continue; }
                int nl = lvlL == lvlR ? lvlR + 1 : Math.max(lvlL, lvlR);
                if (nl > max) nl = max;
                if (nl == lvlL) continue;
                call(mut, "set", holder, nl);
                any = true;
                int anvil = (Integer) call(ench, "getAnvilCost");
                int per = book ? Math.max(1, anvil / 2) : anvil;
                cost += per * nl;
            }
            if (!any) return -1;
            Object done = call(mut, "toImmutable");
            callStatic(h, "setEnchantments", out, done);
            return cost;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return -1;
        }
    }
}
