package io.github.dracenw.asvo.mixin;

import com.mojang.blaze3d.platform.NativeLibrariesBootstrap;
import io.github.dracenw.asvo.AsvoMod;
import io.github.dracenw.asvo.driver.AsvoDriverBootstrap;
import org.lwjgl.vulkan.VK;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = NativeLibrariesBootstrap.class, remap = false)
public class NativeLibrariesBootstrapMixin {
    @Redirect(
            method = "tryLoadingVulkan",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VK;create()V"
            )
    )
    private static void asvo$createBundledOrConfiguredVulkan() {
        try {
            if (VK.getFunctionProvider() != null) {
                return;
            }
        } catch (IllegalStateException ignored) {
            // VK not yet initialized; proceed below.
        }

        String loaderPath = AsvoDriverBootstrap.getActiveLoaderPath();
        if (loaderPath != null && !loaderPath.isBlank()) {
            try {
                VK.create(loaderPath);
                AsvoMod.LOGGER.info("[ASVO] Bound LWJGL VK loader during NativeLibrariesBootstrap: {}", loaderPath);
                return;
            } catch (Throwable t) {
                AsvoMod.LOGGER.warn("[ASVO] Failed to load configured Vulkan loader {}; falling back to VK.create()",
                        loaderPath, t);
            }
        }
        VK.create();
    }
}
