package io.github.dracenw.asvo.tbdr;

import io.github.dracenw.asvo.AsvoMod;

import java.util.concurrent.atomic.LongAdder;

/**
 * Lock-free counters for TBDR renderpass/transfer barrier narrowing and transient attachment audits.
 */
public final class AsvoTbdrStats {
    private static final LongAdder NARROWED_RENDERPASS_BARRIERS = new LongAdder();
    private static final LongAdder NARROWED_TRANSFER_CLEAR_BARRIERS = new LongAdder();
    private static final LongAdder PURE_ATTACHMENT_TEXTURES = new LongAdder();
    private static final LongAdder STITCHED_RENDER_PASSES = new LongAdder();
    private static final LongAdder STITCH_ALIASING_BREAKS = new LongAdder();
    private static final LongAdder REDIRECTED_BUFFER_WRITES = new LongAdder();

    private AsvoTbdrStats() {}

    public static void recordRenderPassBarrier() {
        NARROWED_RENDERPASS_BARRIERS.increment();
    }

    public static void recordTransferClearBarrier() {
        NARROWED_TRANSFER_CLEAR_BARRIERS.increment();
    }

    public static void recordPureAttachmentTexture() {
        PURE_ATTACHMENT_TEXTURES.increment();
    }

    public static void recordStitchedRenderPass() {
        STITCHED_RENDER_PASSES.increment();
    }

    public static void recordStitchAliasingBreak() {
        STITCH_ALIASING_BREAKS.increment();
    }

    public static void recordRedirectedBufferWrite() {
        REDIRECTED_BUFFER_WRITES.increment();
    }

    public static void logSummaryAndReset() {
        long pass = NARROWED_RENDERPASS_BARRIERS.sumThenReset();
        long xfer = NARROWED_TRANSFER_CLEAR_BARRIERS.sumThenReset();
        long pureTex = PURE_ATTACHMENT_TEXTURES.sumThenReset();
        long stitched = STITCHED_RENDER_PASSES.sumThenReset();
        long breaks = STITCH_ALIASING_BREAKS.sumThenReset();
        long redir = REDIRECTED_BUFFER_WRITES.sumThenReset();
        if (pass > 0 || xfer > 0 || pureTex > 0 || stitched > 0 || breaks > 0 || redir > 0) {
            AsvoMod.LOGGER.info(
                    "[ASVO] TBDR summary: narrowedRenderPassBarriers={}, narrowedTransferClearBarriers={}, pureAttachmentTextures={}, stitchedRenderPasses={}, stitchAliasingBreaks={}, redirectedBufferWrites={}",
                    pass, xfer, pureTex, stitched, breaks, redir);
        }
    }
}
