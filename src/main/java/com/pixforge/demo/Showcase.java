package com.pixforge.demo;

import com.pixforge.Draw;
import com.pixforge.Features;
import com.pixforge.Pix;
import com.pixforge.ui.PlotPanel;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 生成效果拼图与样例图，用于视觉检查与文档展示。
 * <pre>
 *   java -cp target/classes com.pixforge.demo.Showcase
 * </pre>
 * 输出到 target/showcase.png 与 target/samples/。
 */
public final class Showcase {

    private record Item(String name, BufferedImage image, long ms) {
    }

    public static void main(String[] args) {
        BufferedImage synthetic = SampleImages.synthetic();
        BufferedImage document = SampleImages.document();
        BufferedImage noisy = SampleImages.noisy();
        BufferedImage scene = SampleImages.perspectiveScene();
        BufferedImage geometry = SampleImages.geometryShapes();

        Pix.write(synthetic, "target/samples/synthetic.png");
        Pix.write(document, "target/samples/document.png");
        Pix.write(noisy, "target/samples/noisy.png");
        Pix.write(scene, "target/samples/perspective.png");
        Pix.write(geometry, "target/samples/shapes.png");

        List<Item> items = new ArrayList<>();
        items.add(measure("原图", () -> synthetic));
        items.add(measure("灰度", () -> Pix.grayscale(synthetic)));
        items.add(measure("反色", () -> Pix.invert(synthetic)));
        items.add(measure("Gamma 0.6", () -> Pix.gamma(synthetic, 0.6)));
        items.add(measure("对比度 1.8", () -> Pix.contrast(synthetic, 1.8)));
        items.add(measure("直方图均衡", () -> Pix.histEqualize(synthetic)));
        items.add(measure("CLAHE", () -> Pix.clahe(document, 8, 8, 2)));
        items.add(measure("Sepia", () -> Pix.sepia(synthetic)));
        items.add(measure("HSV 调整", () -> Pix.adjustHsv(synthetic, 40, 20, 0)));
        items.add(measure("RGB 通道偏移", () -> Pix.adjustChannels(synthetic, 40, -20, 20)));
        items.add(measure("比例灰度", () -> Pix.grayscale(synthetic, 0.299, 0.587, 0.114)));
        items.add(measure("Otsu 二值化", () -> Pix.otsu(document)));
        items.add(measure("Sauvola (15)", () -> Pix.sauvola(document, 15, 0.2)));
        items.add(measure("Niblack (15)", () -> Pix.niblack(document, 15, 0.2)));
        items.add(measure("自适应均值", () -> Pix.adaptiveThreshold(document, 15, 8)));
        items.add(measure("Bernsen", () -> Pix.bernsen(document, 15, 0.5, 30)));
        items.add(measure("均值模糊 r=3", () -> Pix.boxBlur(synthetic, 3)));
        items.add(measure("高斯模糊 σ=2", () -> Pix.gaussianBlur(synthetic, 2)));
        items.add(measure("中值滤波 r=2", () -> Pix.medianBlur(noisy, 2)));
        items.add(measure("马赛克 12", () -> Pix.mosaic(synthetic, 12)));
        items.add(measure("加盐噪声", () -> Pix.salt(noisy, 3000, 0xFFFF4040, 7)));
        items.add(measure("双边滤波", () -> Pix.bilateral(noisy, 3, 2, 25)));
        items.add(measure("Sobel", () -> Pix.sobel(synthetic)));
        items.add(measure("Canny", () -> Pix.canny(synthetic)));
        items.add(measure("Laplacian", () -> Pix.laplacian(synthetic)));
        items.add(measure("膨胀 r=2", () -> Pix.dilate(Pix.otsu(synthetic), 2)));
        items.add(measure("腐蚀 r=2", () -> Pix.erode(Pix.otsu(synthetic), 2)));
        items.add(measure("开运算 r=2", () -> Pix.open(Pix.otsu(synthetic), 2)));
        items.add(measure("形态学梯度", () -> Pix.morphGradient(Pix.grayscale(synthetic), 2)));
        items.add(measure("锐化", () -> Pix.sharpen(synthetic, 1.2f)));
        items.add(measure("USM 锐化", () -> Pix.unsharpMask(synthetic, 1.2, 1.2)));
        items.add(measure("浮雕", () -> Pix.emboss(synthetic)));
        BufferedImage skewedDoc = Pix.rotate(document, 6, true, 0xFFFFFFFF);
        items.add(measure("自动纠偏", () -> Pix.deskew(skewedDoc)));
        items.add(measure("连通域标记", () -> Pix.labelComponents(Pix.otsu(document), 128, 20)));
        items.add(measure("连通域外接框", () -> Visuals.componentOverlay(
                Pix.otsu(document), 128, 20)));
        items.add(measure("骨架化", () -> Pix.skeletonize(Pix.otsu(document))));
        items.add(measure("轮廓与孔洞", () -> Visuals.regionOverlay(geometry, 128, 20)));
        items.add(measure("区域三角剖分", () -> Visuals.triangulationOverlay(geometry, 128, 20)));
        items.add(measure("Delaunay 剖分", () -> Visuals.delaunayOverlay(geometry, 128, 14)));
        items.add(measure("旋转 25°", () -> Pix.rotate(synthetic, 25)));
        items.add(measure("缩放 0.55", () -> Pix.resize(synthetic, 528, 352)));
        items.add(measure("Letterbox 640", () -> Pix.letterbox(synthetic, 640, 640).image()));
        items.add(measure("标注绘制", () -> {
            BufferedImage marked = Draw.rect(synthetic, 200, 235, 560, 175,
                    new Color(235, 60, 60), 3f);
            return Draw.text(marked, "PIXFORGE", 245, 305,
                    new Font("SansSerif", Font.BOLD, 52), Color.WHITE);
        }));
        items.add(measure("ORB 关键点", () -> Visuals.keypointOverlay(synthetic)));
        items.add(measure("RGB 直方图", () -> renderPlot(document, 640, 360)));
        items.add(measure("FFT 频谱", () -> spectrumImage(document)));
        items.add(measure("统计特征", () -> renderFeature(document,
                Features.FeatureType.STATISTICAL, 640, 360)));
        items.add(measure("纹理特征", () -> renderFeature(document,
                Features.FeatureType.TEXTURE, 640, 360)));
        items.add(measure("形状特征", () -> renderFeature(geometry,
                Features.FeatureType.SHAPE, 640, 360)));
        items.add(measure("颜色特征", () -> renderFeature(document,
                Features.FeatureType.COLOR, 640, 360)));
        items.add(measure("频域特征", () -> renderFeature(document,
                Features.FeatureType.FREQUENCY, 640, 360)));
        items.add(measure("小波特征", () -> renderFeature(document,
                Features.FeatureType.WAVELET, 640, 360)));
        items.add(measure("梯度特征", () -> renderFeature(document,
                Features.FeatureType.GRADIENT, 640, 360)));
        items.add(measure("灰度直方图", () -> renderFeature(document,
                Features.FeatureType.HISTOGRAM, 640, 360)));
        items.add(measure("HOG 特征", () -> renderSeries(Features.hog(document), "HOG", 640, 360)));
        items.add(measure("LBP 特征", () -> renderSeries(Features.lbp(document), "LBP", 640, 360)));
        double[] q = new double[8];
        for (int i = 0; i < 8; i += 2) {
            q[i] = SampleImages.DEMO_QUAD[i] * scene.getWidth();
            q[i + 1] = SampleImages.DEMO_QUAD[i + 1] * scene.getHeight();
        }
        items.add(measure("四角透视矫正", () -> Pix.fourPointWarp(scene, q)));
        items.add(measure("区域生长", () -> Pix.regionGrow(synthetic,
                synthetic.getWidth() / 2, (int) (synthetic.getHeight() * 0.4), 40)));
        items.add(measure("泛洪填充", () -> Pix.floodFill(synthetic, 2, 2, 0xFF66D9E8, 25)));
        items.add(measure("透视投影", () -> Pix.perspective(synthetic,
                new double[]{0, 0, 959, 0, 959, 639, 0, 639},
                new double[]{120, 40, 900, 120, 820, 600, 60, 520})));

        for (Item item : items) {
            System.out.printf("%-16s %5d ms  %dx%d%n", item.name, item.ms,
                    item.image.getWidth(), item.image.getHeight());
        }

        BufferedImage collage = collage(items, 6, 300, 250);
        Pix.write(collage, "target/showcase.png");
        System.out.println("written target/showcase.png");
    }

    private static BufferedImage spectrumImage(BufferedImage image) {
        float[] mag = com.pixforge.Features.frequencySpectrum(image);
        int n = 128;
        BufferedImage out = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
        double max = 0;
        for (float v : mag) {
            max = Math.max(max, Math.log1p(v));
        }
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int sx = (x + n / 2) % n, sy = (y + n / 2) % n;
                double v = Math.log1p(mag[sy * n + sx]) / (max <= 0 ? 1 : max);
                int c = (int) Math.round(v * 255);
                out.setRGB(x, y, (c << 16) | (c << 8) | c);
            }
        }
        return out;
    }

    private static BufferedImage renderPlot(BufferedImage image, int w, int h) {
        PlotPanel panel = new PlotPanel(image);
        panel.setSize(w, h);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        panel.paint(g);
        g.dispose();
        return out;
    }

    private static BufferedImage renderFeature(BufferedImage image,
                                               Features.FeatureType type, int w, int h) {
        return renderSeries(Features.extract(image, type), type.name(), w, h);
    }

    private static BufferedImage renderSeries(float[] values, String title, int w, int h) {
        if (values == null) {
            values = new float[0];
        }
        double[] series = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            series[i] = values[i];
        }
        PlotPanel panel = new PlotPanel();
        panel.setSeries(series, title + " (" + values.length + ")");
        panel.setSize(w, h);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        panel.paint(g);
        g.dispose();
        return out;
    }

    private static Item measure(String name, Supplier<BufferedImage> op) {
        long t0 = System.nanoTime();
        BufferedImage image = op.get();
        long ms = Math.max(0, (System.nanoTime() - t0) / 1_000_000);
        return new Item(name, image, ms);
    }

    private static BufferedImage collage(List<Item> items, int cols, int cellW, int cellH) {
        int rows = (items.size() + cols - 1) / cols;
        int width = cols * cellW, height = rows * cellH + 40;
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(new Color(246, 247, 249));
        g.fillRect(0, 0, width, height);
        g.setColor(new Color(28, 30, 34));
        g.setFont(new Font("Microsoft YaHei", Font.BOLD, 24));
        g.drawString("PixForge — pure Java image processing", 20, 28);

        Font labelFont = new Font("Microsoft YaHei", Font.PLAIN, 15);
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            int col = i % cols, row = i / cols;
            int cx = col * cellW, cy = row * cellH + 40;
            g.setColor(Color.WHITE);
            g.fillRoundRect(cx + 8, cy + 8, cellW - 16, cellH - 16, 10, 10);
            g.setColor(new Color(225, 228, 234));
            g.setStroke(new BasicStroke(1f));
            g.drawRoundRect(cx + 8, cy + 8, cellW - 16, cellH - 16, 10, 10);

            double scale = Math.min((cellW - 36.0) / item.image.getWidth(),
                    (cellH - 62.0) / item.image.getHeight());
            scale = Math.min(scale, 1.0);
            int dw = Math.max(1, (int) Math.round(item.image.getWidth() * scale));
            int dh = Math.max(1, (int) Math.round(item.image.getHeight() * scale));
            int dx = cx + (cellW - dw) / 2;
            int dy = cy + 16 + (cellH - 52 - dh) / 2;
            g.drawImage(item.image, dx, dy, dw, dh, null);

            g.setColor(new Color(40, 44, 50));
            g.setFont(labelFont);
            int tw = g.getFontMetrics().stringWidth(item.name);
            g.drawString(item.name, cx + (cellW - tw) / 2, cy + cellH - 22);
        }
        g.dispose();
        return out;
    }
}
