package dev.deathcam;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Vanilla crafting recipes for the local crafting table. The client is never sent the real recipes (the server crafts),
 * so they are read from the game's own data files (the "data/minecraft/recipe" folder inside the game jar) the first
 * time a crafting table is opened. Shaped, shapeless and transmute recipes work, and so does combining two damaged tools.
 * Recipes with special logic (map copying, banners, fireworks, shield decoration, book copying...) are not included.
 */
final class Recipes {
    private Recipes() { }

    /** One ingredient: any of some items or members of some item tags. */
    static final class Ing {
        final List<Item> items = new ArrayList<>();
        final List<TagKey<Item>> tags = new ArrayList<>();
        boolean valid() { return !items.isEmpty() || !tags.isEmpty(); }
        boolean matches(ItemStack s) {
            if (s == null || s.isEmpty()) return false;
            if (items.contains(s.getItem())) return true;
            for (TagKey<Item> t : tags) if (s.is(t)) return true;
            return false;
        }
    }

    static final class Recipe {
        boolean shaped, transmute;
        int w, h;
        Ing[] cells;                 // shaped: w * h, null for an empty cell
        List<Ing> list;              // shapeless
        Ing input, material;         // transmute
        Item result;
        int count = 1;
    }

    private static List<Recipe> all;
    private static boolean loaded;
    private static String error = "";

    /** Why no recipes are available (empty when they are). */
    static String error() { return error; }

    static synchronized List<Recipe> all() {
        if (!loaded) {
            loaded = true;
            all = new ArrayList<>();
            try { load(all); } catch (RuntimeException | IOException | LinkageError e) { error = e.toString(); }
            if (all.isEmpty() && error.isEmpty()) error = "the game's recipe files were not found";
        }
        return all;
    }

    // ---- loading ----------------------------------------------------------------------------------------------

    private static void load(List<Recipe> out) throws IOException {
        Path root = null;
        try { // the game itself is a "mod" to Fabric: its root is inside the game jar
            var c = FabricLoader.getInstance().getModContainer("minecraft");
            if (c.isPresent()) {
                for (Path p : c.get().getRootPaths()) {
                    if (Files.isDirectory(p.resolve("data/minecraft/recipe")) || Files.isDirectory(p.resolve("data/minecraft/recipes"))) { root = p; break; }
                }
            }
        } catch (RuntimeException | LinkageError ignored) { }
        if (root != null) {
            Path dir = Files.isDirectory(root.resolve("data/minecraft/recipe")) ? root.resolve("data/minecraft/recipe") : root.resolve("data/minecraft/recipes");
            List<Path> files = new ArrayList<>();
            try (Stream<Path> s = Files.walk(dir)) { s.filter(p -> p.toString().endsWith(".json")).forEach(files::add); }
            for (Path f : files) {
                try (InputStream in = Files.newInputStream(f)) { parse(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)), out); }
                catch (RuntimeException | IOException ignored) { }
            }
            return;
        }
        // fallback: the jar the game class was loaded from
        var src = net.minecraft.client.Minecraft.class.getProtectionDomain().getCodeSource();
        if (src == null) return;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(new java.io.File(src.getLocation().toURI()))) {
            var en = zip.entries();
            while (en.hasMoreElements()) {
                var e = en.nextElement();
                String n = e.getName();
                if (!(n.startsWith("data/minecraft/recipe/") || n.startsWith("data/minecraft/recipes/")) || !n.endsWith(".json")) continue;
                try (InputStream in = zip.getInputStream(e)) { parse(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)), out); }
                catch (RuntimeException | IOException ignored) { }
            }
        } catch (java.net.URISyntaxException ignored) { }
    }

    private static void parse(JsonElement root, List<Recipe> out) {
        if (!root.isJsonObject()) return;
        JsonObject o = root.getAsJsonObject();
        String type = o.has("type") ? o.get("type").getAsString() : "";
        if (type.startsWith("minecraft:")) type = type.substring(10);
        Recipe r = new Recipe();
        if (!readResult(o, r)) return;
        switch (type) {
            case "crafting_shaped" -> {
                JsonArray pat = o.getAsJsonArray("pattern");
                JsonObject key = o.getAsJsonObject("key");
                r.shaped = true;
                r.h = pat.size();
                r.w = 0;
                for (JsonElement row : pat) r.w = Math.max(r.w, row.getAsString().length());
                r.cells = new Ing[r.w * r.h];
                for (int y = 0; y < r.h; y++) {
                    String row = pat.get(y).getAsString();
                    for (int x = 0; x < row.length(); x++) {
                        char ch = row.charAt(x);
                        if (ch == ' ') continue;
                        Ing g = ing(key.get(String.valueOf(ch)));
                        if (!g.valid()) return;
                        r.cells[y * r.w + x] = g;
                    }
                }
            }
            case "crafting_shapeless" -> {
                r.list = new ArrayList<>();
                for (JsonElement e : o.getAsJsonArray("ingredients")) {
                    Ing g = ing(e);
                    if (!g.valid()) return;
                    r.list.add(g);
                }
            }
            case "crafting_transmute" -> {
                r.transmute = true;
                r.input = ing(o.get("input"));
                r.material = ing(o.get("material"));
                if (!r.input.valid() || !r.material.valid()) return;
            }
            default -> { return; }
        }
        out.add(r);
    }

    private static boolean readResult(JsonObject o, Recipe r) {
        JsonElement res = o.get("result");
        if (res == null) return false;
        String id;
        if (res.isJsonPrimitive()) id = res.getAsString();
        else if (res.isJsonObject()) {
            JsonObject ro = res.getAsJsonObject();
            JsonElement i = ro.has("id") ? ro.get("id") : ro.get("item");
            if (i == null) return false;
            id = i.getAsString();
            if (ro.has("count")) r.count = Math.max(1, ro.get("count").getAsInt());
        } else return false;
        Identifier key = identifier(id);
        var item = BuiltInRegistries.ITEM.getOptional(key);
        if (item.isEmpty()) return false;
        r.result = item.get();
        return true;
    }

    private static Identifier identifier(String s) {
        int c = s.indexOf(':');
        return c < 0 ? Identifier.fromNamespaceAndPath("minecraft", s) : Identifier.fromNamespaceAndPath(s.substring(0, c), s.substring(c + 1));
    }

    private static Ing ing(JsonElement e) {
        Ing g = new Ing();
        add(g, e);
        return g;
    }

    private static void add(Ing g, JsonElement e) {
        if (e == null || e.isJsonNull()) return;
        if (e.isJsonArray()) { for (JsonElement x : e.getAsJsonArray()) add(g, x); return; }
        if (e.isJsonPrimitive()) { addId(g, e.getAsString()); return; }
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("item")) addId(g, o.get("item").getAsString());
            if (o.has("tag")) addId(g, "#" + o.get("tag").getAsString());
        }
    }

    private static void addId(Ing g, String s) {
        if (s.startsWith("#")) { g.tags.add(TagKey.create(Registries.ITEM, identifier(s.substring(1)))); return; }
        BuiltInRegistries.ITEM.getOptional(identifier(s)).ifPresent(g.items::add);
    }

    // ---- matching ----------------------------------------------------------------------------------------------

    /** What the items in this grid (row by row, w by h) craft into, or an empty stack. */
    static ItemStack craft(ItemStack[] grid, int gw, int gh) {
        int minX = gw, minY = gh, maxX = -1, maxY = -1, n = 0;
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) {
            if (grid[y * gw + x].isEmpty()) continue;
            n++;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        if (n == 0) return ItemStack.EMPTY;
        int bw = maxX - minX + 1, bh = maxY - minY + 1;
        List<ItemStack> flat = new ArrayList<>();
        for (ItemStack s : grid) if (!s.isEmpty()) flat.add(s);

        ItemStack repaired = repair(flat);
        if (repaired != null) return repaired;
        ItemStack special = Special.craft(flat);
        if (!special.isEmpty()) return special;

        for (Recipe r : all()) {
            if (r.shaped) {
                if (r.w != bw || r.h != bh || flat.size() != countCells(r)) continue;
                if (shapedMatches(r, grid, gw, minX, minY, false) || shapedMatches(r, grid, gw, minX, minY, true)) return new ItemStack(r.result, r.count);
            } else if (r.transmute) {
                if (flat.size() != 2) continue;
                ItemStack a = flat.get(0), b = flat.get(1);
                if (r.input.matches(a) && r.material.matches(b)) return transmuted(r, a);
                if (r.input.matches(b) && r.material.matches(a)) return transmuted(r, b);
            } else {
                if (r.list.size() != flat.size()) continue;
                if (shapelessMatches(r.list, flat, 0, new boolean[flat.size()])) return new ItemStack(r.result, r.count);
            }
        }
        return ItemStack.EMPTY;
    }

    private static int countCells(Recipe r) {
        int c = 0;
        for (Ing g : r.cells) if (g != null) c++;
        return c;
    }

    private static boolean shapedMatches(Recipe r, ItemStack[] grid, int gw, int ox, int oy, boolean mirror) {
        for (int y = 0; y < r.h; y++) for (int x = 0; x < r.w; x++) {
            Ing need = r.cells[y * r.w + (mirror ? r.w - 1 - x : x)];
            ItemStack have = grid[(oy + y) * gw + ox + x];
            if (need == null ? !have.isEmpty() : !need.matches(have)) return false;
        }
        return true;
    }

    private static boolean shapelessMatches(List<Ing> need, List<ItemStack> have, int i, boolean[] used) {
        if (i == need.size()) return true;
        for (int j = 0; j < have.size(); j++) {
            if (used[j] || !need.get(i).matches(have.get(j))) continue;
            used[j] = true;
            if (shapelessMatches(need, have, i + 1, used)) return true;
            used[j] = false;
        }
        return false;
    }

    /** A transmute recipe keeps the first item's data (a shulker box keeps what is in it when it is dyed). */
    private static ItemStack transmuted(Recipe r, ItemStack input) {
        try {
            for (java.lang.reflect.Method m : ItemStack.class.getMethods()) {
                if (m.getName().equals("transmuteCopy") && m.getParameterCount() == 2) return (ItemStack) m.invoke(input, r.result, r.count);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return new ItemStack(r.result, r.count);
    }

    /** Two worn tools or armor pieces of the same kind make one, with the durability of both plus 5 percent. */
    private static ItemStack repair(List<ItemStack> flat) {
        if (flat.size() != 2) return null;
        ItemStack a = flat.get(0), b = flat.get(1);
        if (a.getItem() != b.getItem() || !a.isDamageableItem() || a.getCount() != 1 || b.getCount() != 1) return null;
        int max = a.getMaxDamage();
        int left = (max - a.getDamageValue()) + (max - b.getDamageValue()) + max * 5 / 100;
        ItemStack out = new ItemStack(a.getItem());
        out.setDamageValue(Math.max(0, max - left));
        return out;
    }
}
