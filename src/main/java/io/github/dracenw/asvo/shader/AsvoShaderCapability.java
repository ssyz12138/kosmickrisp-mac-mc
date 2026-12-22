package io.github.dracenw.asvo.shader;

import io.github.dracenw.asvo.AsvoMod;
import io.github.dracenw.asvo.config.AsvoConfig;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkAllocationCallbacks;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;

/** Tracks Vulkan 1.2 {@code shaderFloat16} support and centralizes safe SPIR-V module rewriting. */
public final class AsvoShaderCapability {
    private static volatile boolean deviceSupportsFloat16;

    private AsvoShaderCapability() {}

    public static void onDeviceCreated(boolean supportsFloat16) {
        deviceSupportsFloat16 = supportsFloat16;
        if (AsvoConfig.isActive() && AsvoConfig.fp16Shaders) {
            AsvoMod.LOGGER.info("ASVO shader FP16 capability: VK12 shaderFloat16={} (mode={})",
                    supportsFloat16, supportsFloat16 ? "OpCapability Float16 / half" : "RelaxedPrecision fallback");
        }
    }

    public static void onDeviceClosing() {
        deviceSupportsFloat16 = false;
    }

    public static boolean useTrueFloat16() {
        return deviceSupportsFloat16;
    }

    public static int createShaderModuleWithRewrite(
            VkDevice device,
            VkShaderModuleCreateInfo createInfo,
            VkAllocationCallbacks allocator,
            LongBuffer shaderModule,
            boolean useVk12
    ) {
        if (!AsvoConfig.isActive() || !AsvoConfig.fp16Shaders || createInfo == null) {
            return useVk12
                    ? VK12.vkCreateShaderModule(device, createInfo, allocator, shaderModule)
                    : VK10.vkCreateShaderModule(device, createInfo, allocator, shaderModule);
        }
        ByteBuffer orig = createInfo.pCode();
        ByteBuffer rewritten = SpirvFp16Rewriter.rewriteDirect(orig, deviceSupportsFloat16);
        boolean swapped = rewritten != null && rewritten != orig;
        if (swapped) {
            createInfo.pCode(rewritten);
        }
        try {
            return useVk12
                    ? VK12.vkCreateShaderModule(device, createInfo, allocator, shaderModule)
                    : VK10.vkCreateShaderModule(device, createInfo, allocator, shaderModule);
        } finally {
            if (swapped) {
                createInfo.pCode(orig);
                MemoryUtil.memFree(rewritten);
            }
        }
    }
}
