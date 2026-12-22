package dev.kosmickrisp.forcer;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

/**
 * Java 25 Foreign Function &amp; Memory bindings for the C environment API.
 *
 * <p>Why native {@code setenv} and not {@code System.putenv}? Java has no
 * supported Java API for changing the process environment. The Vulkan loader
 * reads {@code VK_DRIVER_FILES} with the C {@code getenv} function, so the
 * environment must be changed in libc before the loader is opened.</p>
 */
final class NativeEnvironment {
    private static final String SETENV_SYMBOL = "setenv";
    private static final String GETENV_SYMBOL = "getenv";

    private static volatile MethodHandle setenvHandle;
    private static volatile MethodHandle getenvHandle;

    private NativeEnvironment() {
    }

    /**
     * Calls {@code int setenv(const char *name, const char *value, int overwrite)}.
     */
    static boolean setenv(String name, String value) throws Throwable {
        MethodHandle handle = setenvHandle;
        if (handle == null) {
            Linker linker = Linker.nativeLinker();
            MemorySegment symbol = linker.defaultLookup().find(SETENV_SYMBOL)
                    .orElseThrow(() -> new UnsatisfiedLinkError("libc symbol not found: " + SETENV_SYMBOL));
            handle = linker.downcallHandle(symbol, FunctionDescriptor.of(
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            setenvHandle = handle;
        }

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment cName = arena.allocateFrom(name);
            MemorySegment cValue = arena.allocateFrom(value);
            int result = (int) handle.invokeExact(cName, cValue, 1);
            return result == 0;
        }
    }

    /**
     * Calls {@code char *getenv(const char *name)}. This is only used for
     * diagnostic logging; note that {@link System#getenv()} keeps an immutable
     * snapshot from JVM startup and does not reflect native setenv calls.
     */
    static String getenv(String name) throws Throwable {
        MethodHandle handle = getenvHandle;
        if (handle == null) {
            Linker linker = Linker.nativeLinker();
            MemorySegment symbol = linker.defaultLookup().find(GETENV_SYMBOL)
                    .orElseThrow(() -> new UnsatisfiedLinkError("libc symbol not found: " + GETENV_SYMBOL));
            handle = linker.downcallHandle(symbol, FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            getenvHandle = handle;
        }

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment cName = arena.allocateFrom(name);
            MemorySegment value = (MemorySegment) handle.invokeExact(cName);
            if (value.equals(MemorySegment.NULL)) {
                return null;
            }
            return value.reinterpret(65536).getString(0);
        }
    }
}
