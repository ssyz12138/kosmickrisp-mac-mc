package dev.kosmickrisp.forcer;

import org.lwjgl.system.Configuration;
import org.lwjgl.system.FunctionProvider;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.vulkan.VK;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;

/**
 * Stages the bundled Vulkan loader + KosmicKrisp ICD, switches the process
 * environment, and points LWJGL's Vulkan binding at the bundled loader.
 *
 * <p>The call to {@link NativeEnvironment#setenv(String, String)} is the
 * crucial part: the Khronos Vulkan loader reads {@code VK_DRIVER_FILES} using
 * libc {@code getenv}. Java's environment map is an immutable startup snapshot,
 * so a normal {@code System.setProperty} cannot make that happen.</p>
 */
final class DriverBootstrap {
    private static final String BUNDLE_ID = "mesa-kosmickrisp-1.4.368-5c23a0a-arm64";

    private static final String NATIVE_RESOURCE_ROOT =
            "/META-INF/kkforcer/native/macos-arm64/";
    private static final String LOADER_RESOURCE = NATIVE_RESOURCE_ROOT + "libvulkan.1.dylib";
    private static final String DRIVER_RESOURCE = NATIVE_RESOURCE_ROOT + "libvulkan_kosmickrisp.dylib";

    private static final String LOADER_FILE = "libvulkan.1.dylib";
    private static final String DRIVER_FILE = "libvulkan_kosmickrisp.dylib";
    private static final String ICD_FILE = "kosmickrisp_icd.json";

    // These hashes make sure an interrupted copy or a stale cache can never be
    // passed to dlopen. Keep in sync with the binaries in src/main/resources.
    private static final long LOADER_SIZE = 1_555_360L;
    private static final String LOADER_SHA256 =
            "0bcd62c6b3bcba4ef7c82344da3eb058892bb00b56b75ac6a6e7c8765a208c85";
    private static final long DRIVER_SIZE = 9_455_720L;
    private static final String DRIVER_SHA256 =
            "1ae63b469bf7d4b1c508a2f7337477829092065b2a721783b5b7d6848051e293";

    private static final String VULKAN_LIBRARY_PROPERTY = "org.lwjgl.vulkan.libname";
    private static final String FORCE_PROPERTY = "kosmickrisp-forcer.force";

    /**
     * @param loaderPath path the LWJGL binding now points at
     * @param icdPath    the JSON manifest passed to the Vulkan loader
     * @param previousVulkanLibraryProperty the old org.lwjgl.vulkan.libname, for logging
     */
    record Activation(Path driverDir, Path loaderPath, Path icdPath,
                      String previousVulkanLibraryProperty) {
    }

    private DriverBootstrap() {
    }

    /**
     * @return present when this launch switched to the bundled driver; empty
     *         when a user-supplied / launcher-supplied ICD override was left
     *         alone
     */
    static Optional<Activation> activate(Path gameDirectory) throws IOException {
        String configuredDriverFiles = nonBlank(System.getenv("VK_DRIVER_FILES"));
        String legacyIcdFilenames = nonBlank(System.getenv("VK_ICD_FILENAMES"));
        boolean force = Boolean.getBoolean(FORCE_PROPERTY);

        if (!force && (configuredDriverFiles != null || legacyIcdFilenames != null)) {
            String existing = configuredDriverFiles != null
                    ? "VK_DRIVER_FILES=" + configuredDriverFiles
                    : "VK_ICD_FILENAMES=" + legacyIcdFilenames;
            KosmickrispForcer.LOGGER.info(
                    "Not overriding an existing Vulkan driver selection ({}). "
                            + "Unset it, or add -D{}=true, to let the bundled KosmicKrisp driver load.",
                    existing, FORCE_PROPERTY);
            return Optional.empty();
        }

        Path gameDir = gameDirectory.toAbsolutePath().normalize();
        Path cacheRoot = gameDir.resolve("cache").resolve("kosmickrisp-forcer");
        Path driverDir = cacheRoot.resolve("driver").resolve(BUNDLE_ID);
        Files.createDirectories(driverDir);

        Path loader = stageResource(LOADER_RESOURCE, driverDir.resolve(LOADER_FILE),
                LOADER_SIZE, LOADER_SHA256);
        Path driver = stageResource(DRIVER_RESOURCE, driverDir.resolve(DRIVER_FILE),
                DRIVER_SIZE, DRIVER_SHA256);
        Path icd = writeIcdManifest(driverDir.resolve(ICD_FILE), driver);

        // libc setenv, through Java 25's FFM API. After this point the Khronos
        // loader will resolve our absolute ICD manifest when it is first opened.
        setenvOrThrow("VK_DRIVER_FILES", icd.toString());
        setenvOrThrow("VK_ICD_FILENAMES", icd.toString()); // legacy alias read by older loaders
        verifyNativeEnvironment("VK_DRIVER_FILES", icd.toString());

        stageShaderCache(cacheRoot);

        String previousProperty = System.getProperty(VULKAN_LIBRARY_PROPERTY);
        bindLoader(loader);

        return Optional.of(new Activation(driverDir, loader, icd,
                previousProperty == null ? "<unset>" : previousProperty));
    }

    /**
     * Rebinds LWJGL without creating a Vulkan instance too early.
     *
     * <p>{@code NativeLibrariesBootstrap.tryLoadingVulkan()} owns the normal
     * {@code VK.create()} call. If we called {@code VK.create(loader)} here it
     * would make that later call throw "Vulkan has already been created", which
     * makes the game think Vulkan is unavailable. So if a provider was already
     * created before pre-launch, just destroy it; the game's own bootstrap will
     * create the provider again using the Configuration value set here.</p>
     */
    private static void bindLoader(Path loader) {
        String loaderPath = loader.toAbsolutePath().normalize().toString();
        String previousConfiguration = null;
        try {
            previousConfiguration = Configuration.VULKAN_LIBRARY_NAME.get();
        } catch (Throwable t) {
            KosmickrispForcer.LOGGER.warn("Could not read the current LWJGL Vulkan library name", t);
        }

        System.setProperty(VULKAN_LIBRARY_PROPERTY, loaderPath);
        Configuration.VULKAN_LIBRARY_NAME.set(loaderPath);

        // Minecraft 26.4 calls VK.create() itself from NativeLibrariesBootstrap.
        // Setting this makes explicit that LWJGL must not try to auto-create a
        // provider before that point.
        if (Configuration.VULKAN_EXPLICIT_INIT.get() == null) {
            Configuration.VULKAN_EXPLICIT_INIT.set(Boolean.TRUE);
        }

        try {
            FunctionProvider existing = VK.getFunctionProvider();
            String oldPath = existing instanceof SharedLibrary shared
                    ? shared.getPath() : existing.getClass().getName();
            KosmickrispForcer.LOGGER.warn(
                    "An LWJGL Vulkan provider was already loaded from '{}' before pre-launch. "
                            + "Unbinding it so NativeLibrariesBootstrap can create the new one with KosmicKrisp.",
                    oldPath);
            VK.destroy();
        } catch (IllegalStateException expected) {
            // The normal path: no Vulkan library loaded yet.
        } catch (Throwable t) {
            KosmickrispForcer.LOGGER.warn("Could not check for an already-loaded LWJGL Vulkan provider", t);
        }

        if (previousConfiguration != null && !previousConfiguration.equals(loaderPath)) {
            KosmickrispForcer.LOGGER.info(
                    "Overrode pre-existing LWJGL Vulkan library name '{}' -> '{}'",
                    previousConfiguration, loaderPath);
        }
    }

    private static void stageShaderCache(Path cacheRoot) throws IOException {
        String existing = nonBlank(System.getenv("MESA_SHADER_CACHE_DIR"));
        if (existing != null) {
            return;
        }
        Path shaderCache = cacheRoot.resolve("shader-cache");
        Files.createDirectories(shaderCache);
        setenvOrThrow("MESA_SHADER_CACHE_DIR", shaderCache.toAbsolutePath().normalize().toString());
        // Keep the cache from growing without bound on small unified-memory machines.
        if (nonBlank(System.getenv("MESA_SHADER_CACHE_MAX_SIZE")) == null) {
            setenvOrThrow("MESA_SHADER_CACHE_MAX_SIZE", "2G");
        }
    }

    private static Path stageResource(String resource, Path target, long expectedSize,
                                      String expectedSha256) throws IOException {
        if (isValid(target, expectedSize, expectedSha256)) {
            makeExecutable(target);
            return target;
        }

        URL url = DriverBootstrap.class.getResource(resource);
        if (url == null) {
            throw new IOException("Bundled resource is missing from the mod JAR: " + resource);
        }

        Path temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".tmp");
        try {
            MessageDigest digest = newSha256();
            long total = 0L;
            try (InputStream in = url.openStream();
                 OutputStream out = Files.newOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    out.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    total += read;
                }
            }

            String actualSha256 = HexFormat.of().formatHex(digest.digest());
            if (total != expectedSize || !actualSha256.equals(expectedSha256)) {
                throw new IOException("Bundled native resource failed verification: " + resource
                        + " (size=" + total + ", sha256=" + actualSha256 + ")");
            }

            makeExecutable(temp);
            atomicMove(temp, target);
        } finally {
            Files.deleteIfExists(temp);
        }
        return target;
    }

    private static Path writeIcdManifest(Path icdFile, Path driver) throws IOException {
        String expected = "{\n"
                + "  \"file_format_version\": \"1.0.0\",\n"
                + "  \"ICD\": {\n"
                + "    \"library_path\": \"" + jsonEscape(driver.toAbsolutePath().normalize().toString()) + "\",\n"
                + "    \"api_version\": \"1.4.0\"\n"
                + "  }\n"
                + "}\n";

        try {
            if (Files.isRegularFile(icdFile)
                    && Files.readString(icdFile, StandardCharsets.UTF_8).equals(expected)) {
                return icdFile;
            }
        } catch (IOException ignored) {
            // Rewrite the manifest below.
        }

        Path temp = Files.createTempFile(icdFile.getParent(), icdFile.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temp, expected, StandardCharsets.UTF_8);
            atomicMove(temp, icdFile);
        } finally {
            Files.deleteIfExists(temp);
        }
        return icdFile;
    }

    private static boolean isValid(Path target, long expectedSize, String expectedSha256) {
        try {
            if (!Files.isRegularFile(target) || Files.size(target) != expectedSize) {
                return false;
            }
            MessageDigest digest = newSha256();
            try (InputStream in = Files.newInputStream(target)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest()).equals(expectedSha256);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("Every Java runtime must provide SHA-256", e);
        }
    }

    private static void atomicMove(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void makeExecutable(Path file) {
        Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rwxr-xr-x");
        try {
            Files.setPosixFilePermissions(file, permissions);
        } catch (UnsupportedOperationException | IOException ignored) {
            // macOS always supports POSIX permissions; dlopen only needs read access anyway.
        }
    }

    private static void setenvOrThrow(String name, String value) throws IOException {
        try {
            if (!NativeEnvironment.setenv(name, value)) {
                throw new IOException("libc setenv(" + name + ") returned an error");
            }
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("Java 25 FFM setenv(" + name + ") failed. "
                    + "Minecraft 26.4 needs --enable-native-access=ALL-UNNAMED on the Java command line.", t);
        }
    }

    private static void verifyNativeEnvironment(String name, String expected) throws IOException {
        try {
            String actual = NativeEnvironment.getenv(name);
            if (!expected.equals(actual)) {
                throw new IOException("Native environment verification failed for " + name
                        + ": expected '" + expected + "', got '" + actual + "'");
            }
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("Could not verify " + name + " with native getenv", t);
        }
    }

    private static String jsonEscape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static String nonBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
