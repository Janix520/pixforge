package com.pixforge;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 独立 JVM 验证 ServiceLoader 外部后端选择，避免静态初始化互相污染。 */
class AcceleratorSpiTest {

    @Test
    void externalBackendIsSelectedFromServiceLoader() throws Exception {
        String java = System.getProperty("java.home") + "/bin/java";
        String classpath = System.getProperty("java.class.path");
        Process process = new ProcessBuilder(java,
                "-Dpixforge.test.mock=true",
                "-Dpixforge.accelerator=mock",
                "-cp", classpath,
                "com.pixforge.AcceleratorProbe")
                .redirectErrorStream(true)
                .start();
        String output;
        try (var in = process.getInputStream()) {
            output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "probe timeout");
        assertEquals(0, process.exitValue(), output);
        assertTrue(output.contains("active=mock"), output);
        assertTrue(output.contains("capabilities=[invert]"), output);
    }
}
