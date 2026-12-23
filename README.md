# PixForge

纯 Java 图像处理与特征提取库：**零运行时依赖**，内置 **100+ 种图像处理与视觉算法**，所有 API 直接收发 `BufferedImage`，一行完成常用操作。覆盖点运算、滤波、边缘、形态学、阈值分割、几何透视、形状拓扑、图像特征、FAST/ORB/SIFT/SURF 关键点、标注与 Swing 预览，并预留可插拔 GPU 加速 SPI。

![算法效果](docs/images/effects.png)

![PixForge Showcase](docs/images/showcase.png)

![PixForge Studio](docs/images/demo.png)

## 环境与打包

- JDK 21+、Maven 3.8+（核心 API 可直接运行，无需额外依赖）
- 打包命令：

```bash
mvn -DskipTests=true package
```

产物：

```text
target/pixforge-<version>.jar        # 核心库（不含 demo）
target/pixforge-<version>-demo.jar   # 可直接运行的 Swing Demo
target/pixforge-<version>-sources.jar
```

运行 Demo：

```bash
java -jar target/pixforge-<version>-demo.jar
```

也可以使用脚本：`run.bat` / `./run.sh`，支持 `demo`、`jar`、`shot`、`showcase`、`test`、`build`、`clean`。

## 快速上手

> 示例只保留核心片段，实际使用时按需 `import com.pixforge.*` 及对应类。

### 基础处理

```java
import com.pixforge.Pix;
import java.awt.image.BufferedImage;

BufferedImage src = Pix.read("photo.jpg");        // JPEG 自动 EXIF 转正
BufferedImage gray = Pix.grayscale(src);
BufferedImage edges = Pix.canny(gray, 50, 150);
BufferedImage clean = Pix.sauvola(gray, 21, 0.2);
Pix.write(edges, "edges.png");
```

### 文档矫正与几何

```java
BufferedImage doc = Pix.read("scan.jpg");

// 四角顺序任意，自动排序并估算输出尺寸
BufferedImage flat = Pix.fourPointWarp(doc, corners);
BufferedImage deskewed = Pix.deskew(flat);
double angle = Pix.deskewAngle(doc);

// 缩放、旋转、Letterbox
BufferedImage thumb = Pix.fit(doc, 800, 800);
BufferedImage rotated = Pix.rotate(doc, 15, true, 0xFFFFFFFF);
Pix.Letterbox lb = Pix.letterbox(doc, 640, 640, 0xFF727272, true, 32);
```

### 常用滤镜与图像操作

```java
BufferedImage out = Pix.mosaic(src, 12);              // 马赛克
out = Pix.salt(out, 2000, 0xFFFF4040, 7);             // 加盐噪声（固定种子）
out = Pix.adjustHsv(src, 30, 20, 0);                  // 色相/饱和度/明度
out = Pix.adjustChannels(src, 30, 0, -20);            // RGB 通道偏移
out = Pix.alpha(out, 160);                            // 整体透明度
out = Pix.grayscale(src, 0.299, 0.587, 0.114);        // 自定义权重灰度
```

### 特征提取

```java
float[] vec = Features.vector(src);                   // 2788 维定长向量
float[] hog = Features.hog(src);
Features.Texture tex = Features.texture(src);         // GLCM
Features.Color color = Features.color(src);

List<Pix.Region> regions = Pix.regions(binary, 128, 20);
List<Pix.Triangle> mesh = Pix.triangulate(regions.get(0));
```

### 关键点与匹配

```java
var d1 = Sift.descriptors(img1, 1024, 500);
var d2 = Sift.descriptors(img2, 1024, 500);
List<Sift.Match> matches = Sift.match(d1, d2, 0.8);

List<Keypoints.Descriptor> orb = Keypoints.orb(src, 500, 20);
List<Keypoints.Match> orbMatches = Keypoints.match(orb, orb2, 0.75);
```

### 标注与 Swing 预览

```java
BufferedImage marked = Draw.rect(src, 10, 10, 120, 60, Color.RED, 2f);
marked = Draw.text(marked, "OCR", 20, 50,
        new Font("SansSerif", Font.BOLD, 24), Color.WHITE);

ImageViewer viewer = new ImageViewer();
viewer.setImage(marked);

PlotPanel plot = new PlotPanel(src);
plot.setHistogram(Pix.colorDiffHistogram(src), "Color Diff");
```

## 功能与算法总览

### IO 与通道

- `read(path | file | inputStream[, applyExif][, maxPixels])`、`write(...)`、`writeJpeg(..., quality)`、`copy`
- `splitChannels`、`mergeChannels`、`histogram(img[, channel])`、`colorDiffHistogram`

### 色彩与点运算

- `grayscale`、`grayscale(img, wr, wg, wb)`（比例/均值灰度）、`invert`、`sepia`
- `brightness`、`addScalar`、`contrast`、`contrastStretch`、`gamma`、`posterize`、`applyLut`
- `logTransform`、`inverseLogTransform`
- `histEqualize`、`equalizeChannels`、`clahe`（默认 8×8、clip=2）
- `alpha`、`adjustChannels`、`adjustHsv`、`salt`
- `average`（多帧平均降噪）

### 算术、混合与位运算

- `add`、`subtract`、`absDiff`、`multiply`、`divide`、`blend`、`composite(base, overlay[, opacity])`
- `bitwiseAnd`、`bitwiseOr`、`bitwiseXor`、`bitwiseNot`、`shiftLeft`、`shiftRight`

### 空间滤波

- `boxBlur`、`gaussianBlur`、`bilateral`、`medianBlur`
- `minBlur`、`maxBlur`、`modeBlur`、`mosaic`
- `convolve`、`sharpen`、`emboss`、`unsharpMask`

### 边缘检测

- `sobel`、`prewitt`、`laplacian`、`canny(img[, low, high])`

### 形态学

- `dilate`、`erode`、`open`、`close`、`morphGradient`、`topHat`、`blackHat`
- `skeletonize`（Zhang-Suen）
- 结构元素：`Shape.RECT`、`Shape.ELLIPSE`

### 阈值与分割

- `threshold`、`otsu`、`otsuThreshold`
- `adaptiveThreshold`、`sauvola`、`niblack`、`bernsen`、`adaptiveOtsu`
- `regionGrow`、`floodFill`
- `labelComponents`、`countComponents`、`components`、`regions`

### 几何与透视

- `flipHorizontal`、`flipVertical`、`rotate90`、`rotate180`、`rotate270`、`transpose`
- `rotate(img, degrees[, expand[, backgroundRgb]])`、`deskew`、`deskewAngle`
- `resize(img, w, h[, Interpolation])`、`fit`、`letterbox`
- `crop`、`pad`、`translate`、`affine`、`perspective`、`fourPointWarp`
- 插值：`NEAREST`、`BILINEAR`、`AREA`、`BICUBIC`、`LANCZOS`

### 形状与拓扑

- `convexHull`、`simplify`、`simplifyContour`
- `triangulate(List<Point>)`、`triangulate(Region)`（孔洞桥接 + 耳切）
- `delaunay`（Bowyer-Watson）
- Records：`Point`、`Rect`、`Component`、`Contour`、`Region`、`Triangle`、`Letterbox`

### 特征提取（`Features`）

- `hog`、`lbp`、`lbpUniform`
- `rgbHistogram`、`hsvHistogram`、`grayHistogram`、`histogramStats`
- `texture`（GLCM）、`color`、`shape` / `shapes`
- `statistical` / `statisticalVector`、`gradient` / `gradientVector` / `orientationHistogram`
- `frequency` / `frequencyVector` / `frequencySpectrum` / `radialSpectrum`
- `wavelet` / `waveletVector`
- 统一入口：`extract`、`extractAll`、`spatialPyramid`、`vector`（2788 维）
- 距离：`distance`，支持 `L1`、`L2`、`COSINE`、`CHI_SQUARE`、`INTERSECTION`
- `FeatureType`：`STATISTICAL`(9)、`TEXTURE`(5)、`SHAPE`(8)、`COLOR`(16)、`FREQUENCY`(6)、`WAVELET`(24)、`GRADIENT`(13)、`HISTOGRAM`(64)

### 关键点与描述子

- `Keypoints.fast`、`Keypoints.orb`、`Keypoints.match`、`Keypoints.hamming`（FAST-9 + 256 bit ORB）
- `Sift.detect`、`Sift.descriptors`、`Sift.match`、`Sift.distance`（128 维）
- `Surf.detect`、`Surf.descriptors`、`Surf.match`、`Surf.distance`（64 维）

### 标注、UI 与指标

- `Draw.text`、`textWrapped`、`rect`、`fillRect`、`circle`、`line`、`polygon`、`image`
- `ImageViewer`（缩放/平移/ROI 框选）、`PlotPanel`（直方图/特征序列预览）
- `psnr`、`ssim`

### 加速 SPI

- `Accelerator` 接口：`grayscale`、`invert`、`sepia`、`boxBlur`、`gaussianBlur`、`convolve`、`resize`、`rotate`、`perspective`
- `vectorEnabled`、`acceleratorName`、`accelerators`、`acceleratorCapabilities`、`acceleratorInfo`
- 选择后端：`-Dpixforge.accelerator=auto|scalar|vector|<name>`
- 内置 Vector 后端，外部后端通过 `META-INF/services/com.pixforge.Accelerator` 注册；OpenCL/Vulkan 参考 `backends/`

## 文档

- [API 参考](docs/API.md)
- [算法说明](docs/ALGORITHMS.md)
- [架构与扩展](docs/ARCHITECTURE.md)
- [性能参考](docs/PERFORMANCE.md) / [实测基准](docs/BENCHMARKS.md)
- [GPU / 加速后端](docs/GPU.md)
- [生产使用评估](docs/PRODUCTION.md)
- [开源发布清单](docs/PUBLISHING.md)
- [贡献指南](CONTRIBUTING.md)
- [变更记录](CHANGELOG.md)
- [算法来源说明](NOTICE.md)

## 构建与测试

```bash
mvn test          # JUnit + 78 项自检 + JaCoCo 报告
mvn verify        # test + 覆盖率门槛(≥70%) + Checkstyle + SpotBugs
mvn javadoc:javadoc
```

自检覆盖算法正确性、差分与破坏性测试、Alpha/透明图管线、几何恒等、fuzz、并发、IO 稳定性以及 1080p 性能冒烟；支持标量与 Vector 两条路径。

## License

Apache License 2.0，见 [LICENSE](LICENSE)。算法来源与致谢见 [NOTICE.md](NOTICE.md)。
