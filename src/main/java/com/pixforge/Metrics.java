package com.pixforge;

import java.awt.image.BufferedImage;

/** 图像质量指标：PSNR 与结构化相似度 SSIM。 */
final class Metrics {

    private Metrics() {
    }

    static double psnr(BufferedImage a, BufferedImage b) {
        checkSame(a, b);
        Pixels pa = Pixels.of(a);
        Pixels pb = Pixels.of(b);
        double sum = 0;
        long count = 0;
        for (int i = 0; i < pa.argb.length; i++) {
            int x = pa.argb[i], y = pb.argb[i];
            double dr = Pixels.r(x) - Pixels.r(y);
            double dg = Pixels.g(x) - Pixels.g(y);
            double db = Pixels.b(x) - Pixels.b(y);
            sum += dr * dr + dg * dg + db * db;
            count += 3;
        }
        double mse = count == 0 ? 0 : sum / count;
        if (mse <= 1e-12) {
            return Double.POSITIVE_INFINITY;
        }
        return 10 * Math.log10(255.0 * 255.0 / mse);
    }

    /** 8×8 窗口 SSIM（灰度），图像小于 8 时退化为全局 SSIM。 */
    static double ssim(BufferedImage a, BufferedImage b) {
        checkSame(a, b);
        Pixels pa = Pixels.of(a);
        Pixels pb = Pixels.of(b);
        int w = pa.width, h = pa.height;
        float[] ga = pa.grayFloat();
        float[] gb = pb.grayFloat();
        final double c1 = 6.5025, c2 = 58.5225;
        if (w < 8 || h < 8) {
            return ssimWindow(ga, gb, w, h, 0, 0, w, h, c1, c2);
        }
        int size = 8;
        double sum = 0;
        int windows = 0;
        for (int y = 0; y < h; y += size) {
            int wh = Math.min(size, h - y);
            for (int x = 0; x < w; x += size) {
                int ww = Math.min(size, w - x);
                sum += ssimWindow(ga, gb, w, h, x, y, ww, wh, c1, c2);
                windows++;
            }
        }
        return windows == 0 ? 1 : sum / windows;
    }

    private static double ssimWindow(float[] a, float[] b, int w, int h,
                                     int x0, int y0, int ww, int wh,
                                     double c1, double c2) {
        int n = ww * wh;
        double ma = 0, mb = 0;
        for (int y = y0; y < y0 + wh; y++) {
            int row = y * w;
            for (int x = x0; x < x0 + ww; x++) {
                ma += a[row + x];
                mb += b[row + x];
            }
        }
        ma /= n;
        mb /= n;
        double va = 0, vb = 0, cov = 0;
        for (int y = y0; y < y0 + wh; y++) {
            int row = y * w;
            for (int x = x0; x < x0 + ww; x++) {
                double da = a[row + x] - ma;
                double db = b[row + x] - mb;
                va += da * da;
                vb += db * db;
                cov += da * db;
            }
        }
        va /= n;
        vb /= n;
        cov /= n;
        return ((2 * ma * mb + c1) * (2 * cov + c2))
                / ((ma * ma + mb * mb + c1) * (va + vb + c2));
    }

    private static void checkSame(BufferedImage a, BufferedImage b) {
        if (a == null || b == null) {
            throw new IllegalArgumentException("images must not be null");
        }
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            throw new IllegalArgumentException("images must have the same size");
        }
    }
}
