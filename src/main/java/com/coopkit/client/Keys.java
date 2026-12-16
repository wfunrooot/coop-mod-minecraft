package com.coopkit.client;

import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;

public final class Keys {
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            net.minecraft.resources.Identifier.fromNamespaceAndPath("coopkit", "controls"));

    public static final KeyMapping CHEATS =
            new KeyMapping("key.coopkit.cheats", InputConstants.KEY_K, CATEGORY);
    public static final KeyMapping ADD_WAYPOINT =
            new KeyMapping("key.coopkit.add_waypoint", InputConstants.KEY_B, CATEGORY);
    public static final KeyMapping WAYPOINTS =
            new KeyMapping("key.coopkit.waypoints", InputConstants.KEY_N, CATEGORY);
    public static final KeyMapping MAP =
            new KeyMapping("key.coopkit.map", InputConstants.KEY_M, CATEGORY);
    public static final KeyMapping MINIMAP =
            new KeyMapping("key.coopkit.minimap", InputConstants.KEY_J, CATEGORY);

    public static final KeyMapping BHOP =
            new KeyMapping("key.coopkit.bhop", InputConstants.KEY_H, CATEGORY);

    private Keys() {}
}
