package io.github.dracenw.asvo.driver;

import io.github.dracenw.asvo.AsvoMod;
import io.github.dracenw.asvo.AsvoPlatform;
import io.github.dracenw.asvo.config.AsvoConfig;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.FunctionProvider;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.vulkan.VK;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Applies Vulkan loader/ICD and Metal HUD configuration via process {@code setenv} and JVM system
 * properties before RenderPearl/LWJGL initializes Vulkan.
 */
public final class AsvoDriverBootstrap {
    private static final String DRIVER_VERSION_DIR = "kosmickrisp-exp-5c23a0a-mfx";
    private static final String LOADER_RESOURCE = "/META-INF/asvo-driver/macos-arm64/libvulkan.1.dylib";
    private static final String ICD_RESOURCE = "/META-INF/asvo-driver/macos-arm64/libvulkan_kosmickrisp.dylib";
    private static volatile MethodHandle setenvHandle;
    private static volatile String activeLoaderPath;
    private static volatile boolean metalFxSpatialAvailable;

    private AsvoDriverBootstrap() {}

    public static String getActiveLoaderPath() {
        return activeLoaderPath;
    }

    public static boolean isMetalFxSpatialAvailable() {
        return metalFxSpatialAvailable;
    }

    public static void apply() {
        if (!AsvoConfig.isActive()) {
            return;
        }

        if (AsvoConfig.metalHud && setEnv("MTL_HUD_ENABLED", "1")) {
            AsvoMod.LOGGER.info("[ASVO] Enabled Metal Performance HUD (MTL_HUD_ENABLED=1)");
        }

        String customIcd = AsvoConfig.vkDriverFilesPath;
        String customLoader = AsvoConfig.vulkanLoaderPath;
        if (!customIcd.isBlank() || !customLoader.isBlank()) {
            applyCustomPaths(customIcd, customLoader);
            return;
        }

        if (AsvoConfig.useBundledKosmicKrisp) {
            activateBundledKosmicKrisp();
        }
    }

    private static void applyCustomPaths(String icdPath, String loaderPath) {
        if (!icdPath.isBlank()) {
            Path p = Path.of(icdPath).toAbsolutePath().normalize();
            if (Files.isRegularFile(p)) {
                if (setEnv("VK_DRIVER_FILES", p.toString())) {
                    AsvoMod.LOGGER.info("[ASVO] Set VK_DRIVER_FILES={} via FFM setenv", p);
                }
            } else {
                AsvoMod.LOGGER.warn("[ASVO] vk_driver_files target not found: {}", icdPath);
            }
        }
        if (!loaderPath.isBlank()) {
            Path p = Path.of(loaderPath).toAbsolutePath().normalize();
            if (Files.isRegularFile(p)) {
                bindLoader(p.toString());
            } else {
                AsvoMod.LOGGER.warn("[ASVO] vulkan_loader target not found: {}", loaderPath);
            }
        }
    }

    private static void activateBundledKosmicKrisp() {
        if (!AsvoPlatform.isKosmicKrispSupportedOs()) {
            AsvoMod.LOGGER.info(
                    "[ASVO] Skipping bundled KosmicKrisp (requires Apple Silicon + macOS 26+, detected {}); falling back to default MoltenVK",
                    AsvoPlatform.summary());
            return;
        }
        // The mod's own pre-launch bootstrap (dev.kosmickrisp.forcer) may already
        // have staged and rebound the bundled driver. In that case skip the
        // duplicate staging below, remember the active loader for the LWJGL
        // rebinding checks, and still arm the driver's MetalFX Spatial channel
        // (MESA_KK_MFX must be set before the ICD is loaded by the Vulkan
        // loader, which happens later during backend creation).
        String preStagedLoader = System.getProperty("org.lwjgl.vulkan.libname");
        if (preStagedLoader != null && !preStagedLoader.isBlank()) {
            activeLoaderPath = preStagedLoader;
            if (setEnv("MESA_KK_MFX", "1")) {
                metalFxSpatialAvailable = true;
                if (Boolean.getBoolean("asvo.metalfx_log")) {
                    setEnv("MESA_KK_MFX_LOG", "1");
                }
                AsvoMod.LOGGER.info(
                        "[ASVO] Bundled KosmicKrisp already staged by the pre-launch bootstrap; "
                                + "armed MetalFX Spatial (MESA_KK_MFX=1), loader={}",
                        preStagedLoader);
            }
            return;
        }
        URL loaderUrl = AsvoDriverBootstrap.class.getResource(LOADER_RESOURCE);
        URL icdUrl = AsvoDriverBootstrap.class.getResource(ICD_RESOURCE);
        if (loaderUrl == null || icdUrl == null) {
            AsvoMod.LOGGER.info("[ASVO] Bundled KosmicKrisp binaries not present in JAR; using external/default Vulkan driver");
            return;
        }
        Path driverDir = AsvoPlatform.gameDir().resolve("cache").resolve("asvo").resolve("driver").resolve(DRIVER_VERSION_DIR);
        try {
            Files.createDirectories(driverDir);
            Path loaderOut = extractResource(loaderUrl, driverDir.resolve("libvulkan.1.dylib"));
            Path kosmicOut = extractResource(icdUrl, driverDir.resolve("libvulkan_kosmickrisp.dylib"));
            Path icdJson = writeIcdManifest(driverDir.resolve("libkosmickrisp_icd.json"), kosmicOut);

            if (!setEnv("VK_DRIVER_FILES", icdJson.toString())) {
                return;
            }
            if (setEnv("MESA_KK_MFX", "1")) {
                metalFxSpatialAvailable = true;
                if (Boolean.getBoolean("asvo.metalfx_log")) {
                    setEnv("MESA_KK_MFX_LOG", "1");
                }
            }
            bindLoader(loaderOut.toString());
            AsvoMod.LOGGER.info("[ASVO] Activated bundled KosmicKrisp (Vulkan 1.4.368 Mesa main + 5 MRs + MetalFX Spatial) from {} (zero launcher args required)",
                    driverDir);
        } catch (IOException e) {
            AsvoMod.LOGGER.warn("[ASVO] Failed to stage bundled KosmicKrisp in {}; falling back to default MoltenVK",
                    driverDir, e);
        }
    }

    private static void bindLoader(String loaderPath) {
        String prevConfigured = Configuration.VULKAN_LIBRARY_NAME.get();
        activeLoaderPath = loaderPath;
        if (Configuration.VULKAN_EXPLICIT_INIT.get() == null) {
            Configuration.VULKAN_EXPLICIT_INIT.set(Boolean.TRUE);
        }
        System.setProperty("org.lwjgl.vulkan.libname", loaderPath);
        Configuration.VULKAN_LIBRARY_NAME.set(loaderPath);
        if (prevConfigured != null && !prevConfigured.equals(loaderPath)) {
            AsvoMod.LOGGER.info("[ASVO] Overrode pre-existing org.lwjgl.vulkan.libname '{}' -> '{}'",
                    prevConfigured, loaderPath);
        } else {
            AsvoMod.LOGGER.info("[ASVO] Configured org.lwjgl.vulkan.libname={}", loaderPath);
        }

        try {
            FunctionProvider fp;
            try {
                fp = VK.getFunctionProvider();
            } catch (IllegalStateException notCreatedYet) {
                fp = null;
            }
            if (fp instanceof SharedLibrary sl && !loaderPath.equals(sl.getPath())) {
                String oldPath = sl.getPath();
                VK.destroy();
                VK.create(loaderPath);
                AsvoMod.LOGGER.info("[ASVO] Rebound LWJGL VK loader from '{}' -> '{}'", oldPath, loaderPath);
            }
        } catch (Throwable t) {
            AsvoMod.LOGGER.warn("[ASVO] Failed to check/rebind pre-initialized LWJGL VK loader", t);
        }
    }

    private static Path extractResource(URL url, Path target) throws IOException {
        long expectedLen = url.openConnection().getContentLengthLong();
        if (expectedLen > 0 && Files.isRegularFile(target) && Files.size(target) == expectedLen) {
            return target;
        }
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        try (InputStream in = url.openStream()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        }
        moveReplacing(tmp, target);
        return target;
    }

    private static Path writeIcdManifest(Path icdJson, Path kosmicDylib) throws IOException {
        String escapedLib = kosmicDylib.toString().replace("\\", "\\\\").replace("\"", "\\\"");
        String json = "{\n    \"file_format_version\": \"1.0.0\",\n    \"ICD\": {\n        \"library_path\": \""
                + escapedLib + "\",\n        \"api_version\": \"1.4.0\"\n    }\n}\n";
        if (Files.isRegularFile(icdJson) && Files.readString(icdJson, StandardCharsets.UTF_8).equals(json)) {
            return icdJson;
        }
        Path tmp = icdJson.resolveSibling(icdJson.getFileName() + ".tmp");
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        moveReplacing(tmp, icdJson);
        return icdJson;
    }

    private static void moveReplacing(Path src, Path dst) throws IOException {
        try {
            Files.move(src, dst, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static boolean setEnv(String name, String value) {
        try {
            MethodHandle handle = resolveSetenv();
            if (handle == null) {
                return false;
            }
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment k = arena.allocateFrom(name);
                MemorySegment v = arena.allocateFrom(value);
                int rc = (int) handle.invokeExact(k, v, 1);
                if (rc != 0) {
                    AsvoMod.LOGGER.warn("[ASVO] libc setenv({}) returned {}", name, rc);
                    return false;
                }
                return true;
            }
        } catch (Throwable t) {
            AsvoMod.LOGGER.warn("[ASVO] Failed to invoke libc setenv({})", name, t);
            return false;
        }
    }

    private static MethodHandle resolveSetenv() {
        MethodHandle cached = setenvHandle;
        if (cached != null) {
            return cached;
        }
        Linker linker = Linker.nativeLinker();
        MemorySegment symbol = linker.defaultLookup().find("setenv").orElse(null);
        if (symbol == null) {
            AsvoMod.LOGGER.warn("[ASVO] Could not resolve libc symbol 'setenv'");
            return null;
        }
        MethodHandle handle = linker.downcallHandle(
                symbol,
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT)
        );
        setenvHandle = handle;
        return handle;
    }
}
