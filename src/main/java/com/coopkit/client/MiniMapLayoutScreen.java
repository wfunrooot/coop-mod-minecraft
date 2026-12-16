package com.coopkit.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

final class MiniMapLayoutScreen extends Screen {
    private final Screen parent;
    private boolean moving, resizing;
    private double gripX, gripY;
    private int startLeft, startTop, startSize;

    MiniMapLayoutScreen(Screen parent) {
        super(Component.translatable("coopkit.map.layout"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        moving = resizing = false;
        addRenderableWidget(Button.builder(Component.translatable("controls.reset"), b -> {
            MapOptions.x = 1;
            MapOptions.y = 0;
            MapOptions.size = 104;
        }).bounds(width / 2 - 107, height - 23, 102, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 + 5, height - 23, 102, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        var bounds = MiniMapHud.bounds(width, height, false);
        MiniMapHud.draw(graphics, minecraft, graphics.deltaTracker().getGameTimeDeltaPartialTick(false), bounds, false);
        int x = bounds.left() + bounds.size();
        int y = bounds.top() + bounds.size();
        graphics.fill(x - 9, y - 9, x, y, UiTheme.ACCENT);
        graphics.centeredText(font, Component.translatable("coopkit.map.layout.hint"), width / 2, 5, UiTheme.TEXT);
        super.extractRenderState(graphics);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double x = event.x(), y = event.y();
        var bounds = MiniMapHud.bounds(width, height, false);
        if (event.isLeftMouse() && bounds.contains(x, y)
                && x >= bounds.left() + bounds.size() - 10 && y >= bounds.top() + bounds.size() - 10) {
            resizing = true;
        } else {
            if (super.mouseClicked(event, doubleClick)) return true;
            if (!event.isLeftMouse() || !bounds.contains(x, y)) return false;
            moving = true;
        }
        gripX = x;
        gripY = y;
        startLeft = bounds.left();
        startTop = bounds.top();
        startSize = bounds.size();
        return true;
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double dx, double dy) {
        double x = event.x(), y = event.y();
        if (!event.isLeftMouse() || (!moving && !resizing)) return super.mouseDragged(event, dx, dy);
        if (resizing) {
            double growth = (x - gripX + y - gripY) * 0.5;
            resize(startSize + (int) Math.round(growth), startLeft, startTop);
        } else {
            position(startLeft + x - gripX, startTop + y - gripY);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double amount) {
        var bounds = MiniMapHud.bounds(width, height, false);
        if (amount == 0 || !bounds.contains(x, y)) return super.mouseScrolled(x, y, horizontal, amount);
        resize(bounds.size() + (amount > 0 ? 8 : -8), bounds.left(), bounds.top());
        return true;
    }

    private void resize(int size, int left, int top) {
        MapOptions.size = Math.clamp(size, 48, 256);
        position(left, top);
    }

    private void position(double left, double top) {
        int size = MiniMapHud.bounds(width, height, false).size();
        int roomX = width - MiniMapHud.LEFT - MiniMapHud.RIGHT - size;
        int roomY = height - MiniMapHud.TOP - MiniMapHud.BOTTOM - size;
        if (roomX > 0) MapOptions.x = Math.clamp((left - MiniMapHud.LEFT) / roomX, 0, 1);
        if (roomY > 0) MapOptions.y = Math.clamp((top - MiniMapHud.TOP) / roomY, 0, 1);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        if (event.isLeftMouse() && (moving || resizing)) {
            moving = resizing = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public void removed() { MapOptions.save(); }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }
}
