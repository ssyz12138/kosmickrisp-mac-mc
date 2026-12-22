package io.github.dracenw.asvo.upscale;

import io.github.dracenw.asvo.AsvoMod;
import io.github.dracenw.asvo.config.AsvoConfig;

/**
 * Hysteresis + cooldown dynamic resolution scaler tuned for Iris/Vulkan FBO stability.
 * Uses discrete steps inside MetalFX Spatial's 2x scaling range so G-buffers never thrash per-frame.
 */
public final class AsvoDynamicResolution {
    private static final float[] STEPS = {0.50f, 0.60f, 0.70f, 0.80f, 0.90f, 1.00f};
    private static final long MAX_FRAME_SAMPLE_NS = 250_000_000L;
    private static final long SCALE_DOWN_COOLDOWN_NS = 2_000_000_000L;
    private static final long SCALE_UP_COOLDOWN_NS = 3_000_000_000L;

    private static long lastFrameNs;
    private static double emaFrameMs;
    private static int currentStepIdx = -1;
    private static long lastAdjustNs;

    private AsvoDynamicResolution() {}

    public static void onFrameBegin(long nowNs) {
        if (currentStepIdx < 0) {
            currentStepIdx = closestStepIndex(AsvoConfig.renderScale);
            lastAdjustNs = nowNs;
        }
        long prevNs = lastFrameNs;
        lastFrameNs = nowNs;
        if (prevNs <= 0L) {
            return;
        }
        long dtNs = nowNs - prevNs;
        if (dtNs <= 0L || dtNs > MAX_FRAME_SAMPLE_NS) {
            return;
        }
        double dtMs = dtNs / 1_000_000.0;
        emaFrameMs = emaFrameMs <= 0.0 ? dtMs : (emaFrameMs * 0.90 + dtMs * 0.10);

        int targetFps = Math.max(30, AsvoConfig.drsTargetFps);
        double targetMs = 1000.0 / targetFps;
        if (emaFrameMs > targetMs * 1.12
                && nowNs - lastAdjustNs >= SCALE_DOWN_COOLDOWN_NS
                && currentStepIdx > 0) {
            int prevIdx = currentStepIdx--;
            lastAdjustNs = nowNs;
            AsvoMod.LOGGER.info(
                    "[ASVO] DRS adjusted 3D render scale: {}% -> {}% (ema={} ms, target={} ms)",
                    Math.round(STEPS[prevIdx] * 100.0f),
                    Math.round(STEPS[currentStepIdx] * 100.0f),
                    Math.round(emaFrameMs * 10.0) / 10.0,
                    Math.round(targetMs * 10.0) / 10.0);
        } else if (emaFrameMs < targetMs * 0.82
                && nowNs - lastAdjustNs >= SCALE_UP_COOLDOWN_NS
                && currentStepIdx < STEPS.length - 1) {
            int prevIdx = currentStepIdx++;
            lastAdjustNs = nowNs;
            AsvoMod.LOGGER.info(
                    "[ASVO] DRS adjusted 3D render scale: {}% -> {}% (ema={} ms, target={} ms)",
                    Math.round(STEPS[prevIdx] * 100.0f),
                    Math.round(STEPS[currentStepIdx] * 100.0f),
                    Math.round(emaFrameMs * 10.0) / 10.0,
                    Math.round(targetMs * 10.0) / 10.0);
        }
    }

    public static float currentScale() {
        if (currentStepIdx < 0) {
            currentStepIdx = closestStepIndex(AsvoConfig.renderScale);
        }
        return STEPS[currentStepIdx];
    }

    public static void reset() {
        lastFrameNs = 0L;
        emaFrameMs = 0.0;
        currentStepIdx = -1;
        lastAdjustNs = 0L;
    }

    private static int closestStepIndex(float scale) {
        int best = 0;
        float bestDiff = Math.abs(STEPS[0] - scale);
        for (int i = 1; i < STEPS.length; i++) {
            float diff = Math.abs(STEPS[i] - scale);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best;
    }
}
