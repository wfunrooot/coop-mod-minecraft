package com.coopkit.client;

import com.coopkit.client.voice.VoiceDevices;
import com.coopkit.voice.LanVoicePolicy;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.UUID;
import java.util.function.Consumer;

/** Dedicated audio workers. Frame queues are short and nothing is written to storage. */
final class LanVoiceAudio {
    static final java.util.List<AudioFormat> FORMATS = java.util.List.of(
            pcm(16000,1), pcm(48000,1), pcm(48000,2), pcm(44100,1), pcm(44100,2));
    private static AudioFormat pcm(int rate, int channels) {
        return new AudioFormat(rate, 16, channels, true, false);
    }

    private static final java.util.prefs.Preferences PREFS = java.util.prefs.Preferences.userNodeForPackage(LanVoiceAudio.class);
    private static final String PLAYER_VOLUME = "voice-player-volume-";
    private static volatile double volume = validGain(PREFS.getDouble("voice-output-volume", 1), 1);
    private static volatile double micGain = validGain(PREFS.getDouble("voice-mic-gain", 1), 2);
    private static final java.util.concurrent.ConcurrentMap<UUID, Double> playerVolumes =
            new java.util.concurrent.ConcurrentHashMap<>();

    static double micGain() { return micGain; }
    static void setMicGain(double value) {
        if (!Double.isFinite(value)) return;
        micGain = validGain(value, 2);
        PREFS.putDouble("voice-mic-gain", micGain);
    }

    static double playerVolume(UUID id) {
        return playerVolumes.computeIfAbsent(id, key -> validGain(PREFS.getDouble(PLAYER_VOLUME + key, 1), 1));
    }

    static void setPlayerVolume(UUID id, double value) {
        if (!Double.isFinite(value)) return;
        double gain = validGain(value, 1);
        playerVolumes.put(id, gain);
        if (gain == 1) PREFS.remove(PLAYER_VOLUME + id);
        else PREFS.putDouble(PLAYER_VOLUME + id, gain);
    }

    private static double validGain(double value, double max) {
        return Double.isFinite(value) ? Math.clamp(value, 0, max) : 1;
    }
    static double outputVolume() { return volume; }
    static void setOutputVolume(double value) {
        if (!Double.isFinite(value)) return;
        volume = Math.clamp(value, 0, 1);
        PREFS.putDouble("voice-output-volume", volume);
    }

    static final int LOOPBACK_SECONDS = 8;
    private static final UUID LOOPBACK_SOURCE = new UUID(0, 0);
    private static volatile Capture test;
    private static volatile Playback testPlayback;
    private static volatile boolean testFailed;
    private static volatile double level;
    static boolean isMicTesting() { return test != null; }
    static boolean isLoopback() { return test != null && testPlayback != null; }
    static boolean micTestFailed() { return testFailed; }
    static double micLevel() { return level; }
    static double micGateLevel() {
        var current = test;
        return current == null ? 0 : current.gateLevel;
    }
    static boolean isMicGateOpen() {
        var current = test;
        return current != null && current.recording()
                && (MicNoiseGate.value() == 0 || current.gateOpen);
    }


    static synchronized void startMicTest() { startTest(false); }
    static synchronized void startLoopback() { startTest(true); }

    private static void startTest(boolean loopback) {
        stopMicTest();
        var capture = new Capture();
        var output = loopback ? new Playback(true) : null;
        testPlayback = output;
        test = capture;
        capture.start(output == null ? null : frame -> output.receive(LOOPBACK_SOURCE, frame, () -> failTest(capture)),
                peak -> {
                    synchronized (LanVoiceAudio.class) {
                        if (test == capture) level = peak;
                    }
                }, () -> failTest(capture));
        if (loopback) java.util.concurrent.CompletableFuture.delayedExecutor(LOOPBACK_SECONDS,
                java.util.concurrent.TimeUnit.SECONDS).execute(() -> {
            synchronized (LanVoiceAudio.class) {
                if (test == capture) stopMicTest();
            }
        });
    }

    private static synchronized void failTest(Capture capture) {
        if (test != capture) return;
        stopMicTest();
        testFailed = true;
    }

    static synchronized void stopMicTest() {
        var old = test;
        test = null;
        var output = testPlayback;
        testPlayback = null;
        level = 0;
        testFailed = false;
        if (old != null) old.stop();
        if (output != null) output.close();
    }

    private static final int FRAME_SAMPLES = LanVoicePolicy.FRAME_SAMPLES;
    private static final int MAX_SPEAKERS = 8;
    private static final int MAX_QUEUE = 4;
    private static final long MAX_FRAME_AGE = 120_000_000L;
    private static final long IDLE_CLOSE_MS = 850;

    private LanVoiceAudio() {}

    static final class Capture {
        private volatile boolean active = true;
        private volatile boolean recording;
        private volatile TargetDataLine line;
        private volatile double gateLevel;
        private volatile boolean gateOpen;

        boolean recording() { return recording && active; }

        void start(Consumer<byte[]> onFrame, Runnable onError) {
            start(onFrame, null, onError);
        }

        private void start(Consumer<byte[]> onFrame, java.util.function.DoubleConsumer onLevel, Runnable onError) {
            Thread.ofPlatform().daemon().name("CoopKit voice capture").start(() -> {
                try {
                    var input = VoiceDevices.openInput(FORMATS, 80);
                    line = input;
                    if (!active) return;
                    input.start();
                    recording = true;
                    int samples = (int) input.getFormat().getSampleRate() / 50;
                    int channels = input.getFormat().getChannels();
                    byte[] pcm = new byte[samples * 2 * channels];
                    var processor = new MicSensitivity.Processor();
                    var denoiser = new MicDenoise.Processor();
                    short[] frame = new short[FRAME_SAMPLES];
                    var gate = new MicNoiseGate.Processor(FRAME_SAMPLES);
                    while (active) {
                        int n = input.read(pcm, 0, pcm.length);
                        if (!active) break;
                        if (n != pcm.length) throw new LineUnavailableException("Incomplete frame");
                        double threshold = MicNoiseGate.threshold();
                        double gain = micGain;
                        toCaptureFrame(pcm, samples, channels, 1, frame);
                        double rms = threshold > 0 || onLevel != null ? MicNoiseGate.rms(frame) : 0;
                        gateLevel = rms;
                        // Shared capture path: live frames and the local preview use the same DSP.
                        denoiser.apply(frame);
                        if (gain != 1) {
                            for (int i = 0; i < frame.length; i++) frame[i] = scaleSample(frame[i], gain);
                        }
                        processor.apply(frame);
                        short[] gated = gate.apply(frame, rms, threshold);
                        gateOpen = gate.open();
                        if (onFrame != null) onFrame.accept(encodeFrame(gated));
                        if (onLevel != null) {
                            int peak = 0;
                            for (short sample : frame) peak = Math.max(peak, Math.abs((int) sample));
                            onLevel.accept(peak / 32768.0);
                        }
                    }
                } catch (Exception e) {
                    if (active) onError.run();
                } finally {
                    active = false;
                    recording = false;
                    if (line != null) line.close();
                }
            });
        }

        void stop() {
            active = false;
            var input = line;
            if (input != null) Thread.ofPlatform().daemon().name("CoopKit voice capture stop").start(input::close);
        }
    }

    private record Frame(byte[] audio, long at) {}

    static final class Playback {
        private final boolean loopback;
        Playback() { this(false); }
        private Playback(boolean loopback) { this.loopback = loopback; }

        private final HashMap<UUID, ArrayDeque<Frame>> pending = new HashMap<>();
        private boolean running;
        private boolean closed;
        private long retryAt;
        private volatile SourceDataLine line;

        synchronized void receive(UUID id, byte[] audio, Runnable onError) {
            long now = System.nanoTime();
            if (closed || now < retryAt || (!loopback && playerVolume(id) == 0)) return;
            var queue = pending.get(id);
            if (queue == null && pending.size() < MAX_SPEAKERS) {
                queue = new ArrayDeque<>();
                pending.put(id, queue);
            }
            if (queue == null) return;
            if (queue.size() == (loopback ? 2 : MAX_QUEUE)) queue.removeFirst();
            queue.addLast(new Frame(audio, now));
            if (!running) {
                running = true;
                Thread.ofPlatform().daemon().name("CoopKit voice playback").start(() -> run(onError));
            }
            notifyAll();
        }

        private void run(Runnable onError) {
            boolean failed = false;
            try {
                var out = VoiceDevices.openOutput(FORMATS, loopback ? 40 : 80);
                synchronized (this) {
                    line = out;
                    if (closed) return;
                }
                out.start();
                int samples = (int) out.getFormat().getSampleRate() / 50;
                int[] mix = new int[FRAME_SAMPLES];
                int channels = out.getFormat().getChannels();
                byte[] pcm = new byte[samples * 2 * channels];
                while (true) {
                    java.util.Arrays.fill(mix, 0);
                    int sources = 0;
                    synchronized (this) {
                        if (closed) return;
                        if (pending.isEmpty()) wait(IDLE_CLOSE_MS);
                        if (closed || pending.isEmpty()) return;
                        long now = System.nanoTime();
                        var it = pending.entrySet().iterator();
                        while (it.hasNext()) {
                            var entry = it.next();
                            var q = entry.getValue();
                            while (!q.isEmpty() && now - q.getFirst().at() > MAX_FRAME_AGE) q.removeFirst();
                            var frame = q.pollFirst();
                            if (q.isEmpty()) it.remove();
                            if (frame == null) continue;
                            double gain = loopback ? 1 : playerVolume(entry.getKey());
                            if (gain == 0) continue;
                            sources++;
                            mixSpeaker(mix, frame.audio(), gain);
                        }
                    }
                    if (sources == 0) continue;
                    toDeviceFrame(mix, sources, pcm, samples, channels, loopback ? volume * 0.20 : volume);
                    out.write(pcm, 0, pcm.length);
                }
            } catch (Exception e) {
                synchronized (this) {
                    failed = !closed;
                    retryAt = System.nanoTime() + 2_000_000_000L;
                    pending.clear();
                }
                if (failed) onError.run();
            } finally {
                var out = line;
                if (out != null) {
                    out.flush();
                    out.close();
                }
                synchronized (this) {
                    line = null;
                    running = false;
                    // If the next packet raced idle close, let it wake playback.
                    if (!closed && !failed && !pending.isEmpty()) {
                        running = true;
                        Thread.ofPlatform().daemon().name("CoopKit voice playback").start(() -> run(onError));
                    }
                }
            }
        }

        synchronized void close() {
            closed = true;
            pending.clear();
            notifyAll();
            var out = line;
            if (out != null) Thread.ofPlatform().daemon().name("CoopKit voice playback stop").start(out::close);
        }
    }

    private static int readSample(byte[] pcm, int at) {
        return (short) ((pcm[at] & 255) | ((pcm[at + 1] & 255) << 8));
    }

    static byte[] compress(byte[] pcm, int count) { return compress(pcm, count, 1); }

    static byte[] compress(byte[] pcm, int count, int channels) {
        return compress(pcm, count, channels, 1);
    }

    static byte[] compress(byte[] pcm, int count, int channels, double gain) {
        short[] frame = new short[FRAME_SAMPLES];
        toCaptureFrame(pcm, count, channels, gain, frame);
        return encodeFrame(frame);
    }

    private static void toCaptureFrame(byte[] pcm, int count, int channels, double gain, short[] frame) {
        for (int i = 0; i < FRAME_SAMPLES; i++) {
            int from = i * count / FRAME_SAMPLES;
            int to = (i + 1) * count / FRAME_SAMPLES;
            int total = 0;
            for (int p = from; p < to; p++) {
                for (int channel = 0; channel < channels; channel++)
                    total += readSample(pcm, (p * channels + channel) * 2);
            }
            int sample = total / ((to - from) * channels);
            frame[i] = scaleSample(sample, gain);
        }
    }

    private static byte[] encodeFrame(short[] frame) {
        byte[] audio = new byte[FRAME_SAMPLES];
        for (int i = 0; i < FRAME_SAMPLES; i++) audio[i] = LanVoicePolicy.encode(frame[i]);
        return audio;
    }

    private static short scaleSample(int sample, double gain) {
        return (short) Math.clamp(Math.round(sample * gain), Short.MIN_VALUE, Short.MAX_VALUE);
    }

    static void mixSpeaker(int[] mix, byte[] audio, double gain) {
        for (int i = 0; i < FRAME_SAMPLES; i++) mix[i] += scaleSample(LanVoicePolicy.decode(audio[i]), gain);
    }

    static void toDeviceFrame(int[] mix, int sources, byte[] pcm, int count) {
        toDeviceFrame(mix, sources, pcm, count, 1, 1);
    }

    static void toDeviceFrame(int[] mix, int sources, byte[] pcm, int count, int channels, double gain) {
        for (int i = 0; i < count; i++) {
            int shift = i * FRAME_SAMPLES;
            int p = shift / count;
            int n = Math.min(FRAME_SAMPLES - 1, p + 1);
            int f = shift % count;
            int sample = (mix[p] * (count - f) + mix[n] * f) / count;
            sample = Math.clamp((int) Math.round(sample * gain / Math.max(1, sources)), Short.MIN_VALUE, Short.MAX_VALUE);
            for (int ch = 0; ch < channels; ch++) {
                int pByte = (i * channels + ch) * 2;
                pcm[pByte] = (byte) sample;
                pcm[pByte + 1] = (byte) (sample >> 8);
            }
        }
    }
}
