package com.slisea.inkui;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;

/**
 * Zero-scrollbar fixed-height paginated list view for Kindle E-Ink screens.
 *
 * <p>Automatically computes rows-per-page from its allocated pixel height, draws crisp 1px
 * row separators, primary/subtitle hierarchy, optional right tag badge, and an optional
 * dedicated right-edge {@code ⋯} secondary action zone (>= 64px wide).
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkPageList extends JPanel {
    public static final class Item {
        public final String id;
        public final String title;
        public final String subtitle;
        public final String badge;
        public final boolean highlighted;
        public final Boolean checked;
        public final Runnable onOpen;
        public final Runnable onMore;
        public final Runnable onCheck;

        public Item(String id, String title, String subtitle, String badge,
                    boolean highlighted, Runnable onOpen, Runnable onMore) {
            this(id, title, subtitle, badge, highlighted, null, onOpen, onMore, null);
        }

        public Item(String id, String title, String subtitle, String badge,
                    boolean highlighted, Boolean checked,
                    Runnable onOpen, Runnable onMore, Runnable onCheck) {
            this.id = id == null ? "" : id;
            this.title = title == null ? "" : title;
            this.subtitle = subtitle == null ? "" : subtitle;
            this.badge = badge == null ? "" : badge;
            this.highlighted = highlighted;
            this.checked = checked;
            this.onOpen = onOpen;
            this.onMore = onMore;
            this.onCheck = onCheck;
        }

        public Item withCheckbox(boolean isChecked, Runnable onToggle) {
            return new Item(id, title, subtitle, badge, highlighted, Boolean.valueOf(isChecked), onOpen, onMore, onToggle);
        }
    }

    private final List<Item> items = new ArrayList<Item>();
    private final int rowHeightPx;
    private String emptyTitle = "暂无内容";
    private String emptyHint = "";
    private int pageIndex;
    private int pressedRow = -1;
    private boolean pressedMore;
    private boolean pressedCheck;
    private Runnable onPageChange;

    public InkPageList() {
        this(InkMetrics.ROW_H);
    }

    public InkPageList(int rowHeightPixels) {
        this.rowHeightPx = Math.max(72, rowHeightPixels);
        setOpaque(true);
        setBackground(InkMetrics.INK_WHITE);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                clampPage();
                repaint();
            }
        });
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int localRow = rowAtY(e.getY());
                if (localRow >= 0) {
                    pressedRow = localRow;
                    pressedCheck = isCheckZone(localRow, e.getX());
                    pressedMore = !pressedCheck && isMoreZone(localRow, e.getX());
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                int row = pressedRow;
                boolean more = pressedMore;
                boolean check = pressedCheck;
                pressedRow = -1;
                pressedMore = false;
                pressedCheck = false;
                repaint();
                if (row >= 0 && row == rowAtY(e.getY())) {
                    int global = pageIndex * rowsPerPage() + row;
                    if (global >= 0 && global < items.size()) {
                        Item item = items.get(global);
                        if (check && item.onCheck != null && isCheckZone(row, e.getX())) {
                            item.onCheck.run();
                        } else if (more && item.onMore != null && isMoreZone(row, e.getX())) {
                            item.onMore.run();
                        } else if (!check && !more && item.onOpen != null) {
                            item.onOpen.run();
                        }
                    }
                }
            }
        });
    }

    public void setEmptyMessage(String title, String hint) {
        this.emptyTitle = title == null ? "" : title;
        this.emptyHint = hint == null ? "" : hint;
        repaint();
    }

    public void setOnPageChange(Runnable listener) {
        this.onPageChange = listener;
    }

    public void setItems(List<Item> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        clampPage();
        repaint();
    }

    public int itemCount() {
        return items.size();
    }

    public int rowsPerPage() {
        int h = getHeight() > 0 ? getHeight() : (InkMetrics.CONTAINER_H - InkMetrics.HEADER_H - InkMetrics.FOOTER_H);
        return Math.max(1, h / rowHeightPx);
    }

    public int pageCount() {
        if (items.isEmpty()) {
            return 1;
        }
        int rpp = rowsPerPage();
        return (items.size() + rpp - 1) / rpp;
    }

    public int pageIndex() {
        clampPage();
        return pageIndex;
    }

    public void setPageIndex(int next) {
        int clamped = Math.max(0, Math.min(next, pageCount() - 1));
        if (clamped != pageIndex) {
            pageIndex = clamped;
            repaint();
            if (onPageChange != null) {
                onPageChange.run();
            }
        }
    }

    public void nextPage() {
        setPageIndex(pageIndex + 1);
    }

    public void prevPage() {
        setPageIndex(pageIndex - 1);
    }

    private void clampPage() {
        int max = Math.max(0, pageCount() - 1);
        if (pageIndex > max) {
            pageIndex = max;
            if (onPageChange != null) {
                onPageChange.run();
            }
        }
    }

    private int rowAtY(int y) {
        if (y < 0 || y >= getHeight() || items.isEmpty()) {
            return -1;
        }
        int row = y / rowHeightPx;
        int rpp = rowsPerPage();
        if (row >= rpp) {
            return -1;
        }
        int global = pageIndex * rpp + row;
        return global < items.size() ? row : -1;
    }

    private boolean isCheckZone(int localRow, int x) {
        int global = pageIndex * rowsPerPage() + localRow;
        if (global < 0 || global >= items.size()) {
            return false;
        }
        Item item = items.get(global);
        if (item.checked == null && item.onCheck == null) {
            return false;
        }
        return x >= 0 && x <= InkMetrics.PAD_X + 64;
    }

    private boolean isMoreZone(int localRow, int x) {
        int global = pageIndex * rowsPerPage() + localRow;
        if (global < 0 || global >= items.size()) {
            return false;
        }
        if (items.get(global).onMore == null) {
            return false;
        }
        return x >= getWidth() - InkMetrics.PAD_X - 80;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        clampPage();
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            InkMetrics.configureGraphics(g);
            g.setColor(InkMetrics.INK_WHITE);
            g.fillRect(0, 0, w, h);

            if (items.isEmpty()) {
                paintEmptyState(g, w, h);
                return;
            }

            Font titleFont = InkMetrics.font(InkMetrics.FONT_H2, Font.BOLD);
            Font subFont = InkMetrics.font(22, Font.PLAIN);
            Font badgeFont = InkMetrics.font(20, Font.BOLD);
            FontMetrics titleFm = g.getFontMetrics(titleFont);
            FontMetrics subFm = g.getFontMetrics(subFont);
            FontMetrics badgeFm = g.getFontMetrics(badgeFont);

            int rpp = rowsPerPage();
            int start = pageIndex * rpp;
            int end = Math.min(items.size(), start + rpp);

            for (int idx = start; idx < end; idx++) {
                int local = idx - start;
                int y0 = local * rowHeightPx;
                Item item = items.get(idx);
                boolean hasCheck = (item.checked != null || item.onCheck != null);
                boolean isChecked = Boolean.TRUE.equals(item.checked);
                boolean rowInvert = (local == pressedRow && !pressedMore && !pressedCheck);

                if (rowInvert) {
                    g.setColor(InkMetrics.INK_BLACK);
                    g.fillRoundRect(10, y0 + 5, w - 20, rowHeightPx - 10, 22, 22);
                } else if (item.highlighted || isChecked) {
                    g.setColor(InkMetrics.INK_LIGHT);
                    g.fillRoundRect(10, y0 + 5, w - 20, rowHeightPx - 10, 22, 22);
                    if (item.highlighted) {
                        g.setColor(InkMetrics.INK_BLACK);
                        g.fillRoundRect(14, y0 + 18, 6, rowHeightPx - 36, 6, 6);
                    }
                }

                int textLeftX = InkMetrics.PAD_X;
                if (hasCheck) {
                    int boxSize = 36;
                    int cbx = InkMetrics.PAD_X + 4;
                    int cby = y0 + (rowHeightPx - boxSize) / 2;
                    boolean checkPressed = (local == pressedRow && pressedCheck);
                    boolean fillDark = isChecked ^ checkPressed;
                    g.setColor(fillDark ? InkMetrics.INK_BLACK : InkMetrics.INK_WHITE);
                    g.fillRoundRect(cbx, cby, boxSize, boxSize, 10, 10);
                    g.setColor(rowInvert ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK);
                    g.setStroke(new BasicStroke(2.0f));
                    g.drawRoundRect(cbx, cby, boxSize, boxSize, 10, 10);
                    if (isChecked) {
                        g.setColor(fillDark ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK);
                        g.setStroke(new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        int mx = cbx + boxSize / 2;
                        int my = cby + boxSize / 2 + 1;
                        g.drawLine(mx - 9, my, mx - 2, my + 7);
                        g.drawLine(mx - 2, my + 7, mx + 10, my - 7);
                    }
                    textLeftX = InkMetrics.PAD_X + 56;
                }

                int rightReserved = InkMetrics.PAD_X + (item.onMore != null ? 88 : 36);
                int badgeW = 0;
                if (!item.badge.isEmpty()) {
                    badgeW = badgeFm.stringWidth(item.badge) + 24;
                    rightReserved += badgeW + 12;
                }
                int textMaxW = Math.max(80, w - textLeftX - rightReserved);

                // Primary title & subtitle vertical placement (no CJK top clipping)
                boolean hasSub = !item.subtitle.isEmpty();
                g.setFont(titleFont);
                g.setColor(rowInvert ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK);
                String tLine = InkMetrics.ellipsize(item.title, titleFm, textMaxW);
                if (hasSub) {
                    int totalTextH = titleFm.getHeight() + 6 + subFm.getHeight();
                    int topY = y0 + Math.max(8, (rowHeightPx - totalTextH) / 2);
                    g.drawString(tLine, textLeftX, topY + titleFm.getAscent());
                    g.setFont(subFont);
                    g.setColor(rowInvert ? InkMetrics.INK_WHITE : InkMetrics.INK_MUTED);
                    String sLine = InkMetrics.ellipsize(item.subtitle, subFm, textMaxW);
                    g.drawString(sLine, textLeftX, topY + titleFm.getHeight() + 6 + subFm.getAscent());
                } else {
                    int base = y0 + (rowHeightPx + titleFm.getAscent() - titleFm.getDescent()) / 2;
                    g.drawString(tLine, textLeftX, base);
                }

                // Optional badge pill
                int trailingX = w - InkMetrics.PAD_X;
                if (item.onMore != null) {
                    int boxW = 68;
                    int boxH = 50;
                    int bx = trailingX - boxW;
                    int by = y0 + (rowHeightPx - boxH) / 2;
                    boolean moreInvert = (local == pressedRow && pressedMore);
                    int mArc = InkMetrics.RADIUS_BTN * 2;
                    g.setColor(moreInvert ? InkMetrics.INK_BLACK : InkMetrics.INK_WHITE);
                    g.fillRoundRect(bx, by, boxW, boxH, mArc, mArc);
                    g.setColor(rowInvert ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK);
                    g.setStroke(new BasicStroke(1.5f));
                    g.drawRoundRect(bx, by, boxW, boxH, mArc, mArc);
                    // Draw 3 dots inside
                    g.setColor(moreInvert ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK);
                    int cy = by + boxH / 2;
                    int cx = bx + boxW / 2;
                    for (int d = -1; d <= 1; d++) {
                        g.fillOval(cx + d * 14 - 3, cy - 3, 6, 6);
                    }
                    trailingX = bx - 14;
                } else {
                    // Right chevron ›
                    g.setColor(rowInvert ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK);
                    g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    int cx = trailingX - 10;
                    int cy = y0 + rowHeightPx / 2;
                    g.drawLine(cx - 8, cy - 10, cx + 2, cy);
                    g.drawLine(cx + 2, cy, cx - 8, cy + 10);
                    trailingX -= 28;
                }

                if (!item.badge.isEmpty()) {
                    int bh = 38;
                    int bx = trailingX - badgeW;
                    int by = y0 + (rowHeightPx - bh) / 2;
                    g.setColor(rowInvert ? InkMetrics.INK_WHITE : InkMetrics.INK_LIGHT);
                    g.fillRoundRect(bx, by, badgeW, bh, bh, bh);
                    g.setColor(InkMetrics.INK_BLACK);
                    g.setStroke(new BasicStroke(1.2f));
                    g.drawRoundRect(bx, by, badgeW, bh, bh, bh);
                    g.setFont(badgeFont);
                    g.drawString(item.badge, bx + 12, by + (bh + badgeFm.getAscent() - badgeFm.getDescent()) / 2);
                }

                // Crisp 1px bottom separator
                g.setColor(InkMetrics.INK_BLACK);
                g.setStroke(new BasicStroke(InkMetrics.BORDER_THIN));
                g.drawLine(InkMetrics.PAD_X, y0 + rowHeightPx - 1, w - InkMetrics.PAD_X, y0 + rowHeightPx - 1);
            }
        } finally {
            g.dispose();
        }
    }

    private void paintEmptyState(Graphics2D g, int w, int h) {
        int cardW = Math.min(w - InkMetrics.PAD_X * 2, 860);
        int cardH = 220;
        int x = (w - cardW) / 2;
        int y = Math.max(32, (h - cardH) / 3);
        int arc = InkMetrics.RADIUS_BUBBLE * 2;
        g.setColor(InkMetrics.INK_LIGHT);
        g.fillRoundRect(x, y, cardW, cardH, arc, arc);
        g.setColor(InkMetrics.INK_BLACK);
        g.setStroke(new BasicStroke(1.8f));
        g.drawRoundRect(x, y, cardW, cardH, arc, arc);

        g.setFont(InkMetrics.font(InkMetrics.FONT_H2, Font.BOLD));
        FontMetrics tfm = g.getFontMetrics();
        String t = InkMetrics.ellipsize(emptyTitle, tfm, cardW - 48);
        g.drawString(t, x + (cardW - tfm.stringWidth(t)) / 2, y + 86);

        if (!emptyHint.isEmpty()) {
            g.setFont(InkMetrics.font(InkMetrics.FONT_UI, Font.PLAIN));
            g.setColor(InkMetrics.INK_MUTED);
            FontMetrics hfm = g.getFontMetrics();
            List<String> lines = InkMetrics.wrapPlain(emptyHint, hfm, cardW - 64);
            int ly = y + 136;
            for (int i = 0; i < Math.min(2, lines.size()); i++) {
                String s = lines.get(i);
                g.drawString(s, x + (cardW - hfm.stringWidth(s)) / 2, ly);
                ly += hfm.getHeight() + 4;
            }
        }
    }
}
