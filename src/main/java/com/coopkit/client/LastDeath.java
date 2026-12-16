package com.coopkit.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Draws the player's own vanilla recovery location; never creates a waypoint. */
final class LastDeath {
    private LastDeath() {}

    static void render(GuiGraphicsExtractor graphics, MapView view, Minecraft mc, boolean label) {
        if (!MapOptions.lastDeath || mc.level == null || mc.player == null) return;
        var death = mc.player.getLastDeathLocation().orElse(null);
        if (death == null || !death.dimension().equals(mc.level.dimension())) return;
        int x = view.screenX(death.pos().getX() + 0.5, death.pos().getZ() + 0.5);
        int y = view.screenY(death.pos().getX() + 0.5, death.pos().getZ() + 0.5);
        if (!view.contains(x, y)) return;
        graphics.fill(x - 4, y - 4, x + 5, y + 5, 0xFF21151D);
        graphics.fill(x - 1, y - 3, x + 2, y + 4, 0xFFFF7B86);
        graphics.fill(x - 3, y - 1, x + 4, y + 1, 0xFFFF7B86);
        if (label) graphics.text(mc.font, Component.translatable("coopkit.map.last_death"),
                x + 7, y - 4, 0xFFFFA1A8, true);
    }
}
