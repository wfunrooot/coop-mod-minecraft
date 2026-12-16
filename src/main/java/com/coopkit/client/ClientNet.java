package com.coopkit.client;

import com.coopkit.cheats.Cheat;
import com.coopkit.map.SharedMapChunk;
import com.coopkit.net.Net;
import com.coopkit.waypoints.Waypoint;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import com.coopkit.net.CoopPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class ClientNet {
    private ClientNet() {}

    private interface Receiver {
        void receive(Minecraft client, ClientPacketListener handler, FriendlyByteBuf buf);
    }

    private static void receive(Identifier channel, Receiver receiver) {
        ClientPlayNetworking.registerGlobalReceiver(new CoopPayload.Type<CoopPayload>(channel), (packet, context) -> {
            FriendlyByteBuf buf = packet.read();
            try {
                receiver.receive(context.client(), context.client().getConnection(), buf);
            } finally {
                buf.release();
            }
        });
    }

    private static void send(Identifier channel, FriendlyByteBuf buf) {
        CoopPayload packet = CoopPayload.take(channel, buf);
        if (ClientPlayNetworking.canSend(channel)) ClientPlayNetworking.send(packet);
    }

    public static void register() {
        receive(Net.CHEAT_STATE, (client, handler, buf) -> {
            int mask = buf.readVarInt();
            boolean allowed = buf.readBoolean();
            boolean host = buf.readBoolean();
            boolean teleportAllowed = buf.readBoolean();
            client.execute(() -> {
                ClientState.cheatMask = mask;
                ClientState.cheatsAllowed = allowed;
                ClientState.isHost = host;
                ClientState.teleportAllowed = teleportAllowed;
            });
        });
        receive(Net.WAYPOINTS, (client, handler, buf) -> {
            int n = buf.readVarInt();
            List<Waypoint> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(Waypoint.read(buf));
            List<Waypoint> copy = List.copyOf(list);
            client.execute(() -> ClientState.waypoints = copy);
        });
        receive(Net.PERMISSIONS, (client, handler, buf) -> {
            int n = buf.readVarInt();
            Set<UUID> set = new HashSet<>();
            for (int i = 0; i < n; i++) set.add(buf.readUUID());
            Set<UUID> copy = Set.copyOf(set);
                        int count = buf.readVarInt();
            Set<UUID> teleports = new HashSet<>();
            for (int i = 0; i < count; i++) teleports.add(buf.readUUID());
            Set<UUID> teleportCopy = Set.copyOf(teleports);
            client.execute(() -> {
                ClientState.allowedPlayers = copy;
                ClientState.teleportPlayers = teleportCopy;
            });
        });
        receive(Net.POSITIONS, (client, handler, buf) -> {
            int n = buf.readVarInt();
            List<ClientState.PlayerPos> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(new ClientState.PlayerPos(buf.readUUID(), buf.readIdentifier(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble()));
            }
            List<ClientState.PlayerPos> copy = List.copyOf(list);
            client.execute(() -> ClientState.positions = copy);
        });
        registerMapReceiver(Net.MAP_CHUNKS, false);
        registerMapReceiver(Net.MAP_CHUNKS_DETAIL, true);
    }

    private static void registerMapReceiver(net.minecraft.resources.Identifier channel, boolean modern) {
        receive(channel, (client, handler, buf) -> {
            var dimension = buf.readIdentifier();
            boolean reset = buf.readBoolean();
            int count = buf.readVarInt();
            if (count < 0 || count > 512 || count > buf.readableBytes() / 72) return;
            List<SharedMapChunk> chunks = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                if (buf.readableBytes() < (modern ? 73 : 72)) return;
                try {
                    chunks.add(SharedMapChunk.read(buf, modern));
                } catch (IndexOutOfBoundsException ignored) {
                    return;
                }
            }
            if (buf.isReadable()) return;
            client.execute(() -> {
                if (client.getConnection() == handler) ClientMapState.apply(dimension, reset, chunks);
            });
        });
    }

    public static void requestWaypoints() {
        send(Net.REQUEST_WAYPOINTS, CoopPayload.buffer());
    }

    public static void requestMap() {
        if (ClientPlayNetworking.canSend(Net.REQUEST_MAP_DETAIL)) {
            send(Net.REQUEST_MAP_DETAIL, CoopPayload.buffer());
        } else if (ClientPlayNetworking.canSend(Net.REQUEST_MAP)) {
            send(Net.REQUEST_MAP, CoopPayload.buffer());
        }
    }

    public static void toggleCheat(Cheat c) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(c.ordinal());
        send(Net.TOGGLE_CHEAT, buf);
    }

    public static void addWaypoint(String name, int color, int size, int opacity, boolean publicMarker) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeUtf(name, 64);
        buf.writeInt(color);
        buf.writeVarInt(size);
        buf.writeVarInt(opacity);
        buf.writeBoolean(publicMarker);
        send(Net.ADD_WAYPOINT, buf);
    }

    public static void shareWaypoint(int id, UUID recipient) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(id);
        buf.writeUUID(recipient);
        send(Net.SHARE_WAYPOINT, buf);
    }

    public static void removeWaypoint(int id) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(id);
        buf.writeVarInt(Net.ACTION_REMOVE);
        send(Net.WAYPOINT_ACTION, buf);
    }

    /** mode: 0 — себя, 1 — игрока target, 2 — всех. */
    public static void teleport(int waypointId, int mode, UUID target) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(waypointId);
        buf.writeVarInt(mode);
        buf.writeBoolean(target != null);
        if (target != null) buf.writeUUID(target);
        send(Net.TELEPORT, buf);
    }

    public static void setPermission(UUID target, boolean allow, boolean teleport) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeUUID(target);
        buf.writeBoolean(allow);
        buf.writeBoolean(teleport);
        send(Net.SET_PERMISSION, buf);
    }

    public static void setWeather(int type) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(type);
        send(Net.SET_WEATHER, buf);
    }

    public static void setTime(int time) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(time);
        send(Net.SET_TIME, buf);
    }
}
