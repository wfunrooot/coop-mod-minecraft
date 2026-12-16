package com.coopkit.map;

import com.coopkit.Config;
import com.coopkit.net.Net;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SharedMapManager {
    private static final int TILES_PER_PLAYER_PER_SCAN = 32;
    private static final int MAX_BATCH = 128;
    private static final Map<UUID, Subscription> SUBSCRIPTIONS = new HashMap<>();
    private static List<ChunkPos> scanOffsets;

    private static final class Subscription {
        final Identifier dimension;
        final boolean modern;
        int next;

        Subscription(Identifier dimension, boolean modern) {
            this.dimension = dimension;
            this.modern = modern;
        }
    }

    private SharedMapManager() {}

    public static void register() {
        List<ChunkPos> offsets = new ArrayList<>();
        int radius = Config.mapScanRadiusChunks;
        for (int z = -radius; z <= radius; z++) {
            for (int x = -radius; x <= radius; x++) offsets.add(new ChunkPos(x, z));
        }
        offsets.sort(Comparator.comparingInt(pos -> pos.x() * pos.x() + pos.z() * pos.z()));
        scanOffsets = List.copyOf(offsets);

        ServerTickEvents.END_SERVER_TICK.register(SharedMapManager::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                server.execute(() -> SUBSCRIPTIONS.remove(handler.getPlayer().getUUID())));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) ->
                SUBSCRIPTIONS.remove(player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SUBSCRIPTIONS.clear());
    }

    private static void tick(MinecraftServer server) {
        if (!Config.mapEnabled || server.getPlayerList().getPlayers().isEmpty()) return;
        SharedMapData data = SharedMapData.get(server);
        Map<Identifier, List<SharedMapChunk>> upgrades = new HashMap<>();
        if (server.getTickCount() % Config.mapScanIntervalTicks == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) scan(player, data, upgrades);
        }
        if (server.getTickCount() % 2 != 0 && upgrades.isEmpty()) return;

        int batch = Math.min(Config.mapSyncBatchSize, MAX_BATCH);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Subscription subscription = SUBSCRIPTIONS.get(player.getUUID());
            if (subscription == null || !subscription.dimension.equals(player.level().dimension().identifier())) continue;
            List<SharedMapChunk> tiles = data.chunks(subscription.dimension);
            int end = Math.min(subscription.next + batch, tiles.size());
            if (end > subscription.next) {
                send(player, subscription, tiles.subList(subscription.next, end), false);
                subscription.next = end;
            }
            if (!subscription.modern) continue;
            List<SharedMapChunk> changed = upgrades.getOrDefault(subscription.dimension, List.of());
            for (int start = 0; start < changed.size(); start += batch) {
                send(player, subscription, changed.subList(start, Math.min(start + batch, changed.size())), false);
            }
        }
    }

    private static void scan(ServerPlayer player, SharedMapData data,
                             Map<Identifier, List<SharedMapChunk>> upgrades) {
        ServerLevel level = player.level();
        Identifier dimension = level.dimension().identifier();
        ChunkPos center = player.chunkPosition();
        int sampled = 0;
        for (ChunkPos offset : scanOffsets) {
            int x = center.x() + offset.x();
            int z = center.z() + offset.z();
            SharedMapChunk old = data.getChunk(dimension, x, z);
            if (old != null ? old.detailed() : data.chunks(dimension).size() >= Config.mapMaxStoredChunks) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
            if (chunk == null) continue;
            SharedMapChunk tile = sample(level, chunk);
            data.put(dimension, tile);
            if (old != null) upgrades.computeIfAbsent(dimension, ignored -> new ArrayList<>()).add(tile);
            if (++sampled == TILES_PER_PLAYER_PER_SCAN) break;
        }
    }

    static SharedMapChunk sample(ServerLevel level, LevelChunk chunk) {
        byte[] colors = new byte[SharedMapChunk.COLOR_COUNT];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        ChunkPos chunkPos = chunk.getPos();
        LevelChunk north = level.getChunkSource().getChunkNow(chunkPos.x(), chunkPos.z() - 1);
        int baseX = chunkPos.getMinBlockX();
        int baseZ = chunkPos.getMinBlockZ();
        for (int z = 0; z < SharedMapChunk.SIDE; z++) {
            for (int x = 0; x < SharedMapChunk.SIDE; x++) {
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                if (y < level.getMinY()) continue;
                pos.set(baseX + x, y, baseZ + z);
                MapColor color = chunk.getBlockState(pos).getMapColor(level, pos);
                // Plants with no map color should not hide the solid surface below them.
                for (int depth = 0; color == MapColor.NONE && depth < 8 && pos.getY() > level.getMinY(); depth++) {
                    pos.setY(pos.getY() - 1);
                    color = chunk.getBlockState(pos).getMapColor(level, pos);
                }
                int northY = y;
                if (z > 0) northY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z - 1);
                else if (north != null) northY = north.getHeight(Heightmap.Types.WORLD_SURFACE, x, SharedMapChunk.SIDE - 1);
                MapColor.Brightness shade = MapColor.Brightness.NORMAL;
                if (color != MapColor.WATER && y != northY) {
                    shade = y > northY ? MapColor.Brightness.HIGH : MapColor.Brightness.LOW;
                }
                colors[z * SharedMapChunk.SIDE + x] = color.getPackedId(shade);
            }
        }
        return new SharedMapChunk(chunkPos.x(), chunkPos.z(), colors);
    }

    public static void request(ServerPlayer player, boolean modern) {
        Identifier channel = modern ? Net.MAP_CHUNKS_DETAIL : Net.MAP_CHUNKS;
        if (!Config.mapEnabled || !ServerPlayNetworking.canSend(player, channel)) return;
        Identifier dimension = player.level().dimension().identifier();
        Subscription previous = SUBSCRIPTIONS.get(player.getUUID());
        if (previous != null && previous.dimension.equals(dimension)) return;

        Subscription subscription = new Subscription(dimension, modern);
        SUBSCRIPTIONS.put(player.getUUID(), subscription);
        SharedMapData data = SharedMapData.get(player.level().getServer());
        List<SharedMapChunk> nearby = new ArrayList<>();
        ChunkPos center = player.chunkPosition();
        for (int z = -2; z <= 2; z++) {
            for (int x = -2; x <= 2; x++) {
                SharedMapChunk tile = data.getChunk(dimension, center.x() + x, center.z() + z);
                if (tile != null) nearby.add(tile);
            }
        }
        send(player, subscription, nearby, true);
    }

    private static void send(ServerPlayer player, Subscription subscription, List<SharedMapChunk> tiles, boolean reset) {
        Net.sendMapChunks(player, subscription.dimension, tiles, reset, subscription.modern);
    }
}
