package com.coopkit.client;

import java.util.Arrays;
import java.util.prefs.Preferences;

/** Optional RMS gate. When enabled it buffers exactly one 20 ms frame for speech onset. */
final class MicNoiseGate {
    static final double MAX_THRESHOLD = 0.10;
    private static final String KEY = "voice-mic-noise-gate";
    private static final Preferences PREFS = Preferences.userNodeForPackage(MicNoiseGate.class);
    private static volatile double value = bounded(PREFS.getDouble(KEY, 0));

    private MicNoiseGate() {}
    static double value() { return value; }
    static double threshold() { return value * MAX_THRESHOLD; }
    static void setValue(double next) {
        if (!Double.isFinite(next)) return;
        value = bounded(next);
        if (value == 0) PREFS.remove(KEY);
        else PREFS.putDouble(KEY, value);
    }
    private static double bounded(double x) { return Double.isFinite(x) ? Math.clamp(x, 0, 1) : 0; }

    static double rms(short[] samples) {
        if (samples.length == 0) return 0;
        long energy = 0;
        for (short sample : samples) energy += sample * sample;
        return Math.sqrt((double) energy / samples.length) / 32768.0;
    }

    static final class Processor {
        private static final int HOLD_FRAMES = 8; // 160 ms
        private final short[] previous;
        private final short[] output;
        private boolean open;
        private boolean primed;
        private int hold;

        Processor(int samples) {
            previous = new short[samples];
            output = new short[samples];
        }

        boolean open() { return open; }

        short[] apply(short[] frame, double level, double threshold) {
            if (threshold <= 0) {
                open = false;
                hold = 0;
                // Clear even if the gate was already closed; a bypass toggle never leaks prior PCM.
                if (primed) Arrays.fill(previous, (short) 0);
                primed = false;
                return frame;
            }
            primed = true;
            boolean wasOpen = open;
            if (level >= threshold || open && level >= threshold * 0.65) {
                open = true;
                hold = HOLD_FRAMES;
            } else if (hold > 0) {
                hold--;
            } else {
                open = false;
            }
            if (open || wasOpen) System.arraycopy(previous, 0, output, 0, frame.length);
            else Arrays.fill(output, (short) 0);
            System.arraycopy(frame, 0, previous, 0, frame.length);
            return output;
        }
    }
}
