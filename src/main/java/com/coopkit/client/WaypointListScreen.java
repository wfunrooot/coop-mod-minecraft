package com.coopkit.client;

import com.coopkit.waypoints.Waypoint;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public class WaypointListScreen extends Screen {
    private static final int MAX_PER_PAGE = 7;
    private static final int ROW = 24;
    private static final int TOP = 81;

    private int page = 0;
    private int perPage = MAX_PER_PAGE;
    private List<Waypoint> shown = List.of();
    private List<Waypoint> ordered = List.of();
    private List<Waypoint> seen;
    private int dragId = -1;
    private boolean dragged;
    private net.minecraft.client.input.MouseButtonEvent press;
    private boolean pressDouble;
    private double dragX, dragY;
    private int edgeDirection;
    private long turnAt;
    private static final long PAGE_DWELL_NANOS = 650_000_000L;
    private boolean seenAllowed;
    private EditBox search;
    private String query = "";
    private Visibility visibility = Visibility.ALL;
    private Tab tab = Tab.FAVORITES;
    private final Screen groupParent;
    private final UUID groupId;
    private WaypointGroups.Group shownGroup;
    private boolean groupError;

    private enum Tab { FAVORITES, ALL }

    private enum Visibility {
        ALL("all"), PUBLIC("public"), NONPUBLIC("nonpublic");

        final String key;

        Visibility(String key) {
            this.key = "coopkit.list.filter." + key;
        }

        Visibility next() {
            return switch (this) {
                case ALL -> PUBLIC;
                case PUBLIC -> NONPUBLIC;
                case NONPUBLIC -> ALL;
            };
        }

        boolean includes(Waypoint w) {
            return switch (this) {
                case ALL -> true;
                case PUBLIC -> w.publicMarker();
                case NONPUBLIC -> !w.publicMarker();
            };
        }
    }

    private boolean filtered() {
        return groupId != null || tab != Tab.ALL || visibility != Visibility.ALL || !query.isBlank();
    }

    public WaypointListScreen() { this(null, null); }

    WaypointListScreen(Screen groupParent, UUID groupId) {
        super(Component.translatable("coopkit.screen.waypoints"));
        this.groupParent = groupParent;
        this.groupId = groupId;
    }

    private void select(Tab next) {
        if (next == tab) return;
        tab = next;
        visibility = Visibility.ALL;
        page = 0;
        cancelDrag();
        query = "";
        search.setValue("");
        rebuild();
    }

    private void openEditor(WaypointGroups.Group group) {
        if (minecraft != null && group != null)
            minecraft.gui.setScreen(new WaypointGroupEditor(this, group));
    }

    @Override public void onClose() {
        if (groupParent != null && minecraft != null) minecraft.gui.setScreen(groupParent);
        else super.onClose();
    }

    private int left() {
        return this.width / 2 - 160;
    }

    @Override
    protected void init() {
        cancelDrag();
        search = new EditBox(this.font, left(), 59, groupId != null || tab == Tab.ALL ? 202 : 320, 20, Component.translatable("coopkit.list.search"));
        search.setMaxLength(64);
        search.setHint(Component.translatable("coopkit.list.search"));
        search.setValue(query);
        search.setResponder(value -> {
            if (value.equals(query)) return;
            query = value;
            page = 0;
            cancelDrag();
            rebuild();
        });
        buildWidgets();
    }

    private void buildWidgets() {
        seen = ClientState.waypoints;
        perPage = Math.clamp((height - TOP - 59) / ROW, 1, MAX_PER_PAGE);
        seenAllowed = ClientState.teleportAllowed;
        ordered = WaypointOrder.sort(seen);
        String needle = query.strip().toLowerCase(Locale.ROOT);
        var favorites = WaypointFavorites.current();
        var group = shownGroup = groupId == null ? null : WaypointGroups.get(groupId);
        Set<Integer> members = group == null ? Set.of() : group.ids();
        List<Waypoint> all = !filtered() ? ordered : ordered.stream()
                .filter(w -> groupId != null ? members.contains(w.id())
                        : tab == Tab.FAVORITES ? favorites.contains(w.id()) : visibility.includes(w))
                .filter(w -> needle.isEmpty() || w.name().toLowerCase(Locale.ROOT).contains(needle)
                        || w.owner().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
        int pages = Math.max(1, (all.size() + perPage - 1) / perPage);
        page = Math.clamp(page, 0, pages - 1);
        int from = page * perPage;
        shown = all.subList(from, Math.min(all.size(), from + perPage));

        int left = left();
        search.setWidth(groupId != null || tab == Tab.ALL ? 202 : 320);
        addRenderableWidget(search);
        if (groupId == null) {
            addRenderableWidget(Button.builder(Component.translatable("coopkit.list.tab.favorites"), b -> select(Tab.FAVORITES))
                    .bounds(left, 36, 104, 20).build()).active = tab != Tab.FAVORITES;
            addRenderableWidget(Button.builder(Component.translatable("coopkit.list.tab.all"), b -> select(Tab.ALL))
                    .bounds(left + 108, 36, 104, 20).build()).active = tab != Tab.ALL;
            addRenderableWidget(Button.builder(Component.translatable("coopkit.list.tab.groups"), b -> {
                if (minecraft != null) minecraft.gui.setScreen(new WaypointGroupScreen(this));
            }).bounds(left + 216, 36, 104, 20).build());
            if (tab == Tab.ALL) {
                addRenderableWidget(Button.builder(Component.translatable(visibility.key), b -> {
                    visibility = visibility.next();
                    page = 0;
                    cancelDrag();
                    rebuild();
                }).bounds(left + 206, 59, 114, 20).build());
            }
        } else {
            addRenderableWidget(Button.builder(Component.translatable("coopkit.groups.back"), b -> onClose())
                    .bounds(left, 36, 104, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("coopkit.groups.edit"), b -> openEditor(group))
                    .bounds(left + 206, 59, 114, 20).build()).active = group != null;
        }

        for (int i = 0; i < shown.size(); i++) {
            Waypoint w = shown.get(i);
            int y = TOP + i * ROW;

            boolean favorite = favorites.contains(w.id());
            Button star = addRenderableWidget(Button.builder(Component.literal(favorite ? "★" : "☆"), b -> {
                WaypointFavorites.toggle(w.id());
                rebuild();
            }).bounds(left + 82, y, 20, 20).build());
            star.setTooltip(Tooltip.create(Component.translatable(favorite ? "coopkit.list.unfavorite" : "coopkit.list.favorite")));

            boolean hidden = HiddenWaypoints.isHidden(w.id());
            Button eye = addRenderableWidget(Button.builder(Component.literal(hidden ? "§8◎" : "◉"), b -> {
                HiddenWaypoints.toggle(w.id());
                rebuild();
            }).bounds(left + 104, y, 20, 20).build());
            eye.setTooltip(Tooltip.create(Component.translatable(hidden ? "coopkit.show" : "coopkit.hide")));

            if (ClientState.teleportAllowed) {
                addRenderableWidget(Button.builder(Component.translatable("coopkit.tp.quick"), b -> {
                    ClientNet.teleport(w.id(), 0, null);
                    onClose();
                }).bounds(left + 126, y, 46, 20).build());
                addRenderableWidget(Button.builder(Component.translatable("coopkit.tp.other"), b -> {
                    if (this.minecraft != null) this.minecraft.gui.setScreen(new TeleportScreen(this, w, false));
                }).bounds(left + 174, y, 54, 20).build());
            }
            Player player = this.minecraft == null ? null : this.minecraft.player;
            boolean owner = player != null && w.ownedBy(player.getUUID(), player.getGameProfile().name());
            if (owner) {
                Button share = addRenderableWidget(Button.builder(Component.translatable("coopkit.share"), b -> {
                    if (this.minecraft != null) this.minecraft.gui.setScreen(new TeleportScreen(this, w, true));
                }).bounds(left + 230, y, 64, 20).build());
                share.setTooltip(Tooltip.create(Component.translatable("coopkit.share")));
            }
            Button del = addRenderableWidget(Button.builder(Component.literal("✕"), b -> {
                if (groupId != null) {
                    var current = WaypointGroups.get(groupId);
                    if (current != null) {
                        var ids = new java.util.HashSet<>(current.ids());
                        ids.remove(w.id());
                        groupError = !WaypointGroups.save(new WaypointGroups.Group(
                                current.id(), current.name(), current.color(), ids));
                        rebuild();
                    }
                } else if (!owner) {
                    ClientNet.removeWaypoint(w.id());
                } else if (this.minecraft != null) {
                    this.minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
                        if (confirmed) ClientNet.removeWaypoint(w.id());
                        this.minecraft.gui.setScreen(this);
                    }, Component.translatable("coopkit.delete.everyone"),
                            Component.literal(w.name())) {
                        @Override
                        public void extractBackground(GuiGraphicsExtractor graphics) {
                            int half = Math.min(162, this.width / 2 - 7);
                            UiTheme.frame(graphics, this.width / 2 - half, 38,
                                    this.width / 2 + half, Math.min(this.height - 4, Math.max(this.height / 6 + 118, 148)));
                        }

                        @Override
                        public boolean isPauseScreen() {
                            return false;
                        }
                    });
                }
            }).bounds(left + 296, y, 24, 20).build());
            del.setTooltip(Tooltip.create(Component.translatable(groupId != null ? "coopkit.groups.remove_member" : owner ? "coopkit.delete.everyone" : "coopkit.delete.mine")));
        }

        int by = TOP + perPage * ROW + 6;
        Button prev = addRenderableWidget(Button.builder(Component.literal("<"), b -> {
            page--;
            rebuild();
        }).bounds(left, by, 20, 20).build());
        prev.active = page > 0;

        Button next = addRenderableWidget(Button.builder(Component.literal(">"), b -> {
            page++;
            rebuild();
        }).bounds(left + 300, by, 20, 20).build());
        next.active = page < pages - 1;

        addRenderableWidget(Button.builder(Component.translatable("coopkit.add_here"), b -> {
            if (this.minecraft != null) this.minecraft.gui.setScreen(new WaypointAddScreen());
        }).bounds(left + 24, by, 88, 20).build());

        addRenderableWidget(Button.builder(hudLabel(), b -> {
            ClientState.showHud = !ClientState.showHud;
            b.setMessage(hudLabel());
        }).bounds(left + 116, by, 88, 20).build());

        var bulk = groupId != null || tab == Tab.FAVORITES ? all : ordered;
        boolean anyVisible = bulk.stream().anyMatch(w -> !HiddenWaypoints.isHidden(w.id()));
        Button hideAll = addRenderableWidget(Button.builder(
                Component.translatable(anyVisible ? "coopkit.hide_all" : "coopkit.show_all"), b -> {
                    HiddenWaypoints.setAll(bulk.stream().map(Waypoint::id).toList(), anyVisible);
                    rebuild();
                }).bounds(left + 208, by, 88, 20).build());
        hideAll.active = !bulk.isEmpty();

        addRenderableWidget(Button.builder(Component.translatable("coopkit.screen.map"), b -> {
            if (this.minecraft != null) this.minecraft.gui.setScreen(new MapScreen());
        }).bounds(left, by + 26, 72, 20).build());

        addRenderableWidget(Button.builder(Component.translatable("coopkit.map.settings"), b -> {
            if (this.minecraft != null) this.minecraft.gui.setScreen(new MapSettingsScreen(this));
        }).bounds(left + 76, by + 26, 104, 20).build());

        addRenderableWidget(Button.builder(Component.translatable("coopkit.voice.button"), b -> {
            if (this.minecraft != null) this.minecraft.gui.setScreen(new VoiceScreen(this));
        }).bounds(left + 184, by + 26, 64, 20).build());

        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(left + 252, by + 26, 68, 20).build());
    }

    private static Component hudLabel() {
        return Component.translatable(ClientState.showHud ? "coopkit.hud.on" : "coopkit.hud.off");
    }

    private void rebuild() {
        boolean keepSearchFocus = getFocused() == search;
        setFocused(null);
        clearWidgets();
        buildWidgets();
        if (keepSearchFocus) setInitialFocus(search);
    }

    @Override
    public void update(net.minecraft.client.DeltaTracker deltaTracker) {
        if (ClientState.waypoints != seen || ClientState.teleportAllowed != seenAllowed) {
            if (!ClientState.waypoints.equals(seen) || ClientState.teleportAllowed != seenAllowed) cancelDrag();
            rebuild();
        }
        if (dragId >= 0 && minecraft != null && !minecraft.isWindowActive()) cancelDrag();
        if (dragId < 0 || !dragged) return;
        long now = System.nanoTime();
        updateDwell(now);
        if (edgeDirection != 0 && now - turnAt >= 0) {
            page += edgeDirection;
            turnAt = now + PAGE_DWELL_NANOS;
            rebuild(); // Keep the original waypoint ID throughout page turns.
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        UiTheme.frame(g, left() - 8, 8, left() + 328, TOP + perPage * ROW + 58);
        var group = shownGroup;
        if (group == null) {
            g.centeredText(this.font, this.title, this.width / 2, 14, 0xFFFFFFFF);
        } else {
            String name = font.plainSubstrByWidth(group.name(), 286);
            int x = (width - font.width(name)) / 2;
            g.fill(x - 15, 13, x - 5, 23, 0xFFFFFFFF);
            g.fill(x - 14, 14, x - 6, 22, 0xFF000000 | group.color());
            g.text(font, name, x, 14, UiTheme.TEXT, true);
        }
        if (groupError) {
            g.centeredText(font, Component.translatable("coopkit.groups.save_error"), width / 2, 25, 0xFFFF7777);
        } else if (tab == Tab.ALL && groupId == null) {
            g.centeredText(this.font, Component.translatable(filtered()
                    ? "coopkit.list.order_filtered" : "coopkit.order.hint"), this.width / 2, 25, 0xFFAAAAAA);
        }
        if (shown.isEmpty()) {
            String hint = !query.isBlank() ? "coopkit.list.no_matches"
                    : groupId != null ? "coopkit.groups.empty_members"
                    : tab == Tab.FAVORITES ? "coopkit.list.empty_favorites"
                    : visibility != Visibility.ALL ? "coopkit.list.no_matches" : "coopkit.empty";
            g.centeredText(this.font, Component.translatable(hint), this.width / 2, TOP + 8, 0xFFAAAAAA);
        }

        Player player = this.minecraft != null ? this.minecraft.player : null;
        int left = left();
        for (int i = 0; i < shown.size(); i++) {
            Waypoint w = shown.get(i);
            int y = TOP + i * ROW;
            boolean hidden = HiddenWaypoints.isHidden(w.id());
            int nameColor = hidden ? 0xFF777777 : 0xFFFFFFFF;
            if (dragId == w.id()) g.fill(left - 3, y - 1, left + 80, y + 21, 0x4455AAFF);
            if (dragged && rowAt(dragX, dragY) == i && dragId != w.id()) {
                int line = orderedIndex(dragId) < page * perPage + i ? y + ROW - 2 : y;
                g.fill(left, line, left + 81, line + 2, UiTheme.ACCENT);
            }
            g.fill(left, y + 5, left + 10, y + 15, (hidden ? 0x66000000 : 0xFF000000) | w.color());
            g.text(this.font, this.font.plainSubstrByWidth(w.name(), 66), left + 14, y + 1, nameColor);

            String coords = w.pos().getX() + " " + w.pos().getY() + " " + w.pos().getZ();
            String where;
            if (player != null && player.level().dimension().identifier().equals(w.dim())) {
                int dist = (int) Math.sqrt(player.blockPosition().distSqr(w.pos()));
                where = I18n.get("coopkit.dist", dist) + " · " + coords;
            } else {
                where = w.dim().getPath() + " · " + coords;
            }
            g.text(this.font, this.font.plainSubstrByWidth(where + " · " + w.owner(), 66),
                    left + 14, y + 11, 0xFF999999);
        }
        if (dragged && rowAt(dragX, dragY) < 0 && dropAt(dragX, dragY) >= 0) {
            int line = TOP + shown.size() * ROW;
            g.fill(left, line, left + 81, line + 2, UiTheme.ACCENT);
        }
        super.extractRenderState(g);
        if (dragged) {
            int from = orderedIndex(dragId);
            if (from >= 0) {
                String name = font.plainSubstrByWidth(ordered.get(from).name(), 112);
                int x = Math.clamp((int) dragX + 8, 2, Math.max(2, width - font.width(name) - 8));
                int y = Math.clamp((int) dragY - 5, 2, Math.max(2, height - 12));
                g.fill(x - 2, y - 2, x + font.width(name) + 3, y + 10, 0xE0263644);
                g.text(font, name, x, y, UiTheme.TEXT, false);
            }
        }
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        if (dragId >= 0) return true;
        int row = event.isLeftMouse() && !filtered() ? rowAt(event.x(), event.y()) : -1;
        if (row >= 0) {
            dragId = shown.get(row).id();
            press = event;
            pressDouble = doubleClick;
            dragX = event.x();
            dragY = event.y();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double dx, double dy) {
        if (event.isLeftMouse() && dragId >= 0) {
            dragX = event.x();
            dragY = event.y();
            if (moved(dragX, dragY)) dragged = true;
            if (dragged) updateDwell(System.nanoTime());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        if (!event.isLeftMouse() || dragId < 0) return super.mouseReleased(event);
        int id = dragId;
        boolean valid = !filtered() && ClientState.waypoints.equals(seen)
                && ClientState.teleportAllowed == seenAllowed;
        boolean reorder = dragged || moved(event.x(), event.y());
        int target = valid && reorder ? dropAt(event.x(), event.y()) : -1;
        var pressed = press;
        boolean wasDouble = pressDouble;
        boolean click = valid && !reorder && rowAt(event.x(), event.y()) == rowAt(pressed.x(), pressed.y());
        cancelDrag();
        if (target >= 0 && target != orderedIndex(id)) {
            WaypointOrder.moveToIndex(seen, id, target);
            rebuild();
        } else if (click) {
            // Buttons activate on press, so replay only a completed click, never a drag.
            super.mouseClicked(pressed, wasDouble);
            if (minecraft != null && minecraft.gui.screen() == this) super.mouseReleased(event);
        }
        return true;
    }

    private boolean moved(double x, double y) {
        return press != null && (Math.abs(x - press.x()) >= 3 || Math.abs(y - press.y()) >= 3);
    }

    private int rowAt(double x, double y) {
        if (x < left() || x >= left() + 320 || y < TOP || y >= TOP + shown.size() * ROW) return -1;
        return (int) ((y - TOP) / ROW);
    }

    private int dropAt(double x, double y) {
        int row = rowAt(x, y);
        if (row >= 0) return page * perPage + row;
        if ((page + 1) * perPage >= ordered.size() && x >= left() && x < left() + 320
                && y >= TOP + shown.size() * ROW && y < TOP + perPage * ROW) return ordered.size() - 1;
        return -1;
    }

    private int orderedIndex(int id) {
        for (int i = 0; i < ordered.size(); i++) if (ordered.get(i).id() == id) return i;
        return -1;
    }

    private int edgeAt(double x, double y) {
        int left = left();
        int arrows = TOP + perPage * ROW + 6;
        boolean pagingRow = y >= arrows && y < arrows + 20;
        boolean listBody = y >= TOP && y < TOP + perPage * ROW;
        if (page > 0 && ((pagingRow && x >= left && x < left + 20)
                || (listBody && x >= left - 12 && x < left + 7))) return -1;
        if ((page + 1) * perPage < ordered.size() && ((pagingRow && x >= left + 300 && x < left + 320)
                || (listBody && x >= left + 313 && x < left + 332))) return 1;
        return 0;
    }

    private void updateDwell(long now) {
        int edge = edgeAt(dragX, dragY);
        if (edge != edgeDirection) {
            edgeDirection = edge;
            turnAt = now + PAGE_DWELL_NANOS;
        }
    }

    private void cancelDrag() {
        dragId = -1;
        dragged = false;
        press = null;
        edgeDirection = 0;
        turnAt = 0;
    }

    @Override
    public void removed() {
        cancelDrag();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
