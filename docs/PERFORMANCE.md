# 性能参考

完整毫秒数据（CPU/OpenCL/Vulkan、1080p/4K、编码、特征、内存）见 [BENCHMARKS.md](BENCHMARKS.md)。

测试环境：Windows 11、JDK 21.0.8（Microsoft Build）、单机 CPU，图像 1920×1080。
所有数字为自检中预热后的单次结果，实际受 CPU、内存带宽、JIT、后台负载影响。

复现：

```bash
mvn -q test-compile
java -cp "target/classes;target/test-classes" com.pixforge.SelfTest
java --add-modules jdk.incubator.vector -cp "target/classes;target/test-classes" com.pixforge.SelfTest
```

## 图像处理（预热后）

| 操作 | 耗时 |
| --- | --- |
| 灰度 / 反色 | 4–6 ms |
| 均值模糊 r=2 | 25–35 ms |
| 高斯模糊 σ=1.5 | 50–65 ms |
| 中值滤波 r=1 | 23–30 ms |
| 双边滤波 r=2 | 200–300 ms |
| Sobel | 17–25 ms |
| Otsu 二值化 | 16–25 ms |
| 缩放（默认双线性/AREA） | 4–7 ms |
| 缩放 BICUBIC（1080p→960×540） | 160–220 ms |
| 缩放 LANCZOS（1080p→960×540） | 250–330 ms |
| 透视变换 | 15–25 ms |
| 文档纠偏 | 45–140 ms（320px 缩略图角度搜索） |

实现要点：

- 整形/浮点数组直接操作，避免逐像素 `getRGB/setRGB`。
- 卷积/模糊/几何按行或列并行。
- 均值可分离 O(n)；高斯可分离 O(n·k)；中值滑动直方图 O(n·窗口边长)。
- 透明图走预乘 Alpha float 管线，约比不透明图慢 1.5–3×。

## 特征（1080p，预热后）

| 特征 | 耗时 |
| --- | --- |
| LBP(8,1) | 33–44 ms |
| HOG(8,9) | 108–157 ms |
| RGB 直方图(8³) | 16–34 ms |
| HSV 直方图(16×4×4) | 53–76 ms |
| GLCM(32 级, 4 方向) | 94–105 ms |
| 定长 vector(2788) | 76–125 ms |
| Statistical | 21–43 ms |
| Gradient(9 bin) | 46–81 ms |
| FFT 频域(128×128) | 6–14 ms |
| Haar 小波(2 层) | 4–6 ms |
| `extractAll` 八类（并行） | 218–235 ms |
| SIFT 检测 + 描述子 | 90–100 ms |
| SURF 检测 + 描述子 | 600–800 ms |

`extractAll` 使用 `parallel` 并行八类特征；如果在线服务只需要某一类，直接调用对应方法更省。
SIFT/SURF 默认先把长边缩到 1024；SURF 的主要开销在 4 octave × 4 层盒式 Hessian。

## 编码 / 解码（1920×1080 RGB，内存流）

| 格式 | 编码 | 解码 | 大小 |
| --- | --- | --- | --- |
| PNG | 500–560 ms | 190–210 ms | 约 5.0 MB |
| JPEG q=85 | 160–190 ms | 45–55 ms | 约 0.48 MB |
| BMP | 110–130 ms | 70–80 ms | 约 6.2 MB |

数字包含 `ByteArrayOutputStream` 内存拷贝，实际落盘还会受磁盘影响。大图并发上传/转码时建议限制解码像素与并发数。

## 4K（3840×2160，512 MB 堆）

| 操作 | 耗时 |
| --- | --- |
| 灰度 | 70–90 ms |
| 高斯模糊 σ=1.5 | 500–600 ms |
| LANCZOS 缩放到 1920×1080 | 700–850 ms |
| 双边滤波 r=2 | 700–850 ms |
| PNG 编码 | 1.5–1.8 s |
| PNG 解码 | 0.7–0.8 s |

4K 透明图双边滤波会同时持有 4 个 float 平面，峰值内存较高；容器内建议 512 MB 以上或先缩放。`SelfTest` 在 `-Xmx256m` 下 1080p 全量通过。

## Vector API

JDK 21 Vector API 为 incubator 模块，内置后端只在运行时带
`--add-modules jdk.incubator.vector` 时启用。简单循环会被 C2 自动向量化，
因此灰度/反色显式 Vector 与标量接近；Sepia 等 9 次乘加内核约 2.5× 提升。

```bash
java --add-modules jdk.incubator.vector -cp target/classes com.pixforge.demo.Demo
java -Dpixforge.accelerator=scalar -cp target/classes com.pixforge.demo.Demo
```

GPU/OpenCL/CUDA/Vulkan 后端通过 `Accelerator` SPI 接入，详见 `docs/ARCHITECTURE.md`。
GPU 上传/下载有固定成本，建议后端对“小图/低计算密度”操作返回 `null` 回退 CPU。

## GPU 后端实测（可选）

GTX 1650，4K（3840×2160）：

| 操作 | CPU | OpenCL | Vulkan |
| --- | --- | --- | --- |
| 高斯 σ=1.5 | 237 ms | 159 ms | 241 ms |
| 卷积 5×5 | 178 ms | 143 ms | 238 ms |
| 均值 r=3 | 129 ms | 160 ms | 233 ms |

- 逐像素灰度/反色：CPU 约 4 ms，OpenCL 约 10 ms，Vulkan 约 30 ms。
- OpenCL 在 4K 高斯/卷积上有优势；Vulkan 当前每次调用重建资源，重滤波仍慢于 CPU。
- 默认 `auto` 不选 GPU；需要时显式 `-Dpixforge.accelerator=opencl`。
- 构建与运行见 `backends/README.md`。
