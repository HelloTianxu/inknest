package com.slisea.inkui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.JPanel;

/**
 * Deterministic E-Ink text label drawn directly via {@link Graphics2D}.
 *
 * <p>Replaces {@code javax.swing.JLabel}, whose {@code KindleLabelUI} on Kindle AGUI overrides
 * font scaling, clips CJK glyphs unexpectedly, and throws if painted outside the EDT.
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkLabel extends JPanel {
    private String text;
    private final int fontPx;
    private final int fontStyle;
    private Color textColor;

    public InkLabel(String text) {
        this(text, InkMetrics.FONT_UI, Font.BOLD, InkMetrics.INK_BLACK);
    }

    public InkLabel(String text, int fontPixels, int style, Color color) {
        this.text = text == null ? "" : text;
        this.fontPx = Math.max(14, fontPixels);
        this.fontStyle = style;
        this.textColor = color == null ? InkMetrics.INK_BLACK : color;
        setOpaque(false);
    }

    public static InkLabel bold(String text, int fontPixels) {
        return new InkLabel(text, fontPixels, Font.BOLD, InkMetrics.INK_BLACK);
    }

    public static InkLabel muted(String text, int fontPixels) {
        return new InkLabel(text, fontPixels, Font.PLAIN, InkMetrics.INK_MUTED);
    }

    public String getText() {
        return text;
    }

    public void setText(String value) {
        this.text = value == null ? "" : value;
        revalidate();
        repaint();
    }

    public void setTextColor(Color color) {
        this.textColor = color == null ? InkMetrics.INK_BLACK : color;
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        Font f = InkMetrics.font(fontPx, fontStyle);
        FontMetrics fm = getFontMetrics(f);
        int w = text.isEmpty() ? 8 : (fm.stringWidth(text) + 8);
        int h = fm.getHeight() + 8;
        return new Dimension(w, h);
    }

    @Override
    public Dimension getMinimumSize() {
        Font f = InkMetrics.font(fontPx, fontStyle);
        FontMetrics fm = getFontMetrics(f);
        return new Dimension(24, fm.getHeight() + 8);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || text.isEmpty()) {
            return;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            InkMetrics.configureGraphics(g);
            Font f = InkMetrics.font(fontPx, fontStyle);
            g.setFont(f);
            g.setColor(textColor);
            FontMetrics fm = g.getFontMetrics();
            String drawn = InkMetrics.ellipsize(text, fm, Math.max(8, w - 4));
            int ty = (h + fm.getAscent() - fm.getDescent()) / 2;
            g.drawString(drawn, 0, ty);
        } finally {
            g.dispose();
        }
    }
}
