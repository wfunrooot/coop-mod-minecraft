package com.coopkit.world;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

public final class CoopSavedData {
    private CoopSavedData() {}

    public static <T extends SavedData> SavedDataType<T> type(String path, Supplier<T> factory,
            Function<CompoundTag, T> decode, Function<T, CompoundTag> encode) {
        return new SavedDataType<>(Identifier.fromNamespaceAndPath("coopkit", path), factory,
                CompoundTag.CODEC.xmap(decode, encode), DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    }

    public static <T extends SavedData> T get(MinecraftServer server, SavedDataType<T> type,
            String legacyName, Function<CompoundTag, T> decode) {
        var storage = server.overworld().getDataStorage();
        T data = storage.get(type);
        if (data != null) return data;

        Path root = server.getWorldPath(LevelResource.ROOT);
        Path directory = root.resolve("data");
        Path dimensionData = root.resolve("dimensions").resolve("minecraft").resolve("overworld").resolve("data");
        for (Path candidate : List.of(directory.resolve(legacyName + ".dat"),
                directory.resolve("minecraft").resolve(legacyName + ".dat"),
                dimensionData.resolve(legacyName + ".dat"),
                dimensionData.resolve("minecraft").resolve(legacyName + ".dat"))) {
            if (!Files.isRegularFile(candidate)) continue;
            try {
                var legacy = NbtIo.readCompressed(candidate, NbtAccounter.create(128L * 1024 * 1024));
                data = decode.apply(legacy.getCompound("data").orElseThrow());
                storage.set(type, data);
                return data;
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("Could not import CoopKit data from {}", candidate, e);
            }
        }
        return storage.computeIfAbsent(type);
    }
}
