package com.coopkit.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

final class VoiceAudioScreen extends Screen {
    private final Screen parent;
    private List<PlayerInfo> players = List.of();
    private UUID selectedPlayer;

    VoiceAudioScreen(Screen parent) {
        super(tr("title"));
        this.parent = parent;
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("coopkit.voice.audio." + key, args);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { if (minecraft != null) minecraft.gui.setScreen(parent); }
    private int top() { return Math.max(4, (height - 141) / 2); }

    @Override protected void init() {
        players = OnlinePlayers.list(true);
        var selected = players.stream().filter(p -> p.getProfile().id().equals(selectedPlayer)).findFirst()
                .orElse(players.isEmpty() ? null : players.getFirst());
        selectedPlayer = selected == null ? null : selected.getProfile().id();
        int w = Math.min(290, width - 18), x = (width - w) / 2, y = top();
        addSlider(x, y + 24, w, LanVoiceAudio.micGain() / 2,
                v -> tr("mic", percent(v * 2)), v -> LanVoiceAudio.setMicGain(v * 2));
        addSlider(x, y + 48, w, LanVoiceAudio.outputVolume(),
                v -> tr("global", percent(v)), LanVoiceAudio::setOutputVolume);
        if (selected != null) {
            UUID id = selectedPlayer;
            addSlider(x + 24, y + 77, w - 48, LanVoiceAudio.playerVolume(id),
                    v -> tr("player", selected.getProfile().name(), percent(v)),
                    v -> LanVoiceAudio.setPlayerVolume(id, v));
            addRenderableWidget(Button.builder(Component.literal("<"), b -> cycle(-1))
                    .bounds(x, y + 77, 20, 20).build()).active = players.size() > 1;
            addRenderableWidget(Button.builder(Component.literal(">"), b -> cycle(1))
                    .bounds(x + w - 20, y + 77, 20, 20).build()).active = players.size() > 1;
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 54, y + 109, 108, 20).build());
    }

    @Override public void tick() {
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
        UiTheme.frame(graphics, left, y, left + panel, y + 138);
        graphics.centeredText(font, title, width / 2, y + 9, UiTheme.TEXT);
        if (selectedPlayer == null) graphics.centeredText(font, tr("none"), width / 2, y + 83, UiTheme.TEXT);
        super.extractRenderState(graphics);
    }
}
