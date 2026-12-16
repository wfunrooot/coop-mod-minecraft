package com.coopkit.map;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.material.MapColor;
import java.util.Arrays;

/** One vanilla map palette entry per surface column, or the original 4x4 preview. */
public final class SharedMapChunk {
    public static final int SIDE = 16;
    public static final int COLOR_COUNT = SIDE * SIDE;
    private static final int LEGACY_SIDE = 4;
    private static final int[] PALETTE = new int[256];

    static {
        for (int i = 0; i < PALETTE.length; i++) {
            int abgr = MapColor.getColorFromPackedId(i);
            PALETTE[i] = abgr == 0 ? 0xFF20242A : swapRedBlue(abgr);
        }
    }

    private final int x;
    private final int z;
    private final byte[] pixels;
    private final int[] preview;

    public SharedMapChunk(int x, int z, byte[] pixels) {
        if (pixels.length != COLOR_COUNT) throw new IllegalArgumentException("Invalid detailed tile size");
        this.x = x;
        this.z = z;
        this.pixels = pixels;
        this.preview = null;
    }

    private SharedMapChunk(int x, int z, int[] preview) {
        this.x = x;
        this.z = z;
        this.pixels = null;
        this.preview = preview;
    }

    static SharedMapChunk fromLegacy(int x, int z, int[] preview) {
        return preview.length == LEGACY_SIDE * LEGACY_SIDE ? new SharedMapChunk(x, z, preview) : null;
    }

    public int x() { return x; }
    public int z() { return z; }
    public boolean detailed() { return pixels != null; }
    byte[] pixels() { return pixels; }
    int[] preview() { return preview; }

    public boolean samePixels(SharedMapChunk other) {
        return other != null && Arrays.equals(pixels, other.pixels) && Arrays.equals(preview, other.preview);
    }

    public int color(int localX, int localZ) {
        if (detailed()) return PALETTE[Byte.toUnsignedInt(pixels[localZ * SIDE + localX])];
        return preview[(localZ / LEGACY_SIDE) * LEGACY_SIDE + localX / LEGACY_SIDE];
    }

    public static int swapRedBlue(int color) {
        return (color & 0xFF00FF00) | ((color & 0xFF0000) >>> 16) | ((color & 0xFF) << 16);
    }

    public long key() { return key(x, z); }

    public static long key(int x, int z) {
        return Integer.toUnsignedLong(x) | ((long) z << 32);
    }

    public void write(FriendlyByteBuf buf, boolean modern) {
        buf.writeInt(x);
        buf.writeInt(z);
        if (modern) {
            buf.writeBoolean(detailed());
            if (detailed()) {
                buf.writeBytes(pixels);
                return;
            }
        }
        for (int z = 2; z < SIDE; z += LEGACY_SIDE) {
            for (int x = 2; x < SIDE; x += LEGACY_SIDE) buf.writeInt(color(x, z));
        }
    }

    public static SharedMapChunk read(FriendlyByteBuf buf, boolean modern) {
        int x = buf.readInt();
        int z = buf.readInt();
        if (modern && buf.readBoolean()) {
            byte[] pixels = new byte[COLOR_COUNT];
            buf.readBytes(pixels);
            return new SharedMapChunk(x, z, pixels);
        }
        int[] preview = new int[LEGACY_SIDE * LEGACY_SIDE];
        for (int i = 0; i < preview.length; i++) preview[i] = buf.readInt();
        return new SharedMapChunk(x, z, preview);
    }
}
