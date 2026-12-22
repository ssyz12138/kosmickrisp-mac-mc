package io.github.dracenw.asvo.shader;

import io.github.dracenw.asvo.AsvoMod;

import java.util.concurrent.atomic.LongAdder;

/**
 * Lock-free counters tracking fragment SPIR-V RelaxedPrecision (FP16) optimization passes.
 */
public final class AsvoShaderStats {
    private static final LongAdder INSPECTED_MODULES = new LongAdder();
    private static final LongAdder OPTIMIZED_FRAGMENT_MODULES = new LongAdder();
    private static final LongAdder DECORATED_INSTRUCTIONS = new LongAdder();
    private static final LongAdder COALESCED_GLUE_OPS = new LongAdder();
    private static final LongAdder PRUNED_ISOLATED_OPS = new LongAdder();
    private static final LongAdder FCONVERTS_EMITTED = new LongAdder();
    private static final LongAdder TAINTED_PROTECTED_IDS = new LongAdder();
    private static final LongAdder SKIPPED_MODULES = new LongAdder();

    private AsvoShaderStats() {}

    public static void recordOptimized(int decoratedCount, int taintedCount) {
        recordOptimized(decoratedCount, 0L, 0L, 0L, taintedCount);
    }

    public static void recordOptimized(
            long promotedOps, long coalescedGlue, long prunedIsolated, long fconverts, long protectedTainted) {
        INSPECTED_MODULES.increment();
        OPTIMIZED_FRAGMENT_MODULES.increment();
        DECORATED_INSTRUCTIONS.add(promotedOps);
        COALESCED_GLUE_OPS.add(coalescedGlue);
        PRUNED_ISOLATED_OPS.add(prunedIsolated);
        FCONVERTS_EMITTED.add(fconverts);
        TAINTED_PROTECTED_IDS.add(protectedTainted);
    }

    public static void recordSkipped() {
        INSPECTED_MODULES.increment();
        SKIPPED_MODULES.increment();
    }

    public static void logSummaryAndReset() {
        long total = INSPECTED_MODULES.sumThenReset();
        long opt = OPTIMIZED_FRAGMENT_MODULES.sumThenReset();
        long dec = DECORATED_INSTRUCTIONS.sumThenReset();
        long glue = COALESCED_GLUE_OPS.sumThenReset();
        long pruned = PRUNED_ISOLATED_OPS.sumThenReset();
        long conv = FCONVERTS_EMITTED.sumThenReset();
        long tainted = TAINTED_PROTECTED_IDS.sumThenReset();
        long skipped = SKIPPED_MODULES.sumThenReset();
        if (total > 0) {
            AsvoMod.LOGGER.info(
                    "[ASVO] Shader FP16 summary: inspected={}, optimizedFragment={}, decoratedOps={}, coalescedGlue={}, prunedIsolated={}, fconverts={}, protectedTaintedIds={}, skipped={}",
                    total, opt, dec, glue, pruned, conv, tainted, skipped);
        }
    }
}
