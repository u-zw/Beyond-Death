package dev.deathcam;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Rematch kits: what the copy fights with. The built-in kits plus the ones made in the kit builder (saved in the config). */
public final class Kits {
    private Kits() { }

    public static final int MAX_CUSTOM = 6;

    public static final class Kit {
        public final String name, main, off, head, chest, legs, feet, note;
        public final boolean crystals, custom;

        Kit(String name, String main, String off, String head, String chest, String legs, String feet, boolean crystals, boolean custom, String note) {
            this.name = name; this.main = main; this.off = off; this.head = head; this.chest = chest; this.legs = legs; this.feet = feet;
            this.crystals = crystals; this.custom = custom; this.note = note;
        }

        /** The default kit has no items of its own: the copy keeps what the killer wore. */
        public boolean isDefault() { return main == null && !custom; }

        public String[] slots() { return new String[] { main, off, head, chest, legs, feet }; }
    }

    // what the kit builder offers for each slot ("none" = empty)
    public static final String[] MAIN = { "none", "netherite_sword", "diamond_sword", "iron_sword", "netherite_axe", "diamond_axe", "mace", "trident" };
    public static final String[] OFF = { "none", "shield", "totem_of_undying" };
    public static final String[] HEAD = { "none", "leather_helmet", "iron_helmet", "diamond_helmet", "netherite_helmet" };
    public static final String[] CHEST = { "none", "leather_chestplate", "iron_chestplate", "diamond_chestplate", "netherite_chestplate", "elytra" };
    public static final String[] LEGS = { "none", "leather_leggings", "iron_leggings", "diamond_leggings", "netherite_leggings" };
    public static final String[] FEET = { "none", "leather_boots", "iron_boots", "diamond_boots", "netherite_boots" };

    private static final List<Kit> BUILTIN = List.of(
            new Kit("Default kit", null, null, null, null, null, null, false, false, "Whatever the killer had on when you died"),
            new Kit("Netherite kit", "netherite_sword", "totem_of_undying", "netherite_helmet", "netherite_chestplate", "netherite_leggings", "netherite_boots", false, false, "Full netherite with a sword and a totem"),
            new Kit("Sword kit", "diamond_sword", "shield", "diamond_helmet", "diamond_chestplate", "diamond_leggings", "diamond_boots", false, false, "Diamond sword and shield, full diamond"),
            new Kit("Elytra mace kit", "mace", "totem_of_undying", "netherite_helmet", "elytra", "netherite_leggings", "netherite_boots", false, false, "Mace and totem, elytra on the back (it does not fly yet)"),
            new Kit("Crystal kit", "netherite_sword", "totem_of_undying", "netherite_helmet", "netherite_chestplate", "netherite_leggings", "netherite_boots", true, false, "Netherite, a totem and end crystals"),
            new Kit("Axe kit", "netherite_axe", "shield", "netherite_helmet", "netherite_chestplate", "netherite_leggings", "netherite_boots", false, false, "Netherite axe and shield (it breaks shields)"));

    public static List<Kit> all() {
        List<Kit> out = new ArrayList<>(BUILTIN);
        for (String enc : DeathCamConfig.customKits) {
            Kit k = decode(enc);
            if (k != null) out.add(k);
        }
        return out;
    }

    public static Kit get(int index) {
        List<Kit> a = all();
        return a.get(Math.max(0, Math.min(a.size() - 1, index)));
    }

    public static Kit selected() { return get(DeathCamConfig.rematchKit); }

    /** The kit you get in Second Chance. The default kit means: what you lost. */
    public static Kit selectedYours() { return get(DeathCamConfig.yourKit); }

    public static int builtinCount() { return BUILTIN.size(); }

    static Item item(String id) {
        if (id == null) return null;
        return switch (id) {
            case "netherite_sword" -> Items.NETHERITE_SWORD;
            case "diamond_sword" -> Items.DIAMOND_SWORD;
            case "iron_sword" -> Items.IRON_SWORD;
            case "netherite_axe" -> Items.NETHERITE_AXE;
            case "diamond_axe" -> Items.DIAMOND_AXE;
            case "mace" -> Items.MACE;
            case "trident" -> Items.TRIDENT;
            case "shield" -> Items.SHIELD;
            case "totem_of_undying" -> Items.TOTEM_OF_UNDYING;
            case "leather_helmet" -> Items.LEATHER_HELMET;
            case "iron_helmet" -> Items.IRON_HELMET;
            case "diamond_helmet" -> Items.DIAMOND_HELMET;
            case "netherite_helmet" -> Items.NETHERITE_HELMET;
            case "leather_chestplate" -> Items.LEATHER_CHESTPLATE;
            case "iron_chestplate" -> Items.IRON_CHESTPLATE;
            case "diamond_chestplate" -> Items.DIAMOND_CHESTPLATE;
            case "netherite_chestplate" -> Items.NETHERITE_CHESTPLATE;
            case "elytra" -> Items.ELYTRA;
            case "leather_leggings" -> Items.LEATHER_LEGGINGS;
            case "iron_leggings" -> Items.IRON_LEGGINGS;
            case "diamond_leggings" -> Items.DIAMOND_LEGGINGS;
            case "netherite_leggings" -> Items.NETHERITE_LEGGINGS;
            case "leather_boots" -> Items.LEATHER_BOOTS;
            case "iron_boots" -> Items.IRON_BOOTS;
            case "diamond_boots" -> Items.DIAMOND_BOOTS;
            case "netherite_boots" -> Items.NETHERITE_BOOTS;
            default -> null;
        };
    }

    public static ItemStack stack(String id) {
        Item it = item(id);
        return it == null ? ItemStack.EMPTY : new ItemStack(it);
    }

    // ---- custom kits: "name|main|off|head|chest|legs|feet|crystals" ----------------------------------------------

    public static String encode(String name, String[] slots, boolean crystals) {
        StringBuilder sb = new StringBuilder(name.replaceAll("[|;]", ""));
        for (String s : slots) sb.append('|').append(s == null ? "none" : s);
        return sb.append('|').append(crystals ? 1 : 0).toString();
    }

    private static Kit decode(String enc) {
        String[] p = enc.split("\\|", -1);
        if (p.length < 8) return null;
        String[] s = new String[6];
        for (int i = 0; i < 6; i++) s[i] = "none".equals(p[i + 1]) || item(p[i + 1]) == null ? null : p[i + 1];
        return new Kit(p[0], s[0], s[1], s[2], s[3], s[4], s[5], "1".equals(p[7]), true, "Your own kit");
    }

    public static int customCount() { return DeathCamConfig.customKits.size(); }
}
