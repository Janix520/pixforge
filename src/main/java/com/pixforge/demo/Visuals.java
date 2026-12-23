package com.pixforge.demo;

import com.pixforge.Keypoints;
import com.pixforge.Pix;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** 演示用叠加绘制，不属于库的公开图像处理 API。 */
final class Visuals {

    private Visuals() {
    }

    /** 叠加 ORB 关键点（青色圆）与主方向（红色短线）。 */
    static BufferedImage keypointOverlay(BufferedImage img) {
        BufferedImage out = Pix.copy(img);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.2f));
        for (Keypoints.Descriptor d : Keypoints.orb(img, 300)) {
            Keypoints.KeyPoint kp = d.keyPoint();
            int x = (int) Math.round(kp.x()), y = (int) Math.round(kp.y());
            g.setColor(new Color(0xFF00E5FF));
            g.drawOval(x - 4, y - 4, 8, 8);
            int ex = (int) Math.round(x + 8 * Math.cos(kp.angle()));
            int ey = (int) Math.round(y + 8 * Math.sin(kp.angle()));
            g.setColor(new Color(0xFFFF3D7F));
            g.drawLine(x, y, ex, ey);
        }
        g.dispose();
        return out;
    }

    /** 叠加 SIFT 关键点：圆半径随尺度变化，短线表示主方向。 */
    static BufferedImage siftOverlay(BufferedImage img) {
        BufferedImage out = Pix.copy(img);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.2f));
        for (com.pixforge.Sift.KeyPoint kp : com.pixforge.Sift.detect(img)) {
            int r = (int) Math.max(3, Math.min(18, kp.scale() * 0.6));
            int x = (int) Math.round(kp.x()), y = (int) Math.round(kp.y());
            g.setColor(new Color(0xFF00E5FF));
            g.drawOval(x - r, y - r, 2 * r, 2 * r);
            int ex = (int) Math.round(x + r * 1.4 * Math.cos(kp.angle()));
            int ey = (int) Math.round(y + r * 1.4 * Math.sin(kp.angle()));
            g.setColor(new Color(0xFFFF3D7F));
            g.drawLine(x, y, ex, ey);
        }
        g.dispose();
        return out;
    }

    /** 在图上叠加连通域的轴对齐包围盒（绿）与最小面积外接矩形（红）。 */
    static BufferedImage componentOverlay(BufferedImage img, int threshold, int minSize) {
        BufferedImage out = Pix.copy(img);
        List<Pix.Component> comps = Pix.components(img, threshold, minSize);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.2f));
        g.setFont(new Font("Microsoft YaHei", Font.PLAIN, 11));
        for (Pix.Component c : comps) {
            g.setColor(new Color(40, 200, 90));
            g.drawRect(c.x(), c.y(), c.width() - 1, c.height() - 1);

            Pix.Rect r = c.minRect();
            if (r.width() <= 0 || r.height() <= 0) {
                continue;
            }
            double rad = Math.toRadians(r.angleDegrees());
            double cos = Math.cos(rad), sin = Math.sin(rad);
            double hw = r.width() / 2, hh = r.height() / 2;
            int[] xs = new int[4], ys = new int[4];
            double[][] corners = {{-hw, -hh}, {hw, -hh}, {hw, hh}, {-hw, hh}};
            for (int i = 0; i < 4; i++) {
                double x = r.centerX() + corners[i][0] * cos - corners[i][1] * sin;
                double y = r.centerY() + corners[i][0] * sin + corners[i][1] * cos;
                xs[i] = (int) Math.round(x);
                ys[i] = (int) Math.round(y);
            }
            g.setColor(new Color(235, 60, 60));
            g.drawPolygon(xs, ys, 4);
            g.setColor(new Color(235, 60, 60, 200));
            g.drawString(String.valueOf(c.area()), c.x(), Math.max(10, c.y() - 3));
        }
        g.dispose();
        return out;
    }

    /** 绘制外轮廓（绿）、孔洞（红）、凸包（蓝）。 */
    static BufferedImage regionOverlay(BufferedImage img, int threshold, int minSize) {
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        List<Pix.Region> regions = Pix.regions(img, threshold, minSize);
        for (Pix.Region region : regions) {
            drawPoly(g, region.outline(), new Color(30, 190, 80), 2f, false);
            for (Pix.Contour hole : region.holes()) {
                drawPoly(g, hole.points(), new Color(230, 55, 55), 2f, false);
            }
            if (region.hull().size() >= 3) {
                drawPoly(g, region.hull(), new Color(50, 120, 230, 190), 1.2f, false);
            }
        }
        g.dispose();
        return out;
    }

    /** 对每个区域做耳切三角剖分并着色。 */
    static BufferedImage triangulationOverlay(BufferedImage img, int threshold, int minSize) {
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        int index = 0;
        for (Pix.Region region : Pix.regions(img, threshold, minSize)) {
            for (Pix.Triangle t : Pix.triangulate(region)) {
                Color color = Color.getHSBColor((float) ((index++ * 0.61803398875) % 1.0),
                        0.55f, 0.98f);
                g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 110));
                fillTriangle(g, t);
                g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 220));
                g.setStroke(new BasicStroke(0.8f));
                drawTriangle(g, t);
            }
        }
        g.dispose();
        return out;
    }

    /** 对前景像素做网格采样后执行 Delaunay 剖分。 */
    static BufferedImage delaunayOverlay(BufferedImage img, int threshold, int step) {
        BufferedImage out = Pix.copy(img);
        int w = img.getWidth(), h = img.getHeight();
        List<Pix.Point> points = new ArrayList<>();
        step = Math.max(2, step);
        for (int y = step / 2; y < h; y += step) {
            for (int x = step / 2; x < w; x += step) {
                if ((img.getRGB(x, y) & 0xFF) <= threshold) {
                    points.add(new Pix.Point(x, y));
                }
            }
        }
        if (points.size() < 3) {
            return out;
        }
        Graphics2D g = gfx(out);
        int index = 0;
        for (Pix.Triangle t : Pix.delaunay(points)) {
            Color color = Color.getHSBColor((float) ((index++ * 0.61803398875) % 1.0),
                    0.6f, 0.95f);
            g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 90));
            fillTriangle(g, t);
            g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 190));
            g.setStroke(new BasicStroke(0.7f));
            drawTriangle(g, t);
        }
        g.setColor(new Color(20, 20, 20));
        for (Pix.Point p : points) {
            g.fillOval((int) Math.round(p.x()) - 1, (int) Math.round(p.y()) - 1, 2, 2);
        }
        g.dispose();
        return out;
    }

    private static Graphics2D gfx(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return g;
    }

    private static void drawPoly(Graphics2D g, List<Pix.Point> points, Color color,
                                 float width, boolean fill) {
        if (points.size() < 2) {
            return;
        }
        Path2D path = new Path2D.Double();
        path.moveTo(points.get(0).x(), points.get(0).y());
        for (int i = 1; i < points.size(); i++) {
            path.lineTo(points.get(i).x(), points.get(i).y());
        }
        path.closePath();
        g.setColor(color);
        g.setStroke(new BasicStroke(width));
        if (fill) {
            g.fill(path);
        } else {
            g.draw(path);
        }
    }

    private static void fillTriangle(Graphics2D g, Pix.Triangle t) {
        Path2D path = new Path2D.Double();
        path.moveTo(t.a().x(), t.a().y());
        path.lineTo(t.b().x(), t.b().y());
        path.lineTo(t.c().x(), t.c().y());
        path.closePath();
        g.fill(path);
    }

    private static void drawTriangle(Graphics2D g, Pix.Triangle t) {
        Path2D path = new Path2D.Double();
        path.moveTo(t.a().x(), t.a().y());
        path.lineTo(t.b().x(), t.b().y());
        path.lineTo(t.c().x(), t.c().y());
        path.closePath();
        g.draw(path);
    }
}
