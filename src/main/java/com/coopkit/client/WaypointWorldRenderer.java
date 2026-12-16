package com.coopkit.client;

import com.coopkit.waypoints.Waypoint;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Подписи меток прямо в мире, видны сквозь стены. */
public final class WaypointWorldRenderer {
    private static final double MAX_LABEL_DIST = 48.0;
    private static final int GIZMO_SCALE = 16;

    private WaypointWorldRenderer() {}

    public static void render(LevelSubmitContext context) {
        Minecraft mc = Minecraft.getInstance();
        if (!ClientState.showHud || mc.player == null || mc.level == null || mc.gui.hud.isHidden()) return;
        var list = ClientState.visibleWaypoints();
        if (list.isEmpty()) return;

        var camera = context.levelState().cameraRenderState;
        Vec3 cam = camera.pos;
        Identifier dim = mc.level.dimension().identifier();
        for (Waypoint w : list) {
            if (!w.dim().equals(dim)) continue;

            Vec3 delta = Vec3.atCenterOf(w.pos()).add(0, 1, 0).subtract(cam);
            double dist = delta.length();
            if (dist < 0.5) continue;

            // Дальние метки рисуем на расстоянии 48 блоков в их направлении — так они всегда видны.
            double shown = Math.min(dist, MAX_LABEL_DIST);
            Vec3 label = cam.add(delta.scale(shown / dist));
            float scale = 0.0025F * (float) Math.max(shown, 4.0) * (w.size() / 100F);
            var down = new Vector3f(0, -10 * scale, 0).rotate(camera.orientation);
            int alpha = w.alpha() << 24;
            drawLabel("◆ " + w.name(), label, alpha | w.color(), scale);
            drawLabel(I18n.get("coopkit.dist", (int) dist),
                    label.add(down.x, down.y, down.z), alpha | 0xDDDDDD, scale);
        }
    }

    private static void drawLabel(String text, Vec3 pos, int color, float scale) {
        Gizmos.billboardText(text, pos, TextGizmo.Style.forColorAndCentered(color).withScale(scale * GIZMO_SCALE))
                .setAlwaysOnTop();
    }
}
