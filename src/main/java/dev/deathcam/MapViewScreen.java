package dev.deathcam;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

/**
 * A full-screen view of a filled map, drawn from the map data your client already has. The server only sends a map's
 * pixels while the map is held or in a frame in front of you, so a map you never looked at while alive can be empty.
 */
public final class MapViewScreen extends Screen {
    private final MapId id;
    private final String name;

    public MapViewScreen(MapId id, String name) {
        super(Component.literal("Map"));
        this.id = id;
        this.name = name;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        Minecraft mc = Minecraft.getInstance();
        MapItemSavedData data = mc.level == null ? null : mc.level.getMapData(id);
        if (data == null) {
            String msg = "This map's pixels were never sent to you (hold a map while alive to load it).";
            g.text(this.font, msg, (this.width - this.font.width(msg)) / 2, this.height / 2, 0xFFFFFFFF, true);
            return;
        }
        int scale = Math.max(1, Math.min(this.height - 50, this.width - 40) / 128);
        int px = 128 * scale, x0 = (this.width - px) / 2, y0 = (this.height - px) / 2;
        g.fill(x0 - 7, y0 - 7, x0 + px + 7, y0 + px + 7, 0xFF5A3D22);
        g.fill(x0 - 4, y0 - 4, x0 + px + 4, y0 + px + 4, 0xFFD8C69A);
        byte[] colors = data.colors;
        for (int row = 0; row < 128; row++) {
            int c = 0;
            while (c < 128) {
                int b = colors[c + row * 128] & 255;
                int j = c + 1;
                while (j < 128 && (colors[j + row * 128] & 255) == b) j++; // one fill per run of the same colour
                if ((b >> 2) != 0) { // ids 0 to 3 are transparent
                    int abgr = MapColor.getColorFromPackedId(b);
                    int argb = 0xFF000000 | ((abgr & 0xFF) << 16) | (abgr & 0xFF00) | ((abgr >> 16) & 0xFF);
                    g.fill(x0 + c * scale, y0 + row * scale, x0 + j * scale, y0 + (row + 1) * scale, argb);
                }
                c = j;
            }
        }
        g.text(this.font, name, (this.width - this.font.width(name)) / 2, y0 - 18, 0xFFFFFFFF, true);
    }
}
