package com.coopkit.client;

import com.coopkit.voice.LanVoicePolicy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

final class VoiceHud {
    static final int BASE_WIDTH = 124;
    static final int GROUP_HEIGHT = 121;
    static final int NEARBY_HEIGHT = 69;
    static final int MIC_WIDTH = 20;
    static final int MIC_HEIGHT = 18;
    private static final int ROW = 13;
    private static final int FACE = 9;
    private static final int MAX_NEARBY = 4;
    private static final int MAX_GROUP = 8;
    private static final Comparator<Row> ORDER = Comparator
            .comparing((Row row) -> row.name().toLowerCase(Locale.ROOT)).thenComparing(Row::id);

    private VoiceHud() {}
    private record Row(UUID id, String name) {}

    static void render(GuiGraphicsExtractor graphics, Minecraft mc) {
        if (LanVoiceClient.externalInstalled() || mc.gui.hud.isHidden()
                || mc.player == null || mc.level == null || mc.getConnection() == null) return;

        UUID self = mc.player.getUUID();
        var group = VoiceGroupClient.snapshot();
        Set<UUID> members = new HashSet<>();
        List<Row> groupRows = new ArrayList<>();
        for (var member : group.members()) {
            members.add(member.id());
            groupRows.add(new Row(member.id(), member.name()));
        }
        groupRows.sort(ORDER);
        var nearby = new ArrayList<Row>();
        for (var p : mc.level.players()) {
            if (self.equals(p.getUUID()) || members.contains(p.getUUID()) || !p.isAlive()
                    || p.isSpectator() || p.isInvisibleTo(mc.player)
                    || !LanVoicePolicy.nearby(true, p.distanceToSqr(mc.player))) continue;
            nearby.add(new Row(p.getUUID(), p.getGameProfile().name()));
        }
        nearby.sort(ORDER);

        var active = LanVoiceClient.speakers();
        if (!groupRows.isEmpty()) {
            renderRoster(graphics, mc, HudLayout.Element.VOICE_GROUP, GROUP_HEIGHT,
                    group.name() == null ? Component.translatable("coopkit.voice.hud.group") : Component.literal(group.name()),
                    groupRows.subList(0, Math.min(MAX_GROUP, groupRows.size())), active, self);
        }
        if (!LanVoiceClient.enabled()) return;
        if (!nearby.isEmpty()) {
            renderRoster(graphics, mc, HudLayout.Element.VOICE_NEARBY, NEARBY_HEIGHT,
                    Component.translatable("coopkit.voice.hud.nearby"),
                    nearby.subList(0, Math.min(MAX_NEARBY, nearby.size())), active, self);
        }
        renderMic(graphics);
    }

    private static void renderRoster(GuiGraphicsExtractor graphics, Minecraft mc, HudLayout.Element element,
                                     int baseHeight, Component label, List<Row> rows, Set<UUID> active, UUID self) {
        var placement = HudLayout.get(element);
        var box = HudLayout.bounds(element, graphics.guiWidth(), graphics.guiHeight(), BASE_WIDTH, baseHeight);
        if (box.width() <= 0 || box.height() <= 0) return;
        int opacity = placement.opacity();
        int bodyHeight = 17 + ROW * rows.size();
        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.translate(box.left(), box.top());
            pose.scale(box.width() / (float) BASE_WIDTH, box.height() / (float) baseHeight);
            graphics.fill(0, 0, BASE_WIDTH, bodyHeight, tint(0x111B24, opacity * 3 / 4));
            graphics.outline(0, 0, BASE_WIDTH, bodyHeight, tint(0x55C8E8, opacity));
            heading(graphics, mc, label, 3, opacity);
            int y = 16;
            for (Row row : rows) {
                drawRow(graphics, mc, row, y, opacity, LanVoiceClient.enabled() &&
                        (row.id().equals(self) ? LanVoiceClient.ownSpeaking() : active.contains(row.id())));
                y += ROW;
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static void renderMic(GuiGraphicsExtractor graphics) {
        var element = HudLayout.Element.VOICE_MIC;
        var placement = HudLayout.get(element);
        var box = HudLayout.bounds(element, graphics.guiWidth(), graphics.guiHeight(), MIC_WIDTH, MIC_HEIGHT);
        if (box.width() <= 0 || box.height() <= 0) return;
        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.translate(box.left(), box.top());
            pose.scale(box.width() / (float) MIC_WIDTH, box.height() / (float) MIC_HEIGHT);
            microphone(graphics, 5, 3, LanVoiceClient.ownSpeaking(),
                    LanVoiceClient.selfMuted() || LanVoiceClient.mode() == LanVoiceClient.Mode.OFF, placement.opacity());
        } finally {
            pose.popMatrix();
        }
    }

    private static void heading(GuiGraphicsExtractor g, Minecraft mc, Component label, int y, int opacity) {
        g.text(mc.font, mc.font.plainSubstrByWidth(label.getString(), BASE_WIDTH - 10),
                5, y + 1, tint(0x88DAF0, opacity), false);
    }

    private static void drawRow(GuiGraphicsExtractor g, Minecraft mc, Row row, int y, int opacity, boolean speaking) {
        int x = 6;
        if (speaking) g.outline(x - 1, y - 1, FACE + 2, FACE + 2, tint(0xFFFFFF, opacity));
        PlayerInfo info = mc.getConnection().getPlayerInfo(row.id());
        if (info != null) PlayerFaceExtractor.extractRenderState(g, info.getSkin(), x, y, FACE, tint(0xFFFFFF, opacity));
        else g.fill(x, y, x + FACE, y + FACE, tint(0x496579, opacity));
        g.text(mc.font, mc.font.plainSubstrByWidth(row.name(), BASE_WIDTH - 25),
                x + FACE + 5, y, tint(0xF4F8FB, opacity), false);
    }

    private static void microphone(GuiGraphicsExtractor g, int x, int y, boolean talking, boolean muted, int opacity) {
        int c = tint(talking ? 0xFFFFFF : 0x8195A0, opacity);
        g.fill(x + 3, y, x + 7, y + 6, c);
        g.fill(x + 1, y + 4, x + 2, y + 8, c);
        g.fill(x + 8, y + 4, x + 9, y + 8, c);
        g.fill(x + 2, y + 7, x + 8, y + 8, c);
        g.fill(x + 4, y + 8, x + 6, y + 11, c);
        if (muted) for (int i = 0; i < 10; i++) g.fill(x + i, y + i, x + i + 1, y + i + 1, tint(0xC48484, opacity));
    }

    private static int tint(int rgb, int opacity) { return (opacity * 255 / 100) << 24 | rgb; }
}
