package io.github.dracenw.asvo;

import io.github.dracenw.asvo.config.AsvoConfig;
import io.github.dracenw.asvo.driver.AsvoDriverBootstrap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Loader-agnostic entry point for Apple Silicon VK Optimization (ASVO).
 */
public final class AsvoMod {
    public static final String MOD_ID = "asvo";
    public static final Logger LOGGER = LoggerFactory.getLogger("ASVO");
    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);

    private AsvoMod() {}

    /**
     * Initializes platform paths and configuration once from the active client loader shell.
     */
    public static void init(Path gameDir, String loaderName) {
        if (!INITIALIZED.compareAndSet(false, true)) {
            return;
        }
        AsvoPlatform.setGameDir(gameDir);
        AsvoConfig.load();
        AsvoDriverBootstrap.apply();

        if (AsvoConfig.isActive()) {
            LOGGER.info("[ASVO] Initialized ({}) on {} | active=true (pipelineCache={}, umaZeroCopy={}, tbdrMemoryless={}, fp16Shaders={}, renderScale={}, upscaler={})",
                    loaderName, AsvoPlatform.summary(),
                    AsvoConfig.pipelineCache, AsvoConfig.umaZeroCopy, AsvoConfig.tbdrMemoryless,
                    AsvoConfig.fp16Shaders, AsvoConfig.renderScale, AsvoConfig.upscalerMode);
        } else {
            LOGGER.info("[ASVO] Initialized ({}) on {} | dormant (non-Apple-Silicon or disabled in config)",
                    loaderName, AsvoPlatform.summary());
        }
    }
}
