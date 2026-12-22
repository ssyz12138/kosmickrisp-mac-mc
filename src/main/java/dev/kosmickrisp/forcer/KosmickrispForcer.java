package dev.kosmickrisp.forcer;

import io.github.dracenw.asvo.AsvoPlatform;
import io.github.dracenw.asvo.config.AsvoConfig;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * Fabric pre-launch entrypoint.
 *
 * <p>This runs before Minecraft's {@code Main.main}, and therefore before
 * {@code NativeLibrariesBootstrap.tryLoadingVulkan()} has a chance to make LWJGL
 * load MoltenVK. Everything in this class is deliberately best-effort: if the
 * platform, FFM native access, or the bundled binaries are unavailable, the
 * game must continue with its normal LWJGL/MoltenVK path.</p>
 */
public final class KosmickrispForcer implements PreLaunchEntrypoint {
    public static final String MOD_ID = "kosmickrisp-forcer";
    public static final Logger LOGGER = LoggerFactory.getLogger("KosmicKrisp Forcer");

    private static final String DISABLE_PROPERTY = "kosmickrisp-forcer.disable";
    private static final String DISABLE_ENV = "KOSMICKRISP_FORCER_DISABLE";

    @Override
    public void onPreLaunch() {
        // The shared optimization config (config/asvo.properties) decides whether
        // the bundled driver is activated (use_bundled_kosmickrisp) and how the
        // upscaler behaves. Load it here so this pre-launch decision and the later
        // client entrypoint (AsvoMod.init) observe exactly the same values.
        AsvoPlatform.setGameDir(FabricLoader.getInstance().getGameDir());
        AsvoConfig.load();

        if (isDisabled()) {
            LOGGER.info("Disabled by {} or {}=1; keeping the launcher's Vulkan driver.",
                    "-D" + DISABLE_PROPERTY + "=true", DISABLE_ENV);
            return;
        }

        PlatformSupport platform = PlatformSupport.detect();
        if (!platform.supportsKosmicKrisp()) {
            LOGGER.info("Skipping bundled Mesa KosmicKrisp: requires Apple Silicon + macOS 26+ "
                    + "(detected {}). LWJGL will use its normal Vulkan driver.", platform.describe());
            return;
        }

        if (!AsvoConfig.useBundledKosmicKrisp) {
            LOGGER.info("Bundled Mesa KosmicKrisp activation is disabled by config "
                    + "(config/asvo.properties use_bundled_kosmickrisp=false); "
                    + "keeping the launcher's Vulkan driver.");
            return;
        }

        try {
            Optional<DriverBootstrap.Activation> activation =
                    DriverBootstrap.activate(FabricLoader.getInstance().getGameDir());
            if (activation.isPresent()) {
                DriverBootstrap.Activation a = activation.get();
                LOGGER.info("Using bundled Mesa KosmicKrisp through the Vulkan loader at {} (ICD: {}). "
                        + "VK_DRIVER_FILES was set with Java 25 FFM setenv; "
                        + "org.lwjgl.vulkan.libname was rebound from '{}' to '{}'.",
                        a.loaderPath(), a.icdPath(), a.previousVulkanLibraryProperty(), a.loaderPath());
            }
        } catch (Throwable t) {
            // Never prevent Minecraft from starting because a graphics-driver switch failed.
            LOGGER.error("Could not activate the bundled Mesa KosmicKrisp driver. "
                    + "Continuing with the launcher's normal LWJGL/MoltenVK driver.", t);
        }
    }

    private static boolean isDisabled() {
        if (Boolean.getBoolean(DISABLE_PROPERTY)) {
            return true;
        }
        String env = System.getenv(DISABLE_ENV);
        return env != null && !env.isBlank() && !"0".equals(env.trim());
    }
}
