package com.coopkit.client;

import com.coopkit.waypoints.Waypoint;
import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

record MapWaypointStyle(int size, int opacity, boolean minimap) {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("coopkit-map-waypoints.properties");
    private static final Properties SAVED = new Properties();
    private static final Map<Integer, MapWaypointStyle> CURRENT = new HashMap<>();
    private static String scope;
    private static boolean loaded;

    static void enterWorld(Minecraft mc) {
        CURRENT.clear();
        if (mc.getSingleplayerServer() != null) {
            scope = "local:" + mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        } else {
            var server = mc.getCurrentServer();
            scope = server == null ? null : "server:" + server.ip;
        }
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(FILE)) return;
        try (var reader = Files.newBufferedReader(FILE)) {
            SAVED.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            LogUtils.getLogger().warn("Could not read CoopKit map waypoint settings", e);
        }
    }

    static MapWaypointStyle defaults(Waypoint waypoint) {
        return new MapWaypointStyle(waypoint.size(), waypoint.opacity(), true);
    }

    static MapWaypointStyle get(Waypoint waypoint) {
        return CURRENT.computeIfAbsent(waypoint.id(), id -> {
            String saved = scope == null ? "" : SAVED.getProperty(scope + "/" + id, "");
            String[] parts = saved.split(",", 3);
            if (parts.length == 3) {
                try {
                    return new MapWaypointStyle(Math.clamp(Integer.parseInt(parts[0]), 25, 300),
                            Math.clamp(Integer.parseInt(parts[1]), 10, 100), Boolean.parseBoolean(parts[2]));
                } catch (NumberFormatException ignored) {
                }
            }
            return defaults(waypoint);
        });
    }

    static void set(Waypoint waypoint, MapWaypointStyle style) {
        CURRENT.put(waypoint.id(), style);
        if (scope == null) return;
        String key = scope + "/" + waypoint.id();
        if (style.equals(defaults(waypoint))) SAVED.remove(key);
        else SAVED.setProperty(key, style.size + "," + style.opacity + "," + style.minimap);
        try {
            Files.createDirectories(FILE.getParent());
            try (var writer = Files.newBufferedWriter(FILE)) {
                SAVED.store(writer, "CoopKit: personal map waypoint appearance");
            }
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not save CoopKit map waypoint settings", e);
        }
    }

    int radius(boolean fullscreen) {
        return Math.max(1, Math.round((fullscreen ? 4 : 3) * size / 100F));
    }

    int alpha() { return Math.round(opacity * 255F / 100F); }
}
