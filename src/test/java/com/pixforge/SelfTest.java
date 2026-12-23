package com.pixforge;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import com.pixforge.ui.ImageViewer;
import com.pixforge.ui.PlotPanel;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

/**
 * 不依赖 JUnit 的端到端自检：正确性、边界/破坏性、对比性、性能。
 * 运行：
 * <pre>
 *   mvn -q test-compile
 *   java -cp target/classes;target/test-classes com.pixforge.SelfTest
 *   java --add-modules jdk.incubator.vector -cp target/classes;target/test-classes com.pixforge.SelfTest
 * </pre>
 */
public final class SelfTest {

    private static int passed;
    private static final List<String> failures = new ArrayList<>();

    public static void main(String[] args) {
        if (runAll() != 0) {
            System.exit(1);
        }
    }

    /** 运行全部自检并返回失败数；供 main 与 JUnit 包装器复用。 */
    public static int runAll() {
        passed = 0;
        failures.clear();
        System.out.println("PixForge SelfTest | vector=" + Pix.vectorEnabled()
                + " | java=" + System.getProperty("java.version"));

        test("grayscale Rec.601", SelfTest::testGrayscale);
        test("invert", SelfTest::testInvert);
        test("brightness/contrast/gamma", SelfTest::testPointTransforms);
        test("posterize/pad", SelfTest::testPosterizePad);
        test("histogram equalize & stretch", SelfTest::testHistogram);
        test("CLAHE", SelfTest::testClahe);
        test("Otsu", SelfTest::testOtsu);
        test("global/local threshold", SelfTest::testThresholds);
        test("box blur", SelfTest::testBoxBlur);
        test("gaussian blur", SelfTest::testGaussian);
        test("bilateral filter", SelfTest::testBilateral);
        test("median filter", SelfTest::testMedian);
        test("min/max/mode filter", SelfTest::testRankFilters);
        test("convolve/sharpen/emboss", SelfTest::testConvolve);
        test("sobel/prewitt/laplacian", SelfTest::testEdges);
        test("canny", SelfTest::testCanny);
        test("morphology", SelfTest::testMorphology);
        test("flip/rotate90/transpose", SelfTest::testOrthogonal);
        test("arbitrary rotation", SelfTest::testRotateArbitrary);
        test("deskew", SelfTest::testDeskew);
        test("resize/crop/translate", SelfTest::testResizeCropTranslate);
        test("resize AREA / fit", SelfTest::testResizeAreaFit);
        test("BICUBIC/LANCZOS interpolation", SelfTest::testKernelInterpolation);
        test("alpha-aware geometry", SelfTest::testAlphaGeometry);
        test("affine", SelfTest::testAffine);
        test("homography", SelfTest::testHomography);
        test("orderQuad", SelfTest::testOrderQuad);
        test("perspective", SelfTest::testPerspective);
        test("fourPointWarp", SelfTest::testFourPointWarp);
        test("arithmetic", SelfTest::testArithmetic);
        test("alpha composite", SelfTest::testComposite);
        test("bitwise", SelfTest::testBitwise);
        test("channels & unsharp", SelfTest::testChannelsUnsharp);
        test("alpha/channel/hsv adjust", SelfTest::testPortedPointOps);
        test("weighted grayscale", SelfTest::testWeightedGrayscale);
        test("mosaic/salt", SelfTest::testMosaicSalt);
        test("color diff histogram", SelfTest::testColorDiffHistogram);
        test("floodFill/regionGrow", SelfTest::testSegment);
        test("components", SelfTest::testComponents);
        test("component rectangles", SelfTest::testComponentRects);
        test("regions & holes", SelfTest::testRegions);
        test("convex hull", SelfTest::testConvexHull);
        test("triangulation", SelfTest::testTriangulation);
        test("delaunay", SelfTest::testDelaunay);
        test("HOG features", SelfTest::testHog);
        test("LBP features", SelfTest::testLbp);
        test("uniform LBP & distance", SelfTest::testLbpUniformDistance);
        test("FAST/ORB keypoints", SelfTest::testFastOrb);
        test("SIFT detect/descriptor/match", SelfTest::testSift);
        test("SURF detect/descriptor/match", SelfTest::testSurf);
        test("color histograms/stats", SelfTest::testColorFeatures);
        test("GLCM texture", SelfTest::testTexture);
        test("shape features", SelfTest::testShapeFeatures);
        test("feature vector", SelfTest::testFeatureVector);
        test("statistical/gradient/histogram", SelfTest::testStatGradientHist);
        test("frequency/wavelet", SelfTest::testFrequencyWavelet);
        test("feature types", SelfTest::testFeatureTypes);
        test("accelerator SPI", SelfTest::testAcceleratorSpi);
        test("simplify & metrics", SelfTest::testSimplifyMetrics);
        test("letterbox", SelfTest::testLetterbox);
        test("draw/stack/jpeg", SelfTest::testDrawStackJpeg);
        test("UI viewer & plot", SelfTest::testUiPanels);
        test("skeletonize", SelfTest::testSkeleton);
        test("differential filters", SelfTest::testDifferentialFilters);
        test("parallel differential", SelfTest::testParallelDifferential);
        test("differential threshold", SelfTest::testDifferentialThreshold);
        test("differential edges", SelfTest::testDifferentialEdges);
        test("thread safety", SelfTest::testConcurrency);
        test("alpha preservation", SelfTest::testAlpha);
        test("premultiplied alpha filters", SelfTest::testPremultipliedAlpha);
        test("one pixel images", SelfTest::testOnePixel);
        test("null & invalid input", SelfTest::testInvalid);
        test("regression fixes", SelfTest::testRegressionFixes);
        test("PNG roundtrip", SelfTest::testIO);
        test("EXIF orientation", SelfTest::testExif);
        test("random fuzz", SelfTest::testFuzz);
        test("vector consistency", SelfTest::testVector);
        test("performance", SelfTest::testPerformance);

        System.out.println();
        System.out.println("passed=" + passed + " failed=" + failures.size());
        for (String f : failures) {
            System.out.println("  FAIL " + f);
        }
        return failures.size();
    }

    // ------------------------------------------------------------------ harness

    private interface Body {
        void run() throws Exception;
    }

    private static void test(String name, Body body) {
        try {
            body.run();
            passed++;
            System.out.println("  ok   " + name);
        } catch (Throwable t) {
            failures.add(name + " -> " + t);
            System.out.println("  FAIL " + name + " -> " + t);
            if (!(t instanceof AssertionError)) {
                t.printStackTrace(System.out);
            }
        }
    }

    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }

    private static void eq(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void eqColor(int expected, int actual, String msg) {
        if ((expected & 0x00FFFFFF) != (actual & 0x00FFFFFF)) {
            throw new AssertionError(msg + " expected="
                    + Integer.toHexString(expected) + " actual=" + Integer.toHexString(actual));
        }
    }

    private static void near(double expected, double actual, double eps, String msg) {
        if (Math.abs(expected - actual) > eps) {
            throw new AssertionError(msg + " expected=" + expected + " actual=" + actual);
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static int gray(int v) {
        return 0xFF000000 | (v << 16) | (v << 8) | v;
    }

    private static BufferedImage image(int w, int h, java.util.function.IntBinaryOperator f) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, f.applyAsInt(x, y));
            }
        }
        return img;
    }

    private static BufferedImage solid(int w, int h, int argb) {
        return image(w, h, (x, y) -> argb);
    }

    /** 左黑右白，中间一条竖直边。 */
    private static BufferedImage verticalEdge(int w, int h) {
        return image(w, h, (x, y) -> x < w / 2 ? gray(0) : gray(255));
    }

    /** 双峰直方图：一半 40，一半 200。 */
    private static BufferedImage bimodal(int w, int h) {
        return image(w, h, (x, y) -> x < w / 2 ? gray(40) : gray(200));
    }

    /** 背景有光照渐变 + 深色竖条，模拟文档文字。 */
    private static BufferedImage textLike(int w, int h) {
        Random rnd = new Random(7);
        return image(w, h, (x, y) -> {
            int base = 110 + (x * 90 / Math.max(1, w - 1));
            int noise = rnd.nextInt(13) - 6;
            boolean bar = (x / 12) % 5 == 0 && x % 12 < 5;
            int v = bar ? 35 + rnd.nextInt(9) : base + noise;
            return gray(v);
        });
    }

    private static int blackCount(BufferedImage img) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) & 0x00FFFFFF) == 0) {
                    n++;
                }
            }
        }
        return n;
    }

    private static int whiteCount(BufferedImage img) {
        return img.getWidth() * img.getHeight() - blackCount(img);
    }

    // ------------------------------------------------------------------ tests

    private static void testGrayscale() {
        BufferedImage img = image(3, 1, (x, y) -> switch (x) {
            case 0 -> 0xFFFF0000;
            case 1 -> 0xFF00FF00;
            default -> 0xFF0000FF;
        });
        BufferedImage g = Pix.grayscale(img);
        near(77, g.getRGB(0, 0) & 0xFF, 2, "red luminance");
        near(150, g.getRGB(1, 0) & 0xFF, 2, "green luminance");
        near(29, g.getRGB(2, 0) & 0xFF, 2, "blue luminance");
        eq(gray(100), Pix.grayscale(solid(4, 4, gray(100))).getRGB(1, 1), "gray stable");
    }

    private static void testInvert() {
        BufferedImage img = image(10, 10, (x, y) -> 0xFF000000 | (x * 20 << 16) | (y * 20 << 8) | 60);
        BufferedImage once = Pix.invert(img);
        BufferedImage twice = Pix.invert(once);
        assertSame(img, twice, "invert twice");
        eqColor(0xFFFFFF, Pix.invert(solid(2, 2, 0xFF000000)).getRGB(0, 0), "invert black");
    }

    private static void testPointTransforms() {
        BufferedImage img = image(256, 1, (x, y) -> gray(x));
        eq(0, Pix.grayscale(Pix.brightness(img, -255)).getRGB(255, 0) & 0xFF, "brightness clamp");
        eq(255, Pix.grayscale(Pix.brightness(img, 255)).getRGB(0, 0) & 0xFF, "brightness clamp high");
        BufferedImage contrast = Pix.contrast(img, 2.0);
        eq(0, contrast.getRGB(64, 0) & 0xFF, "contrast low");
        eq(255, contrast.getRGB(192, 0) & 0xFF, "contrast high");
        BufferedImage gamma = Pix.gamma(img, 2.0);
        check((gamma.getRGB(128, 0) & 0xFF) < 128, "gamma > 1 darkens");
        check((Pix.gamma(img, 0.5).getRGB(128, 0) & 0xFF) > 128, "gamma < 1 brightens");
        BufferedImage sepia = Pix.sepia(img);
        check((sepia.getRGB(120, 0) >> 16 & 0xFF) >= (sepia.getRGB(120, 0) & 0xFF), "sepia warm");
    }

    private static void testPosterizePad() {
        BufferedImage ramp = image(256, 1, (x, y) -> gray(x));
        BufferedImage two = Pix.posterize(ramp, 2);
        boolean saw0 = false, saw255 = false;
        for (int x = 0; x < 256; x++) {
            int v = two.getRGB(x, 0) & 0xFF;
            check(v == 0 || v == 255, "posterize 2 levels: " + v);
            saw0 |= v == 0;
            saw255 |= v == 255;
        }
        check(saw0 && saw255, "posterize 2 levels endpoints");
        BufferedImage four = Pix.posterize(ramp, 4);
        for (int x = 0; x < 256; x++) {
            int v = four.getRGB(x, 0) & 0xFF;
            check(v == 0 || v == 85 || v == 170 || v == 255, "posterize 4 levels: " + v);
        }

        BufferedImage small = image(2, 2, (x, y) -> gray(x * 100 + y * 40));
        BufferedImage padded = Pix.pad(small, 2, 0xFFFF0000);
        eq(6, padded.getWidth(), "pad width");
        eq(6, padded.getHeight(), "pad height");
        eqColor(0xFF0000, padded.getRGB(0, 0), "pad background");
        eqColor(small.getRGB(0, 0), padded.getRGB(2, 2), "pad content");
        eqColor(small.getRGB(1, 1), padded.getRGB(3, 3), "pad content corner");
        assertSame(small, Pix.pad(small, 0, 0), "pad zero");
    }

    private static void testHistogram() {
        BufferedImage low = image(100, 100, (x, y) -> gray(100 + (x % 10)));
        BufferedImage eq = Pix.histEqualize(low);
        int min = 255, max = 0;
        for (int y = 0; y < eq.getHeight(); y++) {
            for (int x = 0; x < eq.getWidth(); x++) {
                int v = eq.getRGB(x, y) & 0xFF;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
        }
        eq(0, min, "equalized min");
        eq(255, max, "equalized max");

        BufferedImage stretched = Pix.contrastStretch(low);
        eq(0, stretched.getRGB(0, 0) & 0xFF, "stretch min");
        eq(255, stretched.getRGB(9, 0) & 0xFF, "stretch max");

        BufferedImage constant = solid(6, 4, gray(90));
        assertSame(constant, Pix.histEqualize(constant), "equalize constant");
        assertSame(constant, Pix.contrastStretch(constant), "stretch constant");
    }

    private static void testOtsu() {
        BufferedImage img = bimodal(100, 100);
        int t = Pix.otsuThreshold(img);
        check(t >= 40 && t < 200, "otsu threshold in gap: " + t);
        BufferedImage bin = Pix.otsu(img);
        eq(5000, blackCount(bin), "otsu black half");
        eq(5000, whiteCount(bin), "otsu white half");
        eq(t, Thresholding.otsuThresholdHist(histogramOf(img)), "otsu histogram path");
    }

    private static void testClahe() {
        BufferedImage flat = solid(32, 24, gray(100));
        BufferedImage flatClahe = Pix.clahe(flat, 4, 4, 2);
        int v = flatClahe.getRGB(0, 0) & 0xFF;
        for (int y = 0; y < 24; y++) {
            for (int x = 0; x < 32; x++) {
                eq(v, flatClahe.getRGB(x, y) & 0xFF, "clahe flat uniform");
            }
        }
        assertSame(flat, Pix.clahe(flat, 4, 4, 0), "clahe no clip identity");

        BufferedImage low = image(64, 64, (x, y) ->
                gray(100 + ((x / 8 + y / 8) & 1) * 12 + x % 5));
        double before = grayStd(low);
        double after = grayStd(Pix.clahe(low, 4, 4, 0));
        check(after > before * 1.5, "clahe expands contrast: " + before + " -> " + after);
        eq(1, Pix.clahe(image(1, 1, (x, y) -> gray(50)), 8, 8, 2).getWidth(), "clahe tiny");

        boolean threw = false;
        try {
            Pix.clahe(low, 0, 4, 2);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "clahe invalid tiles rejected");
    }

    private static double grayStd(BufferedImage img) {
        int n = img.getWidth() * img.getHeight();
        double sum = 0, square = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int v = img.getRGB(x, y) & 0xFF;
                sum += v;
                square += (double) v * v;
            }
        }
        double mean = sum / n;
        return Math.sqrt(Math.max(0, square / n - mean * mean));
    }

    private static int[] histogramOf(BufferedImage img) {
        int[] h = new int[256];
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                h[img.getRGB(x, y) & 0xFF]++;
            }
        }
        return h;
    }

    private static void testThresholds() {
        BufferedImage img = textLike(240, 160);
        BufferedImage sauvola = Pix.sauvola(img, 15, 0.2);
        int sb = blackCount(sauvola);
        check(sb > 300 && sb < 240 * 160 * 0.7, "sauvola detects text: " + sb);
        int nb = blackCount(Pix.niblack(img, 15, 0.2));
        check(nb > 300 && nb < 240 * 160 * 0.9, "niblack detects text: " + nb);
        int ab = blackCount(Pix.adaptiveThreshold(img, 15, 8));
        check(ab > 300, "adaptive mean detects text: " + ab);
        int bb = blackCount(Pix.bernsen(img, 15, 0.5, 30));
        check(bb > 300, "bernsen detects text: " + bb);
        int ob = blackCount(Pix.adaptiveOtsu(img, 15));
        check(ob > 300, "adaptive otsu detects text: " + ob);

        BufferedImage fixed = Pix.threshold(img, 50);
        check(blackCount(fixed) > 0, "fixed threshold");
        eq(0xFFFFFFFF, fixed.getRGB(10, 0), "bright pixel white");
    }

    private static void testBoxBlur() {
        BufferedImage constant = solid(20, 20, gray(123));
        assertSame(constant, Pix.boxBlur(constant, 2), "box blur constant");

        BufferedImage impulse = solid(9, 9, gray(0));
        impulse.setRGB(4, 4, gray(90));
        BufferedImage blur = Pix.boxBlur(impulse, 1);
        eq(10, blur.getRGB(4, 4) & 0xFF, "impulse center");
        eq(10, blur.getRGB(4, 5) & 0xFF, "impulse neighbor");
        eq(0, blur.getRGB(0, 0) & 0xFF, "impulse far");
    }

    private static void testGaussian() {
        BufferedImage constant = solid(31, 23, gray(77));
        assertSame(constant, Pix.gaussianBlur(constant, 1.5), "gaussian constant");
        BufferedImage impulse = solid(11, 11, gray(0));
        impulse.setRGB(5, 5, gray(255));
        BufferedImage g = Pix.gaussianBlur(impulse, 1.0);
        check((g.getRGB(5, 5) & 0xFF) > (g.getRGB(5, 6) & 0xFF), "gaussian peak");
        check((g.getRGB(5, 6) & 0xFF) > (g.getRGB(5, 7) & 0xFF), "gaussian falloff");
    }

    private static void testBilateral() {
        BufferedImage flat = solid(16, 16, gray(120));
        assertNear(flat, Pix.bilateral(flat), 1, "bilateral flat");

        BufferedImage edge = image(31, 1, (x, y) -> x < 15 ? gray(20) : gray(230));
        BufferedImage filtered = Pix.bilateral(edge, 3, 2.0, 15.0);
        check((filtered.getRGB(15, 0) & 0xFF) > 200, "bilateral preserves edge");

        BufferedImage alpha = image(5, 1, (x, y) -> x == 0 ? 0x00FF0000 : 0xFFFFFFFF);
        BufferedImage soft = Pix.bilateral(alpha, 2, 2.0, 1000.0);
        boolean mixed = false;
        for (int x = 0; x < 5; x++) {
            int p = soft.getRGB(x, 0);
            int a = p >>> 24;
            if (a > 0 && a < 255) {
                mixed = true;
                eq(255, Pixels.r(p), "bilateral edge r");
                eq(255, Pixels.g(p), "bilateral edge g");
                eq(255, Pixels.b(p), "bilateral edge b");
            }
        }
        check(mixed, "bilateral alpha mixing");

        boolean threw = false;
        try {
            Pix.bilateral(flat, -1, 2, 25);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "bilateral negative radius rejected");
        threw = false;
        try {
            Pix.bilateral(flat, 1, 0, 25);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "bilateral zero sigma rejected");
        threw = false;
        try {
            Pix.bilateral(flat, 1, 2, Double.NaN);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "bilateral NaN sigma rejected");
    }

    private static void testMedian() {
        BufferedImage img = solid(9, 9, gray(100));
        img.setRGB(4, 4, gray(255));
        img.setRGB(1, 1, gray(0));
        img.setRGB(2, 1, gray(0));
        BufferedImage med = Pix.medianBlur(img, 1);
        for (int y = 0; y < 9; y++) {
            for (int x = 0; x < 9; x++) {
                eq(100, med.getRGB(x, y) & 0xFF, "median removes noise at " + x + "," + y);
            }
        }
    }

    private static void testRankFilters() {
        BufferedImage img = solid(7, 7, gray(100));
        img.setRGB(3, 3, gray(255));
        eq(255, Pix.maxBlur(img, 1).getRGB(2, 3) & 0xFF, "max blur");
        eq(100, Pix.minBlur(img, 1).getRGB(2, 3) & 0xFF, "min blur");

        BufferedImage mode = solid(7, 7, gray(60));
        for (int y = 2; y <= 4; y++) {
            for (int x = 2; x <= 4; x++) {
                mode.setRGB(x, y, gray(200));
            }
        }
        eq(200, Pix.modeBlur(mode, 1).getRGB(3, 3) & 0xFF, "mode blur majority");
    }

    private static void testConvolve() {
        BufferedImage img = image(20, 20, (x, y) -> gray((x * 7 + y * 3) & 0xFF));
        float[] identity = {0, 0, 0, 0, 1, 0, 0, 0, 0};
        assertSame(img, Pix.convolve(img, identity, 3), "identity convolution");
        BufferedImage sharp = Pix.sharpen(img, 1.0f);
        eq(img.getWidth(), sharp.getWidth(), "sharpen size");
        BufferedImage emboss = Pix.emboss(img);
        eq(img.getWidth(), emboss.getWidth(), "emboss size");
        eq(img.getHeight(), emboss.getHeight(), "emboss height");
    }

    private static void testEdges() {
        BufferedImage edge = verticalEdge(20, 20);
        BufferedImage sobel = Pix.sobel(edge);
        check((sobel.getRGB(9, 10) & 0xFF) > 200, "sobel at edge");
        eq(0, sobel.getRGB(3, 10) & 0xFF, "sobel flat");
        eq(0, sobel.getRGB(16, 10) & 0xFF, "sobel flat right");
        BufferedImage prewitt = Pix.prewitt(edge);
        check((prewitt.getRGB(9, 10) & 0xFF) > 150, "prewitt at edge");
        BufferedImage flat = Pix.laplacian(solid(10, 10, gray(140)));
        eq(0, flat.getRGB(5, 5) & 0xFF, "laplacian flat");
        check((Pix.laplacian(edge).getRGB(9, 10) & 0xFF) > 100, "laplacian at edge");
    }

    private static void testCanny() {
        BufferedImage square = image(60, 60, (x, y) ->
                (x >= 20 && x < 40 && y >= 20 && y < 40) ? gray(255) : gray(0));
        BufferedImage canny = Pix.canny(square);
        int white = whiteCount(canny);
        check(white > 40 && white < 400, "canny square edges: " + white);
        eq(0, whiteCount(Pix.canny(solid(20, 20, gray(128)))), "canny flat");
    }

    private static void testMorphology() {
        BufferedImage dot = solid(7, 7, gray(0));
        dot.setRGB(3, 3, gray(255));
        int dilated = whiteCount(Pix.dilate(dot, 1));
        eq(9, dilated, "dilate single pixel");
        eq(0, whiteCount(Pix.erode(dot, 1)), "erode single pixel");

        BufferedImage img = image(30, 30, (x, y) -> ((x / 4 + y / 4) % 2 == 0) ? gray(255) : gray(0));
        BufferedImage open = Pix.open(img, 1);
        BufferedImage close = Pix.close(img, 1);
        eq(30, open.getWidth(), "open size");
        eq(30, close.getWidth(), "close size");
        BufferedImage gradient = Pix.morphGradient(img, 1);
        check(whiteCount(gradient) > 0, "morph gradient edges");
        eq(0, Pix.topHat(solid(5, 5, gray(100)), 1).getRGB(2, 2) & 0x00FFFFFF,
                "top hat flat");

        BufferedImage random = image(19, 15, (x, y) -> gray((x * 37 + y * 61) & 0xFF));
        for (int r = 1; r <= 4; r++) {
            assertSame(naiveMorph(random, r, false), Pix.dilate(random, r),
                    "dilate rect r=" + r);
            assertSame(naiveMorph(random, r, true), Pix.erode(random, r),
                    "erode rect r=" + r);
        }
        eq(19, Pix.dilate(random, 10_000).getWidth(), "dilate huge radius");
        BufferedImage thin = new BufferedImage(3000, 1, BufferedImage.TYPE_INT_RGB);
        eq(3000, Pix.dilate(thin, 3000).getWidth(), "dilate 1xN huge radius");
    }

    private static BufferedImage naiveMorph(BufferedImage img, int radius, boolean min) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int vr = min ? 255 : 0, vg = vr, vb = vr;
                for (int dy = -radius; dy <= radius; dy++) {
                    int row = s.clampY(y + dy) * w;
                    for (int dx = -radius; dx <= radius; dx++) {
                        int p = s.argb[row + s.clampX(x + dx)];
                        int r = Pixels.r(p), g = Pixels.g(p), b = Pixels.b(p);
                        vr = min ? Math.min(vr, r) : Math.max(vr, r);
                        vg = min ? Math.min(vg, g) : Math.max(vg, g);
                        vb = min ? Math.min(vb, b) : Math.max(vb, b);
                    }
                }
                out[y * w + x] = (s.argb[y * w + x] & 0xFF000000) | (vr << 16) | (vg << 8) | vb;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static void testOrthogonal() {
        BufferedImage img = image(7, 4, (x, y) -> 0xFF000000 | ((x * 30) << 16) | ((y * 60) << 8));
        assertSame(img, Pix.flipHorizontal(Pix.flipHorizontal(img)), "flip h twice");
        assertSame(img, Pix.flipVertical(Pix.flipVertical(img)), "flip v twice");
        assertSame(img, Pix.transpose(Pix.transpose(img)), "transpose twice");
        BufferedImage r = img;
        for (int i = 0; i < 4; i++) {
            r = Pix.rotate90(r);
        }
        assertSame(img, r, "rotate90 four times");
        assertSame(img, Pix.rotate180(Pix.rotate180(img)), "rotate180 twice");
        BufferedImage r270 = Pix.rotate270(img);
        BufferedImage r90x3 = Pix.rotate90(Pix.rotate90(Pix.rotate90(img)));
        assertSame(r270, r90x3, "rotate270 == rotate90 x3");
        eq(img.getHeight(), Pix.rotate90(img).getWidth(), "rotate90 width");

        Random rnd = new Random(8);
        for (int iter = 0; iter < 25; iter++) {
            int w = 1 + rnd.nextInt(30), h = 1 + rnd.nextInt(30);
            BufferedImage random = image(w, h, (x, y) -> 0xFF000000
                    | ((x * 13 + y) & 0xFF) << 16 | ((y * 7) & 0xFF) << 8 | ((x ^ y) & 0xFF));
            assertSame(random, Pix.flipHorizontal(Pix.flipHorizontal(random)), "random flip h");
            assertSame(random, Pix.flipVertical(Pix.flipVertical(random)), "random flip v");
            assertSame(random, Pix.transpose(Pix.transpose(random)), "random transpose");
            assertSame(random, Pix.rotate180(Pix.rotate180(random)), "random rotate180");
            BufferedImage rotated = Pix.rotate90(Pix.rotate90(Pix.rotate90(Pix.rotate90(random))));
            assertSame(random, rotated, "random rotate90 x4");
        }
    }

    private static void testRotateArbitrary() {
        BufferedImage img = image(31, 17, (x, y) -> 0xFF000000 | ((x * 8) << 16) | ((y * 15) << 8) | 30);
        assertSame(img, Pix.rotate(img, 0.0), "rotate 0");
        assertNear(img, Pix.rotate(img, 360.0), 2, "rotate 360");
        BufferedImage expanded = Pix.rotate(img, 90, true);
        check(expanded.getWidth() == img.getHeight(), "expand width");
        check(expanded.getHeight() == img.getWidth(), "expand height");
        assertSame(Pix.rotate90(img), expanded, "rotate 90 expand == rotate90");
        assertSame(Pix.rotate270(img), Pix.rotate(img, -90, true), "rotate -90 expand == rotate270");
        assertSame(Pix.rotate180(img), Pix.rotate(img, 180, true), "rotate 180 expand == rotate180");
        BufferedImage rot45 = Pix.rotate(img, 45);
        eq(img.getWidth(), rot45.getWidth(), "rotate keep size");
    }

    private static void testDeskew() {
        BufferedImage doc = solid(420, 300, gray(248));
        for (int line = 0; line < 18; line++) {
            int y = 28 + line * 14;
            fillRect(doc, 50, y, 320, 5, gray(25));
        }
        double straight = Pix.deskewAngle(doc);
        check(Math.abs(straight) < 0.9, "deskew straight angle: " + straight);

        BufferedImage rotated = Pix.rotate(doc, 6, true, 0xFFFFFFFF);
        double angle = Pix.deskewAngle(rotated);
        near(-6, angle, 1.2, "deskew estimate");
        BufferedImage fixed = Pix.deskew(rotated);
        eq(rotated.getWidth(), fixed.getWidth(), "deskew width");
        eq(rotated.getHeight(), fixed.getHeight(), "deskew height");
        check(inkProjectionScore(fixed) > inkProjectionScore(rotated) * 1.05,
                "deskew improves projection: " + inkProjectionScore(rotated)
                        + " -> " + inkProjectionScore(fixed));
    }

    private static double inkProjectionScore(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        double sum = 0, square = 0;
        for (int y = 0; y < h; y++) {
            int row = 0;
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) & 0xFF) < 128) {
                    row++;
                }
            }
            sum += row;
            square += (double) row * row;
        }
        double mean = sum / h;
        return square / h - mean * mean;
    }

    private static void testResizeCropTranslate() {
        BufferedImage img = image(40, 30, (x, y) -> gray((x * 6 + y) & 0xFF));
        assertSame(img, Pix.resize(img, 40, 30), "resize same size");
        BufferedImage down = Pix.resize(img, 20, 15);
        eq(20, down.getWidth(), "resize width");
        eq(15, down.getHeight(), "resize height");
        BufferedImage nearest = Pix.resize(img, 80, 60, Pix.Interpolation.NEAREST);
        eqColor(img.getRGB(10, 10), nearest.getRGB(20, 20), "nearest 2x");
        BufferedImage crop = Pix.crop(img, 5, 6, 10, 8);
        eq(10, crop.getWidth(), "crop width");
        assertSame(Pix.crop(img, 5, 6, 10, 8), crop, "crop repeatable");
        BufferedImage moved = Pix.translate(img, 1, 1);
        eqColor(img.getRGB(0, 0), moved.getRGB(1, 1), "translate pixel");
        eqColor(0x000000, moved.getRGB(0, 0), "translate black");
    }

    private static void testResizeAreaFit() {
        BufferedImage checker = image(4, 4, (x, y) ->
                (x + y) % 2 == 0 ? gray(0) : gray(255));
        BufferedImage area = Pix.resize(checker, 2, 2, Pix.Interpolation.AREA);
        for (int y = 0; y < 2; y++) {
            for (int x = 0; x < 2; x++) {
                eq(128, area.getRGB(x, y) & 0xFF, "area average " + x + "," + y);
            }
        }
        BufferedImage alpha = image(2, 1, (x, y) -> x == 0
                ? (0 << 24) | 0x336699 : (200 << 24) | 0x336699);
        eq(100, Pix.resize(alpha, 1, 1, Pix.Interpolation.AREA).getRGB(0, 0) >>> 24,
                "area alpha average");

        BufferedImage big = image(400, 200, (x, y) -> gray((x + y) & 0xFF));
        BufferedImage thumb = Pix.fit(big, 100, 100);
        eq(100, thumb.getWidth(), "fit width");
        eq(50, thumb.getHeight(), "fit height");
        BufferedImage noUpscale = Pix.fit(big, 1000, 1000);
        eq(400, noUpscale.getWidth(), "fit no upscale");
        eq(200, noUpscale.getHeight(), "fit no upscale height");

        Random rnd = new Random(4);
        for (int iter = 0; iter < 20; iter++) {
            int w = 1 + rnd.nextInt(30), h = 1 + rnd.nextInt(30);
            BufferedImage random = image(w, h, (x, y) -> gray((x * 5 + y * 11) & 0xFF));
            assertSame(random, Pix.resize(random, w, h), "random resize identity");
            assertSame(random, Pix.resize(random, w, h, Pix.Interpolation.AREA),
                    "random area identity");
        }
    }

    private static void testKernelInterpolation() {
        BufferedImage flat = solid(20, 12, gray(90));
        for (Pix.Interpolation mode : new Pix.Interpolation[]{
                Pix.Interpolation.BICUBIC, Pix.Interpolation.LANCZOS}) {
            assertSame(flat, Pix.resize(flat, 20, 12, mode), "identity " + mode);
            BufferedImage up = Pix.resize(flat, 40, 24, mode);
            eq(40, up.getWidth(), "kernel width " + mode);
            eq(24, up.getHeight(), "kernel height " + mode);
            for (int y = 0; y < up.getHeight(); y++) {
                for (int x = 0; x < up.getWidth(); x++) {
                    eq(90, up.getRGB(x, y) & 0xFF, "kernel flat " + mode + " @" + x + "," + y);
                }
            }
        }

        BufferedImage step = image(10, 1, (x, y) -> x < 5 ? gray(0) : gray(255));
        BufferedImage stepUp = Pix.resize(step, 1000, 1, Pix.Interpolation.LANCZOS);
        int lo = 255, hi = 0;
        for (int x = 0; x < stepUp.getWidth(); x++) {
            int v = stepUp.getRGB(x, 0) & 0xFF;
            lo = Math.min(lo, v);
            hi = Math.max(hi, v);
        }
        check(lo < 10 && hi > 245, "lanczos preserves step: " + lo + ".." + hi);

        BufferedImage thinLine = image(1600, 1, (x, y) -> x == 11 ? gray(255) : gray(0));
        BufferedImage lineDown = Pix.resize(thinLine, 100, 1, Pix.Interpolation.LANCZOS);
        int max = 0;
        for (int x = 0; x < lineDown.getWidth(); x++) {
            max = Math.max(max, lineDown.getRGB(x, 0) & 0xFF);
        }
        check(max > 4, "lanczos downscale keeps thin line: " + max);

        BufferedImage gradient = image(16, 16, (x, y) -> gray((x * 12 + y * 5) & 0xFF));
        BufferedImage bicubic = Pix.resize(gradient, 32, 32, Pix.Interpolation.BICUBIC);
        BufferedImage lanczos = Pix.resize(gradient, 32, 32, Pix.Interpolation.LANCZOS);
        eq(32, bicubic.getWidth(), "bicubic width");
        eq(32, lanczos.getWidth(), "lanczos width");
        BufferedImage bilinear = Pix.resize(gradient, 32, 32, Pix.Interpolation.BILINEAR);
        check(!equalPixels(bicubic, bilinear), "bicubic differs bilinear");
        check(!equalPixels(lanczos, bilinear), "lanczos differs bilinear");

        BufferedImage line = image(4, 1, (x, y) -> x == 0 ? 0x00FF0000 : 0xFFFFFFFF);
        for (Pix.Interpolation mode : new Pix.Interpolation[]{
                Pix.Interpolation.BILINEAR, Pix.Interpolation.BICUBIC,
                Pix.Interpolation.LANCZOS}) {
            BufferedImage up = Pix.resize(line, 8, 1, mode);
            boolean edge = false;
            for (int x = 0; x < 8; x++) {
                int p = up.getRGB(x, 0);
                int a = p >>> 24;
                if (a > 0 && a < 255) {
                    edge = true;
                    eq(255, Pixels.r(p), "kernel edge r " + mode);
                    eq(255, Pixels.g(p), "kernel edge g " + mode);
                    eq(255, Pixels.b(p), "kernel edge b " + mode);
                }
            }
            check(edge, "kernel edge alpha " + mode);
        }
    }

    private static boolean equalPixels(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return false;
        }
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void testAlphaGeometry() {
        BufferedImage line = image(2, 1, (x, y) -> x == 0 ? 0x00FF0000 : 0xFFFFFFFF);
        int p = Pix.resize(line, 1, 1, Pix.Interpolation.AREA).getRGB(0, 0);
        eq(128, p >>> 24, "area premultiplied alpha");
        eq(255, Pixels.r(p), "area premultiplied r");
        eq(255, Pixels.g(p), "area premultiplied g");
        eq(255, Pixels.b(p), "area premultiplied b");

        BufferedImage rgba = image(9, 7, (x, y) -> {
            Random random = new Random(x * 31L + y * 17L);
            int a = random.nextInt(256);
            return (a << 24) | (random.nextInt(256) << 16)
                    | (random.nextInt(256) << 8) | random.nextInt(256);
        });
        BufferedImage resized = Pix.resize(rgba, 17, 13, Pix.Interpolation.BICUBIC);
        eq(17, resized.getWidth(), "rgba bicubic width");
        eq(13, resized.getHeight(), "rgba bicubic height");
        BufferedImage rotated = Pix.rotate(rgba, 33, true, 0);
        check(rotated.getWidth() > 0, "rgba rotate");

        BufferedImage semi = solid(4, 4, (100 << 24) | 0x00FF00);
        eq(0, Pix.translate(semi, 1, 1).getRGB(0, 0) >>> 24, "alpha translate border");
        eq(0, Pix.rotate(semi, 30, true).getRGB(0, 0) >>> 24, "alpha rotate border");
        eq(0, Pix.affine(semi, new double[]{1, 0, 1, 0, 1, 1})
                .getRGB(0, 0) >>> 24, "alpha affine border");
        double[] quad = {0, 0, 3, 0, 3, 3, 0, 3};
        BufferedImage persp = Pix.perspective(semi, quad,
                new double[]{2, 2, 5, 2, 5, 5, 2, 5}, 10, 10);
        eq(0, persp.getRGB(0, 0) >>> 24, "alpha perspective border");

        BufferedImage opaque = solid(4, 4, gray(40));
        eq(255, Pix.translate(opaque, 1, 1).getRGB(0, 0) >>> 24,
                "opaque translate border");
    }

    private static void testAffine() {
        BufferedImage img = image(30, 20, (x, y) -> gray((x * 7 + y * 3) & 0xFF));
        assertSame(img, Pix.affine(img, new double[]{1, 0, 0, 0, 1, 0}), "affine identity");
        BufferedImage moved = Pix.affine(img, new double[]{1, 0, 2, 0, 1, 3});
        eqColor(img.getRGB(5, 5), moved.getRGB(7, 8), "affine translate");
        boolean threw = false;
        try {
            Pix.affine(img, new double[]{1, 2, 0, 2, 4, 0});
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "singular affine rejected");

        Random rnd = new Random(12);
        for (int iter = 0; iter < 20; iter++) {
            int w = 1 + rnd.nextInt(30), h = 1 + rnd.nextInt(30);
            BufferedImage random = image(w, h, (x, y) -> gray((x * 9 + y * 5) & 0xFF));
            assertSame(random, Pix.affine(random, new double[]{1, 0, 0, 0, 1, 0}),
                    "random affine identity");
        }
    }

    private static void testHomography() {
        double[] src = {0, 0, 100, 0, 100, 80, 0, 80};
        double[] dst = {10, 5, 90, 12, 95, 70, 8, 77};
        double[] h = Geometry.homography(src, dst);
        for (int i = 0; i < 4; i++) {
            double x = src[2 * i], y = src[2 * i + 1];
            double den = h[6] * x + h[7] * y + 1;
            near(dst[2 * i], (h[0] * x + h[1] * y + h[2]) / den, 1e-6, "homography u " + i);
            near(dst[2 * i + 1], (h[3] * x + h[4] * y + h[5]) / den, 1e-6, "homography v " + i);
        }
        boolean threw = false;
        try {
            Geometry.homography(new double[]{0, 0, 1, 0, 2, 0, 3, 0},
                    new double[]{0, 0, 1, 0, 2, 0, 3, 0});
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "degenerate homography rejected");
    }

    private static void testOrderQuad() {
        double[] shuffled = {100, 80, 0, 0, 100, 0, 0, 80};
        double[] q = Geometry.orderQuad(shuffled);
        near(0, q[0], 1e-9, "ordered TL x");
        near(0, q[1], 1e-9, "ordered TL y");
        near(100, q[2], 1e-9, "ordered TR x");
        near(0, q[3], 1e-9, "ordered TR y");
        near(100, q[4], 1e-9, "ordered BR x");
        near(80, q[5], 1e-9, "ordered BR y");
        near(0, q[6], 1e-9, "ordered BL x");
        near(80, q[7], 1e-9, "ordered BL y");
    }

    private static void testPerspective() {
        BufferedImage img = image(21, 15, (x, y) -> 0xFF000000 | ((x * 10) << 16) | ((y * 12) << 8) | 40);
        double[] quad = {0, 0, 20, 0, 20, 14, 0, 14};
        BufferedImage id = Pix.perspective(img, quad, quad);
        assertSame(img, id, "perspective identity");

        double[] dstHalf = {0, 0, 10, 0, 10, 7, 0, 7};
        BufferedImage half = Pix.perspective(img, quad, dstHalf);
        eq(11, half.getWidth(), "perspective width");
        eq(8, half.getHeight(), "perspective height");
        eqColor(img.getRGB(0, 0), half.getRGB(0, 0), "perspective origin");
        eqColor(img.getRGB(20, 14), half.getRGB(10, 7), "perspective far corner");

        BufferedImage small = Pix.perspective(img, new double[]{0, 0, 10, 0, 10, 7, 0, 7},
                new double[]{0, 0, 9, 0, 9, 6, 0, 6}, 10, 7);
        eq(10, small.getWidth(), "explicit output size");

        Random rnd = new Random(21);
        for (int iter = 0; iter < 20; iter++) {
            int w = 2 + rnd.nextInt(30), h = 2 + rnd.nextInt(30);
            BufferedImage random = image(w, h, (x, y) -> gray((x * 11 + y * 3) & 0xFF));
            double[] q = {0, 0, w - 1, 0, w - 1, h - 1, 0, h - 1};
            assertSame(random, Pix.perspective(random, q, q), "random perspective identity");
            assertSame(random, Pix.fourPointWarp(random, q), "random four point identity");
        }

        // 任意四边形：四角必须精确映射到源图对应角
        double[] srcQ = {0, 0, 19, 0, 19, 14, 0, 14};
        double[] dstQ = {5, 3, 25, 7, 22, 30, 2, 26};
        BufferedImage mapped = Pix.perspective(img, srcQ, dstQ);
        double minX = 2, minY = 3;
        for (int i = 0; i < 4; i++) {
            int ox = (int) Math.round(dstQ[2 * i] - minX);
            int oy = (int) Math.round(dstQ[2 * i + 1] - minY);
            eqColor(img.getRGB((int) srcQ[2 * i], (int) srcQ[2 * i + 1]),
                    mapped.getRGB(ox, oy), "perspective corner " + i);
        }
    }

    private static void testFourPointWarp() {
        int w = 400, h = 300;
        double[] quad = {100, 50, 300, 70, 280, 250, 80, 230};
        BufferedImage img = solid(w, h, gray(0));
        fillQuad(img, quad, gray(255));
        BufferedImage warped = Pix.fourPointWarp(img, quad);
        check(warped.getWidth() > 150 && warped.getWidth() < 260, "warp width " + warped.getWidth());
        check(warped.getHeight() > 140 && warped.getHeight() < 240, "warp height " + warped.getHeight());
        eqColor(0xFFFFFF, warped.getRGB(warped.getWidth() / 2, warped.getHeight() / 2), "warp center");
        double whiteRatio = whiteCount(warped) / (double) (warped.getWidth() * warped.getHeight());
        check(whiteRatio > 0.9, "warp mostly foreground: " + whiteRatio);

        double[] shuffled = {300, 70, 80, 230, 100, 50, 280, 250};
        BufferedImage warped2 = Pix.fourPointWarp(img, shuffled);
        assertSame(warped, warped2, "warp order independent");
    }

    /** 用像素中心判定填充四边形（便于四角变换测试）。 */
    private static void fillQuad(BufferedImage img, double[] q, int argb) {
        double[] pts = Geometry.orderQuad(q);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (inside(x + 0.5, y + 0.5, pts)) {
                    img.setRGB(x, y, argb);
                }
            }
        }
    }

    private static boolean inside(double x, double y, double[] q) {
        boolean c = false;
        for (int i = 0, j = 3; i < 4; j = i++) {
            double xi = q[2 * i], yi = q[2 * i + 1];
            double xj = q[2 * j], yj = q[2 * j + 1];
            if (((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi) + xi)) {
                c = !c;
            }
        }
        return c;
    }

    private static void testArithmetic() {
        BufferedImage a = solid(4, 4, gray(200));
        BufferedImage b = solid(4, 4, gray(100));
        eq(255, Pix.add(a, b).getRGB(0, 0) & 0xFF, "add saturate");
        eq(100, Pix.subtract(a, b).getRGB(0, 0) & 0xFF, "subtract");
        eq(0, Pix.subtract(b, a).getRGB(0, 0) & 0xFF, "subtract clamp");
        eq(100, Pix.absDiff(a, b).getRGB(0, 0) & 0xFF, "abs diff");
        eq(78, Pix.multiply(a, b).getRGB(0, 0) & 0xFF, "multiply");
        eq(255, Pix.divide(a, solid(4, 4, gray(0))).getRGB(0, 0) & 0xFF, "divide zero");
        eq(150, Pix.blend(a, b, 0.5).getRGB(0, 0) & 0xFF, "blend");
        eq(200, Pix.addScalar(b, 100).getRGB(0, 0) & 0xFF, "add scalar");
        eq(255, Pix.addScalar(a, 100).getRGB(0, 0) & 0xFF, "add scalar clamp");
    }

    private static void testComposite() {
        BufferedImage blue = solid(2, 1, 0xFF0000FF);
        BufferedImage red = solid(2, 1, 0xFFFF0000);
        BufferedImage opaque = Pix.composite(blue, red);
        eqColor(0xFFFF0000, opaque.getRGB(0, 0), "composite opaque");
        eq(255, opaque.getRGB(0, 0) >>> 24, "composite opaque alpha");

        BufferedImage semi = solid(2, 1, 0x80FF0000);
        int p = Pix.composite(blue, semi).getRGB(0, 0);
        eq(255, p >>> 24, "composite semi alpha");
        check(Math.abs(Pixels.r(p) - 128) <= 1, "composite semi r: " + Pixels.r(p));
        check(Math.abs(Pixels.b(p) - 127) <= 1, "composite semi b: " + Pixels.b(p));

        BufferedImage clear = solid(2, 1, 0x00FF0000);
        eqColor(0xFF0000FF, Pix.composite(blue, clear).getRGB(0, 0),
                "composite fully transparent");

        eqColor(0xFF0000FF, Pix.composite(blue, red, 0).getRGB(0, 0),
                "composite opacity 0");
        eqColor(0xFFFF0000, Pix.composite(blue, red, 1).getRGB(0, 0),
                "composite opacity 1");

        BufferedImage alphaBase = solid(2, 1, 0x00000000);
        int q = Pix.composite(alphaBase, semi).getRGB(0, 0);
        eq(128, q >>> 24, "composite onto transparent alpha");
        eq(255, Pixels.r(q), "composite onto transparent r");

        boolean threw = false;
        try {
            Pix.composite(blue, red, Double.NaN);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "composite NaN opacity rejected");
        threw = false;
        try {
            Pix.composite(solid(2, 1, 0), solid(3, 1, 0));
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "composite size mismatch rejected");
    }

    private static void testBitwise() {
        BufferedImage a = solid(2, 2, 0xFFF0F0F0);
        BufferedImage b = solid(2, 2, 0xFF0FF0FF);
        eq(0x0000F0F0, Pix.bitwiseAnd(a, b).getRGB(0, 0) & 0x00FFFFFF, "bit and");
        eq(0x00FFF0FF, Pix.bitwiseOr(a, b).getRGB(0, 0) & 0x00FFFFFF, "bit or");
        eq(0x00FF000F, Pix.bitwiseXor(a, b).getRGB(0, 0) & 0x00FFFFFF, "bit xor");
        eq(0x000F0F0F, Pix.bitwiseNot(a).getRGB(0, 0) & 0x00FFFFFF, "bit not");
        eq(0x00FFFFFF, Pix.shiftLeft(a, 1).getRGB(0, 0) & 0x00FFFFFF, "shift left");
        eq(0x00787878, Pix.shiftRight(a, 1).getRGB(0, 0) & 0x00FFFFFF, "shift right");
    }

    private static void testChannelsUnsharp() {
        BufferedImage img = image(13, 9, (x, y) -> 0xFF000000
                | ((x * 17) & 0xFF) << 16 | ((y * 29) & 0xFF) << 8 | ((x + y * 3) & 0xFF));
        BufferedImage[] ch = Pix.splitChannels(img);
        BufferedImage merged = Pix.mergeChannels(ch[0], ch[1], ch[2]);
        assertSame(img, merged, "split/merge roundtrip");

        int[] histR = Pix.histogram(img, 0);
        int sum = 0;
        for (int v : histR) {
            sum += v;
        }
        eq(13 * 9, sum, "channel histogram total");
        int expected = 0;
        for (int y = 0; y < 9; y++) {
            for (int x = 0; x < 13; x++) {
                if ((img.getRGB(x, y) >> 16 & 0xFF) == 17) {
                    expected++;
                }
            }
        }
        eq(expected, histR[17], "red histogram bin");

        BufferedImage constant = solid(9, 9, gray(100));
        assertSame(constant, Pix.unsharpMask(constant, 1.0, 1.0), "unsharp constant");

        BufferedImage step = image(31, 15, (x, y) -> x < 15 ? gray(80) : gray(160));
        BufferedImage sharp = Pix.unsharpMask(step, 1.2, 1.5);
        check((sharp.getRGB(14, 7) & 0xFF) < 80, "unsharp undershoot");
        check((sharp.getRGB(15, 7) & 0xFF) > 160, "unsharp overshoot");
    }

    private static void testPortedPointOps() {
        BufferedImage img = image(3, 1, (x, y) -> switch (x) {
            case 0 -> 0x80FF0000;
            case 1 -> 0x640078FF;
            default -> 0xFF808080;
        });
        check(Pix.alpha(null, 100) == null && Pix.adjustChannels(null, 1, 2, 3) == null
                && Pix.adjustHsv(null, 1, 2, 3) == null, "null point ops");

        BufferedImage a = Pix.alpha(img, 100);
        eq(100, a.getRGB(0, 0) >>> 24, "alpha set");
        eq(0xFF0000, a.getRGB(0, 0) & 0x00FFFFFF, "alpha keeps rgb");
        eq(0, Pix.alpha(img, -5).getRGB(0, 0) >>> 24, "alpha clamp low");
        eq(255, Pix.alpha(img, 300).getRGB(0, 0) >>> 24, "alpha clamp high");

        BufferedImage shifted = Pix.adjustChannels(img, 50, -100, 100);
        int p0 = shifted.getRGB(0, 0);
        eq(0xFF, Pixels.r(p0), "channel r clamp");
        eq(0, Pixels.g(p0), "channel g clamp");
        eq(100, Pixels.b(p0), "channel b add");
        eq(0x80, p0 >>> 24, "channel keeps alpha");
        int p1 = shifted.getRGB(1, 0);
        eq(0x64, p1 >>> 24, "channel keeps alpha 2");
        eq(50, Pixels.r(p1), "channel r add");
        eq(20, Pixels.g(p1), "channel g subtract");
        eq(0xFF, Pixels.b(p1), "channel b clamp 2");
        eqColor(0xFFFFFF, Pix.adjustChannels(solid(1, 1, gray(100)), 1000, 1000, 1000)
                .getRGB(0, 0), "channel huge offset clamp");
        eqColor(0, Pix.adjustChannels(solid(1, 1, gray(100)), -1000, -1000, -1000)
                .getRGB(0, 0), "channel huge negative clamp");

        BufferedImage red = solid(1, 1, 0x80FF0000);
        int green = Pix.adjustHsv(red, 120, 0, 0).getRGB(0, 0);
        eq(0x80, green >>> 24, "hsv keeps alpha");
        near(0, Pixels.r(green), 1, "hsv red->green r");
        near(255, Pixels.g(green), 1, "hsv red->green g");
        near(0, Pixels.b(green), 1, "hsv red->green b");
        int back = Pix.adjustHsv(Pix.adjustHsv(red, 30, 0, 0), -30, 0, 0).getRGB(0, 0);
        check(Math.abs(Pixels.r(back) - 255) <= 2 && Pixels.g(back) <= 2
                && Pixels.b(back) <= 2, "hsv hue roundtrip: " + Integer.toHexString(back));
        int white = Pix.adjustHsv(red, 0, -100, 0).getRGB(0, 0);
        near(255, Pixels.r(white), 1, "hsv saturation -100 r");
        near(255, Pixels.g(white), 1, "hsv saturation -100 g");
        near(255, Pixels.b(white), 1, "hsv saturation -100 b");
        int grayUp = Pix.adjustHsv(solid(1, 1, gray(128)), 77, 0, 20).getRGB(0, 0);
        check(Pixels.r(grayUp) == Pixels.g(grayUp) && Pixels.g(grayUp) == Pixels.b(grayUp),
                "hsv gray stays gray");
        near(179, Pixels.r(grayUp), 1, "hsv value +20");
        expectIllegal(() -> Pix.adjustHsv(red, Double.NaN, 0, 0), "hsv NaN rejected");
        expectIllegal(() -> Pix.grayscale(red, 1, Double.POSITIVE_INFINITY, 0),
                "gray infinite weight rejected");
    }

    private static void testWeightedGrayscale() {
        BufferedImage img = image(4, 1, (x, y) -> switch (x) {
            case 0 -> 0x80FF0000;
            case 1 -> 0xFF00FF00;
            case 2 -> 0xFF0000FF;
            default -> 0xFFFFFF00;
        });
        BufferedImage w = Pix.grayscale(img, 0.299, 0.587, 0.114);
        eq(76, Pixels.r(w.getRGB(0, 0)), "weighted gray red");
        eq(150, Pixels.r(w.getRGB(1, 0)), "weighted gray green");
        eq(29, Pixels.r(w.getRGB(2, 0)), "weighted gray blue");
        eq(226, Pixels.r(w.getRGB(3, 0)), "weighted gray yellow");
        eq(0x80, w.getRGB(0, 0) >>> 24, "weighted gray keeps alpha");
        eqColor(gray(85), Pix.grayscale(solid(1, 1, 0xFFFF0000), 1.0 / 3, 1.0 / 3, 1.0 / 3)
                .getRGB(0, 0), "weighted gray equal weights");
        eqColor(0, Pix.grayscale(solid(1, 1, gray(200)), -1, 0, 0).getRGB(0, 0),
                "weighted gray negative clamp");
        eqColor(0xFFFFFF, Pix.grayscale(solid(1, 1, gray(100)), 5, 0, 0).getRGB(0, 0),
                "weighted gray high clamp");
    }

    private static void testMosaicSalt() {
        BufferedImage img = image(5, 3, (x, y) -> gray(Math.min(255, x * 10 + y * 20)));
        BufferedImage m = Pix.mosaic(img, 2);
        eqColor(gray(15), m.getRGB(0, 0), "mosaic block 0,0");
        eqColor(gray(15), m.getRGB(1, 1), "mosaic block uniform");
        eqColor(gray(80), m.getRGB(4, 2), "mosaic edge block");
        assertSame(img, Pix.mosaic(img, 1), "mosaic block 1 no-op");
        BufferedImage whole = Pix.mosaic(img, 100);
        int sum = 0;
        for (int y = 0; y < 3; y++) {
            for (int x = 0; x < 5; x++) {
                sum += img.getRGB(x, y) & 0xFF;
            }
        }
        eq((sum + 7) / 15, whole.getRGB(0, 0) & 0xFF, "mosaic whole image average");
        BufferedImage alpha = image(2, 1, (x, y) -> x == 0 ? 0x00000000 : 0xFFFFFFFF);
        eq(128, Pix.mosaic(alpha, 2).getRGB(0, 0) >>> 24, "mosaic average alpha");
        expectIllegal(() -> Pix.mosaic(img, 0), "mosaic zero block rejected");

        BufferedImage clean = solid(10, 10, gray(20));
        BufferedImage s1 = Pix.salt(clean, 25, 0xFFFF00FF, 42);
        BufferedImage s2 = Pix.salt(clean, 25, 0xFFFF00FF, 42);
        assertSame(s1, s2, "salt seeded deterministic");
        int changed = 0;
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 10; x++) {
                int p = s1.getRGB(x, y);
                if ((p & 0x00FFFFFF) != 0x141414) {
                    eqColor(0xFF00FF, p, "salt color");
                    changed++;
                }
            }
        }
        check(changed > 0 && changed <= 25, "salt changed count: " + changed);
        eqColor(0x141414, clean.getRGB(0, 0), "salt does not modify input");
        assertSame(clean, Pix.salt(clean, 0, 0xFFFFFFFF), "salt zero count");
        BufferedImage trans = Pix.salt(clean, 1000, 0x80FF0000, 7);
        eq(0x80, trans.getRGB(5, 5) >>> 24, "salt alpha color");
        check(Pix.salt(clean, 30, 0xFF00FF00) != null, "salt unseeded runs");
        expectIllegal(() -> Pix.salt(clean, -1, 0xFFFFFFFF), "salt negative count rejected");
    }

    private static void testColorDiffHistogram() {
        BufferedImage img = image(4, 1, (x, y) -> x == 0 ? 0xFF000000 : gray(x * 10));
        int[] hist = Pix.colorDiffHistogram(img);
        int total = 0;
        for (int v : hist) {
            total += v;
        }
        eq(3, total, "color diff pair count 1D");
        eq(3, hist[10], "color diff bin 10");

        BufferedImage grid = image(4, 3, (x, y) -> gray((x * 31 + y * 47) % 200));
        int[] gh = Pix.colorDiffHistogram(grid);
        int pairs = 0;
        for (int v : gh) {
            pairs += v;
        }
        eq((4 - 1) * 3 + 4 * (3 - 1) + 2 * (4 - 1) * (3 - 1), pairs,
                "color diff unique 8-neighbor pairs");
        int[] flat = Pix.colorDiffHistogram(solid(4, 4, 0xFF112233));
        int flatSum = 0;
        for (int v : flat) {
            flatSum += v;
        }
        eq(42, flatSum, "color diff flat pair count");
        eq(42, flat[0], "color diff flat all zero");
        check(Pix.colorDiffHistogram(null) == null, "color diff null");
    }

    private static void expectIllegal(Runnable r, String msg) {
        boolean threw = false;
        try {
            r.run();
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, msg);
    }

    private static void testSegment() {
        BufferedImage img = solid(10, 10, gray(220));
        for (int y = 3; y < 7; y++) {
            for (int x = 3; x < 7; x++) {
                img.setRGB(x, y, gray(10));
            }
        }
        BufferedImage filled = Pix.floodFill(img, 0, 0, 0xFFFF0000, 0);
        int red = 0;
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 10; x++) {
                if ((filled.getRGB(x, y) & 0x00FFFFFF) == 0xFF0000) {
                    red++;
                }
            }
        }
        eq(84, red, "flood fill background");
        eqColor(gray(10), filled.getRGB(4, 4), "flood fill keeps obstacle");

        BufferedImage grow = Pix.regionGrow(img, 0, 0, 10);
        eq(84, whiteCount(grow), "region grow keeps connected region");
        eqColor(gray(220), grow.getRGB(0, 0), "region grow region");
        eqColor(0x000000, grow.getRGB(5, 5), "region grow outside");
    }

    private static void testComponents() {
        BufferedImage img = solid(30, 30, gray(255));
        fillRect(img, 2, 2, 5, 5, gray(0));
        fillRect(img, 20, 20, 5, 5, gray(0));
        img.setRGB(0, 29, gray(0));
        eq(3, Pix.countComponents(img), "components min1");
        eq(2, Pix.countComponents(img, 128, 2), "components min2");
        eq(0, Pix.countComponents(img, 128, 30), "components min30");

        BufferedImage colored = Pix.labelComponents(img);
        int coloredPixels = 0;
        for (int y = 0; y < 30; y++) {
            for (int x = 0; x < 30; x++) {
                if ((colored.getRGB(x, y) & 0x00FFFFFF) != 0) {
                    coloredPixels++;
                }
            }
        }
        eq(51, coloredPixels, "labeled foreground pixels");
        check(colored.getRGB(4, 4) != colored.getRGB(22, 22), "components distinct colors");
        eqColor(0x000000, colored.getRGB(10, 10), "components background black");

        BufferedImage diagonal = solid(10, 10, gray(255));
        diagonal.setRGB(3, 3, gray(0));
        diagonal.setRGB(4, 4, gray(0));
        eq(1, Pix.countComponents(diagonal), "8-connected diagonal");
        eq(1, Pix.countComponents(solid(4, 4, gray(0)), 128, 1), "all foreground one component");
        eq(0, Pix.countComponents(solid(4, 4, gray(255)), 128, 1), "all background zero components");

        Random rnd = new Random(31);
        for (int iter = 0; iter < 40; iter++) {
            int w = 1 + rnd.nextInt(20), h = 1 + rnd.nextInt(20);
            BufferedImage binary = image(w, h, (x, y) -> rnd.nextBoolean() ? gray(0) : gray(255));
            int threshold = 128;
            int minSize = 1 + rnd.nextInt(6);
            int expected = naiveComponentCount(binary, threshold, minSize);
            eq(expected, Pix.countComponents(binary, threshold, minSize),
                    "component differential " + w + "x" + h + " min=" + minSize);
        }
    }

    private static void testComponentRects() {
        BufferedImage img = solid(240, 160, gray(255));
        fillRect(img, 10, 10, 40, 20, gray(0));
        fillRotatedRect(img, 170, 80, 60, 24, 30, gray(0));

        List<Pix.Component> list = Pix.components(img, 128, 10);
        eq(2, list.size(), "component boxes count");
        Pix.Component axis = list.get(0);
        eq(10, axis.x(), "axis x");
        eq(10, axis.y(), "axis y");
        eq(40, axis.width(), "axis width");
        eq(20, axis.height(), "axis height");
        eq(800, axis.area(), "axis area");
        near(40, Math.max(axis.minRect().width(), axis.minRect().height()), 2, "axis rect long");
        near(20, Math.min(axis.minRect().width(), axis.minRect().height()), 2, "axis rect short");
        near(0, angleMod90(axis.minRect().angleDegrees()), 2, "axis rect angle");

        Pix.Component rot = list.get(1);
        check(rot.area() > 1300 && rot.area() < 1500, "rotated area: " + rot.area());
        near(60, Math.max(rot.minRect().width(), rot.minRect().height()), 3,
                "rotated rect long");
        near(24, Math.min(rot.minRect().width(), rot.minRect().height()), 3,
                "rotated rect short");
        near(30, angleMod90(rot.minRect().angleDegrees()), 3, "rotated rect angle");

        BufferedImage dot = solid(10, 10, gray(255));
        dot.setRGB(2, 2, gray(0));
        eq(1, Pix.components(dot, 128, 1).size(), "dot component");
        eq(0, Pix.components(dot, 128, 2).size(), "dot filtered");
        eq(0, Pix.components(solid(10, 10, gray(255)), 128, 1).size(), "no components");

        BufferedImage diagonal = solid(20, 20, gray(255));
        for (int i = 2; i <= 17; i++) {
            diagonal.setRGB(i, i, gray(0));
        }
        List<Pix.Component> diagonalComponents = Pix.components(diagonal, 128, 1);
        eq(1, diagonalComponents.size(), "diagonal component");
        Pix.Rect dr = diagonalComponents.get(0).minRect();
        near(1, Math.min(dr.width(), dr.height()), 0.6, "diagonal rect thickness");
        near(45, angleMod90(dr.angleDegrees()), 3, "diagonal rect angle");
        check(Math.max(dr.width(), dr.height()) > 18, "diagonal rect length");
    }

    private static double angleMod90(double angle) {
        return ((angle % 90) + 90) % 90;
    }

    private static void fillRotatedRect(BufferedImage img, double cx, double cy,
                                        double w, double h, double degrees, int argb) {
        double rad = Math.toRadians(degrees);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                double dx = x - cx, dy = y - cy;
                double u = dx * cos + dy * sin;
                double v = -dx * sin + dy * cos;
                if (Math.abs(u) <= w / 2 && Math.abs(v) <= h / 2) {
                    img.setRGB(x, y, argb);
                }
            }
        }
    }

    private static void testRegions() {
        BufferedImage img = solid(100, 80, gray(255));
        fillRect(img, 10, 10, 40, 30, gray(0));
        fillRect(img, 20, 20, 20, 10, gray(255));
        List<Pix.Region> regions = Pix.regions(img, 128, 1);
        eq(1, regions.size(), "ring region count");
        Pix.Region ring = regions.get(0);
        near(1200, ring.area(), 1e-6, "ring outer area");
        near(1000, ring.netArea(), 1e-6, "ring net area");
        eq(1, ring.holes().size(), "ring hole count");
        near(200, ring.holes().get(0).area(), 1e-6, "ring hole area");
        eq(4, ring.hull().size(), "ring hull corners");
        near(40, ring.minRect().width(), 1e-6, "ring rect width");
        near(30, ring.minRect().height(), 1e-6, "ring rect height");
        check(ring.outline().size() > 4, "ring outline detail");

        BufferedImage island = Pix.copy(img);
        fillRect(island, 28, 23, 5, 4, gray(0));
        List<Pix.Region> withIsland = Pix.regions(island, 128, 1);
        eq(2, withIsland.size(), "island region count");
        eq(1, Pix.regions(island, 128, 100).size(), "min size filters island");
        eq(0, Pix.regions(island, 128, 2000).size(), "min size filters all");

        eq(0, Pix.regions(solid(10, 10, gray(255)), 128, 1).size(), "no regions");

        Pix.Region single = Pix.regions(solid(1, 1, gray(0)), 128, 1).get(0);
        near(1, single.area(), 1e-9, "single pixel region area");
        near(1, single.minRect().width(), 1e-9, "single pixel rect width");

        Pix.Region full = Pix.regions(solid(5, 4, gray(0)), 128, 1).get(0);
        near(20, full.area(), 1e-9, "full image region area");
        near(5, full.minRect().width(), 1e-9, "full image rect width");
        near(4, full.minRect().height(), 1e-9, "full image rect height");
    }

    private static void testConvexHull() {
        List<Pix.Point> points = List.of(
                new Pix.Point(0, 0), new Pix.Point(10, 0), new Pix.Point(10, 10),
                new Pix.Point(0, 10), new Pix.Point(5, 5), new Pix.Point(3, 7),
                new Pix.Point(10, 5), new Pix.Point(0, 5));
        List<Pix.Point> hull = Pix.convexHull(points);
        eq(4, hull.size(), "convex hull square size");
        check(hasPoint(hull, 0, 0) && hasPoint(hull, 10, 0)
                && hasPoint(hull, 10, 10) && hasPoint(hull, 0, 10), "convex hull corners");

        List<Pix.Point> collinear = List.of(new Pix.Point(0, 0), new Pix.Point(5, 0),
                new Pix.Point(10, 0), new Pix.Point(5, 0));
        eq(2, Pix.convexHull(collinear).size(), "collinear hull endpoints");

        Random rnd = new Random(17);
        List<Pix.Point> random = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            random.add(new Pix.Point(rnd.nextDouble() * 100, rnd.nextDouble() * 100));
        }
        List<Pix.Point> rh = Pix.convexHull(random);
        check(rh.size() >= 3, "random hull size");
        for (Pix.Point p : random) {
            check(inConvexPolygon(p, rh), "point inside hull");
        }
    }

    private static boolean hasPoint(List<Pix.Point> points, double x, double y) {
        for (Pix.Point p : points) {
            if (Math.abs(p.x() - x) < 1e-9 && Math.abs(p.y() - y) < 1e-9) {
                return true;
            }
        }
        return false;
    }

    private static boolean inConvexPolygon(Pix.Point p, List<Pix.Point> hull) {
        int sign = 0;
        for (int i = 0; i < hull.size(); i++) {
            Pix.Point a = hull.get(i), b = hull.get((i + 1) % hull.size());
            double c = cross(a, b, p);
            if (Math.abs(c) < 1e-9) {
                continue;
            }
            int s = c > 0 ? 1 : -1;
            if (sign == 0) {
                sign = s;
            } else if (s != sign) {
                return false;
            }
        }
        return true;
    }

    private static void testTriangulation() {
        List<Pix.Point> square = List.of(new Pix.Point(0, 0), new Pix.Point(10, 0),
                new Pix.Point(10, 10), new Pix.Point(0, 10));
        List<Pix.Triangle> st = Pix.triangulate(square);
        eq(2, st.size(), "square triangle count");
        near(100, triangleArea(st), 1e-6, "square triangle area");

        List<Pix.Point> lshape = List.of(new Pix.Point(0, 0), new Pix.Point(10, 0),
                new Pix.Point(10, 4), new Pix.Point(4, 4), new Pix.Point(4, 10),
                new Pix.Point(0, 10));
        List<Pix.Triangle> lt = Pix.triangulate(lshape);
        eq(4, lt.size(), "L triangle count");
        near(64, triangleArea(lt), 1e-6, "L triangle area");

        BufferedImage img = solid(100, 80, gray(255));
        fillRect(img, 10, 10, 40, 30, gray(0));
        fillRect(img, 20, 20, 20, 10, gray(255));
        Pix.Region ring = Pix.regions(img, 128, 1).get(0);
        List<Pix.Triangle> rt = Pix.triangulate(ring);
        check(rt.size() > 0, "ring triangulation non-empty");
        near(1000, triangleArea(rt), 2, "ring triangulated area");
        Pix.Point holeCenter = new Pix.Point(30, 25);
        for (Pix.Triangle t : rt) {
            Pix.Point c = new Pix.Point((t.a().x() + t.b().x() + t.c().x()) / 3,
                    (t.a().y() + t.b().y() + t.c().y()) / 3);
            check(!containsPoint(ring.holes().get(0).points(), c), "no triangle inside hole");
        }
        eq(0, Pix.triangulate(List.of()).size(), "empty triangulation");
        eq(0, Pix.triangulate((List<Pix.Point>) null).size(), "null triangulation");

        BufferedImage twoHoles = solid(120, 80, gray(255));
        fillRect(twoHoles, 10, 10, 60, 40, gray(0));
        fillRect(twoHoles, 20, 20, 10, 10, gray(255));
        fillRect(twoHoles, 45, 20, 10, 10, gray(255));
        Pix.Region multi = Pix.regions(twoHoles, 128, 1).get(0);
        eq(2, multi.holes().size(), "two hole count");
        near(2400, multi.area(), 1e-6, "two holes outer area");
        near(2200, multi.netArea(), 1e-6, "two holes net area");
        List<Pix.Triangle> mt = Pix.triangulate(multi);
        near(2200, triangleArea(mt), 3, "two holes triangulated area");
    }

    private static double triangleArea(List<Pix.Triangle> triangles) {
        double sum = 0;
        for (Pix.Triangle t : triangles) {
            sum += Math.abs(cross(t.a(), t.b(), t.c())) / 2;
        }
        return sum;
    }

    private static void testDelaunay() {
        List<Pix.Point> square = List.of(new Pix.Point(0, 0), new Pix.Point(100, 0),
                new Pix.Point(100, 100), new Pix.Point(0, 100));
        List<Pix.Triangle> dt = Pix.delaunay(square);
        eq(2, dt.size(), "square delaunay count");
        near(10000, triangleArea(dt), 1e-6, "square delaunay area");

        Random rnd = new Random(23);
        List<Pix.Point> points = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            points.add(new Pix.Point(rnd.nextDouble() * 200, rnd.nextDouble() * 200));
        }
        List<Pix.Triangle> triangles = Pix.delaunay(points);
        check(!triangles.isEmpty(), "delaunay non-empty");
        for (Pix.Triangle t : triangles) {
            check(Math.abs(cross(t.a(), t.b(), t.c())) > 1e-9, "delaunay non-degenerate");
        }
        List<Pix.Point> hull = Pix.convexHull(points);
        near(polygonArea(hull), triangleArea(triangles), 1e-6, "delaunay covers hull");
    }

    private static double polygonArea(List<Pix.Point> points) {
        double sum = 0;
        for (int i = 0; i < points.size(); i++) {
            Pix.Point a = points.get(i), b = points.get((i + 1) % points.size());
            sum += a.x() * b.y() - b.x() * a.y();
        }
        return Math.abs(sum) / 2;
    }

    private static double cross(Pix.Point a, Pix.Point b, Pix.Point c) {
        return (b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x());
    }

    private static boolean containsPoint(List<Pix.Point> poly, Pix.Point p) {
        boolean inside = false;
        for (int i = 0, j = poly.size() - 1; i < poly.size(); j = i++) {
            Pix.Point a = poly.get(i), b = poly.get(j);
            if (((a.y() > p.y()) != (b.y() > p.y()))
                    && (p.x() < (b.x() - a.x()) * (p.y() - a.y()) / (b.y() - a.y()) + a.x())) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static void testHog() {
        BufferedImage vertical = image(32, 32, (x, y) -> x < 16 ? gray(0) : gray(255));
        float[] hist = Features.orientationHistogram(vertical, 9);
        near(1, sum(hist), 1e-5, "orientation sum");
        check(hist[0] > 0.95, "vertical edge orientation bin0: " + hist[0]);
        eq(0, maxIndex(hist), "vertical edge max bin");

        BufferedImage horizontal = image(32, 32, (x, y) -> y < 16 ? gray(0) : gray(255));
        float[] hh = Features.orientationHistogram(horizontal, 9);
        check(hh[4] + hh[5] > 0.95, "horizontal edge bins 4/5");

        float[] hog = Features.hog(vertical, 8, 9);
        eq(324, hog.length, "hog dimension");
        double energy = 0;
        for (float v : hog) {
            check(Float.isFinite(v), "hog finite");
            energy += v * v;
        }
        check(energy > 0, "hog non-zero");
        near(0, sum(Features.orientationHistogram(solid(16, 16, gray(100)), 9)), 1e-9,
                "constant orientation histogram");
    }

    private static void testLbp() {
        BufferedImage flat = solid(10, 10, gray(100));
        float[] lbp = Features.lbp(flat);
        eq(256, lbp.length, "lbp size");
        near(1, lbp[255], 1e-6, "flat lbp all ones");
        near(1, sum(lbp), 1e-6, "lbp normalized");

        float[] lbp4 = Features.lbp(flat, 1, 4);
        eq(16, lbp4.length, "lbp4 size");
        near(1, lbp4[15], 1e-6, "lbp4 flat");
        near(1, sum(lbp4), 1e-6, "lbp4 normalized");

        boolean threw = false;
        try {
            Features.lbp(flat, 1, 17);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "lbp points bound");
    }

    private static void testLbpUniformDistance() {
        BufferedImage flat = solid(10, 10, gray(100));
        float[] uniform = Features.lbpUniform(flat);
        eq(59, uniform.length, "uniform lbp bins");
        near(1, sum(uniform), 1e-6, "uniform lbp normalized");
        float[] u4 = Features.lbpUniform(flat, 1, 4);
        eq(15, u4.length, "uniform lbp4 bins");
        near(1, sum(u4), 1e-6, "uniform lbp4 normalized");

        float[] a = {1, 0, 0};
        float[] b = {0, 1, 0};
        near(2, Features.distance(a, b, Features.Distance.L1), 1e-9, "distance l1");
        near(Math.sqrt(2), Features.distance(a, b, Features.Distance.L2), 1e-9, "distance l2");
        near(1, Features.distance(a, b, Features.Distance.COSINE), 1e-9, "distance cosine");
        near(1, Features.distance(a, b, Features.Distance.CHI_SQUARE), 1e-9, "distance chi");
        near(1, Features.distance(a, b, Features.Distance.INTERSECTION), 1e-9, "distance intersection");
        near(0, Features.distance(a, a, Features.Distance.L2), 1e-9, "distance same");

        boolean threw = false;
        try {
            Features.distance(a, new float[]{1, 2}, Features.Distance.L1);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "distance length mismatch");

        BufferedImage img = image(80, 60, (x, y) -> gray((x * 5 + y * 3) & 0xFF));
        Map<Features.FeatureType, float[]> all = Features.extractAll(img);
        float[] stat = Features.extract(img, Features.FeatureType.STATISTICAL);
        for (int i = 0; i < stat.length; i++) {
            near(stat[i], all.get(Features.FeatureType.STATISTICAL)[i], 1e-6,
                    "extractAll parallel consistency");
        }
    }

    private static void testSift() {
        BufferedImage flat = solid(96, 96, gray(128));
        check(Sift.detect(flat).isEmpty(), "sift flat detect");
        check(Sift.descriptors(flat).isEmpty(), "sift flat descriptors");

        BufferedImage scene = solid(160, 140, gray(230));
        fillRect(scene, 18, 16, 26, 26, gray(15));
        fillRect(scene, 82, 22, 34, 20, gray(40));
        fillRect(scene, 30, 72, 22, 34, gray(5));
        fillRect(scene, 86, 74, 30, 28, gray(60));
        fillRect(scene, 60, 48, 12, 12, gray(120));
        BufferedImage img = Pix.crop(scene, 4, 3, 140, 120);

        List<Sift.KeyPoint> keys = Sift.detect(img);
        check(!keys.isEmpty(), "sift keypoints");
        for (Sift.KeyPoint k : keys) {
            check(k.scale() > 0, "sift scale");
            check(k.response() >= 0, "sift response magnitude");
            check(k.angle() >= 0 && k.angle() <= 2 * Math.PI + 1e-6, "sift angle");
        }

        List<Sift.Descriptor> desc = Sift.descriptors(img);
        check(!desc.isEmpty() && desc.size() <= 1000, "sift descriptor count");
        for (Sift.Descriptor d : desc) {
            eq(128, d.vector().length, "sift vector length");
            double norm = 0;
            for (float v : d.vector()) {
                norm += v * v;
                check(v >= 0 && v <= 1, "sift vector range");
            }
            check(Math.abs(Math.sqrt(norm) - 1) < 1e-3, "sift vector norm");
        }
        near(0, Sift.distance(desc.get(0).vector(), desc.get(0).vector()), 1e-9,
                "sift self distance");

        List<Sift.Match> same = Sift.match(desc, desc, 0);
        check(!same.isEmpty(), "sift self match");

        BufferedImage shifted = Pix.crop(scene, 8, 6, 140, 120);
        List<Sift.Descriptor> shiftedDesc = Sift.descriptors(shifted);
        List<Sift.Match> matches = Sift.match(desc, shiftedDesc, 0);
        check(!matches.isEmpty(), "sift shifted match");
        int close = 0;
        for (Sift.Match m : matches) {
            if (m.distance() < 0.15) {
                close++;
            }
        }
        check(close > matches.size() / 3, "sift shifted close matches");

        BufferedImage rotated = Pix.rotate90(img);
        List<Sift.Descriptor> rotatedDesc = Sift.descriptors(rotated);
        List<Sift.Match> rotatedMatches = Sift.match(desc, rotatedDesc, 0);
        int rotatedClose = 0;
        for (Sift.Match m : rotatedMatches) {
            if (m.distance() < 0.2) {
                rotatedClose++;
            }
        }
        check(rotatedClose > rotatedMatches.size() * 3 / 4, "sift rotated close matches");
    }

    private static void testSurf() {
        check(Surf.detect(solid(96, 96, gray(128))).isEmpty(), "surf flat detect");
        check(Surf.descriptors(solid(96, 96, gray(128))).isEmpty(), "surf flat descriptors");

        BufferedImage scene = solid(160, 140, gray(225));
        fillRect(scene, 18, 16, 26, 26, gray(20));
        fillRect(scene, 82, 22, 34, 20, gray(45));
        fillRect(scene, 30, 72, 22, 34, gray(8));
        fillRect(scene, 86, 74, 30, 28, gray(65));
        fillRect(scene, 60, 48, 12, 12, gray(120));
        BufferedImage img = Pix.crop(scene, 4, 3, 140, 120);
        BufferedImage shifted = Pix.crop(scene, 8, 6, 140, 120);

        List<Surf.KeyPoint> keys = Surf.detect(img);
        check(!keys.isEmpty(), "surf keypoints");
        for (Surf.KeyPoint k : keys) {
            check(k.scale() > 0, "surf scale");
            check(k.angle() >= 0 && k.angle() <= 2 * Math.PI + 1e-6, "surf angle");
        }

        List<Surf.Descriptor> desc = Surf.descriptors(img);
        check(!desc.isEmpty() && desc.size() <= 800, "surf descriptor count");
        for (Surf.Descriptor d : desc) {
            eq(64, d.vector().length, "surf vector length");
            double norm = 0;
            for (float v : d.vector()) {
                norm += v * v;
            }
            check(Math.abs(Math.sqrt(norm) - 1) < 1e-3, "surf vector norm");
        }

        List<Surf.Match> same = Surf.match(desc, desc, 0);
        check(!same.isEmpty(), "surf self match");

        List<Surf.Descriptor> shiftedDesc = Surf.descriptors(shifted);
        List<Surf.Match> matches = Surf.match(desc, shiftedDesc, 0);
        check(!matches.isEmpty(), "surf shifted match");
        int close = 0;
        for (Surf.Match m : matches) {
            if (m.distance() < 0.2) {
                close++;
            }
        }
        check(close > matches.size() / 3, "surf shifted close matches");

        BufferedImage rotated = Pix.rotate90(img);
        List<Surf.Descriptor> rotatedDesc = Surf.descriptors(rotated);
        List<Surf.Match> rotatedMatches = Surf.match(desc, rotatedDesc, 0);
        int rotatedClose = 0;
        for (Surf.Match m : rotatedMatches) {
            if (m.distance() < 0.2) {
                rotatedClose++;
            }
        }
        check(rotatedClose > rotatedMatches.size() / 2, "surf rotated close matches");
    }

    private static void testFastOrb() {
        BufferedImage img = solid(120, 120, gray(255));
        fillRect(img, 20, 20, 20, 20, gray(0));
        fillRect(img, 70, 25, 25, 25, gray(20));
        fillRect(img, 35, 75, 30, 20, gray(10));
        fillRect(img, 80, 80, 20, 30, gray(30));

        List<Keypoints.KeyPoint> fast = Keypoints.fast(img);
        check(!fast.isEmpty(), "fast keypoints");
        for (Keypoints.KeyPoint kp : fast) {
            check(kp.angle() >= 0 && kp.angle() <= 2 * Math.PI + 1e-9, "keypoint angle");
            check(kp.response() > 0, "keypoint response");
            check(kp.x() == Math.rint(kp.x()) && kp.y() == Math.rint(kp.y()),
                    "FAST integer coordinates");
        }
        check(Keypoints.fast(solid(40, 40, gray(100))).isEmpty(), "fast flat");
        check(Keypoints.fast(img, 20, 5).size() <= 5, "fast maxFeatures bound");

        List<Keypoints.Descriptor> orb = Keypoints.orb(img, 80);
        check(!orb.isEmpty() && orb.size() <= 80, "orb count");
        for (Keypoints.Descriptor d : orb) {
            eq(4, d.bits().length, "orb bits");
        }
        eq(0, Keypoints.hamming(orb.get(0).bits(), orb.get(0).bits()), "orb hamming self");

        List<Keypoints.Descriptor> same = Keypoints.orb(img, 80);
        List<Keypoints.Match> matches = Keypoints.match(orb, same);
        check(!matches.isEmpty(), "orb match identical");
        for (Keypoints.Match m : matches) {
            eq(0, m.distance(), "orb identical distance");
        }

        BufferedImage shifted = Pix.translate(img, 3, 2);
        List<Keypoints.Descriptor> shiftedOrb = Keypoints.orb(shifted, 80);
        List<Keypoints.Match> shiftedMatches = Keypoints.match(orb, shiftedOrb, 0);
        check(!shiftedMatches.isEmpty(), "orb match shifted");

        boolean threw = false;
        try {
            Keypoints.hamming(new long[]{1}, new long[]{1, 2});
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "hamming length");
    }

    private static void testColorFeatures() {
        BufferedImage red = solid(10, 10, 0xFFFF0000);
        float[] rgb = Features.rgbHistogram(red, 8);
        eq(512, rgb.length, "rgb histogram size");
        near(1, rgb[(7 * 8 + 0) * 8 + 0], 1e-6, "red rgb bin");
        near(1, sum(rgb), 1e-6, "rgb normalized");

        float[] hsv = Features.hsvHistogram(red);
        eq(256, hsv.length, "hsv histogram size");
        near(1, hsv[(0 * 4 + 3) * 4 + 3], 1e-6, "red hsv bin");
        near(1, sum(hsv), 1e-6, "hsv normalized");

        Features.Color c = Features.color(red);
        near(255, c.meanRGB()[0], 1e-9, "color mean r");
        near(0, c.meanRGB()[1], 1e-9, "color mean g");
        near(0, c.stdRGB()[0], 1e-9, "color std r");
        near(0, c.skewnessRGB()[0], 1e-9, "color skew");
        near(0, c.kurtosisRGB()[0], 1e-9, "color kurtosis");
        near(0, c.meanHue(), 1e-9, "color hue");
        near(1, c.meanSaturation(), 1e-9, "color saturation");
        near(1, c.meanValue(), 1e-9, "color value");
        near(0, c.colorVariance(), 1e-9, "color variance");
    }

    private static void testTexture() {
        Features.Texture flat = Features.texture(solid(32, 32, gray(90)));
        near(1, flat.energy(), 1e-9, "flat glcm energy");
        near(0, flat.contrast(), 1e-9, "flat glcm contrast");
        near(1, flat.homogeneity(), 1e-9, "flat glcm homogeneity");
        near(0, flat.entropy(), 1e-9, "flat glcm entropy");
        near(0, flat.correlation(), 1e-9, "flat glcm correlation");

        Random rnd = new Random(71);
        BufferedImage noise = image(64, 64, (x, y) -> gray(rnd.nextInt(256)));
        Features.Texture t = Features.texture(noise);
        check(t.energy() < 0.2, "noise glcm energy: " + t.energy());
        check(t.entropy() > 1, "noise glcm entropy: " + t.entropy());
        check(t.contrast() > 0, "noise glcm contrast");
        check(t.homogeneity() > 0 && t.homogeneity() < 1, "noise glcm homogeneity");
        check(t.correlation() >= -1.0001 && t.correlation() <= 1.0001, "noise glcm corr");
    }

    private static void testShapeFeatures() {
        BufferedImage img = solid(100, 80, gray(255));
        fillRect(img, 10, 10, 40, 30, gray(0));
        fillRect(img, 20, 20, 20, 10, gray(255));
        Pix.Region ring = Pix.regions(img, 128, 1).get(0);
        Features.Shape s = Features.shape(ring);
        eq(10, s.x(), "shape x");
        eq(10, s.y(), "shape y");
        eq(40, s.width(), "shape width");
        eq(30, s.height(), "shape height");
        near(1000, s.area(), 1e-6, "shape area");
        near(200, s.perimeter(), 1e-6, "shape perimeter");
        near(3.1831, s.compactness(), 0.001, "shape compactness");
        near(0.31416, s.circularity(), 0.001, "shape circularity");
        near(40 / 30.0, s.aspectRatio(), 1e-6, "shape aspect");
        near(1000 / 1200.0, s.extent(), 1e-6, "shape extent");
        near(1000 / 1200.0, s.solidity(), 1e-6, "shape solidity");
        near(Math.sqrt(1 - 900 / 1600.0), s.eccentricity(), 1e-6, "shape eccentricity");

        BufferedImage rect = solid(80, 60, gray(255));
        fillRect(rect, 10, 10, 40, 20, gray(0));
        Features.Shape r = Features.shape(Pix.regions(rect, 128, 1).get(0));
        near(800, r.area(), 1e-6, "rect area");
        near(120, r.perimeter(), 1e-6, "rect perimeter");
        near(2, r.aspectRatio(), 1e-6, "rect aspect");
        near(1, r.extent(), 1e-6, "rect extent");
        near(1, r.solidity(), 1e-6, "rect solidity");
        eq(1, Features.shapes(rect, 128, 1).size(), "shapes list");
    }

    private static void testFeatureVector() {
        BufferedImage img = image(20, 15, (x, y) -> gray(100 + x * 5));
        float[] v = Features.vector(img);
        eq(1764 + 256 + 512 + 256, v.length, "feature vector length");
        for (float x : v) {
            check(Float.isFinite(x), "feature vector finite");
        }
        check(sum(v) > 0, "feature vector non-zero");
        check(Features.vector(null) == null, "feature vector null");
    }

    private static float sum(float[] values) {
        double sum = 0;
        for (float v : values) {
            sum += v;
        }
        return (float) sum;
    }

    private static int maxIndex(float[] values) {
        int best = 0;
        for (int i = 1; i < values.length; i++) {
            if (values[i] > values[best]) {
                best = i;
            }
        }
        return best;
    }

    private static void testStatGradientHist() {
        BufferedImage flat = solid(16, 16, gray(100));
        Features.Statistical s = Features.statistical(flat);
        near(100, s.mean(), 1e-9, "stat mean");
        near(0, s.std(), 1e-9, "stat std");
        near(0, s.skewness(), 1e-9, "stat skew");
        near(0, s.kurtosis(), 1e-9, "stat kurt");
        eq(100, s.min(), "stat min");
        eq(100, s.max(), "stat max");
        near(100, s.median(), 1e-9, "stat median");
        near(0, s.entropy(), 1e-9, "stat entropy");

        BufferedImage edge = image(32, 32, (x, y) -> x < 16 ? gray(0) : gray(255));
        Features.Gradient g = Features.gradient(edge);
        check(g.orientation()[0] > 0.9, "gradient vertical edge bin0");
        check(g.meanMagnitude() > 0, "gradient mean");
        check(g.coherence() > 0.9, "gradient coherence");
        Features.Gradient flatG = Features.gradient(flat);
        near(0, flatG.meanMagnitude(), 1e-9, "gradient flat mean");
        near(0, flatG.edgeDensity(), 1e-9, "gradient flat density");

        float[] hist = Features.grayHistogram(flat, 64);
        eq(64, hist.length, "gray histogram bins");
        near(1, hist[100 * 64 / 256], 1e-6, "gray histogram solid bin");
        near(1, sum(hist), 1e-6, "gray histogram normalized");
        Features.HistogramStats hs = Features.histogramStats(flat);
        near(0, hs.entropy(), 1e-9, "hist entropy");
        near(1, hs.uniformity(), 1e-9, "hist uniformity");
        near(100, hs.mean(), 1e-9, "hist mean");
    }

    private static void testFrequencyWavelet() {
        BufferedImage constant = solid(128, 128, gray(100));
        Features.Frequency fc = Features.frequency(constant);
        near(0, fc.lowRatio() + fc.midRatio() + fc.highRatio(), 1e-9, "frequency constant");
        near(0, fc.entropy(), 1e-9, "frequency constant entropy");

        BufferedImage gradient = image(128, 128, (x, y) -> gray(x * 2));
        Features.Frequency fg = Features.frequency(gradient);
        check(fg.lowRatio() > fg.highRatio(), "frequency gradient low dominant");

        BufferedImage checker = image(128, 128, (x, y) ->
                ((x + y) & 1) == 0 ? gray(0) : gray(255));
        Features.Frequency fck = Features.frequency(checker);
        check(fck.highRatio() > fck.lowRatio(), "frequency checker high dominant");
        float[] radial = Features.radialSpectrum(checker, 16);
        near(1, sum(radial), 1e-4, "radial spectrum normalized");

        Features.Wavelet wc = Features.wavelet(constant);
        near(1, wc.energy()[0] + wc.energy()[4], 1e-6, "wavelet constant LL");
        near(0, wc.energy()[1] + wc.energy()[2] + wc.energy()[3]
                + wc.energy()[5] + wc.energy()[6] + wc.energy()[7], 1e-9,
                "wavelet constant details");
        Features.Wavelet wk = Features.wavelet(checker);
        double details = wk.energy()[1] + wk.energy()[2] + wk.energy()[3]
                + wk.energy()[5] + wk.energy()[6] + wk.energy()[7];
        check(details > 0, "wavelet checker details");
        eq(24, Features.waveletVector(checker).length, "wavelet vector length");

        boolean threw = false;
        try {
            Features.wavelet(checker, 8);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "wavelet levels bound");
    }

    private static void testFeatureTypes() {
        BufferedImage img = image(64, 48, (x, y) ->
                gray((x * 3 + y * 5) & 0xFF));
        int[] expected = {9, 5, 8, 16, 6, 24, 13, 64};
        Features.FeatureType[] types = Features.FeatureType.values();
        eq(8, types.length, "feature type count");
        for (int i = 0; i < types.length; i++) {
            float[] v = Features.extract(img, types[i]);
            check(v != null, "feature null " + types[i]);
            eq(expected[i], v.length, "feature length " + types[i]);
            for (float x : v) {
                check(Float.isFinite(x), "feature finite " + types[i]);
            }
        }
        Map<Features.FeatureType, float[]> all = Features.extractAll(img);
        eq(8, all.size(), "extract all");
        for (Features.FeatureType type : types) {
            check(all.containsKey(type), "extract all contains " + type);
        }
        check(Features.extract(null, Features.FeatureType.COLOR) == null, "feature null image");
        check(Features.extract(img, null) == null, "feature null type");

        float[] shape = Features.extract(solid(8, 8, gray(255)),
                Features.FeatureType.SHAPE);
        eq(8, shape.length, "shape empty length");
        near(0, shape[0], 1e-9, "shape empty area");

        float[] p1 = Features.spatialPyramid(img, Features.FeatureType.HISTOGRAM, 1);
        eq(64, p1.length, "pyramid level1");
        float[] p2 = Features.spatialPyramid(img, Features.FeatureType.HISTOGRAM, 2);
        eq(64 * 5, p2.length, "pyramid level2");
        float[] p3 = Features.spatialPyramid(img, Features.FeatureType.HISTOGRAM, 3);
        eq(64 * 21, p3.length, "pyramid level3");
    }

    private static void testAcceleratorSpi() {
        String name = Pix.acceleratorName();
        check(name != null && !name.isEmpty(), "accelerator name");
        List<String> names = Pix.accelerators();
        check(names.contains("scalar"), "accelerator list scalar");
        if (Pix.vectorEnabled()) {
            check(names.contains("vector"), "accelerator list vector");
        }
        Pix.AcceleratorInfo info = Pix.acceleratorInfo();
        check(info.active().equals(name), "accelerator info active");
        check(info.capabilities() != null, "accelerator info capabilities");
        if (Pix.vectorEnabled()) {
            check(info.capabilities().contains("grayscale"), "vector capability");
        }
        BufferedImage img = image(20, 15, (x, y) -> gray((x + y) & 0xFF));
        BufferedImage g = Pix.grayscale(img);
        BufferedImage b = Pix.boxBlur(img, 2);
        BufferedImage r = Pix.resize(img, 30, 20);
        check(g != null && b != null && r != null, "accelerator fallback pipeline");
    }

    private static void testSimplifyMetrics() {
        BufferedImage ringImg = solid(100, 80, gray(255));
        fillRect(ringImg, 10, 10, 40, 30, gray(0));
        fillRect(ringImg, 20, 20, 20, 10, gray(255));
        Pix.Region ring = Pix.regions(ringImg, 128, 1).get(0);
        eq(4, Pix.simplifyContour(ring.outline(), 0.1).size(), "simplify rectangle");

        BufferedImage lImg = solid(120, 120, gray(255));
        fillRect(lImg, 10, 10, 80, 30, gray(0));
        fillRect(lImg, 10, 10, 30, 80, gray(0));
        Pix.Region l = Pix.regions(lImg, 128, 1).get(0);
        eq(6, Pix.simplifyContour(l.outline(), 0.1).size(), "simplify L shape");

        List<Pix.Point> line = new ArrayList<>();
        for (int i = 0; i <= 50; i++) {
            line.add(new Pix.Point(i, 10 + (i % 2) * 0.2));
        }
        List<Pix.Point> fine = Pix.simplify(line, 0.05);
        List<Pix.Point> coarse = Pix.simplify(line, 0.5);
        check(coarse.size() < fine.size(), "simplify epsilon reduces points");
        check(hasPoint(fine, 0, 10) && hasPoint(fine, 50, 10), "simplify endpoints");

        BufferedImage base = image(32, 24, (x, y) -> gray((x * 9 + y * 7) & 0xFF));
        check(Pix.psnr(base, base) == Double.POSITIVE_INFINITY, "psnr identical");
        near(1, Pix.ssim(base, base), 1e-9, "ssim identical");
        BufferedImage noisy = image(32, 24, (x, y) ->
                gray(((x * 9 + y * 7) & 0xFF) ^ (((x + y) & 1) * 10)));
        check(Pix.psnr(base, noisy) > 20, "psnr noisy");
        check(Pix.ssim(base, noisy) < 1 && Pix.ssim(base, noisy) > 0.3, "ssim noisy");

        boolean threw = false;
        try {
            Pix.psnr(base, solid(3, 3, gray(0)));
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "psnr size mismatch");
    }

    private static void testLetterbox() {
        BufferedImage img = image(200, 100, (x, y) -> gray((x * 255 / 199)));
        Pix.Letterbox lb = Pix.letterbox(img, 640, 640);
        eq(640, lb.image().getWidth(), "letterbox width");
        eq(640, lb.image().getHeight(), "letterbox height");
        near(3.2, lb.ratio(), 1e-9, "letterbox ratio");
        eq(0, lb.padX(), "letterbox pad x");
        eq(160, lb.padY(), "letterbox pad y");
        eqColor(0x727272, lb.image().getRGB(0, 0), "letterbox background");
        check((lb.image().getRGB(320, 320) & 0xFF) > 50, "letterbox content");

        BufferedImage small = image(20, 40, (x, y) -> gray(100));
        Pix.Letterbox noUp = Pix.letterbox(small, 100, 100, 0xFF000000, false);
        near(1, noUp.ratio(), 1e-9, "letterbox no upscale ratio");
        eq(40, noUp.padX(), "letterbox no upscale pad x");
        eq(30, noUp.padY(), "letterbox no upscale pad y");
        eqColor(0x000000, noUp.image().getRGB(0, 0), "letterbox black");

        BufferedImage wide = image(200, 100, (x, y) -> gray(100));
        Pix.Letterbox stride = Pix.letterbox(wide, 650, 650, 0xFF727272, true, 32);
        eq(645, stride.image().getHeight(), "letterbox stride height");
        eq(160, stride.padY(), "letterbox stride pad");
    }

    private static void testDrawStackJpeg() {
        BufferedImage canvas = solid(100, 80, gray(255));
        BufferedImage rect = Draw.rect(canvas, 10, 10, 30, 20, Color.RED, 1f);
        eqColor(0xFF0000, rect.getRGB(10, 10), "draw rect");
        eqColor(0xFFFFFF, rect.getRGB(20, 20), "draw rect interior");

        BufferedImage filled = Draw.fillRect(canvas, 10, 10, 30, 20, Color.BLUE);
        eqColor(0x0000FF, filled.getRGB(20, 20), "draw fill rect");

        BufferedImage circle = Draw.circle(canvas, 50, 40, 10, Color.GREEN, true);
        eqColor(0x00FF00, circle.getRGB(50, 40), "draw circle");

        BufferedImage lineImg = Draw.line(canvas, 0, 0, 99, 79, Color.BLACK, 2f);
        eqColor(0x000000, lineImg.getRGB(0, 0), "draw line");

        BufferedImage poly = Draw.polygon(canvas, List.of(new Pix.Point(10, 10),
                new Pix.Point(40, 10), new Pix.Point(10, 40)), Color.MAGENTA, true);
        eqColor(0xFF00FF, poly.getRGB(15, 15), "draw polygon");

        BufferedImage text = Draw.text(canvas, "PixForge", 5, 50,
                new Font("SansSerif", Font.BOLD, 24), Color.BLACK);
        check(diffPixels(canvas, text) > 0, "draw text");
        BufferedImage wrapped = Draw.textWrapped(canvas,
                "PixForge image processing library with automatic line wrapping",
                5, 20, 55, 16, new Font("SansSerif", Font.PLAIN, 12), Color.BLACK);
        check(diffPixels(canvas, wrapped) > 0, "draw wrapped text");

        BufferedImage overlay = solid(10, 10, 0xFFFF0000);
        BufferedImage combined = Draw.image(canvas, overlay, 5, 5);
        eqColor(0xFF0000, combined.getRGB(5, 5), "draw image");

        BufferedImage avg = Pix.average(solid(4, 4, gray(0)), solid(4, 4, gray(255)));
        eq(128, avg.getRGB(0, 0) & 0xFF, "average images");

        BufferedImage channels = image(64, 16, (x, y) -> 0xFF000000
                | ((100 + x % 10) << 16) | (50 << 8) | 200);
        BufferedImage eq = Pix.equalizeChannels(channels);
        eq(0, eq.getRGB(0, 0) >> 16 & 0xFF, "equalize channels red min");
        eq(255, eq.getRGB(9, 0) >> 16 & 0xFF, "equalize channels red max");
        eq(50, eq.getRGB(0, 0) >> 8 & 0xFF, "equalize channels green");
        eq(200, eq.getRGB(0, 0) & 0xFF, "equalize channels blue");

        File jpg = new File("target/selftest/quality.jpg");
        check(jpg.getParentFile().exists() || jpg.getParentFile().mkdirs(), "jpeg dir");
        Pix.writeJpeg(combined, jpg.getPath(), 80);
        eq(100, Pix.read(jpg.getPath()).getWidth(), "jpeg quality width");
    }

    private static int diffPixels(BufferedImage a, BufferedImage b) {
        int count = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void testUiPanels() {
        BufferedImage img = image(40, 30, (x, y) -> 0xFF000000
                | ((x * 6) << 16) | ((y * 8) << 8) | ((x + y) * 2));
        ImageViewer viewer = new ImageViewer();
        viewer.setImage(img);
        viewer.setSize(200, 150);
        BufferedImage shot = new BufferedImage(200, 150, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = shot.createGraphics();
        viewer.paint(g);
        g.dispose();
        check(nonBackground(shot, 26, 28, 32) > 100, "viewer paints image");
        viewer.setZoom(2);
        viewer.resetView();
        check(viewer.getImage() == img, "viewer image");
        viewer.setSelection(new java.awt.Rectangle(5, 5, 10, 10));
        check(viewer.getSelection() != null
                && viewer.getSelection().width == 10, "viewer selection");
        viewer.clearSelection();
        check(viewer.getSelection() == null, "viewer clear selection");

        PlotPanel plot = new PlotPanel(img);
        plot.setSize(320, 200);
        BufferedImage ps = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D pg = ps.createGraphics();
        plot.paint(pg);
        pg.dispose();
        check(nonWhite(ps) > 50, "plot paints histogram");
        plot.setSeries(new double[]{0.1, 0.5, 0.2, 0.8}, "Series");
        BufferedImage ps2 = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D pg2 = ps2.createGraphics();
        plot.paint(pg2);
        pg2.dispose();
        check(nonWhite(ps2) > 50, "plot paints series");
        plot.setHistogram(Pix.histogram(img), "Gray");
        g = ps.createGraphics();
        plot.setSize(320, 200);
        plot.paint(g);
        g.dispose();
    }

    private static int nonBackground(BufferedImage img, int r, int g, int b) {
        int count = 0;
        int bg = (r << 16) | (g << 8) | b;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) & 0xFFFFFF) != bg) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int nonWhite(BufferedImage img) {
        int count = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void testSkeleton() {
        BufferedImage bar = solid(40, 15, gray(255));
        fillRect(bar, 5, 5, 30, 5, gray(0));
        BufferedImage sk = Pix.skeletonize(bar);
        int count = blackCount(sk);
        check(count >= 20 && count <= 40, "skeleton bar count: " + count);
        int rows = 0;
        for (int y = 0; y < 15; y++) {
            boolean any = false;
            for (int x = 0; x < 40; x++) {
                any |= (sk.getRGB(x, y) & 0x00FFFFFF) == 0;
            }
            if (any) {
                rows++;
            }
        }
        check(rows <= 3, "skeleton bar thin: rows=" + rows);

        BufferedImage vbar = solid(15, 40, gray(255));
        fillRect(vbar, 5, 5, 5, 30, gray(0));
        BufferedImage vsk = Pix.skeletonize(vbar);
        int cols = 0;
        for (int x = 0; x < 15; x++) {
            boolean any = false;
            for (int y = 0; y < 40; y++) {
                any |= (vsk.getRGB(x, y) & 0x00FFFFFF) == 0;
            }
            if (any) {
                cols++;
            }
        }
        check(cols <= 3, "skeleton vertical thin: cols=" + cols);

        BufferedImage dot = solid(7, 7, gray(255));
        dot.setRGB(3, 3, gray(0));
        eq(1, blackCount(Pix.skeletonize(dot)), "skeleton single pixel");
        eq(0, blackCount(Pix.skeletonize(solid(10, 10, gray(255)))), "skeleton empty");
    }

    /** 独立 BFS 实现，用于和并查集版本对比。 */
    private static int naiveComponentCount(BufferedImage img, int threshold, int minSize) {
        int w = img.getWidth(), h = img.getHeight();
        boolean[] seen = new boolean[w * h];
        int count = 0;
        int[] stack = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (seen[i] || (img.getRGB(x, y) & 0xFF) > threshold) {
                    continue;
                }
                int top = 0;
                stack[top++] = i;
                seen[i] = true;
                int size = 0;
                while (top > 0) {
                    int cur = stack[--top];
                    size++;
                    int cx = cur % w, cy = cur / w;
                    for (int dy = -1; dy <= 1; dy++) {
                        int ny = cy + dy;
                        if (ny < 0 || ny >= h) continue;
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = cx + dx;
                            if (nx < 0 || nx >= w) continue;
                            int j = ny * w + nx;
                            if (!seen[j] && (img.getRGB(nx, ny) & 0xFF) <= threshold) {
                                seen[j] = true;
                                stack[top++] = j;
                            }
                        }
                    }
                }
                if (size >= minSize) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void fillRect(BufferedImage img, int x, int y, int w, int h, int argb) {
        for (int j = y; j < y + h; j++) {
            for (int i = x; i < x + w; i++) {
                img.setRGB(i, j, argb);
            }
        }
    }

    private static void testDifferentialFilters() {
        Random rnd = new Random(99);
        int w = 17, h = 13;
        BufferedImage img = image(w, h, (x, y) -> 0xFF000000
                | (rnd.nextInt(256) << 16) | (rnd.nextInt(256) << 8) | rnd.nextInt(256));

        for (int r = 1; r <= 5; r++) {
            assertSame(naiveBox(img, r), Pix.boxBlur(img, r), "box differential r=" + r);
            assertNear(naiveMean2D(img, r), Pix.boxBlur(img, r), 1, "mean 2D r=" + r);
            assertSame(naiveMedian(img, r), Pix.medianBlur(img, r), "median differential r=" + r);
            assertSame(naiveRank(img, r, true), Pix.minBlur(img, r), "min differential r=" + r);
            assertSame(naiveRank(img, r, false), Pix.maxBlur(img, r), "max differential r=" + r);
            assertSame(naiveMode(img, r), Pix.modeBlur(img, r), "mode differential r=" + r);
        }
        for (double sigma : new double[]{0.7, 1.6}) {
            assertNear(naiveGaussian(img, sigma), Pix.gaussianBlur(img, sigma), 1,
                    "gaussian differential sigma=" + sigma);
        }
        float[] identity = {0, 0, 0, 0, 1, 0, 0, 0, 0};
        assertSame(naiveConvolve(img, identity, 1, 0),
                Pix.convolve(img, identity, 3), "convolution differential");
        float[] sharp = {0, -1, 0, -1, 5, -1, 0, -1, 0};
        assertSame(naiveConvolve(img, sharp, 1, 0),
                Pix.convolve(img, sharp, 3), "sharpen differential");
    }

    /** 大图会走并行分支，用朴素实现做同样的差分校验。 */
    private static void testParallelDifferential() {
        Random rnd = new Random(555);
        int w = 320, h = 240;
        BufferedImage img = image(w, h, (x, y) -> 0xFF000000
                | (rnd.nextInt(256) << 16) | (rnd.nextInt(256) << 8) | rnd.nextInt(256));
        assertSame(naiveBox(img, 2), Pix.boxBlur(img, 2), "parallel box");
        assertNear(naiveGaussian(img, 1.5), Pix.gaussianBlur(img, 1.5), 1, "parallel gaussian");
        assertSame(naiveMedian(img, 2), Pix.medianBlur(img, 2), "parallel median");
        assertSame(naiveRank(img, 2, true), Pix.minBlur(img, 2), "parallel min");
        assertSame(naiveRank(img, 2, false), Pix.maxBlur(img, 2), "parallel max");
        assertSame(naiveMode(img, 1), Pix.modeBlur(img, 1), "parallel mode");
        float[] sharpen = {0, -1, 0, -1, 5, -1, 0, -1, 0};
        assertSame(naiveConvolve(img, sharpen, 1, 0),
                Pix.convolve(img, sharpen, 3), "parallel convolve");
        assertSame(naiveLocal(img, 9, 0.2, 0), Pix.sauvola(img, 9, 0.2), "parallel sauvola");
        assertSame(naiveLocal(img, 9, 0.2, 1), Pix.niblack(img, 9, 0.2), "parallel niblack");
        assertSame(naiveLocal(img, 9, 8, 2), Pix.adaptiveThreshold(img, 9, 8),
                "parallel adaptive mean");
        assertSame(naiveBernsen(img, 9, 0.5, 30), Pix.bernsen(img, 9, 0.5, 30),
                "parallel bernsen");
        int[] sx = {-1, 0, 1, -2, 0, 2, -1, 0, 1};
        int[] sy = {-1, -2, -1, 0, 0, 0, 1, 2, 1};
        assertSame(naiveGradient(img, sx, sy), Pix.sobel(img), "parallel sobel");
        assertSame(naiveLaplacian(img), Pix.laplacian(img), "parallel laplacian");
    }

    private static void testDifferentialThreshold() {
        Random rnd = new Random(1234);
        int w = 15, h = 11;
        BufferedImage img = image(w, h, (x, y) -> gray(rnd.nextInt(256)));
        for (int win : new int[]{1, 3, 5, 9, 15, 21}) {
            assertSame(naiveLocal(img, win, 0.2, 0), Pix.sauvola(img, win, 0.2),
                    "sauvola differential win=" + win);
            assertSame(naiveLocal(img, win, 0.2, 1), Pix.niblack(img, win, 0.2),
                    "niblack differential win=" + win);
            assertSame(naiveLocal(img, win, 8, 2), Pix.adaptiveThreshold(img, win, 8),
                    "adaptive mean differential win=" + win);
            assertSame(naiveBernsen(img, win, 0.5, 30), Pix.bernsen(img, win, 0.5, 30),
                    "bernsen differential win=" + win);
        }
        for (int win : new int[]{3, 7}) {
            assertSame(naiveAdaptiveOtsu(img, win), Pix.adaptiveOtsu(img, win),
                    "adaptive otsu differential win=" + win);
        }
        // 偶数窗口内部会归一化为 +1 的奇数窗口
        assertSame(naiveLocal(img, 5, 0.2, 0), Pix.sauvola(img, 4, 0.2), "even window sauvola");
        assertSame(naiveLocal(img, 5, 0.2, 1), Pix.niblack(img, 4, 0.2), "even window niblack");
        assertSame(naiveLocal(img, 5, 8, 2), Pix.adaptiveThreshold(img, 4, 8),
                "even window adaptive");
        assertSame(naiveBernsen(img, 5, 0.5, 30), Pix.bernsen(img, 4, 0.5, 30),
                "even window bernsen");
        assertSame(naiveAdaptiveOtsu(img, 5), Pix.adaptiveOtsu(img, 4), "even window adaptive otsu");
    }

    private static void testDifferentialEdges() {
        Random rnd = new Random(77);
        int w = 19, h = 15;
        BufferedImage img = image(w, h, (x, y) -> gray(rnd.nextInt(256)));
        int[] sx = {-1, 0, 1, -2, 0, 2, -1, 0, 1};
        int[] sy = {-1, -2, -1, 0, 0, 0, 1, 2, 1};
        int[] px = {-1, 0, 1, -1, 0, 1, -1, 0, 1};
        int[] py = {-1, -1, -1, 0, 0, 0, 1, 1, 1};
        assertSame(naiveGradient(img, sx, sy), Pix.sobel(img), "sobel differential");
        assertSame(naiveGradient(img, px, py), Pix.prewitt(img), "prewitt differential");
        assertSame(naiveLaplacian(img), Pix.laplacian(img), "laplacian differential");

        BufferedImage darkLeft = image(48, 30, (x, y) -> x < 24 ? gray(0) : gray(255));
        BufferedImage brightLeft = image(48, 30, (x, y) -> x < 24 ? gray(255) : gray(0));
        int a = whiteCount(Pix.canny(darkLeft));
        int b = whiteCount(Pix.canny(brightLeft));
        check(a > 0 && b > 0, "canny both edge directions");
        check(Math.max(a, b) <= Math.min(a, b) * 2, "canny direction symmetric: " + a + " vs " + b);
        check((Pix.sobel(brightLeft).getRGB(23, 15) & 0xFF) > 200, "sobel negative direction");
    }

    private static void testConcurrency() {
        BufferedImage img = image(160, 120, (x, y) -> 0xFF000000
                | ((x * 3) & 0xFF) << 16 | ((y * 5) & 0xFF) << 8 | ((x + y) & 0xFF));
        BufferedImage expectedBlur = Pix.boxBlur(img, 2);
        BufferedImage expectedThreshold = Pix.sauvola(img, 9, 0.2);
        double[] quad = {0, 0, 159, 0, 159, 119, 0, 119};
        BufferedImage expectedPerspective = Pix.perspective(img, quad, quad);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            futures.add(pool.submit(() -> {
                for (int k = 0; k < 3; k++) {
                    assertSame(expectedBlur, Pix.boxBlur(img, 2), "concurrent blur");
                    assertSame(expectedThreshold, Pix.sauvola(img, 9, 0.2), "concurrent threshold");
                    assertSame(expectedPerspective, Pix.perspective(img, quad, quad),
                            "concurrent perspective");
                }
            }));
        }
        try {
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw cause instanceof AssertionError ? (AssertionError) cause : new AssertionError(cause);
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdownNow();
        }
    }

    private static void testAlpha() {
        BufferedImage img = image(4, 4, (x, y) -> (128 << 24) | (200 << 16) | (100 << 8) | 50);
        eq(128, Pix.grayscale(img).getRGB(0, 0) >>> 24, "alpha grayscale");
        eq(128, Pix.invert(img).getRGB(0, 0) >>> 24, "alpha invert");
        eq(128, Pix.gaussianBlur(img, 1).getRGB(1, 1) >>> 24, "alpha blur");
        eq(128, Pix.resize(img, 8, 8).getRGB(3, 3) >>> 24, "alpha resize");
        eq(128, Pix.rotate90(img).getRGB(0, 0) >>> 24, "alpha rotate");
        eq(128, Pix.histEqualize(img).getRGB(0, 0) >>> 24, "alpha equalize");
        BufferedImage[] ch = Pix.splitChannels(img);
        eq(0xFF, ch[0].getRGB(0, 0) >>> 24, "split channels opaque");
    }

    private static void testPremultipliedAlpha() {
        int transparentRed = 0x00FF0000;
        int opaqueWhite = 0xFFFFFFFF;
        BufferedImage line = image(5, 1, (x, y) ->
                (x == 0 || x == 4) ? transparentRed : opaqueWhite);

        BufferedImage blur = Pix.boxBlur(line, 1);
        int p1 = blur.getRGB(1, 0);
        eq(255, Pixels.r(p1), "alpha blur no red tint r");
        eq(255, Pixels.g(p1), "alpha blur no red tint g");
        eq(255, Pixels.b(p1), "alpha blur no red tint b");
        int a1 = p1 >>> 24;
        check(a1 > 100 && a1 < 200, "alpha blur edge alpha: " + a1);
        eq(255, blur.getRGB(2, 0) >>> 24, "alpha blur center alpha");

        BufferedImage gauss = Pix.gaussianBlur(line, 1.0);
        int g1 = gauss.getRGB(1, 0);
        check(Pixels.r(g1) == Pixels.g(g1) && Pixels.g(g1) == Pixels.b(g1),
                "alpha gaussian no color bleed");
        check((g1 >>> 24) > 80 && (g1 >>> 24) < 255, "alpha gaussian alpha");

        BufferedImage min = Pix.minBlur(line, 1);
        eq(0, min.getRGB(1, 0) >>> 24, "alpha min filters transparency");

        BufferedImage semi = solid(9, 9, (128 << 24) | 0x336699);
        BufferedImage sharp = Pix.unsharpMask(semi, 1.0, 1.0);
        assertNear(semi, sharp, 1, "alpha unsharp constant");

        Random rnd = new Random(61);
        BufferedImage rgba = image(9, 7, (x, y) -> {
            int a = rnd.nextInt(256);
            return (a << 24) | (rnd.nextInt(256) << 16)
                    | (rnd.nextInt(256) << 8) | rnd.nextInt(256);
        });
        float[] identity = {0, 0, 0, 0, 1, 0, 0, 0, 0};
        assertNear(rgba, Pix.convolve(rgba, identity, 3), 2, "alpha convolution identity");

        for (int r = 1; r <= 2; r++) {
            assertNear(naiveAlphaBox(rgba, r), Pix.boxBlur(rgba, r), 1,
                    "alpha box differential r=" + r);
        }
        assertNear(naiveAlphaGaussian(rgba, 1.0), Pix.gaussianBlur(rgba, 1.0), 1,
                "alpha gaussian differential");
    }

    private static BufferedImage naiveAlphaBox(BufferedImage img, int radius) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int win = 2 * radius + 1;
        int count = win * win;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double sr = 0, sg = 0, sb = 0, sa = 0;
                for (int dy = -radius; dy <= radius; dy++) {
                    int row = s.clampY(y + dy) * w;
                    for (int dx = -radius; dx <= radius; dx++) {
                        int p = s.argb[row + s.clampX(x + dx)];
                        double a = p >>> 24;
                        double f = a / 255.0;
                        sr += Pixels.r(p) * f;
                        sg += Pixels.g(p) * f;
                        sb += Pixels.b(p) * f;
                        sa += a;
                    }
                }
                out[y * w + x] = unpremul(sr / count, sg / count, sb / count, sa / count);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveAlphaGaussian(BufferedImage img, double sigma) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int radius = Math.max(1, (int) Math.ceil(3 * sigma));
        float[] kernel = Filters.Gaussian.kernel(sigma, radius);
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double sr = 0, sg = 0, sb = 0, sa = 0;
                for (int ky = -radius; ky <= radius; ky++) {
                    int row = s.clampY(y + ky) * w;
                    for (int kx = -radius; kx <= radius; kx++) {
                        int p = s.argb[row + s.clampX(x + kx)];
                        double kv = kernel[ky + radius] * kernel[kx + radius];
                        double a = p >>> 24;
                        double f = a / 255.0;
                        sr += kv * Pixels.r(p) * f;
                        sg += kv * Pixels.g(p) * f;
                        sb += kv * Pixels.b(p) * f;
                        sa += kv * a;
                    }
                }
                out[y * w + x] = unpremul(sr, sg, sb, sa);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static int unpremul(double r, double g, double b, double a) {
        int alpha = Pixels.clamp(a);
        if (alpha == 0) {
            return 0;
        }
        int rr = Math.min(255, (int) Math.round(r * 255.0 / alpha));
        int gg = Math.min(255, (int) Math.round(g * 255.0 / alpha));
        int bb = Math.min(255, (int) Math.round(b * 255.0 / alpha));
        return (alpha << 24) | (rr << 16) | (gg << 8) | bb;
    }

    private static void testOnePixel() {
        BufferedImage one = solid(1, 1, gray(120));
        List<BufferedImage> results = Arrays.asList(
                Pix.grayscale(one), Pix.grayscale(one, 0.299, 0.587, 0.114),
                Pix.alpha(one, 100), Pix.adjustChannels(one, 10, 0, -10),
                Pix.adjustHsv(one, 30, 10, -10), Pix.salt(one, 5, 0xFFFF0000, 1),
                Pix.mosaic(one, 4),
                Pix.invert(one), Pix.brightness(one, 10), Pix.gamma(one, 2),
                Pix.posterize(one, 2), Pix.histEqualize(one), Pix.boxBlur(one, 2),
                Pix.gaussianBlur(one, 1),
                Pix.medianBlur(one, 2), Pix.minBlur(one, 1), Pix.maxBlur(one, 1),
                Pix.modeBlur(one, 1), Pix.sharpen(one, 1), Pix.emboss(one),
                Pix.unsharpMask(one, 1, 1),
                Pix.sobel(one), Pix.prewitt(one), Pix.laplacian(one), Pix.canny(one),
                Pix.dilate(one, 1), Pix.erode(one, 1), Pix.open(one, 1), Pix.close(one, 1),
                Pix.morphGradient(one, 1), Pix.threshold(one, 100), Pix.otsu(one),
                Pix.adaptiveThreshold(one, 3, 0), Pix.sauvola(one, 3, 0.2),
                Pix.niblack(one, 3, 0.2), Pix.bernsen(one, 3, 0.5, 10),
                Pix.adaptiveOtsu(one, 3), Pix.regionGrow(one, 0, 0, 0),
                Pix.floodFill(one, 0, 0, 0xFF00FF00, 0),
                Pix.flipHorizontal(one), Pix.flipVertical(one), Pix.rotate90(one),
                Pix.rotate180(one), Pix.rotate270(one), Pix.transpose(one),
                Pix.rotate(one, 33), Pix.deskew(one),
                Pix.resize(one, 1, 1), Pix.resize(one, 1, 1, Pix.Interpolation.AREA),
                Pix.fit(one, 10, 10), Pix.crop(one, 0, 0, 1, 1),
                Pix.translate(one, 1, 1), Pix.affine(one, new double[]{1, 0, 0, 0, 1, 0}),
                Pix.labelComponents(one)
        );
        for (BufferedImage r : results) {
            check(r != null, "one pixel result not null");
            eq(1, r.getWidth(), "one pixel width");
            eq(1, r.getHeight(), "one pixel height");
        }
    }

    private static void testInvalid() {
        check(Pix.grayscale(null) == null, "null input returns null");
        check(Pix.grayscale(null, 1, 0, 0) == null && Pix.alpha(null, 1) == null
                && Pix.adjustChannels(null, 1, 1, 1) == null
                && Pix.adjustHsv(null, 1, 1, 1) == null
                && Pix.salt(null, 1, 0) == null && Pix.mosaic(null, 2) == null
                && Pix.colorDiffHistogram(null) == null, "null input for ported ops");
        check(Pix.add((BufferedImage) null, solid(1, 1, gray(0))) == null, "null binary input");
        boolean threw = false;
        try {
            Pix.add(solid(2, 2, gray(0)), solid(3, 2, gray(0)));
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "size mismatch rejected");
        threw = false;
        try {
            Pix.crop(solid(4, 4, gray(0)), 2, 2, 3, 3);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "crop out of bounds rejected");
        threw = false;
        try {
            Pix.gamma(solid(2, 2, gray(0)), 0);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "gamma 0 rejected");
        threw = false;
        try {
            Pix.resize(solid(2, 2, gray(0)), 0, 2);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "resize 0 rejected");
        threw = false;
        try {
            Pix.rotate(solid(2, 2, gray(0)), Double.NaN);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "NaN rotation rejected");
        threw = false;
        try {
            Pix.affine(solid(2, 2, gray(0)), new double[]{1, 0, 0, 0, 1, Double.POSITIVE_INFINITY});
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "infinite affine rejected");
        threw = false;
        try {
            Pix.perspective(solid(4, 4, gray(0)), new double[]{0, 0, 1, 0, 2, 0, 3, 0},
                    new double[]{0, 0, 1, 0, 2, 0, 3, 0});
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "degenerate perspective rejected");
        threw = false;
        try {
            Pix.histogram(solid(2, 2, gray(0)), 3);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "invalid channel rejected");
        threw = false;
        try {
            Pix.contrast(solid(2, 2, gray(0)), Double.NaN);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "NaN contrast rejected");
        threw = false;
        try {
            Pix.blend(solid(2, 2, gray(0)), solid(2, 2, gray(0)), Double.NaN);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "NaN blend rejected");
        threw = false;
        try {
            Pix.posterize(solid(2, 2, gray(0)), 1);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "posterize levels rejected");
        check(Sift.detect(null).isEmpty(), "null sift");
        check(Surf.descriptors(null).isEmpty(), "null surf");
        check(Keypoints.match(null, null).isEmpty(), "null orb match");
        threw = false;
        try {
            Keypoints.orb(solid(2, 2, gray(0)), 0);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "orb maxFeatures rejected");
        threw = false;
        try {
            Surf.descriptors(solid(2, 2, gray(0)), 1024, 0);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "surf maxFeatures rejected");
        threw = false;
        try {
            Keypoints.fast(solid(4, 4, gray(0)), -1);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "fast negative threshold rejected");
        threw = false;
        try {
            Sift.detect(solid(8, 8, gray(0)), 1024, -1, 10);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "sift negative contrast rejected");
        threw = false;
        try {
            Keypoints.match(List.of(), List.of(), Double.NaN);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "orb NaN ratio rejected");
        threw = false;
        try {
            Pix.resize(solid(2, 2, gray(0)), Integer.MAX_VALUE, Integer.MAX_VALUE);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "resize overflow rejected");
        threw = false;
        try {
            Pix.pad(solid(2, 2, gray(0)), Integer.MAX_VALUE - 8, 0);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "pad overflow rejected");
        threw = false;
        try {
            Pix.crop(solid(2, 2, gray(0)), Integer.MAX_VALUE - 2, 0, 10, 10);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "crop overflow rejected");
    }

    private static void testRegressionFixes() {
        BufferedImage rgb = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        rgb.setRGB(0, 0, 0x808080);
        eq(255, Pix.grayscale(rgb).getRGB(0, 0) >>> 24, "TYPE_INT_RGB opaque");

        BufferedImage parent = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        parent.setRGB(5, 5, 0xFF123456);
        BufferedImage sub = parent.getSubimage(5, 5, 2, 2);
        eqColor(0xFF123456, Pix.copy(sub).getRGB(0, 0), "subimage copy");

        List<Pix.Point> pts = List.of(new Pix.Point(4, 224), new Pix.Point(5, 1),
                new Pix.Point(0, 0), new Pix.Point(10, 10));
        List<Pix.Triangle> tris = Pix.delaunay(pts);
        check(tris.size() >= 2, "delaunay collision not dropped: " + tris.size());
        java.util.Set<String> vertices = new java.util.HashSet<>();
        for (Pix.Triangle t : tris) {
            vertices.add(t.a().x() + "," + t.a().y());
            vertices.add(t.b().x() + "," + t.b().y());
            vertices.add(t.c().x() + "," + t.c().y());
        }
        eq(4, vertices.size(), "delaunay all vertices");

        BufferedImage mid = solid(3, 1, gray(128));
        int inv = Pix.inverseLogTransform(Pix.logTransform(mid, 2.0), 2.0)
                .getRGB(1, 0) & 0xFF;
        near(128, inv, 2, "inverse log roundtrip");
        eq(255, Pix.shiftLeft(solid(1, 1, gray(128)), 24).getRGB(0, 0) & 0xFF,
                "shiftLeft saturates");
        check(Keypoints.fast(solid(20, 20, gray(100)), 300).isEmpty(),
                "FAST impossible threshold");
        eq(64, Pix.clahe(solid(64, 64, gray(120)), 2000, 2000, 2).getWidth(),
                "CLAHE huge tiles clamped");
        boolean limited = false;
        try {
            Pix.medianBlur(solid(20, 20, gray(0)), 100);
        } catch (IllegalArgumentException e) {
            limited = true;
        }
        check(limited, "median radius limit");
        limited = false;
        try {
            Pix.bilateral(solid(20, 20, gray(0)), 100, 2, 25);
        } catch (IllegalArgumentException e) {
            limited = true;
        }
        check(limited, "bilateral radius limit");
        limited = false;
        try {
            Features.hog(solid(800, 800, gray(0)), 1, 9);
        } catch (IllegalArgumentException e) {
            limited = true;
        }
        check(limited, "HOG output limit");

        BufferedImage alphaLine = image(3, 1, (x, y) ->
                x == 0 ? 0x80FF0000 : (x == 1 ? 0x00FFFFFF : 0x00000000));
        int dp = Pix.dilate(alphaLine, 1).getRGB(0, 0);
        eq(128, dp >>> 24, "morph alpha preserved");
        eq(255, Pixels.r(dp), "morph alpha red");
        eq(0, Pixels.g(dp), "morph alpha no white bleed");

        boolean threw = false;
        try {
            Draw.textWrapped(solid(8, 8, gray(0)), "x", 0, 0, 0, 0, null, null);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "textWrapped maxWidth rejected");

        eq(4, Pix.adaptiveThreshold(solid(4, 4, gray(100)), 1_000_000, 0).getWidth(),
                "huge threshold window");
        eq(4, Pix.boxBlur(solid(4, 4, gray(100)), Integer.MAX_VALUE).getWidth(),
                "huge box radius");
        eq(4, Pix.gaussianBlur(solid(4, 4, gray(100)), 1e300).getWidth(),
                "huge gaussian sigma");
        eq(4, Pix.dilate(solid(4, 4, gray(100)), 1_000_000).getWidth(),
                "huge morph radius");

        threw = false;
        try {
            Pix.convolve(solid(2, 2, gray(0)), null, 3);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "null kernel rejected");
        threw = false;
        try {
            Pix.convolve(solid(2, 2, gray(0)), new float[]{1}, 1, 0, 0);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "zero divisor rejected");
        threw = false;
        try {
            Pix.average(null, solid(2, 2, gray(0)));
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "average null rejected");
    }

    private static void testIO() {
        try {
            BufferedImage img = image(17, 13, (x, y) -> (200 << 24) | ((x * 15) << 16) | ((y * 19) << 8) | 70);
            File dir = new File("target/selftest");
            check(dir.exists() || dir.mkdirs(), "create temp dir");
            File png = new File(dir, "roundtrip.png");
            Pix.write(img, png.getPath());
            BufferedImage read = Pix.read(png.getPath());
            eq(17, read.getWidth(), "png width");
            eq(13, read.getHeight(), "png height");
            eq(200, read.getRGB(3, 4) >>> 24, "png alpha");
            eqColor(img.getRGB(3, 4), read.getRGB(3, 4), "png pixel");

            File jpg = new File(dir, "roundtrip.jpg");
            Pix.write(img, jpg.getPath());
            eq(17, Pix.read(jpg.getPath()).getWidth(), "jpg width");

            File gif = new File(dir, "roundtrip.gif");
            Pix.write(img, gif.getPath());
            eq(17, Pix.read(gif.getPath()).getWidth(), "gif width");

            File nested = new File(dir, "nested/a/b.png");
            Pix.write(img, nested.getPath());
            check(nested.isFile(), "write creates parent directories");

            eq(17, Pix.read(png.getPath(), true, 1000).getWidth(), "read pixel limit ok");
            boolean limited = false;
            try {
                Pix.read(png.getPath(), true, 10);
            } catch (IllegalArgumentException e) {
                limited = true;
            }
            check(limited, "read pixel limit rejected");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** 随机尺寸/随机内容/随机参数，确认所有操作在极端输入下不越界、不返回空。 */
    private static void testFuzz() {
        Random rnd = new Random(20241209);
        for (int iter = 0; iter < 150; iter++) {
            int w = 1 + rnd.nextInt(48);
            int h = 1 + rnd.nextInt(48);
            BufferedImage img = image(w, h, (x, y) -> {
                int alpha = rnd.nextInt(4) == 0 ? rnd.nextInt(256) : 255;
                return (alpha << 24) | (rnd.nextInt(256) << 16)
                        | (rnd.nextInt(256) << 8) | rnd.nextInt(256);
            });
            int r = 1 + rnd.nextInt(7);
            int win = 1 + rnd.nextInt(15);
            int sx = rnd.nextInt(w), sy = rnd.nextInt(h);

            List<BufferedImage> results = new ArrayList<>(Arrays.asList(
                    Pix.grayscale(img), Pix.invert(img), Pix.gamma(img, 0.3 + rnd.nextDouble() * 2),
                    Pix.histEqualize(img), Pix.contrastStretch(img),
                    Pix.boxBlur(img, r), Pix.gaussianBlur(img, 0.3 + rnd.nextDouble() * 3),
                    Pix.medianBlur(img, r), Pix.minBlur(img, r), Pix.maxBlur(img, r),
                    Pix.modeBlur(img, Math.min(r, 3)),
                    Pix.sobel(img), Pix.prewitt(img), Pix.laplacian(img),
                    Pix.canny(img, 10, 80),
                    Pix.dilate(img, r), Pix.erode(img, r), Pix.open(img, r), Pix.close(img, r),
                    Pix.morphGradient(img, r), Pix.topHat(img, r),
                    Pix.threshold(img, rnd.nextInt(256)), Pix.otsu(img),
                    Pix.adaptiveThreshold(img, win, rnd.nextDouble() * 20),
                    Pix.sauvola(img, win, rnd.nextDouble() * 0.5),
                    Pix.niblack(img, win, rnd.nextDouble() * 0.5),
                    Pix.bernsen(img, win, rnd.nextDouble(), rnd.nextInt(80)),
                    Pix.adaptiveOtsu(img, Math.min(win, 9)),
                    Pix.regionGrow(img, sx, sy, rnd.nextInt(128)),
                    Pix.floodFill(img, sx, sy, rnd.nextInt(), rnd.nextInt(128)),
                    Pix.flipHorizontal(img), Pix.flipVertical(img), Pix.rotate90(img),
                    Pix.rotate180(img), Pix.rotate270(img), Pix.transpose(img),
                    Pix.rotate(img, rnd.nextDouble() * 360 - 180),
                    Pix.rotate(img, rnd.nextDouble() * 360 - 180, true),
                    Pix.resize(img, 1 + rnd.nextInt(40), 1 + rnd.nextInt(40)),
                    Pix.resize(img, 1 + rnd.nextInt(40), 1 + rnd.nextInt(40),
                            Pix.Interpolation.AREA),
                    Pix.fit(img, 1 + rnd.nextInt(40), 1 + rnd.nextInt(40)),
                    Pix.translate(img, rnd.nextInt(30) - 15, rnd.nextInt(30) - 15),
                    Pix.affine(img, new double[]{1, 0.2, rnd.nextInt(10),
                            0.1, 0.9, rnd.nextInt(10)}),
                    Pix.labelComponents(img, rnd.nextInt(256), rnd.nextInt(4))
            ));
            int comps = Pix.countComponents(img, rnd.nextInt(256), rnd.nextInt(4));
            check(comps >= 0, "fuzz component count negative");

            for (Pix.Region region : Pix.regions(img, rnd.nextInt(256), rnd.nextInt(4))) {
                check(region.netArea() >= -1e-6, "fuzz region net area negative");
                check(Pix.triangulate(region) != null, "fuzz triangulation null");
            }
            if (w >= 3 && h >= 3) {
                List<Pix.Point> pts = new ArrayList<>();
                int count = 3 + rnd.nextInt(8);
                for (int k = 0; k < count; k++) {
                    pts.add(new Pix.Point(rnd.nextInt(w), rnd.nextInt(h)));
                }
                check(Pix.delaunay(pts) != null, "fuzz delaunay null");
            }
            if (w >= 2 && h >= 2) {
                double[] quad = {0, 0, w - 1, 0, w - 1, h - 1, 0, h - 1};
                results.add(Pix.perspective(img, quad, quad));
                results.add(Pix.fourPointWarp(img, quad));
            }
            for (BufferedImage out : results) {
                check(out != null, "fuzz null result at " + iter);
                check(out.getWidth() > 0 && out.getHeight() > 0, "fuzz empty result at " + iter);
            }
        }
    }

    private static void testExif() throws Exception {
        int a = 0xFFFF0000, b = 0xFF00FF00, c = 0xFF0000FF;
        int d = 0xFFFFFF00, e = 0xFFFF00FF, f = 0xFF00FFFF;
        BufferedImage img = image(2, 3, (x, y) -> new int[]{a, b, c, d, e, f}[y * 2 + x]);
        checkOrient(Exif.apply(img, 2), 2, 3, new int[]{b, a, d, c, f, e});
        checkOrient(Exif.apply(img, 3), 2, 3, new int[]{f, e, d, c, b, a});
        checkOrient(Exif.apply(img, 4), 2, 3, new int[]{e, f, c, d, a, b});
        checkOrient(Exif.apply(img, 5), 3, 2, new int[]{a, c, e, b, d, f});
        checkOrient(Exif.apply(img, 6), 3, 2, new int[]{e, c, a, f, d, b});
        checkOrient(Exif.apply(img, 7), 3, 2, new int[]{f, d, b, e, c, a});
        checkOrient(Exif.apply(img, 8), 3, 2, new int[]{b, d, f, a, c, e});

        eq(6, Exif.orientation(app1Jpeg(6, true)), "exif parser little endian");
        eq(8, Exif.orientation(app1Jpeg(8, false)), "exif parser big endian");
        eq(3, Exif.orientation(app1Jpeg(3, true)), "exif parser orientation 3");
        eq(0, Exif.orientation(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9}),
                "no exif");
        byte[] normal = app1Jpeg(6, true);
        byte[] padded = new byte[normal.length + 1];
        padded[0] = normal[0];
        padded[1] = normal[1];
        padded[2] = (byte) 0xFF;
        System.arraycopy(normal, 2, padded, 3, normal.length - 2);
        eq(6, Exif.orientation(padded), "exif FF padding");

        BufferedImage src = image(20, 10, (x, y) -> gray((x * 10 + y) & 0xFF));
        File base = new File("target/selftest/exif-base.jpg");
        check(base.getParentFile().exists() || base.getParentFile().mkdirs(), "exif base dir");
        Pix.write(src, base);
        byte[] jpeg = Files.readAllBytes(base.toPath());
        byte[] app1 = app1Segment(6, true);
        byte[] withExif = new byte[jpeg.length + app1.length];
        System.arraycopy(jpeg, 0, withExif, 0, 2);
        System.arraycopy(app1, 0, withExif, 2, app1.length);
        System.arraycopy(jpeg, 2, withExif, 2 + app1.length, jpeg.length - 2);
        File file = new File("target/selftest/exif.jpg");
        check(file.getParentFile().exists() || file.getParentFile().mkdirs(), "exif temp dir");
        Files.write(file.toPath(), withExif);

        BufferedImage auto = Pix.read(file);
        eq(10, auto.getWidth(), "exif auto width");
        eq(20, auto.getHeight(), "exif auto height");
        BufferedImage raw = Pix.read(file, false);
        eq(20, raw.getWidth(), "exif raw width");
        eq(10, raw.getHeight(), "exif raw height");

        File noExt = new File("target/selftest/exif.bin");
        Files.write(noExt.toPath(), withExif);
        eq(10, Pix.read(noExt).getWidth(), "exif by content, no extension");
    }

    private static void checkOrient(BufferedImage out, int w, int h, int[] colors) {
        eq(w, out.getWidth(), "orientation width");
        eq(h, out.getHeight(), "orientation height");
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                eqColor(colors[y * w + x], out.getRGB(x, y), "orientation pixel " + x + "," + y);
            }
        }
    }

    private static byte[] app1Jpeg(int orientation, boolean little) throws Exception {
        byte[] app1 = app1Segment(orientation, little);
        byte[] out = new byte[app1.length + 4];
        out[0] = (byte) 0xFF;
        out[1] = (byte) 0xD8;
        System.arraycopy(app1, 0, out, 2, app1.length);
        out[out.length - 2] = (byte) 0xFF;
        out[out.length - 1] = (byte) 0xD9;
        return out;
    }

    private static byte[] app1Segment(int orientation, boolean little) throws Exception {
        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        if (little) {
            tiff.write('I');
            tiff.write('I');
            write16(tiff, 42, true);
            write32(tiff, 8, true);
        } else {
            tiff.write('M');
            tiff.write('M');
            write16(tiff, 42, false);
            write32(tiff, 8, false);
        }
        write16(tiff, 1, little);
        write16(tiff, 0x0112, little);
        write16(tiff, 3, little);
        write32(tiff, 1, little);
        write16(tiff, orientation, little);
        write16(tiff, 0, little);
        write32(tiff, 0, little);

        byte[] tiffBytes = tiff.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xE1);
        int len = 2 + 6 + tiffBytes.length;
        out.write((len >>> 8) & 0xFF);
        out.write(len & 0xFF);
        out.write('E');
        out.write('x');
        out.write('i');
        out.write('f');
        out.write(0);
        out.write(0);
        out.write(tiffBytes);
        return out.toByteArray();
    }

    private static void write16(ByteArrayOutputStream out, int v, boolean little) {
        if (little) {
            out.write(v & 0xFF);
            out.write((v >>> 8) & 0xFF);
        } else {
            out.write((v >>> 8) & 0xFF);
            out.write(v & 0xFF);
        }
    }

    private static void write32(ByteArrayOutputStream out, int v, boolean little) {
        if (little) {
            for (int i = 0; i < 4; i++) {
                out.write((v >>> (8 * i)) & 0xFF);
            }
        } else {
            for (int i = 3; i >= 0; i--) {
                out.write((v >>> (8 * i)) & 0xFF);
            }
        }
    }

    private static void testVector() {
        BufferedImage img = image(64, 16, (x, y) -> 0xFF000000 | (x * 4 << 16) | (y * 15 << 8) | (255 - x));
        BufferedImage g = Pix.grayscale(img);
        BufferedImage inv = Pix.invert(img);
        BufferedImage sep = Pix.sepia(img);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int p = img.getRGB(x, y);
                int expected = Pixels.gray((p >> 16) & 0xFF, (p >> 8) & 0xFF, p & 0xFF);
                eqColor(gray(expected), g.getRGB(x, y), "vector gray " + x + "," + y);
                eqColor(0xFF000000 | (~p & 0x00FFFFFF), inv.getRGB(x, y), "vector invert");
                int r = (p >> 16) & 0xFF, gg = (p >> 8) & 0xFF, b = p & 0xFF;
                int er = Math.min(255, (100 * r + 196 * gg + 48 * b) >> 8);
                int eg = Math.min(255, (89 * r + 175 * gg + 43 * b) >> 8);
                int eb = Math.min(255, (69 * r + 136 * gg + 33 * b) >> 8);
                eqColor(0xFF000000 | (er << 16) | (eg << 8) | eb,
                        sep.getRGB(x, y), "vector sepia");
            }
        }
    }

    private static void testPerformance() {
        int w = 1920, h = 1080;
        BufferedImage img = image(w, h, (x, y) -> {
            int r = (x * 255 / w);
            int g = (y * 255 / h);
            int b = ((x ^ y) & 0xFF);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        });
        // 预热（JIT + 可选的 Vector 类加载/反射路径）
        for (int i = 0; i < 8; i++) {
            Pix.grayscale(img);
            Pix.invert(img);
        }
        Pix.boxBlur(img, 1);
        Pix.gaussianBlur(img, 1);

        long t0 = System.nanoTime();
        BufferedImage g = Pix.grayscale(img);
        long grayMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        BufferedImage inv = Pix.invert(img);
        long invMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        BufferedImage box = Pix.boxBlur(img, 2);
        long boxMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        BufferedImage gau = Pix.gaussianBlur(img, 1.5);
        long gauMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        Pix.bilateral(img, 2, 2.0, 25.0);
        long bilMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        BufferedImage med = Pix.medianBlur(img, 1);
        long medMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        BufferedImage sob = Pix.sobel(img);
        long sobMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        BufferedImage bin = Pix.otsu(img);
        long otsuMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        BufferedImage small = Pix.resize(img, w / 2, h / 2);
        long resizeMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        Pix.resize(img, w / 2, h / 2, Pix.Interpolation.BICUBIC);
        long bicubicMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        Pix.resize(img, w / 2, h / 2, Pix.Interpolation.LANCZOS);
        long lanczosMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        double[] q = {0, 0, w - 1, 0, w - 1, h - 1, 0, h - 1};
        BufferedImage persp = Pix.perspective(img, q, q);
        long perspMs = (System.nanoTime() - t0) / 1_000_000;

        Features.lbp(img);
        Features.hog(img, 8, 9);
        t0 = System.nanoTime();
        Features.lbp(img);
        long lbpMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.hog(img, 8, 9);
        long hogMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.rgbHistogram(img, 8);
        long rgbMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.hsvHistogram(img);
        long hsvMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.texture(img);
        long textureMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.vector(img);
        long vectorMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.statistical(img);
        long statMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.gradient(img);
        long gradMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.frequency(img);
        long freqMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.wavelet(img);
        long waveMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Features.extractAll(img);
        long allMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Sift.descriptors(img);
        long siftMs = (System.nanoTime() - t0) / 1_000_000;
        t0 = System.nanoTime();
        Surf.descriptors(img);
        long surfMs = (System.nanoTime() - t0) / 1_000_000;

        System.out.printf("        1920x1080 ms: gray=%d invert=%d box=%d gauss=%d bilateral=%d median=%d sobel=%d otsu=%d resize=%d bicubic=%d lanczos=%d perspective=%d%n",
                grayMs, invMs, boxMs, gauMs, bilMs, medMs, sobMs, otsuMs, resizeMs,
                bicubicMs, lanczosMs, perspMs);
        System.out.printf("        features ms: lbp=%d hog=%d rgb=%d hsv=%d glcm=%d vector=%d%n",
                lbpMs, hogMs, rgbMs, hsvMs, textureMs, vectorMs);
        System.out.printf("        features2 ms: stat=%d grad=%d fft=%d wavelet=%d all=%d%n",
                statMs, gradMs, freqMs, waveMs, allMs);
        System.out.printf("        keypoints ms: sift=%d surf=%d%n", siftMs, surfMs);
        for (long ms : new long[]{grayMs, invMs, boxMs, gauMs, bilMs, medMs, sobMs, otsuMs, resizeMs,
                bicubicMs, lanczosMs, perspMs, lbpMs, hogMs, rgbMs, hsvMs, textureMs, vectorMs,
                statMs, gradMs, freqMs, waveMs, allMs, siftMs, surfMs}) {
            check(ms < 10_000, "operation too slow: " + ms + "ms");
        }
        eq(w, g.getWidth(), "perf gray size");
        eq(w / 2, small.getWidth(), "perf resize size");
        eq(w, persp.getWidth(), "perf perspective width");
    }

    // --------------------------------------------------- naive reference impls

    private static int ch(int p, int shift) {
        return (p >>> shift) & 0xFF;
    }

    private static BufferedImage naiveBox(BufferedImage img, int radius) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height, n = s.argb.length;
        int win = 2 * radius + 1;
        int[] hs = new int[n];
        int[] out = s.argb.clone();
        for (int c = 0; c < 3; c++) {
            int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int sum = 0;
                    for (int dx = -radius; dx <= radius; dx++) {
                        sum += ch(s.argb[y * w + s.clampX(x + dx)], shift);
                    }
                    hs[y * w + x] = (sum + win / 2) / win;
                }
            }
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int sum = 0;
                    for (int dy = -radius; dy <= radius; dy++) {
                        sum += hs[s.clampY(y + dy) * w + x];
                    }
                    int v = (sum + win / 2) / win;
                    int i = y * w + x;
                    out[i] = (out[i] & ~(0xFF << shift)) | (v << shift);
                }
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveMean2D(BufferedImage img, int radius) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int win = 2 * radius + 1;
        int count = win * win;
        int[] out = s.argb.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int sr = 0, sg = 0, sb = 0;
                for (int dy = -radius; dy <= radius; dy++) {
                    int row = s.clampY(y + dy) * w;
                    for (int dx = -radius; dx <= radius; dx++) {
                        int p = s.argb[row + s.clampX(x + dx)];
                        sr += Pixels.r(p);
                        sg += Pixels.g(p);
                        sb += Pixels.b(p);
                    }
                }
                int i = y * w + x;
                out[i] = (s.argb[i] & 0xFF000000)
                        | (((sr + count / 2) / count) << 16)
                        | (((sg + count / 2) / count) << 8)
                        | ((sb + count / 2) / count);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveMedian(BufferedImage img, int radius) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int win = 2 * radius + 1;
        int[] vals = new int[win * win];
        int[] out = s.argb.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                for (int c = 0; c < 3; c++) {
                    int shift = c == 0 ? 16 : (c == 1 ? 8 : 0);
                    int k = 0;
                    for (int dy = -radius; dy <= radius; dy++) {
                        int row = s.clampY(y + dy) * w;
                        for (int dx = -radius; dx <= radius; dx++) {
                            vals[k++] = ch(s.argb[row + s.clampX(x + dx)], shift);
                        }
                    }
                    Arrays.sort(vals, 0, k);
                    int v = vals[k / 2];
                    int i = y * w + x;
                    out[i] = (out[i] & ~(0xFF << shift)) | (v << shift);
                }
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveRank(BufferedImage img, int radius, boolean min) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] out = s.argb.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int vr = min ? 255 : 0, vg = vr, vb = vr;
                for (int dy = -radius; dy <= radius; dy++) {
                    int row = s.clampY(y + dy) * w;
                    for (int dx = -radius; dx <= radius; dx++) {
                        int p = s.argb[row + s.clampX(x + dx)];
                        int r = Pixels.r(p), g = Pixels.g(p), b = Pixels.b(p);
                        vr = min ? Math.min(vr, r) : Math.max(vr, r);
                        vg = min ? Math.min(vg, g) : Math.max(vg, g);
                        vb = min ? Math.min(vb, b) : Math.max(vb, b);
                    }
                }
                int i = y * w + x;
                out[i] = (s.argb[i] & 0xFF000000) | (vr << 16) | (vg << 8) | vb;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveMode(BufferedImage img, int radius) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] out = s.argb.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int[][] hist = new int[3][256];
                for (int dy = -radius; dy <= radius; dy++) {
                    int row = s.clampY(y + dy) * w;
                    for (int dx = -radius; dx <= radius; dx++) {
                        int p = s.argb[row + s.clampX(x + dx)];
                        hist[0][Pixels.r(p)]++;
                        hist[1][Pixels.g(p)]++;
                        hist[2][Pixels.b(p)]++;
                    }
                }
                int i = y * w + x;
                out[i] = (s.argb[i] & 0xFF000000) | (mode(hist[0]) << 16)
                        | (mode(hist[1]) << 8) | mode(hist[2]);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static int mode(int[] hist) {
        int best = 0, bestCount = -1;
        for (int v = 0; v < 256; v++) {
            if (hist[v] > bestCount) {
                bestCount = hist[v];
                best = v;
            }
        }
        return best;
    }

    private static BufferedImage naiveGaussian(BufferedImage img, double sigma) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int radius = Math.max(1, (int) Math.ceil(3 * sigma));
        float[] kernel = Filters.Gaussian.kernel(sigma, radius);
        int[] out = s.argb.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double sr = 0, sg = 0, sb = 0;
                for (int ky = -radius; ky <= radius; ky++) {
                    int row = s.clampY(y + ky) * w;
                    for (int kx = -radius; kx <= radius; kx++) {
                        int p = s.argb[row + s.clampX(x + kx)];
                        double kv = kernel[ky + radius] * kernel[kx + radius];
                        sr += kv * Pixels.r(p);
                        sg += kv * Pixels.g(p);
                        sb += kv * Pixels.b(p);
                    }
                }
                int i = y * w + x;
                out[i] = (s.argb[i] & 0xFF000000)
                        | (Pixels.clamp(sr) << 16) | (Pixels.clamp(sg) << 8) | Pixels.clamp(sb);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveConvolve(BufferedImage img, float[] kernel,
                                               double divisor, double bias) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int size = (int) Math.sqrt(kernel.length);
        int r = size / 2;
        int[] out = s.argb.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double sr = 0, sg = 0, sb = 0;
                int ki = 0;
                for (int ky = -r; ky <= r; ky++) {
                    int row = s.clampY(y + ky) * w;
                    for (int kx = -r; kx <= r; kx++) {
                        int p = s.argb[row + s.clampX(x + kx)];
                        float kv = kernel[ki++];
                        sr += kv * Pixels.r(p);
                        sg += kv * Pixels.g(p);
                        sb += kv * Pixels.b(p);
                    }
                }
                int i = y * w + x;
                out[i] = (s.argb[i] & 0xFF000000)
                        | (Pixels.clamp(sr / divisor + bias) << 16)
                        | (Pixels.clamp(sg / divisor + bias) << 8)
                        | Pixels.clamp(sb / divisor + bias);
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveLocal(BufferedImage img, int win, double k, int mode) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] gray = s.grayArray();
        int[] out = new int[w * h];
        int r = win / 2;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long sum = 0, sq = 0;
                int count = 0;
                for (int dy = Math.max(0, y - r); dy < Math.min(h, y + r + 1); dy++) {
                    int row = dy * w;
                    for (int dx = Math.max(0, x - r); dx < Math.min(w, x + r + 1); dx++) {
                        int v = gray[row + dx];
                        sum += v;
                        sq += (long) v * v;
                        count++;
                    }
                }
                double mean = sum / (double) count;
                double var = sq / (double) count - mean * mean;
                double std = Math.sqrt(Math.max(0, var));
                int pixel = gray[y * w + x];
                boolean fg = switch (mode) {
                    case 0 -> pixel < mean * (1 + k * (std / 128 - 1));
                    case 1 -> pixel < mean + k * std;
                    default -> pixel < mean - k;
                };
                out[y * w + x] = fg ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveBernsen(BufferedImage img, int win, double weight,
                                              int minContrast) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] gray = s.grayArray();
        int[] out = new int[w * h];
        int r = win / 2;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int min = 255, max = 0;
                for (int dy = Math.max(0, y - r); dy < Math.min(h, y + r + 1); dy++) {
                    int row = dy * w;
                    for (int dx = Math.max(0, x - r); dx < Math.min(w, x + r + 1); dx++) {
                        int v = gray[row + dx];
                        min = Math.min(min, v);
                        max = Math.max(max, v);
                    }
                }
                int i = y * w + x;
                boolean fg = max - min >= minContrast && gray[i] <= weight * max + (1 - weight) * min;
                out[i] = fg ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveAdaptiveOtsu(BufferedImage img, int win) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        int[] gray = s.grayArray();
        int[] out = new int[w * h];
        int r = win / 2;
        int[] hist = new int[256];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                Arrays.fill(hist, 0);
                for (int dy = Math.max(0, y - r); dy < Math.min(h, y + r + 1); dy++) {
                    int row = dy * w;
                    for (int dx = Math.max(0, x - r); dx < Math.min(w, x + r + 1); dx++) {
                        hist[gray[row + dx]]++;
                    }
                }
                int i = y * w + x;
                out[i] = gray[i] <= Thresholding.otsuThresholdHist(hist)
                        ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveGradient(BufferedImage img, int[] kx, int[] ky) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] gray = s.grayFloat();
        int[] out = new int[gray.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double gx = 0, gy = 0;
                int i = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    int row = s.clampY(y + dy) * w;
                    for (int dx = -1; dx <= 1; dx++) {
                        float v = gray[row + s.clampX(x + dx)];
                        gx += v * kx[i];
                        gy += v * ky[i];
                        i++;
                    }
                }
                int v = Pixels.clamp(Math.hypot(gx, gy));
                out[y * w + x] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static BufferedImage naiveLaplacian(BufferedImage img) {
        Pixels s = Pixels.of(img);
        int w = s.width, h = s.height;
        float[] gray = s.grayFloat();
        int[] out = new int[gray.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double v = -4.0 * gray[y * w + x]
                        + gray[s.clampY(y - 1) * w + x] + gray[s.clampY(y + 1) * w + x]
                        + gray[y * w + s.clampX(x - 1)] + gray[y * w + s.clampX(x + 1)];
                int c = Pixels.clamp(Math.abs(v));
                out[y * w + x] = 0xFF000000 | (c << 16) | (c << 8) | c;
            }
        }
        return Pixels.of(w, h, out).toImage();
    }

    private static void assertSame(BufferedImage a, BufferedImage b, String msg) {
        eq(a.getWidth(), b.getWidth(), msg + " width");
        eq(a.getHeight(), b.getHeight(), msg + " height");
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                eqColor(a.getRGB(x, y), b.getRGB(x, y), msg + " @" + x + "," + y);
            }
        }
    }

    private static void assertNear(BufferedImage a, BufferedImage b, int tolerance, String msg) {
        eq(a.getWidth(), b.getWidth(), msg + " width");
        eq(a.getHeight(), b.getHeight(), msg + " height");
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                int p = a.getRGB(x, y), q = b.getRGB(x, y);
                boolean transparent = (p >>> 24) == 0;
                for (int shift = 0; shift <= 24; shift += 8) {
                    if (transparent && shift != 24) {
                        continue;   // 全透明像素的 RGB 值没有视觉意义
                    }
                    int pa = (p >>> shift) & 0xFF, qa = (q >>> shift) & 0xFF;
                    if (Math.abs(pa - qa) > tolerance) {
                        throw new AssertionError(msg + " @" + x + "," + y
                                + " channel " + shift + " expected=" + pa + " actual=" + qa);
                    }
                }
            }
        }
    }
}
