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
    private int top() { return Math.max(3, (height - 223) / 2); }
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
        deviceButton(x, y + 19, half, VoiceDevices.Direction.INPUT);
        deviceButton(x + half + 4, y + 19, w - half - 4, VoiceDevices.Direction.OUTPUT);
        addSlider(x, y + 40, w, LanVoiceAudio.micGain() / 2,
                v -> tr("mic", percent(v * 2)), v -> LanVoiceAudio.setMicGain(v * 2));
        addSlider(x, y + 61, w, LanVoiceAudio.outputVolume(),
                v -> tr("global", percent(v)), LanVoiceAudio::setOutputVolume);
        if (selected != null) {
            UUID id = selectedPlayer;
            addSlider(x + 24, y + 82, w - 48, LanVoiceAudio.playerVolume(id),
                    v -> tr("player", selected.getProfile().name(), percent(v)),
                    v -> LanVoiceAudio.setPlayerVolume(id, v));
            addRenderableWidget(Button.builder(Component.literal("<"), b -> cycle(-1))
                    .bounds(x, y + 82, 20, 20).build()).active = players.size() > 1;
            addRenderableWidget(Button.builder(Component.literal(">"), b -> cycle(1))
                    .bounds(x + w - 20, y + 82, 20, 20).build()).active = players.size() > 1;
        }
        addSlider(x, y + 103, half, MicNoiseGate.value(),
                v -> v == 0 ? tr("gate_off") : tr("gate", Math.max(1, percent(v))), MicNoiseGate::setValue)
                .setTooltip(Tooltip.create(tr("gate_hint")));
        var denoise = addRenderableWidget(Button.builder(denoiseLabel(), b -> {
            MicDenoise.setEnabled(!MicDenoise.enabled());
            b.setMessage(denoiseLabel());
        }).bounds(x + half + 4, y + 103, w - half - 4, 20).build());
        denoise.setTooltip(Tooltip.create(tr("denoise_hint")));
        addSlider(x, y + 124, w, MicSensitivity.value(),
                v -> tr("sensitivity", percent(v)), MicSensitivity::setValue);
        loopback = addRenderableWidget(Button.builder(loopbackLabel(), b -> {
            if (LanVoiceAudio.isLoopback()) LanVoiceClient.stopLocalMicTest();
            else LanVoiceClient.startLocalMicTest();
            b.setMessage(loopbackLabel());
        }).bounds(x, y + 167, w, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 54, y + 198, 108, 20).build());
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

    private AbstractSliderButton addSlider(int x, int y, int w, double initial, DoubleFunction<Component> label,
                           DoubleConsumer apply) {
        var slider = new AbstractSliderButton(x, y, w, 20, label.apply(initial), initial) {
            @Override protected void updateMessage() { setMessage(label.apply(value)); }
            @Override protected void applyValue() { apply.accept(value); }
        };
        return addRenderableWidget(slider);
    }

    private static Component denoiseLabel() {
        return tr(MicDenoise.enabled() ? "denoise_on" : "denoise_off");
    }

    private static int percent(double value) { return (int) Math.round(value * 100); }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        int panel = Math.min(306, width - 8), left = (width - panel) / 2, y = top();
        UiTheme.frame(graphics, left, y, left + panel, y + 222);
        graphics.centeredText(font, title, width / 2, y + 9, UiTheme.TEXT);
        if (selectedPlayer == null) graphics.centeredText(font, tr("none"), width / 2, y + 88, UiTheme.TEXT);
        int lineY = y + 146;
        for (var line : font.split(tr("headphones"), panel - 18)) {
            if (lineY > y + 156) break;
            graphics.text(font, line, left + 9, lineY, UiTheme.TEXT, false);
            lineY += 10;
        }
        if (LanVoiceAudio.isLoopback()) {
            int meter = panel - 18;
            int x = left + 9;
            boolean gateEnabled = MicNoiseGate.value() > 0;
            double level = gateEnabled
                    ? Math.clamp(LanVoiceAudio.micGateLevel() / MicNoiseGate.MAX_THRESHOLD, 0, 1)
                    : Math.clamp(LanVoiceAudio.micLevel(), 0, 1);
            boolean closed = gateEnabled && !LanVoiceAudio.isMicGateOpen();
            int color = !gateEnabled ? 0xFF66DCF5 : closed ? 0xFFFFBD68 : 0xFF79E891;
            graphics.fill(x, y + 190, x + meter, y + 196, closed ? 0xFF493321 : 0xFF202933);
            graphics.fill(x, y + 190, x + (int)(meter * level), y + 196, color);
            if (gateEnabled) {
                int threshold = x + Math.clamp((int)Math.round(meter * MicNoiseGate.threshold()
                        / MicNoiseGate.MAX_THRESHOLD), 0, meter - 1);
                graphics.fill(threshold, y + 189, threshold + 1, y + 197, 0xFFF4F4F4);
            }
        } else if (LanVoiceAudio.micTestFailed()) {
            graphics.centeredText(font, tr("loopback_failed"), width / 2, y + 189, UiTheme.TEXT);
        }
        super.extractRenderState(graphics);
    }
}
