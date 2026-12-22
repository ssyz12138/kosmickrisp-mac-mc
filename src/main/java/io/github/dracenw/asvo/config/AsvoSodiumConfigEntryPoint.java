package io.github.dracenw.asvo.config;

import io.github.dracenw.asvo.upscale.AsvoDynamicResolution;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPointForge;
import net.caffeinemc.mods.sodium.api.config.StorageEventHandler;
import net.caffeinemc.mods.sodium.api.config.option.OptionFlag;
import net.caffeinemc.mods.sodium.api.config.option.OptionImpact;
import net.caffeinemc.mods.sodium.api.config.structure.BooleanOptionBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.OptionGroupBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Registers ASVO graphics and driver options directly inside Sodium's Video Settings UI. */
@ConfigEntryPointForge("asvo")
public final class AsvoSodiumConfigEntryPoint implements ConfigEntryPoint {
    public enum UpscalerOption {
        AUTO("auto"),
        METALFX("metalfx"),
        CAS("cas"),
        LINEAR("linear");

        private final String configValue;

        UpscalerOption(String configValue) {
            this.configValue = configValue;
        }

        public String configValue() {
            return this.configValue;
        }

        public static UpscalerOption fromConfig(String raw) {
            if (raw != null) {
                for (UpscalerOption opt : values()) {
                    if (opt.configValue.equalsIgnoreCase(raw.trim())) {
                        return opt;
                    }
                }
            }
            return AUTO;
        }
    }

    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        StorageEventHandler storage = AsvoConfig::save;

        OptionGroupBuilder upscalingGroup = builder.createOptionGroup()
                .setName(Component.translatable("asvo.options.group.upscaling"))
                .addOption(builder.createIntegerOption(Identifier.fromNamespaceAndPath("asvo", "render_scale"))
                        .setName(Component.translatable("asvo.options.render_scale.name"))
                        .setTooltip(Component.translatable("asvo.options.render_scale.tooltip"))
                        .setImpact(OptionImpact.HIGH)
                        .setRange(30, 100, 5)
                        .setValueFormatter(v -> Component.literal(v + "%"))
                        .setDefaultValue(75)
                        .setBinding(v -> {
                            AsvoConfig.renderScale = v / 100.0f;
                            AsvoDynamicResolution.reset();
                        }, () -> Math.round(AsvoConfig.renderScale * 100.0f))
                        .setStorageHandler(storage))
                .addOption(boolOption(builder, storage, "dynamic_resolution", true, OptionImpact.HIGH,
                        v -> {
                            AsvoConfig.dynamicResolution = v;
                            AsvoDynamicResolution.reset();
                        }, () -> AsvoConfig.dynamicResolution))
                .addOption(builder.createIntegerOption(Identifier.fromNamespaceAndPath("asvo", "drs_target_fps"))
                        .setName(Component.translatable("asvo.options.drs_target_fps.name"))
                        .setTooltip(Component.translatable("asvo.options.drs_target_fps.tooltip"))
                        .setImpact(OptionImpact.MEDIUM)
                        .setRange(30, 120, 5)
                        .setValueFormatter(v -> Component.literal(v + " FPS"))
                        .setDefaultValue(60)
                        .setBinding(v -> AsvoConfig.drsTargetFps = v, () -> AsvoConfig.drsTargetFps)
                        .setStorageHandler(storage))
                .addOption(builder.createEnumOption(Identifier.fromNamespaceAndPath("asvo", "upscaler"), UpscalerOption.class)
                        .setName(Component.translatable("asvo.options.upscaler.name"))
                        .setTooltip(Component.translatable("asvo.options.upscaler.tooltip"))
                        .setImpact(OptionImpact.MEDIUM)
                        .setElementNameProvider(e -> Component.translatable("asvo.options.upscaler." + e.configValue()))
                        .setDefaultValue(UpscalerOption.AUTO)
                        .setBinding(e -> AsvoConfig.upscalerMode = e.configValue(), () -> UpscalerOption.fromConfig(AsvoConfig.upscalerMode))
                        .setStorageHandler(storage))
                .addOption(builder.createIntegerOption(Identifier.fromNamespaceAndPath("asvo", "cas_sharpness"))
                        .setName(Component.translatable("asvo.options.cas_sharpness.name"))
                        .setTooltip(Component.translatable("asvo.options.cas_sharpness.tooltip"))
                        .setImpact(OptionImpact.LOW)
                        .setRange(0, 100, 5)
                        .setValueFormatter(v -> Component.literal(v + "%"))
                        .setDefaultValue(65)
                        .setBinding(v -> AsvoConfig.casSharpness = v / 100.0f, () -> Math.round(AsvoConfig.casSharpness * 100.0f))
                        .setStorageHandler(storage))
                .addOption(builder.createIntegerOption(Identifier.fromNamespaceAndPath("asvo", "shadow_scale"))
                        .setName(Component.translatable("asvo.options.shadow_scale.name"))
                        .setTooltip(Component.translatable("asvo.options.shadow_scale.tooltip"))
                        .setImpact(OptionImpact.HIGH)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .setRange(50, 100, 5)
                        .setValueFormatter(v -> Component.literal(v + "%"))
                        .setDefaultValue(75)
                        .setBinding(v -> AsvoConfig.shadowScale = v / 100.0f, () -> Math.round(AsvoConfig.shadowScale * 100.0f))
                        .setStorageHandler(storage));

        OptionGroupBuilder gpuGroup = builder.createOptionGroup()
                .setName(Component.translatable("asvo.options.group.gpu"))
                .addOption(boolOption(builder, storage, "fp16_shaders", true, OptionImpact.HIGH,
                        v -> AsvoConfig.fp16Shaders = v, () -> AsvoConfig.fp16Shaders, OptionFlag.REQUIRES_GAME_RESTART))
                .addOption(boolOption(builder, storage, "uma_zero_copy", true, OptionImpact.MEDIUM,
                        v -> AsvoConfig.umaZeroCopy = v, () -> AsvoConfig.umaZeroCopy))
                .addOption(boolOption(builder, storage, "tbdr_memoryless", true, OptionImpact.MEDIUM,
                        v -> AsvoConfig.tbdrMemoryless = v, () -> AsvoConfig.tbdrMemoryless))
                .addOption(boolOption(builder, storage, "render_pass_stitch", true, OptionImpact.MEDIUM,
                        v -> AsvoConfig.renderPassStitch = v, () -> AsvoConfig.renderPassStitch))
                .addOption(boolOption(builder, storage, "pipeline_cache", true, OptionImpact.LOW,
                        v -> AsvoConfig.pipelineCache = v, () -> AsvoConfig.pipelineCache, OptionFlag.REQUIRES_GAME_RESTART));

        OptionGroupBuilder driverGroup = builder.createOptionGroup()
                .setName(Component.translatable("asvo.options.group.driver"))
                .addOption(boolOption(builder, storage, "enabled", true, OptionImpact.HIGH,
                        v -> AsvoConfig.enabled = v, () -> AsvoConfig.enabled, OptionFlag.REQUIRES_GAME_RESTART))
                .addOption(boolOption(builder, storage, "use_bundled_kosmickrisp", true, OptionImpact.HIGH,
                        v -> AsvoConfig.useBundledKosmicKrisp = v, () -> AsvoConfig.useBundledKosmicKrisp, OptionFlag.REQUIRES_GAME_RESTART))
                .addOption(boolOption(builder, storage, "metal_hud", false, OptionImpact.LOW,
                        v -> AsvoConfig.metalHud = v, () -> AsvoConfig.metalHud, OptionFlag.REQUIRES_GAME_RESTART));

        builder.registerOwnModOptions()
                .setName("Apple Silicon (ASVO)")
                .setColorTheme(builder.createColorTheme().setBaseThemeRGB(0x5AC8FA))
                .addPage(builder.createOptionPage()
                        .setName(Component.translatable("asvo.options.page.title"))
                        .addOptionGroup(upscalingGroup)
                        .addOptionGroup(gpuGroup)
                        .addOptionGroup(driverGroup));
    }

    private static BooleanOptionBuilder boolOption(
            ConfigBuilder builder,
            StorageEventHandler storage,
            String key,
            boolean defaultValue,
            OptionImpact impact,
            Consumer<Boolean> setter,
            Supplier<Boolean> getter,
            OptionFlag... flags
    ) {
        BooleanOptionBuilder opt = builder.createBooleanOption(Identifier.fromNamespaceAndPath("asvo", key))
                .setName(Component.translatable("asvo.options." + key + ".name"))
                .setTooltip(Component.translatable("asvo.options." + key + ".tooltip"))
                .setImpact(impact)
                .setDefaultValue(defaultValue)
                .setBinding(setter, getter)
                .setStorageHandler(storage);
        if (flags.length > 0) {
            opt.setFlags(flags);
        }
        return opt;
    }
}
