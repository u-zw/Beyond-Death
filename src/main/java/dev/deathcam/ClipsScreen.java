package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Every saved clip, newest first. Click one to watch it, Delete removes it, Select picks several to delete at once. */
public final class ClipsScreen extends Screen {
    private final Screen parent;
    private List<Path> files = new ArrayList<>();
    private int page;

    public ClipsScreen(Screen parent) {
        super(Component.literal("Clips"));
        this.parent = parent;
    }

    private void refresh() {
        files = new ArrayList<>();
        Path dir = ClipRecorder.clipsDir();
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> p.getFileName().toString().endsWith(".avi")).forEach(files::add);
        } catch (IOException ignored) { }
        files.sort(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed());
    }

    /** Clips named by the mod (death-20261211-233100) show as "Death - Dec 11, 11:31 PM"; renamed clips keep their own name. */
    private static String niceName(String raw) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([A-Za-z]+)-(\\d{8})-(\\d{6})(-trim)?$").matcher(raw);
        if (!m.matches()) return raw;
        try {
            java.time.LocalDateTime t = java.time.LocalDateTime.parse(m.group(2) + m.group(3), java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
            String kind = m.group(1).substring(0, 1).toUpperCase() + m.group(1).substring(1);
            return kind + " - " + t.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, h:mm a", java.util.Locale.ENGLISH)) + (m.group(4) != null ? " (trimmed)" : "");
        } catch (RuntimeException e) {
            return raw;
        }
    }

    private final java.util.Set<Path> selected = new java.util.LinkedHashSet<>();
    private boolean selecting;

    private static String base(Path p) {
        String n = p.getFileName().toString();
        return n.substring(0, n.length() - 4); // without ".avi"
    }

    /** Deletes the clips and the .mp4 that may sit next to each one. */
    private static void deleteFiles(java.util.Collection<Path> list) {
        for (Path file : list) {
            try { Files.deleteIfExists(file); Files.deleteIfExists(file.resolveSibling(base(file) + ".mp4")); } catch (IOException ignored) { }
        }
    }

    @Override
    protected void init() {
        refresh();
        selected.retainAll(new java.util.HashSet<>(files)); // clips that are gone drop out of the selection
        int rows = Math.max(3, Math.min(8, (this.height - (selecting ? 128 : 100)) / 24));
        int pages = Math.max(1, (files.size() + rows - 1) / rows);
        page = Math.min(page, pages - 1);
        int cx = this.width / 2, y = 36;
        for (int i = page * rows; i < Math.min(files.size(), (page + 1) * rows); i++) {
            final Path file = files.get(i);
            final String name = niceName(base(file));
            double seconds = ClipFile.duration(file);
            String label = name + (seconds < 0 ? "" : "  (" + (int) seconds / 60 + ":" + String.format("%02d", (int) seconds % 60) + ")");
            if (selecting) { // Select mode: a click ticks or unticks the clip
                String tick = selected.contains(file) ? "[x] " : "[ ] ";
                this.addRenderableWidget(Button.builder(Component.literal(tick + label), b -> {
                    if (!selected.remove(file)) selected.add(file);
                    this.rebuildWidgets();
                }).bounds(cx - 130, y, 260, 20).build());
            } else {
                this.addRenderableWidget(Button.builder(Component.literal(label),
                        b -> Minecraft.getInstance().gui.setScreen(new ClipPlayerScreen(this, file))).bounds(cx - 130, y, 190, 20).build());
                this.addRenderableWidget(Button.builder(Component.literal("Delete"), b ->
                    Minecraft.getInstance().gui.setScreen(new ClipDeleteScreen(this, name, () -> {
                        deleteFiles(java.util.List.of(file));
                        Minecraft.getInstance().gui.setScreen(this);
                        this.rebuildWidgets();
                    }))).bounds(cx + 62, y, 68, 20).build());
            }
            y += 24;
        }
        int by = this.height - 28;
        this.addRenderableWidget(Button.builder(Component.literal("<"), b -> { page = Math.max(0, page - 1); this.rebuildWidgets(); })
                .bounds(cx - 130, by, 30, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(cx - 60, by, 120, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(">"), b -> { page = Math.min(pages - 1, page + 1); this.rebuildWidgets(); })
                .bounds(cx + 100, by, 30, 20).build());

        // top right: switch Select mode on or off
        this.addRenderableWidget(Button.builder(Component.literal(selecting ? "Done" : "Select"), b -> {
            selecting = !selecting;
            if (!selecting) selected.clear();
            this.rebuildWidgets();
        }).bounds(this.width - 66, 6, 60, 20).build());

        if (selecting) { // Select all / Select none / Delete (N), above the page buttons
            int ry = by - 26;
            this.addRenderableWidget(Button.builder(Component.literal("Select all"), b -> { selected.addAll(files); this.rebuildWidgets(); })
                    .bounds(cx - 130, ry, 84, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal("Select none"), b -> { selected.clear(); this.rebuildWidgets(); })
                    .bounds(cx - 44, ry, 84, 20).build());
            Button del = Button.builder(Component.literal("Delete (" + selected.size() + ")"), b -> {
                final java.util.List<Path> doomed = new ArrayList<>(selected);
                int n = doomed.size();
                if (n == 0) return;
                Minecraft.getInstance().gui.setScreen(new ClipDeleteScreen(this, n + (n == 1 ? " clip" : " clips"),
                        "Are you sure you want to delete " + (n == 1 ? "this clip?" : "these " + n + " clips?"), () -> {
                    deleteFiles(doomed);
                    selected.clear();
                    selecting = false;
                    Minecraft.getInstance().gui.setScreen(this);
                    this.rebuildWidgets();
                }));
            }).bounds(cx + 44, ry, 86, 20).build();
            del.active = !selected.isEmpty();
            this.addRenderableWidget(del);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.text(this.font, "Clips", (this.width - this.font.width("Clips")) / 2, 18, 0xFFFFFFFF, true);
        if (DeathCamConfig.clipping) g.text(this.font, ClipRecorder.status(), 6, 4, 0xFF808080, false); // for bug reports
        if (files.isEmpty()) {
            String msg = DeathCamConfig.clipping ? "No clips yet. One is saved every time you die." : "No clips yet. Switch Clipping on in the menu first.";
            g.text(this.font, msg, (this.width - this.font.width(msg)) / 2, this.height / 2 - 10, 0xFFAAAAAA, true);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }
}
