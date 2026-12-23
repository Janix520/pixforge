package com.pixforge;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.stream.IntStream;

/**
 * 图像像素的内部表示：一个行优先的 ARGB int 数组。
 * <p>
 * 所有算法都围绕这个结构工作，避免逐像素调用 {@code getRGB/setRGB} 带来的巨大开销。
 */
final class Pixels {

    final int width;
    final int height;
    final int[] argb;

    Pixels(int width, int height, int[] argb) {
        this.width = width;
        this.height = height;
        this.argb = argb;
    }

    static Pixels of(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        int[] data;
        int type = img.getType();
        if (type == BufferedImage.TYPE_INT_ARGB || type == BufferedImage.TYPE_INT_RGB) {
            var raster = img.getRaster();
            int[] raw = ((DataBufferInt) raster.getDataBuffer()).getData();
            // 子图共享父图 DataBuffer；TYPE_INT_RGB 的原始高位是 0，需要补成不透明。
            if (raw.length != w * h || raster.getSampleModelTranslateX() != 0
                    || raster.getSampleModelTranslateY() != 0) {
                data = img.getRGB(0, 0, w, h, null, 0, w);
            } else {
                data = raw.clone();
                if (type == BufferedImage.TYPE_INT_RGB) {
                    for (int i = 0; i < data.length; i++) {
                        data[i] |= 0xFF000000;
                    }
                }
            }
        } else {
            data = img.getRGB(0, 0, w, h, null, 0, w);
        }
        return Pixels.of(w, h, data);
    }

    static Pixels of(int width, int height, int[] argb) {
        if (width < 1 || height < 1 || argb == null
                || (long) width * height != argb.length) {
            throw new IllegalArgumentException("invalid pixel buffer: " + width + "x" + height);
        }
        return new Pixels(width, height, argb);
    }

    /** 校验输出尺寸，避免 width*height 溢出或负数分配。 */
    static void checkSize(int width, int height) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("size must be positive: " + width + "x" + height);
        }
        if ((long) width * height > Integer.MAX_VALUE - 8L) {
            throw new IllegalArgumentException("image too large: " + width + "x" + height);
        }
    }

    BufferedImage toImage() {
        boolean opaque = true;
        for (int p : argb) {
            if ((p >>> 24) != 0xFF) {
                opaque = false;
                break;
            }
        }
        BufferedImage out = new BufferedImage(width, height,
                opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        int[] dst = ((DataBufferInt) out.getRaster().getDataBuffer()).getData();
        System.arraycopy(argb, 0, dst, 0, argb.length);
        return out;
    }

    int idx(int x, int y) {
        return y * width + x;
    }

    int get(int x, int y) {
        return argb[y * width + x];
    }

    static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    static int clamp(double v) {
        return v <= 0 ? 0 : (v >= 255 ? 255 : (int) Math.round(v));
    }

    int clampX(int x) {
        return x < 0 ? 0 : (x >= width ? width - 1 : x);
    }

    int clampY(int y) {
        return y < 0 ? 0 : (y >= height ? height - 1 : y);
    }

    /** 按行并行执行；小图串行，避免线程调度开销。 */
    void forRows(java.util.function.IntConsumer rowTask) {
        if ((long) width * height < 1 << 16) {
            for (int y = 0; y < height; y++) {
                rowTask.accept(y);
            }
        } else {
            IntStream.range(0, height).parallel().forEach(rowTask);
        }
    }

    static int r(int p) {
        return (p >>> 16) & 0xFF;
    }

    static int g(int p) {
        return (p >>> 8) & 0xFF;
    }

    static int b(int p) {
        return p & 0xFF;
    }

    static int rgb(int r, int g, int b) {
        return 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    static int gray(int r, int g, int b) {
        // Rec.601 亮度，整数系数 77+150+29 = 256
        return (r * 77 + g * 150 + b * 29) >>> 8;
    }

    /** 提取每像素灰度（0..255）。 */
    int[] grayArray() {
        int[] out = new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int p = argb[i];
            out[i] = gray(r(p), g(p), b(p));
        }
        return out;
    }

    /** 提取灰度浮点平面，供卷积类算法使用。 */
    float[] grayFloat() {
        float[] out = new float[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int p = argb[i];
            out[i] = gray(r(p), g(p), b(p));
        }
        return out;
    }

    /**
     * 以双线性插值在浮点坐标处采样，坐标单位是像素中心。
     * 越界坐标会被钳制到图像内部。
     */
    int sampleBilinear(double fx, double fy) {
        double cx = fx < 0 ? 0 : (fx > width - 1 ? width - 1 : fx);
        double cy = fy < 0 ? 0 : (fy > height - 1 ? height - 1 : fy);
        int x0 = (int) cx;
        int y0 = (int) cy;
        int x1 = x0 + 1 < width ? x0 + 1 : x0;
        int y1 = y0 + 1 < height ? y0 + 1 : y0;
        double dx = cx - x0;
        double dy = cy - y0;

        int p00 = argb[y0 * width + x0];
        int p10 = argb[y0 * width + x1];
        int p01 = argb[y1 * width + x0];
        int p11 = argb[y1 * width + x1];

        int a = bilinear((p00 >>> 24), (p10 >>> 24), (p01 >>> 24), (p11 >>> 24), dx, dy);
        int r = bilinear(r(p00), r(p10), r(p01), r(p11), dx, dy);
        int g = bilinear(g(p00), g(p10), g(p01), g(p11), dx, dy);
        int b = bilinear(b(p00), b(p10), b(p01), b(p11), dx, dy);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * 预乘 Alpha 的双线性采样：透明像素的 RGB 不参与颜色混合，避免边缘发黑/串色。
     * 坐标语义与 {@link #sampleBilinear(double, double)} 一致。
     */
    int sampleBilinearRgba(double fx, double fy) {
        double cx = fx < 0 ? 0 : (fx > width - 1 ? width - 1 : fx);
        double cy = fy < 0 ? 0 : (fy > height - 1 ? height - 1 : fy);
        int x0 = (int) cx;
        int y0 = (int) cy;
        int x1 = x0 + 1 < width ? x0 + 1 : x0;
        int y1 = y0 + 1 < height ? y0 + 1 : y0;
        double dx = cx - x0;
        double dy = cy - y0;
        int p00 = argb[y0 * width + x0];
        int p10 = argb[y0 * width + x1];
        int p01 = argb[y1 * width + x0];
        int p11 = argb[y1 * width + x1];

        double a00 = (p00 >>> 24) / 255.0, a10 = (p10 >>> 24) / 255.0;
        double a01 = (p01 >>> 24) / 255.0, a11 = (p11 >>> 24) / 255.0;
        double a = bilinear(a00, a10, a01, a11, dx, dy);
        if (a <= 1e-9) {
            return 0;
        }
        double r = bilinear(Pixels.r(p00) * a00, Pixels.r(p10) * a10,
                Pixels.r(p01) * a01, Pixels.r(p11) * a11, dx, dy);
        double g = bilinear(Pixels.g(p00) * a00, Pixels.g(p10) * a10,
                Pixels.g(p01) * a01, Pixels.g(p11) * a11, dx, dy);
        double b = bilinear(Pixels.b(p00) * a00, Pixels.b(p10) * a10,
                Pixels.b(p01) * a01, Pixels.b(p11) * a11, dx, dy);
        return (clamp(a * 255.0) << 24) | (clamp(r / a) << 16)
                | (clamp(g / a) << 8) | clamp(b / a);
    }

    private static double bilinear(double v00, double v10, double v01, double v11,
                                   double dx, double dy) {
        double top = v00 + (v10 - v00) * dx;
        double bottom = v01 + (v11 - v01) * dx;
        return top + (bottom - top) * dy;
    }

    private static int bilinear(int v00, int v10, int v01, int v11, double dx, double dy) {
        return clamp(bilinear((double) v00, v10, v01, v11, dx, dy));
    }

    /** 最近邻采样，同样钳制越界坐标。 */
    int sampleNearest(double fx, double fy) {
        int x = (int) Math.round(fx);
        int y = (int) Math.round(fy);
        return argb[clampY(y) * width + clampX(x)];
    }

    Pixels copy() {
        return new Pixels(width, height, argb.clone());
    }

    /** 是否存在非不透明像素。 */
    boolean hasAlpha() {
        for (int p : argb) {
            if ((p >>> 24) != 0xFF) {
                return true;
            }
        }
        return false;
    }

    /** RGB 预乘 Alpha；alpha 不变。 */
    static int premultiply(int p) {
        int a = p >>> 24;
        if (a == 0xFF) {
            return p;
        }
        if (a == 0) {
            return 0;
        }
        int r = (r(p) * a + 127) / 255;
        int g = (g(p) * a + 127) / 255;
        int b = (b(p) * a + 127) / 255;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** 反预乘；alpha 不变。 */
    static int unpremultiply(int p) {
        int a = p >>> 24;
        if (a == 0) {
            return 0;
        }
        if (a == 0xFF) {
            return p;
        }
        int r = Math.min(255, (r(p) * 255 + (a >> 1)) / a);
        int g = Math.min(255, (g(p) * 255 + (a >> 1)) / a);
        int b = Math.min(255, (b(p) * 255 + (a >> 1)) / a);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
