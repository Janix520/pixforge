package com.pixforge.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.ToolTipManager;

/**
 * 可复用 Swing 图像查看器：自适应窗口、滚轮缩放、拖拽平移、双击复位、
 * 透明棋盘格背景与像素坐标/颜色提示。
 */
public class ImageViewer extends JComponent {

    private BufferedImage image;
    private boolean fit = true;
    private double scale = 1;
    private double offsetX;
    private double offsetY;
    private boolean smooth = true;
    private Color background = new Color(26, 28, 32);
    private int margin = 12;
    private int dragX;
    private int dragY;
    private boolean dragging;
    private Rectangle selection;
    private Consumer<Rectangle> selectionListener;
    private boolean selecting;
    private int selectStartX;
    private int selectStartY;

    public ImageViewer() {
        setPreferredSize(new Dimension(600, 500));
        setMinimumSize(new Dimension(120, 120));
        setToolTipText("");
        ToolTipManager.sharedInstance().registerComponent(this);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (image != null && e.getButton() == MouseEvent.BUTTON1) {
                    if (e.isShiftDown()) {
                        int[] p = imagePoint(e.getX(), e.getY());
                        selectStartX = p[0];
                        selectStartY = p[1];
                        selection = new Rectangle(p[0], p[1], 0, 0);
                        selecting = true;
                        repaint();
                        return;
                    }
                    if (fit) {
                        double s = fitScale();
                        offsetX = (getWidth() - image.getWidth() * s) / 2;
                        offsetY = (getHeight() - image.getHeight() * s) / 2;
                        scale = s;
                        fit = false;
                    }
                    dragX = e.getX();
                    dragY = e.getY();
                    dragging = true;
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (selecting) {
                    selecting = false;
                    if (selection != null && selection.width > 0 && selection.height > 0
                            && selectionListener != null) {
                        selectionListener.accept(new Rectangle(selection));
                    }
                    repaint();
                    return;
                }
                dragging = false;
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (selecting) {
                    int[] p = imagePoint(e.getX(), e.getY());
                    int x = Math.min(selectStartX, p[0]);
                    int y = Math.min(selectStartY, p[1]);
                    int w = Math.min(image.getWidth() - x,
                            Math.abs(p[0] - selectStartX) + 1);
                    int h = Math.min(image.getHeight() - y,
                            Math.abs(p[1] - selectStartY) + 1);
                    selection = new Rectangle(x, y, w, h);
                    repaint();
                    return;
                }
                if (dragging) {
                    offsetX += e.getX() - dragX;
                    offsetY += e.getY() - dragY;
                    dragX = e.getX();
                    dragY = e.getY();
                    repaint();
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    resetView();
                }
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                if (image == null) {
                    return;
                }
                if (fit) {
                    double s = fitScale();
                    offsetX = (getWidth() - image.getWidth() * s) / 2;
                    offsetY = (getHeight() - image.getHeight() * s) / 2;
                    scale = s;
                    fit = false;
                }
                double old = scale;
                double factor = Math.pow(1.12, -e.getPreciseWheelRotation());
                double next = Math.max(0.02, Math.min(64, old * factor));
                double imgX = (e.getX() - offsetX) / old;
                double imgY = (e.getY() - offsetY) / old;
                offsetX = e.getX() - imgX * next;
                offsetY = e.getY() - imgY * next;
                scale = next;
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    public BufferedImage getImage() {
        return image;
    }

    public void setImage(BufferedImage image) {
        this.image = image;
        selection = null;
        resetView();
    }

    /** 当前 ROI（图像坐标）；没有框选时为 null。 */
    public Rectangle getSelection() {
        return selection == null ? null : new Rectangle(selection);
    }

    /** 设置 ROI（图像坐标），会自动裁剪到图像范围。 */
    public void setSelection(Rectangle rect) {
        if (rect == null || image == null) {
            selection = null;
            repaint();
            return;
        }
        int x = Math.max(0, rect.x);
        int y = Math.max(0, rect.y);
        int x2 = Math.min(image.getWidth(), rect.x + rect.width);
        int y2 = Math.min(image.getHeight(), rect.y + rect.height);
        selection = x2 <= x || y2 <= y ? null : new Rectangle(x, y, x2 - x, y2 - y);
        repaint();
    }

    public void clearSelection() {
        selection = null;
        repaint();
    }

    /** Shift + 拖拽框选结束后的回调（图像坐标）。 */
    public void setSelectionListener(Consumer<Rectangle> listener) {
        this.selectionListener = listener;
    }

    public boolean isFitToWindow() {
        return fit;
    }

    public void setFitToWindow(boolean fit) {
        this.fit = fit;
        if (fit) {
            repaint();
        }
    }

    public double getZoom() {
        return fit ? fitScale() : scale;
    }

    public void setZoom(double zoom) {
        if (image == null) {
            return;
        }
        scale = Math.max(0.02, Math.min(64, zoom));
        fit = false;
        offsetX = (getWidth() - image.getWidth() * scale) / 2;
        offsetY = (getHeight() - image.getHeight() * scale) / 2;
        repaint();
    }

    public void resetView() {
        fit = true;
        repaint();
    }

    public void setSmooth(boolean smooth) {
        this.smooth = smooth;
        repaint();
    }

    public void setBackground(Color background) {
        this.background = background;
        repaint();
    }

    public void setMargin(int margin) {
        this.margin = Math.max(0, margin);
        repaint();
    }

    private double fitScale() {
        if (image == null) {
            return 1;
        }
        double availW = Math.max(1, getWidth() - margin * 2.0);
        double availH = Math.max(1, getHeight() - margin * 2.0);
        double sw = availW / Math.max(1, image.getWidth());
        double sh = availH / Math.max(1, image.getHeight());
        return Math.max(1e-4, Math.min(64, Math.min(sw, sh)));
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setColor(background);
        g2.fillRect(0, 0, getWidth(), getHeight());
        if (image == null) {
            g2.dispose();
            return;
        }
        double s = fit ? fitScale() : scale;
        int dw = Math.max(1, (int) Math.round(image.getWidth() * s));
        int dh = Math.max(1, (int) Math.round(image.getHeight() * s));
        int dx = fit ? (getWidth() - dw) / 2 : (int) Math.round(offsetX);
        int dy = fit ? (getHeight() - dh) / 2 : (int) Math.round(offsetY);

        int tile = 10;
        int x0 = Math.max(dx, 0), y0 = Math.max(dy, 0);
        int x1 = Math.min(dx + dw, getWidth()), y1 = Math.min(dy + dh, getHeight());
        for (int y = y0; y < y1; y += tile) {
            for (int x = x0; x < x1; x += tile) {
                int tx = (x - dx) / tile, ty = (y - dy) / tile;
                boolean dark = (tx + ty) % 2 == 0;
                g2.setColor(dark ? new Color(58, 60, 64) : new Color(72, 74, 78));
                g2.fillRect(x, y, Math.min(tile, dx + dw - x), Math.min(tile, dy + dh - y));
            }
        }
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, smooth
                ? RenderingHints.VALUE_INTERPOLATION_BILINEAR
                : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(image, dx, dy, dw, dh, null);
        g2.setColor(new Color(120, 124, 130));
        g2.setStroke(new BasicStroke(1f));
        g2.drawRect(dx, dy, dw, dh);

        if (selection != null) {
            int rx = dx + (int) Math.round(selection.x * s);
            int ry = dy + (int) Math.round(selection.y * s);
            int rw = Math.max(1, (int) Math.round(selection.width * s));
            int rh = Math.max(1, (int) Math.round(selection.height * s));
            g2.setColor(new Color(60, 140, 255, 55));
            g2.fillRect(rx, ry, rw, rh);
            g2.setColor(new Color(60, 140, 255, 230));
            g2.setStroke(new BasicStroke(1.5f));
            g2.drawRect(rx, ry, rw, rh);
        }
        g2.dispose();
    }

    private int[] imagePoint(int screenX, int screenY) {
        double s = fit ? fitScale() : scale;
        int dw = Math.max(1, (int) Math.round(image.getWidth() * s));
        int dh = Math.max(1, (int) Math.round(image.getHeight() * s));
        int dx = fit ? (getWidth() - dw) / 2 : (int) Math.round(offsetX);
        int dy = fit ? (getHeight() - dh) / 2 : (int) Math.round(offsetY);
        int ix = (int) Math.floor((screenX - dx) / s);
        int iy = (int) Math.floor((screenY - dy) / s);
        return new int[]{
                Math.max(0, Math.min(image.getWidth() - 1, ix)),
                Math.max(0, Math.min(image.getHeight() - 1, iy))
        };
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        if (image == null) {
            return null;
        }
        double s = fit ? fitScale() : scale;
        int dw = Math.max(1, (int) Math.round(image.getWidth() * s));
        int dh = Math.max(1, (int) Math.round(image.getHeight() * s));
        int dx = fit ? (getWidth() - dw) / 2 : (int) Math.round(offsetX);
        int dy = fit ? (getHeight() - dh) / 2 : (int) Math.round(offsetY);
        int ix = (int) Math.floor((event.getX() - dx) / s);
        int iy = (int) Math.floor((event.getY() - dy) / s);
        if (ix < 0 || iy < 0 || ix >= image.getWidth() || iy >= image.getHeight()) {
            return null;
        }
        int p = image.getRGB(ix, iy);
        return "x=" + ix + " y=" + iy + "  RGB=(" + (p >> 16 & 0xFF) + ","
                + (p >> 8 & 0xFF) + "," + (p & 0xFF) + ")";
    }
}
