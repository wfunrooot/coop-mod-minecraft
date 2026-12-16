package com.coopkit.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.List;

final class WaypointGroupScreen extends Screen {
    private static final int TOP = 50;
    private static final int ROW = 24;
    private final Screen parent;
    private List<WaypointGroups.Group> shown = List.of();
    private int page, pages, panelEnd;
    private boolean error;

    WaypointGroupScreen(Screen parent) {
        super(Component.translatable("coopkit.list.tab.groups"));
        this.parent = parent;
    }

    private int left() { return width / 2 - 160; }

    @Override protected void init() {
        var groups = WaypointGroups.current();
        int perPage = Math.clamp((height - TOP - 36) / ROW, 1, 8);
        pages = Math.max(1, (groups.size() + perPage - 1) / perPage);
        page = Math.clamp(page, 0, pages - 1);
        int start = page * perPage;
        shown = groups.subList(start, Math.min(start + perPage, groups.size()));
        int left = left();
        addRenderableWidget(Button.builder(Component.translatable("coopkit.groups.new"), b ->
                minecraft.gui.setScreen(new WaypointGroupEditor(this, null)))
                .bounds(left, 26, 155, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose())
                .bounds(left + 165, 26, 155, 20).build());
        for (int i = 0; i < shown.size(); i++) {
            var group = shown.get(i);
            int y = TOP + ROW * i;
            addRenderableWidget(Button.builder(Component.translatable("coopkit.groups.open"), b ->
                    minecraft.gui.setScreen(new WaypointListScreen(this, group.id())))
                    .bounds(left + 148, y, 72, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("coopkit.groups.edit"), b ->
                    minecraft.gui.setScreen(new WaypointGroupEditor(this, group)))
                    .bounds(left + 224, y, 72, 20).build());
            Button delete = addRenderableWidget(Button.builder(Component.literal("✕"), b -> confirmDelete(group))
                    .bounds(left + 300, y, 20, 20).build());
            delete.setTooltip(Tooltip.create(Component.translatable("coopkit.groups.delete")));
        }
        int bottom = TOP + perPage * ROW;
        panelEnd = bottom + 32;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> { page--; rebuildWidgets(); })
                .bounds(left, bottom, 24, 20).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.literal(">"), b -> { page++; rebuildWidgets(); })
                .bounds(left + 296, bottom, 24, 20).build()).active = page + 1 < pages;
    }

    private void confirmDelete(WaypointGroups.Group group) {
        minecraft.gui.setScreen(new ConfirmScreen(approved -> {
            if (approved) error = !WaypointGroups.remove(group.id());
            minecraft.gui.setScreen(this);
        }, Component.translatable("coopkit.groups.delete_named", group.name()),
                Component.translatable("coopkit.groups.delete_explain")));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        int left = left();
        UiTheme.frame(graphics, left - 6, 8, left + 326, panelEnd);
        graphics.centeredText(font, title, width / 2, 14, UiTheme.TEXT);
        if (shown.isEmpty()) graphics.centeredText(font, Component.translatable("coopkit.groups.empty"),
                width / 2, TOP + 6, 0xFFAAAAAA);
        for (int i = 0; i < shown.size(); i++) {
            var group = shown.get(i);
            int y = TOP + ROW * i;
            graphics.fill(left + 1, y + 5, left + 11, y + 15, 0xFFFFFFFF);
            graphics.fill(left + 2, y + 6, left + 10, y + 14, 0xFF000000 | group.color());
            graphics.text(font, font.plainSubstrByWidth(group.name(), 127), left + 15, y + 6, UiTheme.TEXT, true);
        }
        var footer = error ? Component.translatable("coopkit.groups.save_error") : Component.literal((page + 1) + " / " + pages);
        graphics.centeredText(font, footer, width / 2, panelEnd - 25, error ? 0xFFFF7777 : UiTheme.TEXT);
        super.extractRenderState(graphics);
    }

    @Override public void onClose() { if (minecraft != null) minecraft.gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
