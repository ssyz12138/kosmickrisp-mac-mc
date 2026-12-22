package io.github.dracenw.asvo.upscale;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import io.github.dracenw.asvo.AsvoMod;
import io.github.dracenw.asvo.config.AsvoConfig;
import io.github.dracenw.asvo.driver.AsvoDriverBootstrap;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

/**
 * Spatial upscaler bridging a scaled 3D {@link RenderTarget} back onto the native Retina main target.
 */
public final class AsvoUpscaler {
    private static final Supplier<String> PASS_LABEL = () -> "ASVO Spatial Upscale";
    private static final Identifier CAS_PIPELINE_ID = Identifier.fromNamespaceAndPath("asvo", "pipeline/cas_upscale");
    private static final Identifier CAS_FRAGMENT_ID = Identifier.fromNamespaceAndPath("asvo", "core/asvo_cas");

    private static RenderPipeline casPipeline;
    private static float compiledSharpness = Float.NaN;
    private static boolean casCompileFailed;
    private static boolean loggedActive;
    private static volatile VulkanCommandEncoder activeCommandEncoder;

    private AsvoUpscaler() {}

    public static void setActiveCommandEncoder(VulkanCommandEncoder encoder) {
        activeCommandEncoder = encoder;
    }

    public static float effectiveRenderScale() {
        return AsvoConfig.dynamicResolution
                ? AsvoDynamicResolution.currentScale()
                : AsvoConfig.renderScale;
    }

    public static boolean isScalingActive(int nativeW, int nativeH) {
        return AsvoConfig.isActive()
                && effectiveRenderScale() < 0.995f
                && nativeW >= 64
                && nativeH >= 64;
    }

    public static int scaledDim(int nativeDim) {
        int scaled = Math.max(32, Math.round(nativeDim * effectiveRenderScale()));
        if (scaled >= 64) {
            scaled &= ~1;
        }
        return Math.min(nativeDim, scaled);
    }

    public static void upscaleToNative(RenderTarget src, RenderTarget dst) {
        if (src == null || dst == null || src.getColorTextureView() == null || dst.getColorTextureView() == null) {
            return;
        }
        boolean preferMetalFx = "auto".equalsIgnoreCase(AsvoConfig.upscalerMode)
                || "metalfx".equalsIgnoreCase(AsvoConfig.upscalerMode);
        // MTLFXSpatialScaler supports up to 2x per axis; fall back to CAS at 30%-45% scale.
        boolean withinMetalFxRatio = dst.width <= src.width * 2 && dst.height <= src.height * 2;
        if (preferMetalFx
                && withinMetalFxRatio
                && AsvoDriverBootstrap.isMetalFxSpatialAvailable()
                && src.getColorTexture() != null
                && dst.getColorTexture() != null
                && activeCommandEncoder instanceof AsvoMetalFxEncoder metalFx
                && metalFx.asvo$encodeMetalFxSpatial(
                        src.getColorTexture(), dst.getColorTexture(),
                        src.width, src.height, dst.width, dst.height)) {
            logUpscalerActive(src, dst, "metalfx-spatial");
            return;
        }
        CompiledRenderPipeline compiled = selectPipeline();
        if (compiled == null) {
            return;
        }
        String fallbackMode = casCompileFailed
                ? "linear-fallback"
                : (preferMetalFx ? "cas-fallback" : AsvoConfig.upscalerMode);
        logUpscalerActive(src, dst, fallbackMode);
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                PASS_LABEL, RenderPassLayouts.COLOR_ONLY, dst.getColorTextureView(), Optional.empty())) {
            pass.setPipeline(compiled);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform(
                    "InSampler",
                    src.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void logUpscalerActive(RenderTarget src, RenderTarget dst, String mode) {
        if (loggedActive) {
            return;
        }
        loggedActive = true;
        long savedPct = Math.round((1.0 - ((double) src.width * src.height) / ((double) dst.width * dst.height)) * 100.0);
        AsvoMod.LOGGER.info(
                "[ASVO] 3D Spatial Upscaler active: {}x{} -> {}x{} (scale={}, pixels=-{}%, mode={})",
                src.width, src.height, dst.width, dst.height,
                effectiveRenderScale(), savedPct, mode);
    }

    private static CompiledRenderPipeline selectPipeline() {
        boolean wantCas = !"linear".equalsIgnoreCase(AsvoConfig.upscalerMode);
        if (wantCas && !casCompileFailed) {
            try {
                float sharpness = AsvoConfig.casSharpness;
                if (casPipeline == null || Float.compare(compiledSharpness, sharpness) != 0) {
                    casPipeline = RenderPipeline.builder()
                            .withLocation(CAS_PIPELINE_ID)
                            // 26.4 removed core/screenquad; the full-screen
                            // triangle provides the same location-0 texCoord.
                            .withVertexShader("core/screentriangle")
                            .withFragmentShader(CAS_FRAGMENT_ID)
                            .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
                            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                            .withColorTargetState(ColorTargetState.DEFAULT)
                            .withShaderDefine("ASVO_CAS_SHARPNESS", sharpness)
                            .build();
                    compiledSharpness = sharpness;
                }
                CompiledRenderPipeline compiled = RenderSystem.getCompiledPipelineNullable(
                        casPipeline, RenderPassLayouts.COLOR_ONLY.subpass(0));
                if (compiled != null) {
                    return compiled;
                }
            } catch (Throwable t) {
                casCompileFailed = true;
                AsvoMod.LOGGER.warn("[ASVO] CAS upscaler shader failed to compile; falling back to linear TRACY_BLIT", t);
            }
        }
        return RenderSystem.getCompiledPipelineNullable(
                RenderPipelines.TRACY_BLIT, RenderPassLayouts.COLOR_ONLY.subpass(0));
    }
}
