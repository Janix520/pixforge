package com.pixforge;

import java.util.Set;

/** 测试用外部后端：只在 -Dpixforge.test.mock=true 时可用，用于验证 ServiceLoader/优先级/回退。 */
public final class MockAccelerator implements Accelerator {

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public boolean isAvailable() {
        return Boolean.getBoolean("pixforge.test.mock");
    }

    @Override
    public Set<String> capabilities() {
        return Set.of("invert");
    }

    @Override
    public int[] invert(int[] argb) {
        int[] out = new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int p = argb[i];
            out[i] = (p & 0xFF000000) | (~p & 0x00FFFFFF);
        }
        return out;
    }
}
