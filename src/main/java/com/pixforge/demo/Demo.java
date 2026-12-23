package com.pixforge.demo;

import com.pixforge.Draw;
import com.pixforge.Features;
import com.pixforge.Pix;
import com.pixforge.ui.ImageViewer;
import com.pixforge.ui.PlotPanel;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * PixForge Studio：纯 Swing 的交互式演示。
 * <p>
 * 左侧原图、右侧结果，操作与参数通过注册表驱动，后台线程处理，避免卡住 EDT。
 * <p>
 * 运行：{@code java -cp target/classes com.pixforge.demo.Demo}
 * <p>
 * 想启用 Vector API 加速：{@code java --add-modules jdk.incubator.vector -cp target/classes com.pixforge.demo.Demo}
 */
public final class Demo extends JFrame {

    private record Param(String label, double min, double max, double def, double step) {
    }

    private record Op(String name, Param[] params,
                      BiFunction<BufferedImage, double[], BufferedImage> fn) {
    }

    private final Map<String, Op> ops = new LinkedHashMap<>();
    private final ImageViewer originalView = new ImageViewer();
    private final ImageViewer resultView = new ImageViewer();
    private final JComboBox<String> opBox = new JComboBox<>();
    private final JComboBox<String> sampleBox = new JComboBox<>(
            new String[]{"合成图", "噪声图", "扫描文档", "透视文档", "几何图形"});
    private final JPanel paramPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    private final List<JSpinner> spinners = new ArrayList<>();
    private final JButton applyButton = new JButton("应用");
    private final JCheckBox autoApply = new JCheckBox("自动应用", true);
    private final JLabel status = new JLabel(" ");
    private BufferedImage source;
    private BufferedImage result;
    private SwingWorker<BufferedImage, Void> worker;
    private int generation;

    public static void main(String[] args) {
        boolean shot = args.length > 0 && args[0].equals("--shot");
        SwingUtilities.invokeLater(() -> {
            installLook();
            Demo demo = new Demo();
            demo.setVisible(true);
            if (shot) {
                // 自检/文档用：窗口出现后截图到 target/demo.png，然后退出
                new javax.swing.Timer(1500, e -> {
                    try {
                        // 直接渲染组件，避免被其他窗口遮挡
                        BufferedImage capture = new BufferedImage(
                                demo.getWidth(), demo.getHeight(), BufferedImage.TYPE_INT_RGB);
                        Graphics2D g = capture.createGraphics();
                        demo.getContentPane().printAll(g);
                        g.dispose();
                        Pix.write(capture, "target/demo.png");
                    } catch (Exception ex) {
                        ex.printStackTrace();
                    } finally {
                        demo.dispose();
                        System.exit(0);
                    }
                }) {
                    {
                        setRepeats(false);
                        start();
                    }
                };
            }
        });
    }

    private static void installLook() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        Font ui = new Font("Microsoft YaHei UI", Font.PLAIN, 13);
        for (String key : new String[]{"Label.font", "Button.font", "ComboBox.font",
                "Menu.font", "MenuItem.font", "Spinner.font", "TextField.font",
                "CheckBox.font", "ToolTip.font", "OptionPane.messageFont"}) {
            UIManager.put(key, ui);
        }
    }

    public Demo() {
        super("PixForge Studio — 纯 Java 图像处理");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1420, 900);
        setLocationRelativeTo(null);
        registerOps();

        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(BorderFactory.createEmptyBorder(6, 8, 8, 8));
        root.add(buildTop(), BorderLayout.NORTH);
        root.add(buildViews(), BorderLayout.CENTER);
        root.add(buildStatus(), BorderLayout.SOUTH);
        setContentPane(root);
        setJMenuBar(buildMenu());

        opBox.addActionListener(e -> {
            rebuildParams();
            if (autoApply.isSelected()) {
                applyOp();
            }
        });
        sampleBox.addActionListener(e -> loadSample((String) sampleBox.getSelectedItem()));
        applyButton.addActionListener(e -> applyOp());
        originalView.setSelectionListener(this::showSelection);
        resultView.setSelectionListener(this::showSelection);
        loadSample("合成图");
    }

    // ------------------------------------------------------------------- layout

    private JComponent buildTop() {
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

        JPanel row1 = new JPanel(new BorderLayout(8, 0));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.add(new JLabel("操作"));
        opBox.setPreferredSize(new Dimension(230, 28));
        left.add(opBox);
        left.add(Box.createHorizontalStrut(8));
        left.add(applyButton);
        left.add(autoApply);
        row1.add(left, BorderLayout.WEST);
        row1.add(paramPanel, BorderLayout.CENTER);
        top.add(row1);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row2.add(new JLabel("示例"));
        row2.add(sampleBox);
        JButton open = new JButton("打开图片…");
        open.addActionListener(e -> openImage());
        row2.add(open);
        JButton save = new JButton("保存结果…");
        save.addActionListener(e -> saveImage());
        row2.add(save);
        JButton histogram = new JButton("直方图");
        histogram.addActionListener(e -> showHistogram());
        row2.add(histogram);
        JButton features = new JButton("特征预览");
        features.addActionListener(e -> showFeaturePicker());
        row2.add(features);
        row2.add(new JLabel("  Shift+拖拽框选 ROI"));
        row2.add(new JLabel("  加速: " + Pix.acceleratorName() + "  " + Pix.accelerators()));
        top.add(row2);
        return top;
    }

    private JComponent buildViews() {
        JPanel views = new JPanel(new GridLayout(1, 2, 6, 0));
        views.add(titled("原始", originalView));
        views.add(titled("结果", resultView));
        return views;
    }

    private static JPanel titled(String title, JComponent view) {
        JPanel panel = new JPanel(new BorderLayout());
        JLabel label = new JLabel("  " + title);
        label.setBorder(BorderFactory.createEmptyBorder(2, 2, 4, 2));
        panel.add(label, BorderLayout.NORTH);
        panel.add(view, BorderLayout.CENTER);
        return panel;
    }

    private JComponent buildStatus() {
        status.setBorder(BorderFactory.createEmptyBorder(2, 6, 0, 6));
        return status;
    }

    private JMenuBar buildMenu() {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("文件");
        JMenuItem open = new JMenuItem("打开…");
        open.setAccelerator(KeyStroke.getKeyStroke("control O"));
        open.addActionListener(e -> openImage());
        JMenuItem save = new JMenuItem("保存结果…");
        save.setAccelerator(KeyStroke.getKeyStroke("control S"));
        save.addActionListener(e -> saveImage());
        JMenuItem exit = new JMenuItem("退出");
        exit.addActionListener(e -> dispose());
        file.add(open);
        file.add(save);
        file.addSeparator();
        file.add(exit);

        JMenu samples = new JMenu("示例");
        for (String name : new String[]{"合成图", "噪声图", "扫描文档", "透视文档", "几何图形"}) {
            JMenuItem item = new JMenuItem(name);
            item.addActionListener(e -> {
                sampleBox.setSelectedItem(name);
                loadSample(name);
            });
            samples.add(item);
        }

        JMenu analysis = new JMenu("分析");
        JMenuItem hist = new JMenuItem("直方图");
        hist.addActionListener(e -> showHistogram());
        analysis.add(hist);
        JMenuItem diffHist = new JMenuItem("色差分布");
        diffHist.addActionListener(e -> showColorDiffHistogram());
        analysis.add(diffHist);
        JMenu feat = new JMenu("特征预览");
        for (Map.Entry<String, Supplier<float[]>> e : featureChoices().entrySet()) {
            JMenuItem item = new JMenuItem(e.getKey());
            item.addActionListener(ev -> showFeature(e.getValue(), e.getKey()));
            feat.add(item);
        }
        analysis.add(feat);

        JMenu help = new JMenu("帮助");
        JMenuItem about = new JMenuItem("关于");
        about.addActionListener(e -> JOptionPane.showMessageDialog(this,
                "PixForge 1.2.0\n纯 Java 图像处理工具库\n\n"
                        + "所有算法直接处理 BufferedImage，零运行时依赖。\n"
                        + "加速后端可插拔：内置 Vector，支持 ServiceLoader 扩展 OpenCL/CUDA/Vulkan。\n"
                        + "当前后端：" + Pix.acceleratorName() + " " + Pix.accelerators(),
                "关于 PixForge", JOptionPane.INFORMATION_MESSAGE));
        help.add(about);

        bar.add(file);
        bar.add(samples);
        bar.add(analysis);
        bar.add(help);
        return bar;
    }

    private void showSelection(java.awt.Rectangle r) {
        status.setText("ROI: x=" + r.x + " y=" + r.y
                + " " + r.width + "×" + r.height
                + "   加速=" + Pix.acceleratorName());
    }

    private void showHistogram() {
        if (result == null) {
            return;
        }
        PlotPanel panel = new PlotPanel();
        panel.setImage(result);
        openPlot("直方图", panel);
    }

    private void showColorDiffHistogram() {
        if (result == null) {
            return;
        }
        PlotPanel panel = new PlotPanel();
        panel.setHistogram(Pix.colorDiffHistogram(result), "局部色差分布");
        openPlot("色差分布", panel);
    }

    private void showFeaturePicker() {
        if (result == null) {
            return;
        }
        Map<String, Supplier<float[]>> choices = featureChoices();
        Object[] labels = choices.keySet().toArray();
        String choice = (String) JOptionPane.showInputDialog(this, "选择特征类型", "特征预览",
                JOptionPane.PLAIN_MESSAGE, null, labels, labels[labels.length - 1]);
        if (choice != null) {
            showFeature(choices.get(choice), choice);
        }
    }

    private Map<String, Supplier<float[]>> featureChoices() {
        Map<String, Supplier<float[]>> choices = new LinkedHashMap<>();
        for (Features.FeatureType type : Features.FeatureType.values()) {
            choices.put(featureLabel(type), () -> Features.extract(result, type));
        }
        choices.put("HOG", () -> Features.hog(result));
        choices.put("LBP", () -> Features.lbp(result));
        choices.put("LBP 统一模式", () -> Features.lbpUniform(result));
        return choices;
    }

    private static String featureLabel(Features.FeatureType type) {
        return switch (type) {
            case STATISTICAL -> "统计 STATISTICAL";
            case TEXTURE -> "纹理 TEXTURE (GLCM)";
            case SHAPE -> "形状 SHAPE";
            case COLOR -> "颜色 COLOR";
            case FREQUENCY -> "频域 FREQUENCY (FFT)";
            case WAVELET -> "小波 WAVELET (Haar)";
            case GRADIENT -> "梯度 GRADIENT";
            case HISTOGRAM -> "灰度直方图 HISTOGRAM";
        };
    }

    private void showFeature(Supplier<float[]> supplier, String name) {
        if (result == null) {
            return;
        }
        float[] values = supplier.get();
        if (values == null || values.length == 0) {
            JOptionPane.showMessageDialog(this, "该特征在当前图像上无数据", name,
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        double[] series = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            series[i] = values[i];
        }
        PlotPanel panel = new PlotPanel();
        panel.setSeries(series, name + " · " + values.length + " 维");
        openPlot("特征预览 - " + name, panel);
    }

    private void openPlot(String title, PlotPanel panel) {
        JFrame frame = new JFrame(title);
        frame.setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        frame.setSize(760, 420);
        frame.add(panel);
        frame.setLocationRelativeTo(this);
        frame.setVisible(true);
    }

    // --------------------------------------------------------------------- ops

    private void registerOps() {
        add("灰度", (img, p) -> Pix.grayscale(img));
        add("反色", (img, p) -> Pix.invert(img));
        add("Sepia 怀旧", (img, p) -> Pix.sepia(img));
        add("透明度", (img, p) -> Pix.alpha(img, (int) p[0]),
                param("Alpha", 0, 255, 160, 5));
        add("RGB 通道偏移", (img, p) -> Pix.adjustChannels(img, (int) p[0],
                        (int) p[1], (int) p[2]),
                param("红", -255, 255, 0, 5), param("绿", -255, 255, 0, 5),
                param("蓝", -255, 255, 0, 5));
        add("HSV 调整", (img, p) -> Pix.adjustHsv(img, p[0], p[1], p[2]),
                param("色相°", -180, 180, 30, 5), param("饱和度%", -100, 100, 0, 5),
                param("明度%", -100, 100, 0, 5));
        add("比例灰度", (img, p) -> Pix.grayscale(img, p[0], p[1], p[2]),
                param("红权重", 0, 1, 0.299, 0.01), param("绿权重", 0, 1, 0.587, 0.01),
                param("蓝权重", 0, 1, 0.114, 0.01));
        add("亮度", (img, p) -> Pix.brightness(img, (int) p[0]),
                param("增量", -120, 120, 20, 5));
        add("对比度", (img, p) -> Pix.contrast(img, p[0]),
                param("系数", 0.2, 3.0, 1.2, 0.1));
        add("Gamma", (img, p) -> Pix.gamma(img, p[0]),
                param("gamma", 0.2, 3.0, 1.0, 0.1));
        add("色调分离", (img, p) -> Pix.posterize(img, (int) p[0]),
                param("等级", 2, 16, 4, 1));
        add("对数变换", (img, p) -> Pix.logTransform(img, p[0]),
                param("底数", 2, 20, 10, 0.5));
        add("直方图均衡", (img, p) -> Pix.histEqualize(img));
        add("CLAHE", (img, p) -> Pix.clahe(img, (int) p[0], (int) p[1], p[2]),
                param("分块 X", 1, 16, 8, 1), param("分块 Y", 1, 16, 8, 1),
                param("裁剪系数", 0, 10, 2, 0.5));
        add("对比拉伸", (img, p) -> Pix.contrastStretch(img));

        add("阈值", (img, p) -> Pix.threshold(img, (int) p[0]),
                param("阈值", 0, 255, 128, 1));
        add("Otsu 自动阈值", (img, p) -> Pix.otsu(img));
        add("自适应均值", (img, p) -> Pix.adaptiveThreshold(img, (int) p[0], p[1]),
                param("窗口", 3, 61, 15, 2), param("C", -20, 40, 8, 1));
        add("Sauvola", (img, p) -> Pix.sauvola(img, (int) p[0], p[1]),
                param("窗口", 3, 61, 15, 2), param("k", 0, 0.6, 0.2, 0.02));
        add("Niblack", (img, p) -> Pix.niblack(img, (int) p[0], p[1]),
                param("窗口", 3, 61, 15, 2), param("k", 0, 0.6, 0.2, 0.02));
        add("Bernsen", (img, p) -> Pix.bernsen(img, (int) p[0], p[1], (int) p[2]),
                param("窗口", 3, 61, 15, 2), param("权重", 0, 1, 0.5, 0.05),
                param("最小对比", 0, 120, 30, 2));

        add("均值模糊", (img, p) -> Pix.boxBlur(img, (int) p[0]),
                param("半径", 1, 20, 2, 1));
        add("高斯模糊", (img, p) -> Pix.gaussianBlur(img, p[0]),
                param("sigma", 0.3, 10, 1.5, 0.1));
        add("中值滤波", (img, p) -> Pix.medianBlur(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("双边滤波", (img, p) -> Pix.bilateral(img, (int) p[0], p[1], p[2]),
                param("半径", 1, 10, 3, 1), param("空间 sigma", 0.5, 10, 2, 0.5),
                param("颜色 sigma", 5, 120, 25, 5));
        add("最小值滤波", (img, p) -> Pix.minBlur(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("最大值滤波", (img, p) -> Pix.maxBlur(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("众数滤波", (img, p) -> Pix.modeBlur(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("马赛克", (img, p) -> Pix.mosaic(img, (int) p[0]),
                param("块大小", 2, 64, 8, 1));
        add("加盐噪声", (img, p) -> Pix.salt(img, (int) p[0], 0xFFFF4040),
                param("数量", 0, 5000, 500, 50));
        add("锐化", (img, p) -> Pix.sharpen(img, (float) p[0]),
                param("强度", 0, 3, 1, 0.1));
        add("浮雕", (img, p) -> Pix.emboss(img));

        add("Sobel 边缘", (img, p) -> Pix.sobel(img));
        add("Prewitt 边缘", (img, p) -> Pix.prewitt(img));
        add("Laplacian 边缘", (img, p) -> Pix.laplacian(img));
        add("Canny 边缘", (img, p) -> Pix.canny(img, p[0], p[1]),
                param("低阈值", 0, 255, 50, 5), param("高阈值", 0, 255, 150, 5));

        add("膨胀", (img, p) -> Pix.dilate(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("腐蚀", (img, p) -> Pix.erode(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("开运算", (img, p) -> Pix.open(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("闭运算", (img, p) -> Pix.close(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("形态学梯度", (img, p) -> Pix.morphGradient(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("顶帽", (img, p) -> Pix.topHat(img, (int) p[0]),
                param("半径", 1, 10, 1, 1));
        add("USM 锐化", (img, p) -> Pix.unsharpMask(img, p[0], p[1]),
                param("sigma", 0.3, 5, 1.2, 0.1), param("强度", 0, 3, 1, 0.1));
        add("连通域标记", (img, p) -> Pix.labelComponents(img, (int) p[0], (int) p[1]),
                param("前景阈值", 0, 255, 128, 1), param("最小面积", 0, 200, 10, 1));
        add("连通域外接框", (img, p) -> Visuals.componentOverlay(img, (int) p[0], (int) p[1]),
                param("前景阈值", 0, 255, 128, 1), param("最小面积", 0, 200, 10, 1));
        add("轮廓与孔洞", (img, p) -> Visuals.regionOverlay(img, (int) p[0], (int) p[1]),
                param("前景阈值", 0, 255, 128, 1), param("最小面积", 0, 3000, 50, 10));
        add("区域三角剖分", (img, p) -> Visuals.triangulationOverlay(img, (int) p[0], (int) p[1]),
                param("前景阈值", 0, 255, 128, 1), param("最小面积", 0, 3000, 50, 10));
        add("Delaunay（采样）", (img, p) -> Visuals.delaunayOverlay(img, (int) p[0], (int) p[1]),
                param("前景阈值", 0, 255, 128, 1), param("采样步长", 4, 40, 12, 2));
        add("骨架化", (img, p) -> Pix.skeletonize(img));
        add("ORB 关键点", (img, p) -> Visuals.keypointOverlay(img));
        add("SIFT 关键点", (img, p) -> Visuals.siftOverlay(img));

        add("旋转", (img, p) -> Pix.rotate(img, p[0]),
                param("角度", -180, 180, 15, 1));
        add("旋转（扩展画布）", (img, p) -> Pix.rotate(img, p[0], true),
                param("角度", -180, 180, 15, 1));
        add("自动纠偏（deskew）", (img, p) -> Pix.deskew(img));
        add("缩放", (img, p) -> Pix.resize(img,
                        Math.max(1, (int) Math.round(img.getWidth() * p[0])),
                        Math.max(1, (int) Math.round(img.getHeight() * p[0]))),
                param("比例", 0.1, 2.0, 0.6, 0.05));
        add("缩放（AREA 高质量）", (img, p) -> Pix.resize(img,
                        Math.max(1, (int) Math.round(img.getWidth() * p[0])),
                        Math.max(1, (int) Math.round(img.getHeight() * p[0])),
                        Pix.Interpolation.AREA),
                param("比例", 0.1, 2.0, 0.6, 0.05));
        add("水平翻转", (img, p) -> Pix.flipHorizontal(img));
        add("垂直翻转", (img, p) -> Pix.flipVertical(img));
        add("四角透视矫正（演示四角）", (img, p) -> {
            double inset = p[0] / 100.0;
            double[] q = SampleImages.DEMO_QUAD.clone();
            for (int i = 0; i < 4; i++) {
                double cx = (q[2 * i] - 0.5) * (1 - inset) + 0.5;
                double cy = (q[2 * i + 1] - 0.5) * (1 - inset) + 0.5;
                q[2 * i] = cx * img.getWidth();
                q[2 * i + 1] = cy * img.getHeight();
            }
            return Pix.fourPointWarp(img, q);
        }, param("四角向内收缩 %", 0, 30, 0, 1));

        add("中央裁剪", (img, p) -> {
            int cw = Math.max(1, (int) Math.round(img.getWidth() * p[0]));
            int ch = Math.max(1, (int) Math.round(img.getHeight() * p[0]));
            return Pix.crop(img, (img.getWidth() - cw) / 2, (img.getHeight() - ch) / 2, cw, ch);
        }, param("保留比例", 0.3, 1, 0.7, 0.05));
        add("扩展画布", (img, p) -> Pix.pad(img, (int) p[0], 0xFFF5F5F5),
                param("边距", 0, 100, 20, 1));
        add("Letterbox 640×640", (img, p) -> Pix.letterbox(img, 640, 640).image());
        add("标注示例", (img, p) -> {
            BufferedImage marked = Draw.rect(img, 20, 20, img.getWidth() - 40, 70,
                    new Color(235, 60, 60), 3f);
            return Draw.text(marked, "PIXFORGE", 34, 76,
                    new Font("SansSerif", Font.BOLD, 36), Color.WHITE);
        });
        add("平移", (img, p) -> Pix.translate(img, (int) p[0], (int) p[1]),
                param("dx", -300, 300, 40, 5), param("dy", -300, 300, 40, 5));
        add("泛洪填充（中心）", (img, p) -> Pix.floodFill(img,
                        img.getWidth() / 2, img.getHeight() / 2, 0xFFFF4040, (int) p[0]),
                param("颜色容差", 0, 255, 20, 2));
        add("区域生长（中心偏上）", (img, p) -> Pix.regionGrow(img,
                        img.getWidth() / 2, img.getHeight() * 2 / 5, (int) p[0]),
                param("灰度容差", 0, 255, 30, 2));

        for (String name : ops.keySet()) {
            opBox.addItem(name);
        }
    }

    private void add(String name, BiFunction<BufferedImage, double[], BufferedImage> fn,
                     Param... params) {
        ops.put(name, new Op(name, params, fn));
    }

    private static Param param(String label, double min, double max, double def, double step) {
        return new Param(label, min, max, def, step);
    }

    private void rebuildParams() {
        paramPanel.removeAll();
        spinners.clear();
        Op op = ops.get((String) opBox.getSelectedItem());
        if (op != null) {
            for (Param p : op.params) {
                paramPanel.add(new JLabel(p.label));
                JSpinner spinner = new JSpinner(new SpinnerNumberModel(p.def, p.min, p.max, p.step));
                spinner.setPreferredSize(new Dimension(82, 26));
                spinners.add(spinner);
                paramPanel.add(spinner);
            }
        }
        paramPanel.revalidate();
        paramPanel.repaint();
    }

    private void applyOp() {
        if (source == null) {
            return;
        }
        Op op = ops.get((String) opBox.getSelectedItem());
        if (op == null) {
            return;
        }
        double[] values = new double[spinners.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = ((Number) spinners.get(i).getValue()).doubleValue();
        }
        BufferedImage input = source;
        int ticket = ++generation;
        if (worker != null) {
            worker.cancel(true);
        }
        applyButton.setEnabled(false);
        status.setText("处理中…");
        worker = new SwingWorker<>() {
            @Override
            protected BufferedImage doInBackground() {
                long t0 = System.nanoTime();
                BufferedImage out = op.fn.apply(input, values);
                lastMs = (System.nanoTime() - t0) / 1_000_000;
                return out;
            }

            @Override
            protected void done() {
                if (ticket != generation) {
                    return;
                }
                try {
                    result = get();
                    resultView.setImage(result);
                    status.setText(input.getWidth() + "×" + input.getHeight()
                            + "   " + op.name + "   " + lastMs + " ms"
                            + "   加速=" + Pix.acceleratorName());
                } catch (Exception ex) {
                    status.setText("失败: " + ex.getMessage());
                    JOptionPane.showMessageDialog(Demo.this, ex, "处理失败",
                            JOptionPane.ERROR_MESSAGE);
                } finally {
                    applyButton.setEnabled(true);
                }
            }

            private long lastMs;
        };
        worker.execute();
    }

    // ------------------------------------------------------------------ samples

    private void loadSample(String name) {
        BufferedImage img = switch (name == null ? "" : name) {
            case "噪声图" -> SampleImages.noisy();
            case "扫描文档" -> SampleImages.document();
            case "透视文档" -> SampleImages.perspectiveScene();
            case "几何图形" -> SampleImages.geometryShapes();
            default -> SampleImages.synthetic();
        };
        source = img;
        result = img;
        originalView.setImage(img);
        resultView.setImage(img);
        generation++;
        if (worker != null) {
            worker.cancel(true);
        }
        status.setText(img.getWidth() + "×" + img.getHeight() + "   " + name
                + "   加速=" + Pix.acceleratorName());
        if (opBox.getSelectedItem() != null && autoApply.isSelected()) {
            applyOp();
        }
    }

    private void openImage() {
        JFileChooser chooser = new JFileChooser(new File("."));
        chooser.setFileFilter(new FileNameExtensionFilter(
                "图片 (*.png, *.jpg, *.jpeg, *.bmp, *.gif)", "png", "jpg", "jpeg", "bmp", "gif"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File file = chooser.getSelectedFile();
            status.setText("打开中… " + file.getName());
            new SwingWorker<BufferedImage, Void>() {
                @Override
                protected BufferedImage doInBackground() {
                    return Pix.read(file);
                }

                @Override
                protected void done() {
                    try {
                        BufferedImage img = get();
                        source = img;
                        result = img;
                        originalView.setImage(img);
                        resultView.setImage(img);
                        generation++;
                        status.setText(img.getWidth() + "×" + img.getHeight() + "   "
                                + file.getName());
                        if (autoApply.isSelected() && opBox.getSelectedItem() != null) {
                            applyOp();
                        }
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(Demo.this, ex, "打开失败",
                                JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
        }
    }

    private void saveImage() {
        if (result == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser(new File("."));
        chooser.setSelectedFile(new File("pixforge-result.png"));
        chooser.setFileFilter(new FileNameExtensionFilter("PNG / JPEG", "png", "jpg", "jpeg"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selected = chooser.getSelectedFile();
            File file = selected.getName().contains(".") ? selected
                    : new File(selected.getPath() + ".png");
            BufferedImage snapshot = result;
            status.setText("保存中… " + file.getName());
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() {
                    Pix.write(snapshot, file);
                    return null;
                }

                @Override
                protected void done() {
                    try {
                        get();
                        status.setText("已保存: " + file.getAbsolutePath());
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(Demo.this, ex, "保存失败",
                                JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
        }
    }

}
