package com.coopkit.client;

import com.coopkit.waypoints.Waypoint;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

final class WaypointGroupEditor extends Screen {
    private static final int TOP = 107;
    private static final int ROW = 22;
    private static final int[] PALETTE = {0x55C8E8, 0x78D76C, 0xFFC660, 0xF3889A, 0xB393EB};
    private final Screen parent;
    private final UUID groupId;
    private final Set<Integer> original;
    private final Set<Integer> selected;
    private String nameValue, colorValue;
    private String query = "";
    private int page, pages, panelEnd;
    private boolean error;
    private List<Waypoint> shown = List.of();
    private List<Waypoint> seen;
    private EditBox nameBox, colorBox, searchBox;
    private Button saveButton;

    WaypointGroupEditor(Screen parent, WaypointGroups.Group group) {
        super(Component.translatable(group == null ? "coopkit.groups.new" : "coopkit.groups.edit"));
        this.parent = parent;
        groupId = group == null ? UUID.randomUUID() : group.id();
        nameValue = group == null ? "" : group.name();
        colorValue = WaypointGroups.colorText(group == null ? WaypointGroups.DEFAULT_COLOR : group.color());
        original = group == null ? Set.of() : group.ids();
        selected = new HashSet<>(original);
    }

    private int left() { return width / 2 - 160; }

    @Override protected void init() {
        int left = left();
        nameBox = field(left, 29, 232, WaypointGroups.MAX_NAME, "coopkit.groups.name", nameValue);
        colorBox = field(left + 238, 29, 82, 7, "coopkit.groups.color", colorValue);
        searchBox = field(left, 79, 320, 64, "coopkit.list.search", query);
        nameBox.setResponder(value -> { nameValue = value; refreshSave(); });
        colorBox.setResponder(value -> { colorValue = value; refreshSave(); });
        searchBox.setResponder(value -> {
            if (value.equals(query)) return;
            query = value;
            page = 0;
            refresh();
        });
        widgets();
    }

    private EditBox field(int x, int y, int width, int length, String key, String value) {
        var label = Component.translatable(key);
        var box = new EditBox(font, x, y, width, 20, label);
        box.setMaxLength(length);
        box.setHint(label);
        box.setValue(value);
        return box;
    }

    private void refreshSave() {
        error = false;
        if (saveButton != null) saveButton.active = !nameValue.isBlank() && WaypointGroups.parseColor(colorValue) >= 0;
    }

    private void refresh() {
        var focus = getFocused();
        setFocused(null);
        clearWidgets();
        widgets();
        if (focus == searchBox || focus == nameBox || focus == colorBox) setInitialFocus(focus);
    }

    private void widgets() {
        int left = left();
        addRenderableWidget(nameBox);
        addRenderableWidget(colorBox);
        addRenderableWidget(searchBox);
        for (int i = 0; i < PALETTE.length; i++) {
            int color = PALETTE[i];
            var swatch = Button.builder(Component.literal("■").withColor(color), b ->
                    colorBox.setValue(WaypointGroups.colorText(color))).bounds(left + 190 + i * 22, 53, 20, 20).build();
            swatch.setTooltip(Tooltip.create(Component.literal(WaypointGroups.colorText(color))));
            addRenderableWidget(swatch);
        }
        seen = ClientState.waypoints;
        String needle = query.strip().toLowerCase(Locale.ROOT);
        var entries = WaypointOrder.sort(seen).stream().filter(w -> needle.isEmpty()
                || w.name().toLowerCase(Locale.ROOT).contains(needle)
                || w.owner().toLowerCase(Locale.ROOT).contains(needle)).toList();
        int perPage = Math.clamp((height - TOP - 36) / ROW, 1, 7);
        pages = Math.max(1, (entries.size() + perPage - 1) / perPage);
        page = Math.clamp(page, 0, pages - 1);
        int start = page * perPage;
        shown = entries.subList(start, Math.min(start + perPage, entries.size()));
        for (int i = 0; i < shown.size(); i++) {
            var w = shown.get(i);
            String display = font.plainSubstrByWidth(w.name() + " · " + w.owner(), 284);
            var button = Button.builder(memberLabel(w.id(), display), b -> {
                if (!ClientState.waypoints.stream().anyMatch(a -> a.id() == w.id())) return;
                if (!selected.remove(w.id())) selected.add(w.id());
                b.setMessage(memberLabel(w.id(), display));
            }).bounds(left, TOP + i * ROW, 320, 20).build();
            button.setTooltip(Tooltip.create(Component.literal(w.name() + " · " + w.owner())));
            addRenderableWidget(button);
        }

        int bottom = TOP + perPage * ROW + 3;
        panelEnd = bottom + 32;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> { page--; refresh(); })
                .bounds(left, bottom, 24, 20).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.literal(">"), b -> { page++; refresh(); })
                .bounds(left + 296, bottom, 24, 20).build()).active = page + 1 < pages;
        saveButton = addRenderableWidget(Button.builder(Component.translatable("coopkit.save"), b -> save())
                .bounds(left + 31, bottom, 88, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(left + 200, bottom, 89, 20).build());
        saveButton.active = !nameValue.isBlank() && WaypointGroups.parseColor(colorValue) >= 0;
    }

    private Component memberLabel(int id, String label) {
        return Component.literal((selected.contains(id) ? "[x] " : "[ ] ") + label);
    }

    private void save() {
        String name = nameValue.strip();
        int color = WaypointGroups.parseColor(colorValue);
        if (name.isEmpty() || color < 0) return;
        // A server can revoke access while this screen is open. Do not save new
        // memberships for revoked IDs, but preserve existing dormant memberships.
        Set<Integer> authorized = new HashSet<>();
        for (var w : ClientState.waypoints) authorized.add(w.id());
        Set<Integer> ids = new HashSet<>(original);
        ids.removeAll(authorized);
        for (int id : selected) if (authorized.contains(id)) ids.add(id);
        if (WaypointGroups.save(new WaypointGroups.Group(groupId, name, color, ids))) onClose();
        else error = true;
    }

    @Override public void update(DeltaTracker tracker) {
        if (ClientState.waypoints != seen) refresh();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        int left = left();
        UiTheme.frame(graphics, left - 6, 8, left + 326, panelEnd + 4);
        graphics.centeredText(font, title, width / 2, 14, UiTheme.TEXT);
        int color = WaypointGroups.parseColor(colorValue);
        graphics.text(font, Component.translatable(color < 0 ? "coopkit.groups.invalid_color" : "coopkit.groups.pick"),
                left, 59, color < 0 ? 0xFFFF7777 : UiTheme.TEXT, true);
        if (shown.isEmpty()) graphics.centeredText(font, Component.translatable("coopkit.list.no_matches"),
                width / 2, TOP + 6, 0xFFAAAAAA);
        if (error) {
            graphics.centeredText(font, Component.translatable("coopkit.groups.save_error"),
                    width / 2, panelEnd - 9, 0xFFFF7777);
        } else {
            graphics.centeredText(font, Component.literal((page + 1) + " / " + pages),
                    width / 2, panelEnd - 25, UiTheme.TEXT);
        }
        super.extractRenderState(graphics);
    }

    @Override public void onClose() { if (minecraft != null) minecraft.gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
