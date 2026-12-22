package dev.kosmickrisp.forcer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Platform gate for the bundled arm64 KosmicKrisp driver.
 *
 * <p>KosmicKrisp needs the Metal 4 features first exposed on macOS 26 and an
 * Apple Silicon GPU. Other platforms (and Intel Macs / Rosetta) keep LWJGL's
 * normal driver path untouched.</p>
 */
final class PlatformSupport {
    private static final Path SYSTEM_VERSION_PLIST =
            Path.of("/System/Library/CoreServices/SystemVersion.plist");
    private static final Pattern PRODUCT_VERSION = Pattern.compile(
            "<key>\\s*ProductVersion\\s*</key>\\s*<string>\\s*([^<\\s]+)\\s*</string>");

    private final String osName;
    private final String osArch;
    private final String osVersion;
    private final int macOSMajor;

    private PlatformSupport(String osName, String osArch, String osVersion, int macOSMajor) {
        this.osName = osName;
        this.osArch = osArch;
        this.osVersion = osVersion;
        this.macOSMajor = macOSMajor;
    }

    static PlatformSupport detect() {
        String osName = System.getProperty("os.name", "unknown");
        String osArch = System.getProperty("os.arch", "unknown");
        String osVersion = System.getProperty("os.version", "unknown");
        return new PlatformSupport(osName, osArch, osVersion, detectMacOsMajor(osVersion));
    }

    boolean isMacOs() {
        String n = osName.toLowerCase(Locale.ROOT);
        return n.contains("mac") || n.contains("darwin");
    }

    boolean isAppleSilicon() {
        return isMacOs() && ("aarch64".equalsIgnoreCase(osArch) || "arm64".equalsIgnoreCase(osArch));
    }

    boolean supportsKosmicKrisp() {
        return isAppleSilicon() && macOSMajor >= 26;
    }

    String describe() {
        return osName + " " + osVersion + " (" + osArch + ", macOS major " + macOSMajor + ")";
    }

    private static int detectMacOsMajor(String osVersion) {
        int fromProperty = leadingInt(osVersion);
        // HotSpot normally reports the product version ("26.x") here. If a JVM
        // reports the Darwin kernel version ("25.x") instead, consult the plist.
        if (fromProperty >= 26) {
            return fromProperty;
        }
        int fromPlist = readMacOsMajorFromPlist();
        return fromPlist > 0 ? fromPlist : fromProperty;
    }

    private static int readMacOsMajorFromPlist() {
        try {
            String plist = Files.readString(SYSTEM_VERSION_PLIST, StandardCharsets.UTF_8);
            Matcher matcher = PRODUCT_VERSION.matcher(plist);
            if (matcher.find()) {
                return leadingInt(matcher.group(1));
            }
        } catch (IOException | RuntimeException ignored) {
            // The process may be sandboxed; the os.version property remains a useful fallback.
        }
        return 0;
    }

    private static int leadingInt(String value) {
        if (value == null) {
            return 0;
        }
        int end = 0;
        while (end < value.length() && Character.isDigit(value.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(value.substring(0, end));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
