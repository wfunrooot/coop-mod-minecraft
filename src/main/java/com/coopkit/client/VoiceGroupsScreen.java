package com.coopkit.client;

import java.util.UUID;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

final class VoiceGroupsScreen extends Screen {
    private final Screen parent;
    private int left, top, w, playerIndex, inviteIndex;
    private EditBox name;
    private Button create, invite, leave, nextPlayer, nextInvite, accept, decline;
    private UUID playerId, inviteId;
    private Component status = Component.empty();

    VoiceGroupsScreen(Screen parent) { super(tr("title")); this.parent = parent; }
    private static Component tr(String key, Object... args) { return Component.translatable("coopkit.voice.group." + key, args); }
    private Component fit(Component text, int max) {
        return Component.literal(font.plainSubstrByWidth(text.getString(), Math.max(1, max)));
    }

    @Override protected void init() {
        w = Math.min(310, width - 20);
        left = (width - w) / 2;
        top = Math.max(4, height / 2 - 104);
        int half = (w - 4) / 2;
        String prior = name == null ? "" : name.getValue();
        name = addRenderableWidget(new EditBox(font, left, top + 36, half, 20, tr("name")));
        name.setMaxLength(32);
        name.setValue(prior);
        name.setHint(tr("name"));
        create = addRenderableWidget(Button.builder(tr("create"), b -> report(VoiceGroupClient.create(name.getValue().strip())))
                .bounds(left + half + 4, top + 36, half, 20).build());
        nextPlayer = addRenderableWidget(Button.builder(Component.empty(), b -> { playerIndex++; refresh(); })
                .bounds(left, top + 60, half, 20).build());
        invite = addRenderableWidget(Button.builder(tr("invite"), b -> { if (playerId != null) report(VoiceGroupClient.invite(playerId)); })
                .bounds(left + half + 4, top + 60, half, 20).build());
        nextInvite = addRenderableWidget(Button.builder(Component.empty(), b -> { inviteIndex++; refresh(); })
                .bounds(left, top + 84, w, 20).build());
        accept = addRenderableWidget(Button.builder(tr("accept"), b -> { if (inviteId != null) report(VoiceGroupClient.respond(inviteId, true)); })
                .bounds(left, top + 108, half, 20).build());
        decline = addRenderableWidget(Button.builder(tr("decline"), b -> { if (inviteId != null) report(VoiceGroupClient.respond(inviteId, false)); })
                .bounds(left + half + 4, top + 108, half, 20).build());
        leave = addRenderableWidget(Button.builder(tr("leave"), b -> report(VoiceGroupClient.leave()))
                .bounds(left, top + 181, half, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(left + half + 4, top + 181, half, 20).build());
        refresh();
    }

    private void report(boolean sent) { status = tr(sent ? "requested" : "unavailable"); }
    @Override public void update(net.minecraft.client.DeltaTracker deltaTracker) { refresh(); }
    private void refresh() {
        var snap = VoiceGroupClient.snapshot();
        boolean grouped = snap.name() != null, available = VoiceGroupClient.available();
        name.active = available && !grouped;
        create.active = available && !grouped && !name.getValue().isBlank();
        leave.active = available && grouped;
        var online = OnlinePlayers.list(true).stream()
                .filter(p -> snap.members().stream().noneMatch(m -> m.id().equals(p.getProfile().id()))).toList();
        var p = online.isEmpty() ? null : online.get(Math.floorMod(playerIndex, online.size())).getProfile();
        playerId = p == null ? null : p.id();
        nextPlayer.active = available && grouped && snap.owner() && online.size() > 1;
        invite.active = available && grouped && snap.owner() && p != null;
        nextPlayer.setMessage(fit(p == null ? tr("no_players") : Component.literal(p.name()), nextPlayer.getWidth() - 8));
        var invites = snap.invites();
        var item = invites.isEmpty() ? null : invites.get(Math.floorMod(inviteIndex, invites.size()));
        inviteId = item == null ? null : item.token();
        nextInvite.active = available && invites.size() > 1;
        nextInvite.setMessage(fit(item == null ? tr("no_invites") : tr("offer", item.groupName(), item.inviter()), w - 8));
        accept.active = available && !grouped && item != null;
        decline.active = available && item != null;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        UiTheme.frame(graphics, left - 5, top, left + w + 5, top + 207);
        graphics.centeredText(font, title, width / 2, top + 7, UiTheme.TEXT);
        var s = VoiceGroupClient.snapshot();
        graphics.centeredText(font, fit(s.name() == null ? tr("none") : tr("current", s.name(), s.members().size()), w),
                width / 2, top + 22, UiTheme.TEXT);
        String members = String.join(", ", s.members().stream().map(VoiceGroupClient.Member::name).toList());
        graphics.centeredText(font, fit(Component.literal(members), w), width / 2, top + 131, UiTheme.TEXT);
        graphics.centeredText(font, fit(status, w), width / 2, top + 142, UiTheme.TEXT);
        graphics.centeredText(font, fit(tr("dimensions"), w), width / 2, top + 153, UiTheme.TEXT);
        graphics.centeredText(font, fit(tr("nearby"), w), width / 2, top + 165, UiTheme.TEXT);
        super.extractRenderState(graphics);
    }

    @Override public void onClose() { if (minecraft != null) minecraft.gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
