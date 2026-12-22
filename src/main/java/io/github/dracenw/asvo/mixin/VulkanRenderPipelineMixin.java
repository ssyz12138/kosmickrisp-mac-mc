package io.github.dracenw.asvo.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import io.github.dracenw.asvo.cache.AsvoPipelineCacheRegistry;
import io.github.dracenw.asvo.shader.AsvoShaderCapability;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkAllocationCallbacks;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkGraphicsPipelineCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.nio.LongBuffer;

@Mixin(value = VulkanRenderPipeline.class, remap = false)
public class VulkanRenderPipelineMixin {
    @Redirect(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VK12;vkCreateGraphicsPipelines(Lorg/lwjgl/vulkan/VkDevice;JLorg/lwjgl/vulkan/VkGraphicsPipelineCreateInfo$Buffer;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"
            )
    )
    private static int asvo$createGraphicsPipelinesWithCache(
            VkDevice device,
            long pipelineCache,
            VkGraphicsPipelineCreateInfo.Buffer createInfos,
            VkAllocationCallbacks allocator,
            LongBuffer pipelines
    ) {
        long effectiveCache;
        if (pipelineCache != 0L) {
            AsvoPipelineCacheRegistry.recordExternalCacheHit(device);
            effectiveCache = pipelineCache;
        } else {
            effectiveCache = AsvoPipelineCacheRegistry.getCacheHandle(device);
        }
        return VK12.vkCreateGraphicsPipelines(device, effectiveCache, createInfos, allocator, pipelines);
    }

    @Redirect(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VK12;vkCreateShaderModule(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/vulkan/VkShaderModuleCreateInfo;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"
            )
    )
    private static int asvo$createShaderModuleWithFp16(
            VkDevice device,
            VkShaderModuleCreateInfo createInfo,
            VkAllocationCallbacks allocator,
            LongBuffer shaderModule
    ) {
        return AsvoShaderCapability.createShaderModuleWithRewrite(device, createInfo, allocator, shaderModule, true);
    }
}
