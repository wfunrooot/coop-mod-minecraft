package com.coopkit.net;

import com.coopkit.CoopKit;
import io.netty.handler.codec.DecoderException;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Versioned, independent channels so old clients can still use the existing map and waypoints. */
public final class PingPayloads {
    public static final int RANGE = 2048;
    public static final long COOLDOWN = TimeUnit.SECONDS.toNanos(2);
    public static final long LIFETIME = TimeUnit.SECONDS.toNanos(8);

    public enum Kind { HERE, DANGER }

    private PingPayloads() {}

    public record Request(Identifier dimension, BlockPos position, Kind kind) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("map_ping_request_v1"));
        public static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeUtf(packet.dimension.toString(), 256);
                    buf.writeBlockPos(packet.position);
                    writeKind(buf, packet.kind);
                },
                buf -> new Request(Identifier.parse(buf.readUtf(256)), buf.readBlockPos(), readKind(buf)));

        @Override public Type<Request> type() { return TYPE; }
    }

    public record Marker(UUID sender, String name, Identifier dimension, BlockPos position, Kind kind)
            implements CustomPacketPayload {
        public static final Type<Marker> TYPE = new Type<>(id("map_ping_v1"));
        public static final StreamCodec<FriendlyByteBuf, Marker> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeUUID(packet.sender);
                    buf.writeUtf(packet.name, 64);
                    buf.writeUtf(packet.dimension.toString(), 256);
                    buf.writeBlockPos(packet.position);
                    writeKind(buf, packet.kind);
                },
                buf -> new Marker(buf.readUUID(), buf.readUtf(64), Identifier.parse(buf.readUtf(256)),
                        buf.readBlockPos(), readKind(buf)));

        @Override public Type<Marker> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Marker.TYPE, Marker.CODEC);
    }

    public static boolean inRange(BlockPos from, BlockPos to) {
        return Math.abs((long) from.getX() - to.getX()) <= RANGE
                && Math.abs((long) from.getZ() - to.getZ()) <= RANGE;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(CoopKit.MODID, path);
    }

    private static void writeKind(FriendlyByteBuf buf, Kind kind) {
        buf.writeByte(kind == Kind.HERE ? 0 : 1);
    }

    private static Kind readKind(FriendlyByteBuf buf) {
        return switch (buf.readUnsignedByte()) {
            case 0 -> Kind.HERE;
            case 1 -> Kind.DANGER;
            default -> throw new DecoderException("Invalid map ping kind");
        };
    }
}
