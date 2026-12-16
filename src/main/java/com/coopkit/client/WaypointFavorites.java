package com.coopkit.client;

import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/** Personal favorites, never sent to or received from the server. */
final class WaypointFavorites {
    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("coopkit-favorites.properties");
    }
    private static final Properties SAVED = new Properties();
    private static boolean loaded;

    private WaypointFavorites() {}

    private static String scope() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        var local = mc.getSingleplayerServer();
        var server = mc.getCurrentServer();
        String world = local != null
                ? "local:" + local.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()
                : server == null ? null : "server:" + server.ip;
        return world == null ? null : world + "|" + mc.player.getUUID();
    }

    static Set<Integer> parse(String value) {
        Set<Integer> ids = new HashSet<>();
        for (String part : value.split(",")) {
            if (part.isBlank()) continue;
            try {
                int id = Integer.parseInt(part.strip());
                if (id > 0) ids.add(id);
            } catch (NumberFormatException ignored) {}
        }
        return ids;
    }

    private static Set<Integer> read(String key) {
        if (!loaded) {
            loaded = true;
            if (Files.isRegularFile(file())) {
                try (var reader = Files.newBufferedReader(file())) {
                    SAVED.load(reader);
                } catch (IOException | IllegalArgumentException e) {
                    LogUtils.getLogger().warn("Could not read CoopKit favorites", e);
                }
            }
        }
        return parse(SAVED.getProperty(key, ""));
    }

    static Set<Integer> current() {
        String key = scope();
        return key == null ? Set.of() : read(key);
    }

    static void toggle(int id) {
        String key = scope();
        if (key == null) return;
        var set = read(key);
        if (!set.remove(id)) set.add(id);
        if (set.isEmpty()) SAVED.remove(key);
        else SAVED.setProperty(key, set.stream().sorted().map(String::valueOf).collect(Collectors.joining(",")));
        try {
            Files.createDirectories(file().getParent());
            try (var writer = Files.newBufferedWriter(file())) {
                SAVED.store(writer, "CoopKit: personal waypoint favorites");
            }
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not save CoopKit favorites", e);
        }
    }
}
