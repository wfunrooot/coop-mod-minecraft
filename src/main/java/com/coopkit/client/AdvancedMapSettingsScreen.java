package com.coopkit.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

final class AdvancedMapSettingsScreen extends Screen {
    private final Screen parent;
    private int panelWidth;
    private int top;

    AdvancedMapSettingsScreen(Screen parent) {
        super(Component.translatable("coopkit.map.settings.advanced"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(344, width - 18);
        int buttonWidth = (panelWidth - 20) / 2;
        int left = width / 2 - panelWidth / 2 + 8;
        int right = left + buttonWidth + 4;
        top = Math.max(4, height / 2 - 61);

        addRenderableWidget(CycleButton.onOffBuilder(MapOptions.players).create(
                left, top + 21, buttonWidth, 20, Component.translatable("coopkit.map.option.players"), (b, value) -> {
                    MapOptions.players = value;
                    MapOptions.save();
                }));
        addRenderableWidget(CycleButton.onOffBuilder(MapOptions.mobs).create(
                right, top + 21, buttonWidth, 20, Component.translatable("coopkit.map.option.mobs"), (b, value) -> {
                    MapOptions.mobs = value;
                    MapOptions.save();
                }));
        Component listKey = minecraft.options.keyPlayerList.getTranslatedKeyMessage();
        addRenderableWidget(CycleButton.onOffBuilder(MapOptions.expand).create(
                left, top + 45, buttonWidth, 20, Component.translatable("coopkit.map.option.expand", listKey), (b, value) -> {
                    MapOptions.expand = value;
                    MapOptions.save();
                }));
        addRenderableWidget(CycleButton.onOffBuilder(MapOptions.followHeight).create(
                right, top + 45, buttonWidth, 20, Component.translatable("coopkit.map.follow_height"), (b, value) -> {
                    MapOptions.followHeight = value;
                    MapOptions.save();
                }));
        addRenderableWidget(CycleButton.onOffBuilder(MapOptions.minimapPings).create(
                left, top + 69, buttonWidth, 20, Component.translatable("coopkit.map.option.minimap_pings"), (b, value) -> {
                    MapOptions.minimapPings = value;
                    MapOptions.save();
                }));
        addRenderableWidget(CycleButton.onOffBuilder(MapOptions.lastDeath).create(
                right, top + 69, buttonWidth, 20, Component.translatable("coopkit.map.last_death"), (b, value) -> {
                    MapOptions.lastDeath = value;
                    MapOptions.save();
                }));
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose())
                .bounds(right, top + 93, buttonWidth, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int left = width / 2 - panelWidth / 2;
        UiTheme.frame(graphics, left, top, left + panelWidth, top + 122);
        graphics.centeredText(font, title, width / 2, top + 7, UiTheme.TEXT);
        super.extractRenderState(graphics);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
