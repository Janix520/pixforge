package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 形状/拓扑分析：像素边界轮廓、孔洞、凸包、耳切三角剖分与 Delaunay。
 * <p>
 * 轮廓沿像素边界走（坐标是整数网格），因此面积与实际像素覆盖一致；外轮廓为正面积方向，
 * 孔洞轮廓为负面积方向。
 */
final class Shapes {

    private Shapes() {
    }

    private static final double EPS = 1e-9;

    private static final class Loop {
        final List<Pix.Point> points;
        final double area;

        Loop(List<Pix.Point> points, double area) {
            this.points = points;
            this.area = area;
        }
    }

    // ---------------------------------------------------------------- regions

    static List<Pix.Region> regions(BufferedImage img, int threshold, int minSize) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] gray = s.grayArray();
        boolean[] fg = new boolean[gray.length];
        boolean any = false;
        for (int i = 0; i < gray.length; i++) {
            fg[i] = gray[i] <= threshold;
            any |= fg[i];
        }
        if (!any) {
            return List.of();
        }
        List<List<Pix.Point>> loops = boundaryLoops(fg, w, h);
        List<Loop> outers = new ArrayList<>();
        List<Loop> holes = new ArrayList<>();
        for (List<Pix.Point> points : loops) {
            double area = signedArea(points);
            if (area > EPS) {
                outers.add(new Loop(points, area));
            } else if (area < -EPS) {
                holes.add(new Loop(points, -area));
            }
        }
        List<List<Loop>> assigned = new ArrayList<>(outers.size());
        for (int i = 0; i < outers.size(); i++) {
            assigned.add(new ArrayList<>());
        }
        for (Loop hole : holes) {
            int best = -1;
            double bestArea = Double.MAX_VALUE;
            for (int i = 0; i < outers.size(); i++) {
                Loop outer = outers.get(i);
                int inside = 0;
                for (Pix.Point p : hole.points) {
                    if (pointInPolygon(p, outer.points)) {
                        inside++;
                    }
                }
                if (inside >= Math.max(2, hole.points.size() * 3 / 4)
                        && outer.area < bestArea) {
                    best = i;
                    bestArea = outer.area;
                }
            }
            if (best >= 0) {
                assigned.get(best).add(hole);
            }
        }
        List<Pix.Region> out = new ArrayList<>();
        int min = Math.max(1, minSize);
        for (int i = 0; i < outers.size(); i++) {
            Loop outer = outers.get(i);
            List<Pix.Contour> holeContours = new ArrayList<>();
            double holeArea = 0;
            for (Loop hole : assigned.get(i)) {
                holeContours.add(new Pix.Contour(hole.points, hole.area));
                holeArea += hole.area;
            }
            double net = outer.area - holeArea;
            if (net < min) {
                continue;
            }
            List<Pix.Point> hull = convexHull(outer.points);
            Pix.Rect rect = minRect(hull, 0);
            out.add(new Pix.Region(outer.points, hull, holeContours,
                    outer.area, net, rect));
        }
        out.sort(Comparator.comparingDouble((Pix.Region r) -> minY(r.outline()))
                .thenComparingDouble(r -> minX(r.outline())));
        return out;
    }

    private static double minY(List<Pix.Point> points) {
        double v = Double.MAX_VALUE;
        for (Pix.Point p : points) {
            v = Math.min(v, p.y());
        }
        return v;
    }

    private static double minX(List<Pix.Point> points) {
        double v = Double.MAX_VALUE;
        for (Pix.Point p : points) {
            v = Math.min(v, p.x());
        }
        return v;
    }

    /**
     * 像素边界环路：对每个前景像素，把“前景/背景相邻”的像素边按顺时针方向加入有向边集合，
     * 再按“右转优先”规则连成闭合环路。外轮廓面积为正，孔洞为负。
     */
    private static List<List<Pix.Point>> boundaryLoops(boolean[] fg, int w, int h) {
        int gw = w + 1;
        int[] bits = new int[gw * (h + 1)];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!fg[y * w + x]) {
                    continue;
                }
                if (!at(fg, w, h, x, y - 1)) {
                    bits[y * gw + x] |= 1;          // 上边，E
                }
                if (!at(fg, w, h, x + 1, y)) {
                    bits[y * gw + x + 1] |= 2;      // 右边，S
                }
                if (!at(fg, w, h, x, y + 1)) {
                    bits[(y + 1) * gw + x + 1] |= 4; // 下边，W
                }
                if (!at(fg, w, h, x - 1, y)) {
                    bits[(y + 1) * gw + x] |= 8;     // 左边，N
                }
            }
        }
        int[] dx = {1, 0, -1, 0};
        int[] dy = {0, 1, 0, -1};
        int[] turns = {1, 0, 3, 2};   // 右转、直行、左转、后退
        List<List<Pix.Point>> loops = new ArrayList<>();
        long maxSteps = 4L * w * h + 16;
        for (int v = 0; v < bits.length; v++) {
            while (bits[v] != 0) {
                int dir0 = Integer.numberOfTrailingZeros(bits[v]);
                bits[v] &= ~(1 << dir0);
                int start = v;
                int cx = v % gw, cy = v / gw;
                List<Pix.Point> points = new ArrayList<>();
                points.add(new Pix.Point(cx, cy));
                int dir = dir0;
                long steps = 0;
                while (steps++ < maxSteps) {
                    int nx = cx + dx[dir], ny = cy + dy[dir];
                    if (nx < 0 || nx >= gw || ny < 0 || ny >= h + 1) {
                        break;
                    }
                    int nv = ny * gw + nx;
                    if (nv == start) {
                        break;
                    }
                    points.add(new Pix.Point(nx, ny));
                    int mask = bits[nv];
                    int next = -1;
                    for (int turn : turns) {
                        int cand = (dir + turn) & 3;
                        if ((mask & (1 << cand)) != 0) {
                            next = cand;
                            break;
                        }
                    }
                    if (next < 0) {
                        break;
                    }
                    bits[nv] &= ~(1 << next);
                    dir = next;
                    cx = nx;
                    cy = ny;
                }
                if (points.size() >= 3) {
                    loops.add(points);
                }
            }
        }
        return loops;
    }

    private static boolean at(boolean[] fg, int w, int h, int x, int y) {
        return x >= 0 && x < w && y >= 0 && y < h && fg[y * w + x];
    }

    static double signedArea(List<Pix.Point> points) {
        double sum = 0;
        int n = points.size();
        for (int i = 0; i < n; i++) {
            Pix.Point a = points.get(i), b = points.get((i + 1) % n);
            sum += a.x() * b.y() - b.x() * a.y();
        }
        return sum / 2;
    }

    // ------------------------------------------------------------------- hull

    static List<Pix.Point> convexHull(List<Pix.Point> input) {
        if (input == null || input.isEmpty()) {
            return List.of();
        }
        List<Pix.Point> pts = new ArrayList<>();
        for (Pix.Point p : input) {
            if (p == null || !Double.isFinite(p.x()) || !Double.isFinite(p.y())) {
                throw new IllegalArgumentException("points contain null/NaN/Infinity");
            }
            if (pts.isEmpty() || !same(p, pts.get(pts.size() - 1))) {
                pts.add(p);
            }
        }
        pts.sort(Comparator.comparingDouble(Pix.Point::x).thenComparingDouble(Pix.Point::y));
        List<Pix.Point> unique = new ArrayList<>();
        for (Pix.Point p : pts) {
            if (unique.isEmpty() || !same(p, unique.get(unique.size() - 1))) {
                unique.add(p);
            }
        }
        if (unique.size() <= 2) {
            return unique;
        }
        Pix.Point[] h = new Pix.Point[2 * unique.size()];
        int k = 0;
        for (Pix.Point p : unique) {
            while (k >= 2 && cross(h[k - 2], h[k - 1], p) <= EPS) {
                k--;
            }
            h[k++] = p;
        }
        int t = k + 1;
        for (int i = unique.size() - 2; i >= 0; i--) {
            Pix.Point p = unique.get(i);
            while (k >= t && cross(h[k - 2], h[k - 1], p) <= EPS) {
                k--;
            }
            h[k++] = p;
        }
        return new ArrayList<>(Arrays.asList(Arrays.copyOf(h, Math.max(0, k - 1))));
    }

    private static Pix.Rect minRect(List<Pix.Point> hull, double padding) {
        if (hull.isEmpty()) {
            return new Pix.Rect(0, 0, 0, 0, 0);
        }
        double[][] a = new double[hull.size()][2];
        for (int i = 0; i < hull.size(); i++) {
            a[i][0] = hull.get(i).x();
            a[i][1] = hull.get(i).y();
        }
        return Thresholding.minAreaRect(a, padding);
    }

    // ---------------------------------------------------------- triangulation

    static List<Pix.Triangle> triangulate(List<Pix.Point> input) {
        if (input == null) {
            return List.of();
        }
        for (Pix.Point p : input) {
            if (p == null || !Double.isFinite(p.x()) || !Double.isFinite(p.y())) {
                throw new IllegalArgumentException("points contain null/NaN/Infinity");
            }
        }
        List<Pix.Point> poly = cleanPolygon(input);
        if (poly.size() < 3) {
            return List.of();
        }
        if (signedArea(poly) < 0) {
            java.util.Collections.reverse(poly);
        }
        List<Pix.Triangle> out = new ArrayList<>();
        earClip(poly, out);
        return out;
    }

    static List<Pix.Triangle> triangulate(Pix.Region region) {
        if (region == null || region.outline().size() < 3) {
            return List.of();
        }
        if (region.holes().isEmpty()) {
            return triangulate(region.outline());
        }
        List<Pix.Point> poly = cleanPolygon(region.outline());
        if (signedArea(poly) < 0) {
            java.util.Collections.reverse(poly);
        }
        List<List<Pix.Point>> holes = new ArrayList<>();
        for (Pix.Contour c : region.holes()) {
            List<Pix.Point> hole = cleanPolygon(c.points());
            if (signedArea(hole) > 0) {
                java.util.Collections.reverse(hole);
            }
            if (hole.size() >= 3) {
                holes.add(hole);
            }
        }
        List<List<Pix.Point>> allHoles = new ArrayList<>(holes);
        List<List<Pix.Point>> pending = new ArrayList<>(holes);
        boolean bridged = true;
        while (!pending.isEmpty()) {
            List<Pix.Point> hole = pending.get(0);
            List<Pix.Point> merged = bridge(poly, hole, allHoles);
            if (merged == null) {
                bridged = false;
                break;
            }
            poly = merged;
            pending.remove(0);
        }
        List<Pix.Triangle> out = new ArrayList<>();
        if (bridged) {
            earClip(poly, out);
        } else {
            // 桥接失败时退回外轮廓剖分，并剔除中心落在孔洞内的三角形
            earClip(cleanPolygon(region.outline()), out);
            out.removeIf(t -> centroidInAnyHole(t, region.holes()));
        }
        return out;
    }

    private static List<Pix.Point> bridge(List<Pix.Point> poly, List<Pix.Point> hole,
                                          List<List<Pix.Point>> holes) {
        int hi = 0;
        for (int i = 1; i < hole.size(); i++) {
            Pix.Point p = hole.get(i), best = hole.get(hi);
            if (p.x() > best.x() || (p.x() == best.x() && p.y() > best.y())) {
                hi = i;
            }
        }
        Pix.Point h = hole.get(hi);
        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < poly.size(); i++) {
            candidates.add(i);
        }
        Pix.Point hh = h;
        candidates.sort(Comparator.comparingDouble(i -> dist2(poly.get(i), hh)));
        for (int oi : candidates) {
            Pix.Point o = poly.get(oi);
            if (same(o, h) || !visible(poly, oi, h, hole, holes)) {
                continue;
            }
            List<Pix.Point> merged = new ArrayList<>();
            merged.addAll(poly.subList(0, oi + 1));
            merged.add(h);
            for (int k = 1; k < hole.size(); k++) {
                merged.add(hole.get((hi + k) % hole.size()));
            }
            merged.add(h);
            merged.add(o);
            merged.addAll(poly.subList(oi + 1, poly.size()));
            return merged;
        }
        return null;
    }

    private static boolean visible(List<Pix.Point> poly, int oi, Pix.Point h,
                                   List<Pix.Point> hole, List<List<Pix.Point>> holes) {
        Pix.Point o = poly.get(oi);
        Pix.Point mid = new Pix.Point((h.x() + o.x()) / 2, (h.y() + o.y()) / 2);
        if (!pointInPolygon(mid, poly)) {
            return false;
        }
        for (int i = 0; i < poly.size(); i++) {
            if (i == oi || (i + 1) % poly.size() == oi) {
                continue;
            }
            if (segmentsIntersect(h, o, poly.get(i), poly.get((i + 1) % poly.size()))) {
                return false;
            }
        }
        for (List<Pix.Point> other : holes) {
            for (int i = 0; i < other.size(); i++) {
                Pix.Point a = other.get(i), b = other.get((i + 1) % other.size());
                if (other == hole && (same(a, h) || same(b, h))) {
                    continue;
                }
                if (segmentsIntersect(h, o, a, b)) {
                    return false;
                }
            }
            if (pointInPolygon(mid, other)) {
                return false;
            }
        }
        return true;
    }

    private static void earClip(List<Pix.Point> poly, List<Pix.Triangle> out) {
        List<Pix.Point> work = cleanPolygon(poly);
        int guard = work.size() * work.size() + 16;
        while (work.size() > 3 && guard-- > 0) {
            boolean clipped = false;
            int n = work.size();
            for (int i = 0; i < n; i++) {
                Pix.Point a = work.get((i - 1 + n) % n);
                Pix.Point b = work.get(i);
                Pix.Point c = work.get((i + 1) % n);
                if (cross(a, b, c) <= EPS) {
                    continue;
                }
                boolean blocked = false;
                for (int j = 0; j < n; j++) {
                    if (j == i || j == (i - 1 + n) % n || j == (i + 1) % n) {
                        continue;
                    }
                    Pix.Point p = work.get(j);
                    if (same(p, a) || same(p, b) || same(p, c)) {
                        continue;
                    }
                    if (insideTriangleStrict(p, a, b, c) || onSegment(a, c, p)) {
                        blocked = true;
                        break;
                    }
                }
                if (!blocked) {
                    out.add(new Pix.Triangle(a, b, c));
                    work.remove(i);
                    clipped = true;
                    break;
                }
            }
            if (!clipped) {
                break;
            }
        }
        if (work.size() == 3 && cross(work.get(0), work.get(1), work.get(2)) > EPS) {
            out.add(new Pix.Triangle(work.get(0), work.get(1), work.get(2)));
        }
        // 剩余 >3 个点说明耳切失败（自交/退化多边形），不再用 fan 强行生成重叠三角形。
    }

    private static List<Pix.Point> cleanPolygon(List<Pix.Point> input) {
        List<Pix.Point> out = new ArrayList<>();
        for (Pix.Point p : input) {
            if (out.isEmpty() || !same(p, out.get(out.size() - 1))) {
                out.add(p);
            }
        }
        if (out.size() > 1 && same(out.get(0), out.get(out.size() - 1))) {
            out.remove(out.size() - 1);
        }
        boolean changed = true;
        while (changed && out.size() > 3) {
            changed = false;
            for (int i = 0; i < out.size(); i++) {
                Pix.Point a = out.get((i - 1 + out.size()) % out.size());
                Pix.Point b = out.get(i);
                Pix.Point c = out.get((i + 1) % out.size());
                if (Math.abs(cross(a, b, c)) <= EPS) {
                    out.remove(i);
                    changed = true;
                    break;
                }
            }
        }
        return out;
    }

    private static boolean centroidInAnyHole(Pix.Triangle t, List<Pix.Contour> holes) {
        Pix.Point c = new Pix.Point((t.a().x() + t.b().x() + t.c().x()) / 3,
                (t.a().y() + t.b().y() + t.c().y()) / 3);
        for (Pix.Contour hole : holes) {
            if (pointInPolygon(c, hole.points())) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------ simplification

    /** Douglas-Peucker 折线简化。 */
    static List<Pix.Point> simplify(List<Pix.Point> input, double epsilon) {
        if (input == null || input.size() <= 2 || epsilon <= 0) {
            return input == null ? List.of() : new ArrayList<>(input);
        }
        List<Pix.Point> clean = new ArrayList<>();
        for (Pix.Point p : input) {
            if (clean.isEmpty() || !same(p, clean.get(clean.size() - 1))) {
                clean.add(p);
            }
        }
        if (clean.size() <= 2) {
            return clean;
        }
        return dp(clean, 0, clean.size() - 1, epsilon);
    }

    /** 闭合轮廓简化：先选距起点最远的点把环拆成两条链，再分别 DP。 */
    static List<Pix.Point> simplifyContour(List<Pix.Point> input, double epsilon) {
        if (input == null) {
            return List.of();
        }
        List<Pix.Point> clean = new ArrayList<>();
        for (Pix.Point p : input) {
            if (clean.isEmpty() || !same(p, clean.get(clean.size() - 1))) {
                clean.add(p);
            }
        }
        if (clean.size() > 1 && same(clean.get(0), clean.get(clean.size() - 1))) {
            clean.remove(clean.size() - 1);
        }
        int n = clean.size();
        if (n <= 3 || epsilon <= 0) {
            return clean;
        }
        int far = 0;
        double best = -1;
        for (int i = 1; i < n; i++) {
            double d = dist2(clean.get(i), clean.get(0));
            if (d > best) {
                best = d;
                far = i;
            }
        }
        List<Pix.Point> chainA = new ArrayList<>(clean.subList(0, far + 1));
        List<Pix.Point> chainB = new ArrayList<>(clean.subList(far, n));
        chainB.add(clean.get(0));
        List<Pix.Point> a = dp(chainA, 0, chainA.size() - 1, epsilon);
        List<Pix.Point> b = dp(chainB, 0, chainB.size() - 1, epsilon);
        List<Pix.Point> out = new ArrayList<>(a);
        for (int i = 1; i < b.size(); i++) {
            out.add(b.get(i));
        }
        if (out.size() > 1 && same(out.get(0), out.get(out.size() - 1))) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    private static List<Pix.Point> dp(List<Pix.Point> pts, int start, int end, double epsilon) {
        boolean[] keep = new boolean[pts.size()];
        keep[start] = true;
        keep[end] = true;
        java.util.ArrayDeque<int[]> stack = new java.util.ArrayDeque<>();
        stack.push(new int[]{start, end});
        while (!stack.isEmpty()) {
            int[] seg = stack.pop();
            int s = seg[0], e = seg[1];
            if (e <= s + 1) {
                continue;
            }
            double max = -1;
            int index = -1;
            Pix.Point a = pts.get(s), b = pts.get(e);
            for (int i = s + 1; i < e; i++) {
                double d = distanceToSegment(pts.get(i), a, b);
                if (d > max) {
                    max = d;
                    index = i;
                }
            }
            if (max > epsilon && index >= 0) {
                keep[index] = true;
                stack.push(new int[]{s, index});
                stack.push(new int[]{index, e});
            }
        }
        List<Pix.Point> out = new ArrayList<>();
        for (int i = 0; i < pts.size(); i++) {
            if (keep[i]) {
                out.add(pts.get(i));
            }
        }
        return out;
    }

    private static double distanceToSegment(Pix.Point p, Pix.Point a, Pix.Point b) {
        double dx = b.x() - a.x(), dy = b.y() - a.y();
        double len2 = dx * dx + dy * dy;
        if (len2 <= EPS) {
            return Math.hypot(p.x() - a.x(), p.y() - a.y());
        }
        double t = ((p.x() - a.x()) * dx + (p.y() - a.y()) * dy) / len2;
        t = Math.max(0, Math.min(1, t));
        double x = a.x() + t * dx, y = a.y() + t * dy;
        return Math.hypot(p.x() - x, p.y() - y);
    }

    // --------------------------------------------------------------- delaunay

    private record DTri(int a, int b, int c) {
    }

    static List<Pix.Triangle> delaunay(List<Pix.Point> input) {
        if (input == null || input.size() < 3) {
            return List.of();
        }
        List<Pix.Point> unique = new ArrayList<>();
        Set<Pix.Point> seen = new HashSet<>();
        for (Pix.Point p : input) {
            if (p == null) {
                throw new IllegalArgumentException("points contain null");
            }
            if (!Double.isFinite(p.x()) || !Double.isFinite(p.y())) {
                throw new IllegalArgumentException("points contain NaN/Infinity");
            }
            if (seen.add(p)) {
                unique.add(p);
            }
        }
        if (unique.size() < 3) {
            return List.of();
        }
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Pix.Point p : unique) {
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
            minY = Math.min(minY, p.y());
            maxY = Math.max(maxY, p.y());
        }
        double span = Math.max(maxX - minX, maxY - minY);
        if (span < EPS) {
            return List.of();
        }
        double midX = (minX + maxX) / 2, midY = (minY + maxY) / 2;
        Pix.Point[] pts = new Pix.Point[unique.size() + 3];
        for (int i = 0; i < unique.size(); i++) {
            pts[i] = unique.get(i);
        }
        int n = unique.size();
        pts[n] = new Pix.Point(midX - 20 * span, midY - span);
        pts[n + 1] = new Pix.Point(midX, midY + 20 * span);
        pts[n + 2] = new Pix.Point(midX + 20 * span, midY - span);

        List<DTri> tris = new ArrayList<>();
        tris.add(new DTri(n, n + 1, n + 2));
        for (int pi = 0; pi < n; pi++) {
            Pix.Point p = pts[pi];
            List<DTri> bad = new ArrayList<>();
            for (DTri t : tris) {
                if (inCircumcircle(pts[t.a()], pts[t.b()], pts[t.c()], p)) {
                    bad.add(t);
                }
            }
            Map<Long, Integer> edges = new HashMap<>();
            for (DTri t : bad) {
                addEdge(edges, t.a(), t.b());
                addEdge(edges, t.b(), t.c());
                addEdge(edges, t.c(), t.a());
            }
            tris.removeAll(bad);
            for (Map.Entry<Long, Integer> e : edges.entrySet()) {
                if (e.getValue() != 1) {
                    continue;
                }
                long key = e.getKey();
                int a = (int) (key >>> 32);
                int b = (int) (key & 0xFFFFFFFFL);
                tris.add(new DTri(a, b, pi));
            }
        }
        List<Pix.Triangle> out = new ArrayList<>();
        for (DTri t : tris) {
            if (t.a() >= n || t.b() >= n || t.c() >= n) {
                continue;
            }
            Pix.Point a = pts[t.a()], b = pts[t.b()], c = pts[t.c()];
            if (Math.abs(cross(a, b, c)) <= EPS) {
                continue;
            }
            out.add(new Pix.Triangle(a, b, c));
        }
        return out;
    }

    private static void addEdge(Map<Long, Integer> edges, int a, int b) {
        int lo = Math.min(a, b), hi = Math.max(a, b);
        long key = ((long) lo << 32) | (hi & 0xFFFFFFFFL);
        edges.merge(key, 1, Integer::sum);
    }

    private static boolean inCircumcircle(Pix.Point a, Pix.Point b, Pix.Point c, Pix.Point p) {
        double d = 2 * (a.x() * (b.y() - c.y()) + b.x() * (c.y() - a.y())
                + c.x() * (a.y() - b.y()));
        if (Math.abs(d) < EPS) {
            return false;
        }
        double a2 = a.x() * a.x() + a.y() * a.y();
        double b2 = b.x() * b.x() + b.y() * b.y();
        double c2 = c.x() * c.x() + c.y() * c.y();
        double ux = (a2 * (b.y() - c.y()) + b2 * (c.y() - a.y()) + c2 * (a.y() - b.y())) / d;
        double uy = (a2 * (c.x() - b.x()) + b2 * (a.x() - c.x()) + c2 * (b.x() - a.x())) / d;
        double r2 = (a.x() - ux) * (a.x() - ux) + (a.y() - uy) * (a.y() - uy);
        double dp = (p.x() - ux) * (p.x() - ux) + (p.y() - uy) * (p.y() - uy);
        return dp <= r2 + 1e-9 * (1 + r2);
    }

    // ------------------------------------------------------------------ utils

    private static double cross(Pix.Point a, Pix.Point b, Pix.Point c) {
        return (b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x());
    }

    private static boolean same(Pix.Point a, Pix.Point b) {
        return Math.abs(a.x() - b.x()) <= EPS && Math.abs(a.y() - b.y()) <= EPS;
    }

    private static double dist2(Pix.Point a, Pix.Point b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y();
        return dx * dx + dy * dy;
    }

    private static boolean insideTriangleStrict(Pix.Point p, Pix.Point a, Pix.Point b, Pix.Point c) {
        double s = Math.signum(cross(a, b, c));
        if (s == 0) {
            return false;
        }
        return s * cross(a, b, p) > EPS
                && s * cross(b, c, p) > EPS
                && s * cross(c, a, p) > EPS;
    }

    private static boolean pointInPolygon(Pix.Point p, List<Pix.Point> poly) {
        boolean inside = false;
        int n = poly.size();
        for (int i = 0, j = n - 1; i < n; j = i++) {
            Pix.Point a = poly.get(i), b = poly.get(j);
            if (((a.y() > p.y()) != (b.y() > p.y()))
                    && (p.x() < (b.x() - a.x()) * (p.y() - a.y()) / (b.y() - a.y()) + a.x())) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static boolean segmentsIntersect(Pix.Point a, Pix.Point b, Pix.Point c, Pix.Point d) {
        double o1 = cross(a, b, c), o2 = cross(a, b, d);
        double o3 = cross(c, d, a), o4 = cross(c, d, b);
        if (Math.abs(o1) <= EPS && onSegment(a, b, c)) return true;
        if (Math.abs(o2) <= EPS && onSegment(a, b, d)) return true;
        if (Math.abs(o3) <= EPS && onSegment(c, d, a)) return true;
        if (Math.abs(o4) <= EPS && onSegment(c, d, b)) return true;
        return (o1 > EPS) != (o2 > EPS) && (o3 > EPS) != (o4 > EPS);
    }

    private static boolean onSegment(Pix.Point a, Pix.Point b, Pix.Point p) {
        return Math.abs(cross(a, b, p)) <= EPS
                && p.x() >= Math.min(a.x(), b.x()) - EPS
                && p.x() <= Math.max(a.x(), b.x()) + EPS
                && p.y() >= Math.min(a.y(), b.y()) - EPS
                && p.y() <= Math.max(a.y(), b.y()) + EPS;
    }
}
