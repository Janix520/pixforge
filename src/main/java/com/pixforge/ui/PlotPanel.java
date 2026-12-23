package com.pixforge.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;

/**
 * 轻量绘图面板：RGB 直方图、单通道直方图或任意特征序列预览。
 * 无第三方依赖，可直接放入 Swing 窗口或离屏渲染成图片。
 */
public class PlotPanel extends JComponent {

    private enum Mode { IMAGE, HISTOGRAM, SERIES }

    private Mode mode = Mode.SERIES;
    private int[][] channels;
    private int[] histogram;
    private double[] series;
    private String title = "";

    public PlotPanel() {
        setPreferredSize(new java.awt.Dimension(640, 360));
        setFont(new Font("Microsoft YaHei", Font.PLAIN, 12));
    }

    public PlotPanel(BufferedImage image) {
        this();
        setImage(image);
    }

    public void setImage(BufferedImage image) {
        if (image == null) {
            channels = null;
            mode = Mode.SERIES;
            series = null;
            title = "";
        } else {
            int w = image.getWidth(), h = image.getHeight();
            int[] data = image.getRGB(0, 0, w, h, null, 0, w);
            int[][] hist = new int[3][256];
            for (int p : data) {
                hist[0][(p >> 16) & 0xFF]++;
                hist[1][(p >> 8) & 0xFF]++;
                hist[2][p & 0xFF]++;
            }
            channels = hist;
            mode = Mode.IMAGE;
            title = "RGB Histogram";
        }
        repaint();
    }

    public void setHistogram(int[] bins, String title) {
        histogram = bins == null ? null : bins.clone();
        series = null;
        channels = null;
        mode = Mode.HISTOGRAM;
        this.title = title == null ? "Histogram" : title;
        repaint();
    }

    public void setSeries(double[] values, String title) {
        series = values == null ? null : values.clone();
        histogram = null;
        channels = null;
        mode = Mode.SERIES;
        this.title = title == null ? "Series" : title;
        repaint();
    }

    public void setTitle(String title) {
        this.title = title == null ? "" : title;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, getWidth(), getHeight());
        int left = 48, right = 16, top = 34, bottom = 30;
        int pw = Math.max(1, getWidth() - left - right);
        int ph = Math.max(1, getHeight() - top - bottom);
        int x0 = left, y0 = top + ph;

        g.setColor(new Color(35, 38, 44));
        g.setFont(getFont().deriveFont(Font.BOLD, 13f));
        g.drawString(title, left, 20);

        int n = count();
        if (n == 0) {
            g.setColor(new Color(140, 144, 150));
            g.drawString("no data", x0, y0 - 10);
            g.dispose();
            return;
        }
        double max = maxValue();
        if (max <= 0) {
            max = 1;
        }

        g.setColor(new Color(232, 235, 240));
        g.setStroke(new BasicStroke(1f));
        for (int i = 0; i <= 4; i++) {
            int y = top + ph * i / 4;
            g.drawLine(left, y, left + pw, y);
            g.setColor(new Color(120, 124, 130));
            g.setFont(getFont().deriveFont(10f));
            g.drawString(format(max * (4 - i) / 4), 6, y + 4);
            g.setColor(new Color(232, 235, 240));
        }
        g.setColor(new Color(90, 94, 100));
        g.drawLine(x0, top, x0, y0);
        g.drawLine(x0, y0, x0 + pw, y0);

        if (mode == Mode.IMAGE && channels != null) {
            drawSeries(g, channels[0], 0, max, new Color(220, 60, 60), left, pw, top, ph, 256);
            drawSeries(g, channels[1], 0, max, new Color(60, 180, 90), left, pw, top, ph, 256);
            drawSeries(g, channels[2], 0, max, new Color(60, 110, 230), left, pw, top, ph, 256);
            drawXLabels(g, "0", "64", "128", "192", "255", left, pw, y0);
        } else if (mode == Mode.HISTOGRAM && histogram != null) {
            drawSeries(g, histogram, 0, max, new Color(40, 120, 200), left, pw, top, ph,
                    histogram.length);
            int last = histogram.length - 1;
            drawXLabels(g, "0", String.valueOf(last / 4), String.valueOf(last / 2),
                    String.valueOf(last * 3 / 4), String.valueOf(last), left, pw, y0);
        } else if (mode == Mode.SERIES && series != null) {
            drawBars(g, series, max, left, pw, top, ph);
            int last = series.length - 1;
            drawXLabels(g, "0", String.valueOf(last / 4), String.valueOf(last / 2),
                    String.valueOf(last * 3 / 4), String.valueOf(last), left, pw, y0);
        }
        g.dispose();
    }

    private int count() {
        if (mode == Mode.IMAGE && channels != null) {
            return 256;
        }
        if (mode == Mode.HISTOGRAM && histogram != null) {
            return histogram.length;
        }
        if (mode == Mode.SERIES && series != null) {
            return series.length;
        }
        return 0;
    }

    private double maxValue() {
        double max = 0;
        if (mode == Mode.IMAGE && channels != null) {
            for (int[] ch : channels) {
                for (int v : ch) {
                    max = Math.max(max, v);
                }
            }
        } else if (mode == Mode.HISTOGRAM && histogram != null) {
            for (int v : histogram) {
                max = Math.max(max, v);
            }
        } else if (mode == Mode.SERIES && series != null) {
            for (double v : series) {
                v = Math.abs(v);
                if (Double.isFinite(v)) {
                    max = Math.max(max, v);
                }
            }
        }
        return max;
    }

    private void drawSeries(Graphics2D g, int[] values, int from, double max, Color color,
                            int left, int pw, int top, int ph, int n) {
        if (n < 2) {
            return;
        }
        g.setColor(color);
        g.setStroke(new BasicStroke(1.4f));
        int prevX = left;
        int prevY = top + ph - (int) Math.round(ph * Math.min(1, values[0] / max));
        for (int i = 1; i < n; i++) {
            int x = left + (int) Math.round(pw * i / (double) (n - 1));
            int y = top + ph - (int) Math.round(ph * Math.min(1, values[i] / max));
            g.drawLine(prevX, prevY, x, y);
            prevX = x;
            prevY = y;
        }
    }

    private void drawBars(Graphics2D g, double[] values, double max,
                          int left, int pw, int top, int ph) {
        int n = values.length;
        g.setColor(new Color(45, 130, 190));
        if (n <= 512) {
            double barW = pw / (double) n;
            for (int i = 0; i < n; i++) {
                double v = Math.abs(values[i]);
                v = Double.isFinite(v) ? Math.min(1, v / max) : 0;
                int h = (int) Math.round(ph * v);
                g.fillRect(left + (int) Math.round(i * barW), top + ph - h,
                        Math.max(1, (int) Math.ceil(barW)), h);
            }
        } else {
            g.setStroke(new BasicStroke(1.2f));
            int prevX = left, prevY = top + ph - (int) Math.round(ph * finiteRatio(values[0], max));
            for (int i = 1; i < n; i++) {
                int x = left + (int) Math.round(pw * i / (double) (n - 1));
                int y = top + ph - (int) Math.round(ph * finiteRatio(values[i], max));
                g.drawLine(prevX, prevY, x, y);
                prevX = x;
                prevY = y;
            }
        }
    }

    private void drawXLabels(Graphics2D g, String a, String b, String c, String d, String e,
                             int left, int pw, int y0) {
        g.setColor(new Color(110, 114, 120));
        g.setFont(getFont().deriveFont(10f));
        int[] xs = {left, left + pw / 4, left + pw / 2, left + pw * 3 / 4, left + pw};
        String[] labels = {a, b, c, d, e};
        for (int i = 0; i < 5; i++) {
            int tw = g.getFontMetrics().stringWidth(labels[i]);
            g.drawString(labels[i], xs[i] - tw / 2, y0 + 18);
        }
    }

    private static double finiteRatio(double v, double max) {
        v = Math.abs(v);
        return Double.isFinite(v) ? Math.min(1, v / max) : 0;
    }

    private static String format(double v) {
        if (!Double.isFinite(v)) {
            return "n/a";
        }
        if (v >= 1_000_000) {
            return String.format("%.1fM", v / 1_000_000);
        }
        if (v >= 1000) {
            return String.format("%.1fk", v / 1000);
        }
        if (v >= 100) {
            return String.valueOf(Math.round(v));
        }
        return String.format("%.2f", v);
    }
}
