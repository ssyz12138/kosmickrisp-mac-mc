package io.github.dracenw.asvo;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Runtime OS, CPU architecture, and loader-provided path helper for ASVO.
 */
public final class AsvoPlatform {
    private static final String OS_NAME = System.getProperty("os.name", "");
    private static final String OS_ARCH = System.getProperty("os.arch", "");
    private static final String OS_VERSION = System.getProperty("os.version", "");
    private static final boolean MAC_OS = OS_NAME.toLowerCase(Locale.ROOT).contains("mac");
    private static final boolean ARM64 = "aarch64".equalsIgnoreCase(OS_ARCH) || "arm64".equalsIgnoreCase(OS_ARCH);

    private static volatile Path gameDir = Path.of(".");

    private AsvoPlatform() {}

    public static void setGameDir(Path dir) {
        if (dir != null) {
            gameDir = dir.toAbsolutePath().normalize();
        }
    }

    public static Path gameDir() {
        return gameDir;
    }

    public static boolean isMacOs() {
        return MAC_OS;
    }

    public static boolean isArm64() {
        return ARM64;
    }

    public static boolean isAppleSilicon() {
        return MAC_OS && ARM64;
    }

    public static int macOsMajorVersion() {
        if (!MAC_OS || OS_VERSION.isBlank()) {
            return 0;
        }
        int dot = OS_VERSION.indexOf('.');
        String head = dot >= 0 ? OS_VERSION.substring(0, dot) : OS_VERSION;
        try {
            return Integer.parseInt(head.trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public static boolean isKosmicKrispSupportedOs() {
        return isAppleSilicon() && macOsMajorVersion() >= 26;
    }

    public static String summary() {
        return OS_NAME + " " + OS_VERSION + " (" + OS_ARCH + ")";
    }
}
