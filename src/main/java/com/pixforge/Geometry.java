package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * 几何变换：翻转、正交旋转、任意角旋转、缩放、裁剪、平移、
 * 通用仿射以及透视（四角）变换。
 * <p>
 * 透视变换采用反向映射 + 双线性插值，源图四角可以是任意顺序。
 */
final class Geometry {

    private Geometry() {
    }

    static BufferedImage copy(BufferedImage img) {
        return Pixels.of(img).toImage();
    }

    static BufferedImage flipHorizontal(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] out = new int[s.argb.length];
        s.forRows(y -> {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                out[row + x] = s.argb[row + w - 1 - x];
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    static BufferedImage flipVertical(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] out = new int[s.argb.length];
        s.forRows(y -> {
            System.arraycopy(s.argb, (h - 1 - y) * w, out, y * w, w);
        });
        return Pixels.of(w, h, out).toImage();
    }

    /** 顺时针 90°。 */
    static BufferedImage rotate90(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int ow = h, oh = w;
        int[] out = new int[w * h];
        IntStream.range(0, oh).parallel().forEach(y -> {
            for (int x = 0; x < ow; x++) {
                out[y * ow + x] = s.argb[(h - 1 - x) * w + y];
            }
        });
        return Pixels.of(ow, oh, out).toImage();
    }

    static BufferedImage rotate180(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height, n = w * h;
        int[] out = new int[n];
        s.forRows(y -> {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                out[row + x] = s.argb[(h - 1 - y) * w + (w - 1 - x)];
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    /** 逆时针 90°（即顺时针 270°）。 */
    static BufferedImage rotate270(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int ow = h, oh = w;
        int[] out = new int[w * h];
        IntStream.range(0, oh).parallel().forEach(y -> {
            for (int x = 0; x < ow; x++) {
                out[y * ow + x] = s.argb[x * w + (w - 1 - y)];
            }
        });
        return Pixels.of(ow, oh, out).toImage();
    }

    static BufferedImage transpose(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int ow = h, oh = w;
        int[] out = new int[w * h];
        IntStream.range(0, oh).parallel().forEach(y -> {
            for (int x = 0; x < ow; x++) {
                out[y * ow + x] = s.argb[x * w + y];
            }
        });
        return Pixels.of(ow, oh, out).toImage();
    }

    static BufferedImage rotate(BufferedImage img, double degrees) {
        return rotate(img, degrees, false);
    }

    /** 任意角旋转；expand=true 时扩展画布以容纳完整图像。 */
    static BufferedImage rotate(BufferedImage img, double degrees, boolean expand) {
        return rotate(img, degrees, expand,
                img.getColorModel().hasAlpha() ? 0 : 0xFF000000);
    }

    static BufferedImage rotate(BufferedImage img, double degrees, boolean expand, int background) {
        if (!Double.isFinite(degrees)) {
            throw new IllegalArgumentException("rotation angle must be finite: " + degrees);
        }
        degrees %= 360.0;
        BufferedImage accelerated = Accel.rotate(img, degrees, expand, background);
        if (accelerated != null) {
            return accelerated;
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        double rad = Math.toRadians(degrees);
        double cos = Math.cos(rad), sin = Math.sin(rad);

        int ow = w, oh = h;
        double dcx = (w - 1) / 2.0, dcy = (h - 1) / 2.0;
        if (expand) {
            ow = Math.max(1, (int) Math.ceil(Math.abs(w * cos) + Math.abs(h * sin) - 1e-9));
            oh = Math.max(1, (int) Math.ceil(Math.abs(w * sin) + Math.abs(h * cos) - 1e-9));
            Pixels.checkSize(ow, oh);
            dcx = (ow - 1) / 2.0;
            dcy = (oh - 1) / 2.0;
        }
        double scx = (w - 1) / 2.0, scy = (h - 1) / 2.0;
        double maxX = w - 1, maxY = h - 1;
        final int fow = ow;
        final double fdcx = dcx, fdcy = dcy;
        int[] out = new int[ow * oh];
        IntStream.range(0, oh).parallel().forEach(y -> {
            double dy = y - fdcy;
            for (int x = 0; x < fow; x++) {
                double dx = x - fdcx;
                double sx = cos * dx + sin * dy + scx;
                double sy = -sin * dx + cos * dy + scy;
                out[y * fow + x] = (sx < -1e-6 || sx > maxX + 1e-6 || sy < -1e-6 || sy > maxY + 1e-6)
                        ? background : s.sampleBilinearRgba(sx, sy);
            }
        });
        return Pixels.of(ow, oh, out).toImage();
    }

    static BufferedImage resize(BufferedImage img, int width, int height) {
        return resize(img, width, height, Pix.Interpolation.BILINEAR);
    }

    static BufferedImage resize(BufferedImage img, int width, int height, Pix.Interpolation mode) {
        if (mode == null) {
            throw new IllegalArgumentException("interpolation mode is null");
        }
        Pixels.checkSize(width, height);
        Pixels s = Pixels.of(img);
        if (width == s.width && height == s.height) {
            return s.toImage();
        }
        BufferedImage accelerated = Accel.resize(img, width, height, mode);
        if (accelerated != null) {
            return accelerated;
        }
        if (mode == Pix.Interpolation.AREA) {
            return resizeArea(s, width, height);
        }
        if (mode == Pix.Interpolation.BICUBIC || mode == Pix.Interpolation.LANCZOS) {
            return resizeKernel(s, width, height, mode);
        }
        int[] out = new int[width * height];
        double scaleX = (double) s.width / width;
        double scaleY = (double) s.height / height;
        IntStream.range(0, height).parallel().forEach(y -> {
            double sy = (y + 0.5) * scaleY - 0.5;
            for (int x = 0; x < width; x++) {
                double sx = (x + 0.5) * scaleX - 0.5;
                out[y * width + x] = mode == Pix.Interpolation.NEAREST
                        ? s.sampleNearest(sx, sy) : s.sampleBilinearRgba(sx, sy);
            }
        });
        return Pixels.of(width, height, out).toImage();
    }

    /** 面积加权重采样：每个目标像素覆盖源图的一块矩形，按重叠面积加权平均。 */
    private static BufferedImage resizeArea(Pixels s, int width, int height) {
        int sw = s.width, sh = s.height;
        int[] out = new int[width * height];
        double sxScale = (double) sw / width;
        double syScale = (double) sh / height;
        IntStream.range(0, height).parallel().forEach(y -> {
            double fy0 = y * syScale;
            double fy1 = (y + 1) * syScale;
            int iy0 = Math.max(0, (int) Math.floor(fy0));
            int iy1 = Math.min(sh, (int) Math.ceil(fy1));
            for (int x = 0; x < width; x++) {
                double fx0 = x * sxScale;
                double fx1 = (x + 1) * sxScale;
                int ix0 = Math.max(0, (int) Math.floor(fx0));
                int ix1 = Math.min(sw, (int) Math.ceil(fx1));
                double weight = 0, a = 0, r = 0, g = 0, b = 0;
                for (int sy = iy0; sy < iy1; sy++) {
                    double wy = Math.min(fy1, sy + 1) - Math.max(fy0, sy);
                    if (wy <= 0) {
                        continue;
                    }
                    int row = sy * sw;
                    for (int sx = ix0; sx < ix1; sx++) {
                        double wx = Math.min(fx1, sx + 1) - Math.max(fx0, sx);
                        if (wx <= 0) {
                            continue;
                        }
                        double wgt = wx * wy;
                        int p = s.argb[row + sx];
                        double alpha = (p >>> 24) / 255.0;
                        weight += wgt;
                        a += wgt * alpha;
                        r += wgt * Pixels.r(p) * alpha;
                        g += wgt * Pixels.g(p) * alpha;
                        b += wgt * Pixels.b(p) * alpha;
                    }
                }
                if (weight <= 0) {
                    out[y * width + x] = 0xFF000000;
                } else {
                    double avgA = a / weight;
                    int ai = Pixels.clamp(avgA * 255.0);
                    if (ai == 0) {
                        out[y * width + x] = 0;
                    } else {
                        out[y * width + x] = (ai << 24)
                                | (Pixels.clamp(r / a) << 16)
                                | (Pixels.clamp(g / a) << 8)
                                | Pixels.clamp(b / a);
                    }
                }
            }
        });
        return Pixels.of(width, height, out).toImage();
    }

    private record Weights(int[] index, double[] weight) {
    }

    /** BICUBIC / LANCZOS 重采样：预乘 Alpha、按缩放比例扩展核半径以抗混叠。 */
    private static BufferedImage resizeKernel(Pixels s, int width, int height,
                                              Pix.Interpolation mode) {
        int sw = s.width, sh = s.height;
        double scaleX = (double) sw / width, scaleY = (double) sh / height;
        double support = mode == Pix.Interpolation.BICUBIC ? 2.0 : 3.0;
        double filterX = Math.max(1.0, scaleX);
        double filterY = Math.max(1.0, scaleY);
        Weights[] xw = new Weights[width];
        Weights[] yw = new Weights[height];
        for (int x = 0; x < width; x++) {
            xw[x] = buildWeights(x, sw, scaleX, support, filterX, mode);
        }
        for (int y = 0; y < height; y++) {
            yw[y] = buildWeights(y, sh, scaleY, support, filterY, mode);
        }
        int[] out = new int[width * height];
        IntStream.range(0, height).parallel().forEach(y -> {
            Weights yWeights = yw[y];
            for (int x = 0; x < width; x++) {
                Weights xWeights = xw[x];
                double a = 0, r = 0, g = 0, b = 0;
                for (int iy = 0; iy < yWeights.index.length; iy++) {
                    int sy = yWeights.index[iy];
                    if (sy < 0 || sy >= sh) {
                        continue;
                    }
                    double wy = yWeights.weight[iy];
                    int row = sy * sw;
                    for (int ix = 0; ix < xWeights.index.length; ix++) {
                        int sx = xWeights.index[ix];
                        if (sx < 0 || sx >= sw) {
                            continue;
                        }
                        double w = wy * xWeights.weight[ix];
                        int p = s.argb[row + sx];
                        double alpha = (p >>> 24) / 255.0;
                        a += w * alpha;
                        r += w * Pixels.r(p) * alpha;
                        g += w * Pixels.g(p) * alpha;
                        b += w * Pixels.b(p) * alpha;
                    }
                }
                int ai = Pixels.clamp(a * 255.0);
                if (ai == 0) {
                    out[y * width + x] = 0;
                } else {
                    out[y * width + x] = (ai << 24)
                            | (Pixels.clamp(r / a) << 16)
                            | (Pixels.clamp(g / a) << 8)
                            | Pixels.clamp(b / a);
                }
            }
        });
        return Pixels.of(width, height, out).toImage();
    }

    private static Weights buildWeights(int target, int src, double scale,
                                        double support, double filterScale,
                                        Pix.Interpolation mode) {
        double center = (target + 0.5) * scale - 0.5;
        double radius = support * filterScale;
        int start = (int) Math.floor(center - radius);
        int end = (int) Math.ceil(center + radius);
        int[] index = new int[end - start + 1];
        double[] weight = new double[index.length];
        double sum = 0;
        for (int i = 0; i < index.length; i++) {
            int sample = start + i;
            index[i] = sample;
            if (sample < 0 || sample >= src) {
                continue;
            }
            double x = (sample - center) / filterScale;
            double w = mode == Pix.Interpolation.BICUBIC ? cubic(x) : lanczos(x);
            weight[i] = w;
            sum += w;
        }
        if (sum < 1e-9) {
            int nearest = Math.max(0, Math.min(src - 1, (int) Math.round(center)));
            return new Weights(new int[]{nearest}, new double[]{1});
        }
        for (int i = 0; i < weight.length; i++) {
            weight[i] /= sum;
        }
        return new Weights(index, weight);
    }

    /** Catmull-Rom 三次核，a = -0.5。 */
    private static double cubic(double x) {
        x = Math.abs(x);
        if (x < 1) {
            return 1.5 * x * x * x - 2.5 * x * x + 1;
        }
        if (x < 2) {
            return -0.5 * x * x * x + 2.5 * x * x - 4 * x + 2;
        }
        return 0;
    }

    private static double lanczos(double x) {
        if (x == 0) {
            return 1;
        }
        x = Math.abs(x);
        if (x >= 3) {
            return 0;
        }
        double pix = Math.PI * x;
        return 3 * Math.sin(pix) * Math.sin(pix / 3) / (pix * pix);
    }

    /** Letterbox：等比缩放 + 居中填充；返回缩放比与左上内边距。 */
    static Pix.Letterbox letterbox(BufferedImage img, int width, int height,
                                   int backgroundRgb, boolean scaleUp, int stride) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("letterbox size must be positive: "
                    + width + "x" + height);
        }
        if (stride < 1) {
            throw new IllegalArgumentException("stride must be >= 1: " + stride);
        }
        int w = img.getWidth(), h = img.getHeight();
        double ratio = Math.min(width / (double) w, height / (double) h);
        if (!scaleUp) {
            ratio = Math.min(ratio, 1.0);
        }
        int nw = Math.max(1, (int) Math.round(w * ratio));
        int nh = Math.max(1, (int) Math.round(h * ratio));
        int padW = width - nw;
        int padH = height - nh;
        if (stride > 1) {
            padW -= padW % stride;
            padH -= padH % stride;
        }
        int left = padW / 2;
        int top = padH / 2;
        int outW = nw + padW;
        int outH = nh + padH;
        Pixels.checkSize(outW, outH);

        BufferedImage scaled = (nw == w && nh == h) ? Pixels.of(img).toImage()
                : resize(img, nw, nh, ratio < 1 ? Pix.Interpolation.AREA
                : Pix.Interpolation.BILINEAR);
        Pixels sp = Pixels.of(scaled);
        int[] out = new int[outW * outH];
        Arrays.fill(out, backgroundRgb);
        for (int y = 0; y < nh; y++) {
            System.arraycopy(sp.argb, y * nw, out, (top + y) * outW + left, nw);
        }
        return new Pix.Letterbox(Pixels.of(outW, outH, out).toImage(), ratio, left, top);
    }

    /** 四周等宽扩展画布，背景为不透明色。 */
    static BufferedImage pad(BufferedImage img, int padding, int backgroundRgb) {
        if (padding < 0) {
            throw new IllegalArgumentException("padding must be >= 0: " + padding);
        }
        Pixels s = Pixels.of(img);
        if (padding == 0) {
            return s.toImage();
        }
        long owL = (long) s.width + 2L * padding;
        long ohL = (long) s.height + 2L * padding;
        if (owL > Integer.MAX_VALUE || ohL > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("padding too large: " + padding);
        }
        int ow = (int) owL;
        int oh = (int) ohL;
        Pixels.checkSize(ow, oh);
        int[] out = new int[ow * oh];
        Arrays.fill(out, 0xFF000000 | (backgroundRgb & 0x00FFFFFF));
        for (int y = 0; y < s.height; y++) {
            System.arraycopy(s.argb, y * s.width, out, (y + padding) * ow + padding, s.width);
        }
        return Pixels.of(ow, oh, out).toImage();
    }

    static BufferedImage crop(BufferedImage img, int x, int y, int width, int height) {
        Pixels s = Pixels.of(img);
        if (x < 0 || y < 0 || width < 1 || height < 1
                || (long) x + width > s.width || (long) y + height > s.height) {
            throw new IllegalArgumentException("crop rectangle out of bounds: "
                    + x + "," + y + " " + width + "x" + height
                    + " in " + s.width + "x" + s.height);
        }
        int[] out = new int[width * height];
        for (int row = 0; row < height; row++) {
            System.arraycopy(s.argb, (y + row) * s.width + x, out, row * width, width);
        }
        return Pixels.of(width, height, out).toImage();
    }

    static BufferedImage translate(BufferedImage img, int dx, int dy) {
        Pixels s = Pixels.of(img);
        return translate(s, dx, dy, s.hasAlpha() ? 0 : 0xFF000000);
    }

    static BufferedImage translate(BufferedImage img, int dx, int dy, int background) {
        return translate(Pixels.of(img), dx, dy, background);
    }

    private static BufferedImage translate(Pixels s, int dx, int dy, int background) {
        int w = s.width, h = s.height;
        int[] out = new int[w * h];
        Arrays.fill(out, background);
        s.forRows(y -> {
            long syL = (long) y - dy;
            if (syL < 0 || syL >= h) {
                return;
            }
            int sy = (int) syL;
            int srcRow = sy * w, dstRow = y * w;
            for (int x = 0; x < w; x++) {
                long sxL = (long) x - dx;
                if (sxL >= 0 && sxL < w) {
                    out[dstRow + x] = s.argb[srcRow + (int) sxL];
                }
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    /**
     * 通用仿射变换，正映射为：
     * x' = a*x + b*y + c，y' = d*x + e*y + f。
     */
    static BufferedImage affine(BufferedImage img, double[] m) {
        if (m == null || m.length != 6) {
            throw new IllegalArgumentException("affine matrix must have 6 values");
        }
        for (double v : m) {
            if (!Double.isFinite(v)) {
                throw new IllegalArgumentException("affine matrix contains NaN/Infinity");
            }
        }
        double a = m[0], b = m[1], c = m[2], d = m[3], e = m[4], f = m[5];
        double det = a * e - b * d;
        if (Math.abs(det) < 1e-12) {
            throw new IllegalArgumentException("affine matrix is not invertible");
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] out = new int[w * h];
        int background = s.hasAlpha() ? 0 : 0xFF000000;
        double maxX = w - 1, maxY = h - 1;
        s.forRows(y -> {
            for (int x = 0; x < w; x++) {
                double tx = x - c, ty = y - f;
                double sx = (e * tx - b * ty) / det;
                double sy = (-d * tx + a * ty) / det;
                out[y * w + x] = (sx < -1e-6 || sx > maxX + 1e-6 || sy < -1e-6 || sy > maxY + 1e-6)
                        ? background : s.sampleBilinearRgba(sx, sy);
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    /** 透视变换：输出尺寸自动取目标四边形的包围盒。 */
    static BufferedImage perspective(BufferedImage img, double[] srcQuad, double[] dstQuad) {
        validateQuad(srcQuad, "source");
        validateQuad(dstQuad, "destination");
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            minX = Math.min(minX, dstQuad[2 * i]);
            maxX = Math.max(maxX, dstQuad[2 * i]);
            minY = Math.min(minY, dstQuad[2 * i + 1]);
            maxY = Math.max(maxY, dstQuad[2 * i + 1]);
        }
        double width = maxX - minX + 1, height = maxY - minY + 1;
        if (width > Integer.MAX_VALUE || height > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("destination quad is too large: "
                    + width + "x" + height);
        }
        int outW = Math.max(1, (int) Math.round(width));
        int outH = Math.max(1, (int) Math.round(height));
        Pixels.checkSize(outW, outH);
        double[] shifted = dstQuad.clone();
        for (int i = 0; i < 4; i++) {
            shifted[2 * i] -= minX;
            shifted[2 * i + 1] -= minY;
        }
        return perspective(img, srcQuad, shifted, outW, outH);
    }

    /**
     * 透视变换：将源图中的 srcQuad 映射到输出图的目标位置 dstQuad。
     * 四角顺序为 左上、右上、右下、左下；坐标数组格式 {x0,y0,x1,y1,x2,y2,x3,y3}。
     */
    static BufferedImage perspective(BufferedImage img, double[] srcQuad, double[] dstQuad,
                                     int outW, int outH) {
        validateQuad(srcQuad, "source");
        validateQuad(dstQuad, "destination");
        if (outW < 1 || outH < 1) {
            throw new IllegalArgumentException("output size must be positive: " + outW + "x" + outH);
        }
        Pixels.checkSize(outW, outH);
        BufferedImage accelerated = Accel.perspective(img, srcQuad, dstQuad, outW, outH);
        if (accelerated != null) {
            return accelerated;
        }
        // 反向 homography：输出坐标 -> 源坐标
        double[] h = homography(dstQuad, srcQuad);
        Pixels s = Pixels.of(img);
        int srcW = s.width, srcH = s.height;
        int[] out = new int[outW * outH];
        int background = s.hasAlpha() ? 0 : 0xFF000000;
        double a = h[0], b = h[1], c = h[2], d = h[3], e = h[4], f = h[5], g = h[6], k = h[7];
        IntStream.range(0, outH).parallel().forEach(y -> {
            for (int x = 0; x < outW; x++) {
                double den = g * x + k * y + 1;
                if (Math.abs(den) < 1e-12) {
                    out[y * outW + x] = background;
                    continue;
                }
                double sx = (a * x + b * y + c) / den;
                double sy = (d * x + e * y + f) / den;
                out[y * outW + x] = (sx < -1e-6 || sx > srcW - 1 + 1e-6 || sy < -1e-6 || sy > srcH - 1 + 1e-6)
                        ? background : s.sampleBilinearRgba(sx, sy);
            }
        });
        return Pixels.of(outW, outH, out).toImage();
    }

    /**
     * 四角透视矫正：把源图中任意四角拉正为矩形，自动估算输出尺寸。
     * 四个角点顺序随意。
     */
    static BufferedImage fourPointWarp(BufferedImage img, double[] corners) {
        double[] q = orderQuad(corners);
        double width = Math.max(dist(q, 0, 1), dist(q, 3, 2)) + 1;
        double height = Math.max(dist(q, 0, 3), dist(q, 1, 2)) + 1;
        if (width > Integer.MAX_VALUE || height > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("corner span is too large: " + width + "x" + height);
        }
        int outW = Math.max(1, (int) Math.round(width));
        int outH = Math.max(1, (int) Math.round(height));
        return fourPointWarp(img, q, outW, outH);
    }

    static BufferedImage fourPointWarp(BufferedImage img, double[] corners, int outW, int outH) {
        double[] src = orderQuad(corners);
        double[] dst = {
                0, 0,
                outW - 1, 0,
                outW - 1, outH - 1,
                0, outH - 1
        };
        return perspective(img, src, dst, outW, outH);
    }

    /**
     * 估计文档纠偏角：二值化后按不同角度旋转投影，取行投影方差最大的角度。
     * 返回的是“需要施加的旋转角”（可直接传给 rotate），无显著文本结构时返回 0。
     */
    static double deskewAngle(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        double scale = Math.min(1.0, 320.0 / Math.max(w, h));
        BufferedImage small = scale < 1
                ? resize(img, Math.max(1, (int) Math.round(w * scale)),
                Math.max(1, (int) Math.round(h * scale)), Pix.Interpolation.AREA)
                : img;
        Pixels ps = Pixels.of(small);
        int sw = ps.width, sh = ps.height;
        int[] gray = ps.grayArray();
        int[] hist = new int[256];
        for (int v : gray) {
            hist[v]++;
        }
        int threshold = Thresholding.otsuThresholdHist(hist);
        int dark = 0;
        for (int v : gray) {
            if (v <= threshold) {
                dark++;
            }
        }
        boolean darkInk = dark <= gray.length - dark;
        int[] mask = new int[gray.length];
        for (int i = 0; i < gray.length; i++) {
            boolean ink = darkInk ? gray[i] <= threshold : gray[i] > threshold;
            mask[i] = ink ? 0xFFFFFFFF : 0xFF000000;
        }
        BufferedImage maskImg = Pixels.of(sw, sh, mask).toImage();
        double base = projectionScore(maskImg);
        double bestAngle = 0;
        double bestScore = base;
        for (int ai = -15; ai <= 15; ai++) {
            double a = ai;
            if (ai == 0) {
                continue;
            }
            double score = projectionScore(rotate(maskImg, a, false));
            if (score > bestScore) {
                bestScore = score;
                bestAngle = a;
            }
        }
        double coarse = bestAngle;
        for (int k = 0; k <= 10; k++) {
            double a = coarse - 1.0 + k * 0.2;
            if (Math.abs(a) < 1e-9) {
                continue;
            }
            double score = projectionScore(rotate(maskImg, a, false));
            if (score > bestScore) {
                bestScore = score;
                bestAngle = a;
            }
        }
        return bestScore > base * 1.02 && Math.abs(bestAngle) >= 0.3 ? bestAngle : 0;
    }

    /** 自动纠偏；用图像边缘平均色填充旋转后的空白区域。 */
    static BufferedImage deskew(BufferedImage img) {
        double angle = deskewAngle(img);
        if (Math.abs(angle) < 0.25) {
            return Pixels.of(img).toImage();
        }
        return rotate(img, angle, false, borderColor(Pixels.of(img)));
    }

    private static double projectionScore(BufferedImage mask) {
        Pixels p = Pixels.of(mask);
        int w = p.width, h = p.height;
        double sum = 0, square = 0;
        for (int y = 0; y < h; y++) {
            long row = 0;
            for (int x = 0; x < w; x++) {
                row += Pixels.r(p.argb[y * w + x]);
            }
            sum += row;
            square += (double) row * row;
        }
        double mean = sum / h;
        return square / h - mean * mean;
    }

    private static int borderColor(Pixels s) {
        long a = 0, r = 0, g = 0, b = 0, n = 0;
        for (int x = 0; x < s.width; x++) {
            a += s.get(x, 0) >>> 24;
            r += Pixels.r(s.get(x, 0));
            g += Pixels.g(s.get(x, 0));
            b += Pixels.b(s.get(x, 0));
            a += s.get(x, s.height - 1) >>> 24;
            r += Pixels.r(s.get(x, s.height - 1));
            g += Pixels.g(s.get(x, s.height - 1));
            b += Pixels.b(s.get(x, s.height - 1));
            n += 2;
        }
        for (int y = 1; y < s.height - 1; y++) {
            a += s.get(0, y) >>> 24;
            r += Pixels.r(s.get(0, y));
            g += Pixels.g(s.get(0, y));
            b += Pixels.b(s.get(0, y));
            a += s.get(s.width - 1, y) >>> 24;
            r += Pixels.r(s.get(s.width - 1, y));
            g += Pixels.g(s.get(s.width - 1, y));
            b += Pixels.b(s.get(s.width - 1, y));
            n += 2;
        }
        return (Pixels.clamp(a / (double) n) << 24)
                | (Pixels.clamp(r / (double) n) << 16)
                | (Pixels.clamp(g / (double) n) << 8)
                | Pixels.clamp(b / (double) n);
    }

    private static void validateQuad(double[] q, String name) {
        if (q == null || q.length != 8) {
            throw new IllegalArgumentException(name + " quad must have 8 values");
        }
        for (double v : q) {
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                throw new IllegalArgumentException(name + " quad contains NaN/Infinity");
            }
        }
    }

    /**
     * 求解从 from 四点映射到 to 四点的单应矩阵，返回 {a,b,c,d,e,f,g,h}。
     * 使用 8x8 线性方程组 + 部分主元高斯消元。
     */
    static double[] homography(double[] from, double[] to) {
        double[][] m = new double[8][9];
        for (int i = 0; i < 4; i++) {
            double x = from[2 * i], y = from[2 * i + 1];
            double u = to[2 * i], v = to[2 * i + 1];
            int r = 2 * i;
            m[r][0] = x;
            m[r][1] = y;
            m[r][2] = 1;
            m[r][6] = -x * u;
            m[r][7] = -y * u;
            m[r][8] = u;
            m[r + 1][3] = x;
            m[r + 1][4] = y;
            m[r + 1][5] = 1;
            m[r + 1][6] = -x * v;
            m[r + 1][7] = -y * v;
            m[r + 1][8] = v;
        }
        for (int col = 0; col < 8; col++) {
            int pivot = col;
            for (int r = col + 1; r < 8; r++) {
                if (Math.abs(m[r][col]) > Math.abs(m[pivot][col])) {
                    pivot = r;
                }
            }
            if (Math.abs(m[pivot][col]) < 1e-12) {
                throw new IllegalArgumentException("degenerate quad: homography is singular");
            }
            double[] tmp = m[col];
            m[col] = m[pivot];
            m[pivot] = tmp;
            double div = m[col][col];
            for (int c = col; c < 9; c++) {
                m[col][c] /= div;
            }
            for (int r = 0; r < 8; r++) {
                if (r == col) {
                    continue;
                }
                double factor = m[r][col];
                if (factor == 0) {
                    continue;
                }
                for (int c = col; c < 9; c++) {
                    m[r][c] -= factor * m[col][c];
                }
            }
        }
        double[] h = new double[8];
        for (int i = 0; i < 8; i++) {
            h[i] = m[i][8];
        }
        return h;
    }

    /** 把任意顺序的四个角点整理为 左上、右上、右下、左下。 */
    static double[] orderQuad(double[] q) {
        validateQuad(q, "corner");
        double cx = (q[0] + q[2] + q[4] + q[6]) / 4;
        double cy = (q[1] + q[3] + q[5] + q[7]) / 4;
        Integer[] idx = {0, 1, 2, 3};
        Arrays.sort(idx, (p, r) -> Double.compare(
                Math.atan2(q[2 * p + 1] - cy, q[2 * p] - cx),
                Math.atan2(q[2 * r + 1] - cy, q[2 * r] - cx)));
        int start = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double s = q[2 * idx[i]] + q[2 * idx[i] + 1];
            if (s < best) {
                best = s;
                start = i;
            }
        }
        double[] out = new double[8];
        for (int i = 0; i < 4; i++) {
            int p = idx[(start + i) % 4];
            out[2 * i] = q[2 * p];
            out[2 * i + 1] = q[2 * p + 1];
        }
        double shoelace = out[0] * (out[3] - out[7])
                + out[2] * (out[5] - out[1])
                + out[4] * (out[7] - out[3])
                + out[6] * (out[1] - out[5]);
        if (shoelace < 0) {
            for (int i = 0; i < 2; i++) {
                double t = out[2 + i];
                out[2 + i] = out[6 + i];
                out[6 + i] = t;
            }
        }
        return out;
    }

    private static double dist(double[] q, int a, int b) {
        double dx = q[2 * a] - q[2 * b];
        double dy = q[2 * a + 1] - q[2 * b + 1];
        return Math.hypot(dx, dy);
    }
}
