package com.pixforge;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 标准 JUnit 入口，便于 CI/覆盖率工具消费；完整自检仍由 SelfTest 提供。 */
class PixForgeTest {

    @TempDir
    Path temp;

    @Test
    void fullSelfTestSuite() {
        Assumptions.assumeFalse(Boolean.getBoolean("skipSelfTest"));
        assertEquals(0, SelfTest.runAll());
    }

    @Test
    void streamRoundTrip() throws Exception {
        BufferedImage img = sample(32, 24);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Pix.write(img, "png", out);
        byte[] bytes = out.toByteArray();
        BufferedImage read = Pix.read(new ByteArrayInputStream(bytes));
        assertEquals(32, read.getWidth());
        assertEquals(24, read.getHeight());
        assertEquals(img.getRGB(7, 9), read.getRGB(7, 9));
        assertEquals(32, Pix.read(new ByteArrayInputStream(bytes), true,
                bytes.length, 1000).getWidth());
        assertThrows(IllegalArgumentException.class,
                () -> Pix.read(new ByteArrayInputStream(bytes), true, 10, 0));
        assertThrows(IllegalArgumentException.class,
                () -> Pix.read(new ByteArrayInputStream(bytes), true, 0, 10));

        ByteArrayOutputStream jpg = new ByteArrayOutputStream();
        Pix.writeJpeg(img, jpg, 80);
        assertTrue(jpg.size() > 0);
        assertEquals(32, Pix.read(new ByteArrayInputStream(jpg.toByteArray())).getWidth());
    }

    @Test
    void readHonorsPixelLimit() throws Exception {
        Path png = temp.resolve("limit.png");
        Pix.write(sample(16, 16), png.toString());
        assertEquals(16, Pix.read(png.toString(), true, 1000).getWidth());
        assertThrows(IllegalArgumentException.class,
                () -> Pix.read(png.toString(), true, 10));
        assertTrue(Files.isRegularFile(png));
    }

    @Test
    void kernelResizeKeepsFlatColorAndAlphaEdges() {
        BufferedImage flat = new BufferedImage(20, 12, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = flat.createGraphics();
        g.setColor(new Color(90, 90, 90));
        g.fillRect(0, 0, 20, 12);
        g.dispose();
        for (Pix.Interpolation mode : new Pix.Interpolation[]{
                Pix.Interpolation.BICUBIC, Pix.Interpolation.LANCZOS}) {
            BufferedImage up = Pix.resize(flat, 40, 24, mode);
            assertEquals(0x5A5A5A, up.getRGB(20, 12) & 0xFFFFFF);
        }

        BufferedImage edge = new BufferedImage(4, 1, BufferedImage.TYPE_INT_ARGB);
        edge.setRGB(0, 0, 0x00FF0000);
        for (int x = 1; x < 4; x++) {
            edge.setRGB(x, 0, 0xFFFFFFFF);
        }
        for (Pix.Interpolation mode : new Pix.Interpolation[]{
                Pix.Interpolation.BILINEAR, Pix.Interpolation.BICUBIC,
                Pix.Interpolation.LANCZOS}) {
            BufferedImage up = Pix.resize(edge, 8, 1, mode);
            for (int x = 0; x < 8; x++) {
                int p = up.getRGB(x, 0);
                int a = p >>> 24;
                if (a > 0 && a < 255) {
                    assertEquals(255, (p >> 16) & 0xFF, "red tint at " + x + " " + mode);
                    assertEquals(255, (p >> 8) & 0xFF, "green tint at " + x + " " + mode);
                    assertEquals(255, p & 0xFF, "blue tint at " + x + " " + mode);
                }
            }
        }
    }

    @Test
    void featureVectorsHaveStableLengths() {
        BufferedImage img = sample(64, 64);
        Map<Features.FeatureType, Integer> lengths = Map.of(
                Features.FeatureType.STATISTICAL, 9,
                Features.FeatureType.TEXTURE, 5,
                Features.FeatureType.SHAPE, 8,
                Features.FeatureType.COLOR, 16,
                Features.FeatureType.FREQUENCY, 6,
                Features.FeatureType.WAVELET, 24,
                Features.FeatureType.GRADIENT, 13,
                Features.FeatureType.HISTOGRAM, 64);
        for (Map.Entry<Features.FeatureType, Integer> e : lengths.entrySet()) {
            float[] v = Features.extract(img, e.getKey());
            assertNotNull(v, e.getKey().name());
            assertEquals(e.getValue(), v.length, e.getKey().name());
        }
        assertEquals(2788, Features.vector(img).length);
        assertEquals(64 * 21, Features.spatialPyramid(img,
                Features.FeatureType.HISTOGRAM, 3).length);
    }

    @Test
    void keypointsAndDescriptorsAreUsable() {
        BufferedImage img = sample(120, 100);
        List<Keypoints.KeyPoint> fast = Keypoints.fast(img);
        assertFalse(fast.isEmpty());
        List<Keypoints.Descriptor> orb = Keypoints.orb(img, 100);
        assertFalse(orb.isEmpty());
        assertEquals(4, orb.get(0).bits().length);
        assertFalse(Keypoints.match(orb, orb, 0).isEmpty());

        List<Sift.Descriptor> sift = Sift.descriptors(img, 256, 100);
        for (Sift.Descriptor d : sift) {
            assertEquals(128, d.vector().length);
        }
        List<Surf.Descriptor> surf = Surf.descriptors(img, 256, 100, 5e-4);
        for (Surf.Descriptor d : surf) {
            assertEquals(64, d.vector().length);
        }
    }

    @Test
    void viewerFitHandlesExtremeAspectAndTinyComponent() {
        com.pixforge.ui.ImageViewer viewer = new com.pixforge.ui.ImageViewer();
        viewer.setSize(640, 480);
        viewer.setImage(new BufferedImage(1, 100_000, BufferedImage.TYPE_INT_RGB));
        double zoom = viewer.getZoom();
        assertTrue(zoom > 0 && zoom < 0.1, "extreme fit zoom=" + zoom);

        viewer.setSize(4, 4);
        assertTrue(viewer.getZoom() > 0, "tiny component zoom");
    }

    @Test
    void invalidSizesAreRejectedBeforeAllocation() {
        BufferedImage img = sample(8, 8);
        assertThrows(IllegalArgumentException.class,
                () -> Pix.resize(img, Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class,
                () -> Pix.pad(img, Integer.MAX_VALUE - 8, 0));
        assertThrows(IllegalArgumentException.class,
                () -> Pix.crop(img, Integer.MAX_VALUE - 1, 0, 10, 10));
        assertThrows(IllegalArgumentException.class,
                () -> Pix.resize(img, 4, 4, null));
    }

    private static BufferedImage sample(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(235, 238, 242));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(30, 60, 120));
        g.fillRect(w / 8, h / 8, w / 3, h / 4);
        g.setColor(new Color(200, 80, 40));
        g.fillOval(w / 2, h / 2, w / 3, h / 3);
        g.dispose();
        return img;
    }
}
