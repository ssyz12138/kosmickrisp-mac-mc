package io.github.dracenw.asvo.mixin;

import com.mojang.renderpearl.api.textures.GpuTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.irisshaders.iris.targets.RenderTargets", remap = false)
public class IrisRenderTargetsMixin {
    @Shadow
    private GpuTexture currentDepthTexture;

    @Shadow
    private int cachedDepthBufferVersion;

    @Inject(
            method = "resizeIfNeeded(ILcom/mojang/renderpearl/api/textures/GpuTexture;IILnet/irisshaders/iris/gl/texture/DepthBufferFormat;Lnet/irisshaders/iris/shaderpack/properties/PackDirectives;)Z",
            at = @At("HEAD")
    )
    private void asvo$detectDepthTextureSwap(
            int newDepthBufferVersion,
            GpuTexture newDepthTexture,
            int newWidth,
            int newHeight,
            @Coerce Object newDepthFormat,
            @Coerce Object packDirectives,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (this.currentDepthTexture != newDepthTexture) {
            this.cachedDepthBufferVersion = Integer.MIN_VALUE;
        }
    }
}
