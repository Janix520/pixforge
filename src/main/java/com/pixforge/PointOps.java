package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 像素级（点运算）算法：灰度、色彩、亮度、对比度、Gamma、直方图、
 * 算术与位运算。全部返回新图，不修改输入。
 */
final class PointOps {

    private PointOps() {
    }

    static BufferedImage grayscale(BufferedImage img) {
        Pixels src = Pixels.of(img);
        int[] out = Accel.grayscale(src.argb);
        if (out == null) {
            out = new int[src.argb.length];
            for (int i = 0; i < out.length; i++) {
                int p = src.argb[i];
                int y = Pixels.gray(Pixels.r(p), Pixels.g(p), Pixels.b(p));
                out[i] = (p & 0xFF000000) | (y << 16) | (y << 8) | y;
            }
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    /** 自定义权重灰度：y = R*wr + G*wg + B*wb，结果裁剪到 0..255，Alpha 不变。 */
    static BufferedImage grayscale(BufferedImage img, double wr, double wg, double wb) {
        if (!Double.isFinite(wr) || !Double.isFinite(wg) || !Double.isFinite(wb)) {
            throw new IllegalArgumentException("gray weights must be finite");
        }
        Pixels src = Pixels.of(img);
        int[] out = new int[src.argb.length];
        for (int i = 0; i < out.length; i++) {
            int p = src.argb[i];
            double v = Pixels.r(p) * wr + Pixels.g(p) * wg + Pixels.b(p) * wb;
            int y = Pixels.clamp(v);
            out[i] = (p & 0xFF000000) | (y << 16) | (y << 8) | y;
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    /** 设置整体透明度（裁剪到 0..255），保留 RGB。 */
    static BufferedImage alpha(BufferedImage img, int value) {
        int a = Pixels.clamp(value);
        Pixels src = Pixels.of(img);
        int[] out = new int[src.argb.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = (src.argb[i] & 0x00FFFFFF) | (a << 24);
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    /** R/G/B 三通道分别加偏移并裁剪到 0..255，Alpha 不变。 */
    static BufferedImage adjustChannels(BufferedImage img, int dr, int dg, int db) {
        Pixels src = Pixels.of(img);
        int[] out = new int[src.argb.length];
        for (int i = 0; i < out.length; i++) {
            int p = src.argb[i];
            out[i] = (p & 0xFF000000)
                    | (addClamp(Pixels.r(p), dr) << 16)
                    | (addClamp(Pixels.g(p), dg) << 8)
                    | addClamp(Pixels.b(p), db);
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    private static int addClamp(int v, int delta) {
        long x = (long) v + delta;
        return x < 0 ? 0 : (x > 255 ? 255 : (int) x);
    }

    /**
     * HSV 调整：dh 为色相偏移（度，循环取模），ds/dv 为饱和度、明度偏移（百分点，100 表示 +1.0）。
     * 结果裁剪到合法范围，Alpha 不变。
     */
    static BufferedImage adjustHsv(BufferedImage img, double dh, double ds, double dv) {
        if (!Double.isFinite(dh) || !Double.isFinite(ds) || !Double.isFinite(dv)) {
            throw new IllegalArgumentException("hsv adjust must be finite");
        }
        Pixels src = Pixels.of(img);
        int[] out = new int[src.argb.length];
        for (int i = 0; i < out.length; i++) {
            int p = src.argb[i];
            int r = Pixels.r(p);
            int g = Pixels.g(p);
            int b = Pixels.b(p);
            int max = Math.max(r, Math.max(g, b));
            int min = Math.min(r, Math.min(g, b));
            int delta = max - min;
            double h = 0;
            if (delta != 0) {
                if (max == r) {
                    h = ((g - b) / (double) delta) / 6;
                } else if (max == g) {
                    h = (2 + (b - r) / (double) delta) / 6;
                } else {
                    h = (4 + (r - g) / (double) delta) / 6;
                }
                if (h < 0) {
                    h += 1;
                }
            }
            double s = max == 0 ? 0 : delta / (double) max;
            double v = max / 255.0;
            h = (h * 360.0 + dh) % 360.0;
            if (h < 0) {
                h += 360.0;
            }
            s = clamp01(s + ds / 100.0);
            v = clamp01(v + dv / 100.0);
            int rgb = hsvToRgb(h / 360.0, s, v);
            out[i] = (p & 0xFF000000) | rgb;
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    private static double clamp01(double v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    private static int hsvToRgb(double h, double s, double v) {
        double hh = (h - Math.floor(h)) * 6.0;
        int sector = (int) hh;
        double f = hh - sector;
        double p = v * (1 - s);
        double q = v * (1 - s * f);
        double t = v * (1 - s * (1 - f));
        double r;
        double g;
        double b;
        switch (sector) {
            case 0:
                r = v;
                g = t;
                b = p;
                break;
            case 1:
                r = q;
                g = v;
                b = p;
                break;
            case 2:
                r = p;
                g = v;
                b = t;
                break;
            case 3:
                r = p;
                g = q;
                b = v;
                break;
            case 4:
                r = t;
                g = p;
                b = v;
                break;
            default:
                r = v;
                g = p;
                b = q;
                break;
        }
        return (Pixels.clamp(r * 255.0) << 16)
                | (Pixels.clamp(g * 255.0) << 8)
                | Pixels.clamp(b * 255.0);
    }

    /** 加盐噪声：随机替换 count 个像素为指定 ARGB 颜色（可重复命中同一像素）。 */
    static BufferedImage salt(BufferedImage img, int count, int rgb) {
        return saltWith(img, count, rgb, ThreadLocalRandom.current());
    }

    /** 加盐噪声（指定随机种子，便于复现）。 */
    static BufferedImage salt(BufferedImage img, int count, int rgb, long seed) {
        return saltWith(img, count, rgb, new Random(seed));
    }

    private static BufferedImage saltWith(BufferedImage img, int count, int rgb, Random rnd) {
        if (count < 0) {
            throw new IllegalArgumentException("salt count must be >= 0: " + count);
        }
        Pixels src = Pixels.of(img);
        int[] out = src.argb.clone();
        for (int i = 0; i < count; i++) {
            out[rnd.nextInt(out.length)] = rgb;
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    static BufferedImage invert(BufferedImage img) {
        Pixels src = Pixels.of(img);
        int[] out = Accel.invert(src.argb);
        if (out == null) {
            out = new int[src.argb.length];
            for (int i = 0; i < out.length; i++) {
                int p = src.argb[i];
                out[i] = (p & 0xFF000000) | (~p & 0x00FFFFFF);
            }
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    static BufferedImage brightness(BufferedImage img, int delta) {
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            lut[i] = (int) Math.max(0, Math.min(255, (long) i + delta));
        }
        return applyLut(img, lut);
    }

    static BufferedImage contrast(BufferedImage img, double factor) {
        if (!Double.isFinite(factor)) {
            throw new IllegalArgumentException("contrast factor must be finite: " + factor);
        }
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            lut[i] = Pixels.clamp((i - 128) * factor + 128);
        }
        return applyLut(img, lut);
    }

    /** 色调分离：把每个通道量化到 levels 个等级（2..256）。 */
    static BufferedImage posterize(BufferedImage img, int levels) {
        if (levels < 2 || levels > 256) {
            throw new IllegalArgumentException("posterize levels must be 2..256: " + levels);
        }
        double step = 255.0 / (levels - 1);
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            lut[i] = Pixels.clamp(Math.round(i / step) * step);
        }
        return applyLut(img, lut);
    }

    static BufferedImage gamma(BufferedImage img, double gamma) {
        if (!Double.isFinite(gamma) || gamma <= 0) {
            throw new IllegalArgumentException("gamma must be finite and > 0: " + gamma);
        }
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            lut[i] = Pixels.clamp(Math.pow(i / 255.0, gamma) * 255);
        }
        return applyLut(img, lut);
    }

    static BufferedImage applyLut(BufferedImage img, int[] lut) {
        if (lut == null || lut.length < 256) {
            throw new IllegalArgumentException("lookup table must have at least 256 entries");
        }
        Pixels src = Pixels.of(img);
        int[] out = new int[src.argb.length];
        for (int i = 0; i < out.length; i++) {
            int p = src.argb[i];
            out[i] = (p & 0xFF000000)
                    | (Pixels.clamp(lut[Pixels.r(p)]) << 16)
                    | (Pixels.clamp(lut[Pixels.g(p)]) << 8)
                    | Pixels.clamp(lut[Pixels.b(p)]);
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    static BufferedImage sepia(BufferedImage img) {
        Pixels src = Pixels.of(img);
        int[] out = Accel.sepia(src.argb);
        if (out == null) {
            out = new int[src.argb.length];
            for (int i = 0; i < out.length; i++) {
                int p = src.argb[i];
                int r = Pixels.r(p), g = Pixels.g(p), b = Pixels.b(p);
                out[i] = (p & 0xFF000000)
                        | (Math.min(255, (100 * r + 196 * g + 48 * b) >> 8) << 16)
                        | (Math.min(255, (89 * r + 175 * g + 43 * b) >> 8) << 8)
                        | Math.min(255, (69 * r + 136 * g + 33 * b) >> 8);
            }
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    static BufferedImage logTransform(BufferedImage img, double base) {
        double k = logK(base);
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            lut[i] = Pixels.clamp(k * Math.log(1 + i) / Math.log(base));
        }
        return applyLut(img, lut);
    }

    static BufferedImage inverseLogTransform(BufferedImage img, double base) {
        logK(base); // 参数校验
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            // 与 logTransform 的 255*ln(1+i)/ln(256) 成对：255 -> 255, 0 -> 0
            lut[i] = Pixels.clamp(Math.pow(256.0, i / 255.0) - 1);
        }
        return applyLut(img, lut);
    }

    private static double logK(double base) {
        if (!Double.isFinite(base) || base <= 0 || base == 1) {
            throw new IllegalArgumentException("log base must be finite, > 0 and != 1: " + base);
        }
        return 255.0 / (Math.log(256) / Math.log(base));
    }

    /**
     * CLAHE（限制对比度自适应直方图均衡），输入彩色图会先灰度化。
     * tilesX/tilesY 会被限制在图像尺寸内；clipLimit <= 0 表示不裁剪。
     */
    static BufferedImage clahe(BufferedImage img, int tilesX, int tilesY, double clipLimit) {
        if (tilesX < 1 || tilesY < 1) {
            throw new IllegalArgumentException("tiles must be >= 1");
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int tx = Math.max(1, Math.min(Math.min(tilesX, w), 64));
        int ty = Math.max(1, Math.min(Math.min(tilesY, h), 64));
        int[] gray = s.grayArray();

        int[] xb = new int[tx + 1];
        int[] yb = new int[ty + 1];
        for (int i = 0; i <= tx; i++) {
            xb[i] = (int) ((long) i * w / tx);
        }
        for (int i = 0; i <= ty; i++) {
            yb[i] = (int) ((long) i * h / ty);
        }

        int[][] luts = new int[tx * ty][256];
        int[] hist = new int[256];
        for (int tyi = 0; tyi < ty; tyi++) {
            for (int txi = 0; txi < tx; txi++) {
                Arrays.fill(hist, 0);
                int x0 = xb[txi], x1 = xb[txi + 1];
                int y0 = yb[tyi], y1 = yb[tyi + 1];
                int tilePixels = (x1 - x0) * (y1 - y0);
                for (int y = y0; y < y1; y++) {
                    int row = y * w;
                    for (int x = x0; x < x1; x++) {
                        hist[gray[row + x]]++;
                    }
                }
                if (clipLimit > 0) {
                    int limit = Math.max(1, (int) Math.round(clipLimit * tilePixels / 256.0));
                    int excess = 0;
                    for (int i = 0; i < 256; i++) {
                        if (hist[i] > limit) {
                            excess += hist[i] - limit;
                            hist[i] = limit;
                        }
                    }
                    int base = excess / 256;
                    int rem = excess % 256;
                    for (int i = 0; i < 256; i++) {
                        hist[i] += base + (i < rem ? 1 : 0);
                    }
                }
                int cdf = 0;
                int cdfMin = -1;
                int[] lut = luts[tyi * tx + txi];
                for (int i = 0; i < 256; i++) {
                    cdf += hist[i];
                    if (cdfMin < 0 && hist[i] > 0) {
                        cdfMin = cdf;
                    }
                    lut[i] = cdfMin < 0 || tilePixels == cdfMin
                            ? i : Pixels.clamp((cdf - cdfMin) * 255.0 / (tilePixels - cdfMin));
                }
            }
        }

        double[] cx = new double[tx];
        double[] cy = new double[ty];
        for (int i = 0; i < tx; i++) {
            cx[i] = (xb[i] + xb[i + 1] - 1) / 2.0;
        }
        for (int i = 0; i < ty; i++) {
            cy[i] = (yb[i] + yb[i + 1] - 1) / 2.0;
        }

        // 预计算每个像素的 tile 索引/插值权重，避免逐像素线性扫描 tile。
        int[] xi0s = new int[w];
        int[] xi1s = new int[w];
        double[] fxs = new double[w];
        for (int x = 0; x < w; x++) {
            int i0 = tileIndex(cx, x);
            xi0s[x] = i0;
            xi1s[x] = Math.min(i0 + 1, tx - 1);
            fxs[x] = fy(cx, xi0s[x], xi1s[x], x);
        }
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int yi0 = tileIndex(cy, y);
            int yi1 = Math.min(yi0 + 1, ty - 1);
            double fy = fy(cy, yi0, yi1, y);
            for (int x = 0; x < w; x++) {
                int xi0 = xi0s[x];
                int xi1 = xi1s[x];
                double fx = fxs[x];
                int g = gray[y * w + x];
                int top = (int) Math.round(luts[yi0 * tx + xi0][g]
                        + (luts[yi0 * tx + xi1][g] - luts[yi0 * tx + xi0][g]) * fx);
                int bottom = (int) Math.round(luts[yi1 * tx + xi0][g]
                        + (luts[yi1 * tx + xi1][g] - luts[yi1 * tx + xi0][g]) * fx);
                int v = Pixels.clamp(top + (bottom - top) * fy);
                out[y * w + x] = (s.argb[y * w + x] & 0xFF000000) | (v << 16) | (v << 8) | v;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static int tileIndex(double[] centers, int v) {
        if (v <= centers[0]) {
            return 0;
        }
        if (v >= centers[centers.length - 1]) {
            return centers.length - 1;
        }
        int lo = 0, hi = centers.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (v >= centers[mid]) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    private static double fy(double[] centers, int i0, int i1, int v) {
        if (i0 == i1) {
            return 0;
        }
        double span = centers[i1] - centers[i0];
        return span <= 0 ? 0 : Math.max(0, Math.min(1, (v - centers[i0]) / span));
    }

    /** 多帧平均降噪；所有图尺寸必须一致。 */
    static BufferedImage average(BufferedImage... images) {
        if (images == null || images.length == 0) {
            throw new IllegalArgumentException("at least one image required");
        }
        for (BufferedImage img : images) {
            if (img == null) {
                throw new IllegalArgumentException("image is null");
            }
        }
        Pixels first = Pixels.of(images[0]);
        int w = first.width, h = first.height, n = first.argb.length;
        long[][] sums = new long[4][n];
        for (BufferedImage img : images) {
            if (img == null) {
                throw new IllegalArgumentException("image is null");
            }
            Pixels p = Pixels.of(img);
            if (p.width != w || p.height != h) {
                throw new IllegalArgumentException("images must have the same size");
            }
            for (int i = 0; i < n; i++) {
                int v = p.argb[i];
                sums[0][i] += v >>> 24;
                sums[1][i] += Pixels.r(v);
                sums[2][i] += Pixels.g(v);
                sums[3][i] += Pixels.b(v);
            }
        }
        int count = images.length;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = ((int) ((sums[0][i] + count / 2) / count) << 24)
                    | ((int) ((sums[1][i] + count / 2) / count) << 16)
                    | ((int) ((sums[2][i] + count / 2) / count) << 8)
                    | (int) ((sums[3][i] + count / 2) / count);
        }
        return Pixels.of(w, h, out).toImage();
    }

    /** 按通道分别做直方图均衡（彩色 AutoBalance），Alpha 不变。 */
    static BufferedImage equalizeChannels(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int[] out = new int[s.argb.length];
        for (int c = 0; c < 3; c++) {
            int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
            int[] hist = new int[256];
            for (int p : s.argb) {
                hist[(p >>> shift) & 0xFF]++;
            }
            int total = s.argb.length;
            int cdf = 0;
            int cdfMin = -1;
            int[] lut = new int[256];
            for (int i = 0; i < 256; i++) {
                cdf += hist[i];
                if (cdfMin < 0 && hist[i] > 0) {
                    cdfMin = cdf;
                }
                lut[i] = cdfMin < 0 || total == cdfMin
                        ? i : Pixels.clamp((cdf - cdfMin) * 255.0 / (total - cdfMin));
            }
            for (int i = 0; i < out.length; i++) {
                int p = s.argb[i];
                out[i] |= Pixels.clamp(lut[(p >>> shift) & 0xFF]) << shift;
            }
        }
        for (int i = 0; i < out.length; i++) {
            out[i] |= s.argb[i] & 0xFF000000;
        }
        return Pixels.of(s.width, s.height, out).toImage();
    }

    static BufferedImage histEqualize(BufferedImage img) {
        Pixels src = Pixels.of(img);
        int[] gray = src.grayArray();
        int[] hist = histogramOf(gray);
        double total = gray.length;
        double[] cdf = new double[256];
        double acc = 0;
        double min = Double.MAX_VALUE;
        for (int i = 0; i < 256; i++) {
            acc += hist[i] / total;
            cdf[i] = acc;
            if (hist[i] > 0 && cdf[i] < min) {
                min = cdf[i];
            }
        }
        int[] lut = new int[256];
        double denom = 1.0 - min;
        for (int i = 0; i < 256; i++) {
            lut[i] = denom <= 1e-12 ? i : Pixels.clamp((cdf[i] - min) / denom * 255);
        }
        return grayToRgb(src, gray, lut);
    }

    static BufferedImage contrastStretch(BufferedImage img) {
        Pixels src = Pixels.of(img);
        int[] gray = src.grayArray();
        int min = 255, max = 0;
        for (int v : gray) {
            if (v < min) min = v;
            if (v > max) max = v;
        }
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            lut[i] = max == min ? i : Pixels.clamp((i - min) * 255.0 / (max - min));
        }
        return grayToRgb(src, gray, lut);
    }

    private static BufferedImage grayToRgb(Pixels src, int[] gray, int[] lut) {
        int[] out = new int[gray.length];
        for (int i = 0; i < out.length; i++) {
            int v = Pixels.clamp(lut[gray[i]]);
            out[i] = (src.argb[i] & 0xFF000000) | (v << 16) | (v << 8) | v;
        }
        return Pixels.of(src.width, src.height, out).toImage();
    }

    static BufferedImage addScalar(BufferedImage img, int delta) {
        return brightness(img, delta);
    }

    static BufferedImage add(BufferedImage a, BufferedImage b) {
        return binary(a, b, (x, y) -> Pixels.clamp(x + y));
    }

    static BufferedImage subtract(BufferedImage a, BufferedImage b) {
        return binary(a, b, (x, y) -> Pixels.clamp(x - y));
    }

    static BufferedImage absDiff(BufferedImage a, BufferedImage b) {
        return binary(a, b, (x, y) -> Math.abs(x - y));
    }

    static BufferedImage multiply(BufferedImage a, BufferedImage b) {
        return binary(a, b, (x, y) -> Pixels.clamp(Math.round(x * y / 255.0)));
    }

    static BufferedImage divide(BufferedImage a, BufferedImage b) {
        return binary(a, b, (x, y) -> y == 0 ? 255 : Pixels.clamp(Math.round(x * 255.0 / y)));
    }

    static BufferedImage blend(BufferedImage a, BufferedImage b, double alpha) {
        if (!Double.isFinite(alpha)) {
            throw new IllegalArgumentException("blend alpha must be finite: " + alpha);
        }
        double t = alpha < 0 ? 0 : (alpha > 1 ? 1 : alpha);
        return binary(a, b, (x, y) -> Pixels.clamp(x + (y - x) * t));
    }

    /** Source-over Alpha 合成：overlay 叠在 base 上，opacity 为 overlay 的额外不透明度。 */
    static BufferedImage composite(BufferedImage base, BufferedImage overlay, double opacity) {
        if (!Double.isFinite(opacity)) {
            throw new IllegalArgumentException("opacity must be finite: " + opacity);
        }
        if (base.getWidth() != overlay.getWidth() || base.getHeight() != overlay.getHeight()) {
            throw new IllegalArgumentException("image sizes differ: "
                    + base.getWidth() + "x" + base.getHeight() + " vs "
                    + overlay.getWidth() + "x" + overlay.getHeight());
        }
        double top = opacity < 0 ? 0 : (opacity > 1 ? 1 : opacity);
        Pixels a = Pixels.of(base), b = Pixels.of(overlay);
        int[] out = new int[a.argb.length];
        a.forRows(y -> {
            int row = y * a.width;
            for (int x = 0; x < a.width; x++) {
                int i = row + x;
                int pa = a.argb[i], pb = b.argb[i];
                double sa = (pb >>> 24) / 255.0 * top;
                double ba = (pa >>> 24) / 255.0;
                double oa = sa + ba * (1 - sa);
                if (oa <= 1e-12) {
                    out[i] = 0;
                    continue;
                }
                double keep = ba * (1 - sa);
                double r = (Pixels.r(pb) * sa + Pixels.r(pa) * keep) / oa;
                double g = (Pixels.g(pb) * sa + Pixels.g(pa) * keep) / oa;
                double bl = (Pixels.b(pb) * sa + Pixels.b(pa) * keep) / oa;
                out[i] = (Pixels.clamp(oa * 255.0) << 24)
                        | (Pixels.clamp(r) << 16) | (Pixels.clamp(g) << 8) | Pixels.clamp(bl);
            }
        });
        return Pixels.of(a.width, a.height, out).toImage();
    }

    @FunctionalInterface
    private interface ChannelOp {
        int apply(int a, int b);
    }

    private static BufferedImage binary(BufferedImage imgA, BufferedImage imgB, ChannelOp op) {
        if (imgA.getWidth() != imgB.getWidth() || imgA.getHeight() != imgB.getHeight()) {
            throw new IllegalArgumentException("image sizes differ: "
                    + imgA.getWidth() + "x" + imgA.getHeight() + " vs "
                    + imgB.getWidth() + "x" + imgB.getHeight());
        }
        Pixels a = Pixels.of(imgA);
        Pixels b = Pixels.of(imgB);
        int[] out = new int[a.argb.length];
        for (int i = 0; i < out.length; i++) {
            int pa = a.argb[i], pb = b.argb[i];
            out[i] = (pa & 0xFF000000)
                    | (Pixels.clamp(op.apply(Pixels.r(pa), Pixels.r(pb))) << 16)
                    | (Pixels.clamp(op.apply(Pixels.g(pa), Pixels.g(pb))) << 8)
                    | Pixels.clamp(op.apply(Pixels.b(pa), Pixels.b(pb)));
        }
        return Pixels.of(a.width, a.height, out).toImage();
    }

    static BufferedImage bitwiseAnd(BufferedImage a, BufferedImage b) {
        return binary(a, b, (x, y) -> x & y);
    }

    static BufferedImage bitwiseOr(BufferedImage a, BufferedImage b) {
        return binary(a, b, (x, y) -> x | y);
    }

    static BufferedImage bitwiseXor(BufferedImage a, BufferedImage b) {
        return binary(a, b, (x, y) -> x ^ y);
    }

    static BufferedImage bitwiseNot(BufferedImage img) {
        return invert(img);
    }

    static BufferedImage shiftLeft(BufferedImage img, int places) {
        if (places < 0 || places > 31) {
            throw new IllegalArgumentException("shift must be 0..31: " + places);
        }
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            lut[i] = (int) Math.min(255L, ((long) i) << places);
        }
        return applyLut(img, lut);
    }

    static BufferedImage shiftRight(BufferedImage img, int places) {
        if (places < 0 || places > 31) {
            throw new IllegalArgumentException("shift must be 0..31: " + places);
        }
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            lut[i] = i >> places;
        }
        return applyLut(img, lut);
    }

    static int[] histogram(BufferedImage img) {
        return histogramOf(Pixels.of(img).grayArray());
    }

    /** channel: 0=红, 1=绿, 2=蓝。 */
    static int[] histogram(BufferedImage img, int channel) {
        if (channel < 0 || channel > 2) {
            throw new IllegalArgumentException("channel must be 0..2: " + channel);
        }
        Pixels s = Pixels.of(img);
        int[] hist = new int[256];
        for (int p : s.argb) {
            hist[channel == 0 ? Pixels.r(p) : channel == 1 ? Pixels.g(p) : Pixels.b(p)]++;
        }
        return hist;
    }

    /**
     * 局部色差直方图：统计 8 邻域中每个不重复像素对的 RGB 最大通道绝对差（0..255）。
     * 每对只计一次，返回 256 bins。
     */
    static int[] colorDiffHistogram(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width;
        int h = s.height;
        int[] hist = new int[256];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int p = s.argb[row + x];
                if (x + 1 < w) {
                    addColorDiff(hist, p, s.argb[row + x + 1]);
                }
                if (y + 1 < h) {
                    int next = row + w;
                    addColorDiff(hist, p, s.argb[next + x]);
                    if (x + 1 < w) {
                        addColorDiff(hist, p, s.argb[next + x + 1]);
                    }
                    if (x > 0) {
                        addColorDiff(hist, p, s.argb[next + x - 1]);
                    }
                }
            }
        }
        return hist;
    }

    private static void addColorDiff(int[] hist, int a, int b) {
        int dr = Math.abs(Pixels.r(a) - Pixels.r(b));
        int dg = Math.abs(Pixels.g(a) - Pixels.g(b));
        int db = Math.abs(Pixels.b(a) - Pixels.b(b));
        hist[Math.max(dr, Math.max(dg, db))]++;
    }

    static BufferedImage[] splitChannels(BufferedImage img) {
        Pixels s = Pixels.of(img);
        BufferedImage[] out = new BufferedImage[3];
        for (int c = 0; c < 3; c++) {
            int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
            int[] data = new int[s.argb.length];
            for (int i = 0; i < data.length; i++) {
                int v = (s.argb[i] >>> shift) & 0xFF;
                data[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
            out[c] = Pixels.of(s.width, s.height, data).toImage();
        }
        return out;
    }

    static BufferedImage mergeChannels(BufferedImage red, BufferedImage green, BufferedImage blue) {
        if (red.getWidth() != green.getWidth() || red.getHeight() != green.getHeight()
                || red.getWidth() != blue.getWidth() || red.getHeight() != blue.getHeight()) {
            throw new IllegalArgumentException("channel images must have the same size");
        }
        Pixels r = Pixels.of(red);
        Pixels g = Pixels.of(green);
        Pixels b = Pixels.of(blue);
        int[] out = new int[r.argb.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = 0xFF000000 | (Pixels.r(r.argb[i]) << 16)
                    | (Pixels.g(g.argb[i]) << 8) | Pixels.b(b.argb[i]);
        }
        return Pixels.of(r.width, r.height, out).toImage();
    }

    private static int[] histogramOf(int[] gray) {
        int[] hist = new int[256];
        for (int v : gray) {
            hist[v]++;
        }
        return hist;
    }
}
