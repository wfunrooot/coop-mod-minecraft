package com.coopkit.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

public final class MiniMapHud {
    static final int LEFT = 8, TOP = 20, RIGHT = 8, BOTTOM = 16;
    record Bounds(int left, int top, int size) {
        boolean contains(double x, double y) {
            return x >= left && x <= left + size && y >= top && y <= top + size;
        }
    }
    private MiniMapHud() {}

    public static void render(GuiGraphicsExtractor graphics, Minecraft mc, float tickDelta) {
        LocalPlayer player = mc.player;
        if (!MapOptions.minimap || player == null || mc.gui.hud.isHidden() || mc.gui.screen() != null) return;

        boolean expanded = MapOptions.expand && mc.options.keyPlayerList.isDown();
        draw(graphics, mc, tickDelta, bounds(mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight(), expanded), expanded);
    }

    static Bounds bounds(int width, int height, boolean expanded) {
        int size = Math.max(0, Math.min(expanded ? Math.min(320, MapOptions.size * 2) : MapOptions.size,
                Math.min(width - LEFT - RIGHT, height - TOP - BOTTOM)));
        int left = LEFT + (int) Math.round((width - LEFT - RIGHT - size) * MapOptions.x);
        int top = TOP + (int) Math.round((height - TOP - BOTTOM - size) * MapOptions.y);
        return new Bounds(left, top, size);
    }

    static void draw(GuiGraphicsExtractor graphics, Minecraft mc, float tickDelta, Bounds bounds, boolean expanded) {
        LocalPlayer player = mc.player;
        if (player == null) return;
        int size = bounds.size();
        if (size < 32) return;
        int left = bounds.left();
        int top = bounds.top();
        var pos = player.getPosition(tickDelta);
        MapView view = new MapView(left, top, left + size, top + size, pos.x, pos.z,
                MapOptions.scale, player.getViewYRot(tickDelta), MapOptions.rotate);
        MapRenderer.render(graphics, view, mc, tickDelta, false, expanded);
        double northRadius = size * 0.5 - 8;
        int northX = (int) Math.round(view.middleX() + view.sin() * northRadius);
        int northY = (int) Math.round(view.middleY() - view.cos() * northRadius);
        graphics.centeredText(mc.font, "N", northX, northY - 4, UiTheme.TEXT);
        String coords = "X " + Mth.floor(pos.x) + "  Y " + Mth.floor(pos.y) + "  Z " + Mth.floor(pos.z);
        graphics.text(mc.font, coords, Math.max(LEFT, left + size - mc.font.width(coords)),
                top + size + 3, UiTheme.TEXT, true);
    }
}
