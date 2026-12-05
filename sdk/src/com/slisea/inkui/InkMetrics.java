package com.slisea.inkui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic physical-pixel geometry, DPI-aware font factory, 4-tone E-Ink palette,
 * and offscreen rendering helpers for Kindle Paperwhite 3 (1072x1448, 300 DPI).
 *
 * <p>Rule: every widget width, height, padding, border and icon size is expressed in raw
 * physical pixels ({@code px}). DPI scaling is applied <b>exclusively</b> when constructing
 * {@link Font} instances so that a target pixel glyph height renders identically on a 300 DPI
 * Kindle screen and a 72 DPI desktop preview.
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkMetrics {
    /** Visible E-Ink screen width in physical pixels (framebuffer stride is 1088). */
    public static final int SCREEN_W = 1072;
    /** Visible E-Ink screen height in physical pixels. */
    public static final int SCREEN_H = 1448;
    /** Native system status bar height when default-chrome-style is 'T'. */
    public static final int STATUS_BAR_H = 101;
    /** Standard booklet container height below the system status bar (1448 - 101). */
    public static final int CONTAINER_H = SCREEN_H - STATUS_BAR_H;

    /** Maximum container-relative Y coordinate guaranteed visible above the X11 on-screen keyboard. */
    public static final int SAFE_KEYBOARD_Y = 520;
    /** Approximate full-screen Y coordinate where the Kindle X11 keyboard window begins. */
    public static final int DEVICE_KEYBOARD_TOP_Y = 620;

    /** Standard horizontal page margin in pixels (usable content width = 1024 px). */
    public static final int PAD_X = 24;
    /** Usable content width inside standard horizontal margins. */
    public static final int CONTENT_W = SCREEN_W - 2 * PAD_X;

    /** Standard header height in pixels. */
    public static final int HEADER_H = 80;
    /** Standard footer height in pixels. */
    public static final int FOOTER_H = 80;
    /** Minimum touch target dimension in pixels. */
    public static final int MIN_TOUCH = 64;
    /** Standard primary/secondary action button height in pixels. */
    public static final int BTN_H = 64;
    /** Compact capsule button height in pixels. */
    public static final int CHIP_H = 54;
    /** Standard list row height in pixels. */
    public static final int ROW_H = 104;

    /** Primary outer frame stroke width in pixels. */
    public static final int BORDER_THICK = 2;
    /** Hairline divider stroke width in pixels. */
    public static final int BORDER_THIN = 1;

    /** Corner radius in pixels for chat message bubbles and large empty-state cards. */
    public static final int RADIUS_BUBBLE = 22;
    /** Corner radius in pixels for structured cards (reasoning, code blocks, tool cards, composer box). */
    public static final int RADIUS_CARD = 14;
    /** Corner radius in pixels for primary/secondary buttons, icon frames, and segmented bars. */
    public static final int RADIUS_BTN = 12;
    /** Corner radius in pixels for subtle chips, badges, and inline message action pills. */
    public static final int RADIUS_PILL = 18;

    /** Target glyph pixel heights across semantic typography tiers. */
    public static final int FONT_H1 = 38;
    public static final int FONT_H2 = 30;
    public static final int FONT_BODY = 28;
    public static final int FONT_UI = 24;
    public static final int FONT_MONO = 22;
    public static final int FONT_META = 20;

    /** Strict 4-level E-Ink grayscale palette. */
    public static final Color INK_WHITE = new Color(0xFF, 0xFF, 0xFF);
    public static final Color INK_LIGHT = new Color(0xEE, 0xEE, 0xEE);
    public static final Color INK_MUTED = new Color(0x55, 0x55, 0x55);
    public static final Color INK_BLACK = new Color(0x00, 0x00, 0x00);

    private static volatile Integer dpiOverride;

    private InkMetrics() {}

    /** Overrides screen DPI for deterministic unit testing; pass {@code null} to restore platform DPI. */
    public static void setDpiOverride(Integer dpi) {
        if (dpi != null && (dpi < 36 || dpi > 1200)) {
            throw new IllegalArgumentException("Invalid DPI override: " + dpi);
        }
        dpiOverride = dpi;
    }

    /** Returns active screen DPI (300 on Kindle PW3, typically 72/96 on desktop/headless). */
    public static int screenDpi() {
        Integer forced = dpiOverride;
        if (forced != null) {
            return forced.intValue();
        }
        try {
            int reported = Toolkit.getDefaultToolkit().getScreenResolution();
            if (reported > 0) {
                return reported;
            }
        } catch (Throwable headlessOrUnavailable) {
            // Fall back to 72 DPI when running in headless unit tests.
        }
        return 72;
    }

    /** Converts a desired pixel glyph size into AWT point size for the current DPI. */
    public static int toPointSize(int targetPixels) {
        if (targetPixels <= 0) {
            throw new IllegalArgumentException("targetPixels must be positive: " + targetPixels);
        }
        int dpi = screenDpi();
        return Math.max(1, (int) Math.round(targetPixels * 72.0 / dpi));
    }

    /** Creates a SansSerif CJK-capable font targeting {@code targetPixels} height. */
    public static Font font(int targetPixels, int style) {
        return new Font("SansSerif", style, toPointSize(targetPixels));
    }

    /** Creates a Monospaced font targeting {@code targetPixels} height. */
    public static Font mono(int targetPixels, int style) {
        return new Font("Monospaced", style, toPointSize(targetPixels));
    }

    /** Enables crisp anti-aliased text and geometric stroke hints on a Graphics2D context. */
    public static void configureGraphics(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    }

    /** Truncates a single-line string with an ellipsis so its rendered width fits {@code maxWidthPx}. */
    public static String ellipsize(String text, FontMetrics fm, int maxWidthPx) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (maxWidthPx <= 0) {
            return "";
        }
        if (fm.stringWidth(text) <= maxWidthPx) {
            return text;
        }
        final String ellipsis = "…";
        int ellipsisW = fm.stringWidth(ellipsis);
        if (ellipsisW >= maxWidthPx) {
            return "";
        }
        int budget = maxWidthPx - ellipsisW;
        int used = 0;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n' || cp == '\r') {
                break;
            }
            String ch = new String(Character.toChars(cp));
            int w = fm.stringWidth(ch);
            if (used + w > budget) {
                break;
            }
            out.append(ch);
            used += w;
        }
        out.append(ellipsis);
        return out.toString();
    }

    /** Wraps plain text into lines bounded by {@code maxWidthPx}, preserving codepoint integrity. */
    public static List<String> wrapPlain(String text, FontMetrics fm, int maxWidthPx) {
        List<String> lines = new ArrayList<String>();
        if (text == null || text.isEmpty()) {
            lines.add("");
            return lines;
        }
        int limit = Math.max(24, maxWidthPx);
        StringBuilder line = new StringBuilder();
        int used = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\r') {
                continue;
            }
            if (cp == '\n') {
                lines.add(line.toString());
                line.setLength(0);
                used = 0;
                continue;
            }
            String glyph = cp == '\t' ? "    " : new String(Character.toChars(cp));
            int w = fm.stringWidth(glyph);
            if (used > 0 && used + w > limit) {
                lines.add(line.toString());
                line.setLength(0);
                used = 0;
            }
            line.append(glyph);
            used += w;
        }
        lines.add(line.toString());
        return lines;
    }

    /** Recursively lays out an unparented component tree to exact pixel dimensions. */
    public static void layoutTree(Component component, int width, int height) {
        component.setSize(width, height);
        layoutRecursive(component);
    }

    private static void layoutRecursive(Component component) {
        if (component instanceof Container) {
            Container container = (Container) component;
            container.doLayout();
            Component[] children = container.getComponents();
            for (int i = 0; i < children.length; i++) {
                if (children[i].isVisible()) {
                    layoutRecursive(children[i]);
                }
            }
        }
    }

    /**
     * Renders a full 1072x1448 simulated Kindle device screen (including a 101px mock system
     * status bar at the top and the 1072x1347 booklet container beneath it), with an optional
     * semi-transparent hatched mask over {@code y = 620..1448} to verify keyboard safety.
     */
    public static BufferedImage renderDeviceScreen(final Component bookletView, final String clockText, final boolean drawKeyboardMask) {
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            final BufferedImage[] holder = new BufferedImage[1];
            try {
                javax.swing.SwingUtilities.invokeAndWait(new Runnable() {
                    @Override
                    public void run() {
                        holder[0] = renderDeviceScreen(bookletView, clockText, drawKeyboardMask);
                    }
                });
                return holder[0];
            } catch (Exception failure) {
                throw new IllegalStateException("Offscreen EDT render failed", failure);
            }
        }
        layoutTree(bookletView, SCREEN_W, CONTAINER_H);
        BufferedImage image = new BufferedImage(SCREEN_W, SCREEN_H, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = image.createGraphics();
        try {
            configureGraphics(g);
            g.setColor(INK_WHITE);
            g.fillRect(0, 0, SCREEN_W, SCREEN_H);

            // Simulated 101px native Kindle status bar ('T' chrome style)
            drawMockStatusBar(g, clockText == null ? "上午 02:00" : clockText);

            // Render booklet container at y = STATUS_BAR_H (101..1448)
            Graphics2D bodyG = (Graphics2D) g.create(0, STATUS_BAR_H, SCREEN_W, CONTAINER_H);
            try {
                paintOffscreen(bookletView, bodyG);
            } finally {
                bodyG.dispose();
            }

            if (drawKeyboardMask) {
                drawKeyboardSafetyZone(g);
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static void drawMockStatusBar(Graphics2D g, String clockText) {
        g.setColor(INK_WHITE);
        g.fillRect(0, 0, SCREEN_W, STATUS_BAR_H);
        g.setColor(INK_BLACK);
        g.setFont(font(24, Font.BOLD));
        FontMetrics fm = g.getFontMetrics();
        int baseY = (STATUS_BAR_H - 16 + fm.getAscent() - fm.getDescent()) / 2;
        g.drawString(clockText, PAD_X, baseY);
        String right = "WiFi · 86%";
        int rw = fm.stringWidth(right);
        g.drawString(right, SCREEN_W - PAD_X - rw - 52, baseY);
        // Battery icon
        int bx = SCREEN_W - PAD_X - 42;
        int by = baseY - 18;
        g.setStroke(new BasicStroke(2f));
        g.drawRect(bx, by, 36, 20);
        g.fillRect(bx + 36, by + 5, 4, 10);
        g.fillRect(bx + 3, by + 3, 26, 14);
        // Quick-settings chevron in center
        int cx = SCREEN_W / 2;
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(cx - 42, 26, cx, 38);
        g.drawLine(cx, 38, cx + 42, 26);
        g.setStroke(new BasicStroke(1f));
        g.setColor(INK_LIGHT);
        g.drawLine(0, STATUS_BAR_H - 1, SCREEN_W, STATUS_BAR_H - 1);
    }

    private static void drawKeyboardSafetyZone(Graphics2D g) {
        int top = DEVICE_KEYBOARD_TOP_Y;
        int h = SCREEN_H - top;
        g.setColor(new Color(0, 0, 0, 36));
        g.fillRect(0, top, SCREEN_W, h);
        g.setColor(new Color(0, 0, 0, 95));
        g.setStroke(new BasicStroke(1f));
        for (int x = -h; x < SCREEN_W; x += 28) {
            g.drawLine(x, SCREEN_H, x + h, top);
        }
        g.setColor(INK_BLACK);
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{14f, 8f}, 0f));
        g.drawLine(0, top, SCREEN_W, top);

        String tag = "▲ Kindle 原生软键盘遮挡上沿 (y = 620 px) — 输入区与发送键必须全部在此线之上 ▲";
        g.setFont(font(22, Font.BOLD));
        FontMetrics fm = g.getFontMetrics();
        int tw = fm.stringWidth(tag) + 32;
        int tx = (SCREEN_W - tw) / 2;
        int ty = top + 28;
        g.setColor(INK_BLACK);
        g.fillRect(tx, ty, tw, 46);
        g.setColor(INK_WHITE);
        g.drawString(tag, tx + 16, ty + (46 + fm.getAscent() - fm.getDescent()) / 2);
    }

    /**
     * Paints a laid-out component hierarchy onto an offscreen Graphics2D on both Kindle AGUI
     * (where Container.paint skips unshown children without a native peer) and desktop Swing
     * (where printAll traverses the full hierarchy once without double-painting).
     */
    public static void paintOffscreen(Component root, Graphics2D g) {
        boolean agui = false;
        try {
            String tk = Toolkit.getDefaultToolkit().getClass().getName();
            agui = tk.contains("AGUI");
        } catch (Throwable ignored) {
        }
        if (agui) {
            disableDoubleBuffering(root);
            paintAguiTree(root, g);
        } else {
            root.printAll(g);
        }
    }

    private static void disableDoubleBuffering(Component component) {
        if (component instanceof javax.swing.JComponent) {
            ((javax.swing.JComponent) component).setDoubleBuffered(false);
        }
        if (component instanceof Container) {
            Component[] children = ((Container) component).getComponents();
            for (int i = 0; i < children.length; i++) {
                disableDoubleBuffering(children[i]);
            }
        }
    }

    private static void paintAguiTree(Component component, Graphics2D graphics) {
        if (!component.isVisible() || component.getWidth() <= 0 || component.getHeight() <= 0) {
            return;
        }
        Graphics2D local = (Graphics2D) graphics.create();
        try {
            local.translate(component.getX(), component.getY());
            local.clipRect(0, 0, component.getWidth(), component.getHeight());
            component.paint(local);
            if (component instanceof Container) {
                Component[] children = ((Container) component).getComponents();
                for (int i = children.length - 1; i >= 0; i--) {
                    paintAguiTree(children[i], local);
                }
            }
        } finally {
            local.dispose();
        }
    }
}
