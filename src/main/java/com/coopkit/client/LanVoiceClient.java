package com.coopkit.client;

import com.coopkit.voice.LanVoicePackets;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

final class LanVoiceClient {
    private static final KeyMapping TALK = new KeyMapping("key.coopkit.voice_talk", InputConstants.KEY_V, Keys.CATEGORY);
    private static final AtomicInteger QUEUED_SENDS = new AtomicInteger();
    private static final long MAX_SEND_AGE = 100_000_000L;
    enum Mode { OFF, OPEN, PTT }
    private static Mode sessionMode = Mode.OFF;
    private static boolean sessionListening;
    private static boolean selfMuted;
    private static final KeyMapping MUTE = new KeyMapping("key.coopkit.voice_mute", InputConstants.UNKNOWN.getValue(), Keys.CATEGORY);
    private static boolean subscribed;
    private static boolean needsRelease;
    private static boolean captureError;
    private static boolean playbackError;
    private static ClientLevel lastLevel;
    private static LanVoiceAudio.Capture capture;
    private static LanVoiceAudio.Playback playback = new LanVoiceAudio.Playback();

    private LanVoiceClient() {}

    static void register() {
        KeyMappingHelper.registerKeyMapping(TALK);
        KeyMappingHelper.registerKeyMapping(MUTE);
        ClientPlayNetworking.registerGlobalReceiver(LanVoicePackets.Down.TYPE, (packet, context) -> {
            var c = context.client();
            if (!subscribed || !canUse(c) || lastLevel != c.level
                    || !c.player.isAlive() || c.player.isSpectator() || packet.speaker().equals(c.player.getUUID())) return;
            var output = playback;
            output.receive(packet.speaker(), packet.audio(), () -> c.execute(() -> {
                if (playback == output) playbackError = true;
            }));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, c) -> {
            c.execute(() -> {
                subscribed = false;
                sessionMode = Mode.OFF;
                sessionListening = false;
                selfMuted = false;
                LanVoiceAudio.stopMicTest();
                lastLevel = null;
                stopAudio();
            });
        });
        ClientTickEvents.END_CLIENT_TICK.register(LanVoiceClient::tick);
    }

    static boolean externalInstalled() { return FabricLoader.getInstance().isModLoaded("voicechat"); }

    private static boolean canUse(Minecraft c) {
        return !externalInstalled() && c.player != null && c.level != null && c.getConnection() != null
                && ClientPlayNetworking.canSend(LanVoicePackets.Subscribe.TYPE)
                && ClientPlayNetworking.canSend(LanVoicePackets.Up.TYPE);
    }

    static Mode mode() { return sessionMode; }
    static boolean enabled() { return sessionListening; }
    static void toggle(Minecraft c) {
        if (!sessionListening && !canUse(c)) return;
        sessionListening = !sessionListening;
        if (!sessionListening) {
            sessionMode = Mode.OFF;
            stopAudio();
        }
        changeSubscription(sessionListening && canUse(c));
    }
    static void setMode(Mode mode) {
        var c = Minecraft.getInstance();
        if (mode != Mode.OFF && (!canUse(c) || !sessionListening)) return;
        sessionMode = mode;
        stopCapture();
        captureError = false;
        needsRelease = true;
    }
    static boolean selfMuted() { return selfMuted; }
    static void setSelfMuted(boolean muted) {
        selfMuted = muted;
        stopCapture();
        needsRelease = true;
        if (!muted) captureError = false;
    }
    static boolean transmitting() {
        return capture != null && capture.recording() && talkHeld(Minecraft.getInstance());
    }
    static void devicesChanged() { stopAudio(); }

    static Component muteHint() {
        return MUTE.isUnbound() ? Component.translatable("coopkit.voice.settings.mute_unbound")
                : Component.translatable("coopkit.voice.settings.mute_bound", MUTE.getTranslatedKeyMessage());
    }

    static Component hint() { return TALK.getTranslatedKeyMessage(); }

    static void renderIndicator(net.minecraft.client.gui.GuiGraphicsExtractor graphics, Minecraft c) {
        if (transmitting()) {
            graphics.centeredText(c.font, Component.translatable("coopkit.voice.native.talking"),
                    graphics.guiWidth() / 2, graphics.guiHeight() - 57, 0xFFFFB366);
        }
    }


    static Component status(Minecraft c) {
        String key = !canUse(c) ? "unavailable" : !enabled() ? "off"
                : selfMuted ? "self_muted"
                : captureError ? "mic_error" : playbackError ? "output_error"
                : transmitting() ? "talking" : "ready";
        return Component.translatable("coopkit.voice.native." + key.toLowerCase(Locale.ROOT));
    }

    private static void changeSubscription(boolean wanted) {
        if (subscribed == wanted) return;
        if (ClientPlayNetworking.canSend(LanVoicePackets.Subscribe.TYPE))
            ClientPlayNetworking.send(new LanVoicePackets.Subscribe(wanted));
        subscribed = wanted;
    }

    private static boolean talkHeld(Minecraft c) {
        return subscribed && canUse(c) && c.player.isAlive() && !c.player.isSpectator()
                && !selfMuted && !LanVoiceAudio.isMicTesting() && c.gui.screen() == null && c.isWindowActive()
                && (sessionMode == Mode.OPEN || sessionMode == Mode.PTT && TALK.isDown());
    }

    private static void tick(Minecraft c) {
        while (TALK.consumeClick()) { /* Held state, never a toggle. */ }
        while (MUTE.consumeClick()) if (enabled()) setSelfMuted(!selfMuted);
        if (lastLevel != c.level) {
            lastLevel = c.level;
            stopAudio();
        }
        changeSubscription(enabled() && canUse(c));
        if (!talkHeld(c)) {
            stopCapture();
            if (!TALK.isDown()) needsRelease = false;
            else needsRelease = true;
            return;
        }
        if (capture != null || (sessionMode == Mode.PTT ? needsRelease : captureError)) return;
        captureError = false;
        needsRelease = true;
        var started = new LanVoiceAudio.Capture();
        capture = started;
        started.start(frame -> {
            if (QUEUED_SENDS.incrementAndGet() > 3) {
                QUEUED_SENDS.decrementAndGet();
                return;
            }
            long created = System.nanoTime();
            c.execute(() -> {
                try {
                    if (capture == started && System.nanoTime() - created < MAX_SEND_AGE && talkHeld(c))
                        ClientPlayNetworking.send(new LanVoicePackets.Up(frame));
                } finally { QUEUED_SENDS.decrementAndGet(); }
            });
        }, () -> c.execute(() -> {
            if (capture != started) return;
            capture = null;
            captureError = true;
            if (c.player != null) c.gui.hud.setOverlayMessage(
                    Component.translatable("coopkit.voice.native.mic_error"), true);
        }));
    }

    private static void stopCapture() {
        var old = capture;
        capture = null;
        if (old != null) old.stop();
    }

    private static void stopAudio() {
        stopCapture();
        playback.close();
        playback = new LanVoiceAudio.Playback();
        captureError = false;
        playbackError = false;
        needsRelease = true;
    }
}
