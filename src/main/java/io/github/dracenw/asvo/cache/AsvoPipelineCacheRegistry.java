package io.github.dracenw.asvo.cache;

import io.github.dracenw.asvo.config.AsvoConfig;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkDevice;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Lock-free fast-path registry tracking active {@link AsvoPipelineCache} instances by {@link VkDevice} address.
 */
public final class AsvoPipelineCacheRegistry {
    private static final ConcurrentHashMap<Long, AsvoPipelineCache> CACHES = new ConcurrentHashMap<>();
    private static volatile long fastDeviceAddr;
    private static volatile AsvoPipelineCache fastCache;

    private AsvoPipelineCacheRegistry() {}

    public static void onDeviceCreated(VkDevice vkDevice) {
        if (vkDevice == null || !AsvoConfig.isActive() || !AsvoConfig.pipelineCache) {
            return;
        }
        AsvoPipelineCache created = AsvoPipelineCache.create(vkDevice);
        if (created == null) {
            return;
        }
        long addr = vkDevice.address();
        AsvoPipelineCache previous = CACHES.put(addr, created);
        if (previous != null) {
            previous.saveAndDestroy();
        }
        fastDeviceAddr = addr;
        fastCache = created;
    }

    public static long getCacheHandle(VkDevice vkDevice) {
        if (vkDevice == null || !AsvoConfig.isActive() || !AsvoConfig.pipelineCache) {
            return VK12.VK_NULL_HANDLE;
        }
        long addr = vkDevice.address();
        AsvoPipelineCache cached = (addr == fastDeviceAddr) ? fastCache : CACHES.get(addr);
        if (cached == null) {
            return VK12.VK_NULL_HANDLE;
        }
        cached.recordHit();
        return cached.handle();
    }

    public static void recordExternalCacheHit(VkDevice vkDevice) {
        if (vkDevice == null || !AsvoConfig.isActive() || !AsvoConfig.pipelineCache) {
            return;
        }
        long addr = vkDevice.address();
        AsvoPipelineCache cached = (addr == fastDeviceAddr) ? fastCache : CACHES.get(addr);
        if (cached != null) {
            cached.recordExternalCacheHit();
        }
    }

    public static void onDeviceClosing(VkDevice vkDevice) {
        if (vkDevice == null) {
            return;
        }
        long addr = vkDevice.address();
        if (addr == fastDeviceAddr) {
            fastDeviceAddr = 0L;
            fastCache = null;
        }
        AsvoPipelineCache removed = CACHES.remove(addr);
        if (removed != null) {
            removed.saveAndDestroy();
        }
    }
}
