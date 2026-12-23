# PixForge API 参考

所有图像算法默认 **返回新图、不修改入参**；`null` 入参通常返回 `null` 或空集合。内部统一使用 ARGB `int[]`，不透明图输出 `TYPE_INT_RGB`，含透明像素输出 `TYPE_INT_ARGB`。

## 入口

| 类 | 用途 |
| --- | --- |
| `com.pixforge.Pix` | 图像处理主入口（静态方法） |
| `com.pixforge.Features` | 图像特征提取 |
| `com.pixforge.Keypoints` | FAST/ORB 关键点与二进制描述子 |
| `com.pixforge.Sift` | SIFT 关键点与 128 维描述子 |
| `com.pixforge.Surf` | SURF 关键点与 64 维描述子 |
| `com.pixforge.Draw` | 文字/图形标注 |
| `com.pixforge.Metrics`（内部） | PSNR / SSIM，经 `Pix` 暴露 |
| `com.pixforge.Accelerator` | 加速后端 SPI |
| `com.pixforge.ui.ImageViewer` | Swing 图像查看器 |
| `com.pixforge.ui.PlotPanel` | 直方图/序列绘图面板 |

---

## Pix

### IO 与工具

```java
BufferedImage read(String path)                  // JPEG 自动 EXIF 转正
BufferedImage read(String path, boolean applyExif)
BufferedImage read(File file)
BufferedImage read(File file, boolean applyExif)
BufferedImage read(String path, boolean applyExif, long maxPixels)
BufferedImage read(File file, boolean applyExif, long maxPixels) // maxPixels<=0 不限制
BufferedImage read(InputStream in)              // 流式读取，不处理 EXIF
BufferedImage read(InputStream in, boolean applyExif)
BufferedImage read(InputStream in, boolean applyExif, long maxBytes, long maxPixels)
void write(BufferedImage img, String path)       // 自动创建父目录
void write(BufferedImage img, File file)
void write(BufferedImage img, String format, OutputStream out) // 调用方关闭流
void writeJpeg(BufferedImage img, String path, int quality) // 0..100
void writeJpeg(BufferedImage img, File file, int quality)
void writeJpeg(BufferedImage img, OutputStream out, int quality) // 调用方关闭流
BufferedImage copy(BufferedImage img)
int[] histogram(BufferedImage img)               // 灰度 256 bins
int[] histogram(BufferedImage img, int channel)  // 0=R,1=G,2=B
int[] colorDiffHistogram(BufferedImage img)      // 局部色差直方图 256 bins
boolean vectorEnabled()
Pix.AcceleratorInfo acceleratorInfo()      // active/vector/available/capabilities
Set<String> acceleratorCapabilities()
String acceleratorName()
List<String> accelerators()
```

### 色彩 / 点运算

```java
grayscale, invert, sepia
grayscale(img, double wr, double wg, double wb)   // 自定义权重，结果裁剪 0..255
alpha(img, int alpha)                 // 设置整体透明度 0..255，保留 RGB
adjustChannels(img, int dr, int dg, int db)       // RGB 通道偏移并裁剪
adjustHsv(img, double dh, double ds, double dv)   // dh 色相度；ds/dv 百分点(100=+1.0)
salt(img, int count, int rgb[, long seed])        // 加盐噪声，指定 ARGB 像素色
brightness(img, int delta)
contrast(img, double factor)
gamma(img, double gamma)
posterize(img, int levels)          // 2..256
applyLut(img, int[] lut)            // 至少 256 项
logTransform(img, double base)
inverseLogTransform(img, double base)
histEqualize(img)                   // 灰度
equalizeChannels(img)               // 分通道 AutoBalance
clahe(img)                          // 8×8, clip 2.0
clahe(img, int tilesX, int tilesY, double clipLimit)
contrastStretch(img)                // 灰度
```

### 算术 / 混合 / 位运算

```java
add, subtract, absDiff, multiply, divide, blend(a,b,alpha)
composite(base, overlay[, opacity])   // source-over Alpha 合成
addScalar(img,delta)
```

特征/描述子布局版本：

```java
Features.FEATURE_VERSION      // 1
Keypoints.DESCRIPTOR_VERSION  // 1
Sift.DESCRIPTOR_VERSION       // 1
Surf.DESCRIPTOR_VERSION       // 1
```
bitwiseAnd, bitwiseOr, bitwiseXor, bitwiseNot
shiftLeft(img,places), shiftRight(img,places)
average(BufferedImage... images)    // 同尺寸多帧平均
```

### 空间滤波

```java
boxBlur(img, int radius)
gaussianBlur(img, double sigma)
bilateral(img[, int radius, double sigmaSpace, double sigmaRange]) // 默认 3 / 2.0 / 25
medianBlur(img, int radius)
minBlur(img, int radius), maxBlur(img, int radius), modeBlur(img, int radius)
mosaic(img, int blockSize)            // blockSize×blockSize 块内平均色
convolve(img, float[] kernel, int size)
convolve(img, float[] kernel, int size, double divisor, double bias)
sharpen(img, float amount)
unsharpMask(img, double sigma, double amount)
emboss(img)
```

透明图自动走预乘 Alpha 管线。

### 边缘

```java
sobel(img), prewitt(img), laplacian(img)
canny(img)
canny(img, double low, double high)
```

### 形态学

```java
dilate(img, int radius[, Shape shape])
erode(img, int radius[, Shape shape])
open(img, radius), close(img, radius)
morphGradient(img, radius), topHat(img, radius), blackHat(img, radius)
skeletonize(img)                    // Zhang-Suen，前景灰度 <=128
```

`Pix.Shape`：`RECT` / `ELLIPSE`。

### 阈值 / 分割

```java
threshold(img, int threshold)       // <= threshold 为黑
otsu(img), otsuThreshold(img)
adaptiveThreshold(img, int windowSize, double c)
sauvola(img, int windowSize, double k)
niblack(img, int windowSize, double k)
bernsen(img, int windowSize, double weight, int minContrast)
adaptiveOtsu(img, int windowSize)
regionGrow(img, seedX, seedY, int tolerance)
floodFill(img, seedX, seedY, int rgb, int tolerance)
labelComponents(img[, threshold, minSize])
countComponents(img[, threshold, minSize])
components(img[, threshold, minSize])  // List<Component>
regions(img[, threshold, minSize])    // List<Region>，含孔洞/凸包
```

### 几何

```java
flipHorizontal, flipVertical
rotate90, rotate180, rotate270, transpose
rotate(img, degrees)
rotate(img, degrees, boolean expand)
rotate(img, degrees, boolean expand, int backgroundRgb)
resize(img, width, height)
resize(img, width, height, Interpolation mode) // NEAREST/BILINEAR/AREA/BICUBIC/LANCZOS
fit(img, maxWidth, maxHeight)       // 只缩小
letterbox(img, width, height[, backgroundRgb, scaleUp, stride])
crop(img, x, y, width, height)
pad(img, padding, backgroundRgb)
translate(img, dx, dy)
translate(img, dx, dy, backgroundRgb)   // 透明源图默认透明背景
affine(img, double[] m)             // {a,b,c,d,e,f} 正映射
perspective(img, srcQuad, dstQuad[, outW, outH])
fourPointWarp(img, corners[, outW, outH])
deskewAngle(img)
deskew(img)
simplify(List<Point> polyline, double epsilon)
simplifyContour(List<Point> contour, double epsilon)
psnr(a, b)
ssim(a, b)
```

### 轮廓 / 三角剖分

```java
List<Point> convexHull(List<Point> points)
List<Triangle> triangulate(List<Point> polygon)
List<Triangle> triangulate(Region region)   // 孔洞桥接 + 耳切
List<Triangle> delaunay(List<Point> points) // Bowyer-Watson
```

### Records

```java
record Rect(double centerX, double centerY, double width, double height, double angleDegrees)
record Component(int x, int y, int width, int height, int area, Rect minRect)
record Point(double x, double y)
record Triangle(Point a, Point b, Point c)
record Contour(List<Point> points, double area)
record Region(List<Point> outline, List<Point> hull, List<Contour> holes,
              double area, double netArea, Rect minRect)
record Letterbox(BufferedImage image, double ratio, int padX, int padY)
```

---

## Features

```java
enum FeatureType {
    STATISTICAL, TEXTURE, SHAPE, COLOR, FREQUENCY, WAVELET, GRADIENT, HISTOGRAM
}
```

| 类别 | 方法 | `extract` 长度 |
| --- | --- | --- |
| STATISTICAL | `statistical`, `statisticalVector` | 9 |
| TEXTURE | `texture`（GLCM） | 5 |
| SHAPE | `shape(Region)`, `shapes(img,threshold,minSize)`, `shapeVector` | 8 |
| COLOR | `color`, `colorVector` | 16 |
| FREQUENCY | `frequency`, `frequencySpectrum`, `radialSpectrum` | 6 |
| WAVELET | `wavelet`, `waveletVector` | 24 |
| GRADIENT | `gradient`, `gradientVector`, `orientationHistogram` | 13 |
| HISTOGRAM | `grayHistogram`, `histogramStats` | 64 |

其它：

```java
float[] hog(img[, cellSize, bins])
float[] lbp(img[, radius, points])
float[] lbpUniform(img[, radius, points])     // P=8 -> 59 bins
double distance(a, b, Distance)               // 特征/直方图距离
float[] rgbHistogram(img[, binsPerChannel])   // 默认 8^3
float[] hsvHistogram(img[, h, s, v])          // 默认 16×4×4
float[] vector(img)                            // 2788 维
float[] extract(img, FeatureType)
Map<FeatureType, float[]> extractAll(img)      // 八类并行；>4MP 自动串行以省内存
float[] spatialPyramid(img, type[, levels])    // 1×1/2×2/4×4，默认 3 层
double distance(float[] a, float[] b, Distance metric)
enum Distance { L1, L2, COSINE, CHI_SQUARE, INTERSECTION }
```

`lbpUniform` 返回 `uniformPatterns + 1` 个 bin；P=8 时为 58+1=59。

Records：

```java
record Statistical(double mean, double std, double variance, double skewness,
                   double kurtosis, int min, int max, double median, double entropy)
record Texture(double energy, double contrast, double correlation,
               double homogeneity, double entropy)
record Color(double[] meanRGB, double[] stdRGB, double[] skewnessRGB,
             double[] kurtosisRGB, double meanHue, double meanSaturation,
             double meanValue, double colorVariance)
record Shape(int x, int y, int width, int height, double area, double perimeter,
             double compactness, double aspectRatio, double circularity,
             double eccentricity, double solidity, double extent)
record Frequency(double lowRatio, double midRatio, double highRatio,
                 double entropy, double meanLogMagnitude, double stdLogMagnitude)
record Wavelet(double[] energy, double[] entropy, double[] std)
record Gradient(double meanMagnitude, double stdMagnitude, double edgeDensity,
                double coherence, float[] orientation)
record HistogramStats(double entropy, double uniformity, double mean, double std)
```

`vector` 布局：64×64 HOG(1764) + LBP(256) + RGB(512) + HSV(256) = **2788**。

`spatialPyramid` 对每层网格的每个 cell 调用 `extract`，按 `0.5^(levels-1-l)` 归一化权重拼接；返回长度为 `cellLen × (1 + 4 + 16 + …)`，`levels` 取 1..4。

---

## Keypoints（FAST/ORB）

```java
List<Keypoints.KeyPoint> fast(img[, threshold])   // 默认 threshold=20，含 3×3 NMS
List<Keypoints.Descriptor> orb(img[, maxFeatures[, fastThreshold]]) // 默认 500/20，描述子 4 个 long = 256 bit
List<Keypoints.Match> match(query, train[, ratio]) // 默认 Lowe ratio=0.75
int hamming(long[] a, long[] b)
```

Records：

```java
record KeyPoint(double x, double y, double angle, double response, int octave)
record Descriptor(KeyPoint keyPoint, long[] bits)   // bits.length == 4
record Match(int queryIndex, int trainIndex, int distance)
```

FAST 使用 16 点圆周、连续 9 点亮/暗判定；方向为半径 7 的强度质心；BRIEF 采样对固定种子、按方向旋转。`ratio<=0` 时只保留最近邻。

## SIFT

```java
List<Sift.KeyPoint> detect(img[, maxSize, contrastThreshold, edgeThreshold])
List<Sift.Descriptor> descriptors(img[, maxSize, maxFeatures])
List<Sift.Match> match(query, train[, ratio])
double distance(float[] a, float[] b)
```

默认 `maxSize=1024`、`contrastThreshold=0.01`、`edgeThreshold=10`、`maxFeatures=1000`、`ratio=0.8`。短边 < 256 时先放大 2 倍。描述子 128 维，L2 归一化后按 0.2 截断再归一化。

```java
record KeyPoint(double x, double y, double scale, double angle, double response, int octave)
record Descriptor(KeyPoint keyPoint, float[] vector) // length == 128
record Match(int queryIndex, int trainIndex, double distance)
```

## SURF

```java
List<Surf.KeyPoint> detect(img[, maxSize[, hessianThreshold]])
List<Surf.Descriptor> descriptors(img[, maxSize, maxFeatures[, hessianThreshold]])
List<Surf.Match> match(query, train[, ratio])
double distance(float[] a, float[] b)
```

默认 `maxSize=1024`、`maxFeatures=800`、`ratio=0.8`、`hessianThreshold=5e-4`；4 个 octave × 4 层。描述子 64 维（4×4 子区域 × `sum dx/dy/|dx|/|dy|`），L2 归一化。不做亚像素插值。

```java
record KeyPoint(double x, double y, double scale, double angle, double response, int octave)
record Descriptor(KeyPoint keyPoint, float[] vector) // length == 64
record Match(int queryIndex, int trainIndex, double distance)
```

---

## Draw

```java
text(img, text, x, y, font, color)
textWrapped(img, text, x, y, maxWidth, lineHeight, font, color) // 自动换行
rect(img, x, y, w, h, color[, strokeWidth])
fillRect(img, x, y, w, h, color)
circle(img, cx, cy, radius, color, fill)
line(img, x1, y1, x2, y2, color, strokeWidth)
polygon(img, List<Point> points, color, fill)
image(base, overlay, x, y)
image(base, overlay, x, y, w, h)
```

## Swing / UI

```java
ImageViewer viewer = new ImageViewer();
viewer.setImage(img);
viewer.setZoom(2); viewer.resetView();
viewer.setSelection(new Rectangle(x,y,w,h));
viewer.setSelectionListener(r -> ...);   // Shift+拖拽框选
viewer.getSelection(); viewer.clearSelection();
```

```java
PlotPanel plot = new PlotPanel(img);     // RGB 直方图
plot.setHistogram(int[] bins, "Gray");
plot.setSeries(double[] values, "Feature");
plot.setTitle("...");
```

## 加速 SPI

```java
public interface Accelerator {
    String name();
    default int priority() { return 0; }
    default boolean isAvailable() { return true; }
    // point kernels: return null = unsupported
    default int[] grayscale(int[] argb) { return null; }
    default int[] invert(int[] argb) { return null; }
    default int[] sepia(int[] argb) { return null; }
    // whole-image kernels: return null = unsupported
    default BufferedImage boxBlur(BufferedImage img, int radius) { return null; }
    default BufferedImage gaussianBlur(BufferedImage img, double sigma) { return null; }
    default BufferedImage convolve(BufferedImage img, float[] k, int size,
                                   double divisor, double bias) { return null; }
    default BufferedImage resize(BufferedImage img, int w, int h, Pix.Interpolation mode) { return null; }
    default BufferedImage rotate(BufferedImage img, double deg, boolean expand, int bg) { return null; }
    default BufferedImage perspective(BufferedImage img, double[] src, double[] dst,
                                      int outW, int outH) { return null; }
}
```

注册：`META-INF/services/com.pixforge.Accelerator`。  
选择：`-Dpixforge.accelerator=auto|scalar|vector|<name>`。
