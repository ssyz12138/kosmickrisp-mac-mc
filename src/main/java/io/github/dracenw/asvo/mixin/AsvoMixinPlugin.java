package io.github.dracenw.asvo.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.io.InputStream;
import java.util.List;
import java.util.Set;

/** Conditionally enables optional third-party mod mixins (e.g., Iris) only when present at runtime. */
public class AsvoMixinPlugin implements IMixinConfigPlugin {
    private static final String IRIS_PIPELINE_MIXIN = "io.github.dracenw.asvo.mixin.IrisVulkanGraphicsPipelineMixin";
    private static final String IRIS_TARGETS_MIXIN = "io.github.dracenw.asvo.mixin.IrisRenderTargetsMixin";
    private static final String IRIS_SHADOW_DIRECTIVES_MIXIN = "io.github.dracenw.asvo.mixin.IrisPackShadowDirectivesMixin";
    private static final String IRIS_PIPELINE_RESOURCE = "net/irisshaders/iris/vulkan/VulkanGraphicsPipeline.class";
    private static final String IRIS_TARGETS_RESOURCE = "net/irisshaders/iris/targets/RenderTargets.class";
    private static final String IRIS_SHADOW_DIRECTIVES_RESOURCE = "net/irisshaders/iris/shaderpack/properties/PackShadowDirectives.class";

    private boolean irisPipelinePresent;
    private boolean irisTargetsPresent;
    private boolean irisShadowDirectivesPresent;

    @Override
    public void onLoad(String mixinPackage) {
        this.irisPipelinePresent = hasResource(IRIS_PIPELINE_RESOURCE);
        this.irisTargetsPresent = hasResource(IRIS_TARGETS_RESOURCE);
        this.irisShadowDirectivesPresent = hasResource(IRIS_SHADOW_DIRECTIVES_RESOURCE);
    }

    private static boolean hasResource(String resource) {
        try (InputStream in = MixinService.getService().getResourceAsStream(resource)) {
            if (in != null) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        ClassLoader cl = AsvoMixinPlugin.class.getClassLoader();
        return cl != null && cl.getResource(resource) != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (IRIS_PIPELINE_MIXIN.equals(mixinClassName)) {
            return irisPipelinePresent;
        }
        if (IRIS_TARGETS_MIXIN.equals(mixinClassName)) {
            return irisTargetsPresent;
        }
        if (IRIS_SHADOW_DIRECTIVES_MIXIN.equals(mixinClassName)) {
            return irisShadowDirectivesPresent;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
