package com.coopkit.client;

import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

final class MapOptions {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("coopkit-map-client.properties");

    static boolean minimap = true;
    static boolean rotate = true;
    static boolean players = true;
    static boolean mobs = true;
    static boolean minimapPings = true;
    static boolean lastDeath = true;
    static boolean expand = true;
    static boolean followHeight;
    static int scale = 1;
    static int size = 104;
    static int opacity = 100;
    static double x = 1;
    static double y = 0;

    private MapOptions() {}

    static void load() {
        if (!Files.isRegularFile(FILE)) return;
        Properties config = new Properties();
        try (var reader = Files.newBufferedReader(FILE)) {
            config.load(reader);
            minimap = enabled(config, "minimap");
            rotate = enabled(config, "rotate");
            players = enabled(config, "players");
            mobs = enabled(config, "mobs");
            minimapPings = enabled(config, "minimapPings");
            lastDeath = enabled(config, "lastDeath");
            expand = enabled(config, "expand");
            followHeight = Boolean.parseBoolean(config.getProperty("followHeight", "false"));
            opacity = (int) number(config, "opacity", 100, 10, 100);
            size = (int) number(config, "size", 104, 48, 256);
            x = number(config, "x", 1, 0, 1);
            y = number(config, "y", 0, 0, 1);
            scale = switch (config.getProperty("scale", "1")) {
                case "2" -> 2;
                case "3" -> 3;
                default -> 1;
            };
        } catch (IOException | IllegalArgumentException e) {
            LogUtils.getLogger().warn("Could not read CoopKit map options", e);
        }
    }

    static void save() {
        Properties config = new Properties();
        config.setProperty("minimap", Boolean.toString(minimap));
        config.setProperty("rotate", Boolean.toString(rotate));
        config.setProperty("players", Boolean.toString(players));
        config.setProperty("mobs", Boolean.toString(mobs));
        config.setProperty("minimapPings", Boolean.toString(minimapPings));
        config.setProperty("lastDeath", Boolean.toString(lastDeath));
        config.setProperty("expand", Boolean.toString(expand));
        config.setProperty("followHeight", Boolean.toString(followHeight));
        config.setProperty("opacity", Integer.toString(opacity));
        config.setProperty("size", Integer.toString(size));
        config.setProperty("x", Double.toString(x));
        config.setProperty("y", Double.toString(y));
        config.setProperty("scale", Integer.toString(scale));
        try {
            Files.createDirectories(FILE.getParent());
            try (var writer = Files.newBufferedWriter(FILE)) {
                config.store(writer, "CoopKit client map options");
            }
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not save CoopKit map options", e);
        }
    }

    private static boolean enabled(Properties config, String key) {
        return Boolean.parseBoolean(config.getProperty(key, "true"));
    }

    private static double number(Properties config, String key, double fallback, double min, double max) {
        try {
            double value = Double.parseDouble(config.getProperty(key, Double.toString(fallback)));
            return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
