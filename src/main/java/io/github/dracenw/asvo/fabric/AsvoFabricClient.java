package io.github.dracenw.asvo.fabric;

import io.github.dracenw.asvo.AsvoMod;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Fabric client entrypoint for Apple Silicon VK Optimization (ASVO).
 */
public final class AsvoFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        AsvoMod.init(FabricLoader.getInstance().getGameDir(), "Fabric 26.4");
    }
}
