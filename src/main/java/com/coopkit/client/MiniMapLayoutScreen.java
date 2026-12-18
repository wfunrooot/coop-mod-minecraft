package com.coopkit.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

final class MiniMapLayoutScreen extends Screen {
    static final int COMPASS_WIDTH = 240, COMPASS_HEIGHT = 28;

    private final Screen parent;
    private HudLayout.Element target; // null means minimap
    private boolean moving, resizing;
    private double gripX, gripY;
    private HudLayout.Box start;
    private int startSize;
    private Button opacity;

    MiniMapLayoutScreen(Screen parent) {
        super(Component.translatable("coopkit.hud.layout"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        moving = resizing = false;
        int button = Math.max(42, Math.min(92, (width - 16) / 3));
        int left = width / 2 - button * 3 / 2;
        String[] names = {"minimap", "compass", "voice_group", "voice_nearby", "voice_mic"};
        int tab = Math.max(20, Math.min(93, (width - 10) / names.length));
        int tabsLeft = (width - tab * names.length) / 2;
        for (int i = 0; i < names.length; i++) {
            HudLayout.Element choice = i == 0 ? null : HudLayout.Element.values()[i - 1];
            addRenderableWidget(Button.builder(Component.translatable("coopkit.hud.layout." + names[i]), b -> {
                target = choice;
                moving = resizing = false;
                opacity.setMessage(opacityLabel());
            }).bounds(tabsLeft + i * tab, height - 46, tab - 2, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("controls.reset"), b -> {
            if (target == null) {
                MapOptions.x = 1;
                MapOptions.y = 0;
                MapOptions.size = 104;
                MapOptions.opacity = 100;
            } else HudLayout.set(target, HudLayout.defaults(target));
            opacity.setMessage(opacityLabel());
        }).bounds(left, height - 23, button - 2, 20).build());
        opacity = addRenderableWidget(Button.builder(opacityLabel(), b -> {
            int value = opacityValue();
            value = value <= 10 ? 100 : Math.max(10, value - 10);
            if (target == null) MapOptions.opacity = value;
            else {
                var old = HudLayout.get(target);
                HudLayout.set(target, new HudLayout.Placement(old.x(), old.y(), old.scale(), value));
            }
            b.setMessage(opacityLabel());
        }).bounds(left + button, height - 23, button - 2, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(left + button * 2, height - 23, button - 2, 20).build());
    }

    private int opacityValue() {
        return target == null ? MapOptions.opacity : HudLayout.get(target).opacity();
    }

    private Component opacityLabel() {
        return Component.translatable("coopkit.hud.layout.opacity", opacityValue());
    }

    private int baseWidth() { return switch (target) {
        case COMPASS -> COMPASS_WIDTH;
        case VOICE_GROUP, VOICE_NEARBY -> VoiceHud.BASE_WIDTH;
        case VOICE_MIC -> VoiceHud.MIC_WIDTH;
    }; }
    private int baseHeight() { return switch (target) {
        case COMPASS -> COMPASS_HEIGHT;
        case VOICE_GROUP -> VoiceHud.GROUP_HEIGHT;
        case VOICE_NEARBY -> VoiceHud.NEARBY_HEIGHT;
        case VOICE_MIC -> VoiceHud.MIC_HEIGHT;
    }; }

    private HudLayout.Box box() {
        if (target != null) return HudLayout.bounds(target, width, height, baseWidth(), baseHeight());
        var b = MiniMapHud.bounds(width, height, false);
        return new HudLayout.Box(b.left(), b.top(), b.size(), b.size());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        var b = box();
        if (target == null) {
            var bounds = MiniMapHud.bounds(width, height, false);
            MiniMapHud.draw(graphics, minecraft, graphics.deltaTracker().getGameTimeDeltaPartialTick(false), bounds, false);
        } else if (target == HudLayout.Element.VOICE_GROUP || target == HudLayout.Element.VOICE_NEARBY) {
            int alpha = Math.round(opacityValue() * 2.55f);
            int face = Math.max(1, Math.round(b.width() * VoiceHud.FACE / (float) VoiceHud.BASE_WIDTH));
            int xFace = b.left() + (b.width() - face) / 2;
            int rows = (baseHeight() + 2) / VoiceHud.ROW;
            for (int i = 0; i < rows; i++) {
                int yFace = b.top() + Math.round((1 + i * VoiceHud.ROW) * b.height() / (float) baseHeight());
                graphics.fill(xFace, yFace, xFace + face, yFace + face, (alpha << 24) | 0x496579);
                if (i == 0) graphics.outline(xFace - 1, yFace - 1, face + 2, face + 2, (alpha << 24) | 0xFFFFFF);
            }
        } else {
            int alpha = Math.round(opacityValue() * 2.55f);
            graphics.fill(b.left(), b.top(), b.left() + b.width(), b.top() + b.height(), (alpha << 24) | 0x18242D);
            graphics.centeredText(font, Component.translatable("coopkit.hud.layout." + target.name().toLowerCase(java.util.Locale.ROOT)), b.left() + b.width() / 2,
                    b.top() + Math.max(1, (b.height() - 9) / 2), UiTheme.TEXT);
        }
        int x = b.left() + b.width(), y = b.top() + b.height();
        graphics.fill(x - 9, y - 9, x, y, UiTheme.ACCENT);
        graphics.centeredText(font, Component.translatable("coopkit.hud.layout.hint"), width / 2, 0, UiTheme.TEXT);
        super.extractRenderState(graphics);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        double x = event.x(), y = event.y();
        start = box();
        if (!event.isLeftMouse() || !start.contains(x, y)) return false;
        resizing = x >= start.left() + start.width() - 10 && y >= start.top() + start.height() - 10;
        moving = !resizing;
        gripX = x;
        gripY = y;
        startSize = target == null ? MapOptions.size : HudLayout.get(target).scale();
        return true;
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double dx, double dy) {
        if (!event.isLeftMouse() || (!moving && !resizing)) return super.mouseDragged(event, dx, dy);
        double shiftX = event.x() - gripX, shiftY = event.y() - gripY;
        if (resizing) {
            int growth = target == null ? (int) Math.round((shiftX + shiftY) * .5)
                    : (int) Math.round(100 * (shiftX * baseWidth() + shiftY * baseHeight())
                            / (baseWidth() * (double) baseWidth() + baseHeight() * (double) baseHeight()));
            resize(startSize + growth, start.left(), start.top());
        } else position(start.left() + shiftX, start.top() + shiftY);
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double amount) {
        var b = box();
        if (amount == 0 || !b.contains(x, y)) return super.mouseScrolled(x, y, horizontal, amount);
        int size = target == null ? MapOptions.size : HudLayout.get(target).scale();
        resize(size + (amount > 0 ? 8 : -8), b.left(), b.top());
        return true;
    }

    private void resize(int size, int left, int top) {
        if (target == null) MapOptions.size = Math.clamp(size, 48, 256);
        else {
            var old = HudLayout.get(target);
            HudLayout.set(target, new HudLayout.Placement(old.x(), old.y(), Math.clamp(size, 60, 180), old.opacity()));
        }
        position(left, top);
    }

    private void position(double left, double top) {
        var b = box();
        if (target == null) {
            int roomX = width - MiniMapHud.LEFT - MiniMapHud.RIGHT - b.width();
            int roomY = height - MiniMapHud.TOP - MiniMapHud.BOTTOM - b.height();
            if (roomX > 0) MapOptions.x = Math.clamp((left - MiniMapHud.LEFT) / roomX, 0, 1);
            if (roomY > 0) MapOptions.y = Math.clamp((top - MiniMapHud.TOP) / roomY, 0, 1);
        } else {
            int margin = HudLayout.MARGIN;
            int roomX = width - 2 * margin - b.width(), roomY = height - 2 * margin - b.height();
            var old = HudLayout.get(target);
            HudLayout.set(target, new HudLayout.Placement(
                    roomX > 0 ? Math.clamp((left - margin) / roomX, 0, 1) : old.x(),
                    roomY > 0 ? Math.clamp((top - margin) / roomY, 0, 1) : old.y(), old.scale(), old.opacity()));
        }
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        if (event.isLeftMouse() && (moving || resizing)) {
            moving = resizing = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public void removed() { MapOptions.save(); HudLayout.save(); }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }
}
