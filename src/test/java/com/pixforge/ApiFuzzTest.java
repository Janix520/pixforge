package com.pixforge;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.fail;

/** 随机参数/随机图像类型下调用公共 API，要求只出现允许的参数异常，不出现越界/OOM/意外异常。 */
class ApiFuzzTest {

    private static final int[] TYPES = {
            BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_INT_ARGB,
            BufferedImage.TYPE_INT_ARGB_PRE, BufferedImage.TYPE_3BYTE_BGR,
            BufferedImage.TYPE_4BYTE_ABGR, BufferedImage.TYPE_4BYTE_ABGR_PRE,
            BufferedImage.TYPE_USHORT_565_RGB, BufferedImage.TYPE_USHORT_555_RGB,
            BufferedImage.TYPE_BYTE_GRAY, BufferedImage.TYPE_USHORT_GRAY,
            BufferedImage.TYPE_BYTE_BINARY, BufferedImage.TYPE_BYTE_INDEXED
    };

    @Test
    void randomPublicApiCallsDoNotLeakUnexpectedFailures() {
        Random random = new Random(20261210);
        for (int iter = 0; iter < 120; iter++) {
            int w = 1 + random.nextInt(40);
            int h = 1 + random.nextInt(40);
            int type = TYPES[random.nextInt(TYPES.length)];
            BufferedImage img = image(random, w, h, type);
            BufferedImage other = image(random, w, h, TYPES[random.nextInt(TYPES.length)]);
            int radius = random.nextInt(6);
            int window = 1 + random.nextInt(40);
            double sigma = 0.2 + random.nextDouble() * 3;
            double threshold = random.nextInt(256);

            run("copy", () -> Pix.copy(img));
            run("gray", () -> Pix.grayscale(img));
            run("invert", () -> Pix.invert(img));
            run("brightness", () -> Pix.brightness(img, random.nextInt(511) - 255));
            run("contrast", () -> Pix.contrast(img, 0.2 + random.nextDouble() * 3));
            run("gamma", () -> Pix.gamma(img, 0.2 + random.nextDouble() * 3));
            run("posterize", () -> Pix.posterize(img, 2 + random.nextInt(15)));
            run("histEqualize", () -> Pix.histEqualize(img));
            run("clahe", () -> Pix.clahe(img, 1 + random.nextInt(8),
                    1 + random.nextInt(8), random.nextDouble() * 4));
            run("threshold", () -> Pix.threshold(img, (int) threshold));
            run("otsu", () -> Pix.otsu(img));
            run("adaptive", () -> Pix.adaptiveThreshold(img, window, random.nextDouble() * 20));
            run("sauvola", () -> Pix.sauvola(img, window, random.nextDouble() * 0.5));
            run("niblack", () -> Pix.niblack(img, window, random.nextDouble() * 0.5));
            run("bernsen", () -> Pix.bernsen(img, window, random.nextDouble(),
                    random.nextInt(80)));
            run("adaptiveOtsu", () -> Pix.adaptiveOtsu(img, window));
            run("box", () -> Pix.boxBlur(img, radius));
            run("gauss", () -> Pix.gaussianBlur(img, sigma));
            run("bilateral", () -> Pix.bilateral(img, radius, sigma, 5 + random.nextDouble() * 60));
            run("median", () -> Pix.medianBlur(img, radius));
            run("min", () -> Pix.minBlur(img, radius));
            run("max", () -> Pix.maxBlur(img, radius));
            run("mode", () -> Pix.modeBlur(img, radius));
            run("sharpen", () -> Pix.sharpen(img, random.nextFloat() * 2));
            run("unsharp", () -> Pix.unsharpMask(img, sigma, random.nextDouble() * 2));
            run("emboss", () -> Pix.emboss(img));
            run("sobel", () -> Pix.sobel(img));
            run("prewitt", () -> Pix.prewitt(img));
            run("laplacian", () -> Pix.laplacian(img));
            run("canny", () -> Pix.canny(img, random.nextInt(128), 128 + random.nextInt(128)));
            run("dilate", () -> Pix.dilate(img, radius));
            run("erode", () -> Pix.erode(img, radius));
            run("open", () -> Pix.open(img, radius));
            run("close", () -> Pix.close(img, radius));
            run("gradient", () -> Pix.morphGradient(img, radius));
            run("topHat", () -> Pix.topHat(img, radius));
            run("blackHat", () -> Pix.blackHat(img, radius));
            run("rotate90", () -> Pix.rotate90(img));
            run("rotate", () -> Pix.rotate(img, random.nextInt(720) - 360,
                    random.nextBoolean()));
            run("resize", () -> Pix.resize(img, 1 + random.nextInt(64),
                    1 + random.nextInt(64), Pix.Interpolation.values()
                            [random.nextInt(Pix.Interpolation.values().length)]));
            run("fit", () -> Pix.fit(img, 1 + random.nextInt(64), 1 + random.nextInt(64)));
            run("letterbox", () -> Pix.letterbox(img, 1 + random.nextInt(64),
                    1 + random.nextInt(64)));
            run("crop", () -> Pix.crop(img, 0, 0, w, h));
            run("pad", () -> Pix.pad(img, random.nextInt(4), 0xFF102030));
            run("translate", () -> Pix.translate(img, random.nextInt(80) - 40,
                    random.nextInt(80) - 40));
            run("affine", () -> Pix.affine(img, new double[]{
                    0.5 + random.nextDouble(), random.nextDouble() - 0.5, random.nextInt(10),
                    random.nextDouble() - 0.5, 0.5 + random.nextDouble(), random.nextInt(10)}));
            run("perspective", () -> {
                double[] src = {0, 0, w - 1, 0, w - 1, h - 1, 0, h - 1};
                double[] dst = {random.nextInt(8), random.nextInt(8),
                        w - 1 + random.nextInt(8), random.nextInt(8),
                        w - 1 + random.nextInt(8), h - 1 + random.nextInt(8),
                        random.nextInt(8), h - 1 + random.nextInt(8)};
                Pix.perspective(img, src, dst, w + 8, h + 8);
            });
            run("fourPointWarp", () -> {
                double[] q = {0, 0, Math.max(1, w - 1), 0,
                        Math.max(1, w - 1), Math.max(1, h - 1), 0, Math.max(1, h - 1)};
                Pix.fourPointWarp(img, q);
            });
            run("delaunay", () -> {
                List<Pix.Point> points = new ArrayList<>();
                int n = 3 + random.nextInt(18);
                for (int i = 0; i < n; i++) {
                    points.add(new Pix.Point(random.nextInt(w + 8), random.nextInt(h + 8)));
                }
                Pix.delaunay(points);
                Pix.convexHull(points);
                Pix.simplify(points, 1 + random.nextDouble() * 3);
            });
            run("composite", () -> Pix.composite(img, other, random.nextDouble()));
            run("add", () -> Pix.add(img, other));
            run("blend", () -> Pix.blend(img, other, random.nextDouble()));
            run("histogram", () -> Pix.histogram(img, random.nextInt(3)));
            run("components", () -> Pix.components(img, (int) threshold, random.nextInt(10)));
            run("regions", () -> Pix.regions(img, (int) threshold, random.nextInt(10)));
            run("floodFill", () -> Pix.floodFill(img, w / 2, h / 2,
                    0xFF00FF00, random.nextInt(80)));
            run("regionGrow", () -> Pix.regionGrow(img, w / 2, h / 2, random.nextInt(80)));

            run("hog", () -> Features.hog(img, 1 + random.nextInt(8), 1 + random.nextInt(18)));
            run("lbp", () -> Features.lbp(img, 1 + random.nextInt(3), 1 + random.nextInt(9)));
            run("lbpUniform", () -> Features.lbpUniform(img,
                    1 + random.nextInt(3), 1 + random.nextInt(9)));
            run("rgbHist", () -> Features.rgbHistogram(img, 1 + random.nextInt(16)));
            run("hsvHist", () -> Features.hsvHistogram(img, 1 + random.nextInt(16),
                    1 + random.nextInt(8), 1 + random.nextInt(8)));
            run("texture", () -> Features.texture(img));
            run("statistical", () -> Features.statistical(img));
            run("gradientFeatures", () -> Features.gradient(img));
            run("frequency", () -> Features.frequency(img));
            run("wavelet", () -> Features.wavelet(img));
            run("vector", () -> Features.vector(img));
            run("extractAll", () -> Features.extractAll(img));
            run("spatialPyramid", () -> Features.spatialPyramid(img,
                    Features.FeatureType.HISTOGRAM, 1 + random.nextInt(4)));

            run("fast", () -> Keypoints.fast(img, random.nextInt(60)));
            run("orb", () -> Keypoints.orb(img, 1 + random.nextInt(40), random.nextInt(40)));
            run("sift", () -> Sift.descriptors(img, 64, 20));
            run("surf", () -> Surf.descriptors(img, 64, 20, 0.0001 + random.nextDouble() * 0.01));

            run("draw", () -> {
                BufferedImage out = Draw.rect(img, 0, 0, w / 2, h / 2, Color.RED, 1f);
                Draw.text(out, "x", 1, 1, new Font("SansSerif", Font.PLAIN, 10), Color.BLUE);
            });
            run("png", () -> {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                Pix.write(img, "png", out);
                Pix.read(new ByteArrayInputStream(out.toByteArray()));
            });
            run("jpg", () -> {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                Pix.writeJpeg(img, out, random.nextInt(101));
                Pix.read(new ByteArrayInputStream(out.toByteArray()));
            });
        }
    }

    private static BufferedImage image(Random random, int w, int h, int type) {
        BufferedImage img = new BufferedImage(w, h, type);
        List<Integer> colors = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            colors.add(0xFF000000 | random.nextInt(0x1000000));
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, colors.get(random.nextInt(colors.size())));
            }
        }
        return img;
    }

    private static void run(String name, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | UncheckedIOException expected) {
            // 合法参数拒绝
        } catch (Throwable t) {
            fail(name + " leaked " + t, t);
        }
    }
}
