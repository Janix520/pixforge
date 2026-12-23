package com.pixforge;

import java.awt.image.BufferedImage;

/**
 * 形态学：膨胀、腐蚀、开、闭、形态学梯度、顶帽/底帽。
 * 彩色图按通道分别做 max/min，二值图等价于集合膨胀/腐蚀。
 */
final class Morph {

    private Morph() {
    }

    static BufferedImage dilate(BufferedImage img, int radius) {
        return morph(img, radius, Pix.Shape.RECT, false);
    }

    static BufferedImage dilate(BufferedImage img, int radius, Pix.Shape shape) {
        return morph(img, radius, shape, false);
    }

    static BufferedImage erode(BufferedImage img, int radius) {
        return morph(img, radius, Pix.Shape.RECT, true);
    }

    static BufferedImage erode(BufferedImage img, int radius, Pix.Shape shape) {
        return morph(img, radius, shape, true);
    }

    private static BufferedImage morph(BufferedImage img, int radius, Pix.Shape shape, boolean min) {
        Pixels src = Pixels.of(img);
        if (radius < 1) {
            return src.toImage();
        }
        int w = src.width, h = src.height;
        if (shape == Pix.Shape.RECT) {
            // 方形结构元素可分离：先横向再纵向滑动窗口，O(n) 且大半径也不会生成 r² 偏移。
            return src.hasAlpha() ? rectMorphAlpha(src, radius, min)
                    : rectMorph(src, radius, min);
        }
        radius = Math.min(radius, Math.max(w, h));
        if (radius > 16) {
            throw new IllegalArgumentException("ellipse morphology radius max 16");
        }
        int[] offsets = ellipseOffsets(radius, w, h);
        if (src.hasAlpha()) {
            return alphaMorph(src, offsets, min);
        }
        int[] out = src.argb.clone();
        src.forRows(y -> {
            for (int x = 0; x < w; x++) {
                int vr = min ? 255 : 0, vg = vr, vb = vr;
                for (int o = 0; o < offsets.length; o += 2) {
                    int p = src.argb[src.clampY(y + offsets[o]) * w + src.clampX(x + offsets[o + 1])];
                    int r = Pixels.r(p), g = Pixels.g(p), b = Pixels.b(p);
                    if (min) {
                        if (r < vr) vr = r;
                        if (g < vg) vg = g;
                        if (b < vb) vb = b;
                    } else {
                        if (r > vr) vr = r;
                        if (g > vg) vg = g;
                        if (b > vb) vb = b;
                    }
                }
                int i = y * w + x;
                out[i] = (src.argb[i] & 0xFF000000) | (vr << 16) | (vg << 8) | vb;
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage rectMorph(Pixels src, int radius, boolean min) {
        int w = src.width, h = src.height, n = src.argb.length;
        int[] out = src.argb.clone();
        for (int c = 0; c < 3; c++) {
            int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
            int[] plane = new int[n];
            for (int i = 0; i < n; i++) {
                plane[i] = (src.argb[i] >>> shift) & 0xFF;
            }
            int[] filtered = rectPlane(plane, w, h, radius, min);
            int mask = 0xFF << shift;
            for (int i = 0; i < n; i++) {
                out[i] = (out[i] & ~mask) | (filtered[i] << shift);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage rectMorphAlpha(Pixels src, int radius, boolean min) {
        int w = src.width, h = src.height;
        float[][] planes = Filters.premultiply(src);
        for (int c = 0; c < 4; c++) {
            planes[c] = rectPlane(planes[c], w, h, radius, min);
        }
        return Filters.combine(planes, w, h);
    }

    /** 方形窗口 min/max：行、列各一次单调队列，O(n)。 */
    static int[] rectPlane(int[] p, int w, int h, int radius, boolean min) {
        int[] tmp = new int[p.length];
        int[] out = new int[p.length];
        int[] dq = new int[Math.max(w, h)];
        for (int y = 0; y < h; y++) {
            int base = y * w, head = 0, tail = 0, add = 0;
            for (int x = 0; x < w; x++) {
                int upto = Math.min(w - 1, x + radius);
                while (add <= upto) {
                    int v = p[base + add];
                    while (tail > head && (min ? p[base + dq[tail - 1]] >= v
                            : p[base + dq[tail - 1]] <= v)) {
                        tail--;
                    }
                    dq[tail++] = add++;
                }
                while (head < tail && dq[head] < x - radius) {
                    head++;
                }
                tmp[base + x] = p[base + dq[head]];
            }
        }
        for (int x = 0; x < w; x++) {
            int head = 0, tail = 0, add = 0;
            for (int y = 0; y < h; y++) {
                int upto = Math.min(h - 1, y + radius);
                while (add <= upto) {
                    int v = tmp[add * w + x];
                    while (tail > head && (min ? tmp[dq[tail - 1] * w + x] >= v
                            : tmp[dq[tail - 1] * w + x] <= v)) {
                        tail--;
                    }
                    dq[tail++] = add++;
                }
                while (head < tail && dq[head] < y - radius) {
                    head++;
                }
                out[y * w + x] = tmp[dq[head] * w + x];
            }
        }
        return out;
    }

    static float[] rectPlane(float[] p, int w, int h, int radius, boolean min) {
        float[] tmp = new float[p.length];
        float[] out = new float[p.length];
        int[] dq = new int[Math.max(w, h)];
        for (int y = 0; y < h; y++) {
            int base = y * w, head = 0, tail = 0, add = 0;
            for (int x = 0; x < w; x++) {
                int upto = Math.min(w - 1, x + radius);
                while (add <= upto) {
                    float v = p[base + add];
                    while (tail > head && (min ? p[base + dq[tail - 1]] >= v
                            : p[base + dq[tail - 1]] <= v)) {
                        tail--;
                    }
                    dq[tail++] = add++;
                }
                while (head < tail && dq[head] < x - radius) {
                    head++;
                }
                tmp[base + x] = p[base + dq[head]];
            }
        }
        for (int x = 0; x < w; x++) {
            int head = 0, tail = 0, add = 0;
            for (int y = 0; y < h; y++) {
                int upto = Math.min(h - 1, y + radius);
                while (add <= upto) {
                    float v = tmp[add * w + x];
                    while (tail > head && (min ? tmp[dq[tail - 1] * w + x] >= v
                            : tmp[dq[tail - 1] * w + x] <= v)) {
                        tail--;
                    }
                    dq[tail++] = add++;
                }
                while (head < tail && dq[head] < y - radius) {
                    head++;
                }
                out[y * w + x] = tmp[dq[head] * w + x];
            }
        }
        return out;
    }

    /** 透明图：在预乘 Alpha 四平面上做 min/max，避免透明像素 RGB 污染。 */
    private static BufferedImage alphaMorph(Pixels s, int[] offsets, boolean min) {
        int w = s.width, h = s.height, n = s.argb.length;
        float[][] planes = Filters.premultiply(s);
        float[][] result = new float[4][n];
        s.forRows(y -> {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                for (int c = 0; c < 4; c++) {
                    float best = min ? 255f : 0f;
                    for (int o = 0; o < offsets.length; o += 2) {
                        int j = s.clampY(y + offsets[o]) * w + s.clampX(x + offsets[o + 1]);
                        float v = planes[c][j];
                        if (min ? v < best : v > best) {
                            best = v;
                        }
                    }
                    result[c][i] = best;
                }
            }
        });
        return Filters.combine(result, w, h);
    }

    private static int[] ellipseOffsets(int radius, int w, int h) {
        int rx = Math.min(radius, Math.max(0, w - 1));
        int ry = Math.min(radius, Math.max(0, h - 1));
        int count = 0;
        long r2 = (long) radius * radius;
        for (int dy = -ry; dy <= ry; dy++) {
            for (int dx = -rx; dx <= rx; dx++) {
                if ((long) dx * dx + (long) dy * dy <= r2 || (dx == 0 && dy == 0)) {
                    count++;
                }
            }
        }
        int[] out = new int[count * 2];
        int p = 0;
        for (int dy = -ry; dy <= ry; dy++) {
            for (int dx = -rx; dx <= rx; dx++) {
                if ((long) dx * dx + (long) dy * dy <= r2 || (dx == 0 && dy == 0)) {
                    out[p++] = dy;
                    out[p++] = dx;
                }
            }
        }
        return out;
    }

    static BufferedImage open(BufferedImage img, int radius) {
        return dilate(erode(img, radius), radius);
    }

    static BufferedImage close(BufferedImage img, int radius) {
        return erode(dilate(img, radius), radius);
    }

    static BufferedImage gradient(BufferedImage img, int radius) {
        return PointOps.absDiff(dilate(img, radius), erode(img, radius));
    }

    static BufferedImage topHat(BufferedImage img, int radius) {
        return PointOps.subtract(img, open(img, radius));
    }

    static BufferedImage blackHat(BufferedImage img, int radius) {
        return PointOps.subtract(close(img, radius), img);
    }

    /** Zhang-Suen 细化：输入灰度 <=128 视为前景（深色），输出单像素骨架。 */
    static BufferedImage skeletonize(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] gray = s.grayArray();
        boolean[] fg = new boolean[gray.length];
        for (int i = 0; i < gray.length; i++) {
            fg[i] = gray[i] <= 128;
        }
        while (true) {
            boolean first = thinningStep(fg, w, h, true);
            boolean second = thinningStep(fg, w, h, false);
            if (!first && !second) {
                break;
            }
        }
        int[] out = new int[gray.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = fg[i] ? 0xFF000000 : 0xFFFFFFFF;
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static boolean thinningStep(boolean[] fg, int w, int h, boolean phase1) {
        boolean[] remove = new boolean[fg.length];
        boolean any = false;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (!fg[i]) {
                    continue;
                }
                boolean p2 = at(fg, w, h, x, y - 1);
                boolean p3 = at(fg, w, h, x + 1, y - 1);
                boolean p4 = at(fg, w, h, x + 1, y);
                boolean p5 = at(fg, w, h, x + 1, y + 1);
                boolean p6 = at(fg, w, h, x, y + 1);
                boolean p7 = at(fg, w, h, x - 1, y + 1);
                boolean p8 = at(fg, w, h, x - 1, y);
                boolean p9 = at(fg, w, h, x - 1, y - 1);
                int b = b(p2) + b(p3) + b(p4) + b(p5) + b(p6) + b(p7) + b(p8) + b(p9);
                if (b < 2 || b > 6 || transitions(p2, p3, p4, p5, p6, p7, p8, p9) != 1) {
                    continue;
                }
                if (phase1) {
                    if (p2 && p4 && p6 || p4 && p6 && p8) {
                        continue;
                    }
                } else {
                    if (p2 && p4 && p8 || p2 && p6 && p8) {
                        continue;
                    }
                }
                remove[i] = true;
                any = true;
            }
        }
        if (any) {
            for (int i = 0; i < fg.length; i++) {
                if (remove[i]) {
                    fg[i] = false;
                }
            }
        }
        return any;
    }

    private static boolean at(boolean[] fg, int w, int h, int x, int y) {
        return x >= 0 && x < w && y >= 0 && y < h && fg[y * w + x];
    }

    private static int b(boolean v) {
        return v ? 1 : 0;
    }

    private static int transitions(boolean p2, boolean p3, boolean p4, boolean p5,
                                   boolean p6, boolean p7, boolean p8, boolean p9) {
        boolean[] seq = {p2, p3, p4, p5, p6, p7, p8, p9, p2};
        int count = 0;
        for (int i = 0; i < 8; i++) {
            if (!seq[i] && seq[i + 1]) {
                count++;
            }
        }
        return count;
    }
}
