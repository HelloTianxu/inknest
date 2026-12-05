package com.slisea.inkui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;

/**
 * Keyboard-safe top-half input sheet ({@code height = 496 px <= SAFE_KEYBOARD_Y = 520 px}).
 *
 * <p>Kindle's native on-screen keyboard is a separate X11 window covering the lower half of the
 * screen ({@code y >= 620 px}). Docking all editable text areas, quick-phrase chips and the
 * primary Send button strictly inside the upper {@code 0..496 px} band guarantees 100% visibility
 * and touchability while typing.
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkTopComposer extends JPanel {
    /** Fixed total height in pixels (strictly within {@link InkMetrics#SAFE_KEYBOARD_Y}). */
    public static final int COMPOSER_HEIGHT = 496;

    private final JTextArea editor;
    private final InkButton cancelButton;
    private final InkButton sendButton;
    private final InkButton targetChip;
    private final JPanel quickRow;
    private String placeholder = "在此输入消息（回车直接发送，Shift+回车换行）…";
    private String statusHint = "草稿仅存本机内存，点击「发送」后才向所选模型发起请求";
    private String attachmentLabel = "";
    private Consumer<String> onSubmit;
    private Runnable onPickAttachment;

    public InkTopComposer(String initialDraft, Consumer<String> onSubmit, Runnable onCancel) {
        super(new BorderLayout(0, 10));
        this.onSubmit = onSubmit;
        setOpaque(true);
        setBackground(InkMetrics.INK_WHITE);
        setBorder(BorderFactory.createEmptyBorder(10, InkMetrics.PAD_X, 12, InkMetrics.PAD_X));
        setPreferredSize(new Dimension(InkMetrics.SCREEN_W, COMPOSER_HEIGHT));

        // 1. Top action bar (Cancel | Target summary chip | Primary Send)
        JPanel topBar = new JPanel(new BorderLayout(12, 0));
        topBar.setOpaque(false);
        cancelButton = new InkButton("取消", InkButton.Style.SECONDARY, onCancel).setCompact(56, 22, 18);
        sendButton = new InkButton("发送 ↵", InkButton.Style.PRIMARY, new Runnable() {
            @Override public void run() { submit(); }
        }).setCompact(56, 24, 24);
        targetChip = new InkButton("模型：默认", InkButton.Style.SUBTLE, null).setCompact(56, 20, 14);
        JPanel centerWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        centerWrap.setOpaque(false);
        centerWrap.add(targetChip);
        topBar.add(cancelButton, BorderLayout.WEST);
        topBar.add(centerWrap, BorderLayout.CENTER);
        topBar.add(sendButton, BorderLayout.EAST);

        // 2. Framed zero-scrollbar JTextArea with placeholder support
        // Note: JTextArea.paintComponent is final in Kindle AGUI, so placeholder text is painted
        // by editorFrame.paint() after child painting when the draft is empty.
        editor = new JTextArea(initialDraft == null ? "" : initialDraft);
        editor.setLineWrap(true);
        editor.setWrapStyleWord(true);
        editor.setFont(InkMetrics.font(InkMetrics.FONT_BODY, Font.PLAIN));
        editor.setBackground(InkMetrics.INK_WHITE);
        editor.setForeground(InkMetrics.INK_BLACK);
        editor.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        // Enter submits; Shift+Enter inserts newline
        editor.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "ink-submit");
        editor.getActionMap().put("ink-submit", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                submit();
            }
        });

        JPanel editorFrame = new JPanel(new BorderLayout()) {
            @Override
            public void paint(Graphics graphics) {
                super.paint(graphics);
                if (editor.getText().isEmpty() && placeholder != null && !placeholder.isEmpty()) {
                    Graphics2D g = (Graphics2D) graphics.create();
                    try {
                        InkMetrics.configureGraphics(g);
                        g.setFont(InkMetrics.font(24, Font.PLAIN));
                        g.setColor(InkMetrics.INK_MUTED);
                        FontMetrics fm = g.getFontMetrics();
                        g.drawString(InkMetrics.ellipsize(placeholder, fm, Math.max(40, getWidth() - 32)),
                                16, 16 + fm.getAscent());
                    } finally {
                        g.dispose();
                    }
                }
            }

            @Override
            protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    InkMetrics.configureGraphics(g);
                    int arc = InkMetrics.RADIUS_CARD * 2;
                    g.setColor(InkMetrics.INK_WHITE);
                    g.fillRoundRect(1, 1, getWidth() - 2, getHeight() - 2, arc, arc);
                    g.setColor(InkMetrics.INK_BLACK);
                    g.setStroke(new BasicStroke(1.8f));
                    g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, arc, arc);
                } finally {
                    g.dispose();
                }
            }
        };
        editorFrame.setOpaque(false);
        editorFrame.setBackground(InkMetrics.INK_WHITE);
        editorFrame.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        editorFrame.add(editor, BorderLayout.CENTER);

        // 3. Quick-phrases & document picker strip + status line
        JPanel bottomArea = new JPanel(new BorderLayout(0, 6));
        bottomArea.setOpaque(false);
        quickRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        quickRow.setOpaque(false);
        rebuildQuickRow(null);

        JPanel hintLine = new JPanel() {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(InkMetrics.CONTENT_W, 30);
            }

            @Override
            protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    InkMetrics.configureGraphics(g);
                    g.setFont(InkMetrics.font(InkMetrics.FONT_META, Font.PLAIN));
                    g.setColor(InkMetrics.INK_MUTED);
                    FontMetrics fm = g.getFontMetrics();
                    String info = attachmentLabel.isEmpty() ? statusHint : ("已附带文档：" + attachmentLabel + "  ·  " + statusHint);
                    g.drawString(InkMetrics.ellipsize(info, fm, getWidth()), 2, fm.getAscent() + 2);
                } finally {
                    g.dispose();
                }
            }
        };
        hintLine.setOpaque(false);
        bottomArea.add(quickRow, BorderLayout.NORTH);
        bottomArea.add(hintLine, BorderLayout.SOUTH);

        add(topBar, BorderLayout.NORTH);
        add(editorFrame, BorderLayout.CENTER);
        add(bottomArea, BorderLayout.SOUTH);
    }

    public void setTargetSummary(String summaryText, Runnable onTargetClick) {
        targetChip.setText(summaryText == null ? "" : summaryText);
        if (onTargetClick != null) {
            targetChip.onClick(onTargetClick);
        }
    }

    public void setSendLabel(String label) {
        sendButton.setText(label == null || label.isEmpty() ? "发送 ↵" : label);
    }

    public void setPlaceholder(String text) {
        this.placeholder = text == null ? "" : text;
        editor.repaint();
    }

    public void setStatusHint(String hint) {
        this.statusHint = hint == null ? "" : hint;
        repaint();
    }

    public void setAttachment(String fileName, Runnable onPick) {
        this.attachmentLabel = fileName == null ? "" : fileName;
        this.onPickAttachment = onPick;
        repaint();
    }

    /** Populates quick-insert snippet chips alongside an optional document attachment button. */
    public void setQuickSnippets(List<String> labels, final List<String> contents, Runnable pickDocumentAction) {
        this.onPickAttachment = pickDocumentAction;
        quickRow.removeAll();
        if (pickDocumentAction != null) {
            quickRow.add(new InkButton(attachmentLabel.isEmpty() ? "＋ 文档附件" : "更换文档",
                    InkButton.Style.SUBTLE, pickDocumentAction).setCompact(48, 20, 14));
        }
        if (labels != null && contents != null) {
            int limit = Math.min(4, Math.min(labels.size(), contents.size()));
            for (int i = 0; i < limit; i++) {
                final String snippet = contents.get(i);
                String title = labels.get(i);
                InkButton chip = new InkButton(title == null || title.isEmpty() ? "快捷语" : title,
                        InkButton.Style.SUBTLE, new Runnable() {
                    @Override
                    public void run() {
                        String cur = editor.getText();
                        editor.setText(cur.isEmpty() ? snippet : (cur + "\n" + snippet));
                        editor.requestFocusInWindow();
                    }
                }).setCompact(48, 20, 14);
                quickRow.add(chip);
            }
        }
        quickRow.revalidate();
        quickRow.repaint();
    }

    private void rebuildQuickRow(Runnable pickDoc) {
        setQuickSnippets(null, null, pickDoc);
    }

    public String getDraft() {
        return editor.getText();
    }

    public void setDraft(String text) {
        editor.setText(text == null ? "" : text);
    }

    public JTextArea editorComponent() {
        return editor;
    }

    public void focusEditor() {
        editor.requestFocusInWindow();
    }

    public void submit() {
        String text = editor.getText();
        if (text == null || text.trim().isEmpty()) {
            setStatusHint("请先输入提问内容再发送");
            return;
        }
        if (onSubmit != null) {
            onSubmit.accept(text);
        }
    }
}
