package com.coopkit.client;

import java.util.Arrays;
import java.util.prefs.Preferences;

/** Local, conservative spectral subtraction; one frame in and one frame out. */
final class MicDenoise {
    private static final String KEY = "voice-mic-denoise";
    private static final Preferences PREFS = Preferences.userNodeForPackage(MicDenoise.class);
    private static volatile double value = bounded(PREFS.getDouble(KEY, 0));

    private MicDenoise() {}

    static boolean enabled() { return value > 0; }
    static void setEnabled(boolean enabled) { setValue(enabled ? 1 : 0); }
    static double value() { return value; }

    static void setValue(double next) {
        if (!Double.isFinite(next)) return;
        value = bounded(next);
        if (value == 0) PREFS.remove(KEY);
        else PREFS.putDouble(KEY, value);
    }

    private static double bounded(double x) { return Double.isFinite(x) ? Math.clamp(x, 0, 1) : 0; }

    static final class Processor {
        private static final int FRAME = 320;
        private static final int N = 512;
        private static final int WARMUP = 8;
        private static final int EDGE = 24;
        private static final double MAX_NOISE_POWER = 60_000.0 * 60_000;
        private static final double FLOOR_POWER = 0.30; // at most 5.2 dB per bin
        private static final double[] COS = new double[N / 2];
        private static final double[] SIN = new double[N / 2];
        private static final int[] REVERSE = new int[N];

        static {
            for (int i = 0; i < N / 2; i++) {
                double phase = -2 * Math.PI * i / N;
                COS[i] = Math.cos(phase);
                SIN[i] = Math.sin(phase);
            }
            for (int i = 0; i < N; i++) REVERSE[i] = Integer.reverse(i) >>> (32 - Integer.numberOfTrailingZeros(N));
        }

        private final double[] re = new double[N];
        private final double[] im = new double[N];
        private final double[] noise = new double[N / 2 + 1];
        private int age;

        void apply(short[] frame) { apply(frame, value); }

        void apply(short[] frame, double strength) {
            strength = bounded(strength);
            if (strength == 0) {
                age = 0;
                return;
            }
            if (frame.length != FRAME) throw new IllegalArgumentException("Expected 320 PCM samples");
            for (int i = 0; i < FRAME; i++) re[i] = frame[i];
            Arrays.fill(re, FRAME, N, 0);
            Arrays.fill(im, 0);
            fft(false);

            boolean warming = age < WARMUP;
            for (int k = 0; k <= N / 2; k++) {
                double power = re[k] * re[k] + im[k] * im[k];
                double candidate = Math.min(power, MAX_NOISE_POWER);
                double baseline = noise[k];
                if (age == 0) noise[k] = candidate;
                else if (warming) noise[k] = Math.min(baseline, candidate);
                else if (candidate < baseline) noise[k] += 0.12 * (candidate - baseline);
                else if (power < baseline * 1.8 + 4_000_000)
                    noise[k] += 0.015 * (candidate - baseline);
                else
                    noise[k] += 0.002 * (candidate - baseline);
                if (warming) continue;

                double ratio = Math.min(1, baseline / Math.max(1, power));
                double gain = Math.sqrt(1 - strength * (1 - FLOOR_POWER) * ratio);
                re[k] *= gain;
                im[k] *= gain;
                if (k > 0 && k < N / 2) {
                    re[N - k] *= gain;
                    im[N - k] *= gain;
                }
            }
            if (warming) {
                age++;
                return; // learn the noise floor, never discard introductory speech
            }
            fft(true);
            for (int i = 0; i < FRAME; i++) {
                int distance = Math.min(i, FRAME - i - 1);
                double blend = Math.min(1, (double) distance / EDGE);
                blend = blend * blend * (3 - 2 * blend);
                double filtered = re[i] / N;
                frame[i] = (short) Math.clamp(Math.round(frame[i] + (filtered - frame[i]) * blend),
                        Short.MIN_VALUE, Short.MAX_VALUE);
            }
        }

        private void fft(boolean inverse) {
            for (int i = 0; i < N; i++) {
                int j = REVERSE[i];
                if (j <= i) continue;
                double swap = re[i]; re[i] = re[j]; re[j] = swap;
                swap = im[i]; im[i] = im[j]; im[j] = swap;
            }
            for (int width = 2; width <= N; width *= 2) {
                int half = width / 2;
                int stride = N / width;
                for (int base = 0; base < N; base += width) {
                    for (int i = 0; i < half; i++) {
                        int a = base + i, b = a + half, angle = i * stride;
                        double c = COS[angle], s = inverse ? -SIN[angle] : SIN[angle];
                        double real = re[b] * c - im[b] * s;
                        double imaginary = re[b] * s + im[b] * c;
                        re[b] = re[a] - real;
                        im[b] = im[a] - imaginary;
                        re[a] += real;
                        im[a] += imaginary;
                    }
                }
            }
        }
    }
}
