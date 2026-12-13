package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Rename a clip. Rename moves the .avi (and the .mp4 next to it, if there is one) and returns to the list. */
public final class ClipRenameScreen extends Screen {
    private final Screen back, list;
    private final Path path;
    private final Runnable beforeRename;
    private EditBox box;
    private String error = "";

    /** @param back where Cancel goes; @param list where a finished rename goes; @param beforeRename closes the clip file first (Windows cannot rename an open file) */
    public ClipRenameScreen(Screen back, Screen list, Path path, Runnable beforeRename) {
        super(Component.literal("Rename clip"));
        this.back = back;
        this.list = list;
        this.path = path;
        this.beforeRename = beforeRename;
    }

    @Override
    protected void init() {
        int cx = this.width / 2, y = this.height / 2 - 4;
        String file = path.getFileName().toString();
        box = new EditBox(this.font, cx - 105, y, 210, 20, Component.literal("Clip name"));
        box.setMaxLength(60);
        box.setValue(file.substring(0, file.length() - 4));
        this.addRenderableWidget(box);
        this.setInitialFocus(box);
        this.addRenderableWidget(Button.builder(Component.literal("Rename"), b -> rename()).bounds(cx - 102, y + 28, 100, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(cx + 2, y + 28, 100, 20).build());
    }

    private void rename() {
        // keep it a plain file name: letters, digits, spaces and - _ ( ) .
        String name = box.getValue().replaceAll("[^A-Za-z0-9 _().\\-]", "").trim();
        if (name.endsWith(".avi")) name = name.substring(0, name.length() - 4).trim();
        if (name.isEmpty()) { error = "Type a name first."; return; }
        Path target = path.resolveSibling(name + ".avi");
        String current = path.getFileName().toString();
        if (target.getFileName().toString().equals(current)) { onClose(); return; }
        if (Files.exists(target)) { error = "A clip with that name already exists."; return; }
        beforeRename.run();
        try {
            Files.move(path, target);
            Path mp4 = path.resolveSibling(current.substring(0, current.length() - 4) + ".mp4");
            if (Files.exists(mp4)) Files.move(mp4, path.resolveSibling(name + ".mp4"));
        } catch (IOException | RuntimeException e) {
            error = "Could not rename it.";
            return;
        }
        Minecraft.getInstance().gui.setScreen(list);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String title = "Rename clip";
        g.text(this.font, title, (this.width - this.font.width(title)) / 2, this.height / 2 - 24, 0xFFFFFFFF, true);
        if (!error.isEmpty()) g.text(this.font, error, (this.width - this.font.width(error)) / 2, this.height / 2 + 56, 0xFFFF5555, true);
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(back);
    }
}
