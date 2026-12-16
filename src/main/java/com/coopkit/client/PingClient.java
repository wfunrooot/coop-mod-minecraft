package com.coopkit.client;

import com.coopkit.net.PingPayloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class PingClient {
    record Ping(UUID sender, String name, BlockPos position, Identifier dimension,
                PingPayloads.Kind kind, long expiresAt) {}

    private static final int MAX_ACTIVE = 32;
    private static final List<Ping> ACTIVE = new ArrayList<>();
    private static long nextSend;
    private static boolean sent;

    private PingClient() {}

    static void register() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(PingClient::reset));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(PingClient::reset));
        ClientPlayNetworking.registerGlobalReceiver(PingPayloads.Marker.TYPE, (packet, context) -> {
            var client = context.client();
            if (client.level == null || !packet.dimension().equals(client.level.dimension().identifier())) return;
            prune(packet.dimension());
            ACTIVE.removeIf(p -> p.sender().equals(packet.sender()));
            if (ACTIVE.size() >= MAX_ACTIVE) ACTIVE.removeFirst();
            ACTIVE.add(new Ping(packet.sender(), packet.name(), packet.position(), packet.dimension(), packet.kind(),
                    System.nanoTime() + PingPayloads.LIFETIME));
        });
    }

    private static void reset() {
        ACTIVE.clear();
        sent = false;
    }

    static List<Ping> active(Identifier dimension) {
        if (ACTIVE.isEmpty()) return List.of();
        prune(dimension);
        return List.copyOf(ACTIVE);
    }

    private static void prune(Identifier dimension) {
        long now = System.nanoTime();
        ACTIVE.removeIf(p -> now - p.expiresAt() >= 0 || !p.dimension().equals(dimension));
    }

    static boolean send(BlockPos pos, PingPayloads.Kind kind) {
        var client = Minecraft.getInstance();
        long now = System.nanoTime();
        if (client.player == null || client.level == null || (sent && now - nextSend < 0)
                || !PingPayloads.inRange(client.player.blockPosition(), pos)
                || client.level.isOutsideBuildHeight(pos)
                || !client.level.getWorldBorder().isWithinBounds(pos.getX() + 0.5, pos.getZ() + 0.5)
                || !ClientPlayNetworking.canSend(PingPayloads.Request.TYPE.id())) return false;
        ClientPlayNetworking.send(new PingPayloads.Request(client.level.dimension().identifier(), pos, kind));
        nextSend = now + PingPayloads.COOLDOWN;
        sent = true;
        return true;
    }
}
