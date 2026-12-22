package io.github.dracenw.asvo.config;

import io.github.dracenw.asvo.AsvoMod;
import io.github.dracenw.asvo.AsvoPlatform;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Flat volatile configuration for ASVO modules (zero map lookups on render hot paths).
 */
public final class AsvoConfig {
    public static volatile boolean enabled = true;
    public static volatile boolean pipelineCache = true;
    public static volatile boolean umaZeroCopy = true;
    public static volatile boolean tbdrMemoryless = true;
    public static volatile boolean renderPassStitch = true;
    public static volatile boolean fp16Shaders = true;
    public static volatile float renderScale = 0.75f;
    public static volatile boolean dynamicResolution = true;
    public static volatile int drsTargetFps = 60;
    public static volatile float shadowScale = 0.75f;
    public static volatile float casSharpness = 0.65f;
    public static volatile String upscalerMode = "auto";
    public static volatile boolean allowNonAppleSilicon = false;
    public static volatile boolean useBundledKosmicKrisp = true;
    public static volatile String vulkanLoaderPath = "";
    public static volatile String vkDriverFilesPath = "";
    public static volatile boolean metalHud = false;

    private AsvoConfig() {}

    public static boolean isActive() {
        return enabled && (AsvoPlatform.isAppleSilicon() || allowNonAppleSilicon);
    }

    public static void load() {
        Path configPath = AsvoPlatform.gameDir().resolve("config").resolve("asvo.properties");
        Properties props = new Properties();
        if (Files.isRegularFile(configPath)) {
            try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
                props.load(reader);
            } catch (IOException e) {
                AsvoMod.LOGGER.warn("[ASVO] Failed to read {}, using defaults", configPath, e);
            }
        }

        enabled = parseBool(props, "enabled", true);
        pipelineCache = parseBool(props, "pipeline_cache", true);
        umaZeroCopy = parseBool(props, "uma_zero_copy", true);
        tbdrMemoryless = parseBool(props, "tbdr_memoryless", true);
        renderPassStitch = parseBoolWithSysProp(props, "render_pass_stitch", "asvo.render_pass_stitch", true);
        fp16Shaders = parseBoolWithSysProp(props, "fp16_shaders", "asvo.fp16_shaders", true);
        renderScale = parseFloat(props, "render_scale", "asvo.render_scale", 0.75f, 0.30f, 1.00f);
        dynamicResolution = parseBoolWithSysProp(props, "dynamic_resolution", "asvo.dynamic_resolution", true);
        drsTargetFps = parseInt(props, "drs_target_fps", "asvo.drs_target_fps", 60, 30, 120);
        shadowScale = parseFloat(props, "shadow_scale", "asvo.shadow_scale", 0.75f, 0.50f, 1.00f);
        casSharpness = parseFloat(props, "cas_sharpness", "asvo.cas_sharpness", 0.65f, 0.0f, 1.0f);
        upscalerMode = parseString(props, "upscaler", "asvo.upscaler", "auto");
        allowNonAppleSilicon = parseBool(props, "allow_non_apple_silicon", false);
        useBundledKosmicKrisp = parseBoolWithSysProp(props, "use_bundled_kosmickrisp", "asvo.use_bundled_kosmickrisp", true);
        vulkanLoaderPath = parseString(props, "vulkan_loader", "asvo.vulkan_loader", "");
        vkDriverFilesPath = parseString(props, "vk_driver_files", "asvo.vk_driver_files", "");
        metalHud = parseBoolWithSysProp(props, "metal_hud", "asvo.metal_hud", false);

        if (!Files.exists(configPath)) {
            writeConfigFile(configPath);
        }
    }

    public static void save() {
        writeConfigFile(AsvoPlatform.gameDir().resolve("config").resolve("asvo.properties"));
    }

    private static boolean parseBool(Properties props, String key, boolean fallback) {
        String raw = props.getProperty(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return Boolean.parseBoolean(raw.trim());
    }

    private static boolean parseBoolWithSysProp(Properties props, String key, String sysProp, boolean fallback) {
        String sys = System.getProperty(sysProp);
        if (sys != null && !sys.isBlank()) {
            return Boolean.parseBoolean(sys.trim());
        }
        return parseBool(props, key, fallback);
    }

    private static float parseFloat(Properties props, String key, String sysProp, float fallback, float min, float max) {
        String raw = System.getProperty(sysProp);
        if (raw == null || raw.isBlank()) {
            raw = props.getProperty(key);
        }
        if (raw != null && !raw.isBlank()) {
            try {
                float v = Float.parseFloat(raw.trim());
                if (Float.isFinite(v)) {
                    return Math.max(min, Math.min(max, v));
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    private static int parseInt(Properties props, String key, String sysProp, int fallback, int min, int max) {
        String raw = System.getProperty(sysProp);
        if (raw == null || raw.isBlank()) {
            raw = props.getProperty(key);
        }
        if (raw != null && !raw.isBlank()) {
            try {
                return Math.max(min, Math.min(max, Integer.parseInt(raw.trim())));
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    private static String parseString(Properties props, String key, String sysProp, String fallback) {
        String sys = System.getProperty(sysProp);
        if (sys != null && !sys.isBlank()) {
            return sys.trim();
        }
        String raw = props.getProperty(key);
        return (raw != null && !raw.isBlank()) ? raw.trim() : fallback;
    }

    private static void writeConfigFile(Path configPath) {
        try {
            Files.createDirectories(configPath.getParent());
            Properties defaults = new Properties();
            defaults.setProperty("enabled", Boolean.toString(enabled));
            defaults.setProperty("pipeline_cache", Boolean.toString(pipelineCache));
            defaults.setProperty("uma_zero_copy", Boolean.toString(umaZeroCopy));
            defaults.setProperty("tbdr_memoryless", Boolean.toString(tbdrMemoryless));
            defaults.setProperty("render_pass_stitch", Boolean.toString(renderPassStitch));
            defaults.setProperty("fp16_shaders", Boolean.toString(fp16Shaders));
            defaults.setProperty("render_scale", Float.toString(renderScale));
            defaults.setProperty("dynamic_resolution", Boolean.toString(dynamicResolution));
            defaults.setProperty("drs_target_fps", Integer.toString(drsTargetFps));
            defaults.setProperty("shadow_scale", Float.toString(shadowScale));
            defaults.setProperty("cas_sharpness", Float.toString(casSharpness));
            defaults.setProperty("upscaler", upscalerMode);
            defaults.setProperty("allow_non_apple_silicon", Boolean.toString(allowNonAppleSilicon));
            defaults.setProperty("use_bundled_kosmickrisp", Boolean.toString(useBundledKosmicKrisp));
            defaults.setProperty("vulkan_loader", vulkanLoaderPath);
            defaults.setProperty("vk_driver_files", vkDriverFilesPath);
            defaults.setProperty("metal_hud", Boolean.toString(metalHud));
            try (Writer writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
                defaults.store(writer, "Apple Silicon VK Optimization (ASVO) configuration");
            }
        } catch (IOException e) {
            AsvoMod.LOGGER.warn("[ASVO] Failed to write default config {}", configPath, e);
        }
    }
}
