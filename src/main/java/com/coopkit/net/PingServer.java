package com.coopkit.net;

import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.concurrent.ConcurrentHashMap;

/** Pings never change waypoint ownership, trigger teleportation or enter a world save. */
public final class PingServer {
    private static final ConcurrentHashMap<ServerGamePacketListenerImpl, Long> LAST = new ConcurrentHashMap<>();

    private PingServer() {}

    public static void register() {
        PingPayloads.register();
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> LAST.remove(handler));
        // Typed Fabric handler runs on the authoritative server thread.
        ServerPlayNetworking.registerGlobalReceiver(PingPayloads.Request.TYPE, (packet, context) -> {
            var player = context.player();
            var level = player.level();
            var dimension = level.dimension().identifier();
            var pos = packet.position();
            long now = System.nanoTime();
            Long previous = LAST.get(player.connection);
            if (previous != null && now - previous < PingPayloads.COOLDOWN) return;
            LAST.put(player.connection, now);
            if (!dimension.equals(packet.dimension()) || level.isOutsideBuildHeight(pos)
                    || !level.getWorldBorder().isWithinBounds(pos.getX() + 0.5, pos.getZ() + 0.5)
                    || !PingPayloads.inRange(player.blockPosition(), pos)) return;
            var marker = new PingPayloads.Marker(player.getUUID(), player.getGameProfile().name(),
                    dimension, pos, packet.kind());
            for (var recipient : context.server().getPlayerList().getPlayers()) {
                if (recipient.level() == level && ServerPlayNetworking.canSend(recipient, PingPayloads.Marker.TYPE.id())) {
                    ServerPlayNetworking.send(recipient, marker);
                }
            }
        });
    }
}
