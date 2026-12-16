package com.coopkit.client;

import com.coopkit.waypoints.Waypoint;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;

final class MapWaypointScreen extends Screen {
    private final MapScreen parent;
    private final Waypoint waypoint;
    private int size, opacity, left, top;
    private boolean minimap;
    private MapWaypointStyle.Icon icon;

    MapWaypointScreen(MapScreen parent, Waypoint waypoint) {
        super(Component.translatable("coopkit.map.waypoint_style"));
        this.parent = parent;
        this.waypoint = waypoint;
        var style = MapWaypointStyle.get(waypoint);
        size = style.size();
        opacity = style.opacity();
        minimap = style.minimap();
        icon = style.icon();
    }

    @Override
    protected void init() {
        left = width / 2 - 110;
        top = Math.max(4, height / 2 - 88);
        addRenderableWidget(new PercentSlider(top + 43, "coopkit.map.waypoint_size", 25, 300, size, i -> size = i));
        addRenderableWidget(new PercentSlider(top + 67, "coopkit.opacity", 10, 100, opacity, i -> opacity = i));
        addRenderableWidget(CycleButton.onOffBuilder(minimap).create(left + 8, top + 91, 204, 20,
                Component.translatable("coopkit.map.option.minimap"), (b, value) -> minimap = value));
        addRenderableWidget(Button.builder(iconLabel(), b -> {
            icon = icon.next();
            b.setMessage(iconLabel());
        }).bounds(left + 8, top + 115, 204, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("controls.reset"), b -> {
            var defaults = MapWaypointStyle.defaults(waypoint);
            size = defaults.size();
            opacity = defaults.opacity();
            minimap = defaults.minimap();
            icon = defaults.icon();
            rebuildWidgets();
        }).bounds(left + 8, top + 142, 62, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("coopkit.save"), b -> {
            MapWaypointStyle.set(waypoint, new MapWaypointStyle(size, opacity, minimap, icon));
            onClose();
        }).bounds(left + 74, top + 142, 66, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(left + 144, top + 142, 68, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        UiTheme.frame(graphics, left, top, left + 220, top + 170);
        graphics.centeredText(font, title, width / 2, top + 7, UiTheme.TEXT);
        String name = font.plainSubstrByWidth(waypoint.name(), 158);
        int iconX = width / 2 - font.width(name) / 2 - 16;
        int iconY = top + 29;
        var style = new MapWaypointStyle(size, opacity, minimap, icon);
        MapRenderer.drawWaypointDot(graphics, waypoint, style, iconX, iconY, true);
        graphics.centeredText(font, name, width / 2 + 5, top + 25, UiTheme.TEXT);
        super.extractRenderState(graphics);
    }

    private Component iconLabel() {
        return Component.translatable("coopkit.map.waypoint_icon", Component.translatable(icon.translationKey()));
    }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    private final class PercentSlider extends AbstractSliderButton {
        private final String label;
        private final int min, max;
        private final IntConsumer update;

        PercentSlider(int y, String label, int min, int max, int initial, IntConsumer update) {
            super(left + 8, y, 204, 20, Component.empty(), (initial - min) / (double) (max - min));
            this.label = label;
            this.min = min;
            this.max = max;
            this.update = update;
            updateMessage();
        }

        private int percent() { return min + (int) Math.round(value * (max - min)); }

        @Override protected void updateMessage() {
            setMessage(Component.translatable(label).append(" " + percent() + "%"));
        }

        @Override protected void applyValue() { update.accept(percent()); }
    }
}
