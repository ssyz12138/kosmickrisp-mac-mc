package io.github.dracenw.asvo.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import io.github.dracenw.asvo.AsvoMod;
import io.github.dracenw.asvo.uma.AsvoUmaBufferAccess;
import io.github.dracenw.asvo.uma.AsvoUmaContext;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.util.vma.VmaAllocationInfo;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;

@Mixin(value = VulkanGpuBuffer.Direct.class, remap = false)
public class VulkanGpuBufferDirectMixin implements AsvoUmaBufferAccess {
    @Shadow
    @Final
    protected VulkanDevice device;

    @Shadow
    @Final
    private long vmaAllocation;

    @Unique
    private boolean asvo$umaDirectWritable;

    @Redirect(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/util/vma/Vma;vmaCreateBuffer(JLorg/lwjgl/vulkan/VkBufferCreateInfo;Lorg/lwjgl/util/vma/VmaAllocationCreateInfo;Ljava/nio/LongBuffer;Lorg/lwjgl/PointerBuffer;Lorg/lwjgl/util/vma/VmaAllocationInfo;)I"
            )
    )
    private static int asvo$createUmaDirectBuffer(
            long allocator,
            VkBufferCreateInfo bufferCreateInfo,
            VmaAllocationCreateInfo allocInfo,
            LongBuffer pBuffer,
            PointerBuffer pAllocation,
            VmaAllocationInfo pAllocationInfo
    ) {
        if (!AsvoUmaContext.isDirectInitMode()) {
            return Vma.vmaCreateBuffer(allocator, bufferCreateInfo, allocInfo, pBuffer, pAllocation, pAllocationInfo);
        }
        int origRequired = allocInfo.requiredFlags();
        int umaFlags = VK12.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT
                | VK12.VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT
                | VK12.VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
        allocInfo.requiredFlags(origRequired | umaFlags);
        int res = Vma.vmaCreateBuffer(allocator, bufferCreateInfo, allocInfo, pBuffer, pAllocation, pAllocationInfo);
        if (res == VK12.VK_SUCCESS) {
            AsvoUmaContext.markDirectInitSucceeded();
            return res;
        }
        allocInfo.requiredFlags(origRequired);
        return Vma.vmaCreateBuffer(allocator, bufferCreateInfo, allocInfo, pBuffer, pAllocation, pAllocationInfo);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void asvo$markUmaDirectInit(CallbackInfo ci) {
        this.asvo$umaDirectWritable = AsvoUmaContext.consumeDirectInitSucceeded();
    }

    @Override
    public boolean asvo$isUmaDirectWritable() {
        return this.asvo$umaDirectWritable;
    }

    @Override
    public boolean asvo$writeInitialDirect(ByteBuffer data) {
        int remaining = data.remaining();
        if (remaining <= 0) {
            return true;
        }
        long vma = this.device.vma();
        boolean mapped = false;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer pData = stack.mallocPointer(1);
            int res = Vma.vmaMapMemory(vma, this.vmaAllocation, pData);
            if (res != VK12.VK_SUCCESS) {
                AsvoMod.LOGGER.debug("[ASVO] vmaMapMemory failed with {}, falling back to staging", res);
                return false;
            }
            mapped = true;
            long dstAddr = pData.get(0);
            if (data.isDirect()) {
                MemoryUtil.memCopy(MemoryUtil.memAddress(data), dstAddr, remaining);
            } else if (data.hasArray()) {
                MemoryUtil.memByteBuffer(dstAddr, remaining)
                        .put(data.array(), data.arrayOffset() + data.position(), remaining);
            } else {
                int pos = data.position();
                MemoryUtil.memByteBuffer(dstAddr, remaining).put(data);
                data.position(pos);
            }
            Vma.vmaFlushAllocation(vma, this.vmaAllocation, 0L, remaining);
            return true;
        } finally {
            if (mapped) {
                Vma.vmaUnmapMemory(vma, this.vmaAllocation);
            }
        }
    }
}
