package io.github.dracenw.asvo.shader;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Pure-Java fail-closed SPIR-V fragment shader optimizer.
 *
 * <p>When {@code useTrueFloat16} is enabled (device supports {@code shaderFloat16}), lowers safe
 * untainted fragment arithmetic islands to native 16-bit {@code OpTypeFloat 16} / {@code half}
 * operations with boundary {@code OpFConvert} bridges, guaranteeing native {@code half}/{@code half4}
 * execution on both KosmicKrisp (Mesa NIR) and MoltenVK (SPIRV-Cross). Otherwise injects
 * {@code RelaxedPrecision} decorations. Preserves full FP32 precision for coordinates, matrices,
 * derivatives, depth, divisions, bitcasts, {@code BuiltIn}s, and {@code NoContraction} chains via
 * fixed-point taint propagation.
 */
public final class SpirvFp16Rewriter {
    private static final int SPIRV_MAGIC = 0x07230203;
    private static final int HEADER_WORDS = 5;
    private static final int MAX_BOUND = 1_000_000;
    private static final int MAX_TAINT_ITERS = 6;

    private static final int EXEC_MODEL_FRAGMENT = 4;
    private static final int CAP_FLOAT16 = 9;

    private static final int DEC_RELAXED_PRECISION = 0;
    private static final int DEC_BUILTIN = 11;
    private static final int DEC_NO_CONTRACTION = 42;

    private static final int OP_UNDEF = 1;
    private static final int OP_NAME = 5;
    private static final int OP_EXT_INST_IMPORT = 11;
    private static final int OP_EXT_INST = 12;
    private static final int OP_ENTRY_POINT = 15;
    private static final int OP_CAPABILITY = 17;
    private static final int OP_TYPE_VOID = 19;
    private static final int OP_TYPE_FLOAT = 22;
    private static final int OP_TYPE_VECTOR = 23;
    private static final int OP_TYPE_POINTER = 32;
    private static final int OP_TYPE_FORWARD_POINTER = 39;
    private static final int OP_CONSTANT_TRUE = 41;
    private static final int OP_CONSTANT = 43;
    private static final int OP_CONSTANT_COMPOSITE = 44;
    private static final int OP_CONSTANT_NULL = 46;
    private static final int OP_SPEC_CONSTANT_OP = 52;
    private static final int OP_FUNCTION = 54;
    private static final int OP_FUNCTION_PARAMETER = 55;
    private static final int OP_VARIABLE = 59;
    private static final int OP_LOAD = 61;
    private static final int OP_STORE = 62;
    private static final int OP_ACCESS_CHAIN = 65;
    private static final int OP_IN_BOUNDS_ACCESS_CHAIN = 66;
    private static final int OP_PTR_ACCESS_CHAIN = 67;
    private static final int OP_DECORATE = 71;
    private static final int OP_MEMBER_DECORATE = 72;
    private static final int OP_GROUP_MEMBER_DECORATE = 75;
    private static final int OP_VECTOR_SHUFFLE = 79;
    private static final int OP_COMPOSITE_CONSTRUCT = 80;
    private static final int OP_COMPOSITE_EXTRACT = 81;
    private static final int OP_COMPOSITE_INSERT = 82;
    private static final int OP_COPY_OBJECT = 83;
    private static final int OP_IMAGE_SAMPLE_IMPLICIT_LOD = 87;
    private static final int OP_IMAGE_DREF_GATHER = 97;
    private static final int OP_IMAGE_READ = 98;
    private static final int OP_IMAGE_WRITE = 99;
    private static final int OP_FCONVERT = 115;
    private static final int OP_BITCAST = 124;
    private static final int OP_FNEGATE = 127;
    private static final int OP_FADD = 129;
    private static final int OP_FSUB = 131;
    private static final int OP_FMUL = 133;
    private static final int OP_FDIV = 136;
    private static final int OP_FREM = 140;
    private static final int OP_FMOD = 141;
    private static final int OP_VECTOR_TIMES_SCALAR = 142;
    private static final int OP_MATRIX_TIMES_SCALAR = 143;
    private static final int OP_OUTER_PRODUCT = 147;
    private static final int OP_DOT = 148;
    private static final int OP_SELECT = 169;
    private static final int OP_DPDX = 207;
    private static final int OP_FWIDTH_COARSE = 215;
    private static final int OP_PHI = 245;
    private static final int OP_LABEL = 248;
    private static final int OP_DECORATE_ID = 332;
    private static final int OP_DECORATE_STRING = 5632;
    private static final int OP_MEMBER_DECORATE_STRING = 5633;

    private static final int GLSL_ROUND = 1;
    private static final int GLSL_ROUND_EVEN = 2;
    private static final int GLSL_TRUNC = 3;
    private static final int GLSL_FABS = 4;
    private static final int GLSL_FSIGN = 6;
    private static final int GLSL_FLOOR = 8;
    private static final int GLSL_CEIL = 9;
    private static final int GLSL_FRACT = 10;
    private static final int GLSL_SIN = 13;
    private static final int GLSL_COS = 14;
    private static final int GLSL_POW = 26;
    private static final int GLSL_EXP = 27;
    private static final int GLSL_LOG = 28;
    private static final int GLSL_EXP2 = 29;
    private static final int GLSL_LOG2 = 30;
    private static final int GLSL_SQRT = 31;
    private static final int GLSL_INVERSE_SQRT = 32;
    private static final int GLSL_FMIN = 37;
    private static final int GLSL_FMAX = 40;
    private static final int GLSL_FCLAMP = 43;
    private static final int GLSL_FMIX = 46;
    private static final int GLSL_STEP = 48;
    private static final int GLSL_SMOOTH_STEP = 49;
    private static final int GLSL_FMA = 50;
    private static final int GLSL_LENGTH = 66;
    private static final int GLSL_REFRACT = 72;

    private SpirvFp16Rewriter() {}

    public static ByteBuffer rewriteDirect(ByteBuffer input, boolean useTrueFloat16) {
        if (input == null || input.remaining() < HEADER_WORDS * 4 || (input.remaining() & 3) != 0) {
            AsvoShaderStats.recordSkipped();
            return input;
        }
        byte[] bytes = new byte[input.remaining()];
        int pos = input.position();
        input.get(bytes);
        input.position(pos);

        byte[] out = rewrite(bytes, useTrueFloat16);
        if (out == bytes) {
            return input;
        }
        ByteBuffer nativeOut = MemoryUtil.memAlloc(out.length).order(ByteOrder.LITTLE_ENDIAN);
        nativeOut.put(out);
        nativeOut.flip();
        return nativeOut;
    }

    public static byte[] rewrite(byte[] input) {
        return rewrite(input, true);
    }

    public static byte[] rewrite(byte[] input, boolean useTrueFloat16) {
        if (input == null || input.length < HEADER_WORDS * 4 || (input.length & 3) != 0) {
            AsvoShaderStats.recordSkipped();
            return input;
        }
        int wordLen = input.length >>> 2;
        int[] words = new int[wordLen];
        for (int i = 0; i < wordLen; i++) {
            int o = i << 2;
            words[i] = (input[o] & 0xFF)
                    | ((input[o + 1] & 0xFF) << 8)
                    | ((input[o + 2] & 0xFF) << 16)
                    | ((input[o + 3] & 0xFF) << 24);
        }
        if (words[0] != SPIRV_MAGIC || words[4] != 0) {
            AsvoShaderStats.recordSkipped();
            return input;
        }
        int bound = words[3];
        if (bound <= 1 || bound > MAX_BOUND) {
            AsvoShaderStats.recordSkipped();
            return input;
        }

        boolean[] isF32Scalar = new boolean[bound];
        boolean[] isF16Scalar = new boolean[bound];
        int[] vecElemType = new int[bound];
        int[] vecCompCount = new int[bound];
        int[] resultType = new int[bound];
        boolean[] alreadyRelaxed = new boolean[bound];
        boolean[] hasOtherDecoration = new boolean[bound];
        boolean[] tainted = new boolean[bound];
        boolean[] arithCandidate = new boolean[bound];
        boolean[] glueCandidate = new boolean[bound];
        boolean[] isConstant = new boolean[bound];
        boolean[] canLowerConst = new boolean[bound];
        int[] constWordPos = new int[bound];
        int[] constWidth = new int[bound];

        int fragEntries = 0;
        int otherEntries = 0;
        int glslExtId = -1;
        int lastCapEnd = HEADER_WORDS;
        int lastAnnotationEnd = -1;
        int firstSection9Pos = -1;
        int firstFuncPos = -1;
        boolean hasFloat16Cap = false;
        int f16ScalarId = 0;

        int pos = HEADER_WORDS;
        while (pos < wordLen) {
            int w0 = words[pos];
            int wc = (w0 >>> 16) & 0xFFFF;
            int op = w0 & 0xFFFF;
            if (wc < 1 || pos + wc > wordLen) {
                AsvoShaderStats.recordSkipped();
                return input;
            }
            if (op == OP_CAPABILITY) {
                lastCapEnd = pos + wc;
                if (wc >= 2 && words[pos + 1] == CAP_FLOAT16) hasFloat16Cap = true;
            }
            if (isAnnotationOp(op)) {
                lastAnnotationEnd = pos + wc;
            }
            if (firstSection9Pos < 0 && isTypeConstVarOrFunc(op)) {
                firstSection9Pos = pos;
            }
            if (firstFuncPos < 0 && op == OP_FUNCTION) {
                firstFuncPos = pos;
            }
            switch (op) {
                case OP_ENTRY_POINT -> {
                    if (wc >= 2) {
                        if (words[pos + 1] == EXEC_MODEL_FRAGMENT) fragEntries++;
                        else otherEntries++;
                    }
                }
                case OP_EXT_INST_IMPORT -> {
                    if (wc >= 6 && isGlslStd450(words, pos + 2, wc - 2)) {
                        int id = words[pos + 1];
                        if (validId(id, bound)) glslExtId = id;
                    }
                }
                case OP_TYPE_FLOAT -> {
                    if (wc >= 3 && validId(words[pos + 1], bound)) {
                        if (words[pos + 2] == 32) isF32Scalar[words[pos + 1]] = true;
                        else if (words[pos + 2] == 16) {
                            isF16Scalar[words[pos + 1]] = true;
                            if (f16ScalarId == 0) f16ScalarId = words[pos + 1];
                        }
                    }
                }
                case OP_TYPE_VECTOR -> {
                    if (wc >= 4 && validId(words[pos + 1], bound) && validId(words[pos + 2], bound)) {
                        vecElemType[words[pos + 1]] = words[pos + 2];
                        vecCompCount[words[pos + 1]] = words[pos + 3];
                    }
                }
                case OP_DECORATE -> {
                    if (wc >= 3 && validId(words[pos + 1], bound)) {
                        int id = words[pos + 1];
                        int dec = words[pos + 2];
                        if (dec == DEC_RELAXED_PRECISION) alreadyRelaxed[id] = true;
                        else {
                            hasOtherDecoration[id] = true;
                            if (dec == DEC_BUILTIN || dec == DEC_NO_CONTRACTION) tainted[id] = true;
                        }
                    }
                }
                case OP_DECORATE_ID, OP_DECORATE_STRING -> {
                    if (wc >= 2 && validId(words[pos + 1], bound)) {
                        hasOtherDecoration[words[pos + 1]] = true;
                    }
                }
                case OP_MEMBER_DECORATE -> {
                    if (wc >= 4 && validId(words[pos + 1], bound)) {
                        int dec = words[pos + 3];
                        if (dec == DEC_BUILTIN || dec == DEC_NO_CONTRACTION) tainted[words[pos + 1]] = true;
                    }
                }
                case OP_CONSTANT -> {
                    if (wc >= 4 && validId(words[pos + 1], bound) && validId(words[pos + 2], bound)) {
                        int ty = words[pos + 1];
                        int res = words[pos + 2];
                        resultType[res] = ty;
                        isConstant[res] = true;
                        if (isF32Scalar[ty] && wc == 4
                                && isExactOrNormalFp16(Float.intBitsToFloat(words[pos + 3]))) {
                            canLowerConst[res] = true;
                            constWordPos[res] = pos;
                            constWidth[res] = 1;
                        }
                    }
                }
                case OP_CONSTANT_COMPOSITE -> {
                    if (wc >= 3 && validId(words[pos + 1], bound) && validId(words[pos + 2], bound)) {
                        int ty = words[pos + 1];
                        int res = words[pos + 2];
                        resultType[res] = ty;
                        isConstant[res] = true;
                        int elem = vecElemType[ty];
                        int cnt = vecCompCount[ty];
                        if (elem > 0 && isF32Scalar[elem] && cnt >= 2 && cnt <= 4 && wc == 3 + cnt) {
                            boolean allLowerable = true;
                            for (int k = 3; k < wc; k++) {
                                int cid = words[pos + k];
                                if (!validId(cid, bound) || !canLowerConst[cid]) {
                                    allLowerable = false;
                                    break;
                                }
                            }
                            if (allLowerable) {
                                canLowerConst[res] = true;
                                constWordPos[res] = pos;
                                constWidth[res] = cnt;
                            }
                        }
                    }
                }
                case OP_CONSTANT_NULL -> {
                    if (wc == 3 && validId(words[pos + 1], bound) && validId(words[pos + 2], bound)) {
                        int ty = words[pos + 1];
                        int res = words[pos + 2];
                        resultType[res] = ty;
                        isConstant[res] = true;
                        if (isF32Scalar[ty]) {
                            canLowerConst[res] = true;
                            constWordPos[res] = pos;
                            constWidth[res] = 1;
                        } else {
                            int elem = vecElemType[ty];
                            int cnt = vecCompCount[ty];
                            if (elem > 0 && isF32Scalar[elem] && cnt >= 2 && cnt <= 4) {
                                canLowerConst[res] = true;
                                constWordPos[res] = pos;
                                constWidth[res] = cnt;
                            }
                        }
                    }
                }
                default -> {
                    if (hasTypedResult(op) && wc >= 3) {
                        int ty = words[pos + 1];
                        int res = words[pos + 2];
                        if (validId(ty, bound) && validId(res, bound)) {
                            resultType[res] = ty;
                            if (firstFuncPos >= 0 && isSafeArithmetic(op, words, pos, wc, glslExtId)) {
                                arithCandidate[res] = true;
                            } else if (firstFuncPos >= 0 && isSafeGlue(op, wc)) {
                                glueCandidate[res] = true;
                            }
                            if (op >= OP_CONSTANT_TRUE && op <= OP_SPEC_CONSTANT_OP) {
                                isConstant[res] = true;
                            }
                            if (isPrecisionSinkOp(op, words, pos, wc, glslExtId)) {
                                tainted[res] = true;
                                taintSinkOperands(op, words, pos, wc, tainted, bound);
                            }
                        }
                    } else if (op == OP_IMAGE_WRITE && wc >= 4) {
                        markTaint(words[pos + 2], tainted, bound);
                    }
                }
            }
            pos += wc;
        }

        if (fragEntries == 0 || otherEntries > 0 || firstSection9Pos < 0 || firstFuncPos < 0 || lastAnnotationEnd > firstSection9Pos) {
            AsvoShaderStats.recordSkipped();
            return input;
        }
        int[] f32Width = new int[bound];
        int[] f16VecIds = new int[5];
        for (int id = 1; id < bound; id++) {
            if (isF32Scalar[id]) {
                f32Width[id] = 1;
            } else {
                int elem = vecElemType[id];
                int cnt = vecCompCount[id];
                if (elem > 0 && cnt >= 2 && cnt <= 4) {
                    if (isF32Scalar[elem]) f32Width[id] = cnt;
                    else if (isF16Scalar[elem] && f16VecIds[cnt] == 0) f16VecIds[cnt] = id;
                }
            }
        }

        propagatePointerTypes(words, wordLen, HEADER_WORDS, tainted, bound);
        for (int id = 1; id < bound; id++) {
            int ty = resultType[id];
            if (ty > 0 && tainted[ty]) tainted[id] = true;
        }

        for (int iter = 0; iter < MAX_TAINT_ITERS; iter++) {
            boolean changed = false;
            pos = firstSection9Pos;
            while (pos < wordLen) {
                int w0 = words[pos];
                int wc = (w0 >>> 16) & 0xFFFF;
                int op = w0 & 0xFFFF;
                if (op == OP_STORE && wc >= 3) {
                    int ptr = words[pos + 1];
                    if (validId(ptr, bound) && tainted[ptr]) changed |= markTaint(words[pos + 2], tainted, bound);
                } else if (op == OP_LOAD && wc >= 4) {
                    int res = words[pos + 2];
                    int ptr = words[pos + 3];
                    if (validId(ptr, bound) && tainted[ptr]) changed |= markTaint(res, tainted, bound);
                    else if (validId(res, bound) && tainted[res]) changed |= markTaint(ptr, tainted, bound);
                } else if ((op == OP_ACCESS_CHAIN || op == OP_IN_BOUNDS_ACCESS_CHAIN || op == OP_PTR_ACCESS_CHAIN) && wc >= 4) {
                    int base = words[pos + 3];
                    if (validId(base, bound) && tainted[base]) changed |= markTaint(words[pos + 2], tainted, bound);
                } else if (hasTypedResult(op) && wc >= 3) {
                    int res = words[pos + 2];
                    if (validId(res, bound) && tainted[res]) {
                        changed |= propagateResultToOperands(op, words, pos, wc, tainted, bound);
                    }
                }
                pos += wc;
            }
            if (!changed) break;
        }

        boolean[] promote = new boolean[bound];
        int promoteCount = 0;
        int protectedTainted = 0;
        for (int id = 1; id < bound; id++) {
            if (!arithCandidate[id] || hasOtherDecoration[id] || f32Width[resultType[id]] == 0) continue;
            if (tainted[id]) {
                protectedTainted++;
                continue;
            }
            promote[id] = true;
            promoteCount++;
        }
        if (promoteCount > 0) {
            int demoted = demoteTaintedSensitiveOps(
                    words, wordLen, firstFuncPos, bound, glslExtId, tainted, promote);
            promoteCount -= demoted;
            protectedTainted += demoted;
        }

        if (promoteCount == 0) {
            AsvoShaderStats.recordOptimized(0, protectedTainted);
            return input;
        }
        if (!useTrueFloat16) {
            return emitRelaxedDecorations(input, words, wordLen, bound, promote, alreadyRelaxed,
                    lastAnnotationEnd >= 0 ? lastAnnotationEnd : firstSection9Pos, protectedTainted);
        }
        for (int id = 1; id < bound; id++) {
            if (hasOtherDecoration[id]) canLowerConst[id] = false;
        }
        return emitTrueFloat16(input, words, wordLen, bound, firstSection9Pos, firstFuncPos, lastCapEnd,
                hasFloat16Cap, f16ScalarId, f16VecIds, f32Width, resultType, promote,
                tainted, hasOtherDecoration, glueCandidate, isConstant,
                canLowerConst, constWordPos, constWidth, protectedTainted);
    }

    private static byte[] emitRelaxedDecorations(
            byte[] input, int[] words, int wordLen, int bound, boolean[] promote,
            boolean[] alreadyRelaxed, int insertPos, int protectedTainted) {
        int[] ids = new int[bound];
        int count = 0;
        for (int id = 1; id < bound; id++) {
            if (promote[id] && !alreadyRelaxed[id]) ids[count++] = id;
        }
        if (count == 0) {
            AsvoShaderStats.recordOptimized(0, protectedTainted);
            return input;
        }
        byte[] out = new byte[(wordLen + count * 3) << 2];
        writeWords(words, 0, insertPos, out, 0);
        int byteOff = insertPos << 2;
        for (int i = 0; i < count; i++) {
            byteOff = putWord(out, byteOff, (3 << 16) | OP_DECORATE);
            byteOff = putWord(out, byteOff, ids[i]);
            byteOff = putWord(out, byteOff, DEC_RELAXED_PRECISION);
        }
        writeWords(words, insertPos, wordLen - insertPos, out, byteOff);
        AsvoShaderStats.recordOptimized(count, protectedTainted);
        return out;
    }

    private static byte[] emitTrueFloat16(
            byte[] input, int[] words, int wordLen, int bound, int firstSection9Pos, int firstFuncPos,
            int lastCapEnd, boolean hasFloat16Cap, int existingF16Scalar, int[] existingF16Vecs,
            int[] f32Width, int[] resultType, boolean[] promote, boolean[] tainted,
            boolean[] hasOtherDecoration, boolean[] glueCandidate, boolean[] isConstant,
            boolean[] canLowerConst, int[] constWordPos, int[] constWidth, int protectedTainted) {
        validatePromotedOperands(words, wordLen, firstFuncPos, bound, f32Width, resultType, promote);
        int coalescedGlueCount = expandGlueCandidates(
                words, wordLen, firstFuncPos, bound, f32Width, resultType,
                promote, tainted, hasOtherDecoration, glueCandidate, isConstant);

        boolean[] needsF32Bridge = new boolean[bound];
        computeNeedsF32Bridge(words, wordLen, firstFuncPos, bound, promote, needsF32Bridge);
        int prunedCount = pruneUnprofitableIslands(
                words, wordLen, firstFuncPos, bound, promote, glueCandidate, canLowerConst, needsF32Bridge);

        Arrays.fill(needsF32Bridge, false);
        computeNeedsF32Bridge(words, wordLen, firstFuncPos, bound, promote, needsF32Bridge);

        boolean[] needWidth = new boolean[5];
        boolean[] needHalfConst = new boolean[bound];
        int activePromoted = collectNeededWidths(
                words, wordLen, firstFuncPos, bound, f32Width, resultType, promote,
                canLowerConst, constWordPos, constWidth, needWidth, needHalfConst);
        if (activePromoted == 0) {
            AsvoShaderStats.recordOptimized(0, 0, prunedCount, 0, protectedTainted);
            return input;
        }

        int nextId = bound;
        int[] halfId = new int[bound];
        for (int id = 1; id < bound; id++) {
            if (promote[id]) halfId[id] = nextId++;
        }

        int f16ScalarId = existingF16Scalar;
        boolean emitF16Scalar = needWidth[1] && f16ScalarId == 0;
        if (emitF16Scalar) f16ScalarId = nextId++;

        int[] f16VecIds = existingF16Vecs.clone();
        boolean[] emitF16Vec = new boolean[5];
        for (int c = 2; c <= 4; c++) {
            if (needWidth[c] && f16VecIds[c] == 0) {
                f16VecIds[c] = nextId++;
                emitF16Vec[c] = true;
            }
        }

        int[] halfConstId = new int[bound];
        for (int id = 1; id < bound; id++) {
            if (needHalfConst[id]) halfConstId[id] = nextId++;
        }

        WordBuf buf = new WordBuf(wordLen + activePromoted * 8 + 16);
        buf.appendSlice(words, 0, HEADER_WORDS);

        int[] resolvedOps = new int[16];
        int[] blockConvId = new int[bound];
        int[] blockConvStamp = new int[bound];
        int blockStamp = 1;
        long fconvertsEmitted = 0;

        int pos = HEADER_WORDS;
        while (pos < wordLen) {
            if (!hasFloat16Cap && pos == lastCapEnd) {
                buf.add((2 << 16) | OP_CAPABILITY, CAP_FLOAT16);
                hasFloat16Cap = true;
            }
            if (pos == firstFuncPos) {
                if (emitF16Scalar) buf.add((3 << 16) | OP_TYPE_FLOAT, f16ScalarId, 16);
                for (int c = 2; c <= 4; c++) {
                    if (emitF16Vec[c]) buf.add((4 << 16) | OP_TYPE_VECTOR, f16VecIds[c], f16ScalarId, c);
                }
                emitHalfConstants(buf, words, bound, f16ScalarId, f16VecIds, halfConstId, constWordPos, constWidth);
            }

            int w0 = words[pos];
            int wc = (w0 >>> 16) & 0xFFFF;
            int op = w0 & 0xFFFF;
            if (op == OP_LABEL) {
                blockStamp++;
                buf.appendSlice(words, pos, wc);
            } else if (op == OP_NAME && wc >= 2 && validId(words[pos + 1], bound)
                    && promote[words[pos + 1]] && !needsF32Bridge[words[pos + 1]]) {
                buf.add(w0);
                buf.add(halfId[words[pos + 1]]);
                buf.appendSlice(words, pos + 2, wc - 2);
            } else if (op == OP_DECORATE && wc >= 3 && validId(words[pos + 1], bound)
                    && promote[words[pos + 1]] && words[pos + 2] == DEC_RELAXED_PRECISION) {
                // Dropped because the result is now natively 16-bit float.
            } else if (pos >= firstFuncPos && hasTypedResult(op) && wc >= 3
                    && validId(words[pos + 2], bound) && promote[words[pos + 2]]) {
                int origTy = words[pos + 1];
                int origRes = words[pos + 2];
                int opStart = operandStart(op);
                int opEnd = operandEnd(op, wc);
                int opCount = opEnd - opStart;
                if (opCount > resolvedOps.length) resolvedOps = new int[opCount];
                for (int i = 0; i < opCount; i++) {
                    int opId = words[pos + opStart + i];
                    if (promote[opId]) {
                        resolvedOps[i] = halfId[opId];
                    } else if (halfConstId[opId] != 0) {
                        resolvedOps[i] = halfConstId[opId];
                    } else if (blockConvStamp[opId] == blockStamp) {
                        resolvedOps[i] = blockConvId[opId];
                    } else {
                        int convId = nextId++;
                        int w = f32Width[resultType[opId]];
                        int hTy = (w == 1) ? f16ScalarId : f16VecIds[w];
                        buf.add((4 << 16) | OP_FCONVERT, hTy, convId, opId);
                        blockConvId[opId] = convId;
                        blockConvStamp[opId] = blockStamp;
                        fconvertsEmitted++;
                        resolvedOps[i] = convId;
                    }
                }
                int resW = f32Width[origTy];
                int halfResTy = (resW == 1) ? f16ScalarId : f16VecIds[resW];
                buf.add(w0);
                buf.add(halfResTy);
                buf.add(halfId[origRes]);
                for (int k = 3; k < opStart; k++) buf.add(words[pos + k]);
                for (int i = 0; i < opCount; i++) buf.add(resolvedOps[i]);
                for (int k = opEnd; k < wc; k++) buf.add(words[pos + k]);
                if (needsF32Bridge[origRes]) {
                    buf.add((4 << 16) | OP_FCONVERT, origTy, origRes, halfId[origRes]);
                    fconvertsEmitted++;
                }
            } else {
                buf.appendSlice(words, pos, wc);
            }
            pos += wc;
        }
        buf.setBound(nextId);
        AsvoShaderStats.recordOptimized(activePromoted, coalescedGlueCount, prunedCount, fconvertsEmitted, protectedTainted);
        return buf.toLittleEndianBytes();
    }

    private static int operandStart(int op) {
        if (op == OP_EXT_INST) return 5;
        if (op == OP_SELECT) return 4;
        return 3;
    }

    private static int operandEnd(int op, int wc) {
        if (op == OP_COMPOSITE_EXTRACT) return Math.min(4, wc);
        if (op == OP_VECTOR_SHUFFLE) return Math.min(5, wc);
        return wc;
    }

    private static boolean isSafeGlue(int op, int wc) {
        return (op == OP_COMPOSITE_EXTRACT && wc == 5)
                || (op == OP_VECTOR_SHUFFLE && wc >= 6)
                || (op == OP_COMPOSITE_CONSTRUCT && wc >= 4)
                || (op == OP_COPY_OBJECT && wc == 4);
    }

    private static boolean allOperandsHaveF32Width(
            int op, int[] words, int pos, int wc, int bound, int[] f32Width, int[] resultType) {
        int start = operandStart(op);
        int end = operandEnd(op, wc);
        for (int k = start; k < end; k++) {
            int opId = words[pos + k];
            if (!validId(opId, bound) || resultType[opId] <= 0 || f32Width[resultType[opId]] == 0) {
                return false;
            }
        }
        return true;
    }

    private static void validatePromotedOperands(
            int[] words, int wordLen, int firstFuncPos, int bound,
            int[] f32Width, int[] resultType, boolean[] promote) {
        int pos = firstFuncPos;
        while (pos < wordLen) {
            int w0 = words[pos];
            int wc = (w0 >>> 16) & 0xFFFF;
            int op = w0 & 0xFFFF;
            if (hasTypedResult(op) && wc >= 3 && validId(words[pos + 2], bound) && promote[words[pos + 2]]) {
                if (!allOperandsHaveF32Width(op, words, pos, wc, bound, f32Width, resultType)) {
                    promote[words[pos + 2]] = false;
                }
            }
            pos += wc;
        }
    }

    private static int expandGlueCandidates(
            int[] words, int wordLen, int firstFuncPos, int bound, int[] f32Width, int[] resultType,
            boolean[] promote, boolean[] tainted, boolean[] hasOtherDecoration,
            boolean[] glueCandidate, boolean[] isConstant) {
        int coalesced = 0;
        boolean[] usedByPromoted = new boolean[bound];
        for (int iter = 0; iter < 5; iter++) {
            Arrays.fill(usedByPromoted, false);
            int pos = firstFuncPos;
            while (pos < wordLen) {
                int w0 = words[pos];
                int wc = (w0 >>> 16) & 0xFFFF;
                int op = w0 & 0xFFFF;
                if (hasTypedResult(op) && wc >= 3 && validId(words[pos + 2], bound) && promote[words[pos + 2]]) {
                    int end = operandEnd(op, wc);
                    for (int k = operandStart(op); k < end; k++) {
                        usedByPromoted[words[pos + k]] = true;
                    }
                }
                pos += wc;
            }

            boolean changed = false;
            pos = firstFuncPos;
            while (pos < wordLen) {
                int w0 = words[pos];
                int wc = (w0 >>> 16) & 0xFFFF;
                int op = w0 & 0xFFFF;
                if (hasTypedResult(op) && wc >= 3 && validId(words[pos + 2], bound)) {
                    int res = words[pos + 2];
                    int rw = f32Width[resultType[res]];
                    if (glueCandidate[res] && !promote[res] && !tainted[res] && !hasOtherDecoration[res]
                            && rw > 0 && allOperandsHaveF32Width(op, words, pos, wc, bound, f32Width, resultType)) {
                        boolean match = false;
                        if (op == OP_COMPOSITE_EXTRACT) {
                            match = rw == 1 && wc == 5 && f32Width[resultType[words[pos + 3]]] >= 2
                                    && promote[words[pos + 3]];
                        } else if (op == OP_VECTOR_SHUFFLE) {
                            match = rw >= 2 && wc >= 6
                                    && f32Width[resultType[words[pos + 3]]] >= 2
                                    && f32Width[resultType[words[pos + 4]]] >= 2
                                    && (promote[words[pos + 3]] || promote[words[pos + 4]]);
                        } else if (op == OP_COMPOSITE_CONSTRUCT) {
                            boolean anyPromoted = false;
                            boolean allPromotedOrConst = true;
                            for (int k = 3; k < wc; k++) {
                                int opId = words[pos + k];
                                if (promote[opId]) anyPromoted = true;
                                else if (!isConstant[opId]) allPromotedOrConst = false;
                            }
                            match = rw >= 2 && anyPromoted && (allPromotedOrConst || usedByPromoted[res]);
                        } else if (op == OP_COPY_OBJECT) {
                            match = wc == 4 && promote[words[pos + 3]];
                        }
                        if (match) {
                            promote[res] = true;
                            coalesced++;
                            changed = true;
                        }
                    }
                }
                pos += wc;
            }
            if (!changed) break;
        }
        return coalesced;
    }

    private static int pruneUnprofitableIslands(
            int[] words, int wordLen, int firstFuncPos, int bound, boolean[] promote,
            boolean[] glueCandidate, boolean[] canLowerConst, boolean[] needsF32Bridge) {
        int[] ufParent = new int[bound];
        for (int id = 0; id < bound; id++) {
            ufParent[id] = id;
        }
        int pos = firstFuncPos;
        while (pos < wordLen) {
            int w0 = words[pos];
            int wc = (w0 >>> 16) & 0xFFFF;
            int op = w0 & 0xFFFF;
            if (hasTypedResult(op) && wc >= 3 && validId(words[pos + 2], bound) && promote[words[pos + 2]]) {
                int res = words[pos + 2];
                int end = operandEnd(op, wc);
                for (int k = operandStart(op); k < end; k++) {
                    int opId = words[pos + k];
                    if (validId(opId, bound) && promote[opId]) {
                        ufUnion(ufParent, res, opId);
                    }
                }
            }
            pos += wc;
        }

        int[] arithOps = new int[bound];
        int[] outputConvs = new int[bound];
        for (int id = 1; id < bound; id++) {
            if (!promote[id]) continue;
            int root = ufFind(ufParent, id);
            if (!glueCandidate[id]) arithOps[root]++;
            if (needsF32Bridge[id]) outputConvs[root]++;
        }

        int[] inputConvs = new int[bound];
        int[] lastSeenRoot = new int[bound];
        pos = firstFuncPos;
        while (pos < wordLen) {
            int w0 = words[pos];
            int wc = (w0 >>> 16) & 0xFFFF;
            int op = w0 & 0xFFFF;
            if (hasTypedResult(op) && wc >= 3 && validId(words[pos + 2], bound) && promote[words[pos + 2]]) {
                int root = ufFind(ufParent, words[pos + 2]);
                int end = operandEnd(op, wc);
                for (int k = operandStart(op); k < end; k++) {
                    int opId = words[pos + k];
                    if (validId(opId, bound) && !promote[opId] && !canLowerConst[opId] && lastSeenRoot[opId] != root) {
                        lastSeenRoot[opId] = root;
                        inputConvs[root]++;
                    }
                }
            }
            pos += wc;
        }

        int pruned = 0;
        for (int id = 1; id < bound; id++) {
            if (!promote[id]) continue;
            int root = ufFind(ufParent, id);
            if (arithOps[root] <= inputConvs[root] + outputConvs[root]) {
                promote[id] = false;
                pruned++;
            }
        }
        return pruned;
    }

    private static int ufFind(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static void ufUnion(int[] parent, int a, int b) {
        int ra = ufFind(parent, a);
        int rb = ufFind(parent, b);
        if (ra != rb) {
            parent[rb] = ra;
        }
    }

    private static void computeNeedsF32Bridge(
            int[] words, int wordLen, int firstFuncPos, int bound, boolean[] promote, boolean[] needsF32Bridge) {
        int pos = firstFuncPos;
        while (pos < wordLen) {
            int w0 = words[pos];
            int wc = (w0 >>> 16) & 0xFFFF;
            int op = w0 & 0xFFFF;
            boolean isPromoted = hasTypedResult(op) && wc >= 3 && validId(words[pos + 2], bound) && promote[words[pos + 2]];
            if (!isPromoted) {
                markNonPromotedConsumers(op, words, pos, wc, bound, promote, needsF32Bridge);
            }
            pos += wc;
        }
    }

    private static int collectNeededWidths(
            int[] words, int wordLen, int firstFuncPos, int bound,
            int[] f32Width, int[] resultType, boolean[] promote,
            boolean[] canLowerConst, int[] constWordPos, int[] constWidth,
            boolean[] needWidth, boolean[] needHalfConst) {
        int activePromoted = 0;
        int pos = firstFuncPos;
        while (pos < wordLen) {
            int w0 = words[pos];
            int wc = (w0 >>> 16) & 0xFFFF;
            int op = w0 & 0xFFFF;
            if (hasTypedResult(op) && wc >= 3 && validId(words[pos + 2], bound) && promote[words[pos + 2]]) {
                activePromoted++;
                int rw = f32Width[resultType[words[pos + 2]]];
                needWidth[rw] = true;
                if (rw >= 2) needWidth[1] = true;
                int end = operandEnd(op, wc);
                for (int k = operandStart(op); k < end; k++) {
                    int opId = words[pos + k];
                    if (!promote[opId] && canLowerConst[opId]) {
                        markHalfConstantNeeded(opId, words, constWordPos, constWidth, needHalfConst, needWidth);
                    } else {
                        int ow = f32Width[resultType[opId]];
                        needWidth[ow] = true;
                        if (ow >= 2) needWidth[1] = true;
                    }
                }
            }
            pos += wc;
        }
        return activePromoted;
    }

    private static void markHalfConstantNeeded(
            int constId, int[] words, int[] constWordPos, int[] constWidth,
            boolean[] needHalfConst, boolean[] needWidth) {
        if (needHalfConst[constId]) return;
        needHalfConst[constId] = true;
        int cw = constWidth[constId];
        needWidth[cw] = true;
        if (cw >= 2) needWidth[1] = true;
        int cPos = constWordPos[constId];
        if ((words[cPos] & 0xFFFF) == OP_CONSTANT_COMPOSITE) {
            int wc = (words[cPos] >>> 16) & 0xFFFF;
            for (int k = 3; k < wc; k++) {
                needHalfConst[words[cPos + k]] = true;
            }
        }
    }

    private static void emitHalfConstants(
            WordBuf buf, int[] words, int bound, int f16ScalarId, int[] f16VecIds,
            int[] halfConstId, int[] constWordPos, int[] constWidth) {
        for (int id = 1; id < bound; id++) {
            if (halfConstId[id] == 0 || constWidth[id] != 1) continue;
            int cPos = constWordPos[id];
            if ((words[cPos] & 0xFFFF) == OP_CONSTANT_NULL) {
                buf.add((3 << 16) | OP_CONSTANT_NULL, f16ScalarId, halfConstId[id]);
            } else {
                int halfBits = Float.floatToFloat16(Float.intBitsToFloat(words[cPos + 3])) & 0xFFFF;
                buf.add((4 << 16) | OP_CONSTANT, f16ScalarId, halfConstId[id], halfBits);
            }
        }
        for (int id = 1; id < bound; id++) {
            if (halfConstId[id] == 0 || constWidth[id] < 2) continue;
            int cPos = constWordPos[id];
            int n = constWidth[id];
            int vTy = f16VecIds[n];
            if ((words[cPos] & 0xFFFF) == OP_CONSTANT_NULL) {
                buf.add((3 << 16) | OP_CONSTANT_NULL, vTy, halfConstId[id]);
            } else {
                buf.add(((3 + n) << 16) | OP_CONSTANT_COMPOSITE, vTy, halfConstId[id]);
                for (int k = 0; k < n; k++) {
                    buf.add(halfConstId[words[cPos + 3 + k]]);
                }
            }
        }
    }

    private static boolean isExactOrNormalFp16(float f) {
        if (!Float.isFinite(f)) return false;
        float abs = Math.abs(f);
        return abs == 0.0f || (abs >= 6.1035156e-5f && abs <= 65504.0f);
    }

    private static void markNonPromotedConsumers(
            int op, int[] words, int pos, int wc, int bound, boolean[] promote, boolean[] needsF32Bridge) {
        if (op == OP_EXT_INST) {
            for (int k = 5; k < wc; k++) {
                int id = words[pos + k];
                if (validId(id, bound) && promote[id]) needsF32Bridge[id] = true;
            }
            return;
        }
        if (op == OP_COMPOSITE_EXTRACT) {
            if (wc >= 4 && validId(words[pos + 3], bound) && promote[words[pos + 3]]) {
                needsF32Bridge[words[pos + 3]] = true;
            }
            return;
        }
        if (op == OP_VECTOR_SHUFFLE) {
            for (int k = 3; k <= 4 && k < wc; k++) {
                int id = words[pos + k];
                if (validId(id, bound) && promote[id]) needsF32Bridge[id] = true;
            }
            return;
        }
        if (op == OP_LOAD) {
            if (wc >= 4 && validId(words[pos + 3], bound) && promote[words[pos + 3]]) {
                needsF32Bridge[words[pos + 3]] = true;
            }
            return;
        }
        if (op == OP_STORE) {
            for (int k = 1; k <= 2 && k < wc; k++) {
                int id = words[pos + k];
                if (validId(id, bound) && promote[id]) needsF32Bridge[id] = true;
            }
            return;
        }
        if (op == OP_PHI) {
            for (int k = 3; k + 1 < wc; k += 2) {
                int id = words[pos + k];
                if (validId(id, bound) && promote[id]) needsF32Bridge[id] = true;
            }
            return;
        }
        if (op == OP_SELECT) {
            for (int k = 4; k < wc; k++) {
                int id = words[pos + k];
                if (validId(id, bound) && promote[id]) needsF32Bridge[id] = true;
            }
            return;
        }
        int start = hasTypedResult(op) ? 3 : 1;
        for (int k = start; k < wc; k++) {
            int id = words[pos + k];
            if (validId(id, bound) && promote[id]) needsF32Bridge[id] = true;
        }
    }

    private static void propagatePointerTypes(int[] words, int wordLen, int startPos, boolean[] tainted, int bound) {
        for (int iter = 0; iter < 3; iter++) {
            boolean changed = false;
            int pos = startPos;
            while (pos < wordLen) {
                int w0 = words[pos];
                int wc = (w0 >>> 16) & 0xFFFF;
                int op = w0 & 0xFFFF;
                if (op == OP_TYPE_POINTER && wc >= 4 && validId(words[pos + 3], bound) && tainted[words[pos + 3]]) {
                    changed |= markTaint(words[pos + 1], tainted, bound);
                }
                pos += wc;
            }
            if (!changed) break;
        }
    }

    private static boolean propagateResultToOperands(int op, int[] words, int pos, int wc, boolean[] tainted, int bound) {
        if (op == OP_UNDEF || (op >= OP_CONSTANT_TRUE && op <= OP_SPEC_CONSTANT_OP)
                || op == OP_FUNCTION || op == OP_FUNCTION_PARAMETER || op == OP_VARIABLE) {
            return false;
        }
        boolean changed = false;
        if (op == OP_EXT_INST) {
            for (int k = 5; k < wc; k++) changed |= markTaint(words[pos + k], tainted, bound);
        } else if (op == OP_SELECT) {
            for (int k = 4; k < wc; k++) changed |= markTaint(words[pos + k], tainted, bound);
        } else if (op == OP_FDIV) {
            if (wc >= 5) changed |= markTaint(words[pos + 4], tainted, bound);
        } else if (op == OP_COMPOSITE_EXTRACT || op == 68) {
            if (wc >= 4) changed |= markTaint(words[pos + 3], tainted, bound);
        } else if (op == OP_VECTOR_SHUFFLE || op == OP_COMPOSITE_INSERT) {
            if (wc >= 4) changed |= markTaint(words[pos + 3], tainted, bound);
            if (wc >= 5) changed |= markTaint(words[pos + 4], tainted, bound);
        } else if (op >= OP_IMAGE_SAMPLE_IMPLICIT_LOD && op <= OP_IMAGE_READ) {
            int maskIdx = (op == 89 || op == 90 || op == 93 || op == 94 || op == 96 || op == 97) ? 6 : 5;
            for (int k = 4; k < wc; k++) {
                if (k != maskIdx) changed |= markTaint(words[pos + k], tainted, bound);
            }
        } else if (op == 57) {
            for (int k = 4; k < wc; k++) changed |= markTaint(words[pos + k], tainted, bound);
        } else if (op == OP_PHI) {
            for (int k = 3; k + 1 < wc; k += 2) changed |= markTaint(words[pos + k], tainted, bound);
        } else {
            for (int k = 3; k < wc; k++) changed |= markTaint(words[pos + k], tainted, bound);
        }
        return changed;
    }

    private static void taintSinkOperands(int op, int[] words, int pos, int wc, boolean[] tainted, int bound) {
        if (op == OP_FDIV) {
            if (wc >= 5) markTaint(words[pos + 4], tainted, bound);
        } else if (op >= OP_IMAGE_SAMPLE_IMPLICIT_LOD && op <= OP_IMAGE_READ) {
            int maskIdx = (op == 89 || op == 90 || op == 93 || op == 94 || op == 96 || op == 97) ? 6 : 5;
            for (int k = 4; k < wc; k++) {
                if (k != maskIdx) markTaint(words[pos + k], tainted, bound);
            }
        } else if (op == OP_EXT_INST) {
            for (int k = 5; k < wc; k++) markTaint(words[pos + k], tainted, bound);
        } else if (op == OP_SELECT) {
            for (int k = 4; k < wc; k++) markTaint(words[pos + k], tainted, bound);
        } else {
            for (int k = 3; k < wc; k++) markTaint(words[pos + k], tainted, bound);
        }
    }

    private static int demoteTaintedSensitiveOps(
            int[] words, int wordLen, int firstFuncPos, int bound, int glslExtId,
            boolean[] tainted, boolean[] promote) {
        int demoted = 0;
        int pos = firstFuncPos;
        while (pos < wordLen) {
            int w0 = words[pos];
            int wc = (w0 >>> 16) & 0xFFFF;
            int op = w0 & 0xFFFF;
            if (wc >= 3 && validId(words[pos + 2], bound) && promote[words[pos + 2]]
                    && isSensitiveHalfOp(op, words, pos, wc, glslExtId)) {
                int end = operandEnd(op, wc);
                for (int k = operandStart(op); k < end; k++) {
                    int opId = words[pos + k];
                    if (validId(opId, bound) && tainted[opId]) {
                        promote[words[pos + 2]] = false;
                        demoted++;
                        break;
                    }
                }
            }
            pos += wc;
        }
        return demoted;
    }

    private static boolean isSensitiveHalfOp(int op, int[] words, int pos, int wc, int glslExtId) {
        if (op == OP_DOT || op == OP_SELECT) {
            return true;
        }
        if (op == OP_EXT_INST && wc >= 5 && glslExtId > 0 && words[pos + 3] == glslExtId) {
            int ext = words[pos + 4];
            return ext == GLSL_FSIGN || ext == GLSL_SIN || ext == GLSL_COS
                    || ext == GLSL_SQRT || ext == GLSL_STEP || ext == GLSL_SMOOTH_STEP;
        }
        return false;
    }

    private static boolean isSafeArithmetic(int op, int[] words, int pos, int wc, int glslExtId) {
        return switch (op) {
            case OP_FNEGATE, OP_FADD, OP_FSUB, OP_FMUL, OP_FREM, OP_FMOD, OP_VECTOR_TIMES_SCALAR, OP_DOT -> true;
            case OP_SELECT -> wc == 6;
            case OP_EXT_INST -> wc >= 5 && glslExtId > 0 && words[pos + 3] == glslExtId && switch (words[pos + 4]) {
                case GLSL_FABS, GLSL_FSIGN, GLSL_FMIN, GLSL_FMAX, GLSL_FCLAMP, GLSL_FMIX, GLSL_FMA,
                        GLSL_SIN, GLSL_COS, GLSL_SQRT, GLSL_STEP, GLSL_SMOOTH_STEP -> true;
                default -> false;
            };
            default -> false;
        };
    }

    private static boolean isPrecisionSinkOp(int op, int[] words, int pos, int wc, int glslExtId) {
        if ((op >= OP_IMAGE_SAMPLE_IMPLICIT_LOD && op <= OP_IMAGE_READ)
                || (op >= OP_DPDX && op <= OP_FWIDTH_COARSE)
                || (op >= OP_MATRIX_TIMES_SCALAR && op <= OP_OUTER_PRODUCT)
                || op == OP_FDIV || op == OP_BITCAST) {
            return true;
        }
        if (op == OP_EXT_INST && wc >= 5 && glslExtId > 0 && words[pos + 3] == glslExtId) {
            int ext = words[pos + 4];
            return ext == GLSL_ROUND || ext == GLSL_ROUND_EVEN || ext == GLSL_TRUNC
                    || ext == GLSL_FLOOR || ext == GLSL_CEIL
                    || ext == GLSL_FRACT || ext == GLSL_INVERSE_SQRT
                    || (ext >= GLSL_LENGTH && ext <= GLSL_REFRACT);
        }
        return false;
    }

    private static boolean hasTypedResult(int op) {
        return op == OP_UNDEF || op == OP_EXT_INST || (op >= 41 && op <= 52)
                || op == OP_FUNCTION || op == OP_FUNCTION_PARAMETER || op == 57
                || op == OP_VARIABLE || op == 60 || op == OP_LOAD
                || (op >= OP_ACCESS_CHAIN && op <= OP_PTR_ACCESS_CHAIN) || op == 68
                || (op >= OP_VECTOR_SHUFFLE && op <= OP_COPY_OBJECT)
                || (op >= OP_IMAGE_SAMPLE_IMPLICIT_LOD && op <= OP_IMAGE_READ)
                || (op >= 100 && op <= 107) || (op >= 109 && op <= 200)
                || (op >= OP_DPDX && op <= OP_FWIDTH_COARSE) || op == OP_PHI;
    }

    private static boolean isAnnotationOp(int op) {
        return op == OP_DECORATE || op == OP_MEMBER_DECORATE || op == 73 || op == 74
                || op == OP_GROUP_MEMBER_DECORATE || op == OP_DECORATE_ID
                || op == OP_DECORATE_STRING || op == OP_MEMBER_DECORATE_STRING;
    }

    private static boolean isTypeConstVarOrFunc(int op) {
        return (op >= OP_TYPE_VOID && op <= OP_TYPE_FORWARD_POINTER)
                || (op >= OP_CONSTANT_TRUE && op <= OP_SPEC_CONSTANT_OP)
                || op == OP_FUNCTION || op == OP_VARIABLE || op == OP_UNDEF;
    }

    private static boolean isGlslStd450(int[] words, int off, int len) {
        return len >= 4 && words[off] == 0x4C534C47 && words[off + 1] == 0x6474732E
                && words[off + 2] == 0x3035342E && (words[off + 3] & 0xFF) == 0;
    }

    private static boolean validId(int id, int bound) {
        return id > 0 && id < bound;
    }

    private static boolean markTaint(int id, boolean[] tainted, int bound) {
        if (!validId(id, bound) || tainted[id]) return false;
        tainted[id] = true;
        return true;
    }

    private static void writeWords(int[] words, int startWord, int count, byte[] out, int byteOff) {
        for (int i = 0; i < count; i++) {
            byteOff = putWord(out, byteOff, words[startWord + i]);
        }
    }

    private static int putWord(byte[] out, int off, int w) {
        out[off] = (byte) w;
        out[off + 1] = (byte) (w >>> 8);
        out[off + 2] = (byte) (w >>> 16);
        out[off + 3] = (byte) (w >>> 24);
        return off + 4;
    }

    private static final class WordBuf {
        private int[] data;
        private int size;

        WordBuf(int initialCap) {
            this.data = new int[Math.max(initialCap, 64)];
        }

        void add(int a) {
            ensure(1);
            data[size++] = a;
        }

        void add(int a, int b) {
            ensure(2);
            data[size++] = a;
            data[size++] = b;
        }

        void add(int a, int b, int c) {
            ensure(3);
            data[size++] = a;
            data[size++] = b;
            data[size++] = c;
        }

        void add(int a, int b, int c, int d) {
            ensure(4);
            data[size++] = a;
            data[size++] = b;
            data[size++] = c;
            data[size++] = d;
        }

        void appendSlice(int[] src, int off, int len) {
            if (len <= 0) return;
            ensure(len);
            System.arraycopy(src, off, data, size, len);
            size += len;
        }

        void setBound(int bound) {
            data[3] = bound;
        }

        byte[] toLittleEndianBytes() {
            byte[] out = new byte[size << 2];
            writeWords(data, 0, size, out, 0);
            return out;
        }

        private void ensure(int extra) {
            if (size + extra > data.length) {
                int next = Math.max(data.length << 1, size + extra);
                int[] copy = new int[next];
                System.arraycopy(data, 0, copy, 0, size);
                data = copy;
            }
        }
    }
}
