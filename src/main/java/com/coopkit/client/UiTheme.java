package com.coopkit.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Lightweight visual theme shared by CoopKit screens. */
public final class UiTheme {
    public static final int ACCENT = 0xFF55C8E8;
    public static final int TEXT = 0xFFF4F8FB;

    private UiTheme() {}

    public static void frame(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom) {
        left = Math.max(1, left);
        top = Math.max(1, top);
        right = Math.min(graphics.guiWidth() - 1, right);
        bottom = Math.min(graphics.guiHeight() - 1, bottom);
        if (right <= left || bottom <= top) return;
        graphics.outline(left - 1, top - 1, right - left + 2, bottom - top + 2, 0xC0111B24);
        graphics.outline(left, top, right - left, bottom - top, ACCENT);
    }
}
