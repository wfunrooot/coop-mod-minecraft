package com.coopkit.client;

import com.coopkit.voice.VoiceStatus;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.Locale;

final class VoiceScreen extends Screen {
    private static final KeyMapping OPEN =
            new KeyMapping("key.coopkit.voice", InputConstants.KEY_F8, Keys.CATEGORY);

    static void register() {
        KeyMappingHelper.registerKeyMapping(OPEN);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (OPEN.consumeClick()) {
                if (client.player != null && client.gui.screen() == null) client.gui.setScreen(new VoiceScreen(null));
            }
        });
    }

    private final Screen parent;

    VoiceScreen(Screen parent) {
        super(Component.translatable("coopkit.voice.title"));
        this.parent = parent;
    }

    @Override public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override protected void init() {
        int top = Math.max(4, height / 2 - 60);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 55, top + 81, 110, 20).build());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        int panelWidth = Math.min(364, width - 12);
        int left = (width - panelWidth) / 2;
        int top = Math.max(4, height / 2 - 60);
        UiTheme.frame(graphics, left, top, left + panelWidth, top + 110);
        graphics.centeredText(font, title, width / 2, top + 12, UiTheme.TEXT);
        VoiceStatus.State status = VoiceStatus.current();
        Component state = Component.translatable("coopkit.voice.state." + status.name().toLowerCase(Locale.ROOT));
        graphics.centeredText(font, state, width / 2, top + 32, UiTheme.TEXT);
        String hint = status == VoiceStatus.State.NOT_INSTALLED ? "install" : "controls";
        var lines = font.split(Component.translatable("coopkit.voice." + hint), panelWidth - 16);
        int y = top + 49;
        for (var line : lines) {
            graphics.text(font, line, left + 8, y, UiTheme.TEXT, false);
            y += 10;
        }
        super.extractRenderState(graphics);
    }

    @Override public boolean isPauseScreen() {
        return false;
    }
}
