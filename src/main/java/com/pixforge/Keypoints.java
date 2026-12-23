package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.SplittableRandom;

/**
 * 轻量关键点与二进制描述子：FAST-9、强度质心方向、旋转 BRIEF（ORB 风格）、Hamming 匹配。
 * <p>
 * 单尺度、纯 Java，适合作为 ORB 的轻量替代；不包含金字塔与学习型 BRIEF 采样。
 */
public final class Keypoints {

    /** ORB 描述子布局版本。 */
    public static final int DESCRIPTOR_VERSION = 1;

    private Keypoints() {
    }

    public record KeyPoint(double x, double y, double angle, double response, int octave) {
    }

    /** 256 bit 描述子，bits 长度固定为 4。 */
    public record Descriptor(KeyPoint keyPoint, long[] bits) {
    }

    public record Match(int queryIndex, int trainIndex, int distance) {
    }

    private static final int[][] CIRCLE = {
            {0, -3}, {1, -3}, {2, -2}, {3, -1}, {3, 0}, {3, 1}, {2, 2}, {1, 3},
            {0, 3}, {-1, 3}, {-2, 2}, {-3, 1}, {-3, 0}, {-3, -1}, {-2, -2}, {-1, -3}
    };

    private static final int PAIRS = 256;
    private static final int[] PATTERN = buildPattern();

    private static int[] buildPattern() {
        SplittableRandom random = new SplittableRandom(0x9E3779B9L);
        int[] p = new int[PAIRS * 4];
        for (int i = 0; i < PAIRS; i++) {
            p[4 * i] = random.nextInt(31) - 15;
            p[4 * i + 1] = random.nextInt(31) - 15;
            p[4 * i + 2] = random.nextInt(31) - 15;
            p[4 * i + 3] = random.nextInt(31) - 15;
        }
        return p;
    }

    public static List<KeyPoint> fast(BufferedImage img) {
        return fast(img, 20);
    }

    /** FAST-9 + 3×3 非极大值抑制。 */
    public static List<KeyPoint> fast(BufferedImage img, int threshold) {
        return fast(img, threshold, 0);
    }

    /** maxFeatures>0 时用有界优先队列只保留响应最强的点，限制峰值内存。 */
    public static List<KeyPoint> fast(BufferedImage img, int threshold, int maxFeatures) {
        if (threshold < 0) {
            throw new IllegalArgumentException("threshold must be >= 0");
        }
        if (maxFeatures < 0) {
            throw new IllegalArgumentException("maxFeatures must be >= 0");
        }
        if (threshold > 255) {
            return List.of();   // 8-bit 图像不可能有更大对比度
        }
        if (img == null) {
            return List.of();
        }
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] gray = s.grayArray();
        int[] scores = new int[w * h];
        for (int y = 3; y < h - 3; y++) {
            for (int x = 3; x < w - 3; x++) {
                int c = gray[y * w + x];
                boolean bright = false, dark = false;
                int brightRun = 0, darkRun = 0;
                for (int i = 0; i < 32; i++) {
                    int[] off = CIRCLE[i % 16];
                    int v = gray[(y + off[1]) * w + x + off[0]];
                    if (v > c + threshold) {
                        brightRun++;
                        if (brightRun >= 9) {
                            bright = true;
                        }
                    } else {
                        brightRun = 0;
                    }
                    if (v < c - threshold) {
                        darkRun++;
                        if (darkRun >= 9) {
                            dark = true;
                        }
                    } else {
                        darkRun = 0;
                    }
                }
                if (!bright && !dark) {
                    continue;
                }
                int score = 0;
                for (int[] off : CIRCLE) {
                    score += Math.abs(gray[(y + off[1]) * w + x + off[0]] - c);
                }
                scores[y * w + x] = score;
            }
        }
        List<KeyPoint> out = new ArrayList<>();
        PriorityQueue<KeyPoint> keep = maxFeatures > 0 && maxFeatures < Integer.MAX_VALUE
                ? new PriorityQueue<>(Comparator.comparingDouble(KeyPoint::response)) : null;
        for (int y = 4; y < h - 4; y++) {
            for (int x = 4; x < w - 4; x++) {
                int score = scores[y * w + x];
                if (score <= 0) {
                    continue;
                }
                boolean max = true;
                for (int dy = -1; dy <= 1 && max; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (scores[(y + dy) * w + x + dx] > score) {
                            max = false;
                            break;
                        }
                    }
                }
                if (!max) {
                    continue;
                }
                double[] angle = orientation(gray, w, h, x, y);
                KeyPoint kp = new KeyPoint(x, y, angle[0], score, 0);
                if (keep == null) {
                    out.add(kp);
                } else {
                    keep.offer(kp);
                    if (keep.size() > maxFeatures) {
                        keep.poll();
                    }
                }
            }
        }
        if (keep != null) {
            out = new ArrayList<>(keep);
        }
        out.sort(Comparator.comparingDouble(KeyPoint::response).reversed());
        return out;
    }

    /** 强度质心方向（弧度，0..2π）。 */
    private static double[] orientation(int[] gray, int w, int h, int cx, int cy) {
        double m10 = 0, m01 = 0;
        int radius = 7;
        for (int dy = -radius; dy <= radius; dy++) {
            int y = Math.max(0, Math.min(h - 1, cy + dy));
            for (int dx = -radius; dx <= radius; dx++) {
                int x = Math.max(0, Math.min(w - 1, cx + dx));
                int v = gray[y * w + x];
                m10 += dx * v;
                m01 += dy * v;
            }
        }
        double angle = Math.atan2(m01, m10);
        if (angle < 0) {
            angle += 2 * Math.PI;
        }
        return new double[]{angle};
    }

    public static List<Descriptor> orb(BufferedImage img) {
        return orb(img, 500, 20);
    }

    public static List<Descriptor> orb(BufferedImage img, int maxFeatures) {
        return orb(img, maxFeatures, 20);
    }

    public static List<Descriptor> orb(BufferedImage img, int maxFeatures, int fastThreshold) {
        if (img == null) {
            return List.of();
        }
        if (maxFeatures < 1) {
            throw new IllegalArgumentException("maxFeatures must be >= 1");
        }
        Pixels s = Pixels.of(img);
        List<KeyPoint> keypoints = fast(img, fastThreshold, maxFeatures);
        int limit = Math.min(maxFeatures, keypoints.size());
        List<Descriptor> out = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            KeyPoint kp = keypoints.get(i);
            out.add(new Descriptor(kp, brief(s, kp)));
        }
        return out;
    }

    private static long[] brief(Pixels s, KeyPoint kp) {
        long[] bits = new long[4];
        double cos = Math.cos(kp.angle()), sin = Math.sin(kp.angle());
        for (int i = 0; i < PAIRS; i++) {
            int ax = PATTERN[4 * i], ay = PATTERN[4 * i + 1];
            int bx = PATTERN[4 * i + 2], by = PATTERN[4 * i + 3];
            double rax = ax * cos - ay * sin;
            double ray = ax * sin + ay * cos;
            double rbx = bx * cos - by * sin;
            double rby = bx * sin + by * cos;
            int pa = s.sampleBilinear(kp.x() + rax, kp.y() + ray);
            int pb = s.sampleBilinear(kp.x() + rbx, kp.y() + rby);
            int va = Pixels.gray(Pixels.r(pa), Pixels.g(pa), Pixels.b(pa));
            int vb = Pixels.gray(Pixels.r(pb), Pixels.g(pb), Pixels.b(pb));
            if (va < vb) {
                bits[i >>> 6] |= 1L << (i & 63);
            }
        }
        return bits;
    }

    public static int hamming(long[] a, long[] b) {
        if (a == null || b == null || a.length != b.length) {
            throw new IllegalArgumentException("descriptors must have the same length");
        }
        int d = 0;
        for (int i = 0; i < a.length; i++) {
            d += Long.bitCount(a[i] ^ b[i]);
        }
        return d;
    }

    public static List<Match> match(List<Descriptor> query, List<Descriptor> train) {
        return match(query, train, 0.75);
    }

    /** Lowe ratio test；ratio<=0 时只保留最近邻。 */
    public static List<Match> match(List<Descriptor> query, List<Descriptor> train, double ratio) {
        if (!Double.isFinite(ratio)) {
            throw new IllegalArgumentException("ratio must be finite");
        }
        if (query == null || train == null || train.isEmpty()) {
            return List.of();
        }
        List<Match> out = new ArrayList<>();
        for (int i = 0; i < query.size(); i++) {
            int best = Integer.MAX_VALUE, second = Integer.MAX_VALUE;
            int bestIndex = -1;
            for (int j = 0; j < train.size(); j++) {
                int d = hamming(query.get(i).bits(), train.get(j).bits());
                if (d < best) {
                    second = best;
                    best = d;
                    bestIndex = j;
                } else if (d < second) {
                    second = d;
                }
            }
            if (bestIndex >= 0 && (ratio <= 0 || second == Integer.MAX_VALUE
                    || best < ratio * second)) {
                out.add(new Match(i, bestIndex, best));
            }
        }
        return out;
    }
}
