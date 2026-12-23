# 架构与扩展

## 目录

```
com.pixforge
├─ Pix.java            # 公开图像处理门面
├─ Pixels.java         # ARGB int[] 缓冲、双线性采样、行并行
├─ PointOps.java       # 点运算/色彩/直方图/算术/位运算
├─ Filters.java        # 均值/高斯/中值/最值/卷积/USM/Alpha 管线
├─ Edges.java          # Sobel/Prewitt/Laplacian/Canny
├─ Morph.java          # 膨胀/腐蚀/开闭/骨架化
├─ Thresholding.java   # 阈值/局部阈值/区域生长/泛洪/连通域
├─ Shapes.java         # 像素边界轮廓/孔洞/凸包/DP/耳切/Delaunay
├─ Geometry.java       # 旋转/缩放/仿射/透视/纠偏/Letterbox
├─ Features.java       # 八类特征 + 定长向量 + 距离
├─ Keypoints.java      # FAST-9 / 旋转 BRIEF / ORB / Hamming
├─ Sift.java           # DoG 金字塔 / 亚像素定位 / 128 维描述子
├─ Surf.java           # 积分图 / 盒式 Hessian / 64 维描述子
├─ Draw.java           # 文字/图元/图片叠加
├─ Metrics.java        # PSNR/SSIM
├─ Exif.java           # JPEG EXIF Orientation
├─ Accelerator.java    # 加速后端 SPI
├─ accel/              # 内置 Vector 内核与 Provider
└─ ui/                 # ImageViewer / PlotPanel
```

## 内部约定

- **输入输出**：公开 API 用 `BufferedImage`；内部用 `Pixels`（ARGB `int[]`）。
- **不修改入参**：除明确命名的原地操作外全部返回新对象。
- **并行**：`Pixels.forRows` 在像素数 ≥ 65536 时走 parallel；卷积/几何可按列并行。
- **边界**：卷积/模糊/形态学/中值使用复制边缘；局部阈值窗口按有效范围截断。
- **Alpha**：点运算/几何保留或插值 Alpha；透明图空间滤波走预乘 Alpha float 平面。
- **空值**：图像入参为 null 时返回 null（集合类返回空集合）。
- **校验**：非法尺寸/参数/退化矩阵抛 `IllegalArgumentException`。

## 新增图像算法

1. 在对应内部类写静态方法，输入输出 `BufferedImage`；
2. 使用 `Pixels.of(img)` + `Pixels.toImage()`，避免逐像素 `getRGB/setRGB`；
3. 在 `Pix` 增加一行委托；
4. 在 `SelfTest` 增加已知值与随机 fuzz 用例；
5. 如为热点操作，可在 `Accelerator` 增加 default 方法并接入加速入口。

## 新增特征

1. 在 `Features` 增加方法并返回 `float[]` 或 record；
2. 如需进入统一入口，在 `FeatureType` 增加枚举值，并更新 `extract` 的 switch；
3. 更新 `docs/API.md` 的长度/布局说明；
4. 在 `SelfTest` 增加已知输入、维度、边界用例。

## 加速后端

`Accelerator` 的默认方法返回 `null` 表示不支持，调用方会继续尝试下一个后端：

```java
public final class MyGpuAccelerator implements Accelerator {
    @Override public String name() { return "mygpu"; }
    @Override public int priority() { return 100; }
    @Override public boolean isAvailable() { return probeDevice(); }

    @Override public int[] grayscale(int[] argb) {
        // 上传 argb -> 计算 -> 下载 int[]
        return null; // 失败/不支持时返回 null
    }

    @Override public BufferedImage gaussianBlur(BufferedImage img, double sigma) {
        // 大图才接管，小图回退 CPU
        return null;
    }
}
```

注册：

```
src/main/resources/META-INF/services/com.pixforge.Accelerator
内容：com.example.MyGpuAccelerator
```

选择：

```bash
-Dpixforge.accelerator=auto      # 默认
-Dpixforge.accelerator=scalar
-Dpixforge.accelerator=mygpu
```

约束：

- Provider 必须线程安全；
- 不要在实现内再次调用同名 `Pix.*` 方法（会递归）；
- 单个 kernel 异常会被捕获并回退；
- GPU 后端应自行判断上传/下载成本，必要时返回 `null` 让 CPU 处理；
- 未来新增 kernel 时，在 `Accelerator` 添加 default 方法即可，不会破坏已有 Provider。

## Swing

`ui.ImageViewer` 与 `ui.PlotPanel` 只依赖 JDK Swing，可嵌入桌面应用，也可离屏
`paint(Graphics2D)` 导出 PNG。Demo/Showcase 不进入库的公开 API，仅作为示例。

## 线程安全

所有公开图像处理/特征方法本身无共享可变状态，可并发调用。加速后端的线程安全由
Provider 负责。`Features.extractAll` 会并行调用八类特征。
