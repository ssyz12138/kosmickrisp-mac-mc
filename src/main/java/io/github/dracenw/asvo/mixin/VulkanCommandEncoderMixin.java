package io.github.dracenw.asvo.mixin;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.backend.vulkan.Destroyable;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDebug;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import com.mojang.renderpearl.backend.vulkan.VulkanTransientMemory;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import com.mojang.renderpearl.backend.vulkan.checkpoints.CheckpointExtension;
import io.github.dracenw.asvo.config.AsvoConfig;
import io.github.dracenw.asvo.tbdr.AsvoRenderPassStitcher;
import io.github.dracenw.asvo.tbdr.AsvoTbdrContext;
import io.github.dracenw.asvo.tbdr.AsvoTbdrStats;
import io.github.dracenw.asvo.uma.AsvoUmaContext;
import io.github.dracenw.asvo.uma.AsvoUmaStats;
import io.github.dracenw.asvo.upscale.AsvoMetalFxEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkBufferCopy;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkFramebufferCreateInfo;
import org.lwjgl.vulkan.VkRect2D;
import org.lwjgl.vulkan.VkRenderPassBeginInfo;
import org.lwjgl.vulkan.VkSubpassBeginInfo;
import org.lwjgl.vulkan.VkSubpassEndInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = VulkanCommandEncoder.class, remap = false)
public abstract class VulkanCommandEncoderMixin implements AsvoMetalFxEncoder, AsvoRenderPassStitcher {
    private static final long ASVO_KK_MFX_SPATIAL_LAYOUT = 0x4153564F4D465853L;
    private static final int ASVO_KK_MFX_SPATIAL_MAGIC = 0x5358464D;
    private static final int ASVO_KK_MFX_SPATIAL_INFO_BYTES = 48;

    @Shadow
    @Final
    private VulkanDevice device;

    @Shadow
    @Final
    private CheckpointExtension.CheckpointStorage checkpointStorage;

    @Shadow
    @Final
    private VulkanTransientMemory transientMemory;

    @Shadow
    private VkCommandBuffer currentCommandBuffer;

    @Shadow
    private VulkanRenderPass currentRenderPass;

    @Shadow
    protected abstract VkCommandBuffer commandBuffer();

    @Shadow
    public abstract void queueForDestroy(Destroyable destroyable);

    @Unique
    private boolean asvo$pendingWriteBarrier;

    @Unique
    private final long[] asvo$pendingWriteBuffers = new long[8];

    @Unique
    private int asvo$pendingWriteCount;

    @Unique
    private long asvo$currentWriteBuffer;

    @Unique
    private boolean asvo$stitchedPassOpen;

    @Unique
    private boolean asvo$skipBeginRendering;

    @Unique
    private boolean asvo$activePassStitched;

    @Unique
    private GpuTextureView[] asvo$openColorViews;

    @Unique
    private GpuTextureView asvo$openDepthView;

    @Unique
    private int asvo$openWidth;

    @Unique
    private int asvo$openHeight;

    @Unique
    private int asvo$openAreaX;

    @Unique
    private int asvo$openAreaY;

    @Unique
    private int asvo$openAreaW;

    @Unique
    private int asvo$openAreaH;

    @Unique
    private Supplier<String> asvo$openPassLabel;

    @Unique
    private RenderPassLayout asvo$openLayout;

    @Unique
    private static final int ASVO_MAX_REDIR_BUFFERS = 16;

    @Unique
    private final VulkanGpuBuffer[] asvo$redirOrigBuf = new VulkanGpuBuffer[ASVO_MAX_REDIR_BUFFERS];

    @Unique
    private final long[] asvo$redirDstOffset = new long[ASVO_MAX_REDIR_BUFFERS];

    @Unique
    private final long[] asvo$redirLen = new long[ASVO_MAX_REDIR_BUFFERS];

    @Unique
    private final GpuBufferSlice[] asvo$redirSlice = new GpuBufferSlice[ASVO_MAX_REDIR_BUFFERS];

    @Unique
    private int asvo$redirCount;

    @Override
    public boolean asvo$encodeMetalFxSpatial(
            GpuTexture src, GpuTexture dst, int inW, int inH, int outW, int outH) {
        if (inW <= 0 || inH <= 0 || outW <= 0 || outH <= 0) {
            return false;
        }
        if (!(src instanceof VulkanGpuTexture vkSrc) || !(dst instanceof VulkanGpuTexture vkDst)) {
            return false;
        }
        if (vkSrc.isClosed() || vkDst.isClosed() || vkSrc.vkImage() == 0L || vkDst.vkImage() == 0L) {
            return false;
        }
        this.asvo$flushOpenRenderPass();
        this.asvo$flushPendingWriteBarrier();
        VkCommandBuffer cb = this.commandBuffer();
        if (cb == null) {
            return false;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            AsvoUmaContext.recordNarrowTransferBarrier(cb, stack);
            ByteBuffer payload = stack.malloc(ASVO_KK_MFX_SPATIAL_INFO_BYTES).order(ByteOrder.LITTLE_ENDIAN);
            payload.putInt(ASVO_KK_MFX_SPATIAL_MAGIC);
            payload.putInt(ASVO_KK_MFX_SPATIAL_INFO_BYTES);
            payload.putLong(vkSrc.vkImage());
            payload.putLong(vkDst.vkImage());
            payload.putInt(inW);
            payload.putInt(inH);
            payload.putInt(outW);
            payload.putInt(outH);
            payload.putInt(0);
            payload.putInt(0);
            payload.flip();
            VK10.vkCmdPushConstants(cb, ASVO_KK_MFX_SPATIAL_LAYOUT, VK10.VK_SHADER_STAGE_ALL, 0, payload);
            AsvoUmaContext.recordComputeToGraphicsBarrier(cb, stack);
        }
        return true;
    }

    @Unique
    private boolean asvo$hasPendingBuffer(long vkBuf) {
        for (int i = 0; i < this.asvo$pendingWriteCount; i++) {
            if (this.asvo$pendingWriteBuffers[i] == vkBuf) {
                return true;
            }
        }
        return false;
    }

    @Unique
    private void asvo$flushOpenRenderPass() {
        if (!this.asvo$stitchedPassOpen) {
            return;
        }
        this.asvo$stitchedPassOpen = false;
        this.asvo$activePassStitched = false;
        this.asvo$openColorViews = null;
        this.asvo$openDepthView = null;
        this.asvo$openLayout = null;
        VkCommandBuffer cb = this.currentCommandBuffer;
        if (cb == null) {
            return;
        }
        // 26.4 replaced dynamic rendering with classic VkRenderPasses.
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSubpassEndInfo endInfo = VkSubpassEndInfo.calloc(stack).sType$Default();
            VK12.vkCmdEndRenderPass2(cb, endInfo);
        }
        this.device.instance().debug().endDebugGroup(cb);
        this.checkpointStorage.recordCheckpoint(
                cb, CheckpointExtension.CheckpointType.END_RENDER_PASS, this.asvo$openPassLabel);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            AsvoTbdrContext.recordRenderPassEndBarrier(cb, stack);
            AsvoTbdrStats.recordRenderPassBarrier();
        }
        this.asvo$flushDeferredRedirects();
    }

    @Unique
    private void asvo$trackPendingWriteBuffer(long vkBuf) {
        this.asvo$pendingWriteBarrier = true;
        if (vkBuf != 0L
                && !this.asvo$hasPendingBuffer(vkBuf)
                && this.asvo$pendingWriteCount < this.asvo$pendingWriteBuffers.length) {
            this.asvo$pendingWriteBuffers[this.asvo$pendingWriteCount++] = vkBuf;
        }
    }

    @Unique
    private int asvo$findRedirectSlot(VulkanGpuBuffer buf, long vkBuf) {
        for (int i = 0; i < this.asvo$redirCount; i++) {
            VulkanGpuBuffer orig = this.asvo$redirOrigBuf[i];
            if (orig == buf || (orig != null && !orig.isClosed() && orig.vkBuffer() == vkBuf)) {
                return i;
            }
        }
        return -1;
    }

    @Unique
    private void asvo$flushDeferredRedirects() {
        int count = this.asvo$redirCount;
        if (count == 0) {
            return;
        }
        this.asvo$redirCount = 0;
        VkCommandBuffer cb = this.currentCommandBuffer;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferCopy.Buffer copyRegion = VkBufferCopy.calloc(1, stack);
            for (int i = 0; i < count; i++) {
                VulkanGpuBuffer orig = this.asvo$redirOrigBuf[i];
                GpuBufferSlice staged = this.asvo$redirSlice[i];
                long dstOff = this.asvo$redirDstOffset[i];
                long len = this.asvo$redirLen[i];
                this.asvo$redirOrigBuf[i] = null;
                this.asvo$redirSlice[i] = null;
                if (cb != null && orig != null && !orig.isClosed()
                        && staged != null && staged.buffer() instanceof VulkanGpuBuffer srcVk && !srcVk.isClosed()) {
                    copyRegion.get(0).srcOffset(staged.offset()).dstOffset(dstOff).size(len);
                    VK12.vkCmdCopyBuffer(cb, srcVk.vkBuffer(), orig.vkBuffer(), copyRegion);
                    this.asvo$trackPendingWriteBuffer(orig.vkBuffer());
                }
            }
        }
    }

    @Override
    public void asvo$checkSampledTextureAliasing(GpuTexture texture) {
        if (!this.asvo$activePassStitched || texture == null || this.currentCommandBuffer == null) {
            return;
        }
        if (!this.asvo$isAliasingTexture(texture)) {
            return;
        }
        this.asvo$activePassStitched = false;
        this.asvo$reopenOpenRendering(false);
        AsvoTbdrStats.recordStitchAliasingBreak();
    }

    @Override
    public GpuBufferSlice asvo$resolveRedirectedVertexSlice(GpuBufferSlice slice) {
        if (this.asvo$redirCount == 0 || slice == null
                || !(slice.buffer() instanceof VulkanGpuBuffer vkBuf) || vkBuf.isClosed()) {
            return slice;
        }
        int slot = this.asvo$findRedirectSlot(vkBuf, vkBuf.vkBuffer());
        if (slot < 0) {
            return slice;
        }
        long dstOff = this.asvo$redirDstOffset[slot];
        long len = this.asvo$redirLen[slot];
        if (slice.offset() >= dstOff && slice.offset() + slice.length() <= dstOff + len) {
            return this.asvo$redirSlice[slot].slice(slice.offset() - dstOff, slice.length());
        }
        this.asvo$reopenOpenRendering(true);
        return slice;
    }

    @Override
    public GpuBufferSlice asvo$resolveRedirectedIndexBuffer(GpuBuffer buffer) {
        if (this.asvo$redirCount == 0 || !(buffer instanceof VulkanGpuBuffer vkBuf) || vkBuf.isClosed()) {
            return null;
        }
        int slot = this.asvo$findRedirectSlot(vkBuf, vkBuf.vkBuffer());
        if (slot < 0) {
            return null;
        }
        if (this.asvo$redirDstOffset[slot] == 0L && this.asvo$redirLen[slot] >= vkBuf.size()) {
            return this.asvo$redirSlice[slot];
        }
        this.asvo$reopenOpenRendering(true);
        return null;
    }

    @Unique
    private void asvo$reopenOpenRendering(boolean flushRedirects) {
        VkCommandBuffer cb = this.currentCommandBuffer;
        if (cb == null) {
            if (flushRedirects) {
                this.asvo$flushDeferredRedirects();
            }
            return;
        }
        // End the classic render pass 26.4 opened for us...
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSubpassEndInfo endInfo = VkSubpassEndInfo.calloc(stack).sType$Default();
            VK12.vkCmdEndRenderPass2(cb, endInfo);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            AsvoTbdrContext.recordRenderPassEndBarrier(cb, stack);
            AsvoTbdrStats.recordRenderPassBarrier();
        }
        if (flushRedirects) {
            this.asvo$flushDeferredRedirects();
            this.asvo$flushPendingWriteBarrier();
        }
        // ...then rebuild an equivalent LOAD/STORE render pass over the same
        // attachments so following draws keep the already-rendered content.
        // RenderPassCache keys on loadOp/storeOp, so load=true, store=true,
        // clear=null yields exactly the pass variant we need.
        RenderPassLayout layout = this.asvo$openLayout;
        GpuTextureView[] colorViews = this.asvo$openColorViews;
        if (layout == null || colorViews == null) {
            return;
        }
        List<GpuFormat> formats = layout.attachmentFormats();
        boolean hasDepthSlot = false;
        for (int i = 0; i < formats.size(); i++) {
            if (formats.get(i).hasDepthAspect()) {
                if (hasDepthSlot) {
                    return; // more than one depth slot: cannot faithfully rebuild
                }
                hasDepthSlot = true;
            }
        }
        if (hasDepthSlot != (this.asvo$openDepthView != null)) {
            return;
        }
        List<RenderPassDescriptor.Attachment> attachments = new ArrayList<>(formats.size());
        int colorCursor = 0;
        for (int i = 0; i < formats.size(); i++) {
            GpuTextureView view;
            if (formats.get(i).hasDepthAspect()) {
                view = this.asvo$openDepthView;
            } else {
                if (colorCursor >= colorViews.length) {
                    return;
                }
                view = colorViews[colorCursor++];
            }
            if (view == null || view.isClosed()) {
                return;
            }
            attachments.add(new RenderPassDescriptor.Attachment(view, true, true, null));
        }
        if (colorCursor != colorViews.length) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long renderPassHandle = this.device.renderpassCache().getRenderPass(layout, attachments);
            LongBuffer imageViewHandles = stack.callocLong(attachments.size());
            for (RenderPassDescriptor.Attachment attachment : attachments) {
                imageViewHandles.put(((VulkanGpuTextureView) attachment.textureView()).vkImageView());
            }
            imageViewHandles.flip();
            LongBuffer framebufferReturn = stack.callocLong(1);
            VkFramebufferCreateInfo framebufferCreateInfo = VkFramebufferCreateInfo.calloc(stack)
                    .sType$Default()
                    .renderPass(renderPassHandle)
                    .pAttachments(imageViewHandles)
                    .width(this.asvo$openWidth)
                    .height(this.asvo$openHeight)
                    .layers(1);
            VulkanUtils.crashIfFailure(this.device,
                    VK12.vkCreateFramebuffer((VkDevice) this.device.vkDevice(), framebufferCreateInfo, null, framebufferReturn),
                    "ASVO: failed to rebuild framebuffer for reopened render pass");
            long framebuffer = framebufferReturn.get(0);
            this.queueForDestroy(() -> VK12.vkDestroyFramebuffer((VkDevice) this.device.vkDevice(), framebuffer, null));
            VkRect2D renderArea = VkRect2D.calloc(stack);
            renderArea.offset().set(this.asvo$openAreaX, this.asvo$openAreaY);
            renderArea.extent().set(this.asvo$openAreaW, this.asvo$openAreaH);
            VkRenderPassBeginInfo beginInfo = VkRenderPassBeginInfo.calloc(stack)
                    .sType$Default()
                    .renderPass(renderPassHandle)
                    .framebuffer(framebuffer)
                    .renderArea(renderArea);
            VkSubpassBeginInfo subpassBeginInfo = VkSubpassBeginInfo.calloc(stack)
                    .sType$Default()
                    .contents(0);
            VK12.vkCmdBeginRenderPass2(cb, beginInfo, subpassBeginInfo);
        }
    }

    @Unique
    private boolean asvo$isAliasingTexture(GpuTexture texture) {
        if (this.asvo$openColorViews != null) {
            for (GpuTextureView view : this.asvo$openColorViews) {
                if (view != null && view.texture() == texture) {
                    return true;
                }
            }
        }
        return this.asvo$openDepthView != null && this.asvo$openDepthView.texture() == texture;
    }

    @Unique
    private void asvo$flushPendingWriteBarrier() {
        if (!this.asvo$pendingWriteBarrier) {
            return;
        }
        this.asvo$pendingWriteBarrier = false;
        this.asvo$pendingWriteCount = 0;
        VkCommandBuffer cb = this.currentCommandBuffer;
        if (cb == null) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            AsvoUmaContext.recordNarrowTransferBarrier(cb, stack);
            AsvoUmaStats.recordNarrowedBarrier();
        }
    }

    @Inject(method = "writeToBuffer", at = @At("HEAD"), cancellable = true)
    private void asvo$prepareWriteToBuffer(GpuBufferSlice dst, ByteBuffer data, CallbackInfo ci) {
        if (AsvoConfig.isActive()
                && AsvoConfig.tbdrMemoryless
                && AsvoConfig.renderPassStitch
                && this.asvo$stitchedPassOpen
                && this.currentCommandBuffer != null
                && dst != null
                && data != null
                && data.remaining() > 0
                && dst.buffer() instanceof VulkanGpuBuffer vkBuf
                && !vkBuf.isClosed()) {
            int usage = vkBuf.usage();
            int allowed = GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_INDEX;
            int forbidden = GpuBuffer.USAGE_MAP_READ
                    | GpuBuffer.USAGE_MAP_WRITE
                    | GpuBuffer.USAGE_UNIFORM
                    | GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
                    | GpuBuffer.USAGE_INDIRECT_PARAMETERS;
            if ((usage & allowed) != 0 && (usage & forbidden) == 0) {
                long dstOff = dst.offset();
                int len = data.remaining();
                int slot = this.asvo$findRedirectSlot(vkBuf, vkBuf.vkBuffer());
                boolean canRecord = (slot < 0 && this.asvo$redirCount < ASVO_MAX_REDIR_BUFFERS)
                        || (slot >= 0 && dstOff <= this.asvo$redirDstOffset[slot]
                                && dstOff + len >= this.asvo$redirDstOffset[slot] + this.asvo$redirLen[slot]);
                if (canRecord) {
                    GpuBufferSlice staged = this.transientMemory.uploadStaging(
                            data, 16L, usage | GpuBuffer.USAGE_COPY_SRC);
                    int target = slot >= 0 ? slot : this.asvo$redirCount++;
                    this.asvo$redirOrigBuf[target] = vkBuf;
                    this.asvo$redirDstOffset[target] = dstOff;
                    this.asvo$redirLen[target] = len;
                    this.asvo$redirSlice[target] = staged;
                    AsvoTbdrStats.recordRedirectedBufferWrite();
                    ci.cancel();
                    return;
                }
            }
        }
        this.asvo$flushOpenRenderPass();
        long vkBuf = (dst != null && dst.buffer() instanceof VulkanGpuBuffer b) ? b.vkBuffer() : 0L;
        this.asvo$currentWriteBuffer = vkBuf;
        if (!AsvoConfig.isActive() || !AsvoConfig.umaZeroCopy || !this.asvo$pendingWriteBarrier) {
            return;
        }
        if (vkBuf == 0L || this.asvo$pendingWriteCount >= this.asvo$pendingWriteBuffers.length || this.asvo$hasPendingBuffer(vkBuf)) {
            this.asvo$flushPendingWriteBarrier();
        }
    }

    @Inject(method = "createRenderPass", at = @At("HEAD"))
    private void asvo$tryStitchOrFlushRenderPass(
            RenderPassDescriptor desc, CallbackInfoReturnable<RenderPassBackend> cir) {
        this.asvo$flushPendingWriteBarrier();
        this.asvo$skipBeginRendering = false;
        if (!this.asvo$stitchedPassOpen) {
            return;
        }
        if (AsvoConfig.isActive()
                && AsvoConfig.tbdrMemoryless
                && AsvoConfig.renderPassStitch
                && this.currentCommandBuffer != null
                && this.asvo$canStitch(desc)) {
            this.asvo$stitchedPassOpen = false;
            this.asvo$skipBeginRendering = true;
            this.asvo$activePassStitched = true;
            AsvoTbdrStats.recordStitchedRenderPass();
            return;
        }
        this.asvo$flushOpenRenderPass();
        this.asvo$flushPendingWriteBarrier();
    }

    @Redirect(
            method = "createRenderPass",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanDebug;beginDebugGroup(Lorg/lwjgl/vulkan/VkCommandBuffer;Ljava/util/function/Supplier;)V"
            )
    )
    private void asvo$skipStitchedBeginDebugGroup(
            VulkanDebug debug, VkCommandBuffer cb, Supplier<String> label) {
        if (!this.asvo$skipBeginRendering) {
            debug.beginDebugGroup(cb, label);
        }
    }

    @Redirect(
            method = "createRenderPass",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/backend/vulkan/checkpoints/CheckpointExtension$CheckpointStorage;recordCheckpoint(Lorg/lwjgl/vulkan/VkCommandBuffer;Lcom/mojang/renderpearl/backend/vulkan/checkpoints/CheckpointExtension$CheckpointType;Ljava/util/function/Supplier;)V"
            )
    )
    private void asvo$skipStitchedBeginCheckpoint(
            CheckpointExtension.CheckpointStorage storage,
            VkCommandBuffer cb,
            CheckpointExtension.CheckpointType type,
            Supplier<String> label) {
        if (!this.asvo$skipBeginRendering) {
            storage.recordCheckpoint(cb, type, label);
        }
    }

    @Redirect(
            method = "createRenderPass",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VK12;vkCmdBeginRenderPass2(Lorg/lwjgl/vulkan/VkCommandBuffer;Lorg/lwjgl/vulkan/VkRenderPassBeginInfo;Lorg/lwjgl/vulkan/VkSubpassBeginInfo;)V"
            )
    )
    private void asvo$skipStitchedBeginRendering(VkCommandBuffer cb, VkRenderPassBeginInfo beginInfo, VkSubpassBeginInfo subpassInfo) {
        if (!this.asvo$skipBeginRendering) {
            VK12.vkCmdBeginRenderPass2(cb, beginInfo, subpassInfo);
        }
    }

    @Inject(method = "createRenderPass", at = @At("RETURN"))
    private void asvo$recordOpenedRenderPass(
            RenderPassDescriptor desc, CallbackInfoReturnable<RenderPassBackend> cir) {
        if (this.asvo$skipBeginRendering) {
            this.asvo$skipBeginRendering = false;
            return;
        }
        this.asvo$stitchedPassOpen = false;
        this.asvo$activePassStitched = false;
        if (desc == null) {
            this.asvo$openColorViews = null;
            this.asvo$openDepthView = null;
            this.asvo$openLayout = null;
            return;
        }
        // 26.4 flattened the descriptor: one non-generic Attachment list ordered like
        // the layout, instead of separate generic colorAttachments()/depthAttachment().
        List<RenderPassDescriptor.Attachment> attachments = desc.attachments();
        GpuTextureView[] views = new GpuTextureView[asvo$countColorAttachments(desc)];
        int w = 0;
        int h = 0;
        int colorIndex = 0;
        for (int i = 0; i < attachments.size(); i++) {
            if (asvo$isDepthAttachment(desc, i)) {
                continue;
            }
            RenderPassDescriptor.Attachment att = attachments.get(i);
            if (att != null && att.textureView() != null) {
                views[colorIndex] = att.textureView();
                w = views[colorIndex].getWidth(0);
                h = views[colorIndex].getHeight(0);
            }
            colorIndex++;
        }
        GpuTextureView depthView = null;
        for (int i = 0; i < attachments.size(); i++) {
            if (!asvo$isDepthAttachment(desc, i)) {
                continue;
            }
            RenderPassDescriptor.Attachment depth = attachments.get(i);
            depthView = depth != null ? depth.textureView() : null;
        }
        if (w == 0 && depthView != null) {
            w = depthView.getWidth(0);
            h = depthView.getHeight(0);
        }
        RenderPass.RenderArea area = desc.renderArea();
        this.asvo$openColorViews = views;
        this.asvo$openDepthView = depthView;
        this.asvo$openWidth = w;
        this.asvo$openHeight = h;
        this.asvo$openAreaX = area != null ? area.x() : 0;
        this.asvo$openAreaY = area != null ? area.y() : 0;
        this.asvo$openAreaW = area != null ? area.width() : w;
        this.asvo$openAreaH = area != null ? area.height() : h;
        this.asvo$openPassLabel = desc.label();
        this.asvo$openLayout = desc.layout();
    }

    @Inject(method = "submitRenderPass", at = @At("HEAD"), cancellable = true)
    private void asvo$deferRenderPassEnd(CallbackInfo ci) {
        if (AsvoConfig.isActive()
                && AsvoConfig.tbdrMemoryless
                && AsvoConfig.renderPassStitch
                && this.currentRenderPass != null
                && this.asvo$openColorViews != null) {
            this.currentRenderPass = null;
            this.asvo$stitchedPassOpen = true;
            this.asvo$activePassStitched = false;
            ci.cancel();
            return;
        }
        this.asvo$stitchedPassOpen = false;
        this.asvo$activePassStitched = false;
        this.asvo$openColorViews = null;
        this.asvo$openDepthView = null;
        this.asvo$openLayout = null;
    }

    @Inject(method = "submitRenderPass", at = @At("RETURN"))
    private void asvo$flushRedirectsOnRealEnd(CallbackInfo ci) {
        if (!this.asvo$stitchedPassOpen && this.asvo$redirCount > 0) {
            this.asvo$flushDeferredRedirects();
            this.asvo$flushPendingWriteBarrier();
        }
    }

    @Unique
    private boolean asvo$canStitch(RenderPassDescriptor desc) {
        if (desc == null || this.asvo$openColorViews == null || this.asvo$openWidth <= 0 || this.asvo$openHeight <= 0) {
            return false;
        }
        List<RenderPassDescriptor.Attachment> attachments = desc.attachments();
        if (asvo$countColorAttachments(desc) != this.asvo$openColorViews.length) {
            return false;
        }
        int colorIndex = 0;
        boolean sawDepth = false;
        for (int i = 0; i < attachments.size(); i++) {
            boolean depth = asvo$isDepthAttachment(desc, i);
            if (depth) {
                sawDepth = true;
            }
            GpuTextureView expected = depth
                    ? this.asvo$openDepthView
                    : this.asvo$openColorViews[colorIndex++];
            RenderPassDescriptor.Attachment att = attachments.get(i);
            if (att == null) {
                if (expected != null) return false;
                continue;
            }
            // A non-null ClearValue means the pass clears its attachment on begin,
            // which a stitched continuation would silently swallow.
            if (att.clearValue() != null) return false;
            if (att.textureView() != expected) return false;
            if (expected != null && expected.isClosed()) return false;
        }
        if (!sawDepth && this.asvo$openDepthView != null) return false;
        RenderPass.RenderArea area = desc.renderArea();
        int ax = area != null ? area.x() : 0;
        int ay = area != null ? area.y() : 0;
        int aw = area != null ? area.width() : this.asvo$openWidth;
        int ah = area != null ? area.height() : this.asvo$openHeight;
        return ax == this.asvo$openAreaX
                && ay == this.asvo$openAreaY
                && aw == this.asvo$openAreaW
                && ah == this.asvo$openAreaH;
    }

    @Unique
    private static int asvo$countColorAttachments(RenderPassDescriptor desc) {
        List<RenderPassDescriptor.Attachment> attachments = desc.attachments();
        int colors = 0;
        for (int i = 0; i < attachments.size(); i++) {
            if (!asvo$isDepthAttachment(desc, i)) {
                colors++;
            }
        }
        return colors;
    }

    /**
     * In 26.4 attachments are a flat list; the depth slot is identified by the
     * matching format in {@link RenderPassLayout#attachmentFormats()}.
     */
    @Unique
    private static boolean asvo$isDepthAttachment(RenderPassDescriptor desc, int index) {
        RenderPassLayout layout = desc.layout();
        if (layout == null) {
            return false;
        }
        List<GpuFormat> formats = layout.attachmentFormats();
        return index < formats.size() && formats.get(index).hasDepthAspect();
    }

    @Inject(
            method = {
                    "copyToBuffer",
                    "writeToTexture",
                    "copyBufferToTexture",
                    "copyTextureToBuffer(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;JLjava/lang/Runnable;IIIII)V",
                    "copyTextureToTexture",
                    "clearColorTexture",
                    "clearColorAndDepthTextures(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V",
                    "clearDepthTexture",
                    "waitSemaphore",
                    "signalSemaphore",
                    "writeTimestamp",
                    "execute",
                    "endCommandBuffer"
            },
            at = @At("HEAD")
    )
    private void asvo$flushBeforeCommand(CallbackInfo ci) {
        this.asvo$flushOpenRenderPass();
        this.asvo$flushDeferredRedirects();
        this.asvo$flushPendingWriteBarrier();
    }

    @Shadow
    protected abstract void memoryBarrier(MemoryStack stack);

    @Redirect(
            method = "writeToBuffer",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder;memoryBarrier(Lorg/lwjgl/system/MemoryStack;)V"
            )
    )
    private void asvo$narrowWriteBufferBarrier(VulkanCommandEncoder instance, MemoryStack stack) {
        if (AsvoConfig.isActive() && AsvoConfig.umaZeroCopy) {
            if (this.asvo$pendingWriteBarrier) {
                AsvoUmaStats.recordCoalescedWriteBarrier();
            }
            this.asvo$pendingWriteBarrier = true;
            if (this.asvo$currentWriteBuffer != 0L && this.asvo$pendingWriteCount < this.asvo$pendingWriteBuffers.length) {
                this.asvo$pendingWriteBuffers[this.asvo$pendingWriteCount++] = this.asvo$currentWriteBuffer;
            }
            return;
        }
        this.memoryBarrier(stack);
    }

    @Redirect(
            method = "submitRenderPass",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder;memoryBarrier(Lorg/lwjgl/system/MemoryStack;)V"
            )
    )
    private void asvo$narrowRenderPassBarrier(VulkanCommandEncoder instance, MemoryStack stack) {
        if (AsvoConfig.isActive() && AsvoConfig.tbdrMemoryless) {
            AsvoTbdrContext.recordRenderPassEndBarrier(this.commandBuffer(), stack);
            AsvoTbdrStats.recordRenderPassBarrier();
            return;
        }
        this.memoryBarrier(stack);
    }

    @Redirect(
            method = {
                    "copyToBuffer",
                    "writeToTexture",
                    "copyBufferToTexture",
                    "copyTextureToBuffer(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;JLjava/lang/Runnable;IIIII)V",
                    "copyTextureToTexture"
            },
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder;memoryBarrier(Lorg/lwjgl/system/MemoryStack;)V"
            )
    )
    private void asvo$narrowTransferBarrier(VulkanCommandEncoder instance, MemoryStack stack) {
        if (AsvoConfig.isActive() && AsvoConfig.tbdrMemoryless) {
            AsvoUmaContext.recordNarrowTransferBarrier(this.commandBuffer(), stack);
            AsvoTbdrStats.recordTransferClearBarrier();
            return;
        }
        this.memoryBarrier(stack);
    }

    @Redirect(
            method = {
                    "clearColorTexture",
                    "clearColorAndDepthTextures(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V",
                    "clearDepthTexture"
            },
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder;memoryBarrier(Lorg/lwjgl/system/MemoryStack;)V"
            )
    )
    private void asvo$narrowClearBarrier(VulkanCommandEncoder instance, MemoryStack stack) {
        if (AsvoConfig.isActive() && AsvoConfig.tbdrMemoryless) {
            AsvoUmaContext.recordNarrowClearBarrier(this.commandBuffer(), stack);
            AsvoTbdrStats.recordTransferClearBarrier();
            return;
        }
        this.memoryBarrier(stack);
    }
}
