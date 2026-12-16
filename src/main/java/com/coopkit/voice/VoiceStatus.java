package com.coopkit.voice;

import net.fabricmc.loader.api.FabricLoader;
import java.util.function.Supplier;

/** No Simple Voice Chat classes are linked from the normal CoopKit client. */
public final class VoiceStatus {
    public enum State { NOT_INSTALLED, UNAVAILABLE, DISCONNECTED, DISABLED, MUTED, TALKING, READY }

    private static volatile Supplier<State> status;
    private VoiceStatus() {}

    static void install(Supplier<State> provider) {
        status = provider;
    }

    public static State current() {
        if (!FabricLoader.getInstance().isModLoaded("voicechat")) return State.NOT_INSTALLED;
        var provider = status;
        return provider == null ? State.UNAVAILABLE : provider.get();
    }
}
