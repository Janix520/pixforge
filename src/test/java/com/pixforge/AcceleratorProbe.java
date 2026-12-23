package com.pixforge;

/** 独立 JVM 中验证外部 Accelerator 是否被选中；供 AcceleratorSpiTest 调用。 */
public final class AcceleratorProbe {

    private AcceleratorProbe() {
    }

    public static void main(String[] args) {
        Pix.AcceleratorInfo info = Pix.acceleratorInfo();
        System.out.println("active=" + info.active());
        System.out.println("available=" + info.available());
        System.out.println("capabilities=" + info.capabilities());
        if (!"mock".equals(info.active()) || !info.capabilities().contains("invert")) {
            System.exit(2);
        }
    }
}
