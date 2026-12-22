package io.github.dracenw.asvo.uma;

import java.nio.ByteBuffer;

/**
 * Duck interface implemented on {@code VulkanGpuBuffer$Direct} to expose Apple Silicon UMA direct writes.
 */
public interface AsvoUmaBufferAccess {
    boolean asvo$isUmaDirectWritable();

    boolean asvo$writeInitialDirect(ByteBuffer data);
}
