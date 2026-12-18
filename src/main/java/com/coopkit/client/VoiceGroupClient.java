package com.coopkit.client;

import com.coopkit.voice.VoiceGroupPackets;
import com.coopkit.voice.VoiceGroupPackets.Op;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

final class VoiceGroupClient {
    record Snapshot(String name, boolean owner, List<Member> members, List<Invite> invites) {}
    record Member(UUID id, String name) {}
    record Invite(UUID token, String groupName, String inviter) {}
    private static final Snapshot EMPTY = new Snapshot(null, false, List.of(), List.of());
    private static Snapshot current = EMPTY;
    private VoiceGroupClient() {}

    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(VoiceGroupPackets.State.TYPE, (s, ctx) ->
                current = new Snapshot(s.name(), s.owner(),
                        s.members().stream().map(m -> new Member(m.id(), m.name())).toList(),
                        s.invites().stream().map(i -> new Invite(i.token(), i.groupName(), i.inviter())).toList()));
        ClientPlayConnectionEvents.JOIN.register((h, s, c) -> c.execute(() -> {
            current = EMPTY;
            send(Op.SYNC, null, null);
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> c.execute(() -> current = EMPTY));
    }

    static Snapshot snapshot() { return current; }

    static boolean available() {
        return !LanVoiceClient.externalInstalled() && Minecraft.getInstance().getConnection() != null
                && ClientPlayNetworking.canSend(VoiceGroupPackets.Action.TYPE);
    }

    static boolean create(String name) {
        return name != null && !name.isBlank() && name.length() <= VoiceGroupPackets.MAX_NAME
                && send(Op.CREATE, name, null);
    }

    static boolean invite(UUID id) { return id != null && send(Op.INVITE, null, id); }
    static boolean respond(UUID token, boolean accept) {
        return token != null && send(accept ? Op.ACCEPT : Op.DECLINE, null, token);
    }
    static boolean leave() { return send(Op.LEAVE, null, null); }

    private static boolean send(Op op, String name, UUID id) {
        if (!available()) return false;
        ClientPlayNetworking.send(new VoiceGroupPackets.Action(op, name, id));
        return true;
    }
}
