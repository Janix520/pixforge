package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.Set;

/**
 * 可插拔加速后端 SPI。
 * <p>
 * 核心库只内置 JDK Vector API 后端。未来可以用独立 jar 实现 OpenCL / CUDA / Vulkan
 * 等后端，并通过 {@code META-INF/services/com.pixforge.Accelerator} 注册：
 * <pre>{@code
 * public final class VulkanAccelerator implements Accelerator {
 *     public String name() { return "vulkan"; }
 *     public int priority() { return 100; }       // 高于内置 vector(10)
 *     public int[] grayscale(int[] argb) { ... }  // 返回 null 表示不支持
 * }
 * }</pre>
 *
 * <p>所有方法默认返回 {@code null}，表示“不支持，请回退标量实现”，因此新增
 * default 方法不会破坏已有后端。后端实现必须线程安全，且不得在实现内部再次调用
 * 对应的高层 {@code Pix} 方法（避免递归）。
 *
 * <p>选择方式：JVM 启动参数 {@code -Dpixforge.accelerator=auto|scalar|vector|<name>}，
 * 默认 {@code auto}：按 priority 从高到低选择第一个可用后端。
 */
public interface Accelerator {

    String name();

    /** 数值越大优先级越高；内置 Vector 为 10，建议 GPU 后端使用 100+。 */
    default int priority() {
        return 0;
    }

    default boolean isAvailable() {
        return true;
    }

    /**
     * 后端声明自己实际接管的内核名（如 "grayscale"、"boxBlur"）；
     * 仅用于诊断/UI，不参与分派。默认空集。
     */
    default Set<String> capabilities() {
        return Set.of();
    }

    // ------------------------------------------------------------ point kernels
    // 返回新数组；null 表示不支持。

    default int[] grayscale(int[] argb) {
        return null;
    }

    default int[] invert(int[] argb) {
        return null;
    }

    default int[] sepia(int[] argb) {
        return null;
    }

    // ---------------------------------------------------------- whole-image ops
    // GPU 后端可在这些热点上提供实现；返回 null 时自动回退 CPU 实现。

    default BufferedImage boxBlur(BufferedImage img, int radius) {
        return null;
    }

    default BufferedImage gaussianBlur(BufferedImage img, double sigma) {
        return null;
    }

    default BufferedImage convolve(BufferedImage img, float[] kernel, int size,
                                   double divisor, double bias) {
        return null;
    }

    default BufferedImage resize(BufferedImage img, int width, int height,
                                 Pix.Interpolation mode) {
        return null;
    }

    default BufferedImage rotate(BufferedImage img, double degrees, boolean expand,
                                 int background) {
        return null;
    }

    default BufferedImage perspective(BufferedImage img, double[] srcQuad,
                                      double[] dstQuad, int outW, int outH) {
        return null;
    }
}
