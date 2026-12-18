package com.coopkit.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public class CoopKitClient implements ClientModInitializer {
    private static Identifier requestedMapDimension;

    @Override
    public void onInitializeClient() {
        MapOptions.load();
        VoiceScreen.register();
        LanVoiceClient.register();
        VoiceGroupClient.register();
        KeyMappingHelper.registerKeyMapping(Keys.CHEATS);
        KeyMappingHelper.registerKeyMapping(Keys.ADD_WAYPOINT);
        KeyMappingHelper.registerKeyMapping(Keys.WAYPOINTS);
        KeyMappingHelper.registerKeyMapping(Keys.MAP);
        KeyMappingHelper.registerKeyMapping(Keys.MINIMAP);
        KeyMappingHelper.registerKeyMapping(Keys.BHOP);

        ClientNet.register();
        PingClient.register();
        // JOIN вызывается на клиенте после установки соединения. Запрашиваем
        // полный список отдельно, чтобы не зависеть от момента серверного JOIN broadcast.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            MapWaypointStyle.enterWorld(client);
            ClientNet.requestWaypoints();
        }));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            ClientBhop.tick(mc.player);
            CaveMap.tick(mc);
            if (mc.player == null) return;
            MapEntities.tick(mc);
            Identifier dimension = mc.player.level().dimension().identifier();
            if (!dimension.equals(requestedMapDimension)) {
                requestedMapDimension = dimension;
                ClientNet.requestMap();
            }
            if (mc.gui.screen() != null) return;
            while (Keys.BHOP.consumeClick()) ClientBhop.toggle(mc.player);
            while (Keys.CHEATS.consumeClick()) mc.gui.setScreen(new CheatScreen());
            while (Keys.ADD_WAYPOINT.consumeClick()) mc.gui.setScreen(new WaypointAddScreen());
            while (Keys.WAYPOINTS.consumeClick()) mc.gui.setScreen(new WaypointListScreen());
            while (Keys.MAP.consumeClick()) mc.gui.setScreen(new MapScreen());
            while (Keys.MINIMAP.consumeClick()) {
                MapOptions.minimap = !MapOptions.minimap;
                MapOptions.save();
            }
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("coopkit", "hud"), graphics -> {
            Minecraft mc = Minecraft.getInstance();
            WaypointHud.render(graphics, mc.getWindow().getGuiScaledWidth());
            VoiceHud.render(graphics, mc);
            MiniMapHud.render(graphics, mc, graphics.deltaTracker().getGameTimeDeltaPartialTick(false));
        });

        LevelRenderEvents.BEFORE_GIZMOS.register(WaypointWorldRenderer::render);

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            var current = client.getConnection();
            if (current != null && current != handler) return;
            ClientState.reset();
            ClientMapState.clear();
            CaveMap.clear();
            MapEntities.clear();
            MapRenderer.clear(client);
            requestedMapDimension = null;
            ClientBhop.reset();
        }));
    }
}
