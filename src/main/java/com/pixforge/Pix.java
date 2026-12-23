package com.pixforge;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * PixForge 公开入口。
 * <p>
 * 所有算法都以 {@link BufferedImage} 为输入输出，默认返回新图，不修改入参。
 * 常用操作一行调用：
 * <pre>{@code
 * BufferedImage edges = Pix.sobel(Pix.read("photo.jpg"));
 * BufferedImage doc = Pix.fourPointWarp(Pix.read("scan.jpg"), corners);
 * }</pre>
 *
 * <h2>性能</h2>
 * 内部直接操作 ARGB int 数组，热点区域按行并行；JDK 21 且启动时带上
 * {@code --add-modules jdk.incubator.vector} 会自动启用 Vector API 加速
 * （见 {@link #vectorEnabled()}），否则透明回退到纯标量。
 */
public final class Pix {

    private Pix() {
    }

    /** 形态学结构元素形状。 */
    public enum Shape {
        RECT, ELLIPSE
    }

    /**
     * 缩放插值方式。AREA 按面积加权平均，适合缩小；BICUBIC/LANCZOS 质量更高，
     * 适合放大或需要平滑细节的场景，透明图均按预乘 Alpha 处理。
     */
    public enum Interpolation {
        NEAREST, BILINEAR, AREA, BICUBIC, LANCZOS
    }

    /** 连通域的最小面积外接矩形；angle 为 width 轴与水平方向夹角（度）。 */
    public record Rect(double centerX, double centerY, double width, double height,
                       double angleDegrees) {
    }

    /** 连通域信息：轴对齐包围盒、像素面积与最小面积外接矩形。 */
    public record Component(int x, int y, int width, int height, int area, Rect minRect) {
    }

    /** Letterbox 结果：缩放图、缩放比例与左上/上内边距。 */
    public record Letterbox(BufferedImage image, double ratio, int padX, int padY) {
    }

    /** 二维点（像素网格坐标）。 */
    public record Point(double x, double y) {
    }

    /** 三角形（顶点坐标）。 */
    public record Triangle(Point a, Point b, Point c) {
    }

    /** 轮廓多边形与它围成的面积。 */
    public record Contour(List<Point> points, double area) {
    }

    /**
     * 前景区域：外轮廓、凸包、孔洞、外轮廓面积、扣除孔洞后的净面积、最小面积外接矩形。
     * 轮廓点位于像素边界上（坐标为整数网格），外轮廓为正面积方向。
     */
    public record Region(List<Point> outline, List<Point> hull, List<Contour> holes,
                         double area, double netArea, Rect minRect) {
    }

    /** 当前运行时是否加载了 JDK Vector API 后端。 */
    public static boolean vectorEnabled() {
        return Accel.vectorEnabled();
    }

    /** 当前实际使用的加速后端名；未启用任何后端时为 "scalar"。 */
    public static String acceleratorName() {
        return Accel.name();
    }

    /** 当前可用的加速后端名（包含 "scalar"），可用于 UI 展示。 */
    public static List<String> accelerators() {
        return Accel.names();
    }

    /** 当前后端声明的内核能力；仅诊断用，不改变分派。 */
    public static Set<String> acceleratorCapabilities() {
        return Accel.capabilities();
    }

    /** 当前加速状态快照，便于服务端/UI 确认实际选中的后端。 */
    public record AcceleratorInfo(String active, boolean vector,
                                  List<String> available, Set<String> capabilities) {
    }

    public static AcceleratorInfo acceleratorInfo() {
        return new AcceleratorInfo(acceleratorName(), vectorEnabled(),
                accelerators(), acceleratorCapabilities());
    }

    // ------------------------------------------------------------------ IO

    /** 读取图片；JPEG 会按 EXIF Orientation 自动转正。 */
    public static BufferedImage read(String path) {
        return read(path, true);
    }

    /** 读取图片；applyExif=false 可保留 JPEG 存储方向。 */
    public static BufferedImage read(String path, boolean applyExif) {
        if (path == null) {
            throw new IllegalArgumentException("path is null");
        }
        try {
            File file = new File(path);
            BufferedImage img = ImageIO.read(file);
            if (img == null) {
                throw new IllegalArgumentException("unsupported or missing image: " + path);
            }
            return applyExif ? applyExif(img, file) : img;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * 读取图片并限制总像素数，先读文件头再解码，适合处理不受信任的上传文件，
     * 避免超大图在解码阶段耗尽内存。maxPixels 为 0 或负数表示不限制。
     */
    public static BufferedImage read(String path, boolean applyExif, long maxPixels) {
        if (path == null) {
            throw new IllegalArgumentException("path is null");
        }
        if (maxPixels <= 0) {
            return read(path, applyExif);
        }
        File file = new File(path);
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            if (in == null) {
                throw new IllegalArgumentException("unsupported or missing image: " + path);
            }
            java.util.Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("unsupported or missing image: " + path);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > maxPixels) {
                    throw new IllegalArgumentException("image too large: " + pixels
                            + " pixels (limit " + maxPixels + ")");
                }
                BufferedImage img = reader.read(0);
                if (img == null) {
                    throw new IllegalArgumentException("cannot decode image: " + path);
                }
                return applyExif ? applyExif(img, file) : img;
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static BufferedImage read(File file) {
        return read(file, true);
    }

    public static BufferedImage read(File file, boolean applyExif) {
        if (file == null) {
            throw new IllegalArgumentException("file is null");
        }
        return read(file.getPath(), applyExif);
    }

    public static BufferedImage read(File file, boolean applyExif, long maxPixels) {
        if (file == null) {
            throw new IllegalArgumentException("file is null");
        }
        return read(file.getPath(), applyExif, maxPixels);
    }

    private static BufferedImage applyExif(BufferedImage img, File file) {
        int orientation = Exif.orientation(file);
        return orientation > 1 ? Exif.apply(img, orientation) : img;
    }

    /** 从流读取图片；调用方负责关闭流，不处理 EXIF。 */
    public static BufferedImage read(InputStream in) {
        if (in == null) {
            throw new IllegalArgumentException("input stream is null");
        }
        try {
            BufferedImage img = ImageIO.read(in);
            if (img == null) {
                throw new IllegalArgumentException("unsupported image stream");
            }
            return img;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 从流读取图片，可选择应用 JPEG EXIF Orientation。 */
    public static BufferedImage read(InputStream in, boolean applyExif) {
        return read(in, applyExif, 0, 0);
    }

    /**
     * 从流读取图片并限制字节数与总像素数；0 表示不限制。
     * 先缓存到内存再检查尺寸，适合不可信上传流。
     */
    public static BufferedImage read(InputStream in, boolean applyExif,
                                     long maxBytes, long maxPixels) {
        if (in == null) {
            throw new IllegalArgumentException("input stream is null");
        }
        byte[] data;
        try {
            data = readBytes(in, maxBytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        try (ImageInputStream iis = ImageIO.createImageInputStream(
                new java.io.ByteArrayInputStream(data))) {
            if (iis == null) {
                throw new IllegalArgumentException("unsupported image stream");
            }
            java.util.Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("unsupported image stream");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                if (maxPixels > 0
                        && (long) reader.getWidth(0) * reader.getHeight(0) > maxPixels) {
                    throw new IllegalArgumentException("image too large: "
                            + reader.getWidth(0) + "x" + reader.getHeight(0));
                }
                BufferedImage img = reader.read(0);
                if (img == null) {
                    throw new IllegalArgumentException("cannot decode image stream");
                }
                if (applyExif) {
                    int orientation = Exif.orientation(data);
                    if (orientation > 1) {
                        img = Exif.apply(img, orientation);
                    }
                }
                return img;
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] readBytes(InputStream in, long maxBytes) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            total += n;
            if (maxBytes > 0 && total > maxBytes) {
                throw new IllegalArgumentException("input exceeds maxBytes: " + maxBytes);
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    /** 按指定格式写入流；调用方负责关闭流。JPEG/BMP 会先合成白底。 */
    public static void write(BufferedImage img, String format, OutputStream out) {
        if (img == null || format == null || out == null) {
            throw new IllegalArgumentException("image/format/stream must not be null");
        }
        String fmt = format.toLowerCase(Locale.ROOT);
        if (fmt.equals("jpeg")) {
            fmt = "jpg";
        }
        BufferedImage dest = (fmt.equals("jpg") || fmt.equals("bmp")) ? opaque(img) : img;
        try {
            if (!ImageIO.write(dest, fmt, out)) {
                throw new IllegalArgumentException("no writer for format: " + format);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void write(BufferedImage img, String path) {
        if (img == null) {
            throw new IllegalArgumentException("image is null");
        }
        if (path == null) {
            throw new IllegalArgumentException("path is null");
        }
        File file = new File(path);
        String name = file.getName().toLowerCase(Locale.ROOT);
        String format = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "png";
        if (format.equals("jpeg")) {
            format = "jpg";
        }
        if (format.isEmpty()) {
            throw new IllegalArgumentException("cannot infer image format: " + path);
        }
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null) {
            try {
                Files.createDirectories(parent.toPath());
            } catch (IOException e) {
                throw new UncheckedIOException("cannot create directory: " + parent, e);
            }
        }
        BufferedImage out = (format.equals("jpg") || format.equals("bmp")) ? opaque(img) : img;
        try {
            if (!ImageIO.write(out, format, file)) {
                throw new IllegalArgumentException("no writer for format: " + format);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void write(BufferedImage img, File file) {
        if (file == null) {
            throw new IllegalArgumentException("file is null");
        }
        write(img, file.getPath());
    }

    /** 按质量（0..100）写 JPEG；透明区域合成到白底。 */
    public static void writeJpeg(BufferedImage img, String path, int quality) {
        if (img == null) {
            throw new IllegalArgumentException("image is null");
        }
        if (path == null) {
            throw new IllegalArgumentException("path is null");
        }
        int q = Math.max(0, Math.min(100, quality));
        BufferedImage rgb = opaque(img);
        File file = new File(path);
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null) {
            try {
                Files.createDirectories(parent.toPath());
            } catch (IOException e) {
                throw new UncheckedIOException("cannot create directory: " + parent, e);
            }
        }
        if (!ImageIO.getImageWritersByFormatName("jpeg").hasNext()) {
            throw new IllegalStateException("no JPEG writer available in this JRE");
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(q / 100f);
        try (ImageOutputStream out = ImageIO.createImageOutputStream(file)) {
            if (out == null) {
                throw new IllegalStateException("cannot open output stream: " + path);
            }
            writer.setOutput(out);
            writer.write(null, new IIOImage(rgb, null, null), param);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
    }

    public static void writeJpeg(BufferedImage img, File file, int quality) {
        if (file == null) {
            throw new IllegalArgumentException("file is null");
        }
        writeJpeg(img, file.getPath(), quality);
    }

    /** 按质量写 JPEG 到调用方提供的流；不关闭流，由调用方负责。 */
    public static void writeJpeg(BufferedImage img, OutputStream out, int quality) {
        if (img == null || out == null) {
            throw new IllegalArgumentException("image/stream must not be null");
        }
        if (!ImageIO.getImageWritersByFormatName("jpeg").hasNext()) {
            throw new IllegalStateException("no JPEG writer available in this JRE");
        }
        BufferedImage rgb = opaque(img);
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(Math.max(0, Math.min(100, quality)) / 100f);
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(
                new NonClosingOutputStream(out))) {
            if (ios == null) {
                throw new IllegalStateException("cannot open output stream");
            }
            writer.setOutput(ios);
            writer.write(null, new IIOImage(rgb, null, null), param);
            ios.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
    }

    /** close 只 flush，不关闭调用方流；用于让 ImageIO 释放自身缓存。 */
    private static final class NonClosingOutputStream extends FilterOutputStream {
        NonClosingOutputStream(OutputStream out) {
            super(out);
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }

    private static BufferedImage opaque(BufferedImage img) {
        if (!img.getColorModel().hasAlpha()) {
            return img;
        }
        BufferedImage out = new BufferedImage(img.getWidth(), img.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return out;
    }

    public static BufferedImage copy(BufferedImage img) {
        return img == null ? null : Geometry.copy(img);
    }

    // ------------------------------------------------------------- point ops

    public static BufferedImage grayscale(BufferedImage img) {
        return img == null ? null : PointOps.grayscale(img);
    }

    /** 自定义权重灰度：y = R*wr + G*wg + B*wb，结果裁剪到 0..255，Alpha 不变。 */
    public static BufferedImage grayscale(BufferedImage img, double wr, double wg, double wb) {
        return img == null ? null : PointOps.grayscale(img, wr, wg, wb);
    }

    /** 设置整体透明度（0..255），保留 RGB。 */
    public static BufferedImage alpha(BufferedImage img, int alpha) {
        return img == null ? null : PointOps.alpha(img, alpha);
    }

    /** R/G/B 三通道分别加偏移并裁剪到 0..255，Alpha 不变。 */
    public static BufferedImage adjustChannels(BufferedImage img, int dr, int dg, int db) {
        return img == null ? null : PointOps.adjustChannels(img, dr, dg, db);
    }

    /**
     * HSV 调整：dh 为色相偏移（度，循环取模），ds/dv 为饱和度、明度偏移（百分点，
     * 100 表示 +1.0），结果裁剪到合法范围，Alpha 不变。
     */
    public static BufferedImage adjustHsv(BufferedImage img, double dh, double ds, double dv) {
        return img == null ? null : PointOps.adjustHsv(img, dh, ds, dv);
    }

    /** 加盐噪声：随机替换 count 个像素为指定 ARGB 颜色。 */
    public static BufferedImage salt(BufferedImage img, int count, int rgb) {
        return img == null ? null : PointOps.salt(img, count, rgb);
    }

    /** 加盐噪声（固定随机种子，结果可复现）。 */
    public static BufferedImage salt(BufferedImage img, int count, int rgb, long seed) {
        return img == null ? null : PointOps.salt(img, count, rgb, seed);
    }

    public static BufferedImage invert(BufferedImage img) {
        return img == null ? null : PointOps.invert(img);
    }

    public static BufferedImage brightness(BufferedImage img, int delta) {
        return img == null ? null : PointOps.brightness(img, delta);
    }

    public static BufferedImage contrast(BufferedImage img, double factor) {
        return img == null ? null : PointOps.contrast(img, factor);
    }

    public static BufferedImage gamma(BufferedImage img, double gamma) {
        return img == null ? null : PointOps.gamma(img, gamma);
    }

    /** 色调分离，levels 为每通道等级数（2..256）。 */
    public static BufferedImage posterize(BufferedImage img, int levels) {
        return img == null ? null : PointOps.posterize(img, levels);
    }

    public static BufferedImage sepia(BufferedImage img) {
        return img == null ? null : PointOps.sepia(img);
    }

    public static BufferedImage applyLut(BufferedImage img, int[] lut) {
        return img == null ? null : PointOps.applyLut(img, lut);
    }

    public static BufferedImage logTransform(BufferedImage img, double base) {
        return img == null ? null : PointOps.logTransform(img, base);
    }

    public static BufferedImage inverseLogTransform(BufferedImage img, double base) {
        return img == null ? null : PointOps.inverseLogTransform(img, base);
    }

    public static BufferedImage histEqualize(BufferedImage img) {
        return img == null ? null : PointOps.histEqualize(img);
    }

    /** 按 RGB 通道分别直方图均衡（彩色 AutoBalance）。 */
    public static BufferedImage equalizeChannels(BufferedImage img) {
        return img == null ? null : PointOps.equalizeChannels(img);
    }

    /** 多帧平均降噪；尺寸必须一致。 */
    public static BufferedImage average(BufferedImage... images) {
        return PointOps.average(images);
    }

    /** CLAHE：限制对比度自适应直方图均衡，默认 8×8 分块、裁剪系数 2.0。 */
    public static BufferedImage clahe(BufferedImage img) {
        return clahe(img, 8, 8, 2.0);
    }

    public static BufferedImage clahe(BufferedImage img, int tilesX, int tilesY, double clipLimit) {
        return img == null ? null : PointOps.clahe(img, tilesX, tilesY, clipLimit);
    }

    public static BufferedImage contrastStretch(BufferedImage img) {
        return img == null ? null : PointOps.contrastStretch(img);
    }

    public static BufferedImage addScalar(BufferedImage img, int delta) {
        return img == null ? null : PointOps.addScalar(img, delta);
    }

    public static BufferedImage add(BufferedImage a, BufferedImage b) {
        return nullIfNull(a, b, () -> PointOps.add(a, b));
    }

    public static BufferedImage subtract(BufferedImage a, BufferedImage b) {
        return nullIfNull(a, b, () -> PointOps.subtract(a, b));
    }

    public static BufferedImage absDiff(BufferedImage a, BufferedImage b) {
        return nullIfNull(a, b, () -> PointOps.absDiff(a, b));
    }

    public static BufferedImage multiply(BufferedImage a, BufferedImage b) {
        return nullIfNull(a, b, () -> PointOps.multiply(a, b));
    }

    public static BufferedImage divide(BufferedImage a, BufferedImage b) {
        return nullIfNull(a, b, () -> PointOps.divide(a, b));
    }

    public static BufferedImage blend(BufferedImage a, BufferedImage b, double alpha) {
        return nullIfNull(a, b, () -> PointOps.blend(a, b, alpha));
    }

    /** Source-over Alpha 合成：把 overlay 叠在 base 上。 */
    public static BufferedImage composite(BufferedImage base, BufferedImage overlay) {
        return composite(base, overlay, 1.0);
    }

    /** Source-over Alpha 合成，opacity 为 overlay 的额外不透明度（0..1）。 */
    public static BufferedImage composite(BufferedImage base, BufferedImage overlay,
                                          double opacity) {
        return nullIfNull(base, overlay, () -> PointOps.composite(base, overlay, opacity));
    }

    public static BufferedImage bitwiseAnd(BufferedImage a, BufferedImage b) {
        return nullIfNull(a, b, () -> PointOps.bitwiseAnd(a, b));
    }

    public static BufferedImage bitwiseOr(BufferedImage a, BufferedImage b) {
        return nullIfNull(a, b, () -> PointOps.bitwiseOr(a, b));
    }

    public static BufferedImage bitwiseXor(BufferedImage a, BufferedImage b) {
        return nullIfNull(a, b, () -> PointOps.bitwiseXor(a, b));
    }

    public static BufferedImage bitwiseNot(BufferedImage img) {
        return invert(img);
    }

    public static BufferedImage shiftLeft(BufferedImage img, int places) {
        return img == null ? null : PointOps.shiftLeft(img, places);
    }

    public static BufferedImage shiftRight(BufferedImage img, int places) {
        return img == null ? null : PointOps.shiftRight(img, places);
    }

    /** 峰值信噪比（基于 RGB），完全一致时返回正无穷。 */
    public static double psnr(BufferedImage a, BufferedImage b) {
        return Metrics.psnr(a, b);
    }

    /** 8×8 窗口 SSIM（灰度），1 表示完全一致。 */
    public static double ssim(BufferedImage a, BufferedImage b) {
        return Metrics.ssim(a, b);
    }

    public static int[] histogram(BufferedImage img) {
        return img == null ? null : PointOps.histogram(img);
    }

    /** 单通道直方图：channel 0=红、1=绿、2=蓝。 */
    public static int[] histogram(BufferedImage img, int channel) {
        return img == null ? null : PointOps.histogram(img, channel);
    }

    /** 局部色差直方图：8 邻域不重复像素对的 RGB 最大通道差（0..255），256 bins。 */
    public static int[] colorDiffHistogram(BufferedImage img) {
        return img == null ? null : PointOps.colorDiffHistogram(img);
    }

    /** 拆成三张灰度图（红/绿/蓝通道），便于单通道处理。 */
    public static BufferedImage[] splitChannels(BufferedImage img) {
        return img == null ? null : PointOps.splitChannels(img);
    }

    /** 合并三张同尺寸图（取各自红通道）为 RGB 图。 */
    public static BufferedImage mergeChannels(BufferedImage red, BufferedImage green,
                                              BufferedImage blue) {
        if (red == null || green == null || blue == null) {
            return null;
        }
        return PointOps.mergeChannels(red, green, blue);
    }

    // -------------------------------------------------------------- filters

    public static BufferedImage boxBlur(BufferedImage img, int radius) {
        return img == null ? null : Filters.boxBlur(img, radius);
    }

    public static BufferedImage gaussianBlur(BufferedImage img, double sigma) {
        return img == null ? null : Filters.gaussianBlur(img, sigma);
    }

    /** 双边滤波：radius=3、sigmaSpace=2、sigmaRange=25 的保边去噪。 */
    public static BufferedImage bilateral(BufferedImage img) {
        return bilateral(img, 3, 2.0, 25.0);
    }

    /** 双边滤波；sigmaRange 越大越接近高斯模糊，越小保边越强。 */
    public static BufferedImage bilateral(BufferedImage img, int radius,
                                          double sigmaSpace, double sigmaRange) {
        return img == null ? null : Filters.bilateral(img, radius, sigmaSpace, sigmaRange);
    }

    public static BufferedImage medianBlur(BufferedImage img, int radius) {
        return img == null ? null : Filters.medianBlur(img, radius);
    }

    public static BufferedImage minBlur(BufferedImage img, int radius) {
        return img == null ? null : Filters.minBlur(img, radius);
    }

    public static BufferedImage maxBlur(BufferedImage img, int radius) {
        return img == null ? null : Filters.maxBlur(img, radius);
    }

    public static BufferedImage modeBlur(BufferedImage img, int radius) {
        return img == null ? null : Filters.modeBlur(img, radius);
    }

    /** 马赛克：按 blockSize×blockSize 分块，用块内平均色（含 Alpha）替换整块。 */
    public static BufferedImage mosaic(BufferedImage img, int blockSize) {
        return img == null ? null : Filters.mosaic(img, blockSize);
    }

    public static BufferedImage convolve(BufferedImage img, float[] kernel, int size) {
        return img == null ? null : Filters.convolve(img, kernel, size);
    }

    public static BufferedImage convolve(BufferedImage img, float[] kernel, int size,
                                         double divisor, double bias) {
        return img == null ? null : Filters.convolve(img, kernel, size, divisor, bias);
    }

    public static BufferedImage sharpen(BufferedImage img, float amount) {
        return img == null ? null : Filters.sharpen(img, amount);
    }

    public static BufferedImage emboss(BufferedImage img) {
        return img == null ? null : Filters.emboss(img);
    }

    /** USM 锐化：src + amount * (src - gaussianBlur(src, sigma))。 */
    public static BufferedImage unsharpMask(BufferedImage img, double sigma, double amount) {
        return img == null ? null : Filters.unsharpMask(img, sigma, amount);
    }

    // ---------------------------------------------------------------- edges

    public static BufferedImage sobel(BufferedImage img) {
        return img == null ? null : Edges.sobel(img);
    }

    public static BufferedImage prewitt(BufferedImage img) {
        return img == null ? null : Edges.prewitt(img);
    }

    public static BufferedImage laplacian(BufferedImage img) {
        return img == null ? null : Edges.laplacian(img);
    }

    public static BufferedImage canny(BufferedImage img) {
        return img == null ? null : Edges.canny(img);
    }

    public static BufferedImage canny(BufferedImage img, double low, double high) {
        return img == null ? null : Edges.canny(img, low, high);
    }

    // ----------------------------------------------------------- morphology

    public static BufferedImage dilate(BufferedImage img, int radius) {
        return img == null ? null : Morph.dilate(img, radius);
    }

    public static BufferedImage dilate(BufferedImage img, int radius, Shape shape) {
        return img == null ? null : Morph.dilate(img, radius, shape);
    }

    public static BufferedImage erode(BufferedImage img, int radius) {
        return img == null ? null : Morph.erode(img, radius);
    }

    public static BufferedImage erode(BufferedImage img, int radius, Shape shape) {
        return img == null ? null : Morph.erode(img, radius, shape);
    }

    public static BufferedImage open(BufferedImage img, int radius) {
        return img == null ? null : Morph.open(img, radius);
    }

    public static BufferedImage close(BufferedImage img, int radius) {
        return img == null ? null : Morph.close(img, radius);
    }

    public static BufferedImage morphGradient(BufferedImage img, int radius) {
        return img == null ? null : Morph.gradient(img, radius);
    }

    public static BufferedImage topHat(BufferedImage img, int radius) {
        return img == null ? null : Morph.topHat(img, radius);
    }

    public static BufferedImage blackHat(BufferedImage img, int radius) {
        return img == null ? null : Morph.blackHat(img, radius);
    }

    /** Zhang-Suen 细化：灰度 <=128 视为前景，返回单像素骨架。 */
    public static BufferedImage skeletonize(BufferedImage img) {
        return img == null ? null : Morph.skeletonize(img);
    }

    // ---------------------------------------------------------- thresholding

    public static BufferedImage threshold(BufferedImage img, int threshold) {
        return img == null ? null : Thresholding.threshold(img, threshold);
    }

    public static int otsuThreshold(BufferedImage img) {
        return img == null ? -1 : Thresholding.otsuThreshold(img);
    }

    public static BufferedImage otsu(BufferedImage img) {
        return img == null ? null : Thresholding.otsu(img);
    }

    public static BufferedImage adaptiveThreshold(BufferedImage img, int windowSize, double c) {
        return img == null ? null : Thresholding.adaptiveThreshold(img, windowSize, c);
    }

    public static BufferedImage sauvola(BufferedImage img, int windowSize, double k) {
        return img == null ? null : Thresholding.sauvola(img, windowSize, k);
    }

    public static BufferedImage niblack(BufferedImage img, int windowSize, double k) {
        return img == null ? null : Thresholding.niblack(img, windowSize, k);
    }

    public static BufferedImage bernsen(BufferedImage img, int windowSize, double weight,
                                        int minContrast) {
        return img == null ? null : Thresholding.bernsen(img, windowSize, weight, minContrast);
    }

    public static BufferedImage adaptiveOtsu(BufferedImage img, int windowSize) {
        return img == null ? null : Thresholding.adaptiveOtsu(img, windowSize);
    }

    public static BufferedImage regionGrow(BufferedImage img, int seedX, int seedY, int tolerance) {
        return img == null ? null : Thresholding.regionGrow(img, seedX, seedY, tolerance);
    }

    public static BufferedImage floodFill(BufferedImage img, int seedX, int seedY,
                                          int rgb, int tolerance) {
        return img == null ? null : Thresholding.floodFill(img, seedX, seedY, rgb, tolerance);
    }

    /**
     * 8 连通域着色，前景为灰度 <= threshold 的像素（默认 128，即深色/黑色）。
     * 小于 minSize 的连通块保持黑色。
     */
    public static BufferedImage labelComponents(BufferedImage img, int threshold, int minSize) {
        return img == null ? null : Thresholding.labelComponents(img, threshold, minSize);
    }

    public static BufferedImage labelComponents(BufferedImage img) {
        return labelComponents(img, 128, 1);
    }

    /** 统计前景连通域数量，可过滤小于 minSize 的噪点。 */
    public static int countComponents(BufferedImage img, int threshold, int minSize) {
        return img == null ? 0 : Thresholding.countComponents(img, threshold, minSize);
    }

    public static int countComponents(BufferedImage img) {
        return countComponents(img, 128, 1);
    }

    /** 连通域详细信息（包围盒、面积、最小面积外接矩形），默认阈值 128、最小面积 1。 */
    public static List<Component> components(BufferedImage img) {
        return components(img, 128, 1);
    }

    public static List<Component> components(BufferedImage img, int threshold, int minSize) {
        return img == null ? List.of() : Thresholding.components(img, threshold, minSize);
    }

    /** 提取前景区域的外轮廓、孔洞、凸包与最小外接矩形。 */
    public static List<Region> regions(BufferedImage img) {
        return regions(img, 128, 1);
    }

    public static List<Region> regions(BufferedImage img, int threshold, int minSize) {
        return img == null ? List.of() : Shapes.regions(img, threshold, minSize);
    }

    /** 任意点集的凸包（按逆时针/顺时针顺序返回，已去共线点）。 */
    public static List<Point> convexHull(List<Point> points) {
        return Shapes.convexHull(points);
    }

    /** Douglas-Peucker 折线简化。 */
    public static List<Point> simplify(List<Point> polyline, double epsilon) {
        return Shapes.simplify(polyline, epsilon);
    }

    /** Douglas-Peucker 闭合轮廓简化。 */
    public static List<Point> simplifyContour(List<Point> contour, double epsilon) {
        return Shapes.simplifyContour(contour, epsilon);
    }

    /** 简单多边形耳切三角剖分；多边形可凹，不可自交。 */
    public static List<Triangle> triangulate(List<Point> polygon) {
        return polygon == null ? List.of() : Shapes.triangulate(polygon);
    }

    /** 区域三角剖分；有孔洞时通过桥接边合并后剖分。 */
    public static List<Triangle> triangulate(Region region) {
        return region == null ? List.of() : Shapes.triangulate(region);
    }

    /** Bowyer-Watson Delaunay 三角剖分。 */
    public static List<Triangle> delaunay(List<Point> points) {
        return Shapes.delaunay(points);
    }

    // ------------------------------------------------------------- geometry

    public static BufferedImage flipHorizontal(BufferedImage img) {
        return img == null ? null : Geometry.flipHorizontal(img);
    }

    public static BufferedImage flipVertical(BufferedImage img) {
        return img == null ? null : Geometry.flipVertical(img);
    }

    /** 顺时针 90°。 */
    public static BufferedImage rotate90(BufferedImage img) {
        return img == null ? null : Geometry.rotate90(img);
    }

    public static BufferedImage rotate180(BufferedImage img) {
        return img == null ? null : Geometry.rotate180(img);
    }

    /** 逆时针 90°。 */
    public static BufferedImage rotate270(BufferedImage img) {
        return img == null ? null : Geometry.rotate270(img);
    }

    public static BufferedImage transpose(BufferedImage img) {
        return img == null ? null : Geometry.transpose(img);
    }

    public static BufferedImage rotate(BufferedImage img, double degrees) {
        return img == null ? null : Geometry.rotate(img, degrees);
    }

    public static BufferedImage rotate(BufferedImage img, double degrees, boolean expand) {
        return img == null ? null : Geometry.rotate(img, degrees, expand);
    }

    /** 旋转并指定空白区域背景色（ARGB）。 */
    public static BufferedImage rotate(BufferedImage img, double degrees, boolean expand,
                                       int backgroundRgb) {
        return img == null ? null : Geometry.rotate(img, degrees, expand, backgroundRgb);
    }

    /**
     * 估计文档纠偏角（度）。返回的是需要施加的旋转角，可直接传给 {@link #rotate}。
     * 对没有明显水平文本结构的图片通常返回 0。
     */
    public static double deskewAngle(BufferedImage img) {
        return img == null ? 0 : Geometry.deskewAngle(img);
    }

    /** 自动文档纠偏，保持原尺寸，空白处用边缘平均色填充。 */
    public static BufferedImage deskew(BufferedImage img) {
        return img == null ? null : Geometry.deskew(img);
    }

    public static BufferedImage resize(BufferedImage img, int width, int height) {
        return img == null ? null : Geometry.resize(img, width, height);
    }

    public static BufferedImage resize(BufferedImage img, int width, int height,
                                       Interpolation mode) {
        return img == null ? null : Geometry.resize(img, width, height, mode);
    }

    /** 等比缩放并居中填充到目标画布；返回缩放比例与内边距，便于还原检测框。 */
    public static Letterbox letterbox(BufferedImage img, int width, int height) {
        return letterbox(img, width, height, 0xFF727272, true);
    }

    public static Letterbox letterbox(BufferedImage img, int width, int height, int backgroundRgb) {
        return letterbox(img, width, height, backgroundRgb, true);
    }

    public static Letterbox letterbox(BufferedImage img, int width, int height,
                                      int backgroundRgb, boolean scaleUp) {
        return letterbox(img, width, height, backgroundRgb, scaleUp, 1);
    }

    /**
     * Letterbox。stride>1 时把内边距向下对齐到 stride 的倍数（YOLO 常见做法），
     * 此时输出尺寸可能略小于请求尺寸。
     */
    public static Letterbox letterbox(BufferedImage img, int width, int height,
                                      int backgroundRgb, boolean scaleUp, int stride) {
        return img == null ? null : Geometry.letterbox(img, width, height,
                backgroundRgb, scaleUp, stride);
    }

    /**
     * 等比缩放到不超过 maxWidth×maxHeight 的尺寸（只缩小、不放大），适合做缩略图。
     */
    public static BufferedImage fit(BufferedImage img, int maxWidth, int maxHeight) {
        if (img == null) {
            return null;
        }
        if (maxWidth < 1 || maxHeight < 1) {
            throw new IllegalArgumentException("fit bounds must be positive: "
                    + maxWidth + "x" + maxHeight);
        }
        double scale = Math.min(maxWidth / (double) img.getWidth(),
                maxHeight / (double) img.getHeight());
        if (scale >= 1) {
            return copy(img);
        }
        int w = Math.max(1, (int) Math.round(img.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(img.getHeight() * scale));
        return resize(img, w, h, Interpolation.AREA);
    }

    public static BufferedImage crop(BufferedImage img, int x, int y, int width, int height) {
        return img == null ? null : Geometry.crop(img, x, y, width, height);
    }

    /** 四周等宽扩展画布，背景为不透明色。 */
    public static BufferedImage pad(BufferedImage img, int padding, int backgroundRgb) {
        return img == null ? null : Geometry.pad(img, padding, backgroundRgb);
    }

    /** 平移；透明图默认用透明背景，不透明图用黑色。 */
    public static BufferedImage translate(BufferedImage img, int dx, int dy) {
        return img == null ? null : Geometry.translate(img, dx, dy);
    }

    /** 平移并指定空白区域背景色（ARGB）。 */
    public static BufferedImage translate(BufferedImage img, int dx, int dy, int backgroundRgb) {
        return img == null ? null : Geometry.translate(img, dx, dy, backgroundRgb);
    }

    /**
     * 仿射变换，正映射 x' = a*x + b*y + c，y' = d*x + e*y + f。
     *
     * @param m 长度为 6 的数组 {a,b,c,d,e,f}
     */
    public static BufferedImage affine(BufferedImage img, double[] m) {
        return img == null ? null : Geometry.affine(img, m);
    }

    /**
     * 透视变换：把源图中的 srcQuad 映射到目标位置 dstQuad。
     * 输出尺寸取目标四边形的包围盒。四角顺序为左上、右上、右下、左下。
     *
     * @param srcQuad 源图四点 {x0,y0,x1,y1,x2,y2,x3,y3}
     * @param dstQuad 目标四点，格式相同
     */
    public static BufferedImage perspective(BufferedImage img, double[] srcQuad, double[] dstQuad) {
        return img == null ? null : Geometry.perspective(img, srcQuad, dstQuad);
    }

    /** 透视变换，输出尺寸由调用方指定。 */
    public static BufferedImage perspective(BufferedImage img, double[] srcQuad, double[] dstQuad,
                                            int outW, int outH) {
        return img == null ? null : Geometry.perspective(img, srcQuad, dstQuad, outW, outH);
    }

    /**
     * 四角透视矫正：把图片中任意四角拉正为矩形，自动估算输出尺寸。
     * 角点顺序随意，内部会自动排序。
     */
    public static BufferedImage fourPointWarp(BufferedImage img, double[] corners) {
        return img == null ? null : Geometry.fourPointWarp(img, corners);
    }

    public static BufferedImage fourPointWarp(BufferedImage img, double[] corners,
                                              int outW, int outH) {
        return img == null ? null : Geometry.fourPointWarp(img, corners, outW, outH);
    }

    private interface Op {
        BufferedImage run();
    }

    private static BufferedImage nullIfNull(BufferedImage a, BufferedImage b, Op op) {
        return a == null || b == null ? null : op.run();
    }
}
