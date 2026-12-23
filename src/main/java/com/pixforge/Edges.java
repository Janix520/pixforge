package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * 边缘检测：Sobel、Prewitt、Laplacian 与完整 Canny（高斯、梯度、
 * 非极大值抑制、双阈值、滞后连接）。输入彩色图会先转灰度。
 */
final class Edges {

    private Edges() {
    }

    private static final int[] SOBEL_X = {-1, 0, 1, -2, 0, 2, -1, 0, 1};
    private static final int[] SOBEL_Y = {-1, -2, -1, 0, 0, 0, 1, 2, 1};
    private static final int[] PREWITT_X = {-1, 0, 1, -1, 0, 1, -1, 0, 1};
    private static final int[] PREWITT_Y = {-1, -1, -1, 0, 0, 0, 1, 1, 1};

    static BufferedImage sobel(BufferedImage img) {
        return magnitude(img, SOBEL_X, SOBEL_Y);
    }

    static BufferedImage prewitt(BufferedImage img) {
        return magnitude(img, PREWITT_X, PREWITT_Y);
    }

    private static BufferedImage magnitude(BufferedImage img, int[] kx, int[] ky) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] gray = s.grayFloat();
        int[] out = new int[gray.length];
        s.forRows(y -> {
            for (int x = 0; x < w; x++) {
                double gx = 0, gy = 0;
                int i = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    int row = s.clampY(y + dy) * w;
                    for (int dx = -1; dx <= 1; dx++) {
                        float v = gray[row + s.clampX(x + dx)];
                        gx += v * kx[i];
                        gy += v * ky[i];
                        i++;
                    }
                }
                int v = Pixels.clamp(Math.hypot(gx, gy));
                out[y * w + x] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    /** 拉普拉斯边缘（绝对值）。 */
    static BufferedImage laplacian(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] gray = s.grayFloat();
        int[] out = new int[gray.length];
        s.forRows(y -> {
            for (int x = 0; x < w; x++) {
                double v = -4.0 * gray[y * w + x]
                        + gray[s.clampY(y - 1) * w + x]
                        + gray[s.clampY(y + 1) * w + x]
                        + gray[y * w + s.clampX(x - 1)]
                        + gray[y * w + s.clampX(x + 1)];
                int c = Pixels.clamp(Math.abs(v));
                out[y * w + x] = 0xFF000000 | (c << 16) | (c << 8) | c;
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    static BufferedImage canny(BufferedImage img) {
        return canny(img, 50, 150);
    }

    static BufferedImage canny(BufferedImage img, double low, double high) {
        if (low < 0 || high <= 0 || low > high) {
            throw new IllegalArgumentException("canny thresholds must satisfy 0 <= low <= high");
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height, n = w * h;
        float[] gray = Filters.blurPlane(s.grayFloat(), w, h, 1.4);

        float[] gx = new float[n];
        float[] gy = new float[n];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                double sx = 0, sy = 0;
                int i = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    int row = Filters.clampIndex(y + dy, h) * w;
                    for (int dx = -1; dx <= 1; dx++) {
                        float v = gray[row + Filters.clampIndex(x + dx, w)];
                        sx += v * SOBEL_X[i];
                        sy += v * SOBEL_Y[i];
                        i++;
                    }
                }
                gx[y * w + x] = (float) sx;
                gy[y * w + x] = (float) sy;
            }
        });

        float[] mag = new float[n];
        double max = 0;
        for (int i = 0; i < n; i++) {
            mag[i] = (float) Math.hypot(gx[i], gy[i]);
            if (mag[i] > max) {
                max = mag[i];
            }
        }
        if (max <= 0) {
            int[] out = new int[n];
            Arrays.fill(out, 0xFF000000);
            return Pixels.of(w, h, out).toImage();
        }
        float scale = (float) (255.0 / max);
        int[] dir = new int[n];
        for (int i = 0; i < n; i++) {
            double angle = Math.toDegrees(Math.atan2(gy[i], gx[i]));
            if (angle < 0) {
                angle += 180;
            } else if (angle >= 180) {
                angle -= 180;   // atan2 在 gy=0、gx<0 时会返回 +180°
            }
            dir[i] = angle < 22.5 ? 0 : (angle < 67.5 ? 1 : (angle < 112.5 ? 2 : 3));
        }

        float[] nms = new float[n];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float v = mag[i];
                int a, b;
                switch (dir[i]) {
                    case 0 -> {
                        a = x > 0 ? i - 1 : i;
                        b = x + 1 < w ? i + 1 : i;
                    }
                    case 1 -> {
                        a = (x + 1 < w && y + 1 < h) ? i + w + 1 : i;
                        b = (x > 0 && y > 0) ? i - w - 1 : i;
                    }
                    case 2 -> {
                        a = y > 0 ? i - w : i;
                        b = y + 1 < h ? i + w : i;
                    }
                    default -> {
                        a = (x + 1 < w && y > 0) ? i - w + 1 : i;
                        b = (x > 0 && y + 1 < h) ? i + w - 1 : i;
                    }
                }
                nms[i] = (v >= mag[a] && v > mag[b]) || (v > mag[a] && v >= mag[b]) ? v * scale : 0;
            }
        });

        boolean[] edge = new boolean[n];
        int[] stack = new int[n];
        int top = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (nms[i] > high) {
                    edge[i] = true;
                    stack[top++] = i;
                }
            }
        }
        while (top > 0) {
            int i = stack[--top];
            int x = i % w, y = i / w;
            for (int dy = -1; dy <= 1; dy++) {
                int ny = y + dy;
                if (ny < 0 || ny >= h) continue;
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx;
                    if (nx < 0 || nx >= w) continue;
                    int j = ny * w + nx;
                    if (!edge[j] && nms[j] > low) {
                        edge[j] = true;
                        stack[top++] = j;
                    }
                }
            }
        }

        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = edge[i] ? 0xFFFFFFFF : 0xFF000000;
        }
        return Pixels.of(w, h, out).toImage();
    }
}
