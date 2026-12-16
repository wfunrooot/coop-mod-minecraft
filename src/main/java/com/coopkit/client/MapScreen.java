package com.coopkit.client;

import com.coopkit.net.PingPayloads;
import com.coopkit.waypoints.Waypoint;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import com.mojang.blaze3d.platform.InputConstants;

/** Fullscreen map with mouse panning and cursor-anchored zoom. */
public final class MapScreen extends Screen {
    private static final double MIN_SCALE = 0.0625;
    private static final double MAX_SCALE = 4.0;
    private static final int MAP_TOP = 49;
    private static final int MAP_INSET = 8;
    private static final int MAP_BOTTOM_MARGIN = 9;

    private double centerX;
    private double centerZ;
    private double scale = 1.0;
    private boolean centered;
    private boolean dragging;
    private boolean rotatingDrag;
    private float rotationOffset;
    private double pressX, pressY;
    private double lastX, lastY;
    private Waypoint pressedWaypoint;
    private long pingErrorUntil;

    public MapScreen() {
        super(Component.translatable("coopkit.screen.map"));
    }

    @Override
    protected void init() {
        dragging = false;
        pressedWaypoint = null;
        if (!centered && minecraft != null && minecraft.player != null) centerOnPlayer();
        int spacing = 4;
        int buttonWidth = Math.min(115, (width - MAP_INSET * 2 - spacing * 4) / 5);
        int stride = buttonWidth + spacing;
        int left = (width - (4 * stride + buttonWidth)) / 2;
        int y = 23;
        addRenderableWidget(Button.builder(Component.translatable("coopkit.map.center"), b -> centerOnPlayer())
                .bounds(left, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("coopkit.screen.waypoints"), b -> {
            if (minecraft != null) minecraft.gui.setScreen(new WaypointListScreen());
        }).bounds(left + stride, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("coopkit.add_here"), b -> {
            if (minecraft != null) minecraft.gui.setScreen(new WaypointAddScreen());
        }).bounds(left + stride * 2, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("coopkit.map.settings.short"), b -> {
            if (minecraft != null) minecraft.gui.setScreen(new MapSettingsScreen(this));
        }).bounds(left + stride * 3, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(left + stride * 4, y, buttonWidth, 20).build());
    }

    private void centerOnPlayer() {
        if (minecraft == null || minecraft.player == null) return;
        centerX = minecraft.player.getX();
        centerZ = minecraft.player.getZ();
        centered = true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        UiTheme.frame(graphics, 4, 4, width - 4, height - 4);
        MapView view = view();
        MapRenderer.render(graphics, view, minecraft, graphics.deltaTracker().getGameTimeDeltaPartialTick(false), true, false);
        graphics.centeredText(font, title, width / 2, 10, UiTheme.TEXT);
        Component status = CaveMap.active()
                ? Component.translatable("coopkit.map.cave_status", minecraft.player.blockPosition().getY())
                : Component.translatable("coopkit.map.status", ClientMapState.size(), Math.round(100.0 * scale));
        if (view.bottom() - view.top() >= 58) {
            String hint = System.nanoTime() - pingErrorUntil < 0 && pingErrorUntil != 0
                    ? "coopkit.map.ping_failed" : "coopkit.map.ping_hint";
            drawFooter(graphics, Component.translatable(hint), view.bottom() - 41);
        }
        drawFooter(graphics, status, view.bottom() - 31);
        drawFooter(graphics, Component.translatable("coopkit.map.controls"), view.bottom() - 21);
        drawFooter(graphics, Component.translatable("coopkit.map.rotate_hint"), view.bottom() - 11);
        super.extractRenderState(graphics);
    }

    private void drawFooter(GuiGraphicsExtractor graphics, Component text, int y) {
        int maxWidth = Math.max(0, width - MAP_INSET * 2 - 8);
        String fitted = font.plainSubstrByWidth(text.getString(), maxWidth);
        int half = font.width(fitted) / 2 + 4;
        graphics.fill(width / 2 - half, y - 1, width / 2 + half, y + 9, 0xB0101820);
        graphics.centeredText(font, Component.literal(fitted),
                width / 2, y, UiTheme.TEXT);
    }

    private MapView view() {
        float yaw = minecraft == null || minecraft.player == null ? 0 : minecraft.player.getYRot();
        if (rotationOffset != 0 || rotatingDrag && dragging) {
            float angle = (MapOptions.rotate ? 180 - yaw : 0) + rotationOffset;
            return MapView.atAngle(MAP_INSET, MAP_TOP, width - MAP_INSET, height - MAP_BOTTOM_MARGIN,
                    centerX, centerZ, scale, angle);
        }
        return new MapView(MAP_INSET, MAP_TOP, width - MAP_INSET, height - MAP_BOTTOM_MARGIN,
                centerX, centerZ, scale, yaw, MapOptions.rotate);
    }

    private boolean rotationKeyDown(net.minecraft.client.input.MouseButtonEvent event) {
        if (event.hasShiftDown()) return true;
        var key = KeyMappingHelper.getBoundKeyOf(minecraft.options.keyShift);
        return key.getType() == InputConstants.Type.KEYBOARD && key != InputConstants.UNKNOWN
                && InputConstants.isKeyDown(key.getValue());
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x(), mouseY = event.y();
        if (super.mouseClicked(event, doubleClick)) return true;
        MapView clickView = view();
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && clickView.contains(mouseX, mouseY)) {
            if (minecraft != null && minecraft.player != null && !dragging) {
                double dx = mouseX - clickView.middleX(), dy = mouseY - clickView.middleY();
                int x = Mth.floor(clickView.x() + clickView.worldDx(dx, dy));
                int z = Mth.floor(clickView.z() + clickView.worldDz(dx, dy));
                var target = new net.minecraft.core.BlockPos(x, minecraft.player.blockPosition().getY(), z);
                var kind = event.hasShiftDown() ? PingPayloads.Kind.DANGER : PingPayloads.Kind.HERE;
                pingErrorUntil = PingClient.send(target, kind) ? 0
                        : System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2500);
            }
            return true;
        }
        if (event.isLeftMouse() && clickView.contains(mouseX, mouseY)) {
            dragging = true;
            rotatingDrag = rotationKeyDown(event);
            pressX = lastX = mouseX;
            pressY = lastY = mouseY;
            pressedWaypoint = rotatingDrag ? null : MapRenderer.waypointAt(view(), minecraft, mouseX, mouseY);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double dragX, double dragY) {
        double mouseX = event.x(), mouseY = event.y();
        if (dragging && event.isLeftMouse()) {
            MapView view = view();
            if (rotatingDrag) {
                double dx = lastX - view.middleX(), dy = lastY - view.middleY();
                double nextX = mouseX - view.middleX(), nextY = mouseY - view.middleY();
                if (Math.hypot(dx, dy) >= 5 && Math.hypot(nextX, nextY) >= 5) {
                    float angle = (float) Math.toDegrees(Math.atan2(dx * nextY - dy * nextX, dx * nextX + dy * nextY));
                    rotationOffset = Mth.wrapDegrees(rotationOffset + angle);
                }
            } else {
                if (pressedWaypoint != null && Math.hypot(mouseX - pressX, mouseY - pressY) < 4) return true;
                pressedWaypoint = null;
                centerX -= view.worldDx(mouseX - lastX, mouseY - lastY);
                centerZ -= view.worldDz(mouseX - lastX, mouseY - lastY);
            }
            lastX = mouseX;
            lastY = mouseY;
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        double mouseX = event.x(), mouseY = event.y();
        if (event.isLeftMouse() && dragging) {
            dragging = false;
            if (pressedWaypoint != null && Math.hypot(mouseX - pressX, mouseY - pressY) < 4) {
                minecraft.gui.setScreen(new MapWaypointScreen(this, pressedWaypoint));
            }
            pressedWaypoint = null;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double amount) {
        if (dragging && rotatingDrag) return true;
        MapView oldView = view();
        if (amount == 0 || !oldView.contains(mouseX, mouseY)) return super.mouseScrolled(mouseX, mouseY, horizontal, amount);
        scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale * (amount > 0 ? 1.25 : 0.8)));
        double dx = mouseX - oldView.middleX();
        double dy = mouseY - oldView.middleY();
        MapView newView = view();
        centerX += oldView.worldDx(dx, dy) - newView.worldDx(dx, dy);
        centerZ += oldView.worldDz(dx, dy) - newView.worldDz(dx, dy);
        return true;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int keyCode = event.key();
        if (Keys.MAP.matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
