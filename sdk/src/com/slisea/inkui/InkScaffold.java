package com.slisea.inkui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.JComponent;
import javax.swing.JPanel;

/**
 * Standard 3-tier E-Ink application shell ({@code Header} + fixed-height {@code Body} +
 * optional {@code Footer}) with a built-in top-anchored modal {@code Overlay} slot.
 *
 * <p>Features:
 * <ul>
 *   <li>Crisp 80px header with 2px bottom black rule, title + subtitle rendering with zero CJK clipping;</li>
 *   <li>Optional 80px footer with 2px top black rule;</li>
 *   <li>In-page top-docked {@link #showOverlay(JComponent, int)} for keyboard-safe input
 *       ({@code InkTopComposer}) or quick model/thinking selectors without destroying {@code Body};</li>
 *   <li>Automatic top-inset compensation if KPP chrome fails and container starts at screen {@code y <= 0}.</li>
 * </ul>
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkScaffold extends JPanel {
    private final HeaderStrip header;
    private final JPanel footerSlot;
    private JComponent body;
    private JComponent activeOverlay;
    private int overlayHeightPx;
    private boolean overlayCoversHeader = true;
    private final JPanel backdrop;
    private int topStatusPadPx;

    public InkScaffold(String title, String subtitle) {
        setLayout(new ScaffoldLayout());
        setOpaque(true);
        setBackground(InkMetrics.INK_WHITE);

        this.header = new HeaderStrip(title, subtitle);
        this.footerSlot = new JPanel(new BorderLayout());
        this.footerSlot.setOpaque(true);
        this.footerSlot.setBackground(InkMetrics.INK_WHITE);
        this.footerSlot.setVisible(false);

        this.backdrop = new JPanel() {
            @Override
            protected void paintComponent(Graphics graphics) {
                int w = getWidth();
                int h = getHeight();
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    // Subtle E-Ink dithered stripes over inactive lower half while overlay is open
                    g.setColor(new Color(255, 255, 255, 210));
                    g.fillRect(0, 0, w, h);
                    g.setColor(InkMetrics.INK_LIGHT);
                    for (int y = 0; y < h; y += 6) {
                        g.drawLine(0, y, w, y);
                    }
                    g.setColor(InkMetrics.INK_BLACK);
                    g.fillRect(0, 0, w, 3);
                } finally {
                    g.dispose();
                }
            }
        };
        this.backdrop.setOpaque(false);
        this.backdrop.setVisible(false);
        this.backdrop.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                hideOverlay();
            }
        });

        add(header);
        add(footerSlot);
        add(backdrop);

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                checkScreenTopInset();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                checkScreenTopInset();
            }
        });
    }

    private void checkScreenTopInset() {
        if (!isShowing()) {
            return;
        }
        try {
            int screenY = getLocationOnScreen().y;
            int needed = screenY <= 0 ? InkMetrics.STATUS_BAR_H : 0;
            if (needed != topStatusPadPx) {
                topStatusPadPx = needed;
                revalidate();
                repaint();
            }
        } catch (Throwable ignored) {
        }
    }

    public void setTitle(String title) {
        header.title = title == null ? "" : title;
        header.repaint();
    }

    public String getTitle() {
        return header.title;
    }

    public void setSubtitle(String subtitle) {
        header.subtitle = subtitle == null ? "" : subtitle;
        header.repaint();
    }

    public String getSubtitle() {
        return header.subtitle;
    }

    public void setHeaderLeftAction(JComponent button) {
        header.setLeft(button);
    }

    public void setHeaderRightActions(JComponent... buttons) {
        header.setRight(buttons);
    }

    public void setBody(JComponent component) {
        if (this.body != null) {
            remove(this.body);
        }
        this.body = component;
        if (component != null) {
            add(component);
        }
        ensureZOrder();
        revalidate();
        repaint();
    }

    public JComponent getBody() {
        return body;
    }

    public void setFooter(JComponent footerContent) {
        footerSlot.removeAll();
        if (footerContent == null) {
            footerSlot.setVisible(false);
        } else {
            JPanel framed = new JPanel(new BorderLayout()) {
                @Override
                protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    g.setColor(InkMetrics.INK_BLACK);
                    g.fillRect(0, 0, getWidth(), InkMetrics.BORDER_THICK);
                }
            };
            framed.setOpaque(true);
            framed.setBackground(InkMetrics.INK_WHITE);
            framed.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, InkMetrics.PAD_X, 8, InkMetrics.PAD_X));
            framed.add(footerContent, BorderLayout.CENTER);
            footerSlot.add(framed, BorderLayout.CENTER);
            footerSlot.setVisible(true);
        }
        revalidate();
        repaint();
    }

    /**
     * Mounts a top-docked sheet (e.g. {@code InkTopComposer}) at {@code y = 0} bounded by
     * {@code heightPx <= SAFE_KEYBOARD_Y}, keeping the underlying {@code Body} intact.
     */
    public void showOverlay(JComponent sheet, int heightPx) {
        showOverlay(sheet, heightPx, true);
    }

    /**
     * Mounts an in-page modal sheet either over the header ({@code coverHeader = true}, ideal
     * for {@code InkTopComposer} keyboard clearance) or directly beneath the 80px header
     * ({@code coverHeader = false}, ideal for quick model/thinking selectors).
     */
    public void showOverlay(JComponent sheet, int heightPx, boolean coverHeader) {
        if (activeOverlay != null) {
            remove(activeOverlay);
        }
        activeOverlay = sheet;
        overlayCoversHeader = coverHeader;
        overlayHeightPx = Math.max(120, Math.min(heightPx, InkMetrics.CONTAINER_H));
        if (sheet != null) {
            add(sheet);
            backdrop.setVisible(true);
        } else {
            backdrop.setVisible(false);
        }
        ensureZOrder();
        revalidate();
        repaint();
    }

    public void hideOverlay() {
        if (activeOverlay != null) {
            remove(activeOverlay);
            activeOverlay = null;
        }
        backdrop.setVisible(false);
        revalidate();
        repaint();
    }

    public boolean hasOverlay() {
        return activeOverlay != null;
    }

    public JComponent getActiveOverlay() {
        return activeOverlay;
    }

    private void ensureZOrder() {
        // In AWT Container, index 0 is painted on top (front-most Z-order).
        if (backdrop.getParent() == this) {
            remove(backdrop);
            add(backdrop, 0);
        }
        if (activeOverlay != null) {
            if (activeOverlay.getParent() == this) {
                remove(activeOverlay);
            }
            add(activeOverlay, 0);
        }
    }

    /** Builds a standard pagination footer bar with optional left navigation button. */
    public static JPanel buildPagerBar(JComponent leftControl, final String pageText,
                                       Runnable onPrev, Runnable onNext,
                                       boolean prevEnabled, boolean nextEnabled) {
        JPanel bar = new JPanel(new BorderLayout(16, 0));
        bar.setOpaque(true);
        bar.setBackground(InkMetrics.INK_WHITE);
        if (leftControl != null) {
            bar.add(leftControl, BorderLayout.WEST);
        }
        JPanel pager = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        pager.setOpaque(false);
        InkButton prev = new InkButton("上一页", InkButton.Style.SECONDARY, onPrev).setCompact(56, 22, 18);
        prev.setEnabled(prevEnabled);
        InkButton next = new InkButton("下一页", InkButton.Style.SECONDARY, onNext).setCompact(56, 22, 18);
        next.setEnabled(nextEnabled);

        JPanel indicator = new JPanel() {
            @Override
            public Dimension getPreferredSize() {
                Font f = InkMetrics.font(22, Font.BOLD);
                int w = getFontMetrics(f).stringWidth(pageText == null ? "" : pageText) + 20;
                return new Dimension(Math.max(90, w), 56);
            }

            @Override
            protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    InkMetrics.configureGraphics(g);
                    g.setColor(InkMetrics.INK_WHITE);
                    g.fillRect(0, 0, getWidth(), getHeight());
                    g.setFont(InkMetrics.font(22, Font.BOLD));
                    g.setColor(InkMetrics.INK_BLACK);
                    FontMetrics fm = g.getFontMetrics();
                    String s = pageText == null ? "" : pageText;
                    g.drawString(s, (getWidth() - fm.stringWidth(s)) / 2,
                            (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
                } finally {
                    g.dispose();
                }
            }
        };
        indicator.setOpaque(true);
        pager.add(prev);
        pager.add(indicator);
        pager.add(next);
        bar.add(pager, BorderLayout.EAST);
        return bar;
    }

    private static final class HeaderStrip extends JPanel {
        String title;
        String subtitle;
        private JComponent left;
        private final JPanel rightBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 8));

        HeaderStrip(String title, String subtitle) {
            super(null);
            this.title = title == null ? "" : title;
            this.subtitle = subtitle == null ? "" : subtitle;
            setOpaque(true);
            setBackground(InkMetrics.INK_WHITE);
            rightBox.setOpaque(false);
            add(rightBox);
        }

        void setLeft(JComponent button) {
            if (this.left != null) {
                remove(this.left);
            }
            this.left = button;
            if (button != null) {
                add(button);
            }
            revalidate();
            repaint();
        }

        void setRight(JComponent... buttons) {
            rightBox.removeAll();
            if (buttons != null) {
                for (int i = 0; i < buttons.length; i++) {
                    if (buttons[i] != null) {
                        rightBox.add(buttons[i]);
                    }
                }
            }
            revalidate();
            repaint();
        }

        @Override
        public void doLayout() {
            int w = getWidth();
            int h = getHeight();
            if (left != null && left.isVisible()) {
                Dimension d = left.getPreferredSize();
                int bh = Math.min(h - 12, d.height);
                left.setBounds(InkMetrics.PAD_X, (h - 2 - bh) / 2, d.width, bh);
            }
            Dimension rd = rightBox.getPreferredSize();
            int rw = rd.width;
            rightBox.setBounds(Math.max(0, w - InkMetrics.PAD_X - rw), (h - 2 - rd.height) / 2, rw, rd.height);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            int w = getWidth();
            int h = getHeight();
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                InkMetrics.configureGraphics(g);
                g.setColor(InkMetrics.INK_WHITE);
                g.fillRect(0, 0, w, h);

                int leftX = InkMetrics.PAD_X;
                if (left != null && left.isVisible()) {
                    leftX += left.getWidth() + 14;
                }
                int rightLimit = w - InkMetrics.PAD_X - rightBox.getWidth() - 12;
                int availW = Math.max(60, rightLimit - leftX);

                boolean hasSub = !subtitle.isEmpty();
                Font tf = InkMetrics.font(hasSub ? 32 : InkMetrics.FONT_H1, Font.BOLD);
                Font sf = InkMetrics.font(InkMetrics.FONT_META, Font.PLAIN);
                FontMetrics tfm = g.getFontMetrics(tf);
                FontMetrics sfm = g.getFontMetrics(sf);

                g.setFont(tf);
                g.setColor(InkMetrics.INK_BLACK);
                String tLine = InkMetrics.ellipsize(title, tfm, availW);
                if (hasSub) {
                    int blockH = tfm.getHeight() + 2 + sfm.getHeight();
                    int topY = Math.max(4, (h - 2 - blockH) / 2);
                    g.drawString(tLine, leftX, topY + tfm.getAscent());
                    g.setFont(sf);
                    g.setColor(InkMetrics.INK_MUTED);
                    String sLine = InkMetrics.ellipsize(subtitle, sfm, availW);
                    g.drawString(sLine, leftX, topY + tfm.getHeight() + 2 + sfm.getAscent());
                } else {
                    int base = (h - 2 + tfm.getAscent() - tfm.getDescent()) / 2;
                    g.drawString(tLine, leftX, base);
                }

                // 2px crisp bottom black separator
                g.setColor(InkMetrics.INK_BLACK);
                g.setStroke(new BasicStroke(InkMetrics.BORDER_THICK));
                g.drawLine(0, h - 1, w, h - 1);
            } finally {
                g.dispose();
            }
        }
    }

    private final class ScaffoldLayout implements LayoutManager {
        @Override public void addLayoutComponent(String name, Component comp) {}
        @Override public void removeLayoutComponent(Component comp) {}

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            return new Dimension(InkMetrics.SCREEN_W, InkMetrics.CONTAINER_H);
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            return new Dimension(320, 320);
        }

        @Override
        public void layoutContainer(Container parent) {
            int w = parent.getWidth();
            int h = parent.getHeight();
            int y = topStatusPadPx;

            header.setBounds(0, y, w, InkMetrics.HEADER_H);
            int bodyTop = y + InkMetrics.HEADER_H;
            int footerH = footerSlot.isVisible() ? InkMetrics.FOOTER_H : 0;
            int bodyH = Math.max(0, h - bodyTop - footerH);

            if (body != null) {
                body.setBounds(0, bodyTop, w, bodyH);
            }
            if (footerSlot.isVisible()) {
                footerSlot.setBounds(0, h - footerH, w, footerH);
            }
            if (activeOverlay != null) {
                int oy = y + (overlayCoversHeader ? 0 : InkMetrics.HEADER_H);
                int oh = Math.min(h - oy, overlayHeightPx);
                activeOverlay.setBounds(0, oy, w, oh);
                backdrop.setBounds(0, oy + oh, w, Math.max(0, h - oy - oh));
            }
        }
    }
}
