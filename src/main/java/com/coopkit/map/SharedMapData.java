package com.coopkit.map;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared explored-map storage: saves/&lt;world&gt;/data/coopkit_explored_map.dat. */
public final class SharedMapData extends SavedData {
    private static final String NAME = "coopkit_explored_map";
    private static final net.minecraft.world.level.saveddata.SavedDataType<SharedMapData> TYPE =
            com.coopkit.world.CoopSavedData.type("explored_map", SharedMapData::new, SharedMapData::load, d -> d.save(new CompoundTag()));
    private final Map<Identifier, Tiles> dimensions = new LinkedHashMap<>();

    private static final class Tiles {
        final List<SharedMapChunk> ordered = new ArrayList<>();
        final Long2IntOpenHashMap index = new Long2IntOpenHashMap();

        Tiles() {
            index.defaultReturnValue(-1);
        }

        void put(SharedMapChunk tile) {
            int at = index.putIfAbsent(tile.key(), ordered.size());
            if (at < 0) ordered.add(tile);
            else ordered.set(at, tile);
        }
    }

    public static SharedMapData get(MinecraftServer server) {
        return com.coopkit.world.CoopSavedData.get(server, TYPE, NAME, SharedMapData::load);
    }

    public List<SharedMapChunk> chunks(Identifier dimension) {
        Tiles tiles = dimensions.get(dimension);
        return tiles == null ? List.of() : tiles.ordered;
    }

    public SharedMapChunk getChunk(Identifier dimension, int chunkX, int chunkZ) {
        Tiles tiles = dimensions.get(dimension);
        int at = tiles == null ? -1 : tiles.index.get(SharedMapChunk.key(chunkX, chunkZ));
        return at < 0 ? null : tiles.ordered.get(at);
    }

    public void put(Identifier dimension, SharedMapChunk chunk) {
        dimensions.computeIfAbsent(dimension, ignored -> new Tiles()).put(chunk);
        setDirty();
    }

    public static SharedMapData load(CompoundTag root) {
        SharedMapData data = new SharedMapData();
        ListTag dimensions = root.getListOrEmpty("dimensions");
        for (int i = 0; i < dimensions.size(); i++) {
            CompoundTag dimensionTag = dimensions.getCompoundOrEmpty(i);
            Identifier id = Identifier.tryParse(dimensionTag.getStringOr("id", ""));
            if (id == null) continue;
            Tiles chunks = new Tiles();
            ListTag list = dimensionTag.getListOrEmpty("chunks");
            for (int j = 0; j < list.size(); j++) {
                CompoundTag chunkTag = list.getCompoundOrEmpty(j);
                int x = chunkTag.getIntOr("x", 0);
                int z = chunkTag.getIntOr("z", 0);
                byte[] pixels = chunkTag.getByteArray("pixels").orElseGet(() -> new byte[0]);
                SharedMapChunk chunk = pixels.length == SharedMapChunk.COLOR_COUNT
                        ? new SharedMapChunk(x, z, pixels)
                        : SharedMapChunk.fromLegacy(x, z, chunkTag.getIntArray("colors").orElseGet(() -> new int[0]));
                if (chunk != null) chunks.put(chunk);
            }
            data.dimensions.put(id, chunks);
        }
        return data;
    }

    public CompoundTag save(CompoundTag root) {
        ListTag dimensionsTag = new ListTag();
        for (Map.Entry<Identifier, Tiles> entry : dimensions.entrySet()) {
            CompoundTag dimensionTag = new CompoundTag();
            dimensionTag.putString("id", entry.getKey().toString());
            ListTag chunksTag = new ListTag();
            for (SharedMapChunk chunk : entry.getValue().ordered) {
                CompoundTag chunkTag = new CompoundTag();
                chunkTag.putInt("x", chunk.x());
                chunkTag.putInt("z", chunk.z());
                if (chunk.detailed()) chunkTag.putByteArray("pixels", chunk.pixels());
                else chunkTag.putIntArray("colors", chunk.preview());
                chunksTag.add(chunkTag);
            }
            dimensionTag.put("chunks", chunksTag);
            dimensionsTag.add(dimensionTag);
        }
        root.put("dimensions", dimensionsTag);
        return root;
    }
}
