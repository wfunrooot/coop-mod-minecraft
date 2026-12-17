package com.coopkit.voice;

import io.netty.handler.codec.DecoderException;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class LanVoicePackets {
    private static final int FRAME_BYTES = LanVoicePolicy.FRAME_BYTES;
    private LanVoicePackets() {}

    public static void registerTypes() {
        PayloadTypeRegistry.serverboundPlay().register(Subscribe.TYPE, Subscribe.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Up.TYPE, Up.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Down.TYPE, Down.CODEC);
    }

    public record Subscribe(boolean enabled) implements CustomPacketPayload {
        public static final Type<Subscribe> TYPE = id("lan_voice_subscribe_v1");
        public static final StreamCodec<RegistryFriendlyByteBuf, Subscribe> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeBoolean(packet.enabled), buf -> {
                    checkLength(buf, 1);
                    return new Subscribe(buf.readBoolean());
                });
        @Override public Type<Subscribe> type() { return TYPE; }
    }

    public record Up(byte[] audio) implements CustomPacketPayload {
        public Up { audio = copyFrame(audio); }
        @Override public byte[] audio() { return audio.clone(); }
        public static final Type<Up> TYPE = id("lan_voice_up_v1");
        public static final StreamCodec<RegistryFriendlyByteBuf, Up> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeBytes(packet.audio), buf -> new Up(readFrame(buf)));
        @Override public Type<Up> type() { return TYPE; }
    }

    public record Down(UUID speaker, byte[] audio) implements CustomPacketPayload {
        public Down { Objects.requireNonNull(speaker); audio = copyFrame(audio); }
        @Override public byte[] audio() { return audio.clone(); }
        public static final Type<Down> TYPE = id("lan_voice_down_v1");
        public static final StreamCodec<RegistryFriendlyByteBuf, Down> CODEC = StreamCodec.of(
                (buf, packet) -> { buf.writeUUID(packet.speaker); buf.writeBytes(packet.audio); }, buf -> {
                    checkLength(buf, 16 + FRAME_BYTES);
                    return new Down(buf.readUUID(), readFrame(buf));
                });
        @Override public Type<Down> type() { return TYPE; }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("coopkit", path));
    }

    private static void checkLength(RegistryFriendlyByteBuf buf, int size) {
        if (buf.readableBytes() != size) throw new DecoderException("Invalid CoopKit voice payload size");
    }

    private static byte[] readFrame(RegistryFriendlyByteBuf buf) {
        checkLength(buf, FRAME_BYTES);
        byte[] frame = new byte[FRAME_BYTES];
        buf.readBytes(frame);
        return frame;
    }

    private static byte[] copyFrame(byte[] frame) {
        if (frame == null || frame.length != FRAME_BYTES) throw new IllegalArgumentException("Invalid CoopKit voice frame size");
        return frame.clone();
    }
}
