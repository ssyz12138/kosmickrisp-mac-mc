package io.github.dracenw.asvo.tbdr;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;

/**
 * Bridge between {@code VulkanRenderPassMixin} and {@code VulkanCommandEncoderMixin} for stitched
 * pass aliasing checks and transient vertex/index buffer write redirection.
 */
public interface AsvoRenderPassStitcher {
    void asvo$checkSampledTextureAliasing(GpuTexture texture);

    GpuBufferSlice asvo$resolveRedirectedVertexSlice(GpuBufferSlice slice);

    GpuBufferSlice asvo$resolveRedirectedIndexBuffer(GpuBuffer buffer);
}
