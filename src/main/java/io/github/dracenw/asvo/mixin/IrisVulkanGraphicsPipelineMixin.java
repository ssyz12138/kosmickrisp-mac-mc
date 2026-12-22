package io.github.dracenw.asvo.mixin;

import io.github.dracenw.asvo.shader.AsvoShaderCapability;
import org.lwjgl.vulkan.VkAllocationCallbacks;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.nio.LongBuffer;

@Mixin(targets = "net.irisshaders.iris.vulkan.VulkanGraphicsPipeline", remap = false)
public class IrisVulkanGraphicsPipelineMixin {
    @Redirect(
            method = "createModule(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/system/MemoryStack;Ljava/nio/ByteBuffer;)J",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VK10;vkCreateShaderModule(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/vulkan/VkShaderModuleCreateInfo;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"
            )
    )
    private static int asvo$irisCreateShaderModuleWithFp16(
            VkDevice device,
            VkShaderModuleCreateInfo createInfo,
            VkAllocationCallbacks allocator,
            LongBuffer shaderModule
    ) {
        return AsvoShaderCapability.createShaderModuleWithRewrite(device, createInfo, allocator, shaderModule, false);
    }
}
