package io.github.dracenw.asvo.mixin;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import io.github.dracenw.asvo.tbdr.AsvoRenderPassStitcher;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = VulkanRenderPass.class, remap = false)
public class VulkanRenderPassMixin {
    @Shadow
    @Final
    private VulkanCommandEncoder encoder;

    @Shadow
    @Final
    private VkCommandBuffer commandBuffer;

    @Inject(method = "setUniform", at = @At("HEAD"))
    private void asvo$checkSampledAliasing(int index, Object value, CallbackInfo ci) {
        if (value instanceof TextureViewAndSampler tvs
                && tvs.view() != null
                && this.encoder instanceof AsvoRenderPassStitcher stitcher) {
            stitcher.asvo$checkSampledTextureAliasing(tvs.view().texture());
        }
    }

    @ModifyVariable(method = "setVertexBuffer", at = @At("HEAD"), argsOnly = true)
    private GpuBufferSlice asvo$redirectVertexSlice(GpuBufferSlice slice) {
        if (slice != null && this.encoder instanceof AsvoRenderPassStitcher stitcher) {
            return stitcher.asvo$resolveRedirectedVertexSlice(slice);
        }
        return slice;
    }

    @Inject(method = "setIndexBuffer", at = @At("HEAD"), cancellable = true)
    private void asvo$redirectIndexBuffer(GpuBuffer buffer, IndexType type, CallbackInfo ci) {
        if (buffer != null && this.encoder instanceof AsvoRenderPassStitcher stitcher) {
            GpuBufferSlice staged = stitcher.asvo$resolveRedirectedIndexBuffer(buffer);
            if (staged != null && staged.buffer() instanceof VulkanGpuBuffer vkBuf && !vkBuf.isClosed()) {
                int vkType = type == IndexType.SHORT ? VK12.VK_INDEX_TYPE_UINT16 : VK12.VK_INDEX_TYPE_UINT32;
                VK12.vkCmdBindIndexBuffer(this.commandBuffer, vkBuf.vkBuffer(), staged.offset(), vkType);
                ci.cancel();
            }
        }
    }
}
