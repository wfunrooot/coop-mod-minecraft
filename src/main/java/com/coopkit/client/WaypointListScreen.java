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

public class WaypointListScreen extends Screen {
    private static final int MAX_PER_PAGE = 7;
    private static final int ROW = 24;
    private static final int TOP = 59;

    private int page = 0;
    private int perPage = MAX_PER_PAGE;
    private List<Waypoint> shown = List.of();
    private List<Waypoint> ordered = List.of();
    private List<Waypoint> seen;
    private int dragId = -1;
    private boolean dragged = false;
    private boolean seenAllowed;
    private EditBox search;
    private String query = "";
    private Visibility visibility = Visibility.ALL;

    private enum Visibility {
        ALL("all"), PUBLIC("public"), NONPUBLIC("nonpublic"), FAVORITES("favorites");

        final String key;

        Visibility(String key) {
            this.key = "coopkit.list.filter." + key;
        }

        Visibility next() {
            return switch (this) {
                case ALL -> PUBLIC;
                case PUBLIC -> NONPUBLIC;
                case NONPUBLIC -> FAVORITES;
                case FAVORITES -> ALL;
            };
        }

        boolean includes(Waypoint w, Set<Integer> favorites) {
            return switch (this) {
                case ALL -> true;
                case PUBLIC -> w.publicMarker();
                case NONPUBLIC -> !w.publicMarker();
                case FAVORITES -> favorites.contains(w.id());
            };
        }
    }

    private boolean filtered() {
        return visibility != Visibility.ALL || !query.isBlank();
    }

    public WaypointListScreen() {
        super(Component.translatable("coopkit.screen.waypoints"));
    }

    private int left() {
        return this.width / 2 - 160;
    }

    @Override
    protected void init() {
        search = new EditBox(this.font, left(), 37, 202, 20, Component.translatable("coopkit.list.search"));
        search.setMaxLength(64);
        search.setHint(Component.translatable("coopkit.list.search"));
        search.setValue(query);
        search.setResponder(value -> {
            if (value.equals(query)) return;
            query = value;
            page = 0;
            dragId = -1;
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
        List<Waypoint> all = !filtered() ? ordered : ordered.stream()
                .filter(w -> visibility.includes(w, favorites))
                .filter(w -> needle.isEmpty() || w.name().toLowerCase(Locale.ROOT).contains(needle)
                        || w.owner().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
        int pages = Math.max(1, (all.size() + perPage - 1) / perPage);
        page = Math.clamp(page, 0, pages - 1);
        int from = page * perPage;
        shown = all.subList(from, Math.min(all.size(), from + perPage));

        int left = left();
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.translatable(visibility.key), b -> {
            visibility = visibility.next();
            page = 0;
            dragId = -1;
            rebuild();
        }).bounds(left + 206, 37, 114, 20).build());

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
                if (!owner) {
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
            del.setTooltip(Tooltip.create(Component.translatable(owner ? "coopkit.delete.everyone" : "coopkit.delete.mine")));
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

        boolean anyVisible = ordered.stream().anyMatch(w -> !HiddenWaypoints.isHidden(w.id()));
        Button hideAll = addRenderableWidget(Button.builder(
                Component.translatable(anyVisible ? "coopkit.hide_all" : "coopkit.show_all"), b -> {
                    HiddenWaypoints.setAll(ordered.stream().map(Waypoint::id).toList(), anyVisible);
                    rebuild();
                }).bounds(left + 208, by, 88, 20).build());
        hideAll.active = !ordered.isEmpty();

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
            dragId = -1;
            rebuild();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        UiTheme.frame(g, left() - 8, 8, left() + 328, TOP + perPage * ROW + 58);
        g.centeredText(this.font, this.title, this.width / 2, 14, 0xFFFFFFFF);
        g.centeredText(this.font, Component.translatable(filtered()
                ? "coopkit.list.order_filtered" : "coopkit.order.hint"), this.width / 2, 25, 0xFFAAAAAA);
        if (shown.isEmpty()) {
            g.centeredText(this.font, Component.translatable(filtered()
                    ? "coopkit.list.no_matches" : "coopkit.empty"), this.width / 2, TOP + 10, 0xFFAAAAAA);
        }

        Player player = this.minecraft != null ? this.minecraft.player : null;
        int left = left();
        for (int i = 0; i < shown.size(); i++) {
            Waypoint w = shown.get(i);
            int y = TOP + i * ROW;
            boolean hidden = HiddenWaypoints.isHidden(w.id());
            int nameColor = hidden ? 0xFF777777 : 0xFFFFFFFF;
            if (dragId == w.id()) g.fill(left - 3, y - 1, left + 80, y + 21, 0x6655AAFF);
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
        super.extractRenderState(g);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x(), mouseY = event.y();
        if (event.isLeftMouse() && !filtered() && mouseX >= left() && mouseX < left() + 82) {
            int row = (int) ((mouseY - TOP) / ROW);
            if (row >= 0 && row < shown.size() && mouseY >= TOP && mouseY < TOP + shown.size() * ROW) {
                dragId = shown.get(row).id();
                dragged = false;
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double dragX, double dragY) {
        if (event.isLeftMouse() && dragId >= 0) {
            dragged = true;
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        double mouseX = event.x(), mouseY = event.y();
        if (event.isLeftMouse() && dragId >= 0) {
            if (dragged) {
                int row = (int) ((mouseY - TOP) / ROW);
                if (mouseY >= TOP && mouseX >= left() && mouseX < left() + 82 && row >= 0 && row < shown.size()) {
                    Waypoint target = shown.get(row);
                    int targetIndex = ordered.indexOf(target);
                    WaypointOrder.moveToIndex(seen, dragId, targetIndex);
                    rebuild();
                } else if (mouseY >= TOP + perPage * ROW + 4 && mouseY <= TOP + perPage * ROW + 28) {
                    if (mouseX >= left() && mouseX <= left() + 22 && page > 0) {
                        WaypointOrder.moveToIndex(seen, dragId, Math.max(0, (page - 1) * perPage));
                        page--;
                        rebuild();
                    } else if (mouseX >= left() + 298 && mouseX <= left() + 322 && (page + 1) * perPage < ordered.size()) {
                        WaypointOrder.moveToIndex(seen, dragId, Math.min(ordered.size() - 1, (page + 1) * perPage));
                        page++;
                        rebuild();
                    }
                }
            }
            dragId = -1;
            dragged = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
