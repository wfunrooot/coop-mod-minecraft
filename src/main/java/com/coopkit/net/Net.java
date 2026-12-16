package com.coopkit.net;

import com.coopkit.CoopKit;
import com.coopkit.cheats.Cheat;
import com.coopkit.cheats.CheatManager;
import com.coopkit.map.SharedMapChunk;
import com.coopkit.map.SharedMapManager;
import com.coopkit.waypoints.Waypoint;
import com.coopkit.waypoints.WaypointManager;
import com.coopkit.world.WorldControl;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Пакеты между клиентом и сервером (Fabric Networking API). */
public final class Net {
    // клиент -> сервер
    public static final Identifier TOGGLE_CHEAT = id("toggle_cheat");
    public static final Identifier ADD_WAYPOINT = id("add_waypoint_v2");
    public static final Identifier WAYPOINT_ACTION = id("waypoint_action");
    public static final Identifier SHARE_WAYPOINT = id("share_waypoint");
    public static final Identifier TELEPORT = id("teleport");
    public static final Identifier SET_PERMISSION = id("set_permission");
    public static final Identifier SET_WEATHER = id("set_weather");
    public static final Identifier SET_TIME = id("set_time");
    public static final Identifier REQUEST_WAYPOINTS = id("request_waypoints");
    public static final Identifier REQUEST_MAP = id("request_map_v1");
    public static final Identifier REQUEST_MAP_DETAIL = id("request_map_v2");
    // сервер -> клиент
    public static final Identifier CHEAT_STATE = id("cheat_state");
    public static final Identifier WAYPOINTS = id("waypoints_v2");
    public static final Identifier PERMISSIONS = id("permissions");
    public static final Identifier POSITIONS = id("positions");
    public static final Identifier MAP_CHUNKS = id("map_chunks_v1");
    public static final Identifier MAP_CHUNKS_DETAIL = id("map_chunks_v2");

    public static final int ACTION_REMOVE = 0;

    private Net() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(CoopKit.MODID, path);
    }

    public static void registerServer() {
        for (Identifier channel : List.of(TOGGLE_CHEAT, ADD_WAYPOINT, WAYPOINT_ACTION, SHARE_WAYPOINT, TELEPORT,
                SET_PERMISSION, SET_WEATHER, SET_TIME, REQUEST_WAYPOINTS, REQUEST_MAP, REQUEST_MAP_DETAIL)) {
            CoopPayload.register(PayloadTypeRegistry.serverboundPlay(), channel, 512);
        }
        for (Identifier channel : List.of(CHEAT_STATE, WAYPOINTS, PERMISSIONS, POSITIONS, MAP_CHUNKS, MAP_CHUNKS_DETAIL)) {
            CoopPayload.register(PayloadTypeRegistry.clientboundPlay(), channel, 1048576);
        }
        receive(REQUEST_WAYPOINTS, (server, player, buf) -> {
            server.execute(() -> WaypointManager.sendWaypoints(player));
        });
        receive(REQUEST_MAP, (server, player, buf) -> {
            server.execute(() -> SharedMapManager.request(player, false));
        });
        receive(REQUEST_MAP_DETAIL, (server, player, buf) -> {
            server.execute(() -> SharedMapManager.request(player, true));
        });
        receive(TOGGLE_CHEAT, (server, player, buf) -> {
            int ordinal = buf.readVarInt();
            server.execute(() -> {
                Cheat[] all = Cheat.values();
                if (ordinal >= 0 && ordinal < all.length) CheatManager.toggle(player, all[ordinal]);
            });
        });
        receive(ADD_WAYPOINT, (server, player, buf) -> {
            String name = buf.readUtf(64);
            int color = buf.readInt();
            int size = buf.readVarInt();
            int opacity = buf.readVarInt();
            boolean publicMarker = buf.readBoolean();
            server.execute(() -> WaypointManager.add(player, name, color, size, opacity, publicMarker));
        });
        receive(WAYPOINT_ACTION, (server, player, buf) -> {
            int id = buf.readVarInt();
            int action = buf.readVarInt();
            server.execute(() -> {
                if (action == ACTION_REMOVE) WaypointManager.remove(player, id);
            });
        });
        receive(SHARE_WAYPOINT, (server, player, buf) -> {
            int id = buf.readVarInt();
            UUID recipient = buf.readUUID();
            server.execute(() -> WaypointManager.share(player, id, recipient));
        });
        receive(TELEPORT, (server, player, buf) -> {
            int waypointId = buf.readVarInt();
            int mode = buf.readVarInt();
            UUID target = buf.readBoolean() ? buf.readUUID() : null;
            server.execute(() -> WaypointManager.teleport(player, waypointId, mode, target));
        });
        receive(SET_PERMISSION, (server, player, buf) -> {
            UUID target = buf.readUUID();
            boolean allow = buf.readBoolean();
            boolean teleport = buf.readBoolean();
            server.execute(() -> CheatManager.setPermission(player, target, allow, teleport));
        });
        receive(SET_WEATHER, (server, player, buf) -> {
            int type = buf.readVarInt();
            server.execute(() -> WorldControl.setWeather(player, type));
        });
        receive(SET_TIME, (server, player, buf) -> {
            int time = buf.readVarInt();
            server.execute(() -> WorldControl.setTime(player, time));
        });
    }

    private interface Receiver {
        void receive(MinecraftServer server, ServerPlayer player, FriendlyByteBuf buf);
    }

    private static void receive(Identifier channel, Receiver receiver) {
        ServerPlayNetworking.registerGlobalReceiver(new CoopPayload.Type<CoopPayload>(channel), (packet, context) -> {
            FriendlyByteBuf buf = packet.read();
            try {
                receiver.receive(context.server(), context.player(), buf);
            } finally {
                buf.release();
            }
        });
    }

    private static void send(ServerPlayer player, Identifier channel, FriendlyByteBuf buf) {
        CoopPayload packet = CoopPayload.take(channel, buf);
        if (ServerPlayNetworking.canSend(player, channel)) ServerPlayNetworking.send(player, packet);
    }

    public static void sendCheatState(ServerPlayer p, int mask, boolean allowed, boolean host, boolean teleportAllowed) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(mask);
        buf.writeBoolean(allowed);
        buf.writeBoolean(host);
        buf.writeBoolean(teleportAllowed);
        send(p, CHEAT_STATE, buf);
    }

    public static void sendWaypoints(ServerPlayer p, List<Waypoint> list, Collection<UUID> online) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(list.size());
        for (Waypoint w : list) w.write(buf, online);
        send(p, WAYPOINTS, buf);
    }

    public static void sendPermissions(ServerPlayer p, Collection<UUID> allowed, Collection<UUID> teleports) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(allowed.size());
        for (UUID id : allowed) buf.writeUUID(id);
        buf.writeVarInt(teleports.size());
        for (UUID id : teleports) buf.writeUUID(id);
        send(p, PERMISSIONS, buf);
    }

    /** Позиции всех игроков — для аватарок на компасе (даже если игрок далеко). */
    public static void broadcastPositions(MinecraftServer server) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeVarInt(players.size());
        for (ServerPlayer p : players) {
            buf.writeUUID(p.getUUID());
            buf.writeIdentifier(p.level().dimension().identifier());
            buf.writeDouble(p.getX());
            buf.writeDouble(p.getY());
            buf.writeDouble(p.getZ());
        }
        CoopPayload packet = CoopPayload.take(POSITIONS, buf);
        for (ServerPlayer p : players) if (ServerPlayNetworking.canSend(p, POSITIONS)) ServerPlayNetworking.send(p, packet);
    }

    public static void sendMapChunks(ServerPlayer player, Identifier dimension,
                                     List<SharedMapChunk> chunks, boolean reset, boolean modern) {
        FriendlyByteBuf buf = CoopPayload.buffer();
        buf.writeIdentifier(dimension);
        buf.writeBoolean(reset);
        buf.writeVarInt(chunks.size());
        for (SharedMapChunk chunk : chunks) chunk.write(buf, modern);
        send(player, modern ? MAP_CHUNKS_DETAIL : MAP_CHUNKS, buf);
    }
}
