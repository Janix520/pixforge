package com.pixforge.gpu.vulkan;

import com.pixforge.Pix;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VulkanSpiTest {

    @Test
    void selectedByServiceLoaderAndUsedThroughPix() {
        Assumptions.assumeTrue(new VulkanAccelerator().isAvailable(),
                "Vulkan GPU not available");
        assertEquals("vulkan", Pix.acceleratorName());
        assertTrue(Pix.acceleratorInfo().capabilities().contains("grayscale"));

        BufferedImage img = new BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 24; y++) {
            for (int x = 0; x < 32; x++) {
                img.setRGB(x, y, (x * 8) << 16 | (y * 10) << 8 | (x + y));
            }
        }
        int p = img.getRGB(10, 10);
        int y = (((p >>> 16) & 0xFF) * 77 + ((p >>> 8) & 0xFF) * 150 + (p & 0xFF) * 29) >>> 8;
        assertEquals((p & 0xFF000000) | (y << 16) | (y << 8) | y,
                Pix.grayscale(img).getRGB(10, 10));
    }
}
