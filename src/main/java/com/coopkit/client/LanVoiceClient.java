package com.coopkit.client;

import com.coopkit.voice.LanVoicePackets;
import com.coopkit.voice.LanVoicePolicy;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;

import java.util.HashMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

final class LanVoiceClient {
    private static final KeyMapping TALK = new KeyMapping("key.coopkit.voice_talk", InputConstants.KEY_V, Keys.CATEGORY);
    private static final AtomicInteger QUEUED_SENDS = new AtomicInteger();
    private static final long MAX_SEND_AGE = 100_000_000L;
    enum Mode { OFF, OPEN, PTT }
    private static Mode sessionMode = Mode.OFF;
    private static boolean sessionListening;
    private static boolean sessionBackgroundOpen;
    private static final long SPEAK_HOLD_NS = 350_000_000L;
    private static final HashMap<UUID, Long> remoteSpeech = new HashMap<>();
    private static long ownSpeechUntil;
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
            if (voiced(packet.audio())) {
                long now = System.nanoTime();
                remoteSpeech.values().removeIf(until -> until - now <= 0);
                if (remoteSpeech.size() < 64 || remoteSpeech.containsKey(packet.speaker()))
                    remoteSpeech.put(packet.speaker(), now + SPEAK_HOLD_NS);
            }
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
                sessionBackgroundOpen = false;
                selfMuted = false;
                stopLocalMicTest();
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
            sessionBackgroundOpen = false;
            stopLocalMicTest();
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
    static boolean backgroundOpen() { return sessionBackgroundOpen; }
    static void setBackgroundOpen(boolean allowed) {
        sessionBackgroundOpen = allowed && enabled() && canUse(Minecraft.getInstance());
        if (!sessionBackgroundOpen && !Minecraft.getInstance().isWindowActive()) stopCapture();
    }

    static boolean ownSpeaking() {
        return transmitting() && ownSpeechUntil - System.nanoTime() > 0;
    }

    static Set<UUID> speakers() {
        if (!enabled()) return Set.of();
        long now = System.nanoTime();
        remoteSpeech.values().removeIf(until -> until - now <= 0);
        return Set.copyOf(remoteSpeech.keySet());
    }

    private static boolean voiced(byte[] frame) {
        if (frame.length != LanVoicePolicy.FRAME_BYTES) return false;
        long energy = 0;
        for (byte sample : frame) {
            int pcm = LanVoicePolicy.decode(sample);
            energy += pcm * pcm;
        }
        // -38 dBFS RMS, smoothing supplied by the hold timer, never a transmit gate.
        return energy >= frame.length * 420L * 420L;
    }

    static boolean selfMuted() { return selfMuted; }
    static void setSelfMuted(boolean muted) {
        if (selfMuted != muted) stopLocalMicTest();
        selfMuted = muted;
        stopCapture();
        needsRelease = true;
        if (!muted) captureError = false;
    }
    static boolean transmitting() {
        return capture != null && capture.recording() && talkHeld(Minecraft.getInstance());
    }
    static void devicesChanged() {
        stopLocalMicTest();
        stopAudio();
    }

    /** Preview is local only. Clear live capture ownership before opening the test line. */
    static boolean startLocalMicTest() {
        var c = Minecraft.getInstance();
        if (!canTest(c)) return false;
        stopCapture();
        needsRelease = true;
        LanVoiceAudio.startLoopback();
        return true;
    }

    static void stopLocalMicTest() { LanVoiceAudio.stopMicTest(); }

    private static boolean canTest(Minecraft c) {
        return !externalInstalled() && c.player != null && c.level != null && c.getConnection() != null
                && c.isWindowActive() && c.gui.screen() != null;
    }

    static Component muteHint() {
        return MUTE.isUnbound() ? Component.translatable("coopkit.voice.settings.mute_unbound")
                : Component.translatable("coopkit.voice.settings.mute_bound", MUTE.getTranslatedKeyMessage());
    }

    static Component hint() { return TALK.getTranslatedKeyMessage(); }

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
        if (!subscribed || !canUse(c) || lastLevel != c.level || !c.player.isAlive()
                || c.player.isSpectator() || selfMuted || LanVoiceAudio.isMicTesting()) return false;
        var screen = c.gui.screen();
        boolean focused = c.isWindowActive();
        boolean focusedGameplay = focused && screen == null;
        return switch (sessionMode) {
            case OFF -> false;
            case PTT -> focusedGameplay && TALK.isDown();
            case OPEN -> (focused && (screen == null || screen instanceof ChatScreen))
                    || (sessionBackgroundOpen && !focused && (screen == null || screen instanceof PauseScreen));
        };
    }

    private static void tick(Minecraft c) {
        while (TALK.consumeClick()) { /* Held state, never a toggle. */ }
        while (MUTE.consumeClick()) if (enabled()) setSelfMuted(!selfMuted);
        if (LanVoiceAudio.isMicTesting() && !canTest(c)) stopLocalMicTest();
        if (lastLevel != c.level) {
            stopLocalMicTest();
            lastLevel = c.level;
            stopAudio();
        }
        changeSubscription(enabled() && canUse(c));
        if (!talkHeld(c)) {
            stopCapture();
            // Observe a release in focused gameplay, never while chat owns the key.
            needsRelease = c.gui.screen() != null || !c.isWindowActive() || TALK.isDown();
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
                    if (capture == started && System.nanoTime() - created < MAX_SEND_AGE && talkHeld(c)) {
                        ClientPlayNetworking.send(new LanVoicePackets.Up(frame));
                        if (voiced(frame)) ownSpeechUntil = System.nanoTime() + SPEAK_HOLD_NS;
                    }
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
        ownSpeechUntil = System.nanoTime();
        if (old != null) old.stop();
    }

    private static void stopAudio() {
        stopCapture();
        remoteSpeech.clear();
        playback.close();
        playback = new LanVoiceAudio.Playback();
        captureError = false;
        playbackError = false;
        needsRelease = true;
    }
}
