package com.coopkit.client;

import java.util.prefs.Preferences;

/** A soft floor after input gain: quiet frames are attenuated, never gated. */
final class MicSensitivity {
    private static final Preferences PREFS = Preferences.userNodeForPackage(MicSensitivity.class);
    private static final String KEY = "voice-mic-sensitivity";
    private static final double MAX_THRESHOLD = 0.045;
    private static final double MIN_GAIN = 0.25;
    private static volatile double value = bounded(PREFS.getDouble(KEY, 1));

    private MicSensitivity() {}

    static double value() { return value; }

    static void setValue(double next) {
        if (!Double.isFinite(next)) return;
        value = bounded(next);
        PREFS.putDouble(KEY, value);
    }

    private static double bounded(double next) {
        return Double.isFinite(next) ? Math.clamp(next, 0, 1) : 1;
    }

    static double threshold() { return threshold(value); }

    private static double threshold(double sensitivity) {
        return MAX_THRESHOLD * (1 - sensitivity) * (1 - sensitivity);
    }

    static final class Processor {
        private double gain = 1;
        private volatile double inputLevel;

        double inputLevel() { return inputLevel; }

        void apply(short[] frame) {
            apply(frame, value);
        }

        void apply(short[] frame, double sensitivity) {
            if (frame.length == 0) return;
            long energy = 0;
            for (short sample : frame) energy += sample * sample;
            double rms = Math.sqrt((double) energy / frame.length) / 32768.0;
            inputLevel += (rms - inputLevel) * (rms > inputLevel ? 0.7 : 0.2);

            double threshold = threshold(bounded(sensitivity));
            if (threshold == 0) {
                gain = 1;
                return;
            }
            double ratio = Math.min(1, rms / threshold);
            double target = MIN_GAIN + (1 - MIN_GAIN) * ratio * ratio * (3 - 2 * ratio);
            double prev = gain;
            // A voiced onset opens immediately; the quiet floor settles over roughly 200 ms.
            gain += (target - gain) * (target > gain ? 1 : 0.12);
            if (gain == 1 && prev == 1) return;
            for (int i = 0; i < frame.length; i++) {
                double smooth = prev + (gain - prev) * ((i + 1.0) / frame.length);
                frame[i] = (short) Math.round(frame[i] * smooth);
            }
        }
    }
}
