package com.coopkit;

import com.coopkit.cheats.CheatManager;
import com.coopkit.map.SharedMapManager;
import com.coopkit.net.Net;
import com.coopkit.net.PingServer;
import com.coopkit.pranks.AnimalSnacks;
import com.coopkit.voice.LanVoiceGroups;
import com.coopkit.voice.LanVoicePackets;
import com.coopkit.voice.LanVoiceServer;
import com.coopkit.waypoints.WaypointManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;

public class CoopKit implements ModInitializer {
    public static final String MODID = "coopkit";

    @Override
    public void onInitialize() {
        Config.load();
        AnimalSnacks.register();
        Net.registerServer();
        PingServer.register();
        LanVoicePackets.registerTypes();
        LanVoiceServer.register();
        LanVoiceGroups.register();
        CheatManager.register();
        WaypointManager.register();
        SharedMapManager.register();
        ServerLifecycleEvents.SERVER_STARTED.register(CoopKit::onServerStarted);
    }

    private static void onServerStarted(MinecraftServer server) {
        // «Открыть для сети» в ванилле требует лицензию у входящих игроков.
        if (!server.isDedicatedServer() && Config.forceOfflineLan) {
            server.setUsesAuthentication(false);
        }
    }
}
