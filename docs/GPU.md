# GPU / 外部加速后端

## 结论

- **默认 CPU，零运行时依赖**：不启用任何额外参数时走标量实现。
- **JDK Vector 是可选内置后端**：启动加 `--add-modules jdk.incubator.vector` 才启用。
- **GPU 不随核心 jar 分发**：OpenCL/CUDA/Vulkan 需要 native 库，由用户以独立 jar 实现 `Accelerator` SPI，核心只负责选择与回退。
- GPU 后端不可用时自动回退 CPU；单个内核返回 `null` 或抛异常也只回退该内核。

这是有意设计：保证核心库在任何 JDK 上可运行，不把 native 依赖强加给不需要 GPU 的用户。

## 选择顺序

1. `-Dpixforge.accelerator=<name>` 指定后端；
2. `ServiceLoader` 加载 classpath 上的外部后端；
3. 内置 Vector 后端；
4. 标量 CPU。

外部后端按 `priority()` 从高到低排序；GPU 建议 `100+`，内置 Vector 为 `10`。

```bash
# 自动选择（默认）
java -cp app.jar com.example.Main

# 强制 GPU 后端；找不到会打警告并回退 scalar
java -Dpixforge.accelerator=opencl -cp "app.jar:gpu-backend.jar" com.example.Main

# 强制标量，便于对比
java -Dpixforge.accelerator=scalar -cp app.jar com.example.Main
```

## 已开放的内核

| 类别 | 方法 |
| --- | --- |
| 逐像素 | `grayscale` `invert` `sepia` |
| 空间滤波 | `boxBlur` `gaussianBlur` `convolve` |
| 几何 | `resize` `rotate` `perspective` |

这些方法都返回 `null` 表示“本后端不接管”。其余操作目前始终走 CPU；GPU 后端可先只实现最热的一两个内核。

## 实现一个 GPU 后端

### 1. 独立 Maven 模块

```xml
<dependency>
  <groupId>com.pixforge</groupId>
  <artifactId>pixforge</artifactId>
  <version>1.2.0</version>
</dependency>
```

不要把 native 动态库打进 pixforge 核心 jar，放在自己的后端模块里。

### 2. 实现 SPI

```java
package com.example.pixforge;

import com.pixforge.Accelerator;
import java.awt.image.BufferedImage;
import java.util.Set;

public final class OpenClAccelerator implements Accelerator {
    @Override public String name() { return "opencl"; }
    @Override public int priority() { return 100; }

    @Override
    public boolean isAvailable() {
        try {
            // 延迟加载 native 库/上下文；失败返回 false，核心会自动回退
            return OpenClContext.isUsable();
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public Set<String> capabilities() {
        return Set.of("grayscale", "invert", "gaussianBlur");
    }

    @Override
    public int[] grayscale(int[] argb) {
        return OpenClContext.grayscale(argb);   // 不支持时返回 null
    }

    @Override
    public BufferedImage gaussianBlur(BufferedImage img, double sigma) {
        return OpenClContext.gaussianBlur(img, sigma); // 不支持时返回 null
    }
}
```

### 3. 注册

`src/main/resources/META-INF/services/com.pixforge.Accelerator`：

```text
com.example.pixforge.OpenClAccelerator
```

### 4. 约束

- **线程安全**：多个线程可能同时调用；上下文/队列需要自己同步或池化。
- **不要递归**：后端实现里不要调用同名 `Pix.*`，否则会再次进入 SPI。
- **小图返回 `null`**：上传/下载和内核启动成本通常高于 CPU，建议按像素数/半径设阈值。
- **异常隔离**：核心会捕获运行异常和链接错误并回退；不要吞掉 `OutOfMemoryError`。
- **色彩/Alpha 语义**：输出必须与 CPU 路径一致；透明图按预乘 Alpha 处理。
- **结果校验**：GPU 浮点/整数差异应保持在像素级容差内。

### 5. JDK FFM 与 native 绑定

- JDK 21 的 FFM（`java.lang.foreign`）仍是 preview，需要 `--enable-preview`；JDK 22+ 已稳定。
- 可选绑定：
  - OpenCL：JOCL、LWJGL OpenCL、或 FFM 直接调用 `libOpenCL`
  - CUDA：JCuda、或 FFM 调用 `libcudart` / driver API
  - Vulkan：LWJGL Vulkan、或 FFM
- 也可以继续用 JNI；SPI 不限制技术。
- 建议后端在 `isAvailable()` 里探测设备/驱动，不要把探测失败变成类加载失败。

## 诊断

```java
Pix.AcceleratorInfo info = Pix.acceleratorInfo();
System.out.println(info.active());        // 实际选中的后端
System.out.println(info.available());     // 包含 scalar
System.out.println(info.capabilities());  // 后端声明的内核
```

`Demo`/`Showcase` 也会显示当前后端与可用列表。

## 验证 GPU 后端

1. `-Dpixforge.accelerator=<name>` 启动，确认 `Pix.acceleratorName()` 是目标后端。
2. 对同一张图分别用 `-Dpixforge.accelerator=scalar` 和 GPU 运行，比较 `psnr`/`ssim` 或逐像素差。
3. 跑 `SelfTest`，确认 GPU 返回 `null` 的内核仍能自动回退。
4. 用大图（1080p/4K）+ 大半径滤波测上传/下载成本，确认确实比 CPU 快再接默认路径。

## 当前状态

- 内置：标量、可选 Vector。
- **已提供独立后端模块**：
  - [`backends/opencl`](../backends/opencl)：JOCL，已实现 grayscale/invert/sepia
  - [`backends/vulkan`](../backends/vulkan)：LWJGL Vulkan + shaderc，已实现 grayscale/invert/sepia
  - `backends/cuda`：暂缓，原因见 [backends/README.md](../backends/README.md#cuda为什么先放一放)
- 构建/运行：

```bash
cd backends
./build.sh              # Windows: build.bat
./run-demo.sh opencl
./run-demo.sh vulkan
```

- 默认 `auto` **不会**自动选 GPU（逐像素操作上传/下载通常不划算）；显式指定后端或 `-Dpixforge.gpu.auto=true` 才启用。
- GPU 后端以 fat jar 形式提供，核心 jar 仍保持零依赖；不需要自己编译 OpenCL/Vulkan 的 DLL/SO。
- 实测建议：**OpenCL** 在 4K 高斯/卷积上比 CPU 快约 25%–35%，适合显式开启；**Vulkan** 当前每次调用重建资源，重滤波仍慢于 CPU，作为实验后端保留。
- 两个后端都已实现 `grayscale/invert/sepia/boxBlur/gaussianBlur/convolve`；透明图卷积回退 CPU。
