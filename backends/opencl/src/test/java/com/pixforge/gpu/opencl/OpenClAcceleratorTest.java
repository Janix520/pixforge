package com.pixforge.gpu.opencl;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenClAcceleratorTest {

    @Test
    void invertAndGrayscaleMatchCpu() {
        OpenClAccelerator acc = new OpenClAccelerator();
        Assumptions.assumeTrue(acc.isAvailable(), "OpenCL GPU not available");
        System.out.println("        OpenCL device: " + acc.deviceName());

        Random random = new Random(7);
        int[] src = new int[4096];
        for (int i = 0; i < src.length; i++) {
            src[i] = random.nextInt();
        }
        int[] inv = acc.invert(src);
        assertNotNull(inv);
        for (int i = 0; i < src.length; i++) {
            int p = src[i];
            assertArrayEquals(new int[]{(p & 0xFF000000) | (~p & 0x00FFFFFF)},
                    new int[]{inv[i]}, "invert " + i);
        }

        int[] gray = acc.grayscale(src);
        assertNotNull(gray);
        for (int i = 0; i < src.length; i++) {
            int p = src[i];
            int y = (((p >>> 16) & 0xFF) * 77 + ((p >>> 8) & 0xFF) * 150 + (p & 0xFF) * 29) >>> 8;
            int expected = (p & 0xFF000000) | (y << 16) | (y << 8) | y;
            assertArrayEquals(new int[]{expected}, new int[]{gray[i]}, "gray " + i);
        }

        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(
                17, 13, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 13; y++) {
            for (int x = 0; x < 17; x++) {
                img.setRGB(x, y, random.nextInt(0x1000000));
            }
        }
        java.awt.image.BufferedImage blurred = acc.gaussianBlur(img, 1.2);
        assertNotNull(blurred, "gaussian");
        assertEquals(17, blurred.getWidth());
        assertEquals(13, blurred.getHeight());

        float[] kernel = {0, 1, 0, 1, 4, 1, 0, 1, 0};
        java.awt.image.BufferedImage convolved = acc.convolve(img, kernel, 3, 8, 0);
        assertNotNull(convolved, "convolve");
        assertEquals(17, convolved.getWidth());
        assertEquals(13, convolved.getHeight());
        java.awt.image.BufferedImage expected = naiveConvolve(img, kernel, 3, 8, 0);
        for (int y = 0; y < 13; y++) {
            for (int x = 0; x < 17; x++) {
                int a = expected.getRGB(x, y), b = convolved.getRGB(x, y);
                for (int shift = 0; shift <= 16; shift += 8) {
                    assertTrue(Math.abs(((a >>> shift) & 0xFF) - ((b >>> shift) & 0xFF)) <= 1,
                            "convolve pixel " + x + "," + y);
                }
            }
        }
    }

    private static java.awt.image.BufferedImage naiveConvolve(
            java.awt.image.BufferedImage img, float[] kernel, int size,
            double divisor, double bias) {
        int w = img.getWidth(), h = img.getHeight(), r = size / 2;
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(
                w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double sr = 0, sg = 0, sb = 0;
                int k = 0;
                for (int dy = -r; dy <= r; dy++) {
                    int sy = Math.max(0, Math.min(h - 1, y + dy));
                    for (int dx = -r; dx <= r; dx++) {
                        int sx = Math.max(0, Math.min(w - 1, x + dx));
                        int p = img.getRGB(sx, sy);
                        float kv = kernel[k++];
                        sr += ((p >>> 16) & 0xFF) * kv;
                        sg += ((p >>> 8) & 0xFF) * kv;
                        sb += (p & 0xFF) * kv;
                    }
                }
                int rr = (int) Math.max(0, Math.min(255, Math.round(sr / divisor + bias)));
                int gg = (int) Math.max(0, Math.min(255, Math.round(sg / divisor + bias)));
                int bb = (int) Math.max(0, Math.min(255, Math.round(sb / divisor + bias)));
                out.setRGB(x, y, (rr << 16) | (gg << 8) | bb);
            }
        }
        return out;
    }
}
