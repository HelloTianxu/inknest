package com.slisea.inkui;

import java.awt.BasicStroke;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;

/**
 * Deterministic rectangular E-Ink text button rendered directly via {@link Graphics2D}.
 *
 * <p>Extends {@link JPanel} rather than {@code JButton} so the Kindle AGUI look-and-feel
 * ({@code ButtonThinBorder}, rounded corners, unpredictable insets) never touches it.
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkButton extends JPanel {
    public enum Style {
        /** White fill, 2px black border, black bold label. */
        SECONDARY,
        /** Solid black fill, white bold label (primary CTA). */
        PRIMARY,
        /** Light grey fill, 1px black border, compact capsule/chip trigger. */
        SUBTLE
    }

    private String text;
    private Style style;
    private int fontPx;
    private int padX;
    private int fixedHeight;
    private boolean pressed;
    private final List<ActionListener> listeners = new ArrayList<ActionListener>();

    public InkButton(String text) {
        this(text, Style.SECONDARY, null);
    }

    public InkButton(String text, Style style) {
        this(text, style, null);
    }

    public InkButton(String text, Style style, Runnable onClick) {
        this.text = text == null ? "" : text;
        this.style = style == null ? Style.SECONDARY : style;
        this.fontPx = this.style == Style.SUBTLE ? 22 : InkMetrics.FONT_UI;
        this.padX = this.style == Style.SUBTLE ? 16 : 22;
        this.fixedHeight = this.style == Style.SUBTLE ? InkMetrics.CHIP_H : InkMetrics.BTN_H;
        setOpaque(false);
        setBackground(InkMetrics.INK_WHITE);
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

    public InkButton onClick(final Runnable action) {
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

    public void addActionListener(ActionListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    /** Programmatically triggers this button if enabled. */
    public void doClick() {
        if (isEnabled()) {
            fireClick();
        }
    }

    private void fireClick() {
        ActionEvent event = new ActionEvent(this, ActionEvent.ACTION_PERFORMED, text);
        List<ActionListener> snapshot = new ArrayList<ActionListener>(listeners);
        for (int i = 0; i < snapshot.size(); i++) {
            snapshot.get(i).actionPerformed(event);
        }
    }

    public String getText() {
        return text;
    }

    public void setText(String value) {
        this.text = value == null ? "" : value;
        revalidate();
        repaint();
    }

    public Style getStyle() {
        return style;
    }

    public void setStyle(Style value) {
        this.style = value == null ? Style.SECONDARY : value;
        repaint();
    }

    public InkButton setCompact(int heightPx, int fontPixels, int horizontalPadPx) {
        this.fixedHeight = Math.max(44, heightPx);
        this.fontPx = Math.max(16, fontPixels);
        this.padX = Math.max(8, horizontalPadPx);
        revalidate();
        repaint();
        return this;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (!enabled) {
            pressed = false;
        }
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        Font f = InkMetrics.font(fontPx, Font.BOLD);
        FontMetrics fm = getFontMetrics(f);
        int width = Math.max(InkMetrics.MIN_TOUCH, fm.stringWidth(text) + padX * 2 + 8);
        return new Dimension(width, fixedHeight);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(InkMetrics.MIN_TOUCH, fixedHeight);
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
            boolean invert = enabled && ((style == Style.PRIMARY) ^ pressed);
            int arc = style == Style.SUBTLE
                    ? Math.min(h - 2, InkMetrics.RADIUS_PILL * 2)
                    : Math.min(h - 2, InkMetrics.RADIUS_BTN * 2);

            if (!enabled) {
                g.setColor(InkMetrics.INK_WHITE);
                g.fillRoundRect(1, 1, w - 2, h - 2, arc, arc);
                g.setColor(InkMetrics.INK_MUTED);
                g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{6f, 4f}, 0f));
                g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
            } else if (invert) {
                g.setColor(InkMetrics.INK_BLACK);
                g.fillRoundRect(1, 1, w - 2, h - 2, arc, arc);
            } else if (style == Style.SUBTLE) {
                g.setColor(InkMetrics.INK_LIGHT);
                g.fillRoundRect(1, 1, w - 2, h - 2, arc, arc);
                g.setColor(InkMetrics.INK_BLACK);
                g.setStroke(new BasicStroke(1.4f));
                g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
            } else {
                g.setColor(InkMetrics.INK_WHITE);
                g.fillRoundRect(1, 1, w - 2, h - 2, arc, arc);
                g.setColor(InkMetrics.INK_BLACK);
                g.setStroke(new BasicStroke(1.8f));
                g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
            }

            Font f = InkMetrics.font(fontPx, style == Style.SUBTLE ? Font.BOLD : Font.BOLD);
            g.setFont(f);
            FontMetrics fm = g.getFontMetrics();
            String drawn = InkMetrics.ellipsize(text, fm, Math.max(8, w - 16));
            int tx = Math.max(8, (w - fm.stringWidth(drawn)) / 2);
            int ty = (h + fm.getAscent() - fm.getDescent()) / 2;
            g.setColor(!enabled ? InkMetrics.INK_MUTED : (invert ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK));
            g.drawString(drawn, tx, ty);
        } finally {
            g.dispose();
        }
    }
}
