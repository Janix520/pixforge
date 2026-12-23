package com.pixforge.accel;

import com.pixforge.Accelerator;
import java.util.Set;

/**
 * 内置 JDK Vector API 后端（由 Accel 反射加载；未启用 incubator 模块时不会加载）。
 */
public final class VectorAccelerator implements Accelerator {

    @Override
    public String name() {
        return "vector";
    }

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public boolean isAvailable() {
        try {
            // 触发 VectorKernels 类初始化，确保 incubator 模块真的可用
            VectorKernels.invert(new int[]{0xFF000000});
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public Set<String> capabilities() {
        return Set.of("grayscale", "invert", "sepia");
    }

    @Override
    public int[] grayscale(int[] argb) {
        return VectorKernels.grayscale(argb);
    }

    @Override
    public int[] invert(int[] argb) {
        return VectorKernels.invert(argb);
    }

    @Override
    public int[] sepia(int[] argb) {
        return VectorKernels.sepia(argb);
    }
}
