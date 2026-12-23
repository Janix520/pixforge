package com.pixforge;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 二值化与分割：全局阈值、Otsu、自适应均值、Sauvola、Niblack、
 * Bernsen、局部 Otsu、区域生长、泛洪填充。
 */
final class Thresholding {

    private Thresholding() {
    }

    private static final int BLACK = 0xFF000000;
    private static final int WHITE = 0xFFFFFFFF;

    static BufferedImage threshold(BufferedImage img, int threshold) {
        Pixels s = Pixels.of(img);
        int[] gray = s.grayArray();
        int[] out = new int[gray.length];
        for (int i = 0; i < gray.length; i++) {
            out[i] = gray[i] <= threshold ? BLACK : WHITE;
        }
        return Pixels.of(s.width, s.height, out).toImage();
    }

    static int otsuThreshold(BufferedImage img) {
        return otsuThreshold(Pixels.of(img).grayArray());
    }

    static BufferedImage otsu(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int[] gray = s.grayArray();
        return thresholdFromGray(s, gray, otsuThreshold(gray));
    }

    static BufferedImage adaptiveThreshold(BufferedImage img, int windowSize, double c) {
        return localThreshold(img, windowSize,
                (pixel, mean, std) -> pixel < mean - c);
    }

    static BufferedImage sauvola(BufferedImage img, int windowSize, double k) {
        double kk = k;
        return localThreshold(img, windowSize,
                (pixel, mean, std) -> pixel < mean * (1 + kk * (std / 128 - 1)));
    }

    static BufferedImage niblack(BufferedImage img, int windowSize, double k) {
        double kk = k;
        return localThreshold(img, windowSize,
                (pixel, mean, std) -> pixel < mean + kk * std);
    }

    @FunctionalInterface
    private interface LocalFormula {
        boolean foreground(int pixel, double mean, double std);
    }

    /**
     * 局部阈值通用框架：水平方向用每行前缀和求窗口统计，垂直方向用滑动列累加。
     * 窗口在图像边缘处自然截断（与参考实现一致），复杂度 O(n)。
     */
    private static BufferedImage localThreshold(BufferedImage img, int windowSize, LocalFormula f) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int win = oddWindow((int) Math.min(windowSize, 2L * Math.max(w, h) + 1));
        int[] gray = s.grayArray();
        int[] out = new int[gray.length];
        int radius = win / 2;
        // 窗口在边缘会截断，实际最多只用 h 行；避免超大窗口分配巨型环形缓冲。
        int ring = Math.min(win, h);
        long[][] ringSum = new long[ring][w];
        long[][] ringSq = new long[ring][w];
        long[] ps = new long[w + 1];
        long[] pq = new long[w + 1];
        long[] colSum = new long[w];
        long[] colSq = new long[w];

        int top = 0;
        int bottom = Math.min(h, radius + 1);
        for (int y = top; y < bottom; y++) {
            computeRow(gray, w, y, radius, ps, pq, ringSum[y % ring], ringSq[y % ring]);
            addRow(colSum, colSq, ringSum[y % ring], ringSq[y % ring], 1);
        }
        for (int y = 0; y < h; y++) {
            if (y > 0) {
                int newTop = Math.max(0, y - radius);
                int newBottom = Math.min(h, y + radius + 1);
                while (top < newTop) {
                    addRow(colSum, colSq, ringSum[top % ring], ringSq[top % ring], -1);
                    top++;
                }
                while (bottom < newBottom) {
                    computeRow(gray, w, bottom, radius, ps, pq, ringSum[bottom % ring], ringSq[bottom % ring]);
                    addRow(colSum, colSq, ringSum[bottom % ring], ringSq[bottom % ring], 1);
                    bottom++;
                }
            }
            int rowCount = bottom - top;
            for (int x = 0; x < w; x++) {
                int left = Math.max(0, x - radius);
                int right = Math.min(w, x + radius + 1);
                long count = (long) rowCount * (right - left);
                double mean = colSum[x] / (double) count;
                double var = colSq[x] / (double) count - mean * mean;
                if (var < 0) {
                    var = 0;
                }
                double std = Math.sqrt(var);
                int i = y * w + x;
                out[i] = f.foreground(gray[i], mean, std) ? BLACK : WHITE;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static void computeRow(int[] gray, int w, int y, int radius,
                                   long[] ps, long[] pq, long[] outSum, long[] outSq) {
        int row = y * w;
        ps[0] = 0;
        pq[0] = 0;
        for (int x = 0; x < w; x++) {
            int v = gray[row + x];
            ps[x + 1] = ps[x] + v;
            pq[x + 1] = pq[x] + (long) v * v;
        }
        for (int x = 0; x < w; x++) {
            int left = Math.max(0, x - radius);
            int right = Math.min(w, x + radius + 1);
            outSum[x] = ps[right] - ps[left];
            outSq[x] = pq[right] - pq[left];
        }
    }

    private static void addRow(long[] colSum, long[] colSq, long[] rowSum, long[] rowSq, int sign) {
        for (int x = 0; x < colSum.length; x++) {
            colSum[x] += sign * rowSum[x];
            colSq[x] += sign * rowSq[x];
        }
    }

    static BufferedImage bernsen(BufferedImage img, int windowSize, double weight, int minContrast) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int win = oddWindow((int) Math.min(windowSize, 2L * Math.max(w, h) + 1));
        int[] gray = s.grayArray();
        int[] out = new int[gray.length];
        int r = win / 2;
        double w1 = weight, w2 = 1 - weight;
        s.forRows(y -> {
            for (int x = 0; x < w; x++) {
                int min = 255, max = 0;
                for (int dy = Math.max(0, y - r); dy < Math.min(h, y + r + 1); dy++) {
                    int row = dy * w;
                    for (int dx = Math.max(0, x - r); dx < Math.min(w, x + r + 1); dx++) {
                        int v = gray[row + dx];
                        if (v < min) min = v;
                        if (v > max) max = v;
                    }
                }
                int i = y * w + x;
                boolean fg = max - min >= minContrast && gray[i] <= w1 * max + w2 * min;
                out[i] = fg ? BLACK : WHITE;
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    static BufferedImage adaptiveOtsu(BufferedImage img, int windowSize) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int win = oddWindow((int) Math.min(windowSize, 2L * Math.max(w, h) + 1));
        int[] gray = s.grayArray();
        int[] out = new int[gray.length];
        int r = win / 2;
        s.forRows(y -> {
            int[] hist = new int[256];
            for (int x = 0; x < w; x++) {
                Arrays.fill(hist, 0);
                for (int dy = Math.max(0, y - r); dy < Math.min(h, y + r + 1); dy++) {
                    int row = dy * w;
                    for (int dx = Math.max(0, x - r); dx < Math.min(w, x + r + 1); dx++) {
                        hist[gray[row + dx]]++;
                    }
                }
                int i = y * w + x;
                out[i] = gray[i] <= otsuThresholdHist(hist) ? BLACK : WHITE;
            }
        });
        return Pixels.of(w, h, out).toImage();
    }

    private static int otsuThreshold(int[] gray) {
        int[] hist = new int[256];
        for (int v : gray) {
            hist[v]++;
        }
        return otsuThresholdHist(hist);
    }

    /** 经典 Otsu：最大化类间方差。 */
    static int otsuThresholdHist(int[] hist) {
        int total = 0;
        double sum = 0;
        for (int i = 0; i < 256; i++) {
            total += hist[i];
            sum += (double) i * hist[i];
        }
        int wB = 0;
        double sumB = 0;
        double best = -1;
        int bestT = 0;
        for (int t = 0; t < 255; t++) {
            wB += hist[t];
            if (wB == 0) {
                continue;
            }
            int wF = total - wB;
            if (wF == 0) {
                break;
            }
            sumB += (double) t * hist[t];
            double mB = sumB / wB;
            double mF = (sum - sumB) / wF;
            double var = (mB - mF) * (mB - mF) * wB * wF;
            if (var > best) {
                best = var;
                bestT = t;
            }
        }
        return bestT;
    }

    private static BufferedImage thresholdFromGray(Pixels s, int[] gray, int threshold) {
        int[] out = new int[gray.length];
        for (int i = 0; i < gray.length; i++) {
            out[i] = gray[i] <= threshold ? BLACK : WHITE;
        }
        return Pixels.of(s.width, s.height, out).toImage();
    }

    private static int oddWindow(int size) {
        if (size < 1) {
            throw new IllegalArgumentException("window size must be >= 1: " + size);
        }
        return size % 2 == 0 ? size + 1 : size;
    }

    /** 区域生长：从种子点出发，按灰度容差收集 8 连通区域，区域外置黑。 */
    static BufferedImage regionGrow(BufferedImage img, int seedX, int seedY, int tolerance) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        if (seedX < 0 || seedY < 0 || seedX >= w || seedY >= h) {
            throw new IllegalArgumentException("seed out of bounds: " + seedX + "," + seedY);
        }
        int[] gray = s.grayArray();
        boolean[] visited = new boolean[w * h];
        int[] stack = new int[w * h];
        int[] out = new int[w * h];
        Arrays.fill(out, BLACK);
        int seed = seedY * w + seedX;
        int target = gray[seed];
        int top = 0;
        stack[top++] = seed;
        visited[seed] = true;
        int tol = Math.max(0, tolerance);
        while (top > 0) {
            int i = stack[--top];
            out[i] = s.argb[i];
            int x = i % w, y = i / w;
            for (int dy = -1; dy <= 1; dy++) {
                int ny = y + dy;
                if (ny < 0 || ny >= h) continue;
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dy == 0) continue;
                    int nx = x + dx;
                    if (nx < 0 || nx >= w) continue;
                    int j = ny * w + nx;
                    if (!visited[j] && Math.abs(gray[j] - target) <= tol) {
                        visited[j] = true;
                        stack[top++] = j;
                    }
                }
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    /** 泛洪填充：4 邻域，按颜色容差替换为指定颜色。 */
    static BufferedImage floodFill(BufferedImage img, int seedX, int seedY, int rgb, int tolerance) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        if (seedX < 0 || seedY < 0 || seedX >= w || seedY >= h) {
            throw new IllegalArgumentException("seed out of bounds: " + seedX + "," + seedY);
        }
        int fill = 0xFF000000 | (rgb & 0x00FFFFFF);
        int seed = seedY * w + seedX;
        int target = s.argb[seed];
        int[] out = s.argb.clone();
        if (target == fill) {
            return Pixels.of(w, h, out).toImage();
        }
        boolean[] visited = new boolean[w * h];
        int[] queue = new int[w * h];
        int head = 0, tail = 0;
        queue[tail++] = seed;
        visited[seed] = true;
        int tol = Math.max(0, tolerance);
        while (head < tail) {
            int i = queue[head++];
            out[i] = fill;
            int x = i % w, y = i / w;
            if (x > 0) tail = push(i - 1, target, tol, s, visited, queue, tail);
            if (x + 1 < w) tail = push(i + 1, target, tol, s, visited, queue, tail);
            if (y > 0) tail = push(i - w, target, tol, s, visited, queue, tail);
            if (y + 1 < h) tail = push(i + w, target, tol, s, visited, queue, tail);
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static int push(int i, int target, int tol, Pixels s, boolean[] visited,
                            int[] queue, int tail) {
        if (!visited[i] && closeColor(s.argb[i], target, tol)) {
            visited[i] = true;
            queue[tail++] = i;
        }
        return tail;
    }

    private static boolean closeColor(int a, int b, int tol) {
        return Math.abs(Pixels.r(a) - Pixels.r(b)) <= tol
                && Math.abs(Pixels.g(a) - Pixels.g(b)) <= tol
                && Math.abs(Pixels.b(a) - Pixels.b(b)) <= tol;
    }

    /**
     * 8 连通域标记：灰度 <= threshold 的像素视为前景（默认 128，即深色/黑色）。
     * 小于 minSize 的连通块不着色、不计数。
     */
    static BufferedImage labelComponents(BufferedImage img, int threshold, int minSize) {
        Pixels s = Pixels.of(img);
        Comp c = componentLabels(s.grayArray(), s.width, s.height, threshold);
        int[] sizes = sizes(c);
        int min = Math.max(1, minSize);
        int[] colors = new int[c.next];
        for (int k = 1; k < c.next; k++) {
            if (sizes[k] >= min) {
                colors[k] = 0xFF000000 | (Color.HSBtoRGB(
                        (float) ((k * 0.61803398875) % 1.0), 0.62f, 0.95f) & 0x00FFFFFF);
            }
        }
        int[] out = new int[s.argb.length];
        Arrays.fill(out, 0xFF000000);
        for (int i = 0; i < out.length; i++) {
            if (c.labels[i] != -1) {
                int root = find(c.parent, c.labels[i]);
                if (colors[root] != 0) {
                    out[i] = colors[root];
                }
            }
        }
        return Pixels.of(s.width, s.height, out).toImage();
    }

    static int countComponents(BufferedImage img, int threshold, int minSize) {
        Pixels s = Pixels.of(img);
        Comp c = componentLabels(s.grayArray(), s.width, s.height, threshold);
        int[] sizes = sizes(c);
        int min = Math.max(1, minSize);
        int count = 0;
        for (int k = 1; k < c.next; k++) {
            if (sizes[k] >= min) {
                count++;
            }
        }
        return count;
    }

    private static int[] sizes(Comp c) {
        int[] sizes = new int[c.next];
        for (int label : c.labels) {
            if (label != -1) {
                sizes[find(c.parent, label)]++;
            }
        }
        return sizes;
    }

    private static final class Comp {
        final int[] labels;
        final int[] parent;
        final int next;

        Comp(int[] labels, int[] parent, int next) {
            this.labels = labels;
            this.parent = parent;
            this.next = next;
        }
    }

    /** 两遍扫描的第一步：8 连通、并查集标记；-1 表示背景。 */
    private static Comp componentLabels(int[] gray, int w, int h, int threshold) {
        int n = w * h;
        int[] labels = new int[n];
        Arrays.fill(labels, -1);
        int[] parent = new int[n + 1];
        for (int k = 1; k <= n; k++) {
            parent[k] = k;
        }
        int next = 1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (gray[i] > threshold) {
                    continue;
                }
                int best = 0;
                if (x > 0 && labels[i - 1] != -1) {
                    best = mergeRoots(parent, best, find(parent, labels[i - 1]));
                }
                if (y > 0) {
                    if (labels[i - w] != -1) {
                        best = mergeRoots(parent, best, find(parent, labels[i - w]));
                    }
                    if (x > 0 && labels[i - w - 1] != -1) {
                        best = mergeRoots(parent, best, find(parent, labels[i - w - 1]));
                    }
                    if (x + 1 < w && labels[i - w + 1] != -1) {
                        best = mergeRoots(parent, best, find(parent, labels[i - w + 1]));
                    }
                }
                if (best == 0) {
                    best = next++;
                }
                labels[i] = best;
            }
        }
        return new Comp(labels, parent, next);
    }

    private static int mergeRoots(int[] parent, int a, int b) {
        if (a == 0) {
            return b;
        }
        int lo = Math.min(a, b), hi = Math.max(a, b);
        if (lo != hi) {
            parent[hi] = lo;
        }
        return lo;
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    static List<Pix.Component> components(BufferedImage img, int threshold, int minSize) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height, n = w * h;
        int[] gray = s.grayArray();
        Comp c = componentLabels(gray, w, h, threshold);
        int[] sizes = sizes(c);
        int[] minX = new int[c.next], minY = new int[c.next];
        int[] maxX = new int[c.next], maxY = new int[c.next];
        Arrays.fill(minX, Integer.MAX_VALUE);
        Arrays.fill(minY, Integer.MAX_VALUE);
        Arrays.fill(maxX, -1);
        Arrays.fill(maxY, -1);
        List<List<int[]>> boundary = new ArrayList<>(c.next);
        for (int i = 0; i < c.next; i++) {
            boundary.add(null);
        }
        int min = Math.max(1, minSize);
        for (int i = 0; i < n; i++) {
            if (c.labels[i] == -1) {
                continue;
            }
            int root = find(c.parent, c.labels[i]);
            if (sizes[root] < min) {
                continue;
            }
            int x = i % w, y = i / w;
            minX[root] = Math.min(minX[root], x);
            maxX[root] = Math.max(maxX[root], x);
            minY[root] = Math.min(minY[root], y);
            maxY[root] = Math.max(maxY[root], y);
            if (isBoundary(gray, w, h, threshold, x, y)) {
                if (boundary.get(root) == null) {
                    boundary.set(root, new ArrayList<>());
                }
                boundary.get(root).add(new int[]{x, y});
            }
        }
        List<Pix.Component> out = new ArrayList<>();
        for (int root = 1; root < c.next; root++) {
            if (sizes[root] < min || boundary.get(root) == null) {
                continue;
            }
            double[][] hull = convexHull(boundary.get(root));
            Pix.Rect rect = minAreaRect(hull);
            out.add(new Pix.Component(minX[root], minY[root],
                    maxX[root] - minX[root] + 1, maxY[root] - minY[root] + 1,
                    sizes[root], rect));
        }
        out.sort(Comparator.comparingInt(Pix.Component::y).thenComparingInt(Pix.Component::x));
        return out;
    }

    private static boolean isBoundary(int[] gray, int w, int h, int threshold, int x, int y) {
        if (x == 0 || y == 0 || x + 1 == w || y + 1 == h) {
            return true;
        }
        int i = y * w + x;
        return gray[i - 1] > threshold || gray[i + 1] > threshold
                || gray[i - w] > threshold || gray[i + w] > threshold;
    }

    private static double[][] convexHull(List<int[]> points) {
        int n = points.size();
        if (n == 0) {
            return new double[0][];
        }
        double[][] p = new double[n][2];
        for (int i = 0; i < n; i++) {
            p[i][0] = points.get(i)[0];
            p[i][1] = points.get(i)[1];
        }
        Arrays.sort(p, Comparator.<double[]>comparingDouble(v -> v[0])
                .thenComparingDouble(v -> v[1]));
        if (n <= 2) {
            return p;
        }
        double[][] hull = new double[2 * n][];
        int k = 0;
        for (double[] pt : p) {
            while (k >= 2 && cross(hull[k - 2], hull[k - 1], pt) <= 0) {
                k--;
            }
            hull[k++] = pt;
        }
        int t = k + 1;
        for (int i = n - 2; i >= 0; i--) {
            double[] pt = p[i];
            while (k >= t && cross(hull[k - 2], hull[k - 1], pt) <= 0) {
                k--;
            }
            hull[k++] = pt;
        }
        return Arrays.copyOf(hull, Math.max(0, k - 1));
    }

    private static double cross(double[] a, double[] b, double[] c) {
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
    }

    static Pix.Rect minAreaRect(double[][] hull) {
        return minAreaRect(hull, 1);
    }

    static Pix.Rect minAreaRect(double[][] hull, double padding) {
        int n = hull.length;
        if (n == 0) {
            return new Pix.Rect(0, 0, 0, 0, 0);
        }
        if (n == 1) {
            return new Pix.Rect(hull[0][0], hull[0][1],
                    Math.max(1, padding), Math.max(1, padding), 0);
        }
        if (n == 2) {
            double dx = hull[1][0] - hull[0][0];
            double dy = hull[1][1] - hull[0][1];
            double length = Math.hypot(dx, dy) + padding;
            double angle = normalizeAngle(Math.toDegrees(Math.atan2(dy, dx)));
            return new Pix.Rect((hull[0][0] + hull[1][0]) / 2,
                    (hull[0][1] + hull[1][1]) / 2, Math.max(1, length),
                    Math.max(1, padding), angle);
        }
        double bestArea = Double.MAX_VALUE;
        double bcx = 0, bcy = 0, bw = 0, bh = 0, ba = 0;
        for (int i = 0; i < n; i++) {
            double[] p = hull[i], q = hull[(i + 1) % n];
            double dx = q[0] - p[0], dy = q[1] - p[1];
            double len = Math.hypot(dx, dy);
            if (len == 0) {
                continue;
            }
            double ex = dx / len, ey = dy / len;
            double nx = -ey, ny = ex;
            double minE = Double.MAX_VALUE, maxE = -Double.MAX_VALUE;
            double minN = Double.MAX_VALUE, maxN = -Double.MAX_VALUE;
            for (double[] pt : hull) {
                double e = pt[0] * ex + pt[1] * ey;
                double v = pt[0] * nx + pt[1] * ny;
                minE = Math.min(minE, e);
                maxE = Math.max(maxE, e);
                minN = Math.min(minN, v);
                maxN = Math.max(maxN, v);
            }
            double width = maxE - minE + padding;
            double height = maxN - minN + padding;
            double area = width * height;
            if (area < bestArea) {
                bestArea = area;
                double ce = (minE + maxE) / 2;
                double cn = (minN + maxN) / 2;
                bcx = ex * ce + nx * cn;
                bcy = ey * ce + ny * cn;
                bw = width;
                bh = height;
                ba = Math.toDegrees(Math.atan2(ey, ex));
            }
        }
        if (bw < bh) {
            double t = bw;
            bw = bh;
            bh = t;
            ba += 90;
        }
        return new Pix.Rect(bcx, bcy, bw, bh, normalizeAngle(ba));
    }

    private static double normalizeAngle(double angle) {
        double a = angle % 180;
        if (a >= 90) {
            a -= 180;
        } else if (a < -90) {
            a += 180;
        }
        return a;
    }
}
