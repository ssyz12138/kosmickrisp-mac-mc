package io.github.dracenw.asvo.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import com.mojang.renderpearl.backend.vulkan.init.VulkanFeature;
import io.github.dracenw.asvo.config.AsvoConfig;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(value = VulkanFeatureSets.class, remap = false)
public class VulkanFeatureSetsMixin {
    @Inject(method = "optionalFeatureSets", at = @At("RETURN"), cancellable = true)
    private static void asvo$addFloat16OptionalFeature(CallbackInfoReturnable<Set<FeatureSet>> cir) {
        if (!AsvoConfig.isActive() || !AsvoConfig.fp16Shaders) {
            return;
        }
        Set<FeatureSet> base = cir.getReturnValue();
        ObjectOpenHashSet<FeatureSet> extended = new ObjectOpenHashSet<>(base);
        extended.add(new FeatureSet(
                "ASVO Shader Float16",
                Set.of(),
                Set.of(new VulkanFeature(VulkanFeatureSets.VK12_FEATURES_STRUCT, "shaderFloat16"))
        ));
        cir.setReturnValue(extended);
    }
}
