package dev.deathcam;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;

/**
 * A small sign editor of our own: four text lines, a front/back switch and Done. Vanilla's editor sends its result to
 * the server, which has no such sign; this one writes straight into the sign on your screen.
 */
public final class SignTextScreen extends Screen {
    private final SignBlockEntity sign;
    private boolean front = true;
    private final EditBox[] boxes = new EditBox[4];

    public SignTextScreen(SignBlockEntity sign) {
        super(Component.literal("Edit sign"));
        this.sign = sign;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        SignText text = sign.getText(front);
        for (int i = 0; i < 4; i++) {
            EditBox box = new EditBox(this.font, cx - 100, 56 + i * 24, 200, 20, Component.literal("Line " + (i + 1)));
            box.setMaxLength(90);
            box.setValue(text.getMessage(i, false).getString());
            box.setResponder(v -> { // vanilla: a line is at most 90 pixels wide, so cut off anything longer
                if (this.font.width(v) <= 90) return;
                String cut = v;
                while (!cut.isEmpty() && this.font.width(cut) > 90) cut = cut.substring(0, cut.length() - 1);
                box.setValue(cut);
            });
            boxes[i] = box;
            this.addRenderableWidget(box);
        }
        this.addRenderableWidget(Button.builder(Component.literal(front ? "Editing: front" : "Editing: back"), b -> {
            commit();
            front = !front;
            this.rebuildWidgets();
        }).bounds(cx - 100, 56 + 4 * 24 + 4, 98, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(cx + 2, 56 + 4 * 24 + 4, 98, 20).build());
        this.setInitialFocus(boxes[0]);
    }

    private void commit() {
        if (boxes[0] == null) return;
        SignText text = sign.getText(front);
        for (int i = 0; i < 4; i++) text = text.setMessage(i, Component.literal(boxes[i].getValue()));
        sign.setText(text, front);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.text(this.font, "Edit sign", (this.width - this.font.width("Edit sign")) / 2, 36, 0xFFFFFFFF, true);
    }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    @Override
    public void onClose() {
        commit();
        Minecraft.getInstance().gui.setScreen(null);
    }
}
