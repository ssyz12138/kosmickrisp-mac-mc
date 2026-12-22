package io.github.dracenw.asvo.mixin;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import com.mojang.renderpearl.backend.vulkan.init.VulkanFeature;
import io.github.dracenw.asvo.cache.AsvoPipelineCacheRegistry;
import io.github.dracenw.asvo.config.AsvoConfig;
import io.github.dracenw.asvo.shader.AsvoShaderCapability;
import io.github.dracenw.asvo.shader.AsvoShaderStats;
import io.github.dracenw.asvo.tbdr.AsvoTbdrStats;
import io.github.dracenw.asvo.uma.AsvoUmaBufferAccess;
import io.github.dracenw.asvo.uma.AsvoUmaContext;
import io.github.dracenw.asvo.uma.AsvoUmaStats;
import io.github.dracenw.asvo.upscale.AsvoUpscaler;
import org.lwjgl.vulkan.VkDevice;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.ByteBuffer;
import java.util.function.Supplier;

@Mixin(value = VulkanDevice.class, remap = false)
public abstract class VulkanDeviceMixin {
    @Shadow
    @Final
    private VkDevice vkDevice;

    @Shadow
    @Final
    private FeatureSet enabledFeatures;

    @Shadow
    @Final
    private VulkanCommandEncoder commandEncoder;

    @Shadow
    public abstract VulkanGpuBuffer createBuffer(Supplier<String> label, int usage, long size);

    @Inject(method = "<init>", at = @At("RETURN"))
    private void asvo$onDeviceCreated(CallbackInfo ci) {
        AsvoPipelineCacheRegistry.onDeviceCreated(this.vkDevice);
        AsvoUpscaler.setActiveCommandEncoder(this.commandEncoder);
        boolean float16 = false;
        if (this.enabledFeatures != null && this.enabledFeatures.features() != null) {
            for (VulkanFeature f : this.enabledFeatures.features()) {
                if ("shaderFloat16".equals(f.name())) {
                    float16 = true;
                    break;
                }
            }
        }
        AsvoShaderCapability.onDeviceCreated(float16);
    }

    @Inject(
            method = "createBuffer(Ljava/util/function/Supplier;ILjava/nio/ByteBuffer;)Lcom/mojang/renderpearl/api/buffers/GpuBuffer;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void asvo$createBufferDirect(
            Supplier<String> label,
            int usage,
            ByteBuffer data,
            CallbackInfoReturnable<GpuBuffer> cir
    ) {
        if (!AsvoConfig.isActive() || !AsvoConfig.umaZeroCopy || data == null || data.remaining() <= 0) {
            return;
        }
        int remaining = data.remaining();
        VulkanGpuBuffer buffer;
        AsvoUmaContext.enterDirectInit();
        try {
            buffer = this.createBuffer(label, usage | 8, remaining);
        } finally {
            AsvoUmaContext.exitDirectInit();
        }
        if (buffer instanceof AsvoUmaBufferAccess access
                && access.asvo$isUmaDirectWritable()
                && access.asvo$writeInitialDirect(data)) {
            AsvoUmaStats.recordDirectInit(remaining);
            cir.setReturnValue(buffer);
            return;
        }
        buffer.close();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void asvo$onDeviceClosing(CallbackInfo ci) {
        AsvoUpscaler.setActiveCommandEncoder(null);
        AsvoUmaStats.logSummaryAndReset();
        AsvoTbdrStats.logSummaryAndReset();
        AsvoShaderStats.logSummaryAndReset();
        AsvoShaderCapability.onDeviceClosing();
        AsvoPipelineCacheRegistry.onDeviceClosing(this.vkDevice);
    }
}
