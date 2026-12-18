package com.coopkit.voice;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import io.netty.handler.codec.DecoderException;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.Identifier;

public final class VoiceGroupPackets {
    public static final int MAX_NAME = 32, MAX_MEMBERS = 8, MAX_INVITES = 4;
    private VoiceGroupPackets() {}
    public record Member(UUID id, String name) {}
    public record Invite(UUID token, String groupName, String inviter) {}
    public enum Op { SYNC, CREATE, INVITE, ACCEPT, DECLINE, LEAVE }

    public record Action(Op op, String name, UUID id) implements CustomPacketPayload {
        public static final Type<Action> TYPE = VoiceGroupPackets.type("voice_group_action_v1");
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of((buf, a) -> {
            buf.writeByte(a.op.ordinal());
            switch (a.op) {
                case CREATE -> buf.writeUtf(a.name, MAX_NAME);
                case INVITE, ACCEPT, DECLINE -> buf.writeUUID(a.id);
                default -> {}
            }
        }, buf -> {
            int code = buf.readUnsignedByte();
            if (code >= Op.values().length) throw new DecoderException("Invalid voice group action");
            Op op = Op.values()[code];
            Action a = switch (op) {
                case CREATE -> new Action(op, buf.readUtf(MAX_NAME), null);
                case INVITE, ACCEPT, DECLINE -> new Action(op, null, buf.readUUID());
                default -> new Action(op, null, null);
            };
            if (buf.isReadable()) throw new DecoderException("Unexpected voice group action bytes");
            return a;
        });
        @Override public Type<Action> type() { return TYPE; }
    }

    public record State(String name, boolean owner, List<Member> members, List<Invite> invites)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = VoiceGroupPackets.type("voice_group_state_v1");
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of((buf, s) -> {
            buf.writeBoolean(s.name != null);
            if (s.name != null) {
                buf.writeUtf(s.name, MAX_NAME);
                buf.writeBoolean(s.owner);
                buf.writeByte(s.members.size());
                for (var m : s.members) { buf.writeUUID(m.id); buf.writeUtf(m.name, 64); }
            }
            buf.writeByte(s.invites.size());
            for (var i : s.invites) {
                buf.writeUUID(i.token);
                buf.writeUtf(i.groupName, MAX_NAME);
                buf.writeUtf(i.inviter, 64);
            }
        }, buf -> {
            String name = null;
            boolean owner = false;
            var members = new ArrayList<Member>();
            var invites = new ArrayList<Invite>();
            if (buf.readBoolean()) {
                name = buf.readUtf(MAX_NAME);
                owner = buf.readBoolean();
                int n = count(buf, MAX_MEMBERS);
                for (int j = 0; j < n; j++) members.add(new Member(buf.readUUID(), buf.readUtf(64)));
            }
            int n = count(buf, MAX_INVITES);
            for (int j = 0; j < n; j++)
                invites.add(new Invite(buf.readUUID(), buf.readUtf(MAX_NAME), buf.readUtf(64)));
            if (buf.isReadable()) throw new DecoderException("Unexpected voice group state bytes");
            return new State(name, owner, members, invites);
        });
        public State { members = List.copyOf(members); invites = List.copyOf(invites); }
        @Override public Type<State> type() { return TYPE; }
    }

    private static int count(RegistryFriendlyByteBuf buf, int max) {
        int n = buf.readUnsignedByte();
        if (n > max) throw new DecoderException("Voice group list too large");
        return n;
    }

    private static <T extends CustomPacketPayload> Type<T> type(String path) {
        return new Type<>(Identifier.fromNamespaceAndPath("coopkit", path));
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Action.TYPE, Action.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
    }
}
