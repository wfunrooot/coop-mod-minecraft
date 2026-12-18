package com.coopkit.client;

import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Properties;

final class HudLayout {
    enum Element { COMPASS, VOICE_GROUP, VOICE_NEARBY, VOICE_MIC }
    record Placement(double x, double y, int scale, int opacity) {}
    record Box(int left, int top, int width, int height) {
        boolean contains(double x, double y) {
            return x >= left && y >= top && x < left + width && y < top + height;
        }
    }
    static final int MARGIN = 4;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("coopkit-hud-layout.properties");
    private static final EnumMap<Element, Placement> POSITIONS = new EnumMap<>(Element.class);
    private static boolean loaded;

    private HudLayout() {}

    static Placement defaults(Element element) {
        return switch (element) {
            case COMPASS -> new Placement(.5, 0, 100, 100);
            case VOICE_GROUP -> new Placement(.02, .10, 100, 100);
            case VOICE_NEARBY -> new Placement(.98, .82, 100, 100);
            case VOICE_MIC -> new Placement(.5, .20, 100, 100);
        };
    }

    static Placement get(Element element) {
        if (!loaded) load();
        return POSITIONS.getOrDefault(element, defaults(element));
    }

    static void set(Element element, Placement value) {
        if (!loaded) load();
        POSITIONS.put(element, value);
    }

    static Box bounds(Element element, int width, int height, int baseWidth, int baseHeight) {
        var p = get(element);
        double scale = Math.min(p.scale / 100.0,
                Math.min(Math.max(1, width - MARGIN * 2) / (double) baseWidth,
                        Math.max(1, height - MARGIN * 2) / (double) baseHeight));
        int w = Math.max(1, (int) Math.round(baseWidth * scale));
        int h = Math.max(1, (int) Math.round(baseHeight * scale));
        return new Box(MARGIN + (int) Math.round(Math.max(0, width - MARGIN * 2 - w) * p.x),
                MARGIN + (int) Math.round(Math.max(0, height - MARGIN * 2 - h) * p.y), w, h);
    }

    private static void load() {
        loaded = true;
        if (!Files.isRegularFile(FILE)) return;
        var props = new Properties();
        try (var reader = Files.newBufferedReader(FILE)) {
            props.load(reader);
            for (Element e : Element.values()) {
                var defaults = defaults(e);
                String[] parts = props.getProperty(e.name(), "").split(",");
                if (parts.length != 4) continue;
                try {
                    double x = Double.parseDouble(parts[0]), y = Double.parseDouble(parts[1]);
                    if (!Double.isFinite(x) || !Double.isFinite(y)) continue;
                    POSITIONS.put(e, new Placement(Math.clamp(x, 0, 1), Math.clamp(y, 0, 1),
                            Math.clamp(Integer.parseInt(parts[2]), 60, 180), Math.clamp(Integer.parseInt(parts[3]), 10, 100)));
                } catch (NumberFormatException ignored) { POSITIONS.put(e, defaults); }
            }
        } catch (IOException | IllegalArgumentException e) {
            LogUtils.getLogger().warn("Could not read CoopKit HUD layout", e);
        }
    }

    static void save() {
        var props = new Properties();
        for (var element : Element.values()) {
            var p = get(element);
            props.setProperty(element.name(), p.x + "," + p.y + "," + p.scale + "," + p.opacity);
        }
        try {
            Files.createDirectories(FILE.getParent());
            try (var writer = Files.newBufferedWriter(FILE)) { props.store(writer, "CoopKit HUD layout"); }
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not save CoopKit HUD layout", e);
        }
    }
}
