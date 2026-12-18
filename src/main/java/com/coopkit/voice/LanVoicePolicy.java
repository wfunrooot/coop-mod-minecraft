package com.coopkit.voice;

/** 20 ms frames, 16 kHz mono. G.711 μ-law companding, no native codec dependency. */
public final class LanVoicePolicy {
    public static final int SAMPLE_RATE = 16_000;
    public static final int FRAME_SAMPLES = 320;
    public static final int FRAME_BYTES = FRAME_SAMPLES;
    public static final int RADIUS_BLOCKS = 48;
    private static final int BIAS = 0x84;
    private static final int CLIP = 32635;
    private LanVoicePolicy() {}

    public static boolean nearby(boolean sameDimension, double distanceSquared) {
        return sameDimension && distanceSquared <= RADIUS_BLOCKS * RADIUS_BLOCKS;
    }

    public static byte encode(short sample) {
        int value = sample;
        int sign = value < 0 ? 0x80 : 0;
        int biased = Math.min(Math.abs(value), CLIP) + BIAS;
        int exponent = 24 - Integer.numberOfLeadingZeros(biased);
        int mantissa = (biased >>> (exponent + 3)) & 0x0F;
        return (byte) ~(sign | (exponent << 4) | mantissa);
    }

    public static short decode(byte sample) {
        int bits = ~sample & 0xFF;
        int magnitude = (((bits & 0x0F) << 3) + BIAS) << ((bits >>> 4) & 7);
        return (short) ((bits & 0x80) == 0 ? magnitude - BIAS : BIAS - magnitude);
    }
}
