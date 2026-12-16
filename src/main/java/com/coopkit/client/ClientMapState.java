package com.coopkit.client;

import com.coopkit.map.SharedMapChunk;
import net.minecraft.resources.Identifier;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.List;

/** Client cache for the currently selected dimension of the server-owned shared map. */
public final class ClientMapState {
    private static Identifier dimension;
    private static final Long2ObjectOpenHashMap<SharedMapChunk> CHUNKS = new Long2ObjectOpenHashMap<>();
    private static long revision;

    private ClientMapState() {}

    public static void apply(Identifier incomingDimension, boolean reset, List<SharedMapChunk> chunks) {
        if (reset || !incomingDimension.equals(dimension)) {
            dimension = incomingDimension;
            CHUNKS.clear();
        }
        for (SharedMapChunk chunk : chunks) CHUNKS.put(chunk.key(), chunk);
        revision++;
    }

    public static Identifier dimension() {
        return dimension;
    }

    public static long revision() {
        return revision;
    }

    public static SharedMapChunk chunk(int x, int z) {
        return CHUNKS.get(SharedMapChunk.key(x, z));
    }

    public static int size() {
        return CHUNKS.size();
    }

    public static void clear() {
        dimension = null;
        CHUNKS.clear();
        revision++;
    }
}
