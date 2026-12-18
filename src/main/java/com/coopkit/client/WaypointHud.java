package com.coopkit.client;

import com.coopkit.waypoints.Waypoint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/** Полоса-компас сверху экрана: стороны света, метки и аватарки игроков. */
public final class WaypointHud {
    private static final String[] CARDINAL = {"S", "W", "N", "E"};
    private static final float[] CARDINAL_YAW = {0F, 90F, 180F, -90F};
    private static final int FACE = 8;

    private WaypointHud() {}

    public static void render(GuiGraphicsExtractor g, int screenWidth) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!ClientState.showHud || player == null || mc.gui.hud.isHidden() || mc.gui.screen() != null) return;

        Font font = mc.font;
        int baseWidth = MiniMapLayoutScreen.COMPASS_WIDTH;
        int baseHeight = MiniMapLayoutScreen.COMPASS_HEIGHT;
        var placement = HudLayout.get(HudLayout.Element.COMPASS);
        var bounds = HudLayout.bounds(HudLayout.Element.COMPASS, screenWidth,
                mc.getWindow().getGuiScaledHeight(), baseWidth, baseHeight);
        var pose = g.pose();
        pose.pushMatrix();
        try {
            pose.translate(bounds.left(), bounds.top());
            float scale = bounds.width() / (float) baseWidth;
            pose.scale(scale, scale);
            drawBar(g, mc, player, font, baseWidth, placement.opacity());
        } finally {
            pose.popMatrix();
        }
    }

    private static void drawBar(GuiGraphicsExtractor g, Minecraft mc, LocalPlayer player, Font font,
                                int barW, int opacity) {
        int half = barW / 2;
        int cx = half;
        int y = 1;
        g.fill(cx - half, y, cx + half, y + 12, fade(0x70000000, opacity));
        float yaw = Mth.wrapDegrees(player.getYRot());

        for (int i = 0; i < CARDINAL.length; i++) {
            float d = Mth.wrapDegrees(CARDINAL_YAW[i] - yaw);
            if (Math.abs(d) < 88F) {
                int x = cx + (int) (d / 90F * half);
                g.centeredText(font, CARDINAL[i], x, y + 2, fade(i == 2 ? 0xFFFF5555 : 0xFFFFFFFF, opacity));
            }
        }

        Identifier dim = player.level().dimension().identifier();
        String focusText = null;
        int focusColor = 0xFFFFFFFF;
        float focusDiff = 8F;

        // метки
        for (Waypoint w : ClientState.visibleWaypoints()) {
            if (!w.dim().equals(dim)) continue;
            float d = angleTo(player, w.pos().getX() + 0.5, w.pos().getZ() + 0.5, yaw);
            int x = cx + (int) (Math.clamp(d, -89F, 89F) / 90F * half);
            int hw = Math.max(1, Math.round(2 * w.size() / 100F));
            g.fill(x - hw, y + 1, x + hw, y + 11, fade((w.alpha() << 24) | w.color(), opacity));
            if (Math.abs(d) < focusDiff) {
                focusDiff = Math.abs(d);
                int dist = (int) Math.sqrt(player.blockPosition().distSqr(w.pos()));
                focusText = w.name() + " · " + I18n.get("coopkit.dist", dist);
                focusColor = 0xFF000000 | w.color();
            }
        }

        // игроки
        ClientPacketListener conn = mc.getConnection();
        if (conn != null) {
            float partial = g.deltaTracker().getGameTimeDeltaPartialTick(false);
            for (ClientState.PlayerPos pos : ClientState.positions) {
                if (pos.id().equals(player.getUUID()) || !pos.dim().equals(dim)) continue;
                PlayerInfo info = conn.getPlayerInfo(pos.id());
                if (info == null) continue;

                double px = pos.x(), py = pos.y(), pz = pos.z();
                Player near = mc.level != null ? mc.level.getPlayerByUUID(pos.id()) : null;
                if (near != null) { // рядом — берём плавную позицию сущности
                    px = Mth.lerp(partial, near.xo, near.getX());
                    py = Mth.lerp(partial, near.yo, near.getY());
                    pz = Mth.lerp(partial, near.zo, near.getZ());
                }

                float d = angleTo(player, px, pz, yaw);
                int x = cx + (int) (Math.clamp(d, -89F, 89F) / 90F * half);
                g.fill(x - FACE / 2 - 1, y + 1, x + FACE / 2 + 1, y + 3 + FACE, fade(0xFFFFFFFF, opacity));
                PlayerFaceExtractor.extractRenderState(g, info.getSkin(), x - FACE / 2, y + 2, FACE, fade(0xFFFFFFFF, opacity));

                if (Math.abs(d) < focusDiff) {
                    focusDiff = Math.abs(d);
                    double dx = px - player.getX(), dy = py - player.getY(), dz = pz - player.getZ();
                    int dist = (int) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    focusText = info.getProfile().name() + " · " + I18n.get("coopkit.dist", dist);
                    focusColor = 0xFFFFFFFF;
                }
            }
        }

        g.fill(cx, y - 1, cx + 1, y + 13, fade(0xFFFFFFFF, opacity));

        if (focusText != null) {
            g.centeredText(font, focusText, cx, y + 16, fade(focusColor, opacity));
        }
    }

    private static int fade(int argb, int opacity) {
        return (argb & 0xFFFFFF) | (((argb >>> 24) * opacity + 50) / 100 << 24);
    }

    private static float angleTo(LocalPlayer player, double tx, double tz, float yaw) {
        double dx = tx - player.getX();
        double dz = tz - player.getZ();
        float target = (float) Math.toDegrees(Math.atan2(-dx, dz));
        return Mth.wrapDegrees(target - yaw);
    }
}
