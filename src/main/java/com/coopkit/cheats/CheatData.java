package com.coopkit.cheats;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Какие читы включены у каждого игрока. saves/<мир>/data/coopkit_cheats.dat */
public class CheatData extends SavedData {
    private static final String NAME = "coopkit_cheats";
    private static final net.minecraft.world.level.saveddata.SavedDataType<CheatData> TYPE =
            com.coopkit.world.CoopSavedData.type("cheats", CheatData::new, CheatData::load, d -> d.save(new CompoundTag()));
    private final Map<UUID, Integer> masks = new HashMap<>();

    public static CheatData get(MinecraftServer server) {
        return com.coopkit.world.CoopSavedData.get(server, TYPE, NAME, CheatData::load);
    }

    public int get(UUID id) {
        return masks.getOrDefault(id, 0);
    }

    public void set(UUID id, int mask) {
        if (mask == 0) masks.remove(id);
        else masks.put(id, mask);
        setDirty();
    }

    public static CheatData load(CompoundTag tag) {
        CheatData d = new CheatData();
        for (String key : tag.keySet()) {
            try {
                d.masks.put(UUID.fromString(key), tag.getIntOr(key, 0));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return d;
    }

    public CompoundTag save(CompoundTag tag) {
        masks.forEach((id, m) -> tag.putInt(id.toString(), m));
        return tag;
    }
}
