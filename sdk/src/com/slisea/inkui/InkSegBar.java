package com.slisea.inkui;

import java.awt.BasicStroke;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;
import javax.swing.JPanel;

/**
 * Deterministic E-Ink segmented selector (single-row or multi-row grid) that replaces
 * broken {@code JComboBox} dropdowns on Kindle AGUI.
 *
 * <p>Selected cell renders inverted (solid black background, white bold text); unselected
 * cells render white with crisp black grid borders.
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkSegBar extends JPanel {
    private final List<String> options;
    private final int columns;
    private final int rowHeightPx;
    private int selectedIndex;
    private IntConsumer onSelect;

    public InkSegBar(List<String> options, int selectedIndex, IntConsumer onSelect) {
        this(options, options == null || options.isEmpty() ? 1 : options.size(), 60, selectedIndex, onSelect);
    }

    public InkSegBar(String[] options, int columns, int rowHeightPx, int selectedIndex, IntConsumer onSelect) {
        this(Arrays.asList(options), columns, rowHeightPx, selectedIndex, onSelect);
    }

    public InkSegBar(List<String> options, int columns, int rowHeightPx, int selectedIndex, IntConsumer onSelect) {
        if (options == null || options.isEmpty()) {
            throw new IllegalArgumentException("InkSegBar requires at least one option");
        }
        this.options = new ArrayList<String>(options);
        this.columns = Math.max(1, Math.min(columns, this.options.size()));
        this.rowHeightPx = Math.max(48, rowHeightPx);
        this.selectedIndex = Math.max(0, Math.min(selectedIndex, this.options.size() - 1));
        this.onSelect = onSelect;
        setOpaque(false);
        setBackground(InkMetrics.INK_WHITE);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (!isEnabled()) {
                    return;
                }
                int hit = indexAt(e.getX(), e.getY());
                if (hit >= 0 && hit < InkSegBar.this.options.size() && hit != InkSegBar.this.selectedIndex) {
                    InkSegBar.this.selectedIndex = hit;
                    repaint();
                    if (InkSegBar.this.onSelect != null) {
                        InkSegBar.this.onSelect.accept(hit);
                    }
                }
            }
        });
    }

    public int selectedIndex() {
        return selectedIndex;
    }

    public String selectedValue() {
        return options.get(selectedIndex);
    }

    public void setSelectedIndex(int index) {
        if (index >= 0 && index < options.size()) {
            this.selectedIndex = index;
            repaint();
        }
    }

    public void setOnSelect(IntConsumer listener) {
        this.onSelect = listener;
    }

    private int rows() {
        return (options.size() + columns - 1) / columns;
    }

    public int indexAt(int x, int y) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || x < 0 || y < 0 || x >= w || y >= h) {
            return -1;
        }
        int rCount = rows();
        int col = Math.min(columns - 1, (x * columns) / w);
        int row = Math.min(rCount - 1, (y * rCount) / h);
        int idx = row * columns + col;
        return idx < options.size() ? idx : -1;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(InkMetrics.CONTENT_W, rows() * rowHeightPx);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(columns * InkMetrics.MIN_TOUCH, rows() * rowHeightPx);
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
            int rCount = rows();
            Font font = InkMetrics.font(22, Font.BOLD);
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            int arc = Math.min(h - 2, InkMetrics.RADIUS_BTN * 2);
            java.awt.Shape oldClip = g.getClip();
            java.awt.geom.RoundRectangle2D.Float clipShape =
                    new java.awt.geom.RoundRectangle2D.Float(1f, 1f, w - 2f, h - 2f, arc, arc);
            g.clip(clipShape);

            g.setColor(InkMetrics.INK_WHITE);
            g.fillRect(0, 0, w, h);

            for (int i = 0; i < options.size(); i++) {
                int r = i / columns;
                int c = i % columns;
                int x0 = (c * w) / columns;
                int x1 = ((c + 1) * w) / columns;
                int y0 = (r * h) / rCount;
                int y1 = ((r + 1) * h) / rCount;
                int cw = x1 - x0;
                int ch = y1 - y0;
                boolean active = (i == selectedIndex);
                if (active) {
                    g.setColor(isEnabled() ? InkMetrics.INK_BLACK : InkMetrics.INK_MUTED);
                    g.fillRect(x0, y0, cw, ch);
                }
                String label = InkMetrics.ellipsize(options.get(i), fm, Math.max(8, cw - 16));
                int tx = x0 + Math.max(6, (cw - fm.stringWidth(label)) / 2);
                int ty = y0 + (ch + fm.getAscent() - fm.getDescent()) / 2;
                g.setColor(active ? InkMetrics.INK_WHITE : (isEnabled() ? InkMetrics.INK_BLACK : InkMetrics.INK_MUTED));
                g.drawString(label, tx, ty);
            }

            // Grid dividers + outer rounded border
            g.setColor(isEnabled() ? InkMetrics.INK_BLACK : InkMetrics.INK_MUTED);
            g.setStroke(new BasicStroke(InkMetrics.BORDER_THIN));
            for (int c = 1; c < columns; c++) {
                int x = (c * w) / columns;
                g.drawLine(x, 1, x, h - 2);
            }
            for (int r = 1; r < rCount; r++) {
                int y = (r * h) / rCount;
                g.drawLine(1, y, w - 2, y);
            }
            g.setClip(oldClip);
            g.setStroke(new BasicStroke(1.8f));
            g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
        } finally {
            g.dispose();
        }
    }
}
