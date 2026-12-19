package com.coopkit.client;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

public final class MicDenoiseChecks {
    private static final int N = 320;
    private static final int RATE = 16000;

    public static void main(String[] args) {
        run();
    }

    static void run() {
        var dsp = new MicDenoise.Processor();
        var random = new Random(91L);
        var calibration = new short[N];
        for (int i = 0; i < N; i++) calibration[i] = (short) noise(i, random);
        var bypass = calibration.clone();
        dsp.apply(bypass, 0);
        require(Arrays.equals(bypass, calibration), "Off is bit-exact");
        var first = calibration.clone();
        dsp.apply(first, 1);
        require(Arrays.equals(first, calibration), "Startup preserves PCM before the profile is ready");
        for (int f = 1; f < 48; f++) {
            var frame = new short[N];
            for (int i = 0; i < N; i++) frame[i] = (short) noise(f * N + i, random);
            dsp.apply(frame, 1);
        }
        double cleanEnergy = 0, speechProjection = 0, noiseBefore = 0, outputEnergy = 0;
        int peak = 0;
        for (int f = 0; f < 15; f++) {
            var frame = new short[N];
            var clean = new double[N];
            for (int i = 0; i < N; i++) {
                int t = (48 + f) * N + i;
                double envelope = 0.6 + 0.4 * Math.sin(Math.PI * (f * N + i) / (15.0 * N));
                clean[i] = envelope * (tone(150, t, 1550) + tone(450, t, 950)
                        + tone(1050, t, 550) + tone(1650, t, 250));
                double n = noise(t, random);
                frame[i] = (short) Math.round(clean[i] + n);
                noiseBefore += n * n;
            }
            dsp.apply(frame, 1);
            for (int i = 0; i < N; i++) {
                cleanEnergy += clean[i] * clean[i];
                speechProjection += clean[i] * frame[i];
                outputEnergy += (double) frame[i] * frame[i];
                peak = Math.max(peak, Math.abs((int) frame[i]));
            }
        }
        double retention = speechProjection / cleanEnergy;
        double projectedEnergy = speechProjection * retention;
        double error = Math.max(1, outputEnergy - projectedEnergy);
        double snrGain = 10 * Math.log10((projectedEnergy / error) / (cleanEnergy / noiseBefore));
        System.out.printf(Locale.ROOT, "Denoise synthetic mixed signal: SNR gain %.2f dB; speech projection %.3f; peak %d%n",
                snrGain, retention, peak);
        require(retention > 0.6 && retention < 1.15, "Speech projection retained: " + retention);
        require(snrGain > 1.0, "Mixed-signal SNR improvement in dB: " + snrGain);
        require(peak > 1000 && peak < 6000, "No zeroing, overshoot or signed wrap in mixed speech: " + peak);

        dsp.apply(new short[N], 0);
        var restarted = calibration.clone();
        dsp.apply(restarted, 1);
        require(Arrays.equals(restarted, calibration), "Re-enabling resets the profile and startup state");
        System.out.println("MicDenoiseChecks OK");
    }

    private static double noise(int t, Random random) {
        return tone(800, t, 340) + tone(100, t, 110) + random.nextInt(121) - 60;
    }

    private static double tone(int hz, int t, int amplitude) {
        return amplitude * Math.sin(2 * Math.PI * hz * t / RATE);
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
