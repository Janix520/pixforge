# 生产使用评估

结论：**核心图像处理 API 已达到可在业务系统中使用的水平；SIFT/SURF/ORB 属于轻量实现，适合常规匹配，不应替代 OpenCV 的完整视觉管线。** 是否“生产级”取决于使用场景，下面把已具备的能力和仍需注意的边界分开列出。

## 已具备

- **零运行时依赖**：只依赖 JDK，`pom.xml` 无 `dependencies`；jar 约 220 KB。
- **构建约束**：Maven Enforcer 校验 JDK 21+/Maven 3.8+；CI 跑标量与 Vector 自检。
- **输入校验**：尺寸、通道、阈值、卷积核、几何矩阵、直方图 bin、关键点阈值均有范围检查；尺寸溢出不分配数组。
- **内存保护**：`read(path, applyExif, maxPixels)` 先读文件头再解码，可限制不可信图片的总像素。
- **IO 健壮性**：写文件自动创建父目录；JPEG writer 缺失给出明确错误；EXIF 只读前 1 MB，不再整文件读入。
- **透明图正确性**：滤波使用预乘 Alpha float 管线；缩放/旋转/仿射/透视使用预乘 Alpha 重采样。
- **线程安全**：核心静态方法无共享可变状态，可并发调用；`Accelerator` 选择结果不可变。公开 record 中的描述子/坐标数组为性能直接暴露，调用方应视为只读。
- **测试**：78 组自检覆盖差分、fuzz、并发、Alpha、EXIF、几何恒等、尺寸溢出、1080p 性能；另有多编码稳定性测试（12 种 BufferedImage 类型、PNG/JPEG/BMP/GIF/TIFF/WBMP、损坏输入、并发读写）；标量/Vector/headless 均通过。
- **工程门禁**：JUnit 5 + Surefire 运行自检；JaCoCo 指令覆盖率约 76% 并强制 ≥70%；Checkstyle（无星号/无用导入、无 Tab）与 SpotBugs（Max/Medium）0 告警；另有文档 Otsu、旋转+LANCZOS 两条 golden-image 回归。
- **文档与许可**：README、API、算法、架构、性能、发布清单、CHANGELOG、NOTICE、Apache-2.0 LICENSE 齐全。

## 已知边界

| 领域 | 现状 | 建议 |
| --- | --- | --- |
| 像素模型 | 统一 8-bit sRGB ARGB | 需要 16-bit/浮点/ICC 时外层接入专用库 |
| 格式 | 依赖 JRE ImageIO；自带 JPEG/PNG/BMP/GIF | WebP/TIFF/HEIC 需插件 |
| 元数据 | 只读取 JPEG Orientation；不写回 EXIF/ICC | 需要元数据编辑时用专门库 |
| 大图 | 算法整图驻留内存，无瓦片/流式 | 超大图先缩放或自行切块 |
| SIFT/SURF | 轻量实现；SURF 无亚像素插值；ORB 单尺度 | 高精度/大尺度变化场景用 OpenCV 或扩展实现 |
| 特征 | 经典手工特征，不含 CNN embedding | 需要语义特征时接 ONNX/向量模型 |
| Delaunay | Bowyer-Watson O(n²) | 点数很大时先采样或换增量算法 |
| `adaptiveOtsu` | 每像素重算窗口直方图 | 大图优先 `adaptiveThreshold`/`sauvola`/全局 `otsu` |
| GPU | 只有 `Accelerator` SPI，内置 Vector | OpenCL/CUDA/Vulkan 以独立 jar 实现并注册 |
| 解压炸弹 | 提供 `maxPixels`，默认不限制 | 服务端必须显式传入上限 |

## 上线前建议

1. 服务端所有上传入口使用 `Pix.read(path, true, maxPixels)`。
2. 对图片尺寸、格式、像素上限做外层白名单/配额，不只依赖库内校验。
3. 把真实业务样张加入 golden-image 回归（仓库内已有两条合成管线基准）；合成图不能替代真实素材。
4. CI 已包含 JaCoCo、Checkstyle 与 SpotBugs；建议再加依赖与许可证扫描（SCA/SBOM）。
5. 发布到 Maven Central 时补齐 `url`/`scm`/`developers`、GPG 签名与 `distributionManagement`（见 `docs/PUBLISHING.md`）。
6. 如果用于高并发服务，按业务峰值做一次 1080p/4K 压测；`extractAll`、SURF、`adaptiveOtsu` 是主要 CPU 热点。
7. 需要 ICC/16-bit/EXIF 写回时，不要把 PixForge 当作唯一图像层，应在边界处转换。

## 适用场景

- 文档预处理：灰度、CLAHE、Otsu/Sauvola、纠偏、透视矫正、去噪、骨架化。
- 检测/分割后处理：连通域、轮廓/孔洞、凸包、最小外接矩形、三角剖分。
- 轻量视觉匹配：FAST/ORB/SIFT/SURF 特征与 Lowe ratio 匹配。
- 端侧/桌面/Swing 工具：零依赖、可直接处理 `BufferedImage`。
- 特征工程基线：HOG/LBP/GLCM/颜色/形状/频域/小波/空间金字塔。

不适用：需要完整色彩管理、超高动态范围、实时 4K 视频管线、深度学习特征或完整 SLAM/多视图几何的场景。
