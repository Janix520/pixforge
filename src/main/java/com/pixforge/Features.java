package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * 零依赖图像特征提取：HOG、LBP、RGB/HSV 直方图、GLCM 纹理、颜色统计、
 * 形状特征，以及可直接用于分类器的定长特征向量。
 * <p>
 * 参考了 C-OCR 的 HOG/HSV/LBP/RGB 与 yishape-math 的 GLCM/颜色/形状思路，
 * 统一改为直接处理 {@link BufferedImage}，并做归一化与参数化。
 */
public final class Features {

    /** 特征向量布局版本；布局变化时递增，便于持久化模型/索引做兼容判断。 */
    public static final int FEATURE_VERSION = 1;

    private Features() {
    }

    // -------------------------------------------------------------------- HOG

    /** 默认 HOG：cell 8×8、9 个无符号方向 bin、2×2 重叠块 L2-Hys 归一化。 */
    public static float[] hog(BufferedImage img) {
        return hog(img, 8, 9);
    }

    public static float[] hog(BufferedImage img, int cellSize, int bins) {
        if (img == null) {
            return null;
        }
        if (cellSize < 1 || bins < 1 || bins > 360) {
            throw new IllegalArgumentException("cellSize >= 1 and bins 1..360");
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] gray = s.grayFloat();
        int cellsX = (int) (((long) w + cellSize - 1) / cellSize);
        int cellsY = (int) (((long) h + cellSize - 1) / cellSize);
        long cellCount = (long) cellsX * cellsY;
        long vectorLen = cellsX >= 2 && cellsY >= 2
                ? (long) (cellsX - 1) * (cellsY - 1) * 4 * bins : 0;
        if (cellCount * bins > 16_000_000L || vectorLen > 16_000_000L) {
            throw new IllegalArgumentException("HOG too large: cellSize=" + cellSize
                    + " bins=" + bins + " cells=" + cellCount);
        }
        float[][] cells = new float[(int) cellCount][bins];
        double binSize = 180.0 / bins;
        for (int y = 0; y < h; y++) {
            int ym = s.clampY(y - 1) * w;
            int yp = s.clampY(y + 1) * w;
            int row = y * w;
            int cy = y / cellSize;
            for (int x = 0; x < w; x++) {
                float gx = gray[row + s.clampX(x + 1)] - gray[row + s.clampX(x - 1)];
                float gy = gray[yp + x] - gray[ym + x];
                float mag = (float) Math.hypot(gx, gy);
                if (mag == 0) {
                    continue;
                }
                double angle = Math.toDegrees(Math.atan2(gy, gx));
                if (angle < 0) {
                    angle += 180;
                } else if (angle >= 180) {
                    angle -= 180;
                }
                double pos = angle / binSize;
                int b0 = (int) Math.floor(pos);
                double frac = pos - b0;
                int bin0 = ((b0 % bins) + bins) % bins;
                int bin1 = (bin0 + 1) % bins;
                float[] cell = cells[cy * cellsX + x / cellSize];
                cell[bin0] += (float) (mag * (1 - frac));
                cell[bin1] += (float) (mag * frac);
            }
        }
        if (cellsX >= 2 && cellsY >= 2) {
            int blocks = (cellsX - 1) * (cellsY - 1);
            float[] out = new float[blocks * 4 * bins];
            int p = 0;
            for (int by = 0; by + 1 < cellsY; by++) {
                for (int bx = 0; bx + 1 < cellsX; bx++) {
                    float[] block = new float[4 * bins];
                    int k = 0;
                    for (int dy = 0; dy < 2; dy++) {
                        for (int dx = 0; dx < 2; dx++) {
                            float[] cell = cells[(by + dy) * cellsX + bx + dx];
                            System.arraycopy(cell, 0, block, k, bins);
                            k += bins;
                        }
                    }
                    l2hys(block);
                    System.arraycopy(block, 0, out, p, block.length);
                    p += block.length;
                }
            }
            return out;
        }
        float[] out = new float[cellsX * cellsY * bins];
        int p = 0;
        for (float[] cell : cells) {
            l2hys(cell);
            System.arraycopy(cell, 0, out, p, bins);
            p += bins;
        }
        return out;
    }

    private static void l2hys(float[] v) {
        double sum = 0;
        for (float x : v) {
            sum += x * x;
        }
        double norm = Math.sqrt(sum + 1e-6);
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) Math.min(v[i] / norm, 0.2);
        }
        sum = 0;
        for (float x : v) {
            sum += x * x;
        }
        norm = Math.sqrt(sum + 1e-6);
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) (v[i] / norm);
        }
    }

    /** 整幅图的梯度方向直方图（C-OCR HOG 的全局版本），默认 9 bin。 */
    public static float[] orientationHistogram(BufferedImage img) {
        return orientationHistogram(img, 9);
    }

    public static float[] orientationHistogram(BufferedImage img, int bins) {
        if (img == null) {
            return null;
        }
        if (bins < 1 || bins > 360) {
            throw new IllegalArgumentException("bins must be 1..360");
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] gray = s.grayFloat();
        float[] hist = new float[bins];
        double binSize = 180.0 / bins;
        for (int y = 0; y < h; y++) {
            int ym = s.clampY(y - 1) * w, yp = s.clampY(y + 1) * w, row = y * w;
            for (int x = 0; x < w; x++) {
                float gx = gray[row + s.clampX(x + 1)] - gray[row + s.clampX(x - 1)];
                float gy = gray[yp + x] - gray[ym + x];
                float mag = (float) Math.hypot(gx, gy);
                if (mag == 0) {
                    continue;
                }
                double angle = Math.toDegrees(Math.atan2(gy, gx));
                if (angle < 0) {
                    angle += 180;
                } else if (angle >= 180) {
                    angle -= 180;
                }
                double pos = angle / binSize;
                int b0 = (int) Math.floor(pos);
                double frac = pos - b0;
                int bin0 = ((b0 % bins) + bins) % bins;
                int bin1 = (bin0 + 1) % bins;
                hist[bin0] += (float) (mag * (1 - frac));
                hist[bin1] += (float) (mag * frac);
            }
        }
        normalize(hist);
        return hist;
    }

    // -------------------------------------------------------------------- LBP

    /** 默认 LBP：半径 1、8 邻域、256 bin、归一化直方图。 */
    public static float[] lbp(BufferedImage img) {
        if (img == null) {
            return null;
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] gray = s.grayArray();
        float[] hist = new float[256];
        if (w < 3 || h < 3) {
            hist[255] = 1f;
            return hist;
        }
        long count = 0;
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                hist[lbpCode8(gray, w, x, y)]++;
                count++;
            }
        }
        if (count > 0) {
            float scale = 1f / count;
            for (int i = 0; i < 256; i++) {
                hist[i] *= scale;
            }
        }
        return hist;
    }

    /** 通用圆形 LBP（points 1..16，双线性采样），直方图长度 2^points。 */
    public static float[] lbp(BufferedImage img, int radius, int points) {
        if (img == null) {
            return null;
        }
        if (radius < 1 || points < 1 || points > 16) {
            throw new IllegalArgumentException("radius >=1 and points 1..16");
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] gray = s.grayFloat();
        int bins = 1 << points;
        float[] hist = new float[bins];
        double[] cos = new double[points];
        double[] sin = new double[points];
        for (int p = 0; p < points; p++) {
            double angle = 2 * Math.PI * p / points;
            cos[p] = Math.cos(angle) * radius;
            sin[p] = Math.sin(angle) * radius;
        }
        long count = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float c = gray[y * w + x];
                int code = 0;
                for (int p = 0; p < points; p++) {
                    int sample = s.sampleBilinear(x + cos[p], y + sin[p]);
                    float v = Pixels.gray(Pixels.r(sample), Pixels.g(sample), Pixels.b(sample));
                    if (v >= c) {
                        code |= 1 << p;
                    }
                }
                hist[code]++;
                count++;
            }
        }
        if (count > 0) {
            float scale = 1f / count;
            for (int i = 0; i < bins; i++) {
                hist[i] *= scale;
            }
        }
        return hist;
    }

    private static int lbpCode8(int[] gray, int w, int x, int y) {
        int prev = (y - 1) * w, row = y * w, next = (y + 1) * w;
        int c = gray[row + x];
        return (gray[row + x + 1] >= c ? 1 : 0)
                | (gray[next + x + 1] >= c ? 2 : 0)
                | (gray[next + x] >= c ? 4 : 0)
                | (gray[next + x - 1] >= c ? 8 : 0)
                | (gray[row + x - 1] >= c ? 16 : 0)
                | (gray[prev + x - 1] >= c ? 32 : 0)
                | (gray[prev + x] >= c ? 64 : 0)
                | (gray[prev + x + 1] >= c ? 128 : 0);
    }

    /** 统一模式 LBP：P=8 时 58 个 uniform + 1 个 non-uniform = 59 bin。 */
    public static float[] lbpUniform(BufferedImage img) {
        return lbpUniform(img, 1, 8);
    }

    public static float[] lbpUniform(BufferedImage img, int radius, int points) {
        if (img == null) {
            return null;
        }
        if (radius < 1 || points < 1 || points > 16) {
            throw new IllegalArgumentException("radius >=1 and points 1..16");
        }
        int total = 1 << points;
        int[] map = new int[total];
        Arrays.fill(map, -1);
        int next = 0;
        for (int code = 0; code < total; code++) {
            if (uniform(code, points)) {
                map[code] = next++;
            }
        }
        int bins = next + 1;
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] hist = new float[bins];
        long count = 0;
        if (radius == 1 && points == 8 && w >= 3 && h >= 3) {
            int[] gray = s.grayArray();
            for (int y = 1; y < h - 1; y++) {
                for (int x = 1; x < w - 1; x++) {
                    int code = lbpCode8(gray, w, x, y);
                    hist[map[code] >= 0 ? map[code] : next]++;
                    count++;
                }
            }
        } else {
            float[] gray = s.grayFloat();
            double[] cos = new double[points];
            double[] sin = new double[points];
            for (int p = 0; p < points; p++) {
                double angle = 2 * Math.PI * p / points;
                cos[p] = Math.cos(angle) * radius;
                sin[p] = Math.sin(angle) * radius;
            }
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float c = gray[y * w + x];
                    int code = 0;
                    for (int p = 0; p < points; p++) {
                        int sample = s.sampleBilinear(x + cos[p], y + sin[p]);
                        float v = Pixels.gray(Pixels.r(sample), Pixels.g(sample), Pixels.b(sample));
                        if (v >= c) {
                            code |= 1 << p;
                        }
                    }
                    hist[map[code] >= 0 ? map[code] : next]++;
                    count++;
                }
            }
        }
        if (count > 0) {
            float scale = 1f / count;
            for (int i = 0; i < bins; i++) {
                hist[i] *= scale;
            }
        }
        return hist;
    }

    private static boolean uniform(int code, int points) {
        int transitions = 0;
        for (int i = 0; i < points; i++) {
            int a = (code >>> i) & 1;
            int b = (code >>> ((i + 1) % points)) & 1;
            if (a != b) {
                transitions++;
            }
        }
        return transitions <= 2;
    }

    /** 特征/直方图距离；值越小越相似（0 表示相同）。 */
    public enum Distance {
        L1, L2, COSINE, CHI_SQUARE, INTERSECTION
    }

    public static double distance(float[] a, float[] b, Distance metric) {
        if (a == null || b == null || metric == null || a.length != b.length) {
            throw new IllegalArgumentException("vectors must be non-null and same length");
        }
        switch (metric) {
            case L1 -> {
                double sum = 0;
                for (int i = 0; i < a.length; i++) {
                    sum += Math.abs(a[i] - b[i]);
                }
                return sum;
            }
            case L2 -> {
                double sum = 0;
                for (int i = 0; i < a.length; i++) {
                    double d = a[i] - b[i];
                    sum += d * d;
                }
                return Math.sqrt(sum);
            }
            case COSINE -> {
                double dot = 0, na = 0, nb = 0;
                for (int i = 0; i < a.length; i++) {
                    dot += a[i] * b[i];
                    na += a[i] * a[i];
                    nb += b[i] * b[i];
                }
                if (na <= 1e-20 || nb <= 1e-20) {
                    return Math.abs(na - nb) <= 1e-20 ? 0 : 1;
                }
                return 1 - dot / Math.sqrt(na * nb);
            }
            case CHI_SQUARE -> {
                double sum = 0;
                for (int i = 0; i < a.length; i++) {
                    double d = a[i] - b[i];
                    sum += d * d / (a[i] + b[i] + 1e-12);
                }
                return 0.5 * sum;
            }
            case INTERSECTION -> {
                double sum = 0;
                for (int i = 0; i < a.length; i++) {
                    sum += Math.min(a[i], b[i]);
                }
                return 1 - sum;
            }
            default -> {
                return Double.NaN;
            }
        }
    }

    // ---------------------------------------------------------------- color

    /** 默认 RGB 直方图：每通道 8 档，共 512 维。 */
    public static float[] rgbHistogram(BufferedImage img) {
        return rgbHistogram(img, 8);
    }

    public static float[] rgbHistogram(BufferedImage img, int binsPerChannel) {
        if (img == null) {
            return null;
        }
        if (binsPerChannel < 1 || binsPerChannel > 64) {
            throw new IllegalArgumentException("binsPerChannel must be 1..64");
        }
        Pixels s = Pixels.of(img);
        int bins = binsPerChannel;
        int[] hist = new int[bins * bins * bins];
        int shift = 0;
        while ((1 << shift) < bins) {
            shift++;
        }
        if ((1 << shift) != bins) {
            // 非 2 的幂时用乘法量化
            for (int p : s.argb) {
                int r = Pixels.r(p) * bins / 256;
                int g = Pixels.g(p) * bins / 256;
                int b = Pixels.b(p) * bins / 256;
                hist[(r * bins + g) * bins + b]++;
            }
        } else {
            int mask = bins - 1;
            int bits = shift;
            int totalBits = 8 - bits;
            for (int p : s.argb) {
                int r = (Pixels.r(p) >>> totalBits) & mask;
                int g = (Pixels.g(p) >>> totalBits) & mask;
                int b = (Pixels.b(p) >>> totalBits) & mask;
                hist[(r * bins + g) * bins + b]++;
            }
        }
        return normalized(hist);
    }

    /** 默认 HSV 直方图：H 16 × S 4 × V 4，共 256 维。 */
    public static float[] hsvHistogram(BufferedImage img) {
        return hsvHistogram(img, 16, 4, 4);
    }

    public static float[] hsvHistogram(BufferedImage img, int hueBins, int satBins, int valBins) {
        if (img == null) {
            return null;
        }
        if (hueBins < 1 || satBins < 1 || valBins < 1) {
            throw new IllegalArgumentException("HSV bins must be >= 1");
        }
        long total = (long) hueBins * satBins * valBins;
        if (total > 1 << 24) {
            throw new IllegalArgumentException("HSV histogram too large: " + total);
        }
        Pixels s = Pixels.of(img);
        int[] hist = new int[(int) total];
        for (int p : s.argb) {
            int r = Pixels.r(p), g = Pixels.g(p), b = Pixels.b(p);
            int max = Math.max(r, Math.max(g, b));
            int min = Math.min(r, Math.min(g, b));
            int delta = max - min;
            double hue = 0;
            if (delta != 0) {
                if (max == r) {
                    hue = ((g - b) / (double) delta) / 6;
                } else if (max == g) {
                    hue = (2 + (b - r) / (double) delta) / 6;
                } else {
                    hue = (4 + (r - g) / (double) delta) / 6;
                }
                if (hue < 0) {
                    hue += 1;
                }
            }
            double sat = max == 0 ? 0 : delta / (double) max;
            double val = max / 255.0;
            int hb = Math.min(hueBins - 1, (int) (hue * hueBins));
            int sb = Math.min(satBins - 1, (int) (sat * satBins));
            int vb = Math.min(valBins - 1, (int) (val * valBins));
            hist[(hb * satBins + sb) * valBins + vb]++;
        }
        return normalized(hist);
    }

    /** 图像颜色统计：RGB 均值/标准差/偏度/峰度，HSV 均值，颜色方差。 */
    public static Color color(BufferedImage img) {
        if (img == null) {
            return null;
        }
        Pixels s = Pixels.of(img);
        int n = s.argb.length;
        double[] mean = new double[3];
        double[] std = new double[3];
        double[] skew = new double[3];
        double[] kurt = new double[3];
        for (int c = 0; c < 3; c++) {
            double sum = 0, sum2 = 0, sum3 = 0, sum4 = 0;
            for (int p : s.argb) {
                double v = c == 0 ? Pixels.r(p) : c == 1 ? Pixels.g(p) : Pixels.b(p);
                sum += v;
            }
            double m = sum / n;
            for (int p : s.argb) {
                double v = c == 0 ? Pixels.r(p) : c == 1 ? Pixels.g(p) : Pixels.b(p);
                double d = v - m;
                sum2 += d * d;
                sum3 += d * d * d;
                sum4 += d * d * d * d;
            }
            double m2 = sum2 / n;
            mean[c] = m;
            std[c] = Math.sqrt(m2);
            skew[c] = m2 <= 1e-12 ? 0 : (sum3 / n) / Math.pow(m2, 1.5);
            kurt[c] = m2 <= 1e-12 ? 0 : (sum4 / n) / (m2 * m2) - 3;
        }
        double hueSumX = 0, hueSumY = 0, satSum = 0, valSum = 0;
        for (int p : s.argb) {
            int r = Pixels.r(p), g = Pixels.g(p), b = Pixels.b(p);
            int max = Math.max(r, Math.max(g, b));
            int min = Math.min(r, Math.min(g, b));
            int delta = max - min;
            double hue = 0;
            if (delta != 0) {
                if (max == r) {
                    hue = ((g - b) / (double) delta) / 6;
                } else if (max == g) {
                    hue = (2 + (b - r) / (double) delta) / 6;
                } else {
                    hue = (4 + (r - g) / (double) delta) / 6;
                }
                if (hue < 0) {
                    hue += 1;
                }
            }
            double angle = hue * 2 * Math.PI;
            double hueWeight = max == 0 ? 0 : delta / (double) max;
            hueSumX += hueWeight * Math.cos(angle);
            hueSumY += hueWeight * Math.sin(angle);
            satSum += max == 0 ? 0 : delta / (double) max;
            valSum += max / 255.0;
        }
        double meanHue = Math.atan2(hueSumY, hueSumX) / (2 * Math.PI);
        if (meanHue < 0) {
            meanHue += 1;
        }
        double colorVar = (std[0] * std[0] + std[1] * std[1] + std[2] * std[2]) / 3;
        return new Color(mean, std, skew, kurt, meanHue,
                satSum / n, valSum / n, colorVar);
    }

    // --------------------------------------------------------------- texture

    /** 默认 GLCM 纹理：量化 32 级、距离 1、0/45/90/135 四个方向平均。 */
    public static Texture texture(BufferedImage img) {
        return texture(img, 32, 1);
    }

    public static Texture texture(BufferedImage img, int levels, int distance) {
        if (img == null) {
            return null;
        }
        if (levels < 2 || levels > 256 || distance < 1) {
            throw new IllegalArgumentException("levels 2..256, distance >= 1");
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] gray = s.grayArray();
        int[] q = new int[gray.length];
        for (int i = 0; i < gray.length; i++) {
            q[i] = Math.min(levels - 1, gray[i] * levels / 256);
        }
        int[] dx = {distance, distance, 0, -distance};
        int[] dy = {0, distance, distance, distance};
        double[][] p = new double[levels][levels];
        long pairs = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = q[y * w + x];
                for (int d = 0; d < 4; d++) {
                    int nx = x + dx[d], ny = y + dy[d];
                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) {
                        continue;
                    }
                    int j = q[ny * w + nx];
                    p[i][j] += 1;
                    p[j][i] += 1;
                    pairs += 2;
                }
            }
        }
        double energy = 0, contrast = 0, homogeneity = 0, entropy = 0;
        double meanI = 0, meanJ = 0;
        for (int i = 0; i < levels; i++) {
            for (int j = 0; j < levels; j++) {
                double v = pairs == 0 ? 0 : p[i][j] / pairs;
                if (v == 0) {
                    continue;
                }
                energy += v * v;
                contrast += (i - j) * (double) (i - j) * v;
                homogeneity += v / (1 + Math.abs(i - j));
                entropy -= v * (Math.log(v) / Math.log(2));
                meanI += i * v;
                meanJ += j * v;
            }
        }
        double varI = 0, varJ = 0, cov = 0;
        for (int i = 0; i < levels; i++) {
            for (int j = 0; j < levels; j++) {
                double v = pairs == 0 ? 0 : p[i][j] / pairs;
                if (v == 0) {
                    continue;
                }
                double di = i - meanI, dj = j - meanJ;
                varI += di * di * v;
                varJ += dj * dj * v;
                cov += di * dj * v;
            }
        }
        double correlation = varI <= 1e-12 || varJ <= 1e-12
                ? 0 : cov / Math.sqrt(varI * varJ);
        return new Texture(energy, contrast, correlation, homogeneity, entropy);
    }

    // ---------------------------------------------------------------- shape

    public static Shape shape(Pix.Region region) {
        if (region == null) {
            return null;
        }
        double area = region.netArea();
        double perimeter = perimeter(region.outline());
        for (Pix.Contour hole : region.holes()) {
            perimeter += perimeter(hole.points());
        }
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Pix.Point p : region.outline()) {
            minX = Math.min(minX, p.x());
            minY = Math.min(minY, p.y());
            maxX = Math.max(maxX, p.x());
            maxY = Math.max(maxY, p.y());
        }
        double bw = maxX - minX, bh = maxY - minY;
        double hullArea = Math.abs(Shapes.signedArea(region.hull()));
        double circularity = perimeter <= 1e-12 ? 0 : 4 * Math.PI * area / (perimeter * perimeter);
        double compactness = area <= 1e-12 ? 0 : perimeter * perimeter / (4 * Math.PI * area);
        double aspect = bh <= 1e-12 ? 0 : bw / bh;
        double extent = bw * bh <= 1e-12 ? 0 : area / (bw * bh);
        double solidity = hullArea <= 1e-12 ? 0 : area / hullArea;
        Pix.Rect rect = region.minRect();
        double eccentricity = rect.width() <= 1e-12 ? 0
                : Math.sqrt(Math.max(0, 1 - (rect.height() * rect.height())
                / (rect.width() * rect.width())));
        return new Shape((int) Math.round(minX), (int) Math.round(minY),
                Math.max(1, (int) Math.round(bw)), Math.max(1, (int) Math.round(bh)),
                area, perimeter, compactness, aspect, circularity,
                eccentricity, solidity, extent);
    }

    public static List<Shape> shapes(BufferedImage img, int threshold, int minSize) {
        List<Pix.Region> regions = Pix.regions(img, threshold, minSize);
        List<Shape> out = new ArrayList<>(regions.size());
        for (Pix.Region region : regions) {
            out.add(shape(region));
        }
        return out;
    }

    private static double perimeter(List<Pix.Point> points) {
        double sum = 0;
        for (int i = 0; i < points.size(); i++) {
            Pix.Point a = points.get(i), b = points.get((i + 1) % points.size());
            sum += Math.hypot(a.x() - b.x(), a.y() - b.y());
        }
        return sum;
    }

    // ---------------------------------------------------------- statistical

    /** 灰度统计特征：均值/标准差/方差/偏度/峰度/极值/中位数/熵。 */
    public static Statistical statistical(BufferedImage img) {
        if (img == null) {
            return null;
        }
        Pixels s = Pixels.of(img);
        int[] gray = s.grayArray();
        int n = gray.length;
        int[] hist = new int[256];
        double sum = 0;
        int min = 255, max = 0;
        for (int v : gray) {
            sum += v;
            hist[v]++;
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        double mean = sum / n;
        double m2 = 0, m3 = 0, m4 = 0;
        for (int v : gray) {
            double d = v - mean;
            double d2 = d * d;
            m2 += d2;
            m3 += d2 * d;
            m4 += d2 * d2;
        }
        m2 /= n;
        m3 /= n;
        m4 /= n;
        double std = Math.sqrt(m2);
        double skew = m2 <= 1e-12 ? 0 : m3 / Math.pow(m2, 1.5);
        double kurt = m2 <= 1e-12 ? 0 : m4 / (m2 * m2) - 3;
        double entropy = 0;
        int acc = 0;
        int median = 0;
        boolean medianSet = false;
        for (int i = 0; i < 256; i++) {
            if (hist[i] > 0) {
                double p = hist[i] / (double) n;
                entropy -= p * (Math.log(p) / Math.log(2));
            }
            acc += hist[i];
            if (!medianSet && acc * 2 >= n) {
                median = i;
                medianSet = true;
            }
        }
        return new Statistical(mean, std, m2, skew, kurt, min, max, median, entropy);
    }

    public static float[] statisticalVector(BufferedImage img) {
        Statistical f = statistical(img);
        if (f == null) {
            return null;
        }
        return new float[]{(float) f.mean(), (float) f.std(), (float) f.variance(),
                (float) f.skewness(), (float) f.kurtosis(), f.min(), f.max(),
                (float) f.median(), (float) f.entropy()};
    }

    // ------------------------------------------------------------- gradient

    public static Gradient gradient(BufferedImage img) {
        return gradient(img, 9);
    }

    public static Gradient gradient(BufferedImage img, int bins) {
        if (img == null) {
            return null;
        }
        if (bins < 1) {
            throw new IllegalArgumentException("bins must be >= 1");
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] gray = s.grayFloat();
        double sumMag = 0, sumSq = 0, strongMag = 0, sumCos = 0, sumSin = 0;
        long edges = 0;
        float[] orientation = new float[bins];
        double binSize = 180.0 / bins;
        for (int y = 0; y < h; y++) {
            int ym = s.clampY(y - 1) * w, yp = s.clampY(y + 1) * w, row = y * w;
            for (int x = 0; x < w; x++) {
                float gx = gray[row + s.clampX(x + 1)] - gray[row + s.clampX(x - 1)];
                float gy = gray[yp + x] - gray[ym + x];
                double mag = Math.hypot(gx, gy);
                sumMag += mag;
                sumSq += mag * mag;
                if (mag < 20) {
                    continue;
                }
                edges++;
                strongMag += mag;
                double angle = Math.toDegrees(Math.atan2(gy, gx));
                if (angle < 0) {
                    angle += 180;
                } else if (angle >= 180) {
                    angle -= 180;
                }
                int bin = Math.min(bins - 1, (int) (angle / binSize));
                orientation[bin] += (float) mag;
                sumCos += mag * Math.cos(2 * Math.toRadians(angle));
                sumSin += mag * Math.sin(2 * Math.toRadians(angle));
            }
        }
        int n = w * h;
        double mean = sumMag / n;
        double std = Math.sqrt(Math.max(0, sumSq / n - mean * mean));
        double edgeDensity = edges / (double) n;
        double coherence = strongMag <= 1e-12
                ? 0 : Math.hypot(sumCos, sumSin) / strongMag;
        if (strongMag > 0) {
            for (int i = 0; i < bins; i++) {
                orientation[i] /= (float) strongMag;
            }
        }
        return new Gradient(mean, std, edgeDensity, coherence, orientation);
    }

    public static float[] gradientVector(BufferedImage img) {
        Gradient g = gradient(img);
        if (g == null) {
            return null;
        }
        float[] out = new float[4 + g.orientation().length];
        out[0] = (float) g.meanMagnitude();
        out[1] = (float) g.stdMagnitude();
        out[2] = (float) g.edgeDensity();
        out[3] = (float) g.coherence();
        System.arraycopy(g.orientation(), 0, out, 4, g.orientation().length);
        return out;
    }

    // ------------------------------------------------------------ frequency

    /** 频域特征：在 128×128 灰度图上做 FFT，统计低/中/高频能量与谱熵。 */
    public static Frequency frequency(BufferedImage img) {
        double[] mag = spectrum(img);
        if (mag == null) {
            return null;
        }
        int n = 128;
        double total = 0;
        double low = 0, mid = 0, high = 0;
        double meanLog = 0, meanLog2 = 0;
        int count = 0;
        double maxR = n / 2.0 * Math.sqrt(2);
        for (int y = 0; y < n; y++) {
            int fy = y <= n / 2 ? y : y - n;
            for (int x = 0; x < n; x++) {
                int fx = x <= n / 2 ? x : x - n;
                if (fx == 0 && fy == 0) {
                    continue;
                }
                double e = mag[y * n + x] * mag[y * n + x];
                total += e;
                double r = Math.hypot(fx, fy) / maxR;
                if (r < 0.15) {
                    low += e;
                } else if (r < 0.45) {
                    mid += e;
                } else {
                    high += e;
                }
                double lm = Math.log1p(mag[y * n + x]);
                meanLog += lm;
                meanLog2 += lm * lm;
                count++;
            }
        }
        if (total <= 1e-12) {
            return new Frequency(0, 0, 0, 0, 0, 0);
        }
        double entropy = 0;
        for (int y = 0; y < n; y++) {
            int fy = y <= n / 2 ? y : y - n;
            for (int x = 0; x < n; x++) {
                int fx = x <= n / 2 ? x : x - n;
                if (fx == 0 && fy == 0) {
                    continue;
                }
                double p = mag[y * n + x] * mag[y * n + x] / total;
                if (p > 0) {
                    entropy -= p * (Math.log(p) / Math.log(2));
                }
            }
        }
        meanLog /= count;
        double stdLog = Math.sqrt(Math.max(0, meanLog2 / count - meanLog * meanLog));
        return new Frequency(low / total, mid / total, high / total,
                entropy, meanLog, stdLog);
    }

    public static float[] frequencyVector(BufferedImage img) {
        Frequency f = frequency(img);
        if (f == null) {
            return null;
        }
        return new float[]{(float) f.lowRatio(), (float) f.midRatio(),
                (float) f.highRatio(), (float) f.entropy(),
                (float) f.meanLogMagnitude(), (float) f.stdLogMagnitude()};
    }

    /** 128×128 FFT 幅度谱，DC 在 (0,0)；可直接用于可视化。 */
    public static float[] frequencySpectrum(BufferedImage img) {
        double[] mag = spectrum(img);
        if (mag == null) {
            return null;
        }
        float[] out = new float[mag.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = (float) mag[i];
        }
        return out;
    }

    /** 径向频谱能量分布（默认 16 个环）。 */
    public static float[] radialSpectrum(BufferedImage img, int bins) {
        if (bins < 1 || bins > 1024) {
            throw new IllegalArgumentException("bins must be 1..1024");
        }
        double[] mag = spectrum(img);
        if (mag == null) {
            return null;
        }
        int n = 128;
        float[] out = new float[bins];
        double maxR = n / 2.0 * Math.sqrt(2);
        double total = 0;
        for (int y = 0; y < n; y++) {
            int fy = y <= n / 2 ? y : y - n;
            for (int x = 0; x < n; x++) {
                int fx = x <= n / 2 ? x : x - n;
                if (fx == 0 && fy == 0) {
                    continue;
                }
                double e = mag[y * n + x] * mag[y * n + x];
                total += e;
                int bin = Math.min(bins - 1, (int) (Math.hypot(fx, fy) / maxR * bins));
                out[bin] += (float) e;
            }
        }
        if (total > 0) {
            for (int i = 0; i < bins; i++) {
                out[i] /= (float) total;
            }
        }
        return out;
    }

    /** 128×128 FFT 幅度谱（未移频，DC 在 0,0）。 */
    private static double[] spectrum(BufferedImage img) {
        if (img == null) {
            return null;
        }
        final int n = 128;
        BufferedImage small = Pix.resize(img, n, n,
                img.getWidth() > n || img.getHeight() > n
                        ? Pix.Interpolation.AREA : Pix.Interpolation.BILINEAR);
        float[] gray = Pixels.of(small).grayFloat();
        double mean = 0;
        for (float v : gray) {
            mean += v;
        }
        mean /= gray.length;
        double[] re = new double[n * n];
        double[] im = new double[n * n];
        double[] win = new double[n];
        for (int i = 0; i < n; i++) {
            win[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (n - 1));
        }
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                re[y * n + x] = (gray[y * n + x] - mean) * win[x] * win[y];
            }
        }
        for (int y = 0; y < n; y++) {
            fft(re, im, y * n, 1, n);
        }
        for (int x = 0; x < n; x++) {
            fft(re, im, x, n, n);
        }
        double[] mag = new double[n * n];
        for (int i = 0; i < mag.length; i++) {
            mag[i] = Math.hypot(re[i], im[i]);
        }
        return mag;
    }

    private static void fft(double[] re, double[] im, int offset, int stride, int n) {
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                int a = offset + i * stride, b = offset + j * stride;
                double tr = re[a];
                re[a] = re[b];
                re[b] = tr;
                double ti = im[a];
                im[a] = im[b];
                im[b] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int j = 0; j < len / 2; j++) {
                    int u = offset + (i + j) * stride;
                    int v = offset + (i + j + len / 2) * stride;
                    double tr = cr * re[v] - ci * im[v];
                    double ti = cr * im[v] + ci * re[v];
                    re[v] = re[u] - tr;
                    im[v] = im[u] - ti;
                    re[u] += tr;
                    im[u] += ti;
                    double ncr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = ncr;
                }
            }
        }
    }

    // -------------------------------------------------------------- wavelet

    /** 二维 Haar 小波特征（默认 2 层），返回每层 LL/LH/HL/HH 的能量/熵/标准差。 */
    public static Wavelet wavelet(BufferedImage img) {
        return wavelet(img, 2);
    }

    public static Wavelet wavelet(BufferedImage img, int levels) {
        if (img == null) {
            return null;
        }
        if (levels < 1 || levels > 7) {
            throw new IllegalArgumentException("wavelet levels 1..7");
        }
        final int n = 128;
        BufferedImage small = Pix.resize(img, n, n,
                img.getWidth() > n || img.getHeight() > n
                        ? Pix.Interpolation.AREA : Pix.Interpolation.BILINEAR);
        float[] gray = Pixels.of(small).grayFloat();
        double[] g = new double[n * n];
        for (int i = 0; i < g.length; i++) {
            g[i] = gray[i];
        }
        int size = n;
        double[] energy = new double[4 * levels];
        double[] entropy = new double[4 * levels];
        double[] std = new double[4 * levels];
        double totalEnergy = 0;
        for (int level = 0; level < levels && size >= 2; level++) {
            int next = size / 2;
            double[] approx = new double[next * next];
            double[] sumSq = new double[4];
            double[] sqLogSq = new double[4];
            int count = next * next;
            for (int y = 0; y < next; y++) {
                for (int x = 0; x < next; x++) {
                    int i00 = (2 * y) * size + 2 * x;
                    int i01 = i00 + 1;
                    int i10 = i00 + size;
                    int i11 = i10 + 1;
                    double a = g[i00], b = g[i01], c = g[i10], d = g[i11];
                    double[] coeff = {(a + b + c + d) / 2, (a + b - c - d) / 2,
                            (a - b + c - d) / 2, (a - b - c + d) / 2};
                    for (int k = 0; k < 4; k++) {
                        double v = coeff[k];
                        double sq = v * v;
                        sumSq[k] += sq;
                        if (sq > 0) {
                            sqLogSq[k] += sq * Math.log(sq);
                        }
                    }
                    approx[y * next + x] = coeff[0];
                }
            }
            for (int k = 0; k < 4; k++) {
                int idx = level * 4 + k;
                energy[idx] = sumSq[k];
                totalEnergy += sumSq[k];
                std[idx] = Math.sqrt(sumSq[k] / count);
                entropy[idx] = sumSq[k] <= 1e-12 ? 0
                        : Math.log(sumSq[k]) - sqLogSq[k] / sumSq[k];
            }
            g = approx;
            size = next;
        }
        if (totalEnergy > 0) {
            for (int i = 0; i < energy.length; i++) {
                energy[i] /= totalEnergy;
            }
        }
        return new Wavelet(energy, entropy, std);
    }

    public static float[] waveletVector(BufferedImage img) {
        Wavelet w = wavelet(img);
        if (w == null) {
            return null;
        }
        int len = w.energy().length;
        float[] out = new float[len * 3];
        for (int i = 0; i < len; i++) {
            out[i] = (float) w.energy()[i];
            out[len + i] = (float) w.entropy()[i];
            out[2 * len + i] = (float) w.std()[i];
        }
        return out;
    }

    // ------------------------------------------------------------ histogram

    public static float[] grayHistogram(BufferedImage img, int bins) {
        if (img == null) {
            return null;
        }
        if (bins < 1 || bins > 256) {
            throw new IllegalArgumentException("histogram bins 1..256");
        }
        int[] gray = Pixels.of(img).grayArray();
        int[] hist = new int[bins];
        for (int v : gray) {
            hist[Math.min(bins - 1, v * bins / 256)]++;
        }
        return normalized(hist);
    }

    public static HistogramStats histogramStats(BufferedImage img) {
        Statistical s = statistical(img);
        if (s == null) {
            return null;
        }
        int[] gray = Pixels.of(img).grayArray();
        int[] hist = new int[256];
        for (int v : gray) {
            hist[v]++;
        }
        double uniformity = 0;
        double entropy = 0;
        for (int count : hist) {
            if (count > 0) {
                double p = count / (double) gray.length;
                uniformity += p * p;
                entropy -= p * (Math.log(p) / Math.log(2));
            }
        }
        return new HistogramStats(entropy, uniformity, s.mean(), s.std());
    }

    // -------------------------------------------------------- unified API

    /** 特征类别，与常用图像特征分类保持一致。 */
    public enum FeatureType {
        STATISTICAL, TEXTURE, SHAPE, COLOR, FREQUENCY, WAVELET, GRADIENT, HISTOGRAM
    }

    public static float[] extract(BufferedImage img, FeatureType type) {
        if (img == null || type == null) {
            return null;
        }
        return switch (type) {
            case STATISTICAL -> statisticalVector(img);
            case TEXTURE -> textureVector(img);
            case SHAPE -> shapeVector(img);
            case COLOR -> colorVector(img);
            case FREQUENCY -> frequencyVector(img);
            case WAVELET -> waveletVector(img);
            case GRADIENT -> gradientVector(img);
            case HISTOGRAM -> grayHistogram(img, 64);
        };
    }

    /** 空间金字塔：level 0..levels-1 分别切 1、2×2、4×4… 网格，加权拼接特征。 */
    public static float[] spatialPyramid(BufferedImage img, FeatureType type) {
        return spatialPyramid(img, type, 3);
    }

    public static float[] spatialPyramid(BufferedImage img, FeatureType type, int levels) {
        if (img == null || type == null) {
            return null;
        }
        if (levels < 1 || levels > 4) {
            throw new IllegalArgumentException("pyramid levels 1..4");
        }
        float[] first = extract(img, type);
        if (first == null) {
            return null;
        }
        int cellLen = first.length;
        int cells = 0;
        for (int l = 0; l < levels; l++) {
            int g = 1 << l;
            cells += g * g;
        }
        float[] out = new float[cells * cellLen];
        int p = 0;
        double weightSum = 0;
        for (int l = 0; l < levels; l++) {
            weightSum += Math.pow(0.5, levels - 1 - l);
        }
        for (int l = 0; l < levels; l++) {
            int grid = 1 << l;
            float weight = (float) (Math.pow(0.5, levels - 1 - l) / weightSum);
            int w = img.getWidth(), h = img.getHeight();
            for (int gy = 0; gy < grid; gy++) {
                int y0 = gy * h / grid;
                int y1 = (gy + 1) * h / grid;
                for (int gx = 0; gx < grid; gx++) {
                    int x0 = gx * w / grid;
                    int x1 = (gx + 1) * w / grid;
                    if (x1 <= x0 || y1 <= y0) {
                        p += cellLen;
                        continue;
                    }
                    float[] cell = extract(Pix.crop(img, x0, y0, x1 - x0, y1 - y0), type);
                    if (cell != null) {
                        for (int i = 0; i < cellLen; i++) {
                            out[p + i] = cell[i] * weight;
                        }
                    }
                    p += cellLen;
                }
            }
        }
        return out;
    }

    public static Map<FeatureType, float[]> extractAll(BufferedImage img) {
        Map<FeatureType, float[]> out = new LinkedHashMap<>();
        if (img == null) {
            return out;
        }
        FeatureType[] types = FeatureType.values();
        float[][] values = new float[types.length][];
        // 大图并行会让 8 类特征同时复制整图，峰值内存成倍上升；超过 4MP 改为串行。
        if ((long) img.getWidth() * img.getHeight() > 4_000_000L) {
            for (int i = 0; i < types.length; i++) {
                values[i] = extract(img, types[i]);
            }
        } else {
            IntStream.range(0, types.length).parallel()
                    .forEach(i -> values[i] = extract(img, types[i]));
        }
        for (int i = 0; i < types.length; i++) {
            out.put(types[i], values[i]);
        }
        return out;
    }

    private static float[] textureVector(BufferedImage img) {
        Texture t = texture(img);
        return new float[]{(float) t.energy(), (float) t.contrast(),
                (float) t.correlation(), (float) t.homogeneity(), (float) t.entropy()};
    }

    private static float[] colorVector(BufferedImage img) {
        Color c = color(img);
        float[] out = new float[16];
        int p = 0;
        for (int i = 0; i < 3; i++) {
            out[p++] = (float) c.meanRGB()[i];
        }
        for (int i = 0; i < 3; i++) {
            out[p++] = (float) c.stdRGB()[i];
        }
        for (int i = 0; i < 3; i++) {
            out[p++] = (float) c.skewnessRGB()[i];
        }
        for (int i = 0; i < 3; i++) {
            out[p++] = (float) c.kurtosisRGB()[i];
        }
        out[p++] = (float) c.meanHue();
        out[p++] = (float) c.meanSaturation();
        out[p++] = (float) c.meanValue();
        out[p] = (float) c.colorVariance();
        return out;
    }

    private static float[] shapeVector(BufferedImage img) {
        List<Pix.Region> regions = Pix.regions(img, 128, 1);
        if (regions.isEmpty()) {
            return new float[8];
        }
        Pix.Region best = regions.get(0);
        for (Pix.Region r : regions) {
            if (r.netArea() > best.netArea()) {
                best = r;
            }
        }
        Shape s = shape(best);
        return new float[]{(float) s.area(), (float) s.perimeter(),
                (float) s.compactness(), (float) s.aspectRatio(),
                (float) s.circularity(), (float) s.eccentricity(),
                (float) s.solidity(), (float) s.extent()};
    }

    // ------------------------------------------------------------ descriptor

    /**
     * 定长特征向量：64×64（AREA 缩放）上的 HOG(8,9) + 原图 LBP(256)
     * + RGB 8 档(512) + HSV 16×4×4(256)，总长 2788。
     */
    public static float[] vector(BufferedImage img) {
        if (img == null) {
            return null;
        }
        BufferedImage small = Pix.resize(img, 64, 64,
                img.getWidth() > 64 || img.getHeight() > 64
                        ? Pix.Interpolation.AREA : Pix.Interpolation.BILINEAR);
        float[] hog = hog(small, 8, 9);
        float[] lbp = lbp(img);
        float[] rgb = rgbHistogram(img, 8);
        float[] hsv = hsvHistogram(img, 16, 4, 4);
        float[] out = new float[hog.length + lbp.length + rgb.length + hsv.length];
        int p = 0;
        p = copy(hog, out, p);
        p = copy(lbp, out, p);
        p = copy(rgb, out, p);
        copy(hsv, out, p);
        return out;
    }

    private static int copy(float[] src, float[] dst, int offset) {
        System.arraycopy(src, 0, dst, offset, src.length);
        return offset + src.length;
    }

    private static float[] normalized(int[] hist) {
        long total = 0;
        for (int v : hist) {
            total += v;
        }
        float[] out = new float[hist.length];
        if (total == 0) {
            return out;
        }
        float scale = 1f / total;
        for (int i = 0; i < hist.length; i++) {
            out[i] = hist[i] * scale;
        }
        return out;
    }

    private static void normalize(float[] v) {
        double sum = 0;
        for (float x : v) {
            sum += x;
        }
        if (sum <= 0) {
            return;
        }
        for (int i = 0; i < v.length; i++) {
            v[i] /= (float) sum;
        }
    }

    // ---------------------------------------------------------------- records

    /** 灰度统计特征。 */
    public record Statistical(double mean, double std, double variance, double skewness,
                              double kurtosis, int min, int max, double median,
                              double entropy) {
    }

    /** 频域特征。 */
    public record Frequency(double lowRatio, double midRatio, double highRatio,
                            double entropy, double meanLogMagnitude,
                            double stdLogMagnitude) {
    }

    /** Haar 小波特征；数组按层展开，每层顺序为 LL/LH/HL/HH。 */
    public record Wavelet(double[] energy, double[] entropy, double[] std) {
    }

    /** 梯度特征与方向直方图。 */
    public record Gradient(double meanMagnitude, double stdMagnitude, double edgeDensity,
                           double coherence, float[] orientation) {
    }

    /** 直方图统计。 */
    public record HistogramStats(double entropy, double uniformity, double mean, double std) {
    }

    /** GLCM 纹理特征。 */
    public record Texture(double energy, double contrast, double correlation,
                          double homogeneity, double entropy) {
    }

    /** 颜色统计特征；RGB 数组按 R/G/B 排列，kurtosis 为超额峰度。 */
    public record Color(double[] meanRGB, double[] stdRGB, double[] skewnessRGB,
                        double[] kurtosisRGB, double meanHue, double meanSaturation,
                        double meanValue, double colorVariance) {
    }

    /** 形状特征；面积/周长基于像素边界轮廓。 */
    public record Shape(int x, int y, int width, int height, double area, double perimeter,
                        double compactness, double aspectRatio, double circularity,
                        double eccentricity, double solidity, double extent) {
    }
}
