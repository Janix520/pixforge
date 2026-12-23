package com.pixforge;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实管线的 golden-image 回归：固定合成样张 + 固定参数，结果与仓库内基准图逐像素比较。
 * <p>
 * 基准图重新生成：{@code java -cp target/test-classes:target/classes
 * com.pixforge.GoldenImageTest --generate}（在项目根目录执行）。
 */
class GoldenImageTest {

    @Test
    void documentPipelineMatchesGolden() throws Exception {
        assertGolden("document_otsu.png", documentPipeline(), 1);
    }

    @Test
    void geometryPipelineMatchesGolden() throws Exception {
        assertGolden("geometry_lanczos.png", geometryPipeline(), 3);
    }

    private static void assertGolden(String name, BufferedImage actual, int tolerance)
            throws Exception {
        try (InputStream in = GoldenImageTest.class.getResourceAsStream("/golden/" + name)) {
            assertNotNull(in, "missing golden resource /golden/" + name);
            BufferedImage expected = ImageIO.read(in);
            assertNotNull(expected, "cannot decode golden " + name);
            assertEquals(expected.getWidth(), actual.getWidth(), name + " width");
            assertEquals(expected.getHeight(), actual.getHeight(), name + " height");
            int bad = 0, max = 0;
            for (int y = 0; y < expected.getHeight(); y++) {
                for (int x = 0; x < expected.getWidth(); x++) {
                    int a = expected.getRGB(x, y), b = actual.getRGB(x, y);
                    for (int shift = 0; shift <= 24; shift += 8) {
                        int d = Math.abs(((a >>> shift) & 0xFF) - ((b >>> shift) & 0xFF));
                        if (d > tolerance) {
                            bad++;
                            max = Math.max(max, d);
                        }
                    }
                }
            }
            assertTrue(bad == 0, name + " differs: " + bad + " channels, max diff " + max);
        }
    }

    private static BufferedImage documentPipeline() {
        BufferedImage img = documentScene();
        return Pix.otsu(Pix.grayscale(img));
    }

    private static BufferedImage geometryPipeline() {
        BufferedImage img = geometryScene();
        BufferedImage rotated = Pix.rotate(img, 25, true, 0xFFFFFFFF);
        return Pix.resize(rotated, 200, 160, Pix.Interpolation.LANCZOS);
    }

    private static BufferedImage documentScene() {
        int w = 320, h = 240;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int v = 238 - ((x * 3 + y * 2) & 7);
                img.setRGB(x, y, rgb(v, v, v));
            }
        }
        for (int line = 0; line < 12; line++) {
            int top = 18 + line * 17;
            int len = 190 + (line * 37) % 90;
            fill(img, 24, top, len, 7, rgb(28, 32, 38));
            if (line % 3 == 0) {
                fill(img, 24 + len + 14, top, 30, 7, rgb(90, 94, 100));
            }
        }
        fill(img, 236, 24, 64, 88, rgb(150, 154, 160));
        for (int y = 28; y < 108; y += 6) {
            fill(img, 240, y, 56, 3, rgb(40 + y % 40, 44, 48));
        }
        return img;
    }

    private static BufferedImage geometryScene() {
        int w = 240, h = 180;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        fill(img, 0, 0, w, h, rgb(248, 248, 246));
        fill(img, 18, 18, 80, 52, rgb(34, 76, 150));
        fill(img, 132, 22, 84, 42, rgb(206, 84, 42));
        fill(img, 26, 108, 64, 52, rgb(42, 150, 92));
        fill(img, 138, 96, 72, 64, rgb(96, 72, 170));
        for (int y = -18; y <= 18; y++) {
            for (int x = -18; x <= 18; x++) {
                if (x * x + y * y <= 18 * 18) {
                    int px = 205 + x, py = 150 + y;
                    if (px >= 0 && px < w && py >= 0 && py < h) {
                        img.setRGB(px, py, rgb(230, 190, 40));
                    }
                }
            }
        }
        return img;
    }

    private static void fill(BufferedImage img, int x, int y, int w, int h, int color) {
        for (int yy = y; yy < y + h && yy < img.getHeight(); yy++) {
            for (int xx = x; xx < x + w && xx < img.getWidth(); xx++) {
                if (xx >= 0 && yy >= 0) {
                    img.setRGB(xx, yy, color);
                }
            }
        }
    }

    private static int rgb(int r, int g, int b) {
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** 重新生成基准图；正常测试不会调用。 */
    public static void main(String[] args) throws Exception {
        if (args.length == 0 || !args[0].equals("--generate")) {
            System.out.println("usage: GoldenImageTest --generate");
            return;
        }
        Path dir = Path.of("src/test/resources/golden");
        Files.createDirectories(dir);
        ImageIO.write(documentPipeline(), "png", dir.resolve("document_otsu.png").toFile());
        ImageIO.write(geometryPipeline(), "png", dir.resolve("geometry_lanczos.png").toFile());
        System.out.println("written " + dir.toAbsolutePath());
    }
}
