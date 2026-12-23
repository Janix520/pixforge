package com.pixforge;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * 轻量标注/绘制工具：文字、矩形、圆、直线、多边形与叠加图片。
 * 所有方法返回新图，不修改输入。
 */
public final class Draw {

    private Draw() {
    }

    public static BufferedImage text(BufferedImage img, String text, int x, int y,
                                     Font font, Color color) {
        if (img == null || text == null) {
            return null;
        }
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        if (font != null) {
            g.setFont(font);
        }
        if (color != null) {
            g.setColor(color);
        }
        g.drawString(text, x, y);
        g.dispose();
        return out;
    }

    /**
     * 自动换行文字；y 为第一行基线，maxWidth 为像素宽度，lineHeight<=0 时使用字体行高。
     */
    public static BufferedImage textWrapped(BufferedImage img, String text, int x, int y,
                                            int maxWidth, int lineHeight,
                                            Font font, Color color) {
        if (img == null || text == null) {
            return null;
        }
        if (maxWidth < 1) {
            throw new IllegalArgumentException("maxWidth must be >= 1: " + maxWidth);
        }
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        if (font != null) {
            g.setFont(font);
        }
        if (color != null) {
            g.setColor(color);
        }
        java.awt.FontMetrics fm = g.getFontMetrics();
        int lh = lineHeight > 0 ? lineHeight : fm.getHeight();
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String paragraph : text.split("\\R", -1)) {
            if (paragraph.isBlank()) {
                lines.add("");
                continue;
            }
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.split(" ")) {
                String candidate = line.length() == 0 ? word : line + " " + word;
                if (fm.stringWidth(candidate) <= maxWidth) {
                    if (line.length() > 0) {
                        line.append(' ');
                    }
                    line.append(word);
                } else {
                    if (line.length() > 0) {
                        lines.add(line.toString());
                        line.setLength(0);
                    }
                    if (fm.stringWidth(word) <= maxWidth) {
                        line.append(word);
                    } else {
                        StringBuilder chunk = new StringBuilder();
                        for (int i = 0; i < word.length(); i++) {
                            char c = word.charAt(i);
                            if (chunk.length() > 0
                                    && fm.stringWidth(chunk.toString() + c) > maxWidth) {
                                lines.add(chunk.toString());
                                chunk.setLength(0);
                            }
                            chunk.append(c);
                        }
                        line.append(chunk);
                    }
                }
            }
            if (line.length() > 0) {
                lines.add(line.toString());
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(lines.get(i), x, y + i * lh);
        }
        g.dispose();
        return out;
    }

    public static BufferedImage rect(BufferedImage img, int x, int y, int width, int height,
                                     Color color, float strokeWidth) {
        if (img == null) {
            return null;
        }
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        g.setColor(color);
        g.setStroke(new BasicStroke(strokeWidth));
        g.drawRect(x, y, width, height);
        g.dispose();
        return out;
    }

    public static BufferedImage rect(BufferedImage img, int x, int y, int width, int height,
                                     Color color) {
        return rect(img, x, y, width, height, color, 1f);
    }

    public static BufferedImage fillRect(BufferedImage img, int x, int y, int width, int height,
                                         Color color) {
        if (img == null) {
            return null;
        }
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        g.setColor(color);
        g.fillRect(x, y, width, height);
        g.dispose();
        return out;
    }

    public static BufferedImage circle(BufferedImage img, int cx, int cy, int radius,
                                       Color color, boolean fill) {
        if (img == null) {
            return null;
        }
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        g.setColor(color);
        if (fill) {
            g.fillOval(cx - radius, cy - radius, radius * 2, radius * 2);
        } else {
            g.drawOval(cx - radius, cy - radius, radius * 2, radius * 2);
        }
        g.dispose();
        return out;
    }

    public static BufferedImage line(BufferedImage img, int x1, int y1, int x2, int y2,
                                     Color color, float strokeWidth) {
        if (img == null) {
            return null;
        }
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        g.setColor(color);
        g.setStroke(new BasicStroke(strokeWidth));
        g.drawLine(x1, y1, x2, y2);
        g.dispose();
        return out;
    }

    public static BufferedImage polygon(BufferedImage img, List<Pix.Point> points,
                                        Color color, boolean fill) {
        if (img == null) {
            return null;
        }
        if (points == null || points.size() < 3) {
            return Pix.copy(img);
        }
        BufferedImage out = Pix.copy(img);
        Graphics2D g = gfx(out);
        Path2D path = new Path2D.Double();
        path.moveTo(points.get(0).x(), points.get(0).y());
        for (int i = 1; i < points.size(); i++) {
            path.lineTo(points.get(i).x(), points.get(i).y());
        }
        path.closePath();
        g.setColor(color);
        if (fill) {
            g.fill(path);
        } else {
            g.draw(path);
        }
        g.dispose();
        return out;
    }

    public static BufferedImage image(BufferedImage base, BufferedImage overlay, int x, int y) {
        if (base == null) {
            return null;
        }
        if (overlay == null) {
            return Pix.copy(base);
        }
        return image(base, overlay, x, y, overlay.getWidth(), overlay.getHeight());
    }

    public static BufferedImage image(BufferedImage base, BufferedImage overlay,
                                      int x, int y, int width, int height) {
        if (base == null) {
            return null;
        }
        if (overlay == null) {
            return Pix.copy(base);
        }
        BufferedImage out = Pix.copy(base);
        Graphics2D g = gfx(out);
        g.drawImage(overlay, x, y, width, height, null);
        g.dispose();
        return out;
    }

    private static Graphics2D gfx(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        return g;
    }
}
