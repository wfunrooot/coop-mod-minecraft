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
    private static boolean enabled;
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

    static boolean enabled() { return enabled; }
    static void toggle(Minecraft c) {
        enabled = !enabled;
        needsRelease = true;
        if (!enabled) stopAudio();
        changeSubscription(enabled && canUse(c));
    }

    static Component hint() { return TALK.getTranslatedKeyMessage(); }

    static void renderIndicator(net.minecraft.client.gui.GuiGraphicsExtractor graphics, Minecraft c) {
        if (capture != null && capture.recording() && talkHeld(c)) {
            graphics.centeredText(c.font, Component.translatable("coopkit.voice.native.talking"),
                    graphics.guiWidth() / 2, graphics.guiHeight() - 57, 0xFFFFB366);
        }
    }


    static Component status(Minecraft c) {
        String key = !enabled ? "off" : !canUse(c) ? "unavailable"
                : captureError ? "mic_error" : playbackError ? "output_error"
                : capture != null && capture.recording() ? "talking" : "ready";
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
                && c.gui.screen() == null && c.isWindowActive() && TALK.isDown();
    }

    private static void tick(Minecraft c) {
        while (TALK.consumeClick()) { /* Held state, never a toggle. */ }
        if (lastLevel != c.level) {
            lastLevel = c.level;
            stopAudio();
        }
        changeSubscription(enabled && canUse(c));
        if (!talkHeld(c)) {
            stopCapture();
            if (!TALK.isDown()) needsRelease = false;
            else needsRelease = true;
            return;
        }
        if (capture != null || needsRelease) return;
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
