package com.coopkit.client;

import com.coopkit.map.SharedMapChunk;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Client-only cave colors from chunks already delivered by the server. */
final class CaveMap {
    private static final int RADIUS = 15;
    private static final List<ChunkPos> OFFSETS = offsets();
    private static final Long2ObjectOpenHashMap<SharedMapChunk> TILES = new Long2ObjectOpenHashMap<>();
    private static ClientLevel level;
    private static boolean active;
    private static int height, centerX, centerZ, cursor, cooldown;
    private static long revision;

    private CaveMap() {}

    static void tick(Minecraft mc) {
        if (!MapOptions.followHeight || mc.player == null || mc.level == null) {
            if (level != null) clear();
            return;
        }
        if (level != mc.level) {
            clear();
            level = mc.level;
        }
        BlockPos feet = mc.player.blockPosition();
        boolean covered = isCovered(level, feet);
        if (!covered) {
            if (active) {
                TILES.clear();
                revision++;
            }
            active = false;
            return;
        }
        int nextHeight = Math.floorDiv(feet.getY(), 2) * 2;
        ChunkPos center = mc.player.chunkPosition();
        if (!active || height != nextHeight) {
            TILES.clear();
            height = nextHeight;
            cursor = cooldown = 0;
            revision++;
        }
        if (!active || centerX != center.x() || centerZ != center.z()) {
            centerX = center.x();
            centerZ = center.z();
            cursor = cooldown = 0;
            if (TILES.values().removeIf(t -> Math.abs(t.x() - centerX) > RADIUS || Math.abs(t.z() - centerZ) > RADIUS)) {
                revision++;
            }
        }
        active = true;
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        int sampled = 0;
        int checked = 0;
        while (cursor < OFFSETS.size() && sampled < 5 && checked++ < 72) {
            ChunkPos offset = OFFSETS.get(cursor++);
            int x = centerX + offset.x();
            int z = centerZ + offset.z();
            LevelChunk chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
            if (chunk == null) {
                if (TILES.remove(SharedMapChunk.key(x, z)) != null) revision++;
                continue;
            }
            SharedMapChunk tile = sample(level, chunk, height);
            if (!tile.samePixels(TILES.get(tile.key()))) {
                TILES.put(tile.key(), tile);
                revision++;
            }
            sampled++;
        }
        if (cursor >= OFFSETS.size()) {
            cursor = 0;
            cooldown = 40;
        }
    }

    private static boolean isCovered(ClientLevel level, BlockPos feet) {
        if (!hasRoof(level, feet.getX(), feet.getY(), feet.getZ())) return false;
        int covered = 0;
        for (int i = 0; i < 4; i++) {
            int dx = i < 2 ? (i == 0 ? -3 : 3) : 0;
            int dz = i >= 2 ? (i == 2 ? -3 : 3) : 0;
            if (hasRoof(level, feet.getX() + dx, feet.getY(), feet.getZ() + dz) && ++covered >= 2) return true;
        }
        return false;
    }

    private static boolean hasRoof(ClientLevel level, int x, int feetY, int z) {
        LevelChunk chunk = level.getChunkSource().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
        if (chunk == null) return false;
        int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
        if (top < feetY + 3) return false;
        var pos = new BlockPos.MutableBlockPos();
        // The surface height rejects open air. Two consecutive solid blocks reject thin foliage
        // and bridges, and testing neighboring columns keeps cave mouths stable.
        int run = 0;
        for (int y = feetY + 2; y <= Math.min(top, feetY + 24); y++) {
            var state = chunk.getBlockState(pos.set(x, y, z));
            run = state.isSolid() && !(state.getBlock() instanceof LeavesBlock) ? run + 1 : 0;
            if (run >= 2) return true;
        }
        if (top <= feetY + 24) return false;
        run = 0;
        for (int y = top; y >= top - 8; y--) {
            var state = chunk.getBlockState(pos.set(x, y, z));
            run = state.isSolid() && !(state.getBlock() instanceof LeavesBlock) ? run + 1 : 0;
            if (run >= 2) return true;
        }
        return false;
    }

    private static SharedMapChunk sample(ClientLevel level, LevelChunk chunk, int feetY) {
        byte[] colors = new byte[SharedMapChunk.COLOR_COUNT];
        var pos = new BlockPos.MutableBlockPos();
        int min = level.getMinY();
        int max = (level.getMaxY() + 1) - 3;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int wx = chunk.getPos().getMinBlockX() + x;
                int wz = chunk.getPos().getMinBlockZ() + z;
                int floor = findFloor(chunk, pos, wx, wz, feetY, min, max);
                boolean wall = floor == Integer.MIN_VALUE;
                int y = wall ? Math.max(min, Math.min(max, feetY)) : floor;
                pos.set(wx, y, wz);
                var state = chunk.getBlockState(pos);
                var color = state.getMapColor(level, pos);
                if (!wall && !chunk.getFluidState(pos.setY(y + 1)).isEmpty()) {
                    color = chunk.getBlockState(pos).getMapColor(level, pos);
                }
                colors[z * 16 + x] = color.getPackedId(wall ? MapColor.Brightness.LOWEST : MapColor.Brightness.NORMAL);
            }
        }
        return new SharedMapChunk(chunk.getPos().x(), chunk.getPos().z(), colors);
    }

    private static int findFloor(LevelChunk chunk, BlockPos.MutableBlockPos pos, int x, int z,
                                 int feetY, int minY, int maxY) {
        int preferred = feetY - 1;
        for (int distance = 0; distance <= 8; distance++) {
            int lower = preferred - distance;
            if (lower >= minY && lower <= maxY && walkable(chunk, pos, x, lower, z)) return lower;
            int upper = preferred + distance;
            if (distance > 0 && distance <= 3 && upper >= minY && upper <= maxY && walkable(chunk, pos, x, upper, z)) {
                return upper;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean walkable(LevelChunk chunk, BlockPos.MutableBlockPos pos, int x, int y, int z) {
        return chunk.getBlockState(pos.set(x, y, z)).isSolid()
                && !chunk.getBlockState(pos.setY(y + 1)).isSolid()
                && !chunk.getBlockState(pos.setY(y + 2)).isSolid();
    }

    private static List<ChunkPos> offsets() {
        List<ChunkPos> result = new ArrayList<>();
        for (int z = -RADIUS; z <= RADIUS; z++) {
            for (int x = -RADIUS; x <= RADIUS; x++) result.add(new ChunkPos(x, z));
        }
        result.sort(Comparator.comparingInt(pos -> pos.x() * pos.x() + pos.z() * pos.z()));
        return List.copyOf(result);
    }

    static boolean active() { return MapOptions.followHeight && active; }
    static long revision() { return revision; }
    static SharedMapChunk chunk(int x, int z) { return TILES.get(SharedMapChunk.key(x, z)); }

    static void clear() {
        TILES.clear();
        active = false;
        level = null;
        revision++;
    }
}
