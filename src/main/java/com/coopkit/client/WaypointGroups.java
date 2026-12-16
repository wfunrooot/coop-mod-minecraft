package com.coopkit.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/** Personal waypoint collections. Only IDs are stored locally; permissions remain server-controlled. */
final class WaypointGroups {
    static final int MAX_NAME = 40;
    static final int DEFAULT_COLOR = 0x55C8E8;
    private static final Properties SAVED = new Properties();
    private static boolean loaded;

    record Group(UUID id, String name, int color, Set<Integer> ids) {
        Group {
            ids = Set.copyOf(ids);
        }
    }

    private WaypointGroups() {}

    static int parseColor(String text) {
        String value = text.strip();
        if (value.startsWith("#")) value = value.substring(1);
        return value.matches("[0-9A-Fa-f]{6}") ? Integer.parseInt(value, 16) : -1;
    }

    static String colorText(int rgb) { return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF); }

    static String encode(List<Group> groups) {
        JsonArray array = new JsonArray();
        for (Group group : groups) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", group.id().toString());
            entry.addProperty("name", group.name());
            entry.addProperty("color", group.color());
            JsonArray ids = new JsonArray();
            group.ids().stream().sorted().forEach(ids::add);
            entry.add("waypoints", ids);
            array.add(entry);
        }
        return array.toString();
    }

    static List<Group> decode(String data) {
        List<Group> groups = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        try {
            for (var item : JsonParser.parseString(data).getAsJsonArray()) {
                try {
                    var entry = item.getAsJsonObject();
                    var id = UUID.fromString(entry.get("id").getAsString());
                    var name = entry.get("name").getAsString().strip();
                    int color = entry.get("color").getAsInt();
                    if (name.isEmpty() || name.length() > MAX_NAME || color < 0 || color > 0xFFFFFF) continue;
                    Set<Integer> ids = new HashSet<>();
                    for (var value : entry.getAsJsonArray("waypoints")) {
                        try {
                            int number = value.getAsInt();
                            if (number > 0) ids.add(number);
                        } catch (RuntimeException ignored) { /* Skip a malformed ID. */ }
                    }
                    if (seen.add(id)) groups.add(new Group(id, name, color, ids));
                } catch (RuntimeException ignored) { /* Skip a malformed group. */ }
            }
        } catch (RuntimeException ignored) { /* An invalid scope starts empty. */ }
        return List.copyOf(groups);
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("coopkit-groups.properties");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(file())) return;
        try (var reader = Files.newBufferedReader(file())) {
            SAVED.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            LogUtils.getLogger().warn("Could not read CoopKit groups", e);
        }
    }

    static List<Group> current() {
        var scope = WaypointFavorites.scope();
        if (scope == null) return List.of();
        load();
        return decode(SAVED.getProperty(scope, "[]"));
    }

    static Group get(UUID id) {
        return current().stream().filter(g -> g.id().equals(id)).findFirst().orElse(null);
    }

    static boolean save(Group group) {
        String scope = WaypointFavorites.scope();
        if (scope == null) return false;
        var groups = new ArrayList<>(current());
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).id().equals(group.id())) {
                groups.set(i, group);
                return write(scope, groups);
            }
        }
        groups.add(group);
        return write(scope, groups);
    }

    static boolean remove(UUID id) {
        String scope = WaypointFavorites.scope();
        if (scope == null) return false;
        var groups = new ArrayList<>(current());
        groups.removeIf(g -> g.id().equals(id));
        return write(scope, groups);
    }

    private static boolean write(String scope, List<Group> groups) {
        var next = new Properties();
        next.putAll(SAVED);
        if (groups.isEmpty()) next.remove(scope);
        else next.setProperty(scope, encode(groups));
        Path tmp = null;
        try {
            Path file = file();
            Files.createDirectories(file.getParent());
            tmp = Files.createTempFile(file.getParent(), "coopkit-groups-", ".tmp");
            try (var output = Files.newBufferedWriter(tmp)) {
                next.store(output, "CoopKit: personal waypoint groups");
            }
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            SAVED.clear();
            SAVED.putAll(next);
            return true;
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not save CoopKit groups", e);
            return false;
        } finally {
            if (tmp != null) {
                try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
            }
        }
    }
}
