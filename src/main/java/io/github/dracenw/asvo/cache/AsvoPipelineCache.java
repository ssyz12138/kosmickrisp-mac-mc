package io.github.dracenw.asvo.cache;

import io.github.dracenw.asvo.AsvoMod;
import io.github.dracenw.asvo.AsvoPlatform;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkPipelineCacheCreateInfo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages one Vulkan {@code VkPipelineCache} handle per {@link VkDevice}, persisted to disk under
 * {@code <gameDir>/cache/asvo/}.
 */
public final class AsvoPipelineCache {
    private static final int MAX_CACHE_BYTES = 128 * 1024 * 1024;
    private static final int MIN_CACHE_HEADER_BYTES = 16;

    private final VkDevice vkDevice;
    private final Path cacheFile;
    private volatile long handle;
    private final int initialBytes;
    private final AtomicInteger pipelineHits = new AtomicInteger();
    private final AtomicInteger externalCacheHits = new AtomicInteger();

    private AsvoPipelineCache(VkDevice vkDevice, Path cacheFile, long handle, int initialBytes) {
        this.vkDevice = vkDevice;
        this.cacheFile = cacheFile;
        this.handle = handle;
        this.initialBytes = initialBytes;
    }

    public static AsvoPipelineCache create(VkDevice vkDevice) {
        Fingerprint fp = inspectDevice(vkDevice);
        Path cacheDir = AsvoPlatform.gameDir().resolve("cache").resolve("asvo");
        Path cacheFile = cacheDir.resolve("vk-pipeline-cache-" + fp.id + ".bin");

        ByteBuffer initialData = readExistingCache(cacheFile);
        int loadedSize = initialData != null ? initialData.remaining() : 0;
        long handle = VK12.VK_NULL_HANDLE;
        try {
            handle = createNativeCache(vkDevice, initialData);
            if (handle == VK12.VK_NULL_HANDLE && initialData != null) {
                AsvoMod.LOGGER.warn("[ASVO] Rejecting incompatible pipeline cache {}, recreating empty cache", cacheFile);
                handle = createNativeCache(vkDevice, null);
                loadedSize = 0;
            }
        } finally {
            if (initialData != null) {
                MemoryUtil.memFree(initialData);
            }
        }

        if (handle == VK12.VK_NULL_HANDLE) {
            return null;
        }

        AsvoMod.LOGGER.info("[ASVO] VkPipelineCache ready for [{}] (Vulkan {}, driverVersion=0x{}) -> {} (preloaded {} bytes)",
                fp.deviceName, formatVkVersion(fp.apiVersion), Integer.toHexString(fp.driverVersion),
                cacheFile.getFileName(), loadedSize);
        if ((fp.apiVersion >>> 22) == 1 && ((fp.apiVersion >>> 12) & 0x3FF) <= 2) {
            AsvoMod.LOGGER.info("[ASVO] Detected Vulkan 1.2 driver (MoltenVK). Install LunarG Vulkan SDK + KosmicKrisp ICD (docs/KOSMICKRISP_BASELINE_GUIDE.md) to unlock Vulkan 1.4 and persistent NIR/MSL shader cache.");
        }
        return new AsvoPipelineCache(vkDevice, cacheFile, handle, loadedSize);
    }

    public long handle() {
        return handle;
    }

    public void recordHit() {
        pipelineHits.incrementAndGet();
    }

    public void recordExternalCacheHit() {
        externalCacheHits.incrementAndGet();
    }

    private static long createNativeCache(VkDevice vkDevice, ByteBuffer initialData) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPipelineCacheCreateInfo info = VkPipelineCacheCreateInfo.calloc(stack)
                    .sType$Default();
            if (initialData != null) {
                info.pInitialData(initialData);
            }
            LongBuffer pCache = stack.mallocLong(1);
            int res = VK12.vkCreatePipelineCache(vkDevice, info, null, pCache);
            if (res != VK12.VK_SUCCESS) {
                AsvoMod.LOGGER.warn("[ASVO] vkCreatePipelineCache failed with error {}", res);
                return VK12.VK_NULL_HANDLE;
            }
            return pCache.get(0);
        }
    }

    /**
     * Flushes compiled pipeline cache bytes atomically to disk and destroys the native handle.
     */
    public synchronized void saveAndDestroy() {
        long cacheHandle = this.handle;
        if (cacheHandle == VK12.VK_NULL_HANDLE) {
            return;
        }
        this.handle = VK12.VK_NULL_HANDLE;

        ByteBuffer nativeBuf = null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int asvoHits = pipelineHits.get();
            int extHits = externalCacheHits.get();
            if (asvoHits == 0 && extHits > 0 && initialBytes == 0) {
                AsvoMod.LOGGER.info(
                        "[ASVO] VkPipelineCache yielded to external cache (externalHits={}, asvoHits=0); skipped writing empty cache",
                        extHits);
                return;
            }
            PointerBuffer pSize = stack.mallocPointer(1);
            int queryRes = VK12.vkGetPipelineCacheData(vkDevice, cacheHandle, pSize, null);
            long size = pSize.get(0);
            if (queryRes != VK12.VK_SUCCESS || size < MIN_CACHE_HEADER_BYTES || size > MAX_CACHE_BYTES) {
                return;
            }

            nativeBuf = MemoryUtil.memAlloc((int) size);
            pSize.put(0, size);
            int readRes = VK12.vkGetPipelineCacheData(vkDevice, cacheHandle, pSize, nativeBuf);
            int written = (int) Math.min(size, pSize.get(0));
            if ((readRes != VK12.VK_SUCCESS && readRes != VK12.VK_INCOMPLETE) || written < MIN_CACHE_HEADER_BYTES) {
                return;
            }

            byte[] outBytes = new byte[written];
            nativeBuf.limit(written);
            nativeBuf.get(outBytes);
            writeAtomically(cacheFile, outBytes);
            AsvoMod.LOGGER.info("[ASVO] Saved VkPipelineCache ({} bytes / {} KB, preloaded {} bytes, asvoHits={}, externalHits={}) -> {}",
                    written, written / 1024, initialBytes, asvoHits, extHits, cacheFile.getFileName());
        } catch (Throwable t) {
            AsvoMod.LOGGER.warn("[ASVO] Failed to persist VkPipelineCache {}", cacheFile, t);
        } finally {
            if (nativeBuf != null) {
                MemoryUtil.memFree(nativeBuf);
            }
            VK12.vkDestroyPipelineCache(vkDevice, cacheHandle, null);
        }
    }

    private static ByteBuffer readExistingCache(Path cacheFile) {
        if (!Files.isRegularFile(cacheFile)) {
            return null;
        }
        try {
            long fileSize = Files.size(cacheFile);
            if (fileSize < MIN_CACHE_HEADER_BYTES || fileSize > MAX_CACHE_BYTES) {
                return null;
            }
            byte[] bytes = Files.readAllBytes(cacheFile);
            if (bytes.length < MIN_CACHE_HEADER_BYTES) {
                return null;
            }
            ByteBuffer nativeBuf = MemoryUtil.memAlloc(bytes.length);
            nativeBuf.put(bytes);
            nativeBuf.flip();
            return nativeBuf;
        } catch (IOException e) {
            AsvoMod.LOGGER.warn("[ASVO] Failed to read existing pipeline cache {}", cacheFile, e);
            return null;
        }
    }

    private static void writeAtomically(Path target, byte[] bytes) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, bytes);
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Fingerprint inspectDevice(VkDevice vkDevice) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(stack);
            VK12.vkGetPhysicalDeviceProperties(vkDevice.getPhysicalDevice(), props);

            int vendorId = props.vendorID();
            int deviceId = props.deviceID();
            int driverVersion = props.driverVersion();
            int apiVersion = props.apiVersion();
            String deviceName = props.deviceNameString();

            ByteBuffer uuid = props.pipelineCacheUUID();
            StringBuilder id = new StringBuilder(64);
            id.append(Integer.toHexString(vendorId)).append('_')
              .append(Integer.toHexString(deviceId)).append('_')
              .append(Integer.toHexString(driverVersion)).append('_');
            for (int i = 0; i < uuid.remaining(); i++) {
                id.append(String.format("%02x", uuid.get(uuid.position() + i)));
            }
            return new Fingerprint(id.toString(), deviceName, driverVersion, apiVersion);
        }
    }

    private static String formatVkVersion(int version) {
        return (version >>> 22) + "." + ((version >>> 12) & 0x3FF) + "." + (version & 0xFFF);
    }

    private record Fingerprint(String id, String deviceName, int driverVersion, int apiVersion) {}
}
