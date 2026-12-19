package com.coopkit.client;

import java.util.Arrays;

public final class MicNoiseGateChecks {
    public static void main(String[] args) {
        final double threshold = 0.05;
        var gate = new MicNoiseGate.Processor(320);
        short[] silence = frame(0), quiet = frame(160), speech = frame(8000), mid = frame(1300);
        require(gate.apply(speech, 0, 0) == speech, "off bypass is immediate and exact");
        require(MicNoiseGate.rms(speech) == 8000 / 32768.0, "RMS scale matches the display");
        require(Arrays.equals(gate.apply(quiet, MicNoiseGate.rms(quiet), threshold), silence)
                && !gate.open(), "low noise closes gate");
        require(Arrays.equals(gate.apply(speech, MicNoiseGate.rms(speech), threshold), quiet)
                && gate.open(), "voice onset retains one leading frame");
        require(Arrays.equals(gate.apply(mid, MicNoiseGate.rms(mid), threshold), speech)
                && gate.open(), "hysteresis preserves the voiced frame");
        for (int i = 0; i < 8; i++) {
            gate.apply(silence, 0, threshold);
            require(gate.open(), "hold keeps natural syllable gaps");
        }
        gate.apply(quiet, MicNoiseGate.rms(quiet), threshold);
        require(!gate.open(), "gate closes when hold expires");
        require(gate.apply(speech, 0, 0) == speech, "disabling clears history");
        require(Arrays.equals(gate.apply(speech, MicNoiseGate.rms(speech), threshold), silence),
                "enabling anew does not replay old PCM");
        System.out.println("MicNoiseGateChecks OK");
    }

    private static short[] frame(int sample) {
        short[] frame = new short[320];
        Arrays.fill(frame, (short) sample);
        return frame;
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
