package io.github.dracenw.asvo.uma;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.KHRSynchronization2;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDependencyInfo;
import org.lwjgl.vulkan.VkMemoryBarrier2;

/**
 * Coordinates thread-local UMA direct-init allocations and narrow transfer-to-consumer barriers.
 */
public final class AsvoUmaContext {
    private static final ThreadLocal<Boolean> DIRECT_INIT_MODE = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadLocal<Boolean> DIRECT_INIT_SUCCEEDED = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private AsvoUmaContext() {}

    public static void enterDirectInit() {
        DIRECT_INIT_SUCCEEDED.set(Boolean.FALSE);
        DIRECT_INIT_MODE.set(Boolean.TRUE);
    }

    public static void exitDirectInit() {
        DIRECT_INIT_MODE.set(Boolean.FALSE);
        DIRECT_INIT_SUCCEEDED.set(Boolean.FALSE);
    }

    public static boolean isDirectInitMode() {
        return DIRECT_INIT_MODE.get();
    }

    public static void markDirectInitSucceeded() {
        DIRECT_INIT_SUCCEEDED.set(Boolean.TRUE);
    }

    public static boolean consumeDirectInitSucceeded() {
        boolean succeeded = DIRECT_INIT_SUCCEEDED.get();
        DIRECT_INIT_SUCCEEDED.set(Boolean.FALSE);
        return succeeded;
    }

    /**
     * Replaces RenderPearl's global {@code ALL_COMMANDS -> ALL_COMMANDS} barrier after buffer transfers
     * with a narrow {@code TRANSFER_WRITE -> (GRAPHICS | COMPUTE | TRANSFER) MEMORY_READ} dependency.
     */
    public static void recordNarrowTransferBarrier(VkCommandBuffer commandBuffer, MemoryStack stack) {
        recordBarrier(
                commandBuffer,
                stack,
                KHRSynchronization2.VK_PIPELINE_STAGE_2_TRANSFER_BIT_KHR,
                KHRSynchronization2.VK_ACCESS_2_TRANSFER_WRITE_BIT_KHR,
                KHRSynchronization2.VK_PIPELINE_STAGE_2_ALL_GRAPHICS_BIT_KHR
                        | KHRSynchronization2.VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT_KHR
                        | KHRSynchronization2.VK_PIPELINE_STAGE_2_TRANSFER_BIT_KHR,
                KHRSynchronization2.VK_ACCESS_2_MEMORY_READ_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_TRANSFER_WRITE_BIT_KHR);
    }

    /**
     * Synchronizes prior transfer/clear writes before subsequent attachment loads/stores or transfers.
     */
    public static void recordNarrowClearBarrier(VkCommandBuffer commandBuffer, MemoryStack stack) {
        recordBarrier(
                commandBuffer,
                stack,
                KHRSynchronization2.VK_PIPELINE_STAGE_2_TRANSFER_BIT_KHR,
                KHRSynchronization2.VK_ACCESS_2_TRANSFER_WRITE_BIT_KHR,
                KHRSynchronization2.VK_PIPELINE_STAGE_2_ALL_GRAPHICS_BIT_KHR
                        | KHRSynchronization2.VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT_KHR
                        | KHRSynchronization2.VK_PIPELINE_STAGE_2_TRANSFER_BIT_KHR,
                KHRSynchronization2.VK_ACCESS_2_MEMORY_READ_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_TRANSFER_WRITE_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT_KHR);
    }

    /**
     * Synchronizes compute shader writes (e.g. MetalFX Spatial) before subsequent GUI graphics or copy passes.
     */
    public static void recordComputeToGraphicsBarrier(VkCommandBuffer commandBuffer, MemoryStack stack) {
        recordBarrier(
                commandBuffer,
                stack,
                KHRSynchronization2.VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT_KHR,
                KHRSynchronization2.VK_ACCESS_2_SHADER_WRITE_BIT_KHR,
                KHRSynchronization2.VK_PIPELINE_STAGE_2_ALL_GRAPHICS_BIT_KHR
                        | KHRSynchronization2.VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT_KHR
                        | KHRSynchronization2.VK_PIPELINE_STAGE_2_TRANSFER_BIT_KHR,
                KHRSynchronization2.VK_ACCESS_2_MEMORY_READ_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT_KHR);
    }

    private static void recordBarrier(
            VkCommandBuffer commandBuffer,
            MemoryStack stack,
            long srcStage,
            long srcAccess,
            long dstStage,
            long dstAccess
    ) {
        VkMemoryBarrier2.Buffer barrier = VkMemoryBarrier2.calloc(1, stack)
                .sType$Default()
                .srcStageMask(srcStage)
                .srcAccessMask(srcAccess)
                .dstStageMask(dstStage)
                .dstAccessMask(dstAccess);
        VkDependencyInfo dep = VkDependencyInfo.calloc(stack)
                .sType$Default()
                .pMemoryBarriers(barrier);
        KHRSynchronization2.vkCmdPipelineBarrier2KHR(commandBuffer, dep);
    }
}
