package io.github.dracenw.asvo.upscale;

import com.mojang.renderpearl.api.textures.GpuTexture;

/**
 * Duck interface implemented by {@code VulkanCommandEncoderMixin} so
 * {@link AsvoUpscaler} can encode native Apple MetalFX Spatial upscaling
 * commands into KosmicKrisp's intercepted command stream.
 */
public interface AsvoMetalFxEncoder {
    boolean asvo$encodeMetalFxSpatial(GpuTexture src, GpuTexture dst, int inW, int inH, int outW, int outH);
}
