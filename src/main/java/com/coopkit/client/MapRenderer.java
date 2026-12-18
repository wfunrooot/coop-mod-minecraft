package com.coopkit.client;

import com.coopkit.net.PingPayloads;
import com.coopkit.waypoints.Waypoint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

final class MapRenderer {
    private static final MapTerrainTexture HUD_TERRAIN = new MapTerrainTexture("coopkit_minimap");
    private static final MapTerrainTexture EXPANDED_TERRAIN = new MapTerrainTexture("coopkit_expanded_map");
    private static final MapTerrainTexture FULL_TERRAIN = new MapTerrainTexture("coopkit_map");

    private MapRenderer() {}

    static void render(GuiGraphicsExtractor graphics, MapView view, Minecraft mc, float partialTick,
                       boolean fullscreen, boolean expanded) {
        LocalPlayer self = mc.player;
        if (self == null || mc.level == null) return;
        Identifier dimension = mc.level.dimension().identifier();
        int alpha = fullscreen ? 255 : Math.round(MapOptions.opacity * 2.55f);
        graphics.enableScissor(view.left(), view.top(), view.right(), view.bottom());
        boolean cave = CaveMap.active();
        if (cave || (dimension.equals(ClientMapState.dimension()) && ClientMapState.size() != 0)) {
            MapTerrainTexture terrain = fullscreen ? FULL_TERRAIN : expanded ? EXPANDED_TERRAIN : HUD_TERRAIN;
            terrain.render(mc, graphics, view, cave, alpha);
        } else {
            graphics.fill(view.left(), view.top(), view.right(), view.bottom(), alpha << 24 | 0x0A1014);
        }

        if (!fullscreen) MapEntities.render(graphics, view, mc, partialTick, expanded);
        renderWaypoints(graphics, view, mc, dimension, fullscreen);
        LastDeath.render(graphics, view, mc, fullscreen || expanded);
        if (MapOptions.players && mc.getConnection() != null) {
            if (fullscreen) {
                for (ClientState.PlayerPos pos : ClientState.positions) {
                    if (pos.id().equals(self.getUUID()) || !pos.dim().equals(dimension)) continue;
                    Player player = mc.level.getPlayerByUUID(pos.id());
                    if (player != null && (player.isSpectator() || player.isInvisibleTo(self))) continue;
                    PlayerInfo info = mc.getConnection().getPlayerInfo(pos.id());
                    if (player == null) drawPlayer(graphics, view, mc, info, pos.x(), pos.z(), true);
                    else {
                        var interpolated = player.getPosition(partialTick);
                        drawPlayer(graphics, view, mc, info, interpolated.x, interpolated.z, true);
                    }
                }
            } else {
                for (Player player : mc.level.players()) {
                    if (player == self || !player.isAlive() || player.isSpectator() || player.isInvisibleTo(self)) continue;
                    var pos = player.getPosition(partialTick);
                    drawPlayer(graphics, view, mc, mc.getConnection().getPlayerInfo(player.getUUID()), pos.x, pos.z, expanded);
                }
            }
        }
        var position = self.getPosition(partialTick);
        int x = view.screenX(position.x, position.z);
        int y = view.screenY(position.x, position.z);
        if (view.contains(x, y)) {
            drawArrow(graphics, x, y, self.getViewYRot(partialTick) + 180 + view.degrees());
        }
        if (fullscreen || MapOptions.minimapPings)
            renderPings(graphics, view, mc, dimension, fullscreen || expanded);
        graphics.disableScissor();
        UiTheme.frame(graphics, view.left(), view.top(), view.right(), view.bottom());
    }

    private static void renderPings(GuiGraphicsExtractor graphics, MapView view, Minecraft mc,
                                    Identifier dimension, boolean labels) {
        for (var ping : PingClient.active(dimension)) {
            int x = view.screenX(ping.position().getX() + 0.5, ping.position().getZ() + 0.5);
            int y = view.screenY(ping.position().getX() + 0.5, ping.position().getZ() + 0.5);
            if (!view.contains(x, y)) continue;
            boolean danger = ping.kind() == PingPayloads.Kind.DANGER;
            int color = danger ? 0xFFFF6262 : 0xFFFFA638;
            for (int dy = -5; dy <= 5; dy++) {
                int radius = 5 - Math.abs(dy);
                graphics.fill(x - radius, y + dy, x + radius + 1, y + dy + 1, 0xFF202127);
                if (radius > 0) graphics.fill(x - radius + 1, y + dy, x + radius, y + dy + 1, color);
            }
            graphics.fill(x - 1, y - 2, x + 1, y + (danger ? 1 : 2), 0xFF202127);
            if (danger) graphics.fill(x - 1, y + 2, x + 1, y + 3, 0xFF202127);
            if (labels) graphics.text(mc.font,
                    Component.translatable(danger ? "coopkit.map.ping_danger" : "coopkit.map.ping_here", ping.name()),
                    x + 8, y - 4, danger ? 0xFFFFA0A0 : 0xFFFFD285, true);
        }
    }

    private static void renderWaypoints(GuiGraphicsExtractor graphics, MapView view, Minecraft mc,
                                        Identifier dimension, boolean labels) {
        for (Waypoint waypoint : ClientState.visibleWaypoints()) {
            if (!waypoint.dim().equals(dimension)) continue;
            MapWaypointStyle style = MapWaypointStyle.get(waypoint);
            if (!labels && !style.minimap()) continue;
            double worldX = waypoint.pos().getX() + 0.5;
            double worldZ = waypoint.pos().getZ() + 0.5;
            int x = view.screenX(worldX, worldZ);
            int y = view.screenY(worldX, worldZ);
            if (!view.contains(x, y)) continue;
            drawWaypointDot(graphics, waypoint, style, x, y, labels);
            if (labels) graphics.text(mc.font, waypoint.name(), x + style.radius(true) + 3, y - 4,
                    (style.alpha() << 24) | 0xFFFFFF, true);
        }
    }

    static void drawWaypointDot(GuiGraphicsExtractor graphics, Waypoint waypoint, MapWaypointStyle style, int x, int y,
                                boolean fullscreen) {
        int radius = style.radius(fullscreen);
        int border = (style.alpha() * 4 / 5) << 24;
        int color = (style.alpha() << 24) | (waypoint.color() & 0xFFFFFF);
        switch (style.icon()) {
            case SQUARE -> {
                graphics.fill(x - radius - 1, y - radius - 1, x + radius + 2, y + radius + 2, border);
                graphics.fill(x - radius, y - radius, x + radius + 1, y + radius + 1, color);
            }
            case DIAMOND, CIRCLE, HOME -> {
                for (int dy = -radius; dy <= radius; dy++) {
                    int r = switch (style.icon()) {
                        case DIAMOND -> radius - Math.abs(dy);
                        case CIRCLE -> (int) Math.sqrt(radius * radius - dy * dy);
                        default -> dy < 0 ? radius + dy : Math.max(1, radius - 1);
                    };
                    graphics.fill(x - r - 1, y + dy, x + r + 2, y + dy + 1, border);
                    graphics.fill(x - r, y + dy, x + r + 1, y + dy + 1, color);
                }
            }
            case FLAG -> {
                int left = x - radius, top = y - radius, right = x + radius + 1;
                graphics.fill(left - 1, top - 1, right + 1, y + 1, border);
                graphics.fill(left - 1, y + 1, left + 2, y + radius + 2, border);
                graphics.fill(left, top, right, y, color);
                graphics.fill(left, y, left + 1, y + radius + 1, color);
            }
        }
    }

    static Waypoint waypointAt(MapView view, Minecraft mc, double mouseX, double mouseY) {
        if (mc.level == null) return null;
        Waypoint selected = null;
        double closest = Double.POSITIVE_INFINITY;
        for (Waypoint waypoint : ClientState.visibleWaypoints()) {
            if (!waypoint.dim().equals(mc.level.dimension().identifier())) continue;
            int x = view.screenX(waypoint.pos().getX() + 0.5, waypoint.pos().getZ() + 0.5);
            int y = view.screenY(waypoint.pos().getX() + 0.5, waypoint.pos().getZ() + 0.5);
            if (!view.contains(x, y)) continue;
            int radius = MapWaypointStyle.get(waypoint).radius(true);
            double dx = mouseX - x;
            double dy = mouseY - y;
            boolean dot = Math.abs(dx) <= Math.max(6, radius + 2) && Math.abs(dy) <= Math.max(6, radius + 2);
            boolean text = dx >= radius + 3 && dx <= radius + 3 + mc.font.width(waypoint.name()) && Math.abs(dy) <= 5;
            double score = dot ? dx * dx + dy * dy : 1_000 + Math.abs(dy);
            if ((dot || text) && score <= closest) {
                closest = score;
                selected = waypoint;
            }
        }
        return selected;
    }

    private static void drawPlayer(GuiGraphicsExtractor graphics, MapView view, Minecraft mc, PlayerInfo info,
                                   double worldX, double worldZ, boolean label) {
        if (info == null) return;
        int x = view.screenX(worldX, worldZ);
        int y = view.screenY(worldX, worldZ);
        if (!view.contains(x, y)) return;
        int half = label ? 5 : 4;
        graphics.fill(x - half - 1, y - half - 1, x + half + 1, y + half + 1, 0xFF7DE6FF);
        PlayerFaceExtractor.extractRenderState(graphics, info.getSkin(), x - half, y - half, half * 2);
        if (label) graphics.text(mc.font, info.getProfile().name(), x + half + 3, y - 4, 0xFFF4FCFF, true);
    }

    private static void drawArrow(GuiGraphicsExtractor graphics, int x, int y, float degrees) {
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.rotate((float) Math.toRadians(degrees));
        for (int row = 0; row < 7; row++) {
            int radius = row / 2;
            graphics.fill(-radius - 1, row - 5, radius + 2, row - 2, 0xFF101820);
        }
        for (int row = 0; row < 7; row++) {
            int radius = row / 2;
            graphics.fill(-radius, row - 4, radius + 1, row - 3, 0xFFF5FCFF);
        }
        pose.popMatrix();
    }

    static void clear(Minecraft mc) {
        HUD_TERRAIN.clear(mc);
        EXPANDED_TERRAIN.clear(mc);
        FULL_TERRAIN.clear(mc);
    }
}
