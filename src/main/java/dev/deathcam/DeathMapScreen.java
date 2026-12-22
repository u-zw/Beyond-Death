package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Death map: a small top-down map of where you died in this world (north is up, you are the white cross) and a list of your
 * last deaths. Click a row to copy its coordinates. Everything comes from the local death history; nothing is sent anywhere.
 */
public final class DeathMapScreen extends Screen {
	private static final int W = 280, PER_PAGE = 4, ROW_H = 22, MAP_H = 64;

	private final Screen parent;
	private List<DeathLog.Entry> rows = List.of();
	private int page, left, top, mapX0, mapY0, mapX1, mapY1, rowsY;
	private Button prev, next, clear;
	private boolean confirmClear;
	private String note = "";

	public DeathMapScreen(Screen parent) {
		super(Component.literal("Death map"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		Minecraft mc = Minecraft.getInstance();
		rows = DeathLog.here(mc);
		left = this.width / 2 - W / 2;
		top = Math.max(4, this.height / 2 - 108);
		mapX0 = left + 10; mapX1 = left + W - 10;
		mapY0 = top + 16; mapY1 = mapY0 + MAP_H;
		rowsY = mapY1 + 8;
		int by = rowsY + PER_PAGE * ROW_H + 6;
		prev = Button.builder(Component.literal("<"), b -> { if (page > 0) page--; refresh(); }).bounds(left + 10, by, 24, 20).build();
		clear = Button.builder(Component.literal("Clear history"), b -> {
			if (!confirmClear) { confirmClear = true; b.setMessage(Component.literal("Sure? Click again")); return; }
			DeathLog.clearHere(Minecraft.getInstance());
			rows = DeathLog.here(Minecraft.getInstance());
			page = 0; confirmClear = false; b.setMessage(Component.literal("Clear history")); refresh();
		}).bounds(left + 38, by, 100, 20).build();
		Button close = Button.builder(Component.literal("Close"), b -> onClose()).bounds(left + 142, by, 100, 20).build();
		next = Button.builder(Component.literal(">"), b -> { if ((page + 1) * PER_PAGE < rows.size()) page++; refresh(); }).bounds(left + 246, by, 24, 20).build();
		this.addRenderableWidget(prev);
		this.addRenderableWidget(clear);
		this.addRenderableWidget(close);
		this.addRenderableWidget(next);
		refresh();
	}

	private void refresh() {
		int pages = Math.max(1, (rows.size() + PER_PAGE - 1) / PER_PAGE);
		if (page >= pages) page = pages - 1;
		prev.active = page > 0;
		next.active = (page + 1) * PER_PAGE < rows.size();
		clear.active = !rows.isEmpty();
	}

	private String fit(String s, int max) {
		if (this.font.width(s) <= max) return s;
		while (s.length() > 1 && this.font.width(s + "...") > max) s = s.substring(0, s.length() - 1);
		return s + "...";
	}

	private static String age(long then) {
		long s = Math.max(0L, (System.currentTimeMillis() - then) / 1000L);
		if (s < 60) return "just now";
		if (s < 3600) return (s / 60) + " min ago";
		if (s < 86400) return (s / 3600) + " h ago";
		return (s / 86400) + " d ago";
	}

	private int rowAt(double mx, double my) {
		if (mx < left + 10 || mx > left + W - 10 || my < rowsY) return -1;
		int k = (int) ((my - rowsY) / ROW_H);
		if (k < 0 || k >= PER_PAGE) return -1;
		int i = page * PER_PAGE + k;
		return i < rows.size() ? i : -1;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		int i = rowAt(event.x(), event.y());
		if (i >= 0 && event.button() == 0) {
			boolean ok = DeathCam.copyText(Minecraft.getInstance(), rows.get(i).coords());
			note = ok ? "Copied " + rows.get(i).coords() : "Could not copy";
			return true;
		}
		return false;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(g, mouseX, mouseY, partialTick);
		Minecraft mc = Minecraft.getInstance();
		int bottom = rowsY + PER_PAGE * ROW_H + 6 + 20 + 6;
		g.fill(left, top - 4, left + W, bottom, 0xC0101018);
		int pages = Math.max(1, (rows.size() + PER_PAGE - 1) / PER_PAGE);
		g.text(this.font, "Death map", left + 10, top + 3, 0xFFA8C0FF, true);
		String pg = rows.isEmpty() ? "" : "page " + (page + 1) + "/" + pages;
		g.text(this.font, pg, left + W - 10 - this.font.width(pg), top + 3, 0xFF9AA0B8, true);

		// map
		g.fill(mapX0 - 1, mapY0 - 1, mapX1 + 1, mapY1 + 1, 0xFF3A4570);
		g.fill(mapX0, mapY0, mapX1, mapY1, 0xFF0C0F18);
		String curDim = DeathLog.dim(mc);
		double cx = 0, cz = 0;
		boolean haveCenter = mc.player != null;
		if (haveCenter) { cx = mc.player.getX(); cz = mc.player.getZ(); }
		else if (!rows.isEmpty()) { cx = rows.get(0).x; cz = rows.get(0).z; }
		double maxR = 16;
		for (DeathLog.Entry e : rows) {
			if (!e.dim.equals(curDim)) continue;
			maxR = Math.max(maxR, Math.max(Math.abs(e.x + 0.5 - cx), Math.abs(e.z + 0.5 - cz)));
		}
		double scale = (MAP_H / 2.0 - 5.0) / maxR;
		int mcx = (mapX0 + mapX1) / 2, mcy = (mapY0 + mapY1) / 2;
		int hover = rowAt(mouseX, mouseY);
		for (int i = rows.size() - 1; i >= 0; i--) {
			DeathLog.Entry e = rows.get(i);
			if (!e.dim.equals(curDim)) continue;
			int px = mcx + (int) Math.round((e.x + 0.5 - cx) * scale);
			int py = mcy + (int) Math.round((e.z + 0.5 - cz) * scale);
			px = Math.max(mapX0 + 2, Math.min(mapX1 - 3, px));
			py = Math.max(mapY0 + 2, Math.min(mapY1 - 3, py));
			if (i == hover) { g.fill(px - 3, py - 3, px + 4, py + 4, 0xFFFFFFFF); }
			g.fill(px - 1, py - 1, px + 2, py + 2, i == 0 ? 0xFFFF4040 : 0xFFFFA040);
		}
		if (haveCenter) { // you
			g.fill(mcx - 3, mcy, mcx + 4, mcy + 1, 0xFFFFFFFF);
			g.fill(mcx, mcy - 3, mcx + 1, mcy + 4, 0xFFFFFFFF);
		}
		g.text(this.font, "N", mapX0 + 3, mapY0 + 2, 0xFF9AA0B8, false);
		String scaleText = rows.isEmpty() ? "" : "edge = " + Math.round(maxR + 5.0 / scale) + " blocks";
		g.text(this.font, scaleText, mapX1 - 3 - this.font.width(scaleText), mapY1 - 10, 0xFF6F7690, false);

		// list
		if (rows.isEmpty()) {
			g.text(this.font, "No deaths recorded here yet.", left + 10, rowsY + 8, 0xFFFFFFFF, true);
		}
		for (int k = 0; k < PER_PAGE; k++) {
			int i = page * PER_PAGE + k;
			if (i >= rows.size()) break;
			DeathLog.Entry e = rows.get(i);
			int y = rowsY + k * ROW_H;
			boolean over = i == hover;
			g.fill(left + 10, y, left + W - 10, y + ROW_H - 2, over ? 0xFF2A3050 : 0xFF161A28);
			String dist;
			if (mc.player != null && e.dim.equals(curDim)) {
				double dx = e.x + 0.5 - mc.player.getX(), dy = e.y - mc.player.getY(), dz = e.z + 0.5 - mc.player.getZ();
				dist = Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz)) + " blocks away";
			} else {
				dist = "other dimension";
			}
			g.text(this.font, "#" + (i + 1) + "  " + e.coords(), left + 14, y + 2, i == 0 ? 0xFFFF9090 : 0xFFFFFFFF, true);
			g.text(this.font, dist, left + W - 14 - this.font.width(dist), y + 2, 0xFF9AA0B8, true);
			String sub = age(e.time) + (e.cause.isEmpty() ? "" : " - " + e.cause);
			g.text(this.font, fit(sub, W - 28), left + 14, y + 11, 0xFF9AA0B8, false);
		}
		if (!note.isEmpty()) {
			g.text(this.font, fit(note, W - 20), left + 10, bottom + 4, 0xFFB8FFB8, true);
		}
	}

	@Override
	public boolean shouldCloseOnEsc() { return true; }

	@Override
	public void onClose() {
		Minecraft.getInstance().gui.setScreen(parent);
	}
}
