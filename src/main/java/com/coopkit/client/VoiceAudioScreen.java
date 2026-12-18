package com.coopkit.client;

import com.coopkit.client.voice.VoiceDevices;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

final class VoiceAudioScreen extends Screen {
    private final Screen parent;
    private List<PlayerInfo> players = List.of();
    private UUID selectedPlayer;
    private Button loopback;

    VoiceAudioScreen(Screen parent) {
        super(tr("title"));
        this.parent = parent;
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("coopkit.voice.audio." + key, args);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { if (minecraft != null) minecraft.gui.setScreen(parent); }
    @Override public void removed() {
        LanVoiceClient.stopLocalMicTest();
        super.removed();
    }
    private int top() { return Math.max(3, (height - 236) / 2); }
    private Component loopbackLabel() {
        return tr(LanVoiceAudio.isLoopback() ? "loopback_stop" : "loopback_start",
                LanVoiceAudio.LOOPBACK_SECONDS);
    }

    @Override protected void init() {
        players = OnlinePlayers.list(true);
        var selected = players.stream().filter(p -> p.getProfile().id().equals(selectedPlayer)).findFirst()
                .orElse(players.isEmpty() ? null : players.getFirst());
        selectedPlayer = selected == null ? null : selected.getProfile().id();
        int w = Math.min(290, width - 18), x = (width - w) / 2, y = top();
        int half = (w - 4) / 2;
        deviceButton(x, y + 24, half, VoiceDevices.Direction.INPUT);
        deviceButton(x + half + 4, y + 24, w - half - 4, VoiceDevices.Direction.OUTPUT);
        addSlider(x, y + 46, w, LanVoiceAudio.micGain() / 2,
                v -> tr("mic", percent(v * 2)), v -> LanVoiceAudio.setMicGain(v * 2));
        addSlider(x, y + 70, w, LanVoiceAudio.outputVolume(),
                v -> tr("global", percent(v)), LanVoiceAudio::setOutputVolume);
        if (selected != null) {
            UUID id = selectedPlayer;
            addSlider(x + 24, y + 99, w - 48, LanVoiceAudio.playerVolume(id),
                    v -> tr("player", selected.getProfile().name(), percent(v)),
                    v -> LanVoiceAudio.setPlayerVolume(id, v));
            addRenderableWidget(Button.builder(Component.literal("<"), b -> cycle(-1))
                    .bounds(x, y + 99, 20, 20).build()).active = players.size() > 1;
            addRenderableWidget(Button.builder(Component.literal(">"), b -> cycle(1))
                    .bounds(x + w - 20, y + 99, 20, 20).build()).active = players.size() > 1;
        }
        addSlider(x, y + 123, w, MicSensitivity.value(),
                v -> tr("sensitivity", percent(v)), MicSensitivity::setValue);
        loopback = addRenderableWidget(Button.builder(loopbackLabel(), b -> {
            if (LanVoiceAudio.isLoopback()) LanVoiceClient.stopLocalMicTest();
            else LanVoiceClient.startLocalMicTest();
            b.setMessage(loopbackLabel());
        }).bounds(x, y + 171, w, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 54, y + 210, 108, 20).build());
    }

    @Override public void tick() {
        if (loopback != null) loopback.setMessage(loopbackLabel());
        var online = OnlinePlayers.list(true);
        if (!online.stream().map(p -> p.getProfile().id()).toList()
                .equals(players.stream().map(p -> p.getProfile().id()).toList())) rebuild();
    }

    private void cycle(int step) {
        if (players.isEmpty()) return;
        int i = 0;
        while (i < players.size() && !players.get(i).getProfile().id().equals(selectedPlayer)) i++;
        selectedPlayer = players.get(Math.floorMod(i + step, players.size())).getProfile().id();
        rebuild();
    }

    private void deviceButton(int x, int y, int width, VoiceDevices.Direction direction) {
        var devices = VoiceDevices.list(direction);
        String selected = VoiceDevices.selected(direction);
        var fallback = Component.translatable("coopkit.voice.settings.default").getString();
        String label = selected.isEmpty() ? fallback
                : Component.translatable("coopkit.voice.settings.device_unavailable").getString();
        int current = -1;
        for (int i = 0; i < devices.size(); i++) {
            var device = devices.get(i);
            if (!selected.equals(device.id())) continue;
            current = i;
            if (!selected.isEmpty()) label = device.label();
            break;
        }
        int index = current;
        String prefix = Component.translatable("coopkit.voice.settings.device." +
                direction.name().toLowerCase(Locale.ROOT)).getString();
        String full = prefix + ": " + label;
        var button = addRenderableWidget(Button.builder(
                Component.literal(font.plainSubstrByWidth(full, Math.max(1, width - 8))), b -> {
                    if (devices.isEmpty()) return;
                    LanVoiceClient.stopLocalMicTest();
                    VoiceDevices.select(direction, devices.get((index + 1) % devices.size()).id());
                    LanVoiceClient.devicesChanged();
                    rebuild();
                }).bounds(x, y, width, 20).build());
        button.active = devices.size() > 1 || index < 0 && !devices.isEmpty();
        button.setTooltip(Tooltip.create(Component.literal(full)));
    }

    private void rebuild() { clearWidgets(); init(); }

    private void addSlider(int x, int y, int w, double initial, DoubleFunction<Component> label,
                           DoubleConsumer apply) {
        var slider = new AbstractSliderButton(x, y, w, 20, label.apply(initial), initial) {
            @Override protected void updateMessage() { setMessage(label.apply(value)); }
            @Override protected void applyValue() { apply.accept(value); }
        };
        addRenderableWidget(slider);
    }

    private static int percent(double value) { return (int) Math.round(value * 100); }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        int panel = Math.min(306, width - 8), left = (width - panel) / 2, y = top();
        UiTheme.frame(graphics, left, y, left + panel, y + 235);
        graphics.centeredText(font, title, width / 2, y + 9, UiTheme.TEXT);
        if (selectedPlayer == null) graphics.centeredText(font, tr("none"), width / 2, y + 105, UiTheme.TEXT);
        int lineY = y + 148;
        for (var line : font.split(tr("headphones"), panel - 18)) {
            if (lineY > y + 158) break;
            graphics.text(font, line, left + 9, lineY, UiTheme.TEXT, false);
            lineY += 10;
        }
        if (LanVoiceAudio.isLoopback()) {
            int meter = panel - 18;
            graphics.fill(left + 9, y + 196, left + 9 + meter, y + 202, 0xFF202933);
            graphics.fill(left + 9, y + 196, left + 9 + (int)(meter * LanVoiceAudio.micLevel()), y + 202, 0xFF66DCF5);
        } else if (LanVoiceAudio.micTestFailed()) {
            graphics.centeredText(font, tr("loopback_failed"), width / 2, y + 197, UiTheme.TEXT);
        }
        super.extractRenderState(graphics);
    }
}
