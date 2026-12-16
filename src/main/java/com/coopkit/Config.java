package com.coopkit;

import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Файл настроек: .minecraft/config/coopkit.properties (у того, кто хостит мир). */
public final class Config {
    public static boolean cheatsEnabled = true;
    public static boolean forceOfflineLan = true;
    public static boolean mapEnabled = true;
    public static int mapScanRadiusChunks = 8;
    public static int mapScanIntervalTicks = 20;
    public static int mapMaxStoredChunks = 100_000;
    public static int mapSyncBatchSize = 128;

    private Config() {}

    public static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("coopkit.properties");
        Properties p = new Properties();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(r);
            } catch (Exception ignored) {
            }
        }
        cheatsEnabled = Boolean.parseBoolean(p.getProperty("cheats.enabled", "true"));
        forceOfflineLan = Boolean.parseBoolean(p.getProperty("network.forceOfflineLan", "true"));
        mapEnabled = Boolean.parseBoolean(p.getProperty("map.enabled", "true"));
        mapScanRadiusChunks = intProperty(p, "map.scanRadiusChunks", 8, 0, 12);
        mapScanIntervalTicks = intProperty(p, "map.scanIntervalTicks", 20, 10, 200);
        mapMaxStoredChunks = intProperty(p, "map.maxStoredChunksPerDimension", 100_000, 1_000, 1_000_000);
        mapSyncBatchSize = intProperty(p, "map.syncBatchSize", 128, 16, 512);

        p.setProperty("cheats.enabled", String.valueOf(cheatsEnabled));
        p.remove("cheats.opsOnly");
        p.setProperty("network.forceOfflineLan", String.valueOf(forceOfflineLan));
        p.setProperty("map.enabled", String.valueOf(mapEnabled));
        p.setProperty("map.scanRadiusChunks", String.valueOf(mapScanRadiusChunks));
        p.setProperty("map.scanIntervalTicks", String.valueOf(mapScanIntervalTicks));
        p.setProperty("map.maxStoredChunksPerDimension", String.valueOf(mapMaxStoredChunks));
        p.setProperty("map.syncBatchSize", String.valueOf(mapSyncBatchSize));
        try {
            Files.createDirectories(file.getParent());
            try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                p.store(w, "CoopKit: cheats.enabled - cheats allowed; "
                        + "per-player access is set by the host in the K menu; "
                        + "network.forceOfflineLan - let unlicensed players join Open to LAN");
            }
        } catch (Exception ignored) {
        }
    }

    private static int intProperty(Properties properties, String key, int fallback, int min, int max) {
        try {
            int value = Integer.parseInt(properties.getProperty(key, String.valueOf(fallback)));
            return Math.max(min, Math.min(max, value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
