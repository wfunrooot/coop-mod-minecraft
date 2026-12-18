package com.coopkit.client;

import java.util.Arrays;

public final class MicSensitivityChecks {
    public static void main(String[] args) {
        var processor = new MicSensitivity.Processor();
        var original = new short[] {Short.MIN_VALUE, -40, 0, 40, Short.MAX_VALUE};
        var raw = original.clone();
        processor.apply(raw, 1);
        require(Arrays.equals(raw, original), "default leaves PCM bit-identical");

        short[] frame = new short[320];
        Arrays.fill(frame, (short) 100);
        processor.apply(frame, 0);
        require(frame[0] > frame[319] && frame[319] > 80, "quieting is gradual");
        for (int i = 0; i < 80; i++) {
            Arrays.fill(frame, (short) 100);
            processor.apply(frame, 0);
        }
        require(frame[319] >= 25 && frame[319] < 35, "quiet floor attenuates without gating");
        require(processor.inputLevel() > 0.003 && processor.inputLevel() < 0.004,
                "meter is pre-attenuation RMS");
        Arrays.fill(frame, (short) 8000);
        processor.apply(frame, 0);
        require(frame[0] > 2000 && frame[319] == 8000, "speech opens smoothly within one frame");
        Arrays.fill(frame, (short) 8000);
        processor.apply(frame, 0);
        require(frame[0] == 8000 && frame[319] == 8000, "speech remains unchanged");
        Arrays.fill(frame, (short) 100);
        processor.apply(frame, 1);
        require(frame[0] == 100 && frame[319] == 100, "raw mode bypasses floor");
        System.out.println("MicSensitivityChecks OK");
    }

    private static void require(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }
}
