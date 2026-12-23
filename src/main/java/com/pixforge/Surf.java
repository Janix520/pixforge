package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 纯 Java SURF：积分图、盒式 Hessian、尺度空间极值、Haar 小波方向与 64 维描述子。
 * <p>
 * 这是轻量实现：不做亚像素插值，尺度层按几何级数取样；默认长边缩到 1024 以内，
 * 返回坐标会映射回原图。适合与 {@link Sift} 二选一使用。
 */
public final class Surf {

    /** 描述子布局版本。 */
    public static final int DESCRIPTOR_VERSION = 1;

    private Surf() {
    }

    public record KeyPoint(double x, double y, double scale, double angle, double response, int octave) {
    }

    /** 64 维描述子（4×4 子区域 × 4 个 Haar 响应），已做 L2 归一化。 */
    public record Descriptor(KeyPoint keyPoint, float[] vector) {
    }

    public record Match(int queryIndex, int trainIndex, double distance) {
    }

    private static final int OCTAVES = 4;
    private static final int LAYERS = 4;
    private static final int[][] LOBES = {
            {3, 4, 5, 6},
            {6, 8, 10, 12},
            {12, 16, 20, 24},
            {24, 32, 40, 48}
    };
    private static final int ORIENT_BINS = 36;
    private static final int MAX_FEATURES = 800;
    private static final double HESSIAN_THRESHOLD = 5e-4;

    public static List<KeyPoint> detect(BufferedImage img) {
        return detect(img, 1024, HESSIAN_THRESHOLD);
    }

    public static List<KeyPoint> detect(BufferedImage img, int maxSize) {
        return detect(img, maxSize, HESSIAN_THRESHOLD);
    }

    public static List<KeyPoint> detect(BufferedImage img, int maxSize, double hessianThreshold) {
        if (img == null) {
            return List.of();
        }
        Analysis a = analyze(img, maxSize, MAX_FEATURES, hessianThreshold);
        List<KeyPoint> out = new ArrayList<>(a.raw.size());
        for (RawKey r : a.raw) {
            out.add(new KeyPoint(r.x * a.baseToOriginal, r.y * a.baseToOriginal,
                    r.lobe * a.baseToOriginal, r.angle, r.response, r.octave));
        }
        return out;
    }

    public static List<Descriptor> descriptors(BufferedImage img) {
        return descriptors(img, 1024, MAX_FEATURES, HESSIAN_THRESHOLD);
    }

    public static List<Descriptor> descriptors(BufferedImage img, int maxSize, int maxFeatures) {
        return descriptors(img, maxSize, maxFeatures, HESSIAN_THRESHOLD);
    }

    public static List<Descriptor> descriptors(BufferedImage img, int maxSize, int maxFeatures,
                                               double hessianThreshold) {
        if (img == null) {
            return List.of();
        }
        if (maxFeatures < 1) {
            throw new IllegalArgumentException("maxFeatures must be >= 1");
        }
        Analysis a = analyze(img, maxSize, maxFeatures, hessianThreshold);
        List<Descriptor> out = new ArrayList<>(Math.min(maxFeatures, a.raw.size()));
        for (int i = 0; i < a.raw.size() && i < maxFeatures; i++) {
            RawKey r = a.raw.get(i);
            float[] vec = describe(a.integral, r);
            out.add(new Descriptor(new KeyPoint(r.x * a.baseToOriginal,
                    r.y * a.baseToOriginal, r.lobe * a.baseToOriginal,
                    r.angle, r.response, r.octave), vec));
        }
        return out;
    }

    public static double distance(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            throw new IllegalArgumentException("descriptors must have the same length");
        }
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            double d = a[i] - b[i];
            sum += d * d;
        }
        return Math.sqrt(sum);
    }

    public static List<Match> match(List<Descriptor> query, List<Descriptor> train) {
        return match(query, train, 0.8);
    }

    public static List<Match> match(List<Descriptor> query, List<Descriptor> train, double ratio) {
        if (!Double.isFinite(ratio)) {
            throw new IllegalArgumentException("ratio must be finite");
        }
        if (query == null || train == null || train.isEmpty()) {
            return List.of();
        }
        List<Match> out = new ArrayList<>();
        for (int i = 0; i < query.size(); i++) {
            double best = Double.MAX_VALUE, second = Double.MAX_VALUE;
            int bestIndex = -1;
            for (int j = 0; j < train.size(); j++) {
                double d = distance(query.get(i).vector(), train.get(j).vector());
                if (d < best) {
                    second = best;
                    best = d;
                    bestIndex = j;
                } else if (d < second) {
                    second = d;
                }
            }
            if (bestIndex >= 0 && (ratio <= 0 || second == Double.MAX_VALUE
                    || best < ratio * second)) {
                out.add(new Match(i, bestIndex, best));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 内部

    private static final class Integral {
        final int width;
        final int height;
        final double[] sum;

        Integral(float[] img, int width, int height) {
            this.width = width;
            this.height = height;
            int stride = width + 1;
            sum = new double[stride * (height + 1)];
            for (int y = 0; y < height; y++) {
                double row = 0;
                for (int x = 0; x < width; x++) {
                    row += img[y * width + x];
                    sum[(y + 1) * stride + x + 1] = sum[y * stride + x + 1] + row;
                }
            }
        }

        double box(int x0, int y0, int x1, int y1) {
            if (x0 < 0) {
                x0 = 0;
            }
            if (y0 < 0) {
                y0 = 0;
            }
            if (x1 > width) {
                x1 = width;
            }
            if (y1 > height) {
                y1 = height;
            }
            if (x1 <= x0 || y1 <= y0) {
                return 0;
            }
            int stride = width + 1;
            return sum[y1 * stride + x1] - sum[y0 * stride + x1]
                    - sum[y1 * stride + x0] + sum[y0 * stride + x0];
        }

        double mean(int x0, int y0, int x1, int y1) {
            if (x0 < 0) {
                x0 = 0;
            }
            if (y0 < 0) {
                y0 = 0;
            }
            if (x1 > width) {
                x1 = width;
            }
            if (y1 > height) {
                y1 = height;
            }
            int area = (x1 - x0) * (y1 - y0);
            return area <= 0 ? 0 : box(x0, y0, x1, y1) / area;
        }
    }

    private static final class RawKey {
        final double x;
        final double y;
        final int lobe;
        final int octave;
        final double angle;
        final double response;

        RawKey(double x, double y, int lobe, int octave, double angle, double response) {
            this.x = x;
            this.y = y;
            this.lobe = lobe;
            this.octave = octave;
            this.angle = angle;
            this.response = response;
        }
    }

    private static final class Analysis {
        final Integral integral;
        final List<RawKey> raw;
        final double baseToOriginal;

        Analysis(Integral integral, List<RawKey> raw, double baseToOriginal) {
            this.integral = integral;
            this.raw = raw;
            this.baseToOriginal = baseToOriginal;
        }
    }

    private static Analysis analyze(BufferedImage img, int maxSize, int maxFeatures,
                                    double hessianThreshold) {
        if (maxSize < 0) {
            throw new IllegalArgumentException("maxSize must be >= 0");
        }
        if (maxFeatures < 1) {
            throw new IllegalArgumentException("maxFeatures must be >= 1");
        }
        if (!Double.isFinite(hessianThreshold) || hessianThreshold < 0) {
            throw new IllegalArgumentException("hessianThreshold must be finite and >= 0");
        }
        int w0 = img.getWidth(), h0 = img.getHeight();
        double down = 1.0;
        if (maxSize > 0 && Math.max(w0, h0) > maxSize) {
            down = Math.max(w0, h0) / (double) maxSize;
        }
        int w = Math.max(1, (int) Math.round(w0 / down));
        int h = Math.max(1, (int) Math.round(h0 / down));
        BufferedImage scaled = (w == w0 && h == h0) ? img
                : Pix.resize(img, w, h, Pix.Interpolation.AREA);
        float[] gray = Pixels.of(scaled).grayFloat();
        for (int i = 0; i < gray.length; i++) {
            gray[i] /= 255f;
        }
        Integral ii = new Integral(gray, w, h);
        List<RawKey> keys = new ArrayList<>();
        for (int o = 0; o < OCTAVES; o++) {
            int[] lobes = LOBES[o];
            float[][] resp = new float[LAYERS][];
            for (int i = 0; i < LAYERS; i++) {
                resp[i] = hessian(ii, w, h, lobes[i]);
            }
            for (int i = 1; i < LAYERS - 1; i++) {
                int lobe = lobes[i];
                int margin = 2 * lobe + 2;
                if (w <= 2 * margin || h <= 2 * margin) {
                    continue;
                }
                for (int y = margin; y < h - margin; y++) {
                    for (int x = margin; x < w - margin; x++) {
                        int idx = y * w + x;
                        float v = resp[i][idx];
                        if (Math.abs(v) < hessianThreshold) {
                            continue;
                        }
                        boolean isMax = true, isMin = true;
                        for (int ds = -1; ds <= 1 && (isMax || isMin); ds++) {
                            float[] plane = resp[i + ds];
                            for (int dy = -1; dy <= 1; dy++) {
                                int row = (y + dy) * w + x;
                                for (int dx = -1; dx <= 1; dx++) {
                                    if (ds == 0 && dy == 0 && dx == 0) {
                                        continue;
                                    }
                                    float nv = plane[row + dx];
                                    if (nv >= v) {
                                        isMax = false;
                                    }
                                    if (nv <= v) {
                                        isMin = false;
                                    }
                                }
                            }
                        }
                        if (!isMax && !isMin) {
                            continue;
                        }
                        double angle = orientation(ii, x, y, lobe);
                        keys.add(new RawKey(x, y, lobe, o, angle, Math.abs(v)));
                    }
                }
            }
        }
        keys.sort(Comparator.comparingDouble((RawKey k) -> k.response).reversed());
        if (keys.size() > maxFeatures) {
            keys = new ArrayList<>(keys.subList(0, maxFeatures));
        }
        return new Analysis(ii, keys, down);
    }

    private static float[] hessian(Integral ii, int w, int h, int lobe) {
        float[] out = new float[w * h];
        int band = Math.max(1, lobe / 3);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double dxx = ii.mean(x - lobe, y - lobe, x + lobe + 1, y + lobe + 1)
                        - 3 * ii.mean(x - lobe, y - band, x + lobe + 1, y + band + 1);
                double dyy = ii.mean(x - lobe, y - lobe, x + lobe + 1, y + lobe + 1)
                        - 3 * ii.mean(x - band, y - lobe, x + band + 1, y + lobe + 1);
                double dxy = ii.mean(x - lobe, y - lobe, x, y)
                        + ii.mean(x, y, x + lobe, y + lobe)
                        - ii.mean(x, y - lobe, x + lobe, y)
                        - ii.mean(x - lobe, y, x, y + lobe);
                out[y * w + x] = (float) (dxx * dyy - 0.81 * dxy * dxy);
            }
        }
        return out;
    }

    /** 36 bin Haar 方向直方图，返回 0..2π 的主方向。 */
    private static double orientation(Integral ii, int cx, int cy, int lobe) {
        double radius = 6.0 * lobe;
        int ir = (int) Math.ceil(radius);
        int step = Math.max(1, lobe / 2);
        double[] hist = new double[ORIENT_BINS];
        double sigma = 2.5 * lobe;
        for (int oy = -ir; oy <= ir; oy += step) {
            for (int ox = -ir; ox <= ir; ox += step) {
                double dist2 = ox * ox + oy * oy;
                if (dist2 > radius * radius) {
                    continue;
                }
                double[] d = haar(ii, cx + ox, cy + oy, lobe);
                double mag = Math.hypot(d[0], d[1]);
                if (mag < 1e-12) {
                    continue;
                }
                double angle = Math.atan2(d[1], d[0]);
                if (angle < 0) {
                    angle += 2 * Math.PI;
                }
                int bin = (int) Math.floor(angle / (2 * Math.PI) * ORIENT_BINS) % ORIENT_BINS;
                hist[bin] += mag * Math.exp(-dist2 / (2 * sigma * sigma));
            }
        }
        for (int pass = 0; pass < 3; pass++) {
            double[] smooth = new double[ORIENT_BINS];
            for (int i = 0; i < ORIENT_BINS; i++) {
                smooth[i] = (hist[(i + ORIENT_BINS - 1) % ORIENT_BINS] + hist[i]
                        + hist[(i + 1) % ORIENT_BINS]) / 3.0;
            }
            hist = smooth;
        }
        int window = 6;
        double best = -1;
        int bestStart = 0;
        for (int i = 0; i < ORIENT_BINS; i++) {
            double sum = 0;
            for (int k = 0; k < window; k++) {
                sum += hist[(i + k) % ORIENT_BINS];
            }
            if (sum > best) {
                best = sum;
                bestStart = i;
            }
        }
        double angle = (bestStart + window / 2.0) / ORIENT_BINS * 2 * Math.PI;
        return angle >= 2 * Math.PI ? angle - 2 * Math.PI : angle;
    }

    /** Haar 小波响应：dx 为右半减左半，dy 为下半减上半，窗口 2×2 lobe。 */
    private static double[] haar(Integral ii, int x, int y, int lobe) {
        double dx = ii.mean(x, y - lobe, x + lobe, y + lobe)
                - ii.mean(x - lobe, y - lobe, x, y + lobe);
        double dy = ii.mean(x - lobe, y, x + lobe, y + lobe)
                - ii.mean(x - lobe, y - lobe, x + lobe, y);
        return new double[]{dx, dy};
    }

    private static float[] describe(Integral ii, RawKey r) {
        int lobe = r.lobe;
        double cos = Math.cos(r.angle), sin = Math.sin(r.angle);
        double half = 10.0 * lobe;
        float[] vec = new float[64];
        for (int sy = 0; sy < 4; sy++) {
            for (int sx = 0; sx < 4; sx++) {
                double sumDx = 0, sumDy = 0, sumAbsDx = 0, sumAbsDy = 0;
                for (int iy = 0; iy < 5; iy++) {
                    for (int ix = 0; ix < 5; ix++) {
                        double px = ((sx + (ix + 0.5) / 5.0) / 4.0 - 0.5) * 2 * half;
                        double py = ((sy + (iy + 0.5) / 5.0) / 4.0 - 0.5) * 2 * half;
                        double rx = px * cos - py * sin;
                        double ry = px * sin + py * cos;
                        double[] d = haar(ii, (int) Math.round(r.x + rx),
                                (int) Math.round(r.y + ry), lobe);
                        double rdx = d[0] * cos + d[1] * sin;
                        double rdy = -d[0] * sin + d[1] * cos;
                        double wgt = Math.exp(-(px * px + py * py) / (2 * (0.5 * half) * (0.5 * half)));
                        sumDx += rdx * wgt;
                        sumDy += rdy * wgt;
                        sumAbsDx += Math.abs(rdx) * wgt;
                        sumAbsDy += Math.abs(rdy) * wgt;
                    }
                }
                int base = (sy * 4 + sx) * 4;
                vec[base] = (float) sumDx;
                vec[base + 1] = (float) sumDy;
                vec[base + 2] = (float) sumAbsDx;
                vec[base + 3] = (float) sumAbsDy;
            }
        }
        double norm = 0;
        for (float v : vec) {
            norm += v * v;
        }
        norm = Math.sqrt(norm);
        if (norm > 1e-12) {
            for (int i = 0; i < vec.length; i++) {
                vec[i] /= (float) norm;
            }
        }
        return vec;
    }
}
