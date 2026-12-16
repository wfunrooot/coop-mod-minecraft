package com.coopkit.voice;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;

/** Loaded only by the optional provider, using its public Fabric plug-in entry point. */
public final class SimpleVoiceChatPlugin implements VoicechatPlugin {
    @Override public String getPluginId() {
        return "coopkit";
    }

    @Override public void registerEvents(EventRegistration registration) {
        VoiceStatus.install(() -> VoiceStatus.State.DISCONNECTED);
        registration.registerEvent(ClientVoicechatConnectionEvent.class, event -> {
            if (!event.isConnected()) {
                VoiceStatus.install(() -> VoiceStatus.State.DISCONNECTED);
                return;
            }
            var client = event.getVoicechat();
            VoiceStatus.install(() -> {
                if (client.isDisabled()) return VoiceStatus.State.DISABLED;
                if (client.isDisconnected()) return VoiceStatus.State.DISCONNECTED;
                if (client.isMuted()) return VoiceStatus.State.MUTED;
                return client.isTalking() ? VoiceStatus.State.TALKING : VoiceStatus.State.READY;
            });
        });
    }
}
