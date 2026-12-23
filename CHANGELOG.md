# Changelog

## 未发布

### 新增算法

- 移植 ImageAlgorithm 中缺失的算法：
  - `Pix.mosaic(img, blockSize)` 马赛克（块内平均色，含 Alpha）。
  - `Pix.salt(img, count, rgb[, seed])` 加盐噪声（可选固定种子）。
  - `Pix.alpha(img, alpha)` 整体透明度设置。
  - `Pix.adjustChannels(img, dr, dg, db)` RGB 三通道偏移。
  - `Pix.adjustHsv(img, dh, ds, dv)` 色相/饱和度/明度调整。
  - `Pix.grayscale(img, wr, wg, wb)` 自定义权重灰度。
  - `Pix.colorDiffHistogram(img)` 局部色差直方图（8 邻域 RGB 最大通道差）。
- Demo 与 Showcase 补充上述操作入口，分析菜单新增“色差分布”预览。
- 打包拆分：`pixforge-<version>.jar` 核心库（排除 demo），新增 `pixforge-<version>-demo.jar` 可直接 `java -jar` 运行。
- README 重写为简洁版，补全 API/算法总览、使用片段与算法效果截图。
- 自检增至 78 项，覆盖新算法、空输入与非法参数。

## 1.2.0 — 2026-12-09

### 图像质量

- `Interpolation` 新增 `BICUBIC`、`LANCZOS`；缩小场景按比例扩大核半径以抗混叠。
- 缩放/旋转/仿射/透视全部改为预乘 Alpha 重采样，透明边缘不再串色；AREA 同步修正。
- 新增 `Pix.bilateral` 双边滤波（空间 + 颜色联合加权，预乘 Alpha）。
- 新增 `Pix.composite` source-over Alpha 合成（支持额外 opacity）。
- 透明图几何边界修正：`translate`/`affine`/`perspective`/默认 `rotate` 在透明源图上使用透明背景，不再变成不透明黑边。
- Demo 特征预览改为下拉选择，覆盖八类特征 + HOG/LBP/LBP 统一模式；Showcase 每类特征单独出图。

### 健壮性

- `Pix.read(path, applyExif, maxPixels)`：先读文件头限制总像素，缓解不可信图片的解压炸弹。
- 新增 `Pix.read(InputStream)` / `Pix.write(img, format, OutputStream)`，便于内存/网络流处理。
- `Pix.write`/`writeJpeg` 自动创建父目录，JPEG writer 缺失时给出明确错误。
- EXIF 只读前 1 MB 文件头，不再为读取 Orientation 把整张 JPEG 读入内存。
- 几何 API 对尺寸溢出、超大 padding/crop 做显式校验；`Pixels` 校验缓冲尺寸。
- `Keypoints`/`Sift`/`Surf` 对阈值、ratio、maxSize 做有限性与范围校验。
- 加速后端只隔离运行时异常和链接错误，不再吞掉 OOM 等 VM 错误。

### 修复

- `Pixels.of` 对 `TYPE_INT_RGB` 补齐不透明 Alpha，修复自建 RGB 图被当成全透明的问题；支持 `getSubimage` 共享 DataBuffer 的子图。
- Delaunay 去重改用精确点比较，修复整数坐标哈希碰撞静默丢点。
- `inverseLogTransform` 与 `logTransform` 成对，修复 base≠e 时严重过曝。
- `shiftLeft` 用 long 中间值，修复 places≥24 溢出。
- 形态学在透明图上走预乘 Alpha 四平面，透明像素 RGB 不再污染结果。
- SIFT response 取绝对值，暗斑不再被截断丢弃；修正 octave≥1 重复高斯模糊导致的尺度偏差。
- FAST 关键点坐标改为整数像素中心，ORB 描述子采样不再偏 0.5px。
- EXIF 解析支持 0xFF 填充字节；读取时按内容识别 JPEG，无扩展名文件也能转正。
- `adaptiveThreshold`/`sauvola`/`niblack` 的环形缓冲按图像高度裁剪，超大窗口不再 OOM。
- 滤波/形态学/阈值/特征分箱增加上限或图像尺寸钳制，避免超大参数挂死/OOM。
- 透明图 `translate`/`affine`/`perspective`/默认 `rotate` 使用透明背景，不再产生不透明黑边。
- `average(null, ...)`、`convolve(null, ...)`、除零 divisor 等改为明确 `IllegalArgumentException`。
- `Draw.textWrapped` 校验 `maxWidth`；`ImageViewer` fit 支持极端长宽比，ROI 不再越界。
- 修正 BICUBIC/LANCZOS 缩放核的尺寸因子（缩小抗混叠、放大不糊）；补阶跃/细线回归。
- 修正耳切三角剖分把共线点漏判为阻塞、以及对退化剩余多边形强行 fan 导致重叠三角形。
- `Features.gradient` 的 orientation/coherence 改用强梯度能量归一化；`Features.color` hue 按饱和度加权。
- `ImageViewer` ROI 宽度补 1 像素，拖拽到右下边缘不再少一行一列。
- `Keypoints.fast` 阈值 >255 直接返回空；支持 maxFeatures 有界优先队列，ORB 峰值内存受控。
- `Features.lbp` 小图特例改为 255，与通用路径/文档一致。
- `brightness`/`addScalar` 使用 long 饱和，修复极端 delta 溢出变黑。
- 方形形态学改为可分离行/列单调队列 O(n)，大半径不再生成 r² 偏移；椭圆半径限制 16。
- 中值/众数/双边滤波限制半径，避免窗口面积溢出/挂死；min/max 滤波改为可分离实现。
- CLAHE tiles 上限 64、tile 索引预计算，避免 LUT OOM 和逐像素线性扫描。
- `components` 在收集边界前先按 minSize 过滤，降低噪点图内存/GC。
- HOG 限制 cell/输出规模，避免合法参数 OOM。
- `writeJpeg(OutputStream)` 关闭内部 ImageOutputStream（不关闭调用方流）；不透明图不再无条件整图复制。
- Demo 打开/保存改到 SwingWorker，不再阻塞 EDT；关于对话框版本改为 1.2.0。

### 加速 / GPU

- `Accelerator` 增加 `capabilities()`，内置 Vector 声明 grayscale/invert/sepia。
- 新增 `Pix.acceleratorInfo()` / `acceleratorCapabilities()`，便于确认实际选中的后端。
- 新增外部 ServiceLoader 后端的独立 JVM 测试；新增 `docs/GPU.md`（OpenCL/CUDA/Vulkan/FFM 接入模板、回退规则、验证方法）。
- 核心仍不打包任何 native 依赖，GPU 后端以独立 jar 注册。
- 新增 `backends/opencl`（JOCL）与 `backends/vulkan`（LWJGL + shaderc）两个独立后端，已实现 grayscale/invert/sepia/boxBlur/gaussianBlur/convolve，并在 Windows GTX 1650 上逐像素对比 CPU 通过。
- 实测：OpenCL 在 4K 高斯/卷积上比 CPU 快约 25%–35%；逐像素操作和 Vulkan 当前实现仍慢于 CPU，因此 GPU 仅显式开启。
- 新增 `docs/BENCHMARKS.md`，记录 CPU/OpenCL/Vulkan 在 1080p/4K 下的逐操作毫秒、编码、特征和内存数据。
- 新增 `backends/build.bat`、`build.sh`、`run-demo.bat`、`run-demo.sh` 与 fat jar；默认 `auto` 不自动选 GPU，需显式指定或 `-Dpixforge.gpu.auto=true`。
- CUDA 暂缓：放弃 JCuda（维护/ABI）与重量级 JavaCPP，预留 JNI/FFM 独立模块路线。

### 工程化

- 引入 JUnit 5 + Surefire：`mvn test` 通过 JUnit 包装器运行完整 74 项自检，并执行独立 API 测试。
- 引入 JaCoCo：`mvn verify` 生成覆盖率报告并强制指令覆盖率 ≥ 70%（当前约 76%）。
- 引入 SpotBugs（effort=Max, threshold=Medium）与 Checkstyle：`mvn verify` 零告警；公开 record 的数组暴露告警按性能取舍排除并注明。
- 新增 golden-image 回归：文档 Otsu 管线、旋转 + LANCZOS 管线与仓库基准图逐像素比较。
- 新增编码稳定性测试：12 种 `BufferedImage` 类型、PNG/JPEG/BMP/GIF/TIFF/WBMP 往返、progressive JPEG、动画 GIF 首帧、损坏/截断/随机输入、无扩展名 JPEG、Unicode 路径、并发读写、1920×1080 编解码性能。
- 双边滤波颜色距离改用查找表，1080p r=2 约从 300ms 降到 215ms；`extractAll` 超过 4MP 自动串行降低峰值内存。
- jar manifest 增加 `Automatic-Module-Name`、实现标题/版本。
- 增加 Maven Enforcer 校验 JDK 21+/Maven 3.8+。
- 自检增至 74 项（新增 BICUBIC/LANCZOS、Alpha 几何、双边滤波、Alpha 合成、回归修复、像素限制读取等）。

## 1.1.0 — 2026-12-09

### 图像处理

- 新增 `letterbox`（比例/内边距/stride 返回）、`writeJpeg` 质量参数、多帧 `average`、分通道 `equalizeChannels`。
- 新增 `Draw` 标注（文字/换行文字/矩形/圆/线/多边形/图片叠加）。
- 新增 PSNR/SSIM、Douglas-Peucker 轮廓简化。
- 新增 `ImageViewer`（缩放/平移/ROI 框选/像素提示）与 `PlotPanel`（RGB 直方图/特征序列）。
- 透明图空间滤波改为预乘 Alpha 管线。
- JPEG 读取自动应用 EXIF Orientation(1..8)。

### 几何/拓扑

- `regions`：像素边界轮廓、孔洞、凸包、净面积、最小外接矩形。
- `convexHull`、`simplify`、`simplifyContour`。
- `triangulate`（简单多边形耳切、区域孔洞桥接）、`delaunay`。
- `clahe`、`skeletonize`。

### 特征

- `STATISTICAL` / `TEXTURE` / `SHAPE` / `COLOR` / `FREQUENCY` / `WAVELET` / `GRADIENT` / `HISTOGRAM` 八类。
- HOG、LBP（通用圆形/统一模式）、RGB/HSV 直方图、GLCM、颜色/形状统计、FFT、Haar。
- 定长 2788 维 `vector`、`extract`/`extractAll`、L1/L2/Cosine/Chi-square/Intersection 距离。
- 空间金字塔 `spatialPyramid`（1×1/2×2/4×4，加权拼接）。

### 关键点

- `Keypoints`：FAST-9 + 3×3 NMS、强度质心方向、旋转 BRIEF/ORB（256 bit）、Hamming、Lowe ratio。
- `Sift`：高斯/DoG 金字塔、亚像素极值定位、36 bin 方向、128 维描述子与匹配。
- `Surf`：积分图、盒式 Hessian、Haar 方向、64 维描述子与匹配。

### 性能/架构

- 均值/高斯模糊列并行；HOG 去装箱；`extractAll` 并行。
- 加速层改为公共 `Accelerator` SPI，支持 ServiceLoader 扩展 OpenCL/CUDA/Vulkan。
- 自检增至 69 项（含差分/fuzz/并发/性能/UI 离屏渲染、SIFT/SURF 平移匹配）。

## 1.0.0 — 初始版本

- 点运算/滤波/边缘/形态学/阈值/几何/IO。
- 透视、四角矫正、Canny、Otsu/Sauvola/Niblack/Bernsen。
- Vector API 可选加速、Swing Demo、Showcase。
