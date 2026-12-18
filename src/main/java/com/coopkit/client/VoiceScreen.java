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

    private static final String SETTINGS = "coopkit.voice.settings.";
    private int top() { return Math.max(4, height / 2 - (LanVoiceClient.externalInstalled() ? 73 : 88)); }
    private int panel() { return Math.min(364, width - 12); }
    private static Component tr(String key) { return Component.translatable(SETTINGS + key); }

    @Override protected void init() {
        int y = top(), w = panel() - 16, x = (width - w) / 2, half = (w - 4) / 2;
        if (LanVoiceClient.externalInstalled()) {
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                    .bounds(width / 2 - 55, y + 119, 110, 20).build());
            return;
        }
        addRenderableWidget(Button.builder(tr(LanVoiceClient.enabled() ? "listen_off" : "listen_on"), b -> {
            LanVoiceClient.toggle(minecraft);
            rebuildWidgets();
        }).bounds(x, y + 46, half, 20).build());
        var mute = addRenderableWidget(Button.builder(tr(LanVoiceClient.selfMuted() ? "unmute" : "mute"), b -> {
            LanVoiceClient.setSelfMuted(!LanVoiceClient.selfMuted());
            rebuildWidgets();
        }).bounds(x + half + 4, y + 46, half, 20).build());
        mute.setTooltip(net.minecraft.client.gui.components.Tooltip.create(LanVoiceClient.muteHint()));

        int step = w / 3;
        for (var mode : LanVoiceClient.Mode.values()) {
            var button = addRenderableWidget(Button.builder(tr("mode." + mode.name().toLowerCase(Locale.ROOT)), b -> {
                LanVoiceClient.setMode(mode);
                rebuildWidgets();
            }).bounds(x + mode.ordinal() * step, y + 69, step - 2, 20).build());
            button.active = mode != LanVoiceClient.mode() && (mode == LanVoiceClient.Mode.OFF || LanVoiceClient.enabled());
            if (mode == LanVoiceClient.Mode.OPEN)
                button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("open_hint")));
        }

        addRenderableWidget(Button.builder(Component.translatable("coopkit.voice.audio.open"),
                b -> minecraft.gui.setScreen(new VoiceAudioScreen(this))).bounds(x, y + 92, half, 20).build());
        var background = addRenderableWidget(Button.builder(tr(LanVoiceClient.backgroundOpen() ? "background_on" : "background_off"), b -> {
            LanVoiceClient.setBackgroundOpen(!LanVoiceClient.backgroundOpen());
            rebuildWidgets();
        }).bounds(x + half + 4, y + 92, half, 20).build());
        background.active = LanVoiceClient.enabled();
        background.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("background_hint")));
        addRenderableWidget(Button.builder(Component.translatable("coopkit.voice.group.title"),
                b -> minecraft.gui.setScreen(new VoiceGroupsScreen(this))).bounds(x, y + 115, half, 20).build()).active
                = VoiceGroupClient.available();
        addRenderableWidget(Button.builder(tr("hud_layout"),
                b -> minecraft.gui.setScreen(new MiniMapLayoutScreen(this))).bounds(x + half + 4, y + 115, half, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 55, y + 146, 110, 20).build());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        int pw = panel(), left = (width - pw) / 2, y = top();
        boolean external = LanVoiceClient.externalInstalled();
        UiTheme.frame(graphics, left, y, left + pw, y + (external ? 147 : 174));
        graphics.centeredText(font, title, width / 2, y + 7, UiTheme.TEXT);
        Component state = external
                ? Component.translatable("coopkit.voice.state." + VoiceStatus.current().name().toLowerCase(Locale.ROOT))
                : LanVoiceClient.status(minecraft);
        graphics.centeredText(font, state, width / 2, y + 20, UiTheme.TEXT);
        if (external) {
            int yy = y + 48;
            for (var line : font.split(Component.translatable("coopkit.voice.controls"), pw - 20)) {
                graphics.text(font, line, left + 10, yy, UiTheme.TEXT, false);
                yy += 10;
            }
        } else {
            var hint = LanVoiceClient.mode() == LanVoiceClient.Mode.OPEN
                    ? tr(LanVoiceClient.backgroundOpen() ? "background_hint" : "open_hint")
                    : LanVoiceClient.mode() == LanVoiceClient.Mode.OFF || LanVoiceClient.selfMuted() ? tr("outgoing_only")
                    : Component.translatable("coopkit.voice.native.hint", LanVoiceClient.hint());
            graphics.centeredText(font, font.plainSubstrByWidth(hint.getString(), pw - 18), width / 2, y + 33, UiTheme.TEXT);
        }
        super.extractRenderState(graphics);
    }

    @Override public boolean isPauseScreen() {
        return false;
    }
}
