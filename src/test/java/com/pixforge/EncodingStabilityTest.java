package com.pixforge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 各种 BufferedImage 编码/色彩模型、损坏输入、并发读写与编码性能的稳定性测试。 */
class EncodingStabilityTest {

    private static final int[] TYPES = {
            BufferedImage.TYPE_INT_RGB,
            BufferedImage.TYPE_INT_ARGB,
            BufferedImage.TYPE_INT_ARGB_PRE,
            BufferedImage.TYPE_3BYTE_BGR,
            BufferedImage.TYPE_4BYTE_ABGR,
            BufferedImage.TYPE_4BYTE_ABGR_PRE,
            BufferedImage.TYPE_USHORT_565_RGB,
            BufferedImage.TYPE_USHORT_555_RGB,
            BufferedImage.TYPE_BYTE_GRAY,
            BufferedImage.TYPE_USHORT_GRAY,
            BufferedImage.TYPE_BYTE_BINARY,
            BufferedImage.TYPE_BYTE_INDEXED
    };

    @TempDir
    Path temp;

    @Test
    void allImageTypesSurviveCoreOperations() {
        for (int type : TYPES) {
            BufferedImage img = sample(type, 32, 24);
            String name = "type=" + type;
            assertEquals(32, Pix.copy(img).getWidth(), name + " copy");
            assertEquals(32, Pix.grayscale(img).getWidth(), name + " gray");
            assertEquals(32, Pix.invert(img).getWidth(), name + " invert");
            assertEquals(32, Pix.boxBlur(img, 1).getWidth(), name + " blur");
            assertEquals(32, Pix.medianBlur(img, 1).getWidth(), name + " median");
            assertEquals(16, Pix.resize(img, 16, 12).getWidth(), name + " resize");
            assertEquals(24, Pix.rotate90(img).getWidth(), name + " rotate");
            assertEquals(32, Pix.canny(img).getWidth(), name + " canny");
            assertEquals(32, Pix.threshold(img, 128).getWidth(), name + " threshold");
            assertEquals(32, Pix.labelComponents(img, 128, 1).getWidth(), name + " components");
        }
    }

    @Test
    void pngRoundTripPreservesPixels() {
        for (int type : TYPES) {
            BufferedImage img = sample(type, 32, 24);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Pix.write(img, "png", out);
            BufferedImage read = Pix.read(new ByteArrayInputStream(out.toByteArray()));
            assertEquals(img.getWidth(), read.getWidth(), "png width type=" + type);
            assertEquals(img.getHeight(), read.getHeight(), "png height type=" + type);
            int max = 0;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int a = img.getRGB(x, y), b = read.getRGB(x, y);
                    max = Math.max(max, channelDiff(a, b));
                }
            }
            assertTrue(max <= 2, "png diff type=" + type + " max=" + max);
        }
    }

    @Test
    void jpegBmpGifRoundTrip() throws Exception {
        BufferedImage rgb = sample(BufferedImage.TYPE_INT_RGB, 64, 48);

        ByteArrayOutputStream jpg = new ByteArrayOutputStream();
        Pix.writeJpeg(rgb, jpg, 85);
        BufferedImage jpgRead = Pix.read(new ByteArrayInputStream(jpg.toByteArray()));
        assertEquals(64, jpgRead.getWidth());
        assertEquals(48, jpgRead.getHeight());
        assertTrue(averageDiff(rgb, jpgRead) < 30, "jpeg quality loss too large");

        BufferedImage gray = sample(BufferedImage.TYPE_BYTE_GRAY, 64, 48);
        ByteArrayOutputStream grayJpg = new ByteArrayOutputStream();
        Pix.writeJpeg(gray, grayJpg, 85);
        BufferedImage grayRead = Pix.read(new ByteArrayInputStream(grayJpg.toByteArray()));
        assertEquals(64, grayRead.getWidth(), "grayscale jpeg width");
        assertEquals(48, grayRead.getHeight(), "grayscale jpeg height");

        if (ImageIO.getImageWritersByFormatName("jpeg").hasNext()) {
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            ByteArrayOutputStream progressive = new ByteArrayOutputStream();
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(progressive)) {
                writer.setOutput(ios);
                writer.write(null, new IIOImage(rgb, null, null), param);
            } finally {
                writer.dispose();
            }
            BufferedImage progressiveRead = Pix.read(
                    new ByteArrayInputStream(progressive.toByteArray()));
            assertEquals(64, progressiveRead.getWidth(), "progressive jpeg width");
            assertEquals(48, progressiveRead.getHeight(), "progressive jpeg height");
        }

        ByteArrayOutputStream bmp = new ByteArrayOutputStream();
        Pix.write(rgb, "bmp", bmp);
        BufferedImage bmpRead = Pix.read(new ByteArrayInputStream(bmp.toByteArray()));
        assertEquals(64, bmpRead.getWidth());
        assertTrue(maxDiff(rgb, bmpRead) <= 1, "bmp should be lossless");

        if (ImageIO.getImageWritersByFormatName("gif").hasNext()) {
            ByteArrayOutputStream gif = new ByteArrayOutputStream();
            Pix.write(rgb, "gif", gif);
            BufferedImage gifRead = Pix.read(new ByteArrayInputStream(gif.toByteArray()));
            assertEquals(64, gifRead.getWidth());
            assertEquals(48, gifRead.getHeight());

            BufferedImage alpha = sample(BufferedImage.TYPE_INT_ARGB, 32, 24);
            ByteArrayOutputStream alphaGif = new ByteArrayOutputStream();
            Pix.write(alpha, "gif", alphaGif);
            assertEquals(32, Pix.read(new ByteArrayInputStream(alphaGif.toByteArray()))
                    .getWidth(), "alpha gif width");

            ImageWriter gifWriter = ImageIO.getImageWritersByFormatName("gif").next();
            ByteArrayOutputStream animated = new ByteArrayOutputStream();
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(animated)) {
                gifWriter.setOutput(ios);
                gifWriter.prepareWriteSequence(null);
                gifWriter.writeToSequence(new IIOImage(
                        sample(BufferedImage.TYPE_INT_RGB, 32, 24), null, null), null);
                gifWriter.writeToSequence(new IIOImage(
                        sample(BufferedImage.TYPE_INT_RGB, 32, 24), null, null), null);
                gifWriter.endWriteSequence();
            } finally {
                gifWriter.dispose();
            }
            assertEquals(32, Pix.read(new ByteArrayInputStream(animated.toByteArray()))
                    .getWidth(), "animated gif first frame");
        }
    }

    @Test
    void tiffAndWbmpWhenSupported() throws Exception {
        BufferedImage img = sample(BufferedImage.TYPE_INT_RGB, 40, 30);
        if (ImageIO.getImageWritersByFormatName("tiff").hasNext()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Pix.write(img, "tiff", out);
            BufferedImage read = Pix.read(new ByteArrayInputStream(out.toByteArray()));
            assertEquals(40, read.getWidth(), "tiff width");
            assertTrue(maxDiff(img, read) <= 1, "tiff lossless");
        }
        if (ImageIO.getImageWritersByFormatName("wbmp").hasNext()) {
            BufferedImage binary = sample(BufferedImage.TYPE_BYTE_BINARY, 40, 30);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Pix.write(binary, "wbmp", out);
            assertEquals(40, Pix.read(new ByteArrayInputStream(out.toByteArray())).getWidth(),
                    "wbmp width");
        }
    }

    @Test
    void corruptAndHostileInputsFailCleanly() {
        assertThrows(RuntimeException.class,
                () -> Pix.read(new ByteArrayInputStream(new byte[0])));
        assertThrows(RuntimeException.class,
                () -> Pix.read(new ByteArrayInputStream(new byte[]{1, 2, 3, 4, 5})));
        assertThrows(RuntimeException.class,
                () -> Pix.read(temp.resolve("missing.png").toString()));

        BufferedImage img = sample(BufferedImage.TYPE_INT_ARGB, 32, 24);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Pix.write(img, "png", out);
        byte[] png = out.toByteArray();
        byte[] truncated = java.util.Arrays.copyOf(png, Math.min(20, png.length));
        assertThrows(RuntimeException.class,
                () -> Pix.read(new ByteArrayInputStream(truncated)));

        assertThrows(IllegalArgumentException.class,
                () -> Pix.read(new ByteArrayInputStream(png), true, 10, 0));
        assertThrows(IllegalArgumentException.class,
                () -> Pix.read(new ByteArrayInputStream(png), true, 0, 10));

        ByteArrayOutputStream unknown = new ByteArrayOutputStream();
        assertThrows(IllegalArgumentException.class,
                () -> Pix.write(img, "not-a-format", unknown));

        java.util.Random random = new java.util.Random(4242);
        for (int i = 0; i < 300; i++) {
            byte[] data = new byte[random.nextInt(1024)];
            random.nextBytes(data);
            if (data.length >= 8 && i % 2 == 0) {
                data[0] = (byte) 0x89;
                data[1] = 'P';
                data[2] = 'N';
                data[3] = 'G';
                data[4] = 0x0D;
                data[5] = 0x0A;
                data[6] = 0x1A;
                data[7] = 0x0A;
            } else if (data.length >= 2) {
                data[0] = (byte) 0xFF;
                data[1] = (byte) 0xD8;
            }
            try {
                Pix.read(new ByteArrayInputStream(data), true, 4096, 10_000);
            } catch (RuntimeException expected) {
                // 损坏输入允许明确失败
            } catch (Throwable t) {
                throw new AssertionError("decoder leaked " + t, t);
            }
        }
    }

    @Test
    void unicodeAndSpacesInPath() {
        BufferedImage img = sample(BufferedImage.TYPE_INT_ARGB, 20, 10);
        Path file = temp.resolve("图片 测试.png");
        Pix.write(img, file.toString());
        BufferedImage read = Pix.read(file.toString());
        assertEquals(20, read.getWidth());
        assertEquals(10, read.getHeight());
    }

    @Test
    void malformedExifDoesNotCrash() {
        java.util.Random random = new java.util.Random(2026);
        for (int i = 0; i < 500; i++) {
            byte[] data = new byte[random.nextInt(256)];
            if (data.length >= 2) {
                data[0] = (byte) 0xFF;
                data[1] = (byte) 0xD8;
            }
            random.nextBytes(data);
            if (data.length >= 2) {
                data[0] = (byte) 0xFF;
                data[1] = (byte) 0xD8;
            }
            Exif.orientation(data);   // 只要求不抛异常
        }
    }

    @Test
    void jpegContentWithWrongExtensionStillDecodesAndOrients() throws Exception {
        BufferedImage img = sample(BufferedImage.TYPE_INT_RGB, 20, 10);
        ByteArrayOutputStream jpg = new ByteArrayOutputStream();
        Pix.writeJpeg(img, jpg, 80);
        Path file = temp.resolve("upload.bin");
        Files.write(file, jpg.toByteArray());
        BufferedImage read = Pix.read(file.toString());
        assertEquals(20, read.getWidth(), "content-based jpeg decode");
        assertEquals(10, read.getHeight());
    }

    @Test
    void concurrentEncodeDecodeIsStable() throws Exception {
        int workers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < workers; i++) {
                final int id = i;
                tasks.add(() -> {
                    for (int n = 0; n < 5; n++) {
                        BufferedImage img = sample(BufferedImage.TYPE_INT_ARGB, 40, 30);
                        Path file = temp.resolve("worker-" + id + "-" + n + ".png");
                        Pix.write(img, file.toString());
                        BufferedImage read = Pix.read(file.toString());
                        if (read.getWidth() != 40 || read.getHeight() != 30) {
                            return false;
                        }
                    }
                    return true;
                });
            }
            for (Future<Boolean> f : pool.invokeAll(tasks)) {
                assertTrue(f.get(), "concurrent encode/decode");
            }
        } finally {
            pool.shutdown();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void encodingPerformanceIsReasonable() {
        BufferedImage img = sample(BufferedImage.TYPE_INT_RGB, 1920, 1080);
        long totalEncode = 0, totalDecode = 0;
        for (String format : new String[]{"png", "jpg", "bmp"}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            long t0 = System.nanoTime();
            if (format.equals("jpg")) {
                Pix.writeJpeg(img, out, 85);
            } else {
                Pix.write(img, format, out);
            }
            long encode = (System.nanoTime() - t0) / 1_000_000;
            byte[] bytes = out.toByteArray();
            t0 = System.nanoTime();
            BufferedImage read = Pix.read(new ByteArrayInputStream(bytes));
            long decode = (System.nanoTime() - t0) / 1_000_000;
            assertEquals(1920, read.getWidth(), format + " width");
            System.out.println("        encoding 1920x1080 " + format + " ms: encode="
                    + encode + " decode=" + decode + " bytes=" + bytes.length);
            totalEncode += encode;
            totalDecode += decode;
        }
        assertTrue(totalEncode < 20_000, "encode too slow: " + totalEncode);
        assertTrue(totalDecode < 20_000, "decode too slow: " + totalDecode);
    }

    private static BufferedImage sample(int type, int w, int h) {
        BufferedImage img = new BufferedImage(w, h, type);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = x * 255 / Math.max(1, w - 1);
                int g = y * 255 / Math.max(1, h - 1);
                int b = (x * 13 + y * 7) & 0xFF;
                int a = ((x + y) % 5 == 0) ? 128 : 255;
                img.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static int channelDiff(int a, int b) {
        int max = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            max = Math.max(max, Math.abs(((a >>> shift) & 0xFF) - ((b >>> shift) & 0xFF)));
        }
        return max;
    }

    private static int maxDiff(BufferedImage a, BufferedImage b) {
        int max = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                max = Math.max(max, channelDiff(a.getRGB(x, y), b.getRGB(x, y)));
            }
        }
        return max;
    }

    private static double averageDiff(BufferedImage a, BufferedImage b) {
        long sum = 0;
        long count = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                int p = a.getRGB(x, y), q = b.getRGB(x, y);
                sum += Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF));
                sum += Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF));
                sum += Math.abs((p & 0xFF) - (q & 0xFF));
                count += 3;
            }
        }
        return count == 0 ? 0 : sum / (double) count;
    }
}
