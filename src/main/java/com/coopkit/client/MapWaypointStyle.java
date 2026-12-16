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

record MapWaypointStyle(int size, int opacity, boolean minimap, Icon icon) {
    enum Icon {
        SQUARE, DIAMOND, CIRCLE, FLAG, HOME;

        Icon next() { return values()[(ordinal() + 1) % values().length]; }

        String translationKey() { return "coopkit.map.icon." + name().toLowerCase(java.util.Locale.ROOT); }

        static Icon fromStored(String name) {
            try { return valueOf(name); }
            catch (IllegalArgumentException ignored) { return SQUARE; }
        }
    }

    private static String playerScope() {
        var player = Minecraft.getInstance().player;
        return scope == null || player == null ? null : "profile:" + player.getUUID() + "/" + scope;
    }
    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("coopkit-map-waypoints.properties");
    }
    private static final Properties SAVED = new Properties();
    private static final Map<Integer, MapWaypointStyle> CURRENT = new HashMap<>();
    private static String scope;
    private static String cachedPlayerScope;
    private static boolean loaded;

    static void enterWorld(Minecraft mc) {
        CURRENT.clear();
        cachedPlayerScope = null;
        if (mc.getSingleplayerServer() != null) {
            scope = "local:" + mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        } else {
            var server = mc.getCurrentServer();
            scope = server == null ? null : "server:" + server.ip;
        }
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(file())) return;
        try (var reader = Files.newBufferedReader(file())) {
            SAVED.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            LogUtils.getLogger().warn("Could not read CoopKit map waypoint settings", e);
        }
    }

    static MapWaypointStyle defaults(Waypoint waypoint) {
        return new MapWaypointStyle(waypoint.size(), waypoint.opacity(), true, Icon.SQUARE);
    }

    static MapWaypointStyle get(Waypoint waypoint) {
        String playerKey = playerScope();
        if (!java.util.Objects.equals(cachedPlayerScope, playerKey)) {
            CURRENT.clear();
            cachedPlayerScope = playerKey;
        }
        return CURRENT.computeIfAbsent(waypoint.id(), id -> {
            String legacy = scope == null ? "" : SAVED.getProperty(scope + "/" + id, "");
            String saved = playerKey == null ? legacy : SAVED.getProperty(playerKey + "/" + id, legacy);
            return parse(saved, defaults(waypoint));
        });
    }

    static MapWaypointStyle parse(String saved, MapWaypointStyle defaults) {
        String[] parts = saved.split(",", 4);
        if (parts.length >= 3) {
            try {
                return new MapWaypointStyle(Math.clamp(Integer.parseInt(parts[0]), 25, 300),
                        Math.clamp(Integer.parseInt(parts[1]), 10, 100), Boolean.parseBoolean(parts[2]),
                        parts.length == 4 ? Icon.fromStored(parts[3]) : Icon.SQUARE);
            } catch (NumberFormatException ignored) {}
        }
        return defaults;
    }

    static void set(Waypoint waypoint, MapWaypointStyle style) {
        String playerKey = playerScope();
        if (playerKey == null) return;
        CURRENT.put(waypoint.id(), style);
        // Keep explicit defaults to override an inherited old per-world appearance.
        String key = playerKey + "/" + waypoint.id();
        SAVED.setProperty(key, style.size + "," + style.opacity + "," + style.minimap + "," + style.icon.name());
        try {
            Files.createDirectories(file().getParent());
            try (var writer = Files.newBufferedWriter(file())) {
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
