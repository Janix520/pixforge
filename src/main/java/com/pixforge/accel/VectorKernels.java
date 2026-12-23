package com.pixforge.accel;

import jdk.incubator.vector.IntVector;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

/**
 * JDK Vector API 加速的逐像素内核。
 * <p>
 * 该类只在运行时带上 {@code --add-modules jdk.incubator.vector} 时才会被
 * {@code Accel} 反射加载；否则整个库自动回退到标量实现，不要求任何启动参数。
 */
public final class VectorKernels {

    private static final VectorSpecies<Integer> SPEC = IntVector.SPECIES_PREFERRED;

    private VectorKernels() {
    }

    /** Rec.601 灰度化，保留 alpha。 */
    public static int[] grayscale(int[] src) {
        int[] dst = new int[src.length];
        int i = 0;
        int upper = SPEC.loopBound(src.length);
        IntVector mask = IntVector.broadcast(SPEC, 0xFF);
        for (; i < upper; i += SPEC.length()) {
            IntVector v = IntVector.fromArray(SPEC, src, i);
            IntVector r = v.lanewise(VectorOperators.LSHR, 16).and(mask);
            IntVector g = v.lanewise(VectorOperators.LSHR, 8).and(mask);
            IntVector b = v.and(mask);
            IntVector a = v.lanewise(VectorOperators.LSHR, 24);
            IntVector y = r.mul(77).add(g.mul(150)).add(b.mul(29)).lanewise(VectorOperators.LSHR, 8);
            IntVector out = a.lanewise(VectorOperators.LSHL, 24)
                    .or(y.lanewise(VectorOperators.LSHL, 16))
                    .or(y.lanewise(VectorOperators.LSHL, 8))
                    .or(y);
            out.intoArray(dst, i);
        }
        for (; i < src.length; i++) {
            int p = src[i];
            int y = ((p >>> 16 & 0xFF) * 77 + (p >>> 8 & 0xFF) * 150 + (p & 0xFF) * 29) >>> 8;
            dst[i] = (p & 0xFF000000) | (y << 16) | (y << 8) | y;
        }
        return dst;
    }

    /** 反色，保留 alpha。 */
    public static int[] invert(int[] src) {
        int[] dst = new int[src.length];
        int i = 0;
        int upper = SPEC.loopBound(src.length);
        IntVector rgbMask = IntVector.broadcast(SPEC, 0x00FFFFFF);
        IntVector alphaMask = IntVector.broadcast(SPEC, 0xFF000000);
        for (; i < upper; i += SPEC.length()) {
            IntVector v = IntVector.fromArray(SPEC, src, i);
            IntVector inv = rgbMask.sub(v.and(rgbMask));
            v.and(alphaMask).or(inv).intoArray(dst, i);
        }
        for (; i < src.length; i++) {
            int p = src[i];
            dst[i] = (p & 0xFF000000) | (~p & 0x00FFFFFF);
        }
        return dst;
    }

    /** 经典 Sepia 矩阵（与标量实现使用同一组整数系数，保证结果一致）。 */
    public static int[] sepia(int[] src) {
        int[] dst = new int[src.length];
        int i = 0;
        int upper = SPEC.loopBound(src.length);
        IntVector mask = IntVector.broadcast(SPEC, 0xFF);
        IntVector max = IntVector.broadcast(SPEC, 255);
        IntVector r1 = IntVector.broadcast(SPEC, 100);
        IntVector r2 = IntVector.broadcast(SPEC, 196);
        IntVector r3 = IntVector.broadcast(SPEC, 48);
        IntVector g1 = IntVector.broadcast(SPEC, 89);
        IntVector g2 = IntVector.broadcast(SPEC, 175);
        IntVector g3 = IntVector.broadcast(SPEC, 43);
        IntVector b1 = IntVector.broadcast(SPEC, 69);
        IntVector b2 = IntVector.broadcast(SPEC, 136);
        IntVector b3 = IntVector.broadcast(SPEC, 33);
        for (; i < upper; i += SPEC.length()) {
            IntVector v = IntVector.fromArray(SPEC, src, i);
            IntVector r = v.lanewise(VectorOperators.LSHR, 16).and(mask);
            IntVector g = v.lanewise(VectorOperators.LSHR, 8).and(mask);
            IntVector b = v.and(mask);
            IntVector a = v.lanewise(VectorOperators.LSHR, 24);
            IntVector rr = r.mul(r1).add(g.mul(r2)).add(b.mul(r3))
                    .lanewise(VectorOperators.LSHR, 8).min(max);
            IntVector gg = r.mul(g1).add(g.mul(g2)).add(b.mul(g3))
                    .lanewise(VectorOperators.LSHR, 8).min(max);
            IntVector bb = r.mul(b1).add(g.mul(b2)).add(b.mul(b3))
                    .lanewise(VectorOperators.LSHR, 8).min(max);
            IntVector out = a.lanewise(VectorOperators.LSHL, 24)
                    .or(rr.lanewise(VectorOperators.LSHL, 16))
                    .or(gg.lanewise(VectorOperators.LSHL, 8))
                    .or(bb);
            out.intoArray(dst, i);
        }
        for (; i < src.length; i++) {
            int p = src[i];
            int r = p >>> 16 & 0xFF, g = p >>> 8 & 0xFF, b = p & 0xFF;
            int rr = Math.min(255, (100 * r + 196 * g + 48 * b) >> 8);
            int gg = Math.min(255, (89 * r + 175 * g + 43 * b) >> 8);
            int bb = Math.min(255, (69 * r + 136 * g + 33 * b) >> 8);
            dst[i] = (p & 0xFF000000) | (rr << 16) | (gg << 8) | bb;
        }
        return dst;
    }
}
