package com.coopkit.client;

import com.coopkit.voice.LanVoicePolicy;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.UUID;
import java.util.function.Consumer;

/** Dedicated audio workers. Frame queues are short and nothing is written to storage. */
final class LanVoiceAudio {
    private static final int[] DEVICE_RATES = {16_000, 48_000, 44_100};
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

        boolean recording() { return recording && active; }

        void start(Consumer<byte[]> onFrame, Runnable onError) {
            Thread.ofPlatform().daemon().name("CoopKit voice capture").start(() -> {
                try {
                    var input = open(TargetDataLine.class);
                    line = input;
                    if (!active) return;
                    input.start();
                    recording = true;
                    int samples = (int) input.getFormat().getSampleRate() / 50;
                    byte[] pcm = new byte[samples * 2];
                    while (active) {
                        int n = input.read(pcm, 0, pcm.length);
                        if (!active) break;
                        if (n != pcm.length) throw new LineUnavailableException("Incomplete frame");
                        onFrame.accept(compress(pcm, samples));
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
        private final HashMap<UUID, ArrayDeque<Frame>> pending = new HashMap<>();
        private boolean running;
        private boolean closed;
        private long retryAt;
        private volatile SourceDataLine line;

        synchronized void receive(UUID id, byte[] audio, Runnable onError) {
            long now = System.nanoTime();
            if (closed || now < retryAt) return;
            var queue = pending.get(id);
            if (queue == null && pending.size() < MAX_SPEAKERS) {
                queue = new ArrayDeque<>();
                pending.put(id, queue);
            }
            if (queue == null) return;
            if (queue.size() == MAX_QUEUE) queue.removeFirst();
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
                var out = open(SourceDataLine.class);
                synchronized (this) {
                    line = out;
                    if (closed) return;
                }
                out.start();
                int samples = (int) out.getFormat().getSampleRate() / 50;
                int[] mix = new int[FRAME_SAMPLES];
                byte[] pcm = new byte[samples * 2];
                while (true) {
                    java.util.Arrays.fill(mix, 0);
                    int sources = 0;
                    synchronized (this) {
                        if (closed) return;
                        if (pending.isEmpty()) wait(IDLE_CLOSE_MS);
                        if (closed || pending.isEmpty()) return;
                        long now = System.nanoTime();
                        var it = pending.values().iterator();
                        while (it.hasNext()) {
                            var q = it.next();
                            while (!q.isEmpty() && now - q.getFirst().at() > MAX_FRAME_AGE) q.removeFirst();
                            var frame = q.pollFirst();
                            if (q.isEmpty()) it.remove();
                            if (frame == null) continue;
                            sources++;
                            for (int i = 0; i < FRAME_SAMPLES; i++) mix[i] += LanVoicePolicy.decode(frame.audio()[i]);
                        }
                    }
                    if (sources == 0) continue;
                    toDeviceFrame(mix, sources, pcm, samples);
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

    static byte[] compress(byte[] pcm, int count) {
        byte[] audio = new byte[FRAME_SAMPLES];
        for (int i = 0; i < FRAME_SAMPLES; i++) {
            int from = i * count / FRAME_SAMPLES;
            int to = (i + 1) * count / FRAME_SAMPLES;
            int total = 0;
            for (int p = from; p < to; p++) {
                total += (short) ((pcm[p * 2] & 255) | ((pcm[p * 2 + 1] & 255) << 8));
            }
            audio[i] = LanVoicePolicy.encode((short) (total / (to - from)));
        }
        return audio;
    }

    static void toDeviceFrame(int[] mix, int sources, byte[] pcm, int count) {
        for (int i = 0; i < count; i++) {
            int shift = i * FRAME_SAMPLES;
            int p = shift / count;
            int n = Math.min(FRAME_SAMPLES - 1, p + 1);
            int f = shift % count;
            int sample = (mix[p] * (count - f) + mix[n] * f) / count;
            sample = Math.clamp(sample / Math.max(1, sources), Short.MIN_VALUE, Short.MAX_VALUE);
            pcm[i * 2] = (byte) sample;
            pcm[i * 2 + 1] = (byte) (sample >> 8);
        }
    }

    private static <T extends DataLine> T open(Class<T> type) throws LineUnavailableException {
        for (int rate : DEVICE_RATES) {
            var format = new AudioFormat(rate, 16, 1, true, false);
            var info = new DataLine.Info(type, format);
            T line = null;
            try {
                line = type.cast(AudioSystem.getLine(info));
                int buffer = (rate / 50) * 2 * 4;
                if (line instanceof TargetDataLine input) input.open(format, buffer);
                else if (line instanceof SourceDataLine output) output.open(format, buffer);
                return line;
            } catch (LineUnavailableException | IllegalArgumentException e) {
                if (line != null) line.close();
            }
        }
        throw new LineUnavailableException("No supported default audio device");
    }
}
