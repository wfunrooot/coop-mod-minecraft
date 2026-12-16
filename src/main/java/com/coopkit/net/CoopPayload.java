package com.coopkit.net;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Bridges the CoopKit packet formats to Fabric's typed play payloads. */
public record CoopPayload(Type<CoopPayload> type, byte[] bytes) implements CustomPacketPayload {
    public static void register(PayloadTypeRegistry<RegistryFriendlyByteBuf> registry, Identifier id, int limit) {
        Type<CoopPayload> type = new Type<>(id);
        registry.register(type, StreamCodec.of(
                (buf, packet) -> buf.writeByteArray(packet.bytes),
                buf -> new CoopPayload(type, buf.readByteArray(limit))));
    }

    public static FriendlyByteBuf buffer() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    public static CoopPayload take(Identifier id, FriendlyByteBuf buf) {
        try {
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            return new CoopPayload(new Type<>(id), bytes);
        } finally {
            buf.release();
        }
    }

    public FriendlyByteBuf read() {
        return new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
    }
}
