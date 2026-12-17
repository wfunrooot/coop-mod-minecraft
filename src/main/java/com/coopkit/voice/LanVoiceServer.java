package com.coopkit.voice;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-thread proximity relay. Audio is neither persisted nor sent to non-subscribers. */
public final class LanVoiceServer {
    private static final int RADIUS_SQUARED = LanVoicePolicy.RADIUS_BLOCKS * LanVoicePolicy.RADIUS_BLOCKS;
    private static final double MAX_FRAMES_PER_SECOND = 55.0;
    private static final double MAX_BURST = 6.0;
    private static final Map<MinecraftServer, Map<UUID, Session>> SERVERS = new HashMap<>();

    private LanVoiceServer() {}

    private static final class Session {
        final ServerGamePacketListenerImpl connection;
        boolean enabled;
        double tokens = MAX_BURST;
        long last = System.nanoTime();

        Session(ServerGamePacketListenerImpl connection) { this.connection = connection; }
        boolean takeFrame() {
            long now = System.nanoTime();
            tokens = Math.min(MAX_BURST, tokens + Math.max(0L, now - last) * (MAX_FRAMES_PER_SECOND / 1_000_000_000.0));
            last = now;
            if (tokens < 1.0) return false;
            tokens -= 1.0;
            return true;
        }
    }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(LanVoicePackets.Subscribe.TYPE,
                (packet, context) -> subscribe(context.server(), context.player(), packet.enabled()));
        ServerPlayNetworking.registerGlobalReceiver(LanVoicePackets.Up.TYPE,
                (packet, context) -> relay(context.server(), context.player(), packet));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            var id = handler.getPlayer().getUUID();
            server.execute(() -> {
                var sessions = SERVERS.get(server);
                if (sessions == null) return;
                sessions.computeIfPresent(id, (ignored, s) -> s.connection == handler ? null : s);
                if (sessions.isEmpty()) SERVERS.remove(server);
            });
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(SERVERS::remove);
    }

    private static void subscribe(MinecraftServer server, ServerPlayer player, boolean enabled) {
        if (!enabled) {
            var current = session(server, player);
            if (current != null) current.enabled = false;
            return;
        }
        if (!ServerPlayNetworking.canSend(player, LanVoicePackets.Down.TYPE)) return;
        SERVERS.computeIfAbsent(server, ignored -> new HashMap<>())
                .compute(player.getUUID(), (id, prior) -> {
                    var current = prior != null && prior.connection == player.connection
                            ? prior : new Session(player.connection);
                    current.enabled = true;
                    return current;
                });
    }

    private static Session session(MinecraftServer server, ServerPlayer player) {
        var sessions = SERVERS.get(server);
        var s = sessions == null ? null : sessions.get(player.getUUID());
        return s != null && s.connection == player.connection ? s : null;
    }

    private static void relay(MinecraftServer server, ServerPlayer speaker, LanVoicePackets.Up audio) {
        var sender = session(server, speaker);
        if (!speaker.isAlive() || speaker.isSpectator() || sender == null || !sender.enabled || !sender.takeFrame()) return;
        LanVoicePackets.Down packet = null;
        for (var listener : server.getPlayerList().getPlayers()) {
            if (listener == speaker || !listener.isAlive() || listener.isSpectator()
                    || listener.level() != speaker.level() || listener.distanceToSqr(speaker) > RADIUS_SQUARED) continue;
            var receiver = session(server, listener);
            if (receiver == null || !receiver.enabled || !ServerPlayNetworking.canSend(listener, LanVoicePackets.Down.TYPE)) continue;
            if (packet == null) packet = new LanVoicePackets.Down(speaker.getUUID(), audio.audio());
            ServerPlayNetworking.send(listener, packet);
        }
    }
}
