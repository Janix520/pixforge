package com.pixforge.demo;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.SplittableRandom;

/** 演示/测试用合成图像，不依赖任何外部素材。 */
public final class SampleImages {

    /** 透视示例中“拍摄文档”的四角（相对宽高的比例：TL,TR,BR,BL, x/y 交替）。 */
    static final double[] DEMO_QUAD = {
            0.18, 0.12,
            0.82, 0.19,
            0.77, 0.875,
            0.22, 0.81
    };

    private SampleImages() {
    }

    public static BufferedImage synthetic() {
        int w = 960, h = 640;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(img);
        g.setPaint(new GradientPaint(0, 0, new Color(30, 45, 90), w, h, new Color(10, 120, 120)));
        g.fillRect(0, 0, w, h);

        // 网格
        g.setColor(new Color(255, 255, 255, 28));
        g.setStroke(new BasicStroke(1f));
        for (int x = 0; x < w; x += 40) {
            g.drawLine(x, 0, x, h);
        }
        for (int y = 0; y < h; y += 40) {
            g.drawLine(0, y, w, y);
        }

        // 彩色圆
        Color[] colors = {
                new Color(255, 90, 90, 190), new Color(255, 200, 60, 190),
                new Color(90, 230, 140, 190), new Color(80, 160, 255, 190),
                new Color(220, 120, 255, 190)
        };
        SplittableRandom rnd = new SplittableRandom(42);
        for (int i = 0; i < 18; i++) {
            int r = 30 + rnd.nextInt(90);
            int x = 60 + rnd.nextInt(w - 120);
            int y = 120 + rnd.nextInt(h - 180);
            g.setColor(colors[i % colors.length]);
            g.fill(new Ellipse2D.Double(x, y, r, r));
        }

        // 白色卡片与文字
        g.setColor(new Color(255, 255, 255, 225));
        g.fillRoundRect(w / 2 - 260, h / 2 - 95, 520, 190, 36, 36);
        g.setColor(new Color(20, 30, 50));
        g.setFont(new Font("SansSerif", Font.BOLD, 62));
        drawCentered(g, "PIXFORGE", w / 2, h / 2 - 5);
        g.setColor(new Color(60, 80, 110));
        g.setFont(new Font("SansSerif", Font.PLAIN, 20));
        drawCentered(g, "pure Java image processing", w / 2, h / 2 + 48);
        g.dispose();
        return img;
    }

    /** 带光照渐变、文字和噪点的“扫描文档”，适合测试二值化。 */
    public static BufferedImage document() {
        int w = 960, h = 640;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(img);
        g.setPaint(new GradientPaint(0, 0, new Color(246, 245, 240),
                w, h, new Color(205, 214, 222)));
        g.fillRect(0, 0, w, h);

        SplittableRandom rnd = new SplittableRandom(2024);
        g.setFont(new Font("Serif", Font.BOLD, 40));
        g.setColor(new Color(35, 35, 40));
        g.drawString("Image Processing Notes", 90, 105);

        g.setColor(new Color(55, 55, 62));
        int y = 155;
        for (int line = 0; line < 33; line++) {
            int x = 90;
            boolean heading = line % 8 == 0;
            g.setFont(new Font("Serif", heading ? Font.BOLD : Font.PLAIN, heading ? 24 : 19));
            int end = heading ? 420 + rnd.nextInt(120) : 780 + rnd.nextInt(90);
            while (x < end) {
                int word = 22 + rnd.nextInt(heading ? 70 : 58);
                if (x + word > end) {
                    word = end - x;
                }
                if (x + word > 90) {
                    g.fillRect(x, y - (heading ? 18 : 14), word, heading ? 13 : 10);
                }
                x += word + 10 + rnd.nextInt(8);
            }
            y += heading ? 42 : 32;
            if (y > h - 40) {
                break;
            }
        }

        // 纸张瑕疵 + 传感器噪声
        g.setColor(new Color(120, 110, 90, 30));
        for (int i = 0; i < 70; i++) {
            int cx = rnd.nextInt(w), cy = rnd.nextInt(h), r = 2 + rnd.nextInt(8);
            g.fillOval(cx, cy, r, r);
        }
        g.dispose();

        for (int py = 0; py < h; py++) {
            for (int px = 0; px < w; px++) {
                int rgb = img.getRGB(px, py);
                int n = rnd.nextInt(24) - 12;
                int r = clamp(((rgb >> 16) & 0xFF) + n);
                int gg = clamp(((rgb >> 8) & 0xFF) + n);
                int b = clamp((rgb & 0xFF) + n);
                img.setRGB(px, py, 0xFF000000 | (r << 16) | (gg << 8) | b);
            }
        }
        return img;
    }

    /** 椒盐噪声图，适合测试中值滤波。 */
    public static BufferedImage noisy() {
        BufferedImage img = synthetic();
        SplittableRandom rnd = new SplittableRandom(9);
        int w = img.getWidth(), h = img.getHeight();
        for (int i = 0; i < w * h / 40; i++) {
            int x = rnd.nextInt(w), y = rnd.nextInt(h);
            img.setRGB(x, y, rnd.nextBoolean() ? 0xFFFFFFFF : 0xFF000000);
        }
        return img;
    }

    /** 模拟“拍摄到的一张带网格的文档”，四角与 {@link #DEMO_QUAD} 对齐。 */
    public static BufferedImage perspectiveScene() {
        int w = 960, h = 640;
        double[] q = new double[8];
        for (int i = 0; i < 8; i += 2) {
            q[i] = DEMO_QUAD[i] * w;
            q[i + 1] = DEMO_QUAD[i + 1] * h;
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(img);
        g.setPaint(new GradientPaint(0, 0, new Color(38, 42, 48), w, h, new Color(18, 20, 24)));
        g.fillRect(0, 0, w, h);

        // 桌面阴影
        g.setColor(new Color(0, 0, 0, 90));
        g.fill(shifted(q, 12, 16));

        // 纸张
        GeneralPath paper = quadPath(q);
        g.setColor(new Color(250, 249, 244));
        g.fill(paper);
        g.setColor(new Color(120, 120, 120));
        g.setStroke(new BasicStroke(2f));
        g.draw(paper);

        // 纸张里的网格（按四角双线性插值）
        g.setStroke(new BasicStroke(1f));
        g.setColor(new Color(80, 110, 160, 120));
        for (int i = 0; i <= 10; i++) {
            double t = i / 10.0;
            g.draw(line(q, t, 0, t, 1));
            g.draw(line(q, 0, t, 1, t));
        }

        // 彩色块
        Color[] colors = {new Color(220, 70, 60), new Color(60, 150, 220), new Color(70, 180, 110)};
        for (int i = 0; i < 6; i++) {
            double u = 0.15 + (i % 3) * 0.28;
            double v = 0.2 + (i / 3.0) * 0.4;
            g.setColor(colors[i % colors.length]);
            g.fill(quadPatch(q, u, v, 0.18, 0.18));
        }

        // 标题
        double[] title = point(q, 0.5, 0.08);
        g.setColor(new Color(25, 30, 40));
        g.setFont(new Font("SansSerif", Font.BOLD, 34));
        drawCentered(g, "PERSPECTIVE SAMPLE", (int) title[0], (int) title[1]);
        g.dispose();
        return img;
    }

    /** 带孔洞/凹多边形/旋转矩形的二值几何图，适合演示轮廓与三角剖分。 */
    public static BufferedImage geometryShapes() {
        int w = 480, h = 320;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.BLACK);

        // 带孔洞的圆环
        g.fillOval(30, 40, 140, 110);
        g.setColor(Color.WHITE);
        g.fillOval(65, 65, 70, 60);

        // 旋转矩形
        g.setColor(Color.BLACK);
        java.awt.geom.AffineTransform old = g.getTransform();
        g.rotate(Math.toRadians(28), 300, 110);
        g.fillRect(245, 75, 110, 65);
        g.setTransform(old);

        // L 形凹多边形
        GeneralPath l = new GeneralPath();
        l.moveTo(60, 200);
        l.lineTo(160, 200);
        l.lineTo(160, 245);
        l.lineTo(115, 245);
        l.lineTo(115, 290);
        l.lineTo(60, 290);
        l.closePath();
        g.fill(l);

        // 一个较小的孔洞，测试嵌套/多孔
        g.setColor(Color.WHITE);
        g.fillRect(80, 220, 18, 18);
        g.dispose();
        return img;
    }

    private static Graphics2D gfx(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }

    private static void drawCentered(Graphics2D g, String text, int cx, int cy) {
        int tw = g.getFontMetrics().stringWidth(text);
        g.drawString(text, cx - tw / 2, cy + g.getFontMetrics().getAscent() / 2);
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(v, 255);
    }

    private static double[] point(double[] q, double u, double v) {
        double x = (1 - u) * (1 - v) * q[0] + u * (1 - v) * q[2]
                + u * v * q[4] + (1 - u) * v * q[6];
        double y = (1 - u) * (1 - v) * q[1] + u * (1 - v) * q[3]
                + u * v * q[5] + (1 - u) * v * q[7];
        return new double[]{x, y};
    }

    private static GeneralPath quadPath(double[] q) {
        GeneralPath p = new GeneralPath();
        p.moveTo(q[0], q[1]);
        p.lineTo(q[2], q[3]);
        p.lineTo(q[4], q[5]);
        p.lineTo(q[6], q[7]);
        p.closePath();
        return p;
    }

    private static GeneralPath shifted(double[] q, double dx, double dy) {
        double[] s = q.clone();
        for (int i = 0; i < 8; i += 2) {
            s[i] += dx;
            s[i + 1] += dy;
        }
        return quadPath(s);
    }

    private static Path2D line(double[] q, double u1, double v1, double u2, double v2) {
        double[] a = point(q, u1, v1);
        double[] b = point(q, u2, v2);
        Path2D p = new Path2D.Double();
        p.moveTo(a[0], a[1]);
        p.lineTo(b[0], b[1]);
        return p;
    }

    private static Path2D quadPatch(double[] q, double u, double v, double du, double dv) {
        double[] a = point(q, u, v);
        double[] b = point(q, u + du, v);
        double[] c = point(q, u + du, v + dv);
        double[] d = point(q, u, v + dv);
        Path2D p = new Path2D.Double();
        p.moveTo(a[0], a[1]);
        p.lineTo(b[0], b[1]);
        p.lineTo(c[0], c[1]);
        p.lineTo(d[0], d[1]);
        p.closePath();
        return p;
    }
}
