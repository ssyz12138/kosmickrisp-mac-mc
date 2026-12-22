package io.github.dracenw.asvo.mixin;

import io.github.dracenw.asvo.config.AsvoConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.irisshaders.iris.shaderpack.properties.PackShadowDirectives", remap = false)
public class IrisPackShadowDirectivesMixin {
    @Inject(method = "getResolution()I", at = @At("RETURN"), cancellable = true)
    private void asvo$scaleShadowResolution(CallbackInfoReturnable<Integer> cir) {
        if (!AsvoConfig.isActive() || AsvoConfig.shadowScale >= 0.995f) {
            return;
        }
        int orig = cir.getReturnValueI();
        if (orig > 256) {
            int scaled = Math.max(256, Math.round(orig * AsvoConfig.shadowScale) & ~15);
            cir.setReturnValue(scaled);
        }
    }
}
