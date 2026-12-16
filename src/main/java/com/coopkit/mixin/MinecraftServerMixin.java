package com.coopkit.mixin;

import com.coopkit.Config;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
    @Inject(method = "allowFlight", at = @At("HEAD"), cancellable = true)
    private void coopkit$allowCheatFlight(CallbackInfoReturnable<Boolean> callback) {
        if (Config.cheatsEnabled) callback.setReturnValue(true);
    }
}
