package io.github.dracenw.asvo.mixin;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import io.github.dracenw.asvo.config.AsvoConfig;
import io.github.dracenw.asvo.driver.AsvoDriverBootstrap;
import io.github.dracenw.asvo.tbdr.AsvoTbdrStats;
import org.lwjgl.vulkan.VK10;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = VulkanGpuTexture.class, remap = false)
public class VulkanGpuTextureMixin {
    @Redirect(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanConst;textureUsageToVk(ILcom/mojang/renderpearl/api/GpuFormat;)I"
            )
    )
    private int asvo$enableStorageForMetalFx(int usage, GpuFormat format) {
        int vkUsage = VulkanConst.textureUsageToVk(usage, format);
        // MetalFX Spatial only targets RGBA8_UNORM scene/swapchain targets; avoid disabling lossless compression on other G-buffers.
        if (AsvoConfig.isActive()
                && AsvoDriverBootstrap.isMetalFxSpatialAvailable()
                && format == GpuFormat.RGBA8_UNORM
                && (usage & 15) == 15) {
            vkUsage |= VK10.VK_IMAGE_USAGE_STORAGE_BIT;
        }
        return vkUsage;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void asvo$auditPureAttachmentUsage(
            VulkanDevice device,
            int usage,
            String label,
            GpuFormat format,
            int width,
            int height,
            int depthOrLayers,
            int mipLevels,
            CallbackInfo ci
    ) {
        if (!AsvoConfig.isActive() || !AsvoConfig.tbdrMemoryless) {
            return;
        }
        int nonAttachmentUses = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
        if ((usage & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0 && (usage & nonAttachmentUses) == 0) {
            AsvoTbdrStats.recordPureAttachmentTexture();
        }
    }
}
