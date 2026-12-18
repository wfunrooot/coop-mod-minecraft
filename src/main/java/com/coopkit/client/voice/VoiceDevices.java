package com.coopkit.client.voice;

import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;
import javax.sound.sampled.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class VoiceDevices {
    public static final String DEFAULT = "";
    public static final List<AudioFormat> FORMATS = List.of(
            new AudioFormat(16000, 16, 1, true, false),
            new AudioFormat(48000, 16, 1, true, false),
            new AudioFormat(44100, 16, 1, true, false),
            new AudioFormat(48000, 16, 2, true, false),
            new AudioFormat(44100, 16, 2, true, false),
            new AudioFormat(16000, 16, 2, true, false));
    public enum Direction { INPUT, OUTPUT }
    public record Device(String id, String label) {}
    private record Entry(Device device, Mixer mixer) {}
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("coopkit-voice-devices.properties");
    private static final Properties SAVED = new Properties();
    private static boolean loaded;

    private VoiceDevices() {}

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(FILE)) return;
        try (var in = Files.newBufferedReader(FILE)) { SAVED.load(in); }
        catch (IOException | IllegalArgumentException e) { LogUtils.getLogger().warn("Cannot load CoopKit voice devices", e); }
    }

    public static synchronized String selected(Direction direction) {
        load();
        return SAVED.getProperty(direction.name(), DEFAULT);
    }

    /** Applies to this session even if saving fails. Returns whether saved. */
    public static synchronized boolean select(Direction direction, String id) {
        Objects.requireNonNull(id);
        load();
        SAVED.setProperty(direction.name(), id);
        Path tmp = null;
        try {
            Files.createDirectories(FILE.getParent());
            tmp = Files.createTempFile(FILE.getParent(), "coopkit-voice-devices-", ".tmp");
            try (var out = Files.newBufferedWriter(tmp)) { SAVED.store(out, "CoopKit voice devices"); }
            try { Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING); }
            return true;
        } catch (IOException e) {
            LogUtils.getLogger().warn("Cannot save CoopKit voice devices", e);
            return false;
        } finally {
            if (tmp != null) try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
        }
    }

    public static List<Device> list(Direction direction) {
        return list(direction, FORMATS);
    }

    public static List<Device> list(Direction direction, List<AudioFormat> formats) {
        List<Device> result = new ArrayList<>();
        result.add(new Device(DEFAULT, ""));
        for (Entry entry : entries(formats.stream().map(f -> info(direction, f)).toList())) result.add(entry.device());
        return List.copyOf(result);
    }

    private static DataLine.Info info(Direction direction, AudioFormat format) {
        return new DataLine.Info(direction == Direction.INPUT ? TargetDataLine.class : SourceDataLine.class, format);
    }

    private static List<Entry> entries(List<DataLine.Info> lines) {
        var count = new HashMap<String, Integer>();
        List<Entry> result = new ArrayList<>();
        for (Mixer.Info candidate : AudioSystem.getMixerInfo()) {
            String signature = String.join(String.valueOf((char) 0), candidate.getName(), candidate.getVendor(),
                    candidate.getDescription(), candidate.getVersion());
            int n = count.merge(signature, 1, Integer::sum);
            String id = Base64.getUrlEncoder().withoutPadding().encodeToString(signature.getBytes(StandardCharsets.UTF_8)) + "." + n;
            try {
                Mixer mixer = AudioSystem.getMixer(candidate);
                if (lines.stream().anyMatch(mixer::isLineSupported)) {
                    result.add(new Entry(new Device(id, candidate.getName() + (n > 1 ? " (" + n + ")" : "")), mixer));
                }
            } catch (IllegalArgumentException | SecurityException ignored) { /* unavailable */ }
        }
        return result;
    }

    public static TargetDataLine openInput(List<AudioFormat> formats, int bufferMillis) throws LineUnavailableException {
        return (TargetDataLine) open(Direction.INPUT, formats, bufferMillis);
    }

    public static SourceDataLine openOutput(List<AudioFormat> formats, int bufferMillis) throws LineUnavailableException {
        return (SourceDataLine) open(Direction.OUTPUT, formats, bufferMillis);
    }

    private static DataLine open(Direction direction, List<AudioFormat> formats, int bufferMillis) throws LineUnavailableException {
        if (bufferMillis <= 0 || formats.isEmpty()) throw new IllegalArgumentException("No voice format/buffer");
        String id = selected(direction);
        Mixer mixer = null;
        if (!id.isEmpty()) {
            for (Entry entry : entries(formats.stream().map(f -> info(direction, f)).toList())) {
                if (id.equals(entry.device().id())) { mixer = entry.mixer(); break; }
            }
            // Never replace an explicitly selected microphone with another one.
            if (mixer == null) throw new LineUnavailableException("Selected voice device unavailable: " + direction);
        }

        LineUnavailableException failure = new LineUnavailableException("No supported voice format for " + direction);
        for (AudioFormat format : formats) {
            var info = info(direction, format);
            if (mixer != null && !mixer.isLineSupported(info)) continue;
            int bytes = Math.max(1, Math.round(format.getFrameRate() * bufferMillis / 1000f)) * format.getFrameSize();
            Line line = null;
            boolean opened = false;
            try {
                line = mixer == null ? AudioSystem.getLine(info) : mixer.getLine(info);
                if (line instanceof TargetDataLine input) input.open(format, bytes);
                else if (line instanceof SourceDataLine output) output.open(format, bytes);
                else throw new LineUnavailableException("Not an audio data line");
                opened = true;
                return (DataLine) line;
            } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
                failure.addSuppressed(e);
            } finally {
                if (!opened && line != null) line.close();
            }
        }
        throw failure;
    }
}
