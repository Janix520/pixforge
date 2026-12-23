package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * 空间滤波：均值/高斯/中值/最值/众数、通用卷积、锐化、浮雕。
 */
final class Filters {

    private Filters() {
    }

    static int channel(int p, int shift) {
        return (p >>> shift) & 0xFF;
    }

    /** 均值模糊（可分离滑动窗口，O(n)）。 */
    static BufferedImage boxBlur(BufferedImage img, int radius) {
        Pixels src = Pixels.of(img);
        if (radius < 1) {
            return src.toImage();
        }
        radius = Math.min(radius, Math.max(src.width, src.height));
        BufferedImage accelerated = Accel.boxBlur(img, radius);
        if (accelerated != null) {
            return accelerated;
        }
        final int r = radius;
        if (src.hasAlpha()) {
            return alphaFilter(src, (plane, pw, ph, channel) -> boxPlane(plane, pw, ph, r));
        }
        int w = src.width, h = src.height, n = src.argb.length;
        int[] out = src.argb.clone();
        int[] tmp = new int[n];
        int win = 2 * r + 1;
        for (int c = 0; c < 3; c++) {
            int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
            int r2 = r;
            int[] t = tmp;
            src.forRows(y -> {
                int row = y * w;
                int sum = 0;
                for (int dx = -r2; dx <= r2; dx++) {
                    sum += channel(src.argb[row + src.clampX(dx)], shift);
                }
                for (int x = 0; x < w; x++) {
                    t[row + x] = (sum + win / 2) / win;
                    sum -= channel(src.argb[row + src.clampX(x - r2)], shift);
                    sum += channel(src.argb[row + src.clampX(x + r2 + 1)], shift);
                }
            });
            java.util.function.IntConsumer column = x -> {
                int sum = 0;
                for (int dy = -r; dy <= r; dy++) {
                    sum += tmp[src.clampY(dy) * w + x];
                }
                for (int y = 0; y < h; y++) {
                    int v = (sum + win / 2) / win;
                    int i = y * w + x;
                    out[i] = (out[i] & ~(0xFF << shift)) | (v << shift);
                    sum -= tmp[src.clampY(y - r) * w + x];
                    sum += tmp[src.clampY(y + r + 1) * w + x];
                }
            };
            if ((long) w * h < 1 << 16) {
                for (int x = 0; x < w; x++) {
                    column.accept(x);
                }
            } else {
                IntStream.range(0, w).parallel().forEach(column);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    /** 高斯模糊（可分离卷积）。sigma <= 0 时取 0.1。 */
    static BufferedImage gaussianBlur(BufferedImage img, double sigma) {
        if (!Double.isFinite(sigma) || sigma <= 0) {
            sigma = 0.1;
        }
        Pixels src = Pixels.of(img);
        double cap = Math.max(1, Math.max(src.width, src.height) / 3.0);
        sigma = Math.min(sigma, cap);
        BufferedImage accelerated = Accel.gaussianBlur(img, sigma);
        if (accelerated != null) {
            return accelerated;
        }
        int radius = Math.max(1, (int) Math.ceil(3 * sigma));
        float[] kernel = Gaussian.kernel(sigma, radius);
        if (src.hasAlpha()) {
            float[] k = kernel;
            int r = radius;
            return alphaFilter(src, (plane, pw, ph, channel) -> gaussianPlane(plane, pw, ph, k, r));
        }
        int w = src.width, h = src.height, n = src.argb.length;
        int[] out = src.argb.clone();
        float[] tmp = new float[n];
        for (int c = 0; c < 3; c++) {
            int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
            int r = radius;
            float[] k = kernel;
            src.forRows(y -> {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    float sum = 0;
                    for (int i = 0; i < k.length; i++) {
                        sum += k[i] * channel(src.argb[row + src.clampX(x + i - r)], shift);
                    }
                    tmp[row + x] = sum;
                }
            });
            java.util.function.IntConsumer column = x -> {
                for (int y = 0; y < h; y++) {
                    float sum = 0;
                    for (int i = 0; i < kernel.length; i++) {
                        sum += kernel[i] * tmp[src.clampY(y + i - radius) * w + x];
                    }
                    int i = y * w + x;
                    out[i] = (out[i] & ~(0xFF << shift)) | (Pixels.clamp(sum) << shift);
                }
            };
            if ((long) w * h < 1 << 16) {
                for (int x = 0; x < w; x++) {
                    column.accept(x);
                }
            } else {
                IntStream.range(0, w).parallel().forEach(column);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    /** 中值滤波：滑动直方图维护中值，O(n·窗口边长)。 */
    static BufferedImage medianBlur(BufferedImage img, int radius) {
        Pixels src = Pixels.of(img);
        if (radius < 1) {
            return src.toImage();
        }
        if (radius > 16) {
            throw new IllegalArgumentException("median radius max 16");
        }
        final int fr = radius;
        if (src.hasAlpha()) {
            return alphaFilter(src, (plane, pw, ph, channel) -> rankPlane(plane, pw, ph, fr, false, true));
        }
        int w = src.width, h = src.height;
        int[] out = src.argb.clone();
        int win = 2 * fr + 1;
        int half = win * win / 2;
        for (int c = 0; c < 3; c++) {
            int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
            int r = radius;
            src.forRows(y -> {
                int[] hist = new int[256];
                for (int dy = -r; dy <= r; dy++) {
                    int row = src.clampY(y + dy) * w;
                    for (int dx = -r; dx <= r; dx++) {
                        hist[channel(src.argb[row + src.clampX(dx)], shift)]++;
                    }
                }
                int below = 0;
                int med = 0;
                int cnt = hist[0];
                while (below + cnt <= half) {
                    below += cnt;
                    med++;
                    cnt = hist[med];
                }
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    out[i] = (out[i] & ~(0xFF << shift)) | (med << shift);

                    int xRemove = src.clampX(x - r);
                    int xAdd = src.clampX(x + r + 1);
                    for (int dy = -r; dy <= r; dy++) {
                        int row = src.clampY(y + dy) * w;
                        int vr = channel(src.argb[row + xRemove], shift);
                        hist[vr]--;
                        if (vr < med) below--;
                        else if (vr == med) cnt--;
                        int va = channel(src.argb[row + xAdd], shift);
                        hist[va]++;
                        if (va < med) below++;
                        else if (va == med) cnt++;
                    }
                    while (below > half) {
                        med--;
                        cnt = hist[med];
                        below -= cnt;
                    }
                    while (below + cnt <= half) {
                        below += cnt;
                        med++;
                        cnt = hist[med];
                    }
                }
            });
        }
        return Pixels.of(w, h, out).toImage();
    }

    /** 灰度最小滤波（暗细节生长），等价于灰度腐蚀。 */
    static BufferedImage minBlur(BufferedImage img, int radius) {
        return rankFilter(img, radius, true);
    }

    /** 灰度最大滤波（亮细节生长），等价于灰度膨胀。 */
    static BufferedImage maxBlur(BufferedImage img, int radius) {
        return rankFilter(img, radius, false);
    }

    private static BufferedImage rankFilter(BufferedImage img, int radius, boolean min) {
        Pixels src = Pixels.of(img);
        if (radius < 1) {
            return src.toImage();
        }
        int w = src.width, h = src.height;
        if (src.hasAlpha()) {
            float[][] planes = premultiply(src);
            for (int c = 0; c < 4; c++) {
                planes[c] = Morph.rectPlane(planes[c], w, h, radius, min);
            }
            return combine(planes, w, h);
        }
        int[] out = src.argb.clone();
        for (int c = 0; c < 3; c++) {
            int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
            int[] plane = new int[src.argb.length];
            for (int i = 0; i < plane.length; i++) {
                plane[i] = (src.argb[i] >>> shift) & 0xFF;
            }
            int[] filtered = Morph.rectPlane(plane, w, h, radius, min);
            int mask = 0xFF << shift;
            for (int i = 0; i < out.length; i++) {
                out[i] = (out[i] & ~mask) | (filtered[i] << shift);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    /** 众数滤波：取窗口中各通道出现次数最多的值。 */
    static BufferedImage modeBlur(BufferedImage img, int radius) {
        Pixels src = Pixels.of(img);
        if (radius < 1) {
            return src.toImage();
        }
        if (radius > 16) {
            throw new IllegalArgumentException("mode radius max 16");
        }
        if (src.hasAlpha()) {
            return alphaMode(src, radius);
        }
        int w = src.width, h = src.height;
        int[] out = src.argb.clone();
        int r = radius;
        src.forRows(y -> {
            for (int x = 0; x < w; x++) {
                int[][] hist = new int[3][256];
                for (int dy = -r; dy <= r; dy++) {
                    int row = src.clampY(y + dy) * w;
                    for (int dx = -r; dx <= r; dx++) {
                        int p = src.argb[row + src.clampX(x + dx)];
                        hist[0][Pixels.r(p)]++;
                        hist[1][Pixels.g(p)]++;
                        hist[2][Pixels.b(p)]++;
                    }
                }
                int i = y * w + x;
                out[i] = (src.argb[i] & 0xFF000000)
                        | (modeOf(hist[0]) << 16) | (modeOf(hist[1]) << 8) | modeOf(hist[2]);
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    private static int modeOf(int[] hist) {
        int best = 0, bestCount = -1;
        for (int v = 0; v < 256; v++) {
            if (hist[v] > bestCount) {
                bestCount = hist[v];
                best = v;
            }
        }
        return best;
    }

    /** 马赛克：按 blockSize×blockSize 分块，用块内平均色（含 Alpha）替换整块。 */
    static BufferedImage mosaic(BufferedImage img, int blockSize) {
        if (blockSize < 1) {
            throw new IllegalArgumentException("mosaic blockSize must be >= 1: " + blockSize);
        }
        Pixels src = Pixels.of(img);
        int w = src.width;
        int h = src.height;
        if (blockSize == 1) {
            return src.toImage();
        }
        int[] out = new int[src.argb.length];
        for (int by = 0; by < h; by += blockSize) {
            int y1 = (int) Math.min((long) by + blockSize, h);
            for (int bx = 0; bx < w; bx += blockSize) {
                int x1 = (int) Math.min((long) bx + blockSize, w);
                long sa = 0, sr = 0, sg = 0, sb = 0;
                int count = (x1 - bx) * (y1 - by);
                for (int y = by; y < y1; y++) {
                    int row = y * w;
                    for (int x = bx; x < x1; x++) {
                        int p = src.argb[row + x];
                        sa += p >>> 24;
                        sr += Pixels.r(p);
                        sg += Pixels.g(p);
                        sb += Pixels.b(p);
                    }
                }
                int half = count / 2;
                int c = (((int) ((sa + half) / count)) << 24)
                        | (((int) ((sr + half) / count)) << 16)
                        | (((int) ((sg + half) / count)) << 8)
                        | ((int) ((sb + half) / count));
                for (int y = by; y < y1; y++) {
                    int row = y * w;
                    for (int x = bx; x < x1; x++) {
                        out[row + x] = c;
                    }
                }
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    static BufferedImage convolve(BufferedImage img, float[] kernel, int size) {
        if (kernel == null) {
            throw new IllegalArgumentException("kernel is null");
        }
        double sum = 0;
        for (float v : kernel) {
            sum += v;
        }
        return convolve(img, kernel, size, sum == 0 ? 1 : sum, 0);
    }

    /** 通用卷积；边界按复制边缘处理。 */
    static BufferedImage convolve(BufferedImage img, float[] kernel, int size,
                                  double divisor, double bias) {
        if (kernel == null) {
            throw new IllegalArgumentException("kernel is null");
        }
        if (!Double.isFinite(divisor) || divisor == 0) {
            throw new IllegalArgumentException("divisor must be finite and non-zero");
        }
        if (!Double.isFinite(bias)) {
            throw new IllegalArgumentException("bias must be finite");
        }
        if (size < 1 || size % 2 == 0 || kernel.length != size * size) {
            throw new IllegalArgumentException("kernel must be size*size with odd size");
        }
        BufferedImage accelerated = Accel.convolve(img, kernel, size, divisor, bias);
        if (accelerated != null) {
            return accelerated;
        }
        Pixels src = Pixels.of(img);
        if (src.hasAlpha()) {
            float[] k = kernel;
            return alphaFilter(src, (plane, pw, ph, channel) ->
                    convolvePlane(plane, pw, ph, k, size, divisor, channel < 3 ? bias : 0));
        }
        int w = src.width, h = src.height;
        int[] out = new int[src.argb.length];
        int r = size / 2;
        float[] k = kernel;
        src.forRows(y -> {
            for (int x = 0; x < w; x++) {
                double sr = 0, sg = 0, sb = 0;
                int ki = 0;
                for (int ky = -r; ky <= r; ky++) {
                    int row = src.clampY(y + ky) * w;
                    for (int kx = -r; kx <= r; kx++) {
                        int p = src.argb[row + src.clampX(x + kx)];
                        float kv = k[ki++];
                        sr += kv * Pixels.r(p);
                        sg += kv * Pixels.g(p);
                        sb += kv * Pixels.b(p);
                    }
                }
                int i = y * w + x;
                out[i] = (src.argb[i] & 0xFF000000)
                        | (Pixels.clamp(sr / divisor + bias) << 16)
                        | (Pixels.clamp(sg / divisor + bias) << 8)
                        | Pixels.clamp(sb / divisor + bias);
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    /** 锐化：中心 1+4a，正交方向 -a。 */
    static BufferedImage sharpen(BufferedImage img, float amount) {
        float a = amount;
        float[] kernel = {
                0, -a, 0,
                -a, 1 + 4 * a, -a,
                0, -a, 0
        };
        return convolve(img, kernel, 3, 1, 0);
    }

    static BufferedImage emboss(BufferedImage img) {
        BufferedImage gray = PointOps.grayscale(img);
        float[] kernel = {
                -2, -1, 0,
                -1, 1, 1,
                0, 1, 2
        };
        return convolve(gray, kernel, 3, 1, 128);
    }

    /** USM 锐化：src + amount * (src - gaussian(src))。 */
    static BufferedImage unsharpMask(BufferedImage img, double sigma, double amount) {
        Pixels src = Pixels.of(img);
        if (src.hasAlpha()) {
            return alphaUnsharp(src, sigma, amount);
        }
        Pixels blurred = Pixels.of(gaussianBlur(img, sigma));
        int[] out = new int[src.argb.length];
        for (int i = 0; i < out.length; i++) {
            int p = src.argb[i], q = blurred.argb[i];
            out[i] = (p & 0xFF000000)
                    | (Pixels.clamp(Pixels.r(p) + amount * (Pixels.r(p) - Pixels.r(q))) << 16)
                    | (Pixels.clamp(Pixels.g(p) + amount * (Pixels.g(p) - Pixels.g(q))) << 8)
                    | Pixels.clamp(Pixels.b(p) + amount * (Pixels.b(p) - Pixels.b(q)));
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    /**
     * 双边滤波：空间距离 + 颜色距离联合加权，保边去噪。
     * 透明图在预乘 Alpha 四平面上联合加权，避免透明边缘串色。
     */
    static BufferedImage bilateral(BufferedImage img, int radius,
                                   double sigmaSpace, double sigmaRange) {
        if (radius < 0) {
            throw new IllegalArgumentException("radius must be >= 0");
        }
        if (!Double.isFinite(sigmaSpace) || sigmaSpace <= 0
                || !Double.isFinite(sigmaRange) || sigmaRange <= 0) {
            throw new IllegalArgumentException("sigmaSpace/sigmaRange must be finite and > 0");
        }
        Pixels s = Pixels.of(img);
        if (radius == 0) {
            return s.toImage();
        }
        if (radius > 16) {
            throw new IllegalArgumentException("bilateral radius max 16");
        }
        final int r = radius;
        int w = s.width, h = s.height, n = s.argb.length;
        int win = 2 * r + 1;
        double[] spatial = new double[win * win];
        double invSpace = 1.0 / (2 * sigmaSpace * sigmaSpace);
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                spatial[(dy + r) * win + dx + r] =
                        Math.exp(-(dx * dx + dy * dy) * invSpace);
            }
        }
        float[] pr = new float[n], pg = new float[n], pb = new float[n], pa = new float[n];
        for (int i = 0; i < n; i++) {
            int p = s.argb[i];
            int a = p >>> 24;
            float f = a / 255f;
            pr[i] = Pixels.r(p) * f;
            pg[i] = Pixels.g(p) * f;
            pb[i] = Pixels.b(p) * f;
            pa[i] = a;
        }
        double invRange = 1.0 / (2 * sigmaRange * sigmaRange);
        // 颜色距离平方落在 [0, 4*255^2]；用查找表代替逐邻域 exp，显著降低大图开销。
        final int rangeSteps = 4096;
        double[] rangeLut = new double[rangeSteps + 1];
        for (int i = 0; i <= rangeSteps; i++) {
            rangeLut[i] = Math.exp(-(i * (4.0 * 255 * 255) / rangeSteps) * invRange);
        }
        int[] out = new int[n];
        s.forRows(y -> {
            for (int x = 0; x < w; x++) {
                int center = y * w + x;
                double cr = pr[center], cg = pg[center], cb = pb[center], ca = pa[center];
                double sr = 0, sg = 0, sb = 0, sa = 0, sw = 0;
                for (int dy = -r; dy <= r; dy++) {
                    int sy = s.clampY(y + dy);
                    int row = sy * w;
                    int srow = (dy + r) * win + r;
                    for (int dx = -r; dx <= r; dx++) {
                        int j = row + s.clampX(x + dx);
                        double dr = pr[j] - cr, dg = pg[j] - cg;
                        double db = pb[j] - cb, da = pa[j] - ca;
                        double range2 = dr * dr + dg * dg + db * db + da * da;
                        int idx = (int) (range2 * rangeSteps / (4.0 * 255 * 255));
                        double rangeWeight = rangeLut[Math.min(rangeSteps, idx)];
                        double wgt = spatial[srow + dx] * rangeWeight;
                        sr += pr[j] * wgt;
                        sg += pg[j] * wgt;
                        sb += pb[j] * wgt;
                        sa += pa[j] * wgt;
                        sw += wgt;
                    }
                }
                if (sw <= 1e-12) {
                    out[center] = s.argb[center];
                } else {
                    double a = sa / sw;
                    int ai = Pixels.clamp(a);
                    if (ai == 0) {
                        out[center] = 0;
                    } else {
                        out[center] = (ai << 24)
                                | (Pixels.clamp(sr / sw * 255.0 / a) << 16)
                                | (Pixels.clamp(sg / sw * 255.0 / a) << 8)
                                | Pixels.clamp(sb / sw * 255.0 / a);
                    }
                }
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    // ----------------------------------------------------------------- alpha
    // 透明图的空间滤波走预乘 Alpha 管线：先预乘，再对 R'/G'/B'/A 四个平面做同样的
    // 线性/秩滤波，最后反预乘，避免透明像素的 RGB 污染边缘。

    @FunctionalInterface
    private interface PlaneOp {
        float[] apply(float[] plane, int w, int h, int channel);
    }

    private static BufferedImage alphaFilter(Pixels s, PlaneOp op) {
        int w = s.width, h = s.height;
        float[][] planes = premultiply(s);
        for (int c = 0; c < 4; c++) {
            planes[c] = op.apply(planes[c], w, h, c);
        }
        return combine(planes, w, h);
    }

    static float[][] premultiply(Pixels s) {
        int n = s.argb.length;
        float[][] planes = new float[4][n];
        for (int i = 0; i < n; i++) {
            int p = s.argb[i];
            int a = p >>> 24;
            float factor = a / 255f;
            planes[0][i] = Pixels.r(p) * factor;
            planes[1][i] = Pixels.g(p) * factor;
            planes[2][i] = Pixels.b(p) * factor;
            planes[3][i] = a;
        }
        return planes;
    }

    static BufferedImage combine(float[][] planes, int w, int h) {
        float[] r = planes[0], g = planes[1], b = planes[2], a = planes[3];
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            int alpha = Pixels.clamp(a[i]);
            if (alpha == 0) {
                out[i] = 0;
            } else {
                int rr = Pixels.clamp(r[i] * 255.0 / alpha);
                int gg = Pixels.clamp(g[i] * 255.0 / alpha);
                int bb = Pixels.clamp(b[i] * 255.0 / alpha);
                out[i] = (alpha << 24) | (rr << 16) | (gg << 8) | bb;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static float[] boxPlane(float[] p, int w, int h, int radius) {
        float[] tmp = new float[p.length];
        float[] out = new float[p.length];
        int win = 2 * radius + 1;
        IntStream.range(0, h).parallel().forEach(y -> {
            int row = y * w;
            float sum = 0;
            for (int dx = -radius; dx <= radius; dx++) {
                sum += p[row + clampIndex(dx, w)];
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = sum / win;
                sum -= p[row + clampIndex(x - radius, w)];
                sum += p[row + clampIndex(x + radius + 1, w)];
            }
        });
        IntStream.range(0, w).parallel().forEach(x -> {
            float sum = 0;
            for (int dy = -radius; dy <= radius; dy++) {
                sum += tmp[clampIndex(dy, h) * w + x];
            }
            for (int y = 0; y < h; y++) {
                out[y * w + x] = sum / win;
                sum -= tmp[clampIndex(y - radius, h) * w + x];
                sum += tmp[clampIndex(y + radius + 1, h) * w + x];
            }
        });
        return out;
    }

    private static float[] gaussianPlane(float[] p, int w, int h, float[] kernel, int radius) {
        float[] tmp = new float[p.length];
        float[] out = new float[p.length];
        IntStream.range(0, h).parallel().forEach(y -> {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                float sum = 0;
                for (int i = 0; i < kernel.length; i++) {
                    sum += kernel[i] * p[row + clampIndex(x + i - radius, w)];
                }
                tmp[row + x] = sum;
            }
        });
        IntStream.range(0, w).parallel().forEach(x -> {
            for (int y = 0; y < h; y++) {
                float sum = 0;
                for (int i = 0; i < kernel.length; i++) {
                    sum += kernel[i] * tmp[clampIndex(y + i - radius, h) * w + x];
                }
                out[y * w + x] = sum;
            }
        });
        return out;
    }

    private static float[] convolvePlane(float[] p, int w, int h, float[] kernel, int size,
                                         double divisor, double bias) {
        float[] out = new float[p.length];
        int r = size / 2;
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                double sum = 0;
                int ki = 0;
                for (int ky = -r; ky <= r; ky++) {
                    int row = clampIndex(y + ky, h) * w;
                    for (int kx = -r; kx <= r; kx++) {
                        sum += kernel[ki++] * p[row + clampIndex(x + kx, w)];
                    }
                }
                out[y * w + x] = (float) (sum / divisor + bias);
            }
        });
        return out;
    }

    private static float[] rankPlane(float[] p, int w, int h, int radius,
                                     boolean min, boolean median) {
        float[] out = new float[p.length];
        int win = 2 * radius + 1;
        IntStream.range(0, h).parallel().forEach(y -> {
            float[] vals = new float[win * win];
            for (int x = 0; x < w; x++) {
                int k = 0;
                float best = min ? Float.MAX_VALUE : -Float.MAX_VALUE;
                for (int dy = -radius; dy <= radius; dy++) {
                    int row = clampIndex(y + dy, h) * w;
                    for (int dx = -radius; dx <= radius; dx++) {
                        float v = p[row + clampIndex(x + dx, w)];
                        if (median) {
                            vals[k++] = v;
                        } else {
                            best = min ? Math.min(best, v) : Math.max(best, v);
                        }
                    }
                }
                if (median) {
                    Arrays.sort(vals, 0, k);
                    out[y * w + x] = vals[k / 2];
                } else {
                    out[y * w + x] = best;
                }
            }
        });
        return out;
    }

    private static BufferedImage alphaMode(Pixels s, int radius) {
        int w = s.width, h = s.height, n = s.argb.length;
        int[] pre = new int[n];
        for (int i = 0; i < n; i++) {
            pre[i] = Pixels.premultiply(s.argb[i]);
        }
        int[] out = new int[n];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                int[][] hist = new int[4][256];
                for (int dy = -radius; dy <= radius; dy++) {
                    int row = clampIndex(y + dy, h) * w;
                    for (int dx = -radius; dx <= radius; dx++) {
                        int p = pre[row + clampIndex(x + dx, w)];
                        hist[0][Pixels.r(p)]++;
                        hist[1][Pixels.g(p)]++;
                        hist[2][Pixels.b(p)]++;
                        hist[3][p >>> 24]++;
                    }
                }
                int a = modeOf(hist[3]);
                int i = y * w + x;
                out[i] = a == 0 ? 0 : Pixels.unpremultiply((a << 24) | (modeOf(hist[0]) << 16)
                        | (modeOf(hist[1]) << 8) | modeOf(hist[2]));
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage alphaUnsharp(Pixels s, double sigma, double amount) {
        if (!Double.isFinite(sigma) || sigma <= 0) {
            sigma = 0.1;
        }
        int radius = Math.max(1, (int) Math.ceil(3 * sigma));
        float[] kernel = Gaussian.kernel(sigma, radius);
        int w = s.width, h = s.height, n = s.argb.length;
        float[][] planes = premultiply(s);
        for (int c = 0; c < 3; c++) {
            float[] blurred = gaussianPlane(planes[c], w, h, kernel, radius);
            float[] plane = planes[c];
            for (int i = 0; i < n; i++) {
                plane[i] = (float) (plane[i] + amount * (plane[i] - blurred[i]));
            }
        }
        return combine(planes, w, h);
    }

    /** 高斯核生成，供空间滤波与 Canny 复用。 */
    static final class Gaussian {
        private Gaussian() {
        }

        static float[] kernel(double sigma, int radius) {
            float[] kernel = new float[2 * radius + 1];
            double sum = 0;
            for (int i = -radius; i <= radius; i++) {
                double v = Math.exp(-(i * (double) i) / (2 * sigma * sigma));
                kernel[i + radius] = (float) v;
                sum += v;
            }
            for (int i = 0; i < kernel.length; i++) {
                kernel[i] /= (float) sum;
            }
            return kernel;
        }
    }

    /** 供 Canny 使用的 float 平面高斯模糊。 */
    static float[] blurPlane(float[] src, int w, int h, double sigma) {
        int radius = Math.max(1, (int) Math.ceil(3 * sigma));
        float[] kernel = Gaussian.kernel(sigma, radius);
        float[] tmp = new float[src.length];
        IntStream.range(0, h).parallel().forEach(y -> {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                float sum = 0;
                for (int i = 0; i < kernel.length; i++) {
                    int sx = x + i - radius;
                    sx = sx < 0 ? 0 : (sx >= w ? w - 1 : sx);
                    sum += kernel[i] * src[row + sx];
                }
                tmp[row + x] = sum;
            }
        });
        float[] out = new float[src.length];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                float sum = 0;
                for (int i = 0; i < kernel.length; i++) {
                    int sy = y + i - radius;
                    sy = sy < 0 ? 0 : (sy >= h ? h - 1 : sy);
                    sum += kernel[i] * tmp[sy * w + x];
                }
                out[y * w + x] = sum;
            }
        });
        return out;
    }

    static int clampIndex(int v, int max) {
        return v < 0 ? 0 : (v >= max ? max - 1 : v);
    }
}
