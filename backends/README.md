# GPU 后端

核心 `pixforge` 仍然零运行时依赖。GPU 后端是独立的可选 jar，按需放入 classpath。

## 当前模块

| 模块 | 依赖 | 状态 |
| --- | --- | --- |
| `opencl/` | JOCL（自带 JNI native） | 已实现，Windows 实测 GTX 1650 |
| `vulkan/` | LWJGL Vulkan + shaderc（Maven 提供 native） | 已实现，Windows 实测 GTX 1650 |
| `cuda/` | 暂未加入 | 先放一放，见文末 |

OpenCL/Vulkan 都实现：

- `grayscale`
- `invert`
- `sepia`
- `boxBlur`
- `gaussianBlur`
- `convolve`

其他内核返回 `null`，自动回退 CPU。卷积/高斯只接管不透明图；透明图仍走 CPU 的预乘 Alpha 管线。

## 构建

Windows：

```bat
cd backends
build.bat
```

Linux：

```bash
cd backends
chmod +x build.sh
./build.sh
```

脚本会：

1. `mvn install` 核心到本地仓库；
2. 分别构建 OpenCL/Vulkan；
3. 生成 fat jar（包含 JOCL/LWJGL native）；
4. 复制到 `backends/dist/`：

```text
pixforge-1.2.0.jar
pixforge-opencl-1.2.0-all.jar
pixforge-vulkan-1.2.0-all.jar
```

**不需要自己编译 DLL/SO**：JOCL/LWJGL 的 native 已随 Maven 依赖提供。CUDA 如果后续用 JNI 实现，才需要单独的 `nvcc`/CMake 脚本。

## 运行

```bat
:: 默认 auto：不会自动选 GPU，继续用 CPU/Vector
run-demo.bat

:: 显式 OpenCL
run-demo.bat opencl

:: 显式 Vulkan
run-demo.bat vulkan
```

Linux：

```bash
./run-demo.sh opencl
./run-demo.sh vulkan
```

也可以直接：

```bash
java -Dpixforge.accelerator=vulkan -cp "backends/dist/*:target/classes" ...
```

`-Dpixforge.accelerator=auto` 默认不启用 GPU；如果希望 auto 也考虑 GPU：

```bash
-Dpixforge.gpu.auto=true
```

## 系统要求

### OpenCL

- Windows：显卡驱动通常带 `OpenCL.dll` + 厂商 ICD
- Linux：`ocl-icd-libopencl1` + 厂商 ICD（或 POCL）
- 至少一个 `CL_DEVICE_TYPE_GPU`

### Vulkan

- Windows：现代 NVIDIA/AMD/Intel 驱动通常带 Vulkan loader/ICD
- Linux：`libvulkan1` + Mesa/厂商 ICD
- macOS：需要 MoltenVK，当前未测试

验证：

```bash
vulkaninfo --summary
clinfo
```

## 性能注意

完整数据见 [docs/BENCHMARKS.md](../docs/BENCHMARKS.md)。以下是 GTX 1650 的摘要（受机器影响）：

### 1080p

```text
              CPU       OpenCL     Vulkan
gray          4 ms      10 ms      30 ms
gauss σ=1.5   54–118 ms 50 ms      68 ms
box r=3       28–53 ms  46 ms      60 ms
convolve 5×5  66–106 ms 42 ms      57 ms
```

### 4K（3840×2160）

```text
              CPU       OpenCL     Vulkan
gauss σ=1.5   254 ms    191 ms     287 ms
box r=3       135 ms    175 ms     284 ms
convolve 5×5  229 ms    155 ms     240 ms
```

结论：

- **逐像素操作 GPU 更慢**（上传/下载占主导）。
- **OpenCL 在重滤波/卷积上更快**，4K 高斯/卷积有 25%–35% 提升。
- **Vulkan 当前每次调用重建 buffer/descriptor/command 资源，反而更慢**；作为可选实验后端保留，暂不推荐默认使用。
- 默认 `auto` 不选 GPU；要用就显式：

```bash
-Dpixforge.accelerator=opencl
```

- 透明图卷积仍走 CPU 预乘 Alpha 路径。

## 验证

```bash
# 后端自带 JUnit；没有 GPU 时自动 skip
mvn -f backends/opencl/pom.xml test
mvn -f backends/vulkan/pom.xml test
```

测试会逐像素对比 CPU 结果。

## CUDA：为什么先放一放

- **JCuda**：更新节奏和 ABI 兼容性不理想，不作为新依赖。
- **JavaCPP CUDA**：能跑，但 native 体积和构建复杂度对轻量库偏重。
- **更合适的路线**：独立 `pixforge-cuda` 模块 + JNI（CUDA Runtime）或 JDK 22+ FFM（CUDA Driver API）；需要：
  - `nvcc`/MSVC（Windows）或 CUDA Toolkit（Linux）
  - 每个平台一份 `pixforge_cuda.dll`/`.so`
  - `build-windows.bat`、`build-linux.sh`、`javac -h` 生成 JNI 头
- 这是可行的，但会引入平台 native 构建链；先保证 OpenCL/Vulkan 两个纯 Java 绑定稳定，再决定是否值得加。

如果后续要做 CUDA，建议先只实现 `grayscale/invert`，用 `cudaMemcpy` + 一个 kernel，再补高斯/卷积。
