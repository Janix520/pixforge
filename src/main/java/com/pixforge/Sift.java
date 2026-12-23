package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * 纯 Java SIFT：高斯/DoG 金字塔、亚像素极值定位、方向直方图、128 维描述子与比值匹配。
 * <p>
 * 默认把长边缩到 1024 以内再建塔，返回坐标会映射回原图；小图会先放大 2 倍以保留细节。
 * 适合做轻量的特征点检测与图像匹配，不依赖 OpenCV。
 */
public final class Sift {

    /** 描述子布局版本。 */
    public static final int DESCRIPTOR_VERSION = 1;

    private Sift() {
    }

    /** 原图坐标系下的关键点；scale 为特征尺度（像素），angle 为弧度。 */
    public record KeyPoint(double x, double y, double scale, double angle, double response, int octave) {
    }

    /** 128 维描述子，已做 L2 归一化与 0.2 截断。 */
    public record Descriptor(KeyPoint keyPoint, float[] vector) {
    }

    public record Match(int queryIndex, int trainIndex, double distance) {
    }

    private static final int SCALES = 3;
    private static final double SIGMA0 = 1.6;
    private static final int MAX_OCTAVES = 6;
    private static final int ORIENT_BINS = 36;
    private static final int DESC_WIDTH = 4;
    private static final int DESC_BINS = 8;
    private static final int DESC_SAMPLES = 4;
    private static final int MAX_FEATURES = 1000;

    public static List<KeyPoint> detect(BufferedImage img) {
        return detect(img, 1024, 0.01, 10.0);
    }

    public static List<KeyPoint> detect(BufferedImage img, int maxSize) {
        return detect(img, maxSize, 0.01, 10.0);
    }

    public static List<KeyPoint> detect(BufferedImage img, int maxSize,
                                        double contrastThreshold, double edgeThreshold) {
        if (img == null) {
            return List.of();
        }
        Analysis a = analyze(img, maxSize, contrastThreshold, edgeThreshold, MAX_FEATURES);
        List<KeyPoint> out = new ArrayList<>(a.raw.size());
        for (RawKey r : a.raw) {
            double s = Math.pow(2, r.octave.index);
            double x = r.x * s * a.baseToOriginal;
            double y = r.y * s * a.baseToOriginal;
            double scale = sigma(r.si) * s * a.baseToOriginal;
            out.add(new KeyPoint(x, y, scale, r.angle, r.response, r.octave.index));
        }
        return out;
    }

    public static List<Descriptor> descriptors(BufferedImage img) {
        return descriptors(img, 1024, MAX_FEATURES);
    }

    public static List<Descriptor> descriptors(BufferedImage img, int maxSize, int maxFeatures) {
        if (img == null) {
            return List.of();
        }
        if (maxFeatures < 1) {
            throw new IllegalArgumentException("maxFeatures must be >= 1");
        }
        Analysis a = analyze(img, maxSize, 0.01, 10.0, maxFeatures);
        List<Descriptor> out = new ArrayList<>(a.raw.size());
        for (RawKey r : a.raw) {
            float[] vec = describe(r);
            double s = Math.pow(2, r.octave.index);
            double x = r.x * s * a.baseToOriginal;
            double y = r.y * s * a.baseToOriginal;
            double scale = sigma(r.si) * s * a.baseToOriginal;
            out.add(new Descriptor(new KeyPoint(x, y, scale, r.angle, r.response,
                    r.octave.index), vec));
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

    /** 最近邻 + Lowe ratio test；ratio<=0 时只保留最近邻。 */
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

    private static final class Octave {
        final int width;
        final int height;
        final int index;
        final float[][] gauss;
        final float[][] dog;

        Octave(int width, int height, int index, float[][] gauss, float[][] dog) {
            this.width = width;
            this.height = height;
            this.index = index;
            this.gauss = gauss;
            this.dog = dog;
        }
    }

    private static final class RawKey {
        final Octave octave;
        final double x;
        final double y;
        final double si;
        final double angle;
        final double response;

        RawKey(Octave octave, double x, double y, double si, double angle, double response) {
            this.octave = octave;
            this.x = x;
            this.y = y;
            this.si = si;
            this.angle = angle;
            this.response = response;
        }
    }

    private static final class Analysis {
        final List<RawKey> raw;
        final double baseToOriginal;

        Analysis(List<RawKey> raw, double baseToOriginal) {
            this.raw = raw;
            this.baseToOriginal = baseToOriginal;
        }
    }

    private static Analysis analyze(BufferedImage img, int maxSize, double contrast,
                                    double edge, int maxFeatures) {
        if (maxSize < 0) {
            throw new IllegalArgumentException("maxSize must be >= 0");
        }
        if (!Double.isFinite(contrast) || contrast < 0) {
            throw new IllegalArgumentException("contrastThreshold must be finite and >= 0");
        }
        if (!Double.isFinite(edge) || edge < 1) {
            throw new IllegalArgumentException("edgeThreshold must be finite and >= 1");
        }
        if (maxFeatures < 1) {
            throw new IllegalArgumentException("maxFeatures must be >= 1");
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
        float[] base = Pixels.of(scaled).grayFloat();
        for (int i = 0; i < base.length; i++) {
            base[i] /= 255f;
        }
        int up = 1;
        if (Math.min(w, h) < 256) {
            up = 2;
            base = bilinearFloat(base, w, h, w * 2, h * 2);
            w *= 2;
            h *= 2;
        }
        List<Octave> pyramid = buildPyramid(base, w, h);
        List<RawKey> keys = new ArrayList<>();
        double preThreshold = 0.5 * contrast / SCALES;
        for (Octave oct : pyramid) {
            int ow = oct.width, oh = oct.height;
            for (int s = 1; s <= SCALES; s++) {
                float[] d0 = oct.dog[s - 1], d1 = oct.dog[s], d2 = oct.dog[s + 1];
                for (int y = 1; y < oh - 1; y++) {
                    for (int x = 1; x < ow - 1; x++) {
                        int idx = y * ow + x;
                        float center = d1[idx];
                        if (Math.abs(center) < preThreshold) {
                            continue;
                        }
                        boolean isMax = true, isMin = true;
                        for (int ds = -1; ds <= 1 && (isMax || isMin); ds++) {
                            float[] plane = ds == -1 ? d0 : (ds == 0 ? d1 : d2);
                            for (int dy = -1; dy <= 1; dy++) {
                                int row = (y + dy) * ow + x;
                                for (int dx = -1; dx <= 1; dx++) {
                                    if (ds == 0 && dy == 0 && dx == 0) {
                                        continue;
                                    }
                                    float nv = plane[row + dx];
                                    if (nv >= center) {
                                        isMax = false;
                                    }
                                    if (nv <= center) {
                                        isMin = false;
                                    }
                                }
                            }
                        }
                        if (!isMax && !isMin) {
                            continue;
                        }
                        double[] refined = refine(oct, s, x, y, contrast, edge);
                        if (refined == null) {
                            continue;
                        }
                        int gi = Math.max(0, Math.min(SCALES + 2, (int) Math.round(refined[2])));
                        float[] gauss = oct.gauss[gi];
                        double sig = sigma(refined[2]);
                        for (double angle : orientation(gauss, ow, oh, refined[0], refined[1], sig)) {
                            keys.add(new RawKey(oct, refined[0], refined[1], refined[2],
                                    angle, Math.abs(refined[3])));
                        }
                    }
                }
            }
        }
        keys.sort(Comparator.comparingDouble((RawKey k) -> k.response).reversed());
        if (keys.size() > maxFeatures) {
            keys = new ArrayList<>(keys.subList(0, maxFeatures));
        }
        return new Analysis(keys, down / up);
    }

    private static double sigma(double si) {
        return SIGMA0 * Math.pow(2, si / SCALES);
    }

    private static List<Octave> buildPyramid(float[] base, int w, int h) {
        List<Octave> out = new ArrayList<>();
        float[] current = base;
        int cw = w, ch = h;
        for (int o = 0; o < MAX_OCTAVES && Math.min(cw, ch) >= 16; o++) {
            int n = SCALES + 3;
            float[][] gauss = new float[n][];
            // 第一层从原图模糊到 sigma0；后续 octave 的 base 已是上一层的 2*sigma0
            // 降采样结果，等效于本层的 sigma0，不能再次模糊。
            gauss[0] = o == 0 ? gaussianBlur(current, cw, ch, SIGMA0) : current;
            for (int i = 1; i < n; i++) {
                double prev = SIGMA0 * Math.pow(2, (i - 1.0) / SCALES);
                double next = SIGMA0 * Math.pow(2, (double) i / SCALES);
                gauss[i] = gaussianBlur(gauss[i - 1], cw, ch,
                        Math.sqrt(next * next - prev * prev));
            }
            float[][] dog = new float[SCALES + 2][];
            for (int i = 0; i < dog.length; i++) {
                float[] a = gauss[i], b = gauss[i + 1];
                float[] d = new float[cw * ch];
                for (int k = 0; k < d.length; k++) {
                    d[k] = b[k] - a[k];
                }
                dog[i] = d;
            }
            out.add(new Octave(cw, ch, o, gauss, dog));
            int nw = cw / 2, nh = ch / 2;
            if (nw < 8 || nh < 8) {
                break;
            }
            float[] src = gauss[SCALES];
            float[] next = new float[nw * nh];
            for (int y = 0; y < nh; y++) {
                int r0 = (2 * y) * cw, r1 = (2 * y + 1) * cw;
                for (int x = 0; x < nw; x++) {
                    next[y * nw + x] = 0.25f * (src[r0 + 2 * x] + src[r0 + 2 * x + 1]
                            + src[r1 + 2 * x] + src[r1 + 2 * x + 1]);
                }
            }
            current = next;
            cw = nw;
            ch = nh;
        }
        return out;
    }

    private static float[] gaussianBlur(float[] src, int w, int h, double sigma) {
        if (sigma < 1e-3) {
            return src.clone();
        }
        int radius = Math.max(1, (int) Math.ceil(sigma * 3));
        float[] kernel = new float[2 * radius + 1];
        double sum = 0;
        for (int i = -radius; i <= radius; i++) {
            double v = Math.exp(-(i * i) / (2 * sigma * sigma));
            kernel[i + radius] = (float) v;
            sum += v;
        }
        for (int i = 0; i < kernel.length; i++) {
            kernel[i] /= (float) sum;
        }
        float[] tmp = new float[w * h];
        boolean parallel = (long) w * h >= 1 << 16;
        IntStream rows = parallel ? IntStream.range(0, h).parallel() : IntStream.range(0, h);
        rows.forEach(y -> {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                float acc = 0;
                for (int t = -radius; t <= radius; t++) {
                    int xx = x + t;
                    if (xx < 0) {
                        xx = 0;
                    } else if (xx >= w) {
                        xx = w - 1;
                    }
                    acc += src[row + xx] * kernel[t + radius];
                }
                tmp[row + x] = acc;
            }
        });
        float[] out = new float[w * h];
        IntStream rows2 = parallel ? IntStream.range(0, h).parallel() : IntStream.range(0, h);
        rows2.forEach(y -> {
            for (int x = 0; x < w; x++) {
                float acc = 0;
                for (int t = -radius; t <= radius; t++) {
                    int yy = y + t;
                    if (yy < 0) {
                        yy = 0;
                    } else if (yy >= h) {
                        yy = h - 1;
                    }
                    acc += tmp[yy * w + x] * kernel[t + radius];
                }
                out[y * w + x] = acc;
            }
        });
        return out;
    }

    /** 返回 {x, y, s, response}；不满足对比度/边缘约束时返回 null。 */
    private static double[] refine(Octave oct, int s, int x, int y,
                                   double contrast, double edge) {
        int w = oct.width, h = oct.height;
        double xi = x, yi = y, si = s;
        for (int iter = 0; iter < 5; iter++) {
            int ix = (int) Math.round(xi), iy = (int) Math.round(yi);
            int is = (int) Math.round(si);
            if (ix < 1 || iy < 1 || ix >= w - 1 || iy >= h - 1 || is < 1 || is > SCALES) {
                return null;
            }
            float[] d0 = oct.dog[is], dm = oct.dog[is - 1], dp = oct.dog[is + 1];
            int idx = iy * w + ix;
            float d = d0[idx];
            double dx = (d0[idx + 1] - d0[idx - 1]) * 0.5;
            double dy = (d0[idx + w] - d0[idx - w]) * 0.5;
            double ds = (dp[idx] - dm[idx]) * 0.5;
            double dxx = d0[idx + 1] - 2 * d + d0[idx - 1];
            double dyy = d0[idx + w] - 2 * d + d0[idx - w];
            double dss = dp[idx] - 2 * d + dm[idx];
            double dxy = (d0[idx + w + 1] - d0[idx + w - 1]
                    - d0[idx - w + 1] + d0[idx - w - 1]) * 0.25;
            double dxs = (dp[idx + 1] - dp[idx - 1] - dm[idx + 1] + dm[idx - 1]) * 0.25;
            double dys = (dp[idx + w] - dp[idx - w] - dm[idx + w] + dm[idx - w]) * 0.25;
            double det = dxx * (dyy * dss - dys * dys)
                    - dxy * (dxy * dss - dys * dxs)
                    + dxs * (dxy * dys - dyy * dxs);
            if (Math.abs(det) < 1e-12) {
                return null;
            }
            double ox = -((dyy * dss - dys * dys) * dx
                    + (dxs * dys - dxy * dss) * dy
                    + (dxy * dys - dyy * dxs) * ds) / det;
            double oy = -((dxs * dys - dxy * dss) * dx
                    + (dxx * dss - dxs * dxs) * dy
                    + (dxy * dxs - dxx * dys) * ds) / det;
            double os = -((dxy * dys - dyy * dxs) * dx
                    + (dxy * dxs - dxx * dys) * dy
                    + (dxx * dyy - dxy * dxy) * ds) / det;
            if (Math.abs(ox) < 0.5 && Math.abs(oy) < 0.5 && Math.abs(os) < 0.5) {
                double value = d + 0.5 * (dx * ox + dy * oy + ds * os);
                if (Math.abs(value) < contrast) {
                    return null;
                }
                double tr = dxx + dyy;
                double det2 = dxx * dyy - dxy * dxy;
                double r = (edge + 1) * (edge + 1) / edge;
                if (det2 <= 0 || tr * tr / det2 >= r) {
                    return null;
                }
                return new double[]{xi + ox, yi + oy, si + os, value};
            }
            xi += ox;
            yi += oy;
            si += os;
        }
        return null;
    }

    /** 36 bin 梯度方向直方图；返回 0..2π 的一个或多个主方向。 */
    private static double[] orientation(float[] img, int w, int h,
                                        double kx, double ky, double sigma) {
        int cx = (int) Math.round(kx), cy = (int) Math.round(ky);
        double radius = 3 * 1.5 * sigma;
        int ir = (int) Math.ceil(radius);
        double sigmaW = 1.5 * sigma;
        double[] hist = new double[ORIENT_BINS];
        for (int dy = -ir; dy <= ir; dy++) {
            for (int dx = -ir; dx <= ir; dx++) {
                double dist2 = dx * dx + dy * dy;
                if (dist2 > radius * radius) {
                    continue;
                }
                int x = Math.max(0, Math.min(w - 1, cx + dx));
                int y = Math.max(0, Math.min(h - 1, cy + dy));
                int xm = x > 0 ? x - 1 : 0, xp = x < w - 1 ? x + 1 : w - 1;
                int ym = y > 0 ? y - 1 : 0, yp = y < h - 1 ? y + 1 : h - 1;
                double gx = (img[y * w + xp] - img[y * w + xm]) * 0.5;
                double gy = (img[yp * w + x] - img[ym * w + x]) * 0.5;
                double mag = Math.hypot(gx, gy);
                if (mag < 1e-9) {
                    continue;
                }
                double angle = Math.atan2(gy, gx);
                if (angle < 0) {
                    angle += 2 * Math.PI;
                }
                double bin = angle / (2 * Math.PI) * ORIENT_BINS;
                int b0 = (int) Math.floor(bin);
                double frac = bin - b0;
                double wgt = mag * Math.exp(-dist2 / (2 * sigmaW * sigmaW));
                hist[b0 % ORIENT_BINS] += wgt * (1 - frac);
                hist[(b0 + 1) % ORIENT_BINS] += wgt * frac;
            }
        }
        for (int pass = 0; pass < 6; pass++) {
            double[] smooth = new double[ORIENT_BINS];
            for (int i = 0; i < ORIENT_BINS; i++) {
                smooth[i] = (hist[(i + ORIENT_BINS - 1) % ORIENT_BINS]
                        + hist[i] + hist[(i + 1) % ORIENT_BINS]) / 3.0;
            }
            hist = smooth;
        }
        double max = 0;
        for (double v : hist) {
            max = Math.max(max, v);
        }
        if (max <= 0) {
            return new double[]{0};
        }
        List<Double> peaks = new ArrayList<>();
        for (int i = 0; i < ORIENT_BINS; i++) {
            double v = hist[i];
            if (v < 0.8 * max || v < hist[(i + ORIENT_BINS - 1) % ORIENT_BINS]
                    || v < hist[(i + 1) % ORIENT_BINS]) {
                continue;
            }
            double left = hist[(i + ORIENT_BINS - 1) % ORIENT_BINS];
            double right = hist[(i + 1) % ORIENT_BINS];
            double denom = left - 2 * v + right;
            double offset = Math.abs(denom) < 1e-12 ? 0 : 0.5 * (left - right) / denom;
            double angle = (i + offset + 0.5) / ORIENT_BINS * 2 * Math.PI;
            if (angle < 0) {
                angle += 2 * Math.PI;
            }
            if (angle >= 2 * Math.PI) {
                angle -= 2 * Math.PI;
            }
            peaks.add(angle);
        }
        if (peaks.isEmpty()) {
            return new double[]{0};
        }
        double[] out = new double[peaks.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = peaks.get(i);
        }
        return out;
    }

    private static float[] describe(RawKey r) {
        int gi = Math.max(0, Math.min(SCALES + 2, (int) Math.round(r.si)));
        float[] img = r.octave.gauss[gi];
        int w = r.octave.width, h = r.octave.height;
        double sig = sigma(r.si);
        double histWidth = 3.0 * sig * Math.sqrt(2.0) * (DESC_WIDTH + 1) / 2.0;
        double step = histWidth / DESC_WIDTH;
        double cos = Math.cos(r.angle), sin = Math.sin(r.angle);
        float[] hist = new float[DESC_WIDTH * DESC_WIDTH * DESC_BINS];
        for (int sy = 0; sy < DESC_WIDTH; sy++) {
            for (int sx = 0; sx < DESC_WIDTH; sx++) {
                for (int iy = 0; iy < DESC_SAMPLES; iy++) {
                    for (int ix = 0; ix < DESC_SAMPLES; ix++) {
                        double px = (sx + (ix + 0.5) / DESC_SAMPLES - DESC_WIDTH / 2.0) * step;
                        double py = (sy + (iy + 0.5) / DESC_SAMPLES - DESC_WIDTH / 2.0) * step;
                        double rx = px * cos - py * sin;
                        double ry = px * sin + py * cos;
                        double[] g = gradient(img, w, h, r.x + rx, r.y + ry);
                        double mag = Math.hypot(g[0], g[1]);
                        if (mag < 1e-9) {
                            continue;
                        }
                        double theta = Math.atan2(g[1], g[0]) - r.angle;
                        theta %= 2 * Math.PI;
                        if (theta < 0) {
                            theta += 2 * Math.PI;
                        }
                        double cbin = theta / (2 * Math.PI) * DESC_BINS;
                        double csx = px / step + DESC_WIDTH / 2.0 - 0.5;
                        double csy = py / step + DESC_WIDTH / 2.0 - 0.5;
                        int x0 = (int) Math.floor(csx), y0 = (int) Math.floor(csy);
                        double fx = csx - x0, fy = csy - y0;
                        int b0 = (int) Math.floor(cbin);
                        double fb = cbin - b0;
                        double wgt = mag * Math.exp(-(px * px + py * py)
                                / (2 * (0.5 * histWidth) * (0.5 * histWidth)));
                        for (int ax = 0; ax < 2; ax++) {
                            int gx = x0 + ax;
                            if (gx < 0 || gx >= DESC_WIDTH) {
                                continue;
                            }
                            for (int ay = 0; ay < 2; ay++) {
                                int gy = y0 + ay;
                                if (gy < 0 || gy >= DESC_WIDTH) {
                                    continue;
                                }
                                double wxy = (ax == 0 ? 1 - fx : fx) * (ay == 0 ? 1 - fy : fy);
                                int base = (gy * DESC_WIDTH + gx) * DESC_BINS;
                                hist[base + b0 % DESC_BINS] += (float) (wgt * wxy * (1 - fb));
                                hist[base + (b0 + 1) % DESC_BINS] += (float) (wgt * wxy * fb);
                            }
                        }
                    }
                }
            }
        }
        double norm = 0;
        for (float v : hist) {
            norm += v * v;
        }
        norm = Math.sqrt(norm);
        if (norm < 1e-12) {
            return hist;
        }
        for (int i = 0; i < hist.length; i++) {
            hist[i] = (float) Math.min(hist[i] / norm, 0.2);
        }
        norm = 0;
        for (float v : hist) {
            norm += v * v;
        }
        norm = Math.sqrt(norm);
        if (norm > 1e-12) {
            for (int i = 0; i < hist.length; i++) {
                hist[i] /= (float) norm;
            }
        }
        return hist;
    }

    private static double[] gradient(float[] img, int w, int h, double fx, double fy) {
        int x = (int) Math.round(fx), y = (int) Math.round(fy);
        x = Math.max(0, Math.min(w - 1, x));
        y = Math.max(0, Math.min(h - 1, y));
        int xm = x > 0 ? x - 1 : 0, xp = x < w - 1 ? x + 1 : w - 1;
        int ym = y > 0 ? y - 1 : 0, yp = y < h - 1 ? y + 1 : h - 1;
        double gx = (img[y * w + xp] - img[y * w + xm]) * 0.5;
        double gy = (img[yp * w + x] - img[ym * w + x]) * 0.5;
        return new double[]{gx, gy};
    }

    private static float[] bilinearFloat(float[] src, int w, int h, int nw, int nh) {
        float[] out = new float[nw * nh];
        for (int y = 0; y < nh; y++) {
            double sy = (y + 0.5) * h / nh - 0.5;
            int y0 = Math.max(0, Math.min(h - 1, (int) Math.floor(sy)));
            int y1 = Math.min(h - 1, y0 + 1);
            double fy = Math.max(0, Math.min(1, sy - y0));
            for (int x = 0; x < nw; x++) {
                double sx = (x + 0.5) * w / nw - 0.5;
                int x0 = Math.max(0, Math.min(w - 1, (int) Math.floor(sx)));
                int x1 = Math.min(w - 1, x0 + 1);
                double fx = Math.max(0, Math.min(1, sx - x0));
                double top = src[y0 * w + x0] + (src[y0 * w + x1] - src[y0 * w + x0]) * fx;
                double bottom = src[y1 * w + x0] + (src[y1 * w + x1] - src[y1 * w + x0]) * fx;
                out[y * nw + x] = (float) (top + (bottom - top) * fy);
            }
        }
        return out;
    }
}
