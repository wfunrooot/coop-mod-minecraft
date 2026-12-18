package com.coopkit.voice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Server-thread ephemeral groups with target-bound invitations. */
public final class LanVoiceGroups {
    private static final long TTL = 60_000_000_000L, COOLDOWN = 350_000_000L;
    private static final Map<MinecraftServer, Session> SERVERS = new HashMap<>();
    private LanVoiceGroups() {}

    private static final class Group {
        final UUID owner;
        final String name;
        final Map<UUID, String> members = new LinkedHashMap<>();
        Group(ServerPlayer p, String n) {
            owner = p.getUUID();
            name = n;
            members.put(owner, p.getGameProfile().name());
        }
    }

    private record Pending(UUID target, Group group, long expires) {}

    private static final class Session {
        final Map<UUID, Group> membership = new HashMap<>();
        final Map<UUID, Pending> invites = new LinkedHashMap<>();
        final Map<UUID, Long> last = new HashMap<>();
        int ticks;
    }

    public static void register() {
        VoiceGroupPackets.register();
        ServerPlayNetworking.registerGlobalReceiver(VoiceGroupPackets.Action.TYPE,
                (packet, context) -> act(context.server(), context.player(), packet));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> {
            var s = SERVERS.get(server);
            if (s == null) return;
            var id = handler.getPlayer().getUUID();
            var current = server.getPlayerList().getPlayer(id);
            if (current != null && current.connection != handler) return;
            leave(s, id);
            s.last.remove(id);
            refresh(server, s);
        }));
        ServerLifecycleEvents.SERVER_STOPPED.register(SERVERS::remove);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var s = SERVERS.get(server);
            if (s != null && !s.invites.isEmpty() && ++s.ticks % 20 == 0 && expire(s)) refresh(server, s);
        });
    }

    public static boolean sameGroup(MinecraftServer server, ServerPlayer a, ServerPlayer b) {
        var s = SERVERS.get(server);
        if (s == null) return false;
        var group = s.membership.get(a.getUUID());
        return group != null && group == s.membership.get(b.getUUID());
    }

    private static boolean expire(Session s) {
        long now = System.nanoTime();
        return s.invites.values().removeIf(p -> now - p.expires >= 0);
    }

    private static void leave(Session s, UUID id) {
        var group = s.membership.remove(id);
        s.invites.values().removeIf(p -> p.target.equals(id));
        if (group == null) return;
        group.members.remove(id);
        if (!group.owner.equals(id)) return;
        for (var member : group.members.keySet()) s.membership.remove(member);
        s.invites.values().removeIf(p -> p.group == group);
    }

    private static void act(MinecraftServer server, ServerPlayer p, VoiceGroupPackets.Action cmd) {
        var id = p.getUUID();
        if (!canSend(p) || server.getPlayerList().getPlayer(id) != p) return;
        var s = SERVERS.computeIfAbsent(server, ignored -> new Session());
        var group = s.membership.get(id);
        if (cmd.op() == VoiceGroupPackets.Op.LEAVE) {
            leave(s, id);
            refresh(server, s);
            return;
        }
        if (cmd.op() == VoiceGroupPackets.Op.SYNC) {
            send(p, s);
            return;
        }
        long now = System.nanoTime();
        Long prev = s.last.get(id);
        if (prev != null && now - prev < COOLDOWN) return;
        s.last.put(id, now);
        if (expire(s)) refresh(server, s);

        switch (cmd.op()) {
            case SYNC, LEAVE -> { return; }
            case CREATE -> {
                String name = cmd.name().strip();
                if (group == null && !name.isBlank() && name.codePoints().noneMatch(c ->
                        Character.isISOControl(c) || c == 0xA7 || Character.getType(c) == Character.FORMAT)) {
                    s.membership.put(id, new Group(p, name));
                    s.invites.values().removeIf(i -> i.target.equals(id));
                }
            }
            case INVITE -> {
                var target = server.getPlayerList().getPlayer(cmd.id());
                if (group != null && group.owner.equals(id) && group.members.size() < VoiceGroupPackets.MAX_MEMBERS
                        && target != null && !cmd.id().equals(id)
                        && !s.membership.containsKey(cmd.id()) && canSend(target)) {
                    long count = s.invites.values().stream().filter(i -> i.target.equals(cmd.id())).count();
                    boolean duplicate = s.invites.values().stream().anyMatch(i -> i.target.equals(cmd.id()) && i.group == group);
                    if (count < VoiceGroupPackets.MAX_INVITES && !duplicate)
                        s.invites.put(UUID.randomUUID(), new Pending(cmd.id(), group, now + TTL));
                }
            }
            case ACCEPT, DECLINE -> {
                var invite = s.invites.get(cmd.id());
                if (invite != null && invite.target.equals(id)) {
                    s.invites.remove(cmd.id());
                    if (cmd.op() == VoiceGroupPackets.Op.ACCEPT && group == null
                            && s.membership.get(invite.group.owner) == invite.group
                            && invite.group.members.size() < VoiceGroupPackets.MAX_MEMBERS) {
                        invite.group.members.put(id, p.getGameProfile().name());
                        s.membership.put(id, invite.group);
                        s.invites.values().removeIf(i -> i.target.equals(id));
                    }
                }
            }
        }
        refresh(server, s);
    }

    private static boolean canSend(ServerPlayer p) {
        return ServerPlayNetworking.canSend(p, VoiceGroupPackets.State.TYPE);
    }

    private static void refresh(MinecraftServer server, Session s) {
        for (var p : server.getPlayerList().getPlayers()) if (canSend(p)) send(p, s);
    }

    private static void send(ServerPlayer p, Session s) {
        var id = p.getUUID();
        var group = s.membership.get(id);
        var invites = new ArrayList<VoiceGroupPackets.Invite>();
        for (var e : s.invites.entrySet()) if (e.getValue().target.equals(id)) {
            var g = e.getValue().group;
            invites.add(new VoiceGroupPackets.Invite(e.getKey(), g.name, g.members.get(g.owner)));
        }
        var members = group == null ? List.<VoiceGroupPackets.Member>of() : group.members.entrySet().stream()
                .map(e -> new VoiceGroupPackets.Member(e.getKey(), e.getValue())).toList();
        ServerPlayNetworking.send(p, new VoiceGroupPackets.State(group == null ? null : group.name,
                group != null && group.owner.equals(id), members, invites));
    }
}
