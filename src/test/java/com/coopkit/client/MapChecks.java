package com.coopkit.client;

import com.coopkit.map.SharedMapChunk;
import com.coopkit.map.SharedMapData;
import com.coopkit.net.PingPayloads;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.MapColor;

import java.util.UUID;

public final class MapChecks {
    private static final Identifier DIMENSION = Identifier.fromNamespaceAndPath("minecraft", "overworld");

    public static void main(String[] args) {
        checkProjection();
        checkTiles();
        checkPings();
        checkPersonalization();
        checkGroups();
        checkVoice();
        MicSensitivityChecks.main(args);
        MicNoiseGateChecks.main(args);
        MicDenoiseChecks.run();
        System.out.println("CoopKit map checks passed");
    }

    private static void checkPersonalization() {
        var square = MapWaypointStyle.Icon.SQUARE;
        var defaults = new MapWaypointStyle(100, 100, true, square);
        require(MapWaypointStyle.parse("125,70,false", defaults)
                .equals(new MapWaypointStyle(125, 70, false, square)), "Legacy appearance keeps its values");
        require(MapWaypointStyle.parse("125,70,false,HOME", defaults).icon() == MapWaypointStyle.Icon.HOME,
                "Stored icon round trips");
        require(MapWaypointStyle.parse("125,70,false,NEW_ICON", defaults).icon() == square,
                "An unsupported icon falls back without losing appearance");
        require(MapWaypointStyle.parse("broken", defaults).equals(defaults), "Malformed appearance uses defaults");
        require(WaypointFavorites.parse("2,1,2, -1,0, ,bad, 3").equals(java.util.Set.of(1, 2, 3)),
                "Favorites store only distinct, valid IDs");
    }

    private static void checkVoice() {
        require(com.coopkit.voice.LanVoicePolicy.FRAME_SAMPLES * 50 == com.coopkit.voice.LanVoicePolicy.SAMPLE_RATE,
                "Voice samples match the 20 ms frame duration");
        require((com.coopkit.voice.LanVoicePolicy.encode((short) 0) & 255) == 0xFF, "Voice silence encodes correctly");
        int last = Short.MIN_VALUE;
        for (int pcm = Short.MIN_VALUE; pcm <= Short.MAX_VALUE; pcm++) {
            int recovered = com.coopkit.voice.LanVoicePolicy.decode(com.coopkit.voice.LanVoicePolicy.encode((short) pcm));
            require(recovered >= last && Math.abs(recovered - pcm) <= 644, "Voice round trip preserves speech sample order");
            last = recovered;
        }
        byte[] source = new byte[960 * 2];
        for (int i = 0; i < source.length; i += 2) {
            source[i] = 0x34;
            source[i + 1] = 0x12;
        }
        byte[] audio = LanVoiceAudio.compress(source, 960);
        require(audio.length == 320, "48 kHz device frame compresses to 320 bytes");
        byte[] constant = new byte[640];
        for (int i = 0; i < constant.length; i += 2) {
            constant[i] = (byte) 20_000;
            constant[i + 1] = (byte) (20_000 >> 8);
        }
        byte[] gain = LanVoiceAudio.compress(constant, 320, 1, 2);
        byte[] muted = LanVoiceAudio.compress(constant, 320, 1, 0);
        require((gain[0] & 255) == 0x80 && (muted[0] & 255) == 0xFF,
                "Microphone gain clips positive PCM without wrap and zero encodes silence");
        int[] weighted = new int[320];
        LanVoiceAudio.mixSpeaker(weighted, gain, 0.5);
        require(weighted[0] == 16062, "Incoming speaker gain is applied before global playback volume");
        LanVoiceAudio.mixSpeaker(weighted, gain, 0);
        require(weighted[0] == 16062, "An individually muted speaker contributes no samples");
        int[] mix = new int[audio.length];
        for (int i = 0; i < audio.length; i++) mix[i] = com.coopkit.voice.LanVoicePolicy.decode(audio[i]);
        byte[] output = new byte[882 * 2];
        LanVoiceAudio.toDeviceFrame(mix, 1, output, 882);
        for (int i = 0; i < output.length; i += 2)
            require((short)((output[i] & 255) | ((output[i + 1] & 255) << 8)) == mix[0],
                    "Device interpolation and PCM byte order");
        byte[] stereo = new byte[960 * 4];
        for (int i = 0; i < 960; ++i) {
            stereo[i * 4] = 0x34;
            stereo[i * 4 + 1] = 0x12;
            stereo[i * 4 + 2] = 0x34;
            stereo[i * 4 + 3] = 0x12;
        }
        require(java.util.Arrays.equals(audio, LanVoiceAudio.compress(stereo, 960, 2)), "Equal stereo channels preserve the mono signal");
        byte[] attenuated = new byte[882 * 4];
        LanVoiceAudio.toDeviceFrame(mix, 1, attenuated, 882, 2, 0.5);
        for (int i = 0; i < attenuated.length; i += 2)
            require((short)((attenuated[i] & 255) | ((attenuated[i + 1] & 255) << 8)) == (int)Math.round(mix[0] * 0.5),
                    "Gain applies equally to both playback channels");
        require(com.coopkit.voice.LanVoicePolicy.nearby(true, 48 * 48)
                && !com.coopkit.voice.LanVoicePolicy.nearby(true, 49 * 49)
                && !com.coopkit.voice.LanVoicePolicy.nearby(false, 0), "Proximity ends at 48 blocks and requires the same dimension");
        var p = new com.coopkit.voice.LanVoicePackets.Down(UUID.randomUUID(), audio);
        byte encoded = audio[0];
        audio[0] = 0;
        require(p.audio()[0] == encoded, "Voice relay frame is immutable");
    }

    private static void checkGroups() {
        var ids = new java.util.HashSet<>(java.util.Set.of(2, 7));
        var home = new WaypointGroups.Group(UUID.randomUUID(), "Дома друзей • 🏠", 0x125ACC, ids);
        ids.clear();
        var farms = new WaypointGroups.Group(UUID.randomUUID(), "Фермы", 0, java.util.Set.of(7));
        var list = java.util.List.of(home, farms);
        String encoded = WaypointGroups.encode(list);
        require(WaypointGroups.decode(encoded).equals(list), "Groups keep names, colors, order and overlapping membership");
        require(home.ids().size() == 2, "Group retains a snapshot of its membership");
        require(WaypointGroups.decode("[{}, 17, " + encoded.substring(1)).equals(list), "Malformed group entries are skipped");
        require(WaypointGroups.decode("{broken").isEmpty(), "Malformed scope recovers as empty");
        require(WaypointGroups.parseColor("#00aBff") == 0x00ABFF && WaypointGroups.parseColor("000000") == 0,
                "HEX colors parse, including black");
        require(WaypointGroups.parseColor("#xxyyzz") == -1 && WaypointGroups.parseColor("abc") == -1,
                "Invalid HEX colors rejected");
        require(WaypointGroups.colorText(0x0000C5).equals("#0000C5"), "HEX formatting keeps leading zeroes");
    }

    private static void checkProjection() {
        for (int yaw : new int[]{0, 90, 180, -90}) {
            double radians = Math.toRadians(yaw);
            MapView view = new MapView(0, 0, 100, 100, -128, -256, 1, yaw, true);
            double x = -128 - 10 * Math.sin(radians);
            double z = -256 + 10 * Math.cos(radians);
            require(view.screenX(x, z) == 50 && view.screenY(x, z) == 40, "Forward is up at yaw " + yaw);
        }
        MapView view = new MapView(0, 0, 100, 100, -128, -256, 2, 45, true);
        double x = view.x() + view.worldDx(12, -16);
        double z = view.z() + view.worldDz(12, -16);
        require(view.screenX(x, z) == 62 && view.screenY(x, z) == 34, "Dragging uses the inverse rotation");
    }

    private static void checkTiles() {
        int[] oldColors = new int[16];
        oldColors[15] = 0xFF123456;
        CompoundTag oldTile = new CompoundTag();
        oldTile.putInt("x", -2);
        oldTile.putInt("z", 3);
        oldTile.putIntArray("colors", oldColors);
        ListTag oldTiles = new ListTag();
        oldTiles.add(oldTile);
        CompoundTag dimension = new CompoundTag();
        dimension.putString("id", DIMENSION.toString());
        dimension.put("chunks", oldTiles);
        ListTag dimensions = new ListTag();
        dimensions.add(dimension);
        CompoundTag oldSave = new CompoundTag();
        oldSave.put("dimensions", dimensions);

        SharedMapData data = SharedMapData.load(oldSave);
        SharedMapChunk preview = data.getChunk(DIMENSION, -2, 3);
        require(!preview.detailed() && preview.color(15, 15) == oldColors[15], "1.5.0 preview survives loading");
        require(roundTrip(preview, true).color(15, 15) == oldColors[15], "The modern channel carries old previews");
        preview = SharedMapData.load(data.save(new CompoundTag())).getChunk(DIMENSION, -2, 3);
        require(!preview.detailed() && preview.color(15, 15) == oldColors[15], "The save keeps untouched old tiles");

        byte[] palette = new byte[256];
        palette[17] = MapColor.GRASS.getPackedId(MapColor.Brightness.HIGH);
        palette[18] = MapColor.WATER.getPackedId(MapColor.Brightness.NORMAL);
        SharedMapChunk detail = new SharedMapChunk(-2, 3, palette);
        data.put(DIMENSION, detail);
        require(data.chunks(DIMENSION).size() == 1, "An upgrade replaces the old tile");
        SharedMapChunk reloaded = SharedMapData.load(data.save(new CompoundTag())).getChunk(DIMENSION, -2, 3);
        require(reloaded.detailed() && reloaded.color(1, 1) != reloaded.color(2, 1), "Adjacent blocks retain separate colors");
        require(reloaded.x() == -2 && reloaded.z() == 3, "Chunk coordinates survive the round trip");
        require(roundTrip(reloaded, true).color(1, 1) == detail.color(1, 1), "The modern packet keeps detail");
        require(roundTrip(reloaded, false).color(0, 0) == detail.color(2, 2), "The old packet receives a downsample");
    }

    private static SharedMapChunk roundTrip(SharedMapChunk tile, boolean modern) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            tile.write(buffer, modern);
            SharedMapChunk received = SharedMapChunk.read(buffer, modern);
            require(!buffer.isReadable(), "The whole map tile packet is consumed");
            return received;
        } finally {
            buffer.release();
        }
    }

    private static void checkPings() {
        BlockPos at = new BlockPos(-512, 64, 900);
        require(PingPayloads.inRange(at, at.offset(2048, 0, -2048)), "Ping boundary inclusive");
        require(!PingPayloads.inRange(at, at.offset(2049, 0, 0)), "Remote pings rejected");
        for (var kind : PingPayloads.Kind.values()) {
            var request = new PingPayloads.Request(DIMENSION, at, kind);
            var marker = new PingPayloads.Marker(UUID.randomUUID(), "Player", DIMENSION, at, kind);
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                PingPayloads.Request.CODEC.encode(buffer, request);
                require(request.equals(PingPayloads.Request.CODEC.decode(buffer)) && !buffer.isReadable(), "Ping request round trip");
                buffer.clear();
                PingPayloads.Marker.CODEC.encode(buffer, marker);
                require(marker.equals(PingPayloads.Marker.CODEC.decode(buffer)) && !buffer.isReadable(), "Ping marker round trip");
                buffer.clear();
                PingPayloads.Request.CODEC.encode(buffer, request);
                buffer.setByte(buffer.writerIndex() - 1, 2);
                try {
                    PingPayloads.Request.CODEC.decode(buffer);
                    throw new AssertionError("Invalid ping kind accepted");
                } catch (DecoderException expected) { }
            } finally {
                buffer.release();
            }
        }
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
