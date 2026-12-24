package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Shows what a container held when you last opened it. In Second Chance, clicking a stack takes it (local only). */
public final class ContainerPeekScreen extends Screen {
	private final ContainerMemory.Seen seen;
	private int left, top, panelBottom;
	private final int cols = 9;

	public ContainerPeekScreen(ContainerMemory.Seen seen) {
		super(Component.literal(seen.title));
		this.seen = seen;
	}

	private static final int PANEL_W = 176;

	@Override
	protected void init() {
		int rows = Math.max(1, (seen.items.length + cols - 1) / cols);
		left = this.width / 2 - PANEL_W / 2 + 8; // slots start 8 px inside the panel, like a vanilla chest
		int panelH = 17 + rows * 18 + 30;
		top = Math.max(4, this.height / 2 - panelH / 2) + 0;
		panelBottom = top - 6 + 6 + panelH - 6 + 0 + 6;
		this.addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
				.bounds(this.width / 2 - 50, panelBottom + 6, 100, 20).build());
	}

	private int slotX(int i) { return left + (i % cols) * 18; }
	private int slotY(int i) { return top + 18 + (i / cols) * 18; }

	/** The vanilla grey GUI panel: light top/left edge, dark bottom/right edge, black corners cut. */
	private static void panel(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
		g.fill(x0 + 1, y0, x1 - 1, y1, 0xFF000000);
		g.fill(x0, y0 + 1, x1, y1 - 1, 0xFF000000);
		g.fill(x0 + 1, y0 + 1, x1 - 2, y1 - 2, 0xFFFFFFFF);
		g.fill(x0 + 3, y0 + 3, x1 - 1, y1 - 1, 0xFF555555);
		g.fill(x0 + 3, y0 + 3, x1 - 3, y1 - 3, 0xFFC6C6C6);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(g, mouseX, mouseY, partialTick);
		int px = left - 8;
		panel(g, px, top - 6 + 0, px + PANEL_W, panelBottom);
		g.text(this.font, seen.title, left, top + 2, 0xFF404040, false); // vanilla's dark title, no shadow

		ItemStack hovered = ItemStack.EMPTY;
		for (int i = 0; i < seen.items.length; i++) {
			int x = slotX(i), y = slotY(i);
			boolean over = mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18;
			ItemStack st = seen.items[i];
			g.fill(x, y, x + 18, y + 18, 0xFF8B8B8B);            // slot: dark top/left, white bottom/right, grey middle
			g.fill(x, y, x + 17, y + 17, 0xFF373737);
			g.fill(x + 1, y + 1, x + 18, y + 18, 0xFFFFFFFF);
			g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
			if (st != null && !st.isEmpty()) {
				g.item(st, x + 1, y + 1);
				g.itemDecorations(this.font, st, x + 1, y + 1);
			}
			if (over) {
				g.fill(x + 1, y + 1, x + 17, y + 17, 0x80FFFFFF); // vanilla's white slot highlight
				if (st != null && !st.isEmpty()) hovered = st;
			}
		}
		String footer = !hovered.isEmpty()
				? hovered.getHoverName().getString() + (hovered.getCount() > 1 ? " x" + hovered.getCount() : "")
				: (canTake() ? "Last seen contents - click a stack to take it (only on your screen)"
				              : "Last seen contents (read only)");
		g.text(this.font, footer, left, panelBottom - 14, 0xFF404040, false);
	}

	private static boolean canTake() { return DeathCam.canReceiveItems(); }

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == 0 && canTake()) {
			double mx = event.x(), my = event.y();
			for (int i = 0; i < seen.items.length; i++) {
				if (mx >= slotX(i) && mx < slotX(i) + 18 && my >= slotY(i) && my < slotY(i) + 18) {
					ItemStack st = seen.items[i];
					if (st != null && !st.isEmpty()) DeathCam.giveLocal(st); // what does not fit stays in the chest
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean shouldCloseOnEsc() { return true; }

	@Override
	public void onClose() { Minecraft.getInstance().gui.setScreen(null); }
}
