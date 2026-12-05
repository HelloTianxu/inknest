package com.slisea.inkui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;

/**
 * Monochrome geometric vector icon button drawn in raw physical pixels (>= 64x64 px touch zone).
 *
 * <p>Extends {@link JPanel} to bypass AGUI button look-and-feel interference completely.
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkIconButton extends JPanel {
    public static final int ICON_MENU = 0;
    public static final int ICON_BACK = 1;
    public static final int ICON_PLUS = 2;
    public static final int ICON_GEAR = 3;
    public static final int ICON_MORE = 4;
    public static final int ICON_MODEL = 5;
    public static final int ICON_THINK = 6;
    public static final int ICON_GLOBE = 7;
    public static final int ICON_PREV = 8;
    public static final int ICON_NEXT = 9;

    private final int kind;
    private final int sizePx;
    private boolean framed;
    private boolean activeState;
    private boolean pressed;
    private final List<ActionListener> listeners = new ArrayList<ActionListener>();

    public InkIconButton(int kind) {
        this(kind, InkMetrics.MIN_TOUCH, false, null);
    }

    public InkIconButton(int kind, int sizePixels, boolean framed, Runnable onClick) {
        this.kind = kind;
        this.sizePx = Math.max(48, sizePixels);
        this.framed = framed;
        setOpaque(false);
        setBackground(InkMetrics.INK_WHITE);
        Dimension d = new Dimension(this.sizePx, this.sizePx);
        setPreferredSize(d);
        setMinimumSize(d);
        setMaximumSize(d);
        if (onClick != null) {
            onClick(onClick);
        }
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (isEnabled()) {
                    pressed = true;
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                boolean wasPressed = pressed;
                pressed = false;
                repaint();
                if (wasPressed && isEnabled() && contains(e.getPoint())) {
                    fireClick();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (pressed) {
                    pressed = false;
                    repaint();
                }
            }
        });
    }

    public InkIconButton onClick(final Runnable action) {
        if (action != null) {
            listeners.add(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    action.run();
                }
            });
        }
        return this;
    }

    public void doClick() {
        if (isEnabled()) {
            fireClick();
        }
    }

    private void fireClick() {
        ActionEvent event = new ActionEvent(this, ActionEvent.ACTION_PERFORMED, accessibleLabel());
        List<ActionListener> snapshot = new ArrayList<ActionListener>(listeners);
        for (int i = 0; i < snapshot.size(); i++) {
            snapshot.get(i).actionPerformed(event);
        }
    }

    public InkIconButton setFramed(boolean value) {
        this.framed = value;
        repaint();
        return this;
    }

    public boolean isActiveState() {
        return activeState;
    }

    public InkIconButton setActiveState(boolean active) {
        this.activeState = active;
        repaint();
        return this;
    }

    public String accessibleLabel() {
        switch (kind) {
            case ICON_MENU: return "菜单";
            case ICON_BACK: return "返回";
            case ICON_PLUS: return "新建";
            case ICON_GEAR: return "设置";
            case ICON_MORE: return "更多";
            case ICON_MODEL: return "选择模型";
            case ICON_THINK: return "思考强度";
            case ICON_GLOBE: return "联网开关";
            case ICON_PREV: return "上一页";
            case ICON_NEXT: return "下一页";
            default: return "操作";
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            InkMetrics.configureGraphics(g);
            boolean enabled = isEnabled();
            boolean inverted = enabled && (activeState ^ pressed);
            int arc = Math.min(Math.min(w, h) - 2, InkMetrics.RADIUS_BTN * 2);
            if (inverted) {
                g.setColor(InkMetrics.INK_BLACK);
                g.fillRoundRect(1, 1, w - 2, h - 2, arc, arc);
            } else if (framed) {
                g.setColor(InkMetrics.INK_WHITE);
                g.fillRoundRect(1, 1, w - 2, h - 2, arc, arc);
                g.setColor(enabled ? InkMetrics.INK_BLACK : InkMetrics.INK_MUTED);
                g.setStroke(new BasicStroke(1.6f));
                g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
            }

            Color strokeColor = !enabled ? InkMetrics.INK_MUTED : (inverted ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK);
            g.setColor(strokeColor);
            int span = Math.min(w, h);
            float unit = span / 16f;
            float strokeW = Math.max(2.4f, span / 18f);
            g.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int cx = w / 2;
            int cy = h / 2;

            switch (kind) {
                case ICON_MENU:
                    for (int row = -1; row <= 1; row++) {
                        int y = cy + rd(row * 3.8 * unit);
                        g.drawLine(cx - rd(5 * unit), y, cx + rd(5 * unit), y);
                    }
                    break;
                case ICON_BACK:
                    g.drawLine(cx + rd(4.8 * unit), cy, cx - rd(4.5 * unit), cy);
                    g.drawLine(cx - rd(1.0 * unit), cy - rd(3.8 * unit), cx - rd(4.8 * unit), cy);
                    g.drawLine(cx - rd(1.0 * unit), cy + rd(3.8 * unit), cx - rd(4.8 * unit), cy);
                    break;
                case ICON_PLUS:
                    g.drawLine(cx - rd(4.8 * unit), cy, cx + rd(4.8 * unit), cy);
                    g.drawLine(cx, cy - rd(4.8 * unit), cx, cy + rd(4.8 * unit));
                    break;
                case ICON_GEAR:
                    g.drawOval(cx - rd(2.8 * unit), cy - rd(2.8 * unit), rd(5.6 * unit), rd(5.6 * unit));
                    for (int tooth = 0; tooth < 8; tooth++) {
                        double a = tooth * Math.PI / 4.0;
                        g.drawLine(cx + rd(Math.cos(a) * 3.5 * unit), cy + rd(Math.sin(a) * 3.5 * unit),
                                cx + rd(Math.cos(a) * 5.2 * unit), cy + rd(Math.sin(a) * 5.2 * unit));
                    }
                    break;
                case ICON_MORE:
                    for (int dot = -1; dot <= 1; dot++) {
                        int r = Math.max(3, rd(1.2 * unit));
                        g.fillOval(cx + rd(dot * 4.2 * unit) - r, cy - r, r * 2, r * 2);
                    }
                    break;
                case ICON_MODEL:
                    g.draw(new RoundRectangle2D.Float(cx - 3.6f * unit, cy - 3.6f * unit,
                            7.2f * unit, 7.2f * unit, 1.5f * unit, 1.5f * unit));
                    for (int pin = -1; pin <= 1; pin++) {
                        int off = rd(pin * 2.1 * unit);
                        g.drawLine(cx + off, cy - rd(5.3 * unit), cx + off, cy - rd(3.6 * unit));
                        g.drawLine(cx + off, cy + rd(3.6 * unit), cx + off, cy + rd(5.3 * unit));
                    }
                    break;
                case ICON_THINK:
                    g.draw(new Arc2D.Float(cx - 5f * unit, cy - 3.5f * unit, 10f * unit, 10f * unit,
                            0, 180, Arc2D.OPEN));
                    g.drawLine(cx, cy + rd(1.5 * unit), cx + rd(3.2 * unit), cy - rd(2.2 * unit));
                    break;
                case ICON_GLOBE:
                    int r = rd(4.8 * unit);
                    g.drawOval(cx - r, cy - r, r * 2, r * 2);
                    g.drawLine(cx - r, cy, cx + r, cy);
                    g.drawOval(cx - rd(2.3 * unit), cy - r, rd(4.6 * unit), r * 2);
                    break;
                case ICON_PREV:
                    g.drawLine(cx + rd(2 * unit), cy - rd(4.2 * unit), cx - rd(2.4 * unit), cy);
                    g.drawLine(cx - rd(2.4 * unit), cy, cx + rd(2 * unit), cy + rd(4.2 * unit));
                    break;
                case ICON_NEXT:
                    g.drawLine(cx - rd(2 * unit), cy - rd(4.2 * unit), cx + rd(2.4 * unit), cy);
                    g.drawLine(cx + rd(2.4 * unit), cy, cx - rd(2 * unit), cy + rd(4.2 * unit));
                    break;
                default:
                    g.drawRect(cx - rd(3 * unit), cy - rd(3 * unit), rd(6 * unit), rd(6 * unit));
                    break;
            }
        } finally {
            g.dispose();
        }
    }

    private static int rd(double v) {
        return (int) Math.round(v);
    }
}
