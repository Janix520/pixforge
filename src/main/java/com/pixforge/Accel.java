package com.pixforge;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * 加速后端选择器。
 * <p>
 * 选择顺序：{@code -Dpixforge.accelerator=...} 指定后端；
 * 否则用 ServiceLoader 加载外部后端（OpenCL/CUDA/Vulkan 等），再加载内置
 * Vector 后端；按 {@link Accelerator#priority()} 从高到低使用，失败自动回退标量。
 */
final class Accel {

    private static final List<Accelerator> PROVIDERS;
    private static final Accelerator ACTIVE;

    static {
        String mode = System.getProperty("pixforge.accelerator", "auto").trim();
        List<Accelerator> providers = new ArrayList<>();
        if (!mode.equalsIgnoreCase("scalar")) {
            try {
                for (Accelerator provider : ServiceLoader.load(Accelerator.class)) {
                    if (available(provider)) {
                        providers.add(provider);
                    }
                }
            } catch (ServiceConfigurationError | LinkageError | RuntimeException ignored) {
                // 外部后端缺失/初始化失败：正常回退
            }
            try {
                Class<?> type = Class.forName("com.pixforge.accel.VectorAccelerator");
                Accelerator provider = (Accelerator) type.getDeclaredConstructor().newInstance();
                if (available(provider)) {
                    providers.add(provider);
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                // 没有 --add-modules 或 JDK 不支持 Vector API
            }
        }
        providers.sort(Comparator.comparingInt(Accelerator::priority).reversed());
        if (!mode.equalsIgnoreCase("auto") && !mode.equalsIgnoreCase("scalar")) {
            String wanted = mode;
            providers.removeIf(p -> !p.name().equalsIgnoreCase(wanted));
            if (providers.isEmpty()) {
                System.err.println("[pixforge] accelerator not available: " + wanted
                        + "; falling back to scalar");
            }
        }
        PROVIDERS = List.copyOf(providers);
        ACTIVE = PROVIDERS.isEmpty() ? null : PROVIDERS.get(0);
    }

    private Accel() {
    }

    private static boolean available(Accelerator provider) {
        try {
            return provider != null && provider.isAvailable();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    static boolean vectorEnabled() {
        for (Accelerator provider : PROVIDERS) {
            if ("vector".equalsIgnoreCase(provider.name())) {
                return true;
            }
        }
        return false;
    }

    /** 当前选中的后端名；标量为 "scalar"。 */
    static String name() {
        return ACTIVE == null ? "scalar" : ACTIVE.name();
    }

    static Set<String> capabilities() {
        if (ACTIVE == null) {
            return Set.of();
        }
        try {
            return Set.copyOf(ACTIVE.capabilities());
        } catch (RuntimeException | LinkageError e) {
            return Set.of();
        }
    }

    /** 当前可用的后端名（含 scalar）。 */
    static List<String> names() {
        List<String> names = new ArrayList<>();
        for (Accelerator provider : PROVIDERS) {
            names.add(provider.name());
        }
        names.add("scalar");
        return names;
    }

    // ------------------------------------------------------------ point kernels

    static int[] grayscale(int[] src) {
        for (Accelerator provider : PROVIDERS) {
            try {
                int[] out = provider.grayscale(src);
                if (out != null && out.length == src.length) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
                // 单个后端失败不影响回退
            }
        }
        return null;
    }

    static int[] invert(int[] src) {
        for (Accelerator provider : PROVIDERS) {
            try {
                int[] out = provider.invert(src);
                if (out != null && out.length == src.length) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return null;
    }

    static int[] sepia(int[] src) {
        for (Accelerator provider : PROVIDERS) {
            try {
                int[] out = provider.sepia(src);
                if (out != null && out.length == src.length) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return null;
    }

    // ----------------------------------------------------------- image kernels

    static BufferedImage boxBlur(BufferedImage img, int radius) {
        for (Accelerator provider : PROVIDERS) {
            try {
                BufferedImage out = provider.boxBlur(img, radius);
                if (out != null) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return null;
    }

    static BufferedImage gaussianBlur(BufferedImage img, double sigma) {
        for (Accelerator provider : PROVIDERS) {
            try {
                BufferedImage out = provider.gaussianBlur(img, sigma);
                if (out != null) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return null;
    }

    static BufferedImage convolve(BufferedImage img, float[] kernel, int size,
                                  double divisor, double bias) {
        for (Accelerator provider : PROVIDERS) {
            try {
                BufferedImage out = provider.convolve(img, kernel, size, divisor, bias);
                if (out != null) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return null;
    }

    static BufferedImage resize(BufferedImage img, int width, int height,
                                Pix.Interpolation mode) {
        for (Accelerator provider : PROVIDERS) {
            try {
                BufferedImage out = provider.resize(img, width, height, mode);
                if (out != null) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return null;
    }

    static BufferedImage rotate(BufferedImage img, double degrees, boolean expand,
                                int background) {
        for (Accelerator provider : PROVIDERS) {
            try {
                BufferedImage out = provider.rotate(img, degrees, expand, background);
                if (out != null) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return null;
    }

    static BufferedImage perspective(BufferedImage img, double[] srcQuad,
                                     double[] dstQuad, int outW, int outH) {
        for (Accelerator provider : PROVIDERS) {
            try {
                BufferedImage out = provider.perspective(img, srcQuad, dstQuad, outW, outH);
                if (out != null) {
                    return out;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        return null;
    }
}
