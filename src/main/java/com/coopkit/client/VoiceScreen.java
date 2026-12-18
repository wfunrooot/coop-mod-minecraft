package com.coopkit.client;

import com.coopkit.voice.VoiceStatus;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import com.coopkit.client.voice.VoiceDevices;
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
    private long testUntil;
    private Button testButton;
    private int top() { return Math.max(4, height / 2 - (LanVoiceClient.externalInstalled() ? 72 : 113)); }
    private int panel() { return Math.min(364, width - 12); }
    private static Component tr(String key, Object... args) { return Component.translatable(SETTINGS + key, args); }
    private Component testLabel() { return tr(LanVoiceAudio.isMicTesting() ? "test_stop" : "test_start"); }
    @Override public void removed() { LanVoiceAudio.stopMicTest(); super.removed(); }
    @Override public void update(net.minecraft.client.DeltaTracker deltaTracker) {
        if (testButton != null) {
            testButton.setMessage(testLabel());
            testButton.active = !LanVoiceClient.transmitting();
        }
    }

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
        }).bounds(x, y + 47, half, 20).build());
        var mute = addRenderableWidget(Button.builder(tr(LanVoiceClient.selfMuted() ? "unmute" : "mute"), b -> {
            LanVoiceClient.setSelfMuted(!LanVoiceClient.selfMuted());
            rebuildWidgets();
        }).bounds(x + half + 4, y + 47, half, 20).build());
        mute.setTooltip(net.minecraft.client.gui.components.Tooltip.create(LanVoiceClient.muteHint()));
        for (var mode : LanVoiceClient.Mode.values()) {
            int step = w / 3;
            var button = addRenderableWidget(Button.builder(tr("mode." + mode.name().toLowerCase(Locale.ROOT)), b -> {
                LanVoiceAudio.stopMicTest();
                LanVoiceClient.setMode(mode);
                rebuildWidgets();
            }).bounds(x + mode.ordinal() * step, y + 69, step - 2, 20).build());
            button.active = mode != LanVoiceClient.mode();
            if (mode == LanVoiceClient.Mode.OPEN)
                button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("open_hint")));
        }
        deviceButton(x, y + 91, half, VoiceDevices.Direction.INPUT);
        deviceButton(x + half + 4, y + 91, half, VoiceDevices.Direction.OUTPUT);
        addRenderableWidget(Button.builder(Component.translatable("coopkit.voice.audio.open"),
                b -> minecraft.gui.setScreen(new VoiceAudioScreen(this)))
                .bounds(x, y + 113, half, 20).build());
        var background = addRenderableWidget(Button.builder(tr(LanVoiceClient.backgroundOpen() ? "background_on" : "background_off"), b -> {
            LanVoiceClient.setBackgroundOpen(!LanVoiceClient.backgroundOpen());
            rebuildWidgets();
        }).bounds(x + half + 4, y + 113, half, 20).build());
        background.active = LanVoiceClient.enabled();
        background.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("background_hint")));
        testButton = addRenderableWidget(Button.builder(testLabel(), b -> {
            if (LanVoiceAudio.isMicTesting()) LanVoiceAudio.stopMicTest();
            else if (!LanVoiceClient.transmitting()) {
                LanVoiceAudio.startMicTest();
                testUntil = System.nanoTime() + 1_000_000_000L;
            }
            b.setMessage(testLabel());
        }).bounds(x, y + 135, w, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("coopkit.voice.group.title"),
                b -> minecraft.gui.setScreen(new VoiceGroupsScreen(this)))
                .bounds(x, y + 187, half, 20).build()).active = VoiceGroupClient.available();
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(x + half + 4, y + 187, half, 20).build());
    }

    private void deviceButton(int x, int y, int w, VoiceDevices.Direction direction) {
        var devices = VoiceDevices.list(direction);
        var selected = VoiceDevices.selected(direction);
        String label = selected.isEmpty() ? tr("default").getString() : tr("device_unavailable").getString();
        int current = -1;
        for (int i = 0; i < devices.size(); i++) {
            var device = devices.get(i);
            if (selected.equals(device.id())) {
                current = i;
                if (!selected.isEmpty()) label = device.label();
                break;
            }
        }
        final int index = current;
        String full = tr("device." + direction.name().toLowerCase(Locale.ROOT)).getString() + ": " + label;
        var b = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(full, Math.max(1, w - 8))), button -> {
            if (devices.isEmpty()) return;
            LanVoiceAudio.stopMicTest();
            VoiceDevices.select(direction, devices.get((index + 1) % devices.size()).id());
            LanVoiceClient.devicesChanged();
            rebuildWidgets();
        }).bounds(x, y, w, 20).build());
        b.active = devices.size() > 1 || index < 0 && !devices.isEmpty();
        b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(full)));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        int pw = panel(), left = (width - pw) / 2, y = top();
        boolean external = LanVoiceClient.externalInstalled();
        UiTheme.frame(graphics, left, y, left + pw, y + (external ? 147 : 214));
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
            var hint = LanVoiceClient.mode() == LanVoiceClient.Mode.OPEN ? tr(LanVoiceClient.backgroundOpen() ? "background_hint" : "open_hint")
                    : LanVoiceClient.mode() == LanVoiceClient.Mode.OFF || LanVoiceClient.selfMuted() ? tr("outgoing_only")
                    : Component.translatable("coopkit.voice.native.hint", LanVoiceClient.hint());
            graphics.centeredText(font, font.plainSubstrByWidth(hint.getString(), pw - 18), width / 2, y + 33, UiTheme.TEXT);
            int x = left + 8, w = pw - 16;
            double level = LanVoiceAudio.micLevel();
            graphics.fill(x, y + 159, x + w, y + 165, 0xFF202933);
            graphics.fill(x, y + 159, x + (int)(w * Math.clamp(level, 0.0, 1.0)), y + 165, 0xFF66DCF5);
            String key = LanVoiceAudio.micTestFailed() ? "test_failed" : LanVoiceAudio.isMicTesting()
                    ? level >= 0.015 ? "test_signal" : System.nanoTime() >= testUntil ? "test_silent" : "test_wait" : "test_idle";
            graphics.centeredText(font, tr(key), width / 2, y + 170, UiTheme.TEXT);
        }
        super.extractRenderState(graphics);
    }

    @Override public boolean isPauseScreen() {
        return false;
    }
}
