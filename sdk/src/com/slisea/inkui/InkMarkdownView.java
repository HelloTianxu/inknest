package com.slisea.inkui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.GeneralPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JPanel;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemMarker;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.LinkReferenceDefinition;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;

/**
 * Deterministic CommonMark 0.21 AST + multi-turn AI conversation paginator drawn via {@link Graphics2D}.
 *
 * <p>Eliminates {@code JTextPane} and {@code JScrollPane} completely:
 * <ul>
 *   <li>Renders adaptive rounded user chat bubbles, collapsible rounded thinking cards
 *       ({@code ▸ 思考过程} / {@code ▾ 思考过程}), rounded tool status &amp; approval cards, inline
 *       turn action pills (rewrite, regenerate, rollback, branch switch), and full-width book-grade
 *       assistant Markdown (headings with hairline rules, inline code pills, rounded fenced code
 *       cards, blockquotes, task lists, and GFM wrapped tables);</li>
 *   <li>Bounded at 64 KiB per block and depth 48 so Kindle CVM's 100 KB thread stack never overflows;</li>
 *   <li>Supports tap-to-toggle thinking, tap-to-approve tools, tap-to-inspect links, press+release
 *       turn action pills, and left/right touch page turning.</li>
 * </ul>
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkMarkdownView extends JPanel {
    private static final int STYLE_PLAIN = 0;
    private static final int STYLE_BOLD = 1;
    private static final int STYLE_ITALIC = 2;
    private static final int STYLE_MONO = 4;
    private static final int STYLE_STRIKE = 8;
    private static final int STYLE_LINK = 16;
    private static final int STYLE_MUTED = 32;

    private static final int MAX_DEPTH = 48;
    private static final int MAX_BYTES = 65536;
    private static final float BEZIER_KAPPA = 0.55228475f;
    private static final boolean IS_AGUI = detectAguiToolkit();

    private static boolean detectAguiToolkit() {
        try {
            String name = java.awt.Toolkit.getDefaultToolkit().getClass().getName();
            return name != null && name.contains("AGUI");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isUnsupportedAguiEmoji(int cp) {
        return (cp >= 0x1F000 && cp <= 0x1FAFF) || cp == 0xFE0F || cp == 0xFE0E || cp == 0x200D;
    }

    private static final Parser PARSER = Parser.builder().extensions(Arrays.<Extension>asList(
            TablesExtension.create(),
            StrikethroughExtension.create(),
            TaskListItemsExtension.create()
    )).build();

    public enum BlockKind {
        USER,
        REASONING,
        TOOL,
        ASSISTANT
    }

    /** Tappable capsule action rendered on a message block's header row. */
    public static final class Action {
        public final String label;
        public final Runnable onTap;

        public Action(String label, Runnable onTap) {
            this.label = label == null ? "" : label;
            this.onTap = onTap;
        }
    }

    /** Immutable structured unit in a conversation or standalone Markdown view. */
    public static final class Block {
        public final String id;
        public final BlockKind kind;
        public final String header;
        public final String content;
        public final boolean defaultExpanded;
        public final boolean pendingApproval;
        public final Runnable onApprove;
        public final Runnable onDeny;
        public final List<Action> actions;

        private Block(String id, BlockKind kind, String header, String content,
                      boolean defaultExpanded, boolean pendingApproval,
                      Runnable onApprove, Runnable onDeny, List<Action> actions) {
            this.id = id == null ? "" : id;
            this.kind = kind;
            this.header = header == null ? "" : header;
            this.content = boundUtf8(content == null ? "" : content);
            this.defaultExpanded = defaultExpanded;
            this.pendingApproval = pendingApproval;
            this.onApprove = onApprove;
            this.onDeny = onDeny;
            this.actions = actions == null
                    ? Collections.<Action>emptyList()
                    : Collections.unmodifiableList(new ArrayList<Action>(actions));
        }

        public static Block user(String id, String roleLabel, String text) {
            return new Block(id, BlockKind.USER,
                    roleLabel == null || roleLabel.isEmpty() ? "你" : roleLabel,
                    text, false, false, null, null, null);
        }

        public static Block reasoning(String id, String reasoningText, boolean defaultExpanded) {
            return new Block(id, BlockKind.REASONING, "思考过程", reasoningText,
                    defaultExpanded, false, null, null, null);
        }

        public static Block tool(String id, String toolHeader, String detail,
                                 boolean pendingApproval, Runnable onApprove, Runnable onDeny) {
            return new Block(id, BlockKind.TOOL, toolHeader, detail,
                    false, pendingApproval, onApprove, onDeny, null);
        }

        public static Block assistant(String id, String roleAndModelMeta, String markdown) {
            return new Block(id, BlockKind.ASSISTANT, roleAndModelMeta, markdown,
                    false, false, null, null, null);
        }

        /** Returns a copy of this block carrying header action pills. */
        public Block withActions(List<Action> nextActions) {
            return new Block(id, kind, header, content, defaultExpanded, pendingApproval,
                    onApprove, onDeny, nextActions);
        }

        private static String boundUtf8(String text) {
            byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
            if (utf8.length <= MAX_BYTES) {
                return text;
            }
            String cut = new String(utf8, 0, MAX_BYTES - 128, StandardCharsets.UTF_8);
            return cut + "\n…[内容超出 64KiB 安全显示上限，已截断]";
        }
    }

    private static final class Span {
        final String text;
        final int style;
        final String linkUrl;

        Span(String text, int style, String linkUrl) {
            this.text = text;
            this.style = style;
            this.linkUrl = linkUrl;
        }
    }

    private static final class Run {
        final String text;
        final int style;
        final int x;
        final int width;
        final String linkUrl;

        Run(String text, int style, int x, int width, String linkUrl) {
            this.text = text;
            this.style = style;
            this.x = x;
            this.width = width;
            this.linkUrl = linkUrl;
        }
    }

    private static final class Pill {
        final String blockId;
        final String label;
        final int x;
        final int width;
        final boolean onLightCard;
        final Runnable action;

        Pill(String blockId, String label, int x, int width, boolean onLightCard, Runnable action) {
            this.blockId = blockId;
            this.label = label;
            this.x = x;
            this.width = width;
            this.onLightCard = onLightCard;
            this.action = action;
        }
    }

    private static final class Row {
        final List<Run> runs = new ArrayList<Run>();
        final List<Pill> pills = new ArrayList<Pill>();
        int blockSeq;
        int codeSeq;
        int fontPx = InkMetrics.FONT_BODY;
        int height;
        int ascent;
        int spaceBefore;
        int indent;
        int quoteDepth;
        int contentWidth;
        boolean keepWithNext;

        // Visual decorations
        boolean assistantMetaDot;
        boolean headingRule;
        int headingLevel;
        boolean thematicRule;
        boolean codeFill;
        boolean codeTop;
        boolean codeBottom;
        boolean reasoningHeader;
        boolean reasoningBody;
        boolean reasoningBottom;
        String reasoningId;
        boolean userCard;
        boolean userCardTop;
        boolean userCardBottom;
        int cardX;
        int cardW;

        boolean toolCard;
        boolean toolCardTop;
        boolean toolCardBottom;
        boolean toolApprovalButtons;
        Runnable approveAction;
        Runnable denyAction;

        boolean tableRow;
        boolean tableHeader;
        boolean tableTop;
        boolean tableBottom;
        int[] tableColumns;

        String semantic = "";
    }

    private static final class HitZone {
        final Rectangle rect;
        final Runnable action;
        final boolean requiresPress;
        final Pill pill;

        HitZone(Rectangle rect, Runnable action, boolean requiresPress, Pill pill) {
            this.rect = rect;
            this.action = action;
            this.requiresPress = requiresPress;
            this.pill = pill;
        }
    }

    private final List<Block> blocks = new ArrayList<Block>();
    private final Set<String> userExpandedIds = new HashSet<String>();
    private final Set<String> userCollapsedIds = new HashSet<String>();
    private final Map<String, Boolean> defaultExpandedMap = new HashMap<String, Boolean>();
    private final List<List<Row>> pages = new ArrayList<List<Row>>();
    private final List<HitZone> activeHits = new ArrayList<HitZone>();

    private int pageIndex;
    private int lastLayoutW = -1;
    private int lastLayoutH = -1;
    private int nextCodeSeq = 1;
    private boolean dirty = true;
    private boolean interactive = true;
    private HitZone pressedHit;
    private Runnable onPageChange;
    private Consumer<String> onLinkTap;

    public InkMarkdownView() {
        setOpaque(true);
        setBackground(InkMetrics.INK_WHITE);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                dirty = true;
                repaint();
            }
        });
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!interactive || !isEnabled()) {
                    return;
                }
                pressedHit = findHit(e.getX(), e.getY());
                if (pressedHit != null && pressedHit.pill != null) {
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (!interactive || !isEnabled()) {
                    pressedHit = null;
                    return;
                }
                HitZone wasPressed = pressedHit;
                pressedHit = null;
                if (wasPressed != null && wasPressed.pill != null) {
                    repaint();
                }
                handleRelease(e.getX(), e.getY(), wasPressed);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (pressedHit != null) {
                    boolean hadPill = pressedHit.pill != null;
                    pressedHit = null;
                    if (hadPill) {
                        repaint();
                    }
                }
            }
        });
    }

    public void setInteractive(boolean value) {
        this.interactive = value;
    }

    public void setOnPageChange(Runnable listener) {
        this.onPageChange = listener;
    }

    public void setOnLinkTap(Consumer<String> listener) {
        this.onLinkTap = listener;
    }

    /** Convenience setter for rendering a single Markdown document. */
    public void setMarkdown(String markdown) {
        setBlocks(Collections.singletonList(Block.assistant("doc", "", markdown)));
    }

    /** Sets the ordered conversation/document blocks and triggers deterministic pagination. */
    public void setBlocks(List<Block> nextBlocks) {
        blocks.clear();
        defaultExpandedMap.clear();
        if (nextBlocks != null) {
            for (int i = 0; i < nextBlocks.size(); i++) {
                Block b = nextBlocks.get(i);
                if (b != null) {
                    blocks.add(b);
                    if (b.kind == BlockKind.REASONING) {
                        defaultExpandedMap.put(b.id, Boolean.valueOf(b.defaultExpanded));
                    }
                }
            }
        }
        dirty = true;
        repaint();
    }

    public boolean isReasoningExpanded(String blockId) {
        if (blockId == null) {
            return false;
        }
        if (userExpandedIds.contains(blockId)) {
            return true;
        }
        if (userCollapsedIds.contains(blockId)) {
            return false;
        }
        return Boolean.TRUE.equals(defaultExpandedMap.get(blockId));
    }

    public void toggleReasoning(String blockId) {
        if (blockId == null) {
            return;
        }
        if (isReasoningExpanded(blockId)) {
            userExpandedIds.remove(blockId);
            userCollapsedIds.add(blockId);
        } else {
            userCollapsedIds.remove(blockId);
            userExpandedIds.add(blockId);
        }
        dirty = true;
        ensureLayout();
        repaint();
        if (onPageChange != null) {
            onPageChange.run();
        }
    }

    public int pageCount() {
        ensureLayout();
        return Math.max(1, pages.size());
    }

    public int pageIndex() {
        ensureLayout();
        return pageIndex;
    }

    public void setPageIndex(int target) {
        ensureLayout();
        int clamped = Math.max(0, Math.min(target, pages.size() - 1));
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

    public void jumpToLastPage() {
        ensureLayout();
        setPageIndex(pages.size() - 1);
    }

    /** Returns the hit rectangle of a visible action pill on the active page, or {@code null}. */
    public Rectangle findActionPillBounds(String blockId, String label) {
        for (int i = 0; i < activeHits.size(); i++) {
            HitZone hit = activeHits.get(i);
            if (hit.pill != null
                    && (blockId == null || blockId.equals(hit.pill.blockId))
                    && hit.pill.label.equals(label)) {
                return new Rectangle(hit.rect);
            }
        }
        return null;
    }

    private HitZone findHit(int x, int y) {
        for (int i = 0; i < activeHits.size(); i++) {
            HitZone hit = activeHits.get(i);
            if (hit.rect.contains(x, y)) {
                return hit;
            }
        }
        return null;
    }

    private static boolean sameHitTarget(HitZone a, HitZone b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        if (a.pill != null && b.pill != null) {
            return a.pill == b.pill
                    || (a.pill.blockId.equals(b.pill.blockId) && a.pill.label.equals(b.pill.label));
        }
        return a.rect.equals(b.rect);
    }

    private void handleRelease(int x, int y, HitZone wasPressed) {
        HitZone hit = findHit(x, y);
        if (hit != null) {
            if (!hit.requiresPress || sameHitTarget(wasPressed, hit)) {
                if (hit.action != null) {
                    hit.action.run();
                }
            }
            return;
        }
        if (wasPressed != null && wasPressed.requiresPress) {
            return;
        }
        int w = getWidth();
        if (w > 0) {
            if (x < (w * 2) / 5) {
                prevPage();
            } else {
                nextPage();
            }
        }
    }

    private Font fontFor(int px, int style) {
        int awtStyle = ((style & STYLE_BOLD) != 0 ? Font.BOLD : 0)
                | ((style & STYLE_ITALIC) != 0 ? Font.ITALIC : 0);
        if ((style & STYLE_MONO) != 0) {
            return InkMetrics.mono(px, awtStyle);
        }
        return InkMetrics.font(px, awtStyle);
    }

    private void ensureLayout() {
        int w = getWidth() > 0 ? getWidth() : InkMetrics.SCREEN_W;
        int h = getHeight() > 0 ? getHeight() : (InkMetrics.CONTAINER_H - InkMetrics.HEADER_H - InkMetrics.FOOTER_H);
        if (!dirty && w == lastLayoutW && h == lastLayoutH && !pages.isEmpty()) {
            return;
        }
        lastLayoutW = w;
        lastLayoutH = h;
        dirty = false;
        pages.clear();
        nextCodeSeq = 1;

        int usableW = Math.max(160, w - InkMetrics.PAD_X * 2);
        int usableH = Math.max(120, h - 24);
        List<Row> allRows = new ArrayList<Row>();

        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            int topGap = (i == 0) ? 4 : 20;
            int beforeCount = allRows.size();
            switch (b.kind) {
                case USER:
                    layoutUserBlock(b, allRows, usableW, topGap);
                    break;
                case REASONING:
                    layoutReasoningBlock(b, allRows, usableW, topGap);
                    break;
                case TOOL:
                    layoutToolBlock(b, allRows, usableW, topGap);
                    break;
                case ASSISTANT:
                default:
                    layoutAssistantBlock(b, allRows, usableW, topGap);
                    break;
            }
            int seq = i + 1;
            for (int rIdx = beforeCount; rIdx < allRows.size(); rIdx++) {
                allRows.get(rIdx).blockSeq = seq;
            }
        }

        // Slice rows into deterministic fixed-height pages without overflowing usableH
        List<Row> sheet = new ArrayList<Row>();
        int usedH = 0;
        for (int i = 0; i < allRows.size(); i++) {
            Row r = allRows.get(i);
            int space = sheet.isEmpty() ? 0 : r.spaceBefore;
            int keepH = space + r.height;
            if (r.keepWithNext && i + 1 < allRows.size()) {
                Row next = allRows.get(i + 1);
                if (keepH + next.spaceBefore + next.height <= usableH) {
                    keepH += next.spaceBefore + next.height;
                }
            }
            if (!sheet.isEmpty() && usedH + keepH > usableH) {
                pages.add(sheet);
                sheet = new ArrayList<Row>();
                usedH = 0;
                space = 0;
            }
            r.spaceBefore = space;
            sheet.add(r);
            usedH += space + r.height;
        }
        if (!sheet.isEmpty() || pages.isEmpty()) {
            pages.add(sheet);
        }
        if (pageIndex >= pages.size()) {
            pageIndex = pages.size() - 1;
        }
    }

    private int measurePillsWidth(List<Action> actions, FontMetrics pfm) {
        if (actions == null || actions.isEmpty()) {
            return 0;
        }
        int sum = 0;
        for (int i = 0; i < actions.size(); i++) {
            String lbl = actions.get(i).label;
            int pw = Math.max(40, pfm.stringWidth(lbl) + 24);
            if (i > 0) sum += 8;
            sum += pw;
        }
        return sum;
    }

    private void populateHeaderPills(Row row, String blockId, List<Action> actions,
                                     int rightEdgeX, boolean onLightCard, FontMetrics pfm) {
        if (actions == null || actions.isEmpty()) {
            return;
        }
        int cursor = rightEdgeX;
        for (int i = actions.size() - 1; i >= 0; i--) {
            Action act = actions.get(i);
            int pw = Math.max(40, pfm.stringWidth(act.label) + 24);
            cursor -= pw;
            row.pills.add(0, new Pill(blockId, act.label, cursor, pw, onLightCard, act.onTap));
            cursor -= 8;
        }
    }

    private int measureNaturalTextWidth(String text, FontMetrics fm) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int widest = 0;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (int i = 0; i < lines.length; i++) {
            widest = Math.max(widest, fm.stringWidth(lines[i]));
        }
        return widest;
    }

    private void layoutUserBlock(Block b, List<Row> out, int usableW, int topGap) {
        FontMetrics rfm = getFontMetrics(fontFor(InkMetrics.FONT_META, STYLE_BOLD));
        FontMetrics pfm = getFontMetrics(fontFor(19, STYLE_BOLD));
        FontMetrics bfm = getFontMetrics(fontFor(InkMetrics.FONT_BODY, STYLE_PLAIN));

        int pillsW = measurePillsWidth(b.actions, pfm);
        int headerNaturalW = rfm.stringWidth(b.header) + (pillsW > 0 ? pillsW + 24 : 0);
        int textNaturalW = measureNaturalTextWidth(b.content, bfm);

        int padIn = 20;
        int maxCardW = Math.min(usableW, Math.max(280, (usableW * 82) / 100));
        int minCardW = Math.min(maxCardW, Math.max(220, headerNaturalW + padIn * 2 + 8));
        int cardW = Math.min(maxCardW, Math.max(minCardW, Math.max(headerNaturalW, textNaturalW) + padIn * 2 + 8));
        int cardX = usableW - cardW;
        int innerW = Math.max(80, cardW - padIn * 2);

        List<Row> cardRows = new ArrayList<Row>();
        Row roleRow = baseRow(InkMetrics.FONT_META, cardX + padIn, 0, false);
        int rowH = b.actions.isEmpty() ? (rfm.getHeight() + 14) : 48;
        roleRow.height = rowH;
        roleRow.ascent = (rowH + rfm.getAscent() - rfm.getDescent()) / 2 + 2;
        int availRoleW = Math.max(36, innerW - (pillsW > 0 ? pillsW + 14 : 0));
        String roleText = InkMetrics.ellipsize(b.header, rfm, availRoleW);
        roleRow.runs.add(new Run(roleText, STYLE_BOLD | STYLE_MUTED, cardX + padIn, rfm.stringWidth(roleText), null));
        populateHeaderPills(roleRow, b.id, b.actions, cardX + cardW - 16, true, pfm);
        roleRow.semantic = roleText;
        roleRow.keepWithNext = true;
        cardRows.add(roleRow);

        List<Row> bodyRows = wrapSpans(
                Collections.singletonList(new Span(b.content, STYLE_PLAIN, null)),
                InkMetrics.FONT_BODY, cardX + padIn, 0, false, innerW);
        if (!bodyRows.isEmpty()) {
            Row last = bodyRows.get(bodyRows.size() - 1);
            last.height += 12;
        }
        cardRows.addAll(bodyRows);

        for (int i = 0; i < cardRows.size(); i++) {
            Row r = cardRows.get(i);
            r.userCard = true;
            r.userCardTop = (i == 0);
            r.userCardBottom = (i == cardRows.size() - 1);
            r.cardX = cardX;
            r.cardW = cardW;
            if (i == 0) {
                r.spaceBefore = topGap;
            }
            out.add(r);
        }
    }

    private void layoutReasoningBlock(Block b, List<Row> out, int usableW, int topGap) {
        boolean open = isReasoningExpanded(b.id);
        boolean hasBody = open && !b.content.trim().isEmpty();
        int charCount = b.content.trim().codePointCount(0, b.content.trim().length());
        String label = (open ? "▾ 思考过程（点击收起 · " : "▸ 思考过程（已折叠 · 点击展开 · ") + charCount + " 字）";

        Row header = baseRow(22, 20, 0, false);
        header.reasoningHeader = true;
        header.reasoningBottom = !hasBody;
        header.reasoningId = b.id;
        header.spaceBefore = topGap;
        header.height = 52;
        FontMetrics fm = getFontMetrics(fontFor(22, STYLE_BOLD));
        header.ascent = (52 + fm.getAscent() - fm.getDescent()) / 2;
        String clipped = InkMetrics.ellipsize(label, fm, usableW - 40);
        header.runs.add(new Run(clipped, STYLE_BOLD, 20, fm.stringWidth(clipped), null));
        header.semantic = clipped;
        out.add(header);

        if (hasBody) {
            List<Row> lines = wrapSpans(
                    Collections.singletonList(new Span(b.content.trim(), STYLE_MUTED, null)),
                    23, 28, 0, false, usableW - 48);
            for (int i = 0; i < lines.size(); i++) {
                Row r = lines.get(i);
                r.reasoningBody = true;
                r.reasoningBottom = (i == lines.size() - 1);
                if (i == 0) {
                    r.height += 4;
                    r.ascent += 4;
                }
                if (i == lines.size() - 1) {
                    r.height += 10;
                }
                out.add(r);
            }
        }
    }

    private void layoutToolBlock(Block b, List<Row> out, int usableW, int topGap) {
        List<Row> card = new ArrayList<Row>();
        Row head = baseRow(22, 18, 0, false);
        FontMetrics hfm = getFontMetrics(fontFor(22, STYLE_BOLD));
        String title = "[工具] " + (b.header.isEmpty() ? "调用" : b.header);
        String clippedTitle = InkMetrics.ellipsize(title, hfm, usableW - 36);
        head.runs.add(new Run(clippedTitle, STYLE_BOLD, 18, hfm.stringWidth(clippedTitle), null));
        head.semantic = clippedTitle;
        head.height = hfm.getHeight() + 16;
        head.ascent = hfm.getAscent() + 9;
        head.keepWithNext = true;
        card.add(head);

        if (!b.content.trim().isEmpty()) {
            List<Row> detail = wrapSpans(
                    Collections.singletonList(new Span(b.content.trim(), STYLE_MONO | STYLE_MUTED, null)),
                    InkMetrics.FONT_MONO, 18, 0, true, usableW - 36);
            if (!detail.isEmpty()) {
                detail.get(0).height += 4;
                detail.get(0).ascent += 4;
            }
            card.addAll(detail);
        }

        if (b.pendingApproval) {
            Row btnRow = baseRow(22, 16, 0, false);
            btnRow.height = 70;
            btnRow.toolApprovalButtons = true;
            btnRow.approveAction = b.onApprove;
            btnRow.denyAction = b.onDeny;
            btnRow.semantic = "[待批准] 允许执行 / 拒绝";
            card.add(btnRow);
        } else if (!card.isEmpty()) {
            card.get(card.size() - 1).height += 10;
        }

        for (int i = 0; i < card.size(); i++) {
            Row r = card.get(i);
            r.toolCard = true;
            r.toolCardTop = (i == 0);
            r.toolCardBottom = (i == card.size() - 1);
            r.cardX = 0;
            r.cardW = usableW;
            if (i == 0) {
                r.spaceBefore = topGap;
            }
            out.add(r);
        }
    }

    private void layoutAssistantBlock(Block b, List<Row> out, int usableW, int topGap) {
        int startIdx = out.size();
        if (!b.header.isEmpty() || !b.actions.isEmpty()) {
            FontMetrics mfm = getFontMetrics(fontFor(InkMetrics.FONT_META, STYLE_BOLD));
            FontMetrics pfm = getFontMetrics(fontFor(19, STYLE_BOLD));
            int pillsW = measurePillsWidth(b.actions, pfm);
            Row meta = baseRow(InkMetrics.FONT_META, 0, 0, false);
            int rowH = b.actions.isEmpty() ? (mfm.getHeight() + 10) : 48;
            meta.height = rowH;
            meta.ascent = (rowH + mfm.getAscent() - mfm.getDescent()) / 2;
            meta.assistantMetaDot = !b.header.isEmpty();
            int dotOffset = meta.assistantMetaDot ? 18 : 0;
            int availMetaW = Math.max(48, usableW - dotOffset - (pillsW > 0 ? pillsW + 16 : 0));
            String clipped = InkMetrics.ellipsize(b.header, mfm, availMetaW);
            if (!clipped.isEmpty()) {
                meta.runs.add(new Run(clipped, STYLE_BOLD | STYLE_MUTED, dotOffset, mfm.stringWidth(clipped), null));
            }
            populateHeaderPills(meta, b.id, b.actions, usableW, false, pfm);
            meta.semantic = clipped;
            meta.keepWithNext = true;
            out.add(meta);
        }

        String source = b.content;
        if (isPathological(source)) {
            addPlainRows(out, "[嵌套层级过深，按纯文本安全展示]\n" + source, STYLE_MONO, InkMetrics.FONT_MONO, 14, 0, true, usableW - 28, 8);
        } else {
            Node doc = null;
            boolean tooDeep = false;
            try {
                doc = PARSER.parse(source);
                tooDeep = exceedsDepth(doc);
            } catch (StackOverflowError overflow) {
                tooDeep = true;
            }
            if (tooDeep || doc == null) {
                addPlainRows(out, "[结构层级超出安全栈上限，按原文展示]\n" + source, STYLE_MONO, InkMetrics.FONT_MONO, 14, 0, true, usableW - 28, 8);
            } else {
                layoutAstChildren(doc, out, 0, 0, usableW, 0);
            }
        }
        if (out.size() > startIdx) {
            out.get(startIdx).spaceBefore = Math.max(out.get(startIdx).spaceBefore, topGap);
        }
    }

    private void layoutAstChildren(Node parent, List<Row> out, int indent, int quote, int width, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        for (Node n = parent.getFirstChild(); n != null; n = n.getNext()) {
            layoutAstNode(n, out, indent, quote, width, depth);
        }
    }

    private void layoutAstNode(Node n, List<Row> out, int indent, int quote, int width, int depth) {
        indent = Math.min(indent, width / 3);
        if (n instanceof Heading) {
            int level = ((Heading) n).getLevel();
            int px = level == 1 ? 36 : (level == 2 ? 31 : (level == 3 ? 28 : 26));
            List<Row> rows = wrapSpans(collectInlines(n, STYLE_BOLD, null, 0), px, indent, quote, false, width - indent);
            if (!rows.isEmpty()) {
                rows.get(0).spaceBefore = level <= 2 ? 18 : 14;
                Row last = rows.get(rows.size() - 1);
                last.keepWithNext = true;
                if (level <= 2) {
                    last.headingRule = true;
                    last.headingLevel = level;
                    last.height += 8;
                }
            }
            out.addAll(rows);
        } else if (n instanceof Paragraph) {
            List<Row> rows = wrapSpans(collectInlines(n, STYLE_PLAIN, null, 0), InkMetrics.FONT_BODY, indent, quote, false, width - indent);
            if (!rows.isEmpty()) {
                rows.get(0).spaceBefore = 10;
            }
            out.addAll(rows);
        } else if (n instanceof BlockQuote) {
            layoutAstChildren(n, out, indent + 24, quote + 1, width, depth + 1);
        } else if (n instanceof BulletList || n instanceof OrderedList) {
            int num = (n instanceof OrderedList) ? ((OrderedList) n).getStartNumber() : 0;
            boolean firstItem = true;
            for (Node item = n.getFirstChild(); item != null; item = item.getNext()) {
                String marker = (n instanceof OrderedList) ? (num++ + ".") : "•";
                Node fc = item.getFirstChild();
                if (fc instanceof TaskListItemMarker) {
                    marker = ((TaskListItemMarker) fc).isChecked() ? "[✓]" : "[ ]";
                } else if (fc instanceof Paragraph && fc.getFirstChild() instanceof TaskListItemMarker) {
                    marker = ((TaskListItemMarker) fc.getFirstChild()).isChecked() ? "[✓]" : "[ ]";
                }
                FontMetrics fm = getFontMetrics(fontFor(InkMetrics.FONT_BODY, STYLE_BOLD));
                int markerW = fm.stringWidth(marker) + 12;
                int childIndent = Math.min(indent + Math.max(32, markerW), width / 3);
                int before = out.size();
                layoutAstChildren(item, out, childIndent, quote, width, depth + 1);
                if (out.size() == before) {
                    addPlainRows(out, "", STYLE_PLAIN, InkMetrics.FONT_BODY, childIndent, quote, false, width - childIndent, 0);
                }
                Row first = out.get(before);
                first.spaceBefore = firstItem ? Math.max(first.spaceBefore, 8) : 4;
                first.runs.add(0, new Run(marker, STYLE_BOLD, indent, fm.stringWidth(marker), null));
                first.semantic = marker + " " + first.semantic;
                firstItem = false;
            }
        } else if (n instanceof FencedCodeBlock) {
            FencedCodeBlock code = (FencedCodeBlock) n;
            String info = code.getInfo() == null ? "" : code.getInfo().trim();
            layoutCodeCard(out, info, code.getLiteral(), indent, quote, width, 12);
        } else if (n instanceof IndentedCodeBlock) {
            layoutCodeCard(out, "", ((IndentedCodeBlock) n).getLiteral(), indent, quote, width, 12);
        } else if (n instanceof HtmlBlock) {
            layoutCodeCard(out, "html", ((HtmlBlock) n).getLiteral(), indent, quote, width, 10);
        } else if (n instanceof ThematicBreak) {
            Row r = baseRow(InkMetrics.FONT_BODY, indent, quote, false);
            r.thematicRule = true;
            r.height = 20;
            r.spaceBefore = 10;
            out.add(r);
        } else if (n instanceof TableBlock) {
            layoutTable(n, out, indent, quote, width);
        } else if (n instanceof LinkReferenceDefinition) {
            // Reference definitions do not emit standalone visual lines.
        } else {
            layoutAstChildren(n, out, indent, quote, width, depth + 1);
        }
    }

    private List<Span> collectInlines(Node parent, int style, String linkUrl, int depth) {
        List<Span> list = new ArrayList<Span>();
        if (depth > MAX_DEPTH) {
            return list;
        }
        for (Node n = parent.getFirstChild(); n != null; n = n.getNext()) {
            if (n instanceof Text) {
                appendTextWithAutolinks(list, ((Text) n).getLiteral(), style, linkUrl);
            } else if (n instanceof Code) {
                list.add(new Span(((Code) n).getLiteral(), style | STYLE_MONO, linkUrl));
            } else if (n instanceof SoftLineBreak) {
                list.add(new Span(" ", style, linkUrl));
            } else if (n instanceof HardLineBreak) {
                list.add(new Span("\n", style, linkUrl));
            } else if (n instanceof HtmlInline) {
                list.add(new Span(((HtmlInline) n).getLiteral(), style | STYLE_MONO, linkUrl));
            } else if (n instanceof TaskListItemMarker) {
                // Handled as bullet marker at list item root.
            } else if (n instanceof Image) {
                list.add(new Span("[图片: ", style | STYLE_MUTED, linkUrl));
                list.addAll(collectInlines(n, style | STYLE_MUTED, linkUrl, depth + 1));
                list.add(new Span("]", style | STYLE_MUTED, linkUrl));
            } else {
                int s = style;
                String url = linkUrl;
                if (n instanceof StrongEmphasis) s |= STYLE_BOLD;
                if (n instanceof Emphasis) s |= STYLE_ITALIC;
                if (n instanceof Strikethrough) s |= STYLE_STRIKE;
                if (n instanceof Link) {
                    s |= STYLE_LINK;
                    url = ((Link) n).getDestination();
                }
                list.addAll(collectInlines(n, s, url, depth + 1));
            }
        }
        return list;
    }

    private void layoutCodeCard(List<Row> out, String langInfo, String literal,
                                int indent, int quote, int width, int firstSpace) {
        int cSeq = nextCodeSeq++;
        List<Row> codeRows = new ArrayList<Row>();
        int innerIndent = indent + 16;
        int availW = Math.max(48, width - indent - 32);

        if (langInfo != null && !langInfo.isEmpty()) {
            List<Row> head = wrapSpans(
                    Collections.singletonList(new Span(langInfo.toUpperCase(), STYLE_BOLD | STYLE_MONO | STYLE_MUTED, null)),
                    19, innerIndent, quote, true, availW);
            if (!head.isEmpty()) {
                head.get(0).keepWithNext = true;
            }
            codeRows.addAll(head);
        }

        String norm = (literal == null ? "" : literal).replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = norm.split("\n", -1);
        int count = lines.length;
        if (count > 1 && lines[count - 1].isEmpty()) {
            count--;
        }
        for (int i = 0; i < count; i++) {
            codeRows.addAll(wrapSpans(
                    Collections.singletonList(new Span(lines[i], STYLE_MONO, null)),
                    InkMetrics.FONT_MONO, innerIndent, quote, true, availW));
        }

        if (codeRows.isEmpty()) {
            return;
        }
        Row first = codeRows.get(0);
        first.spaceBefore = firstSpace;
        first.height += 8;
        first.ascent += 6;
        Row last = codeRows.get(codeRows.size() - 1);
        last.height += 8;

        for (int i = 0; i < codeRows.size(); i++) {
            Row r = codeRows.get(i);
            r.codeSeq = cSeq;
            r.codeFill = true;
            r.codeTop = (i == 0);
            r.codeBottom = (i == codeRows.size() - 1);
            out.add(r);
        }
    }

    private void addPlainRows(List<Row> out, String text, int style, int fontPx,
                              int indent, int quote, boolean codeFill, int availW, int spaceBefore) {
        List<Row> rows = wrapSpans(Collections.singletonList(new Span(text, style, null)),
                fontPx, indent, quote, codeFill, availW);
        if (!rows.isEmpty()) {
            rows.get(0).spaceBefore = spaceBefore;
        }
        out.addAll(rows);
    }

    private Row baseRow(int fontPx, int indent, int quote, boolean codeFill) {
        Row r = new Row();
        r.fontPx = fontPx;
        r.indent = indent;
        r.quoteDepth = quote;
        r.codeFill = codeFill;
        FontMetrics regular = getFontMetrics(fontFor(fontPx, codeFill ? STYLE_MONO : STYLE_PLAIN));
        FontMetrics bold = getFontMetrics(fontFor(fontPx, STYLE_BOLD));
        r.ascent = Math.max(regular.getAscent(), bold.getAscent()) + 4;
        r.height = Math.max(regular.getHeight(), bold.getHeight()) + (codeFill ? 9 : 12);
        return r;
    }

    private List<Row> wrapSpans(List<Span> spans, int fontPx, int indent, int quote, boolean codeFill, int availW) {
        int limit = Math.max(28, availW);
        List<Row> rows = new ArrayList<Row>();
        Row row = baseRow(fontPx, indent, quote, codeFill);
        int used = 0;
        StringBuilder runBuf = new StringBuilder();
        StringBuilder semBuf = new StringBuilder();
        int runStyle = STYLE_PLAIN;
        String runUrl = null;
        int runX = indent;

        for (int sIdx = 0; sIdx < spans.size(); sIdx++) {
            Span span = spans.get(sIdx);
            if (runBuf.length() > 0) {
                FontMetrics pfm = getFontMetrics(fontFor(fontPx, runStyle));
                String chunk = runBuf.toString();
                row.runs.add(new Run(chunk, runStyle, runX, pfm.stringWidth(chunk), runUrl));
                if (!codeFill && (runStyle & STYLE_MONO) != 0 && used + 6 <= limit) {
                    used += 6;
                }
                runBuf.setLength(0);
            }
            boolean inlineMono = !codeFill && (span.style & STYLE_MONO) != 0 && !span.text.isEmpty();
            if (inlineMono && used > 0 && used + 6 <= limit) {
                used += 6;
            }
            runStyle = span.style;
            runUrl = span.linkUrl;
            runX = indent + used;
            FontMetrics fm = getFontMetrics(fontFor(fontPx, span.style));

            for (int i = 0; i < span.text.length(); ) {
                // Keep ASCII words whole when they fit on the next line
                if (!codeFill && isAsciiWord(span.text.charAt(i)) && (i == 0 || !isAsciiWord(span.text.charAt(i - 1)))) {
                    int end = i + 1;
                    while (end < span.text.length() && isAsciiWord(span.text.charAt(end))) {
                        end++;
                    }
                    int wordW = fm.stringWidth(span.text.substring(i, end));
                    if (used > 0 && wordW <= limit && used + wordW > limit) {
                        if (runBuf.length() > 0) {
                            String chunk = runBuf.toString();
                            row.runs.add(new Run(chunk, runStyle, runX, fm.stringWidth(chunk), runUrl));
                            runBuf.setLength(0);
                        }
                        row.semantic = semBuf.toString();
                        row.contentWidth = used;
                        rows.add(row);
                        row = baseRow(fontPx, indent, quote, codeFill);
                        used = inlineMono ? Math.min(4, limit / 8) : 0;
                        semBuf.setLength(0);
                        runX = indent + used;
                    }
                }
                int cp = span.text.codePointAt(i);
                i += Character.charCount(cp);
                if (cp == '\r' || (IS_AGUI && isUnsupportedAguiEmoji(cp))) {
                    continue;
                }
                String glyph = (cp == '\t') ? "    " : new String(Character.toChars(cp));
                int gw = fm.stringWidth(glyph);
                if (cp == '\n' || (used > 0 && used + gw > limit)) {
                    if (runBuf.length() > 0) {
                        String chunk = runBuf.toString();
                        row.runs.add(new Run(chunk, runStyle, runX, fm.stringWidth(chunk), runUrl));
                        runBuf.setLength(0);
                    }
                    row.semantic = semBuf.toString();
                    row.contentWidth = used;
                    rows.add(row);
                    row = baseRow(fontPx, indent, quote, codeFill);
                    used = 0;
                    semBuf.setLength(0);
                    runX = indent;
                    if (cp == '\n') {
                        continue;
                    }
                }
                runBuf.append(glyph);
                semBuf.append(glyph);
                used += gw;
            }
        }
        if (runBuf.length() > 0) {
            FontMetrics fm = getFontMetrics(fontFor(fontPx, runStyle));
            String chunk = runBuf.toString();
            row.runs.add(new Run(chunk, runStyle, runX, fm.stringWidth(chunk), runUrl));
        }
        row.semantic = semBuf.toString();
        row.contentWidth = used;
        rows.add(row);
        return rows;
    }

    private void layoutTable(Node table, List<Row> out, int indent, int quote, int width) {
        List<TableRow> trs = new ArrayList<TableRow>();
        for (Node sec = table.getFirstChild(); sec != null; sec = sec.getNext()) {
            for (Node r = sec.getFirstChild(); r != null; r = r.getNext()) {
                if (r instanceof TableRow) {
                    trs.add((TableRow) r);
                }
            }
        }
        int cols = 0;
        for (int i = 0; i < trs.size(); i++) {
            int c = 0;
            for (Node cell = trs.get(i).getFirstChild(); cell != null; cell = cell.getNext()) c++;
            cols = Math.max(cols, c);
        }
        if (cols == 0) {
            return;
        }
        int tableW = width - indent;
        int colW = tableW / cols;
        if (cols > 5 || colW < 150) {
            addPlainRows(out, "表格（宽表自动转逐列卡片）", STYLE_BOLD | STYLE_MUTED, 22, indent, quote, false, tableW, 10);
            List<String> headers = new ArrayList<String>();
            for (Node c = trs.get(0).getFirstChild(); c != null; c = c.getNext()) {
                headers.add(plainText(collectInlines(c, STYLE_BOLD, null, 0)));
            }
            for (int r = 1; r < trs.size(); r++) {
                int col = 0;
                for (Node c = trs.get(r).getFirstChild(); c != null; c = c.getNext(), col++) {
                    String hName = col < headers.size() ? headers.get(col) : ("列" + (col + 1));
                    addPlainRows(out, "• " + hName + "：", STYLE_BOLD, 22, indent + 8, quote, false, tableW - 8, col == 0 ? 8 : 2);
                    out.addAll(wrapSpans(collectInlines(c, STYLE_PLAIN, null, 0), 24, indent + 24, quote, false, tableW - 24));
                }
            }
            return;
        }

        boolean firstTableRow = true;
        for (int rIdx = 0; rIdx < trs.size(); rIdx++) {
            TableRow tr = trs.get(rIdx);
            List<List<Row>> cellLines = new ArrayList<List<Row>>();
            List<TableCell.Alignment> aligns = new ArrayList<TableCell.Alignment>();
            int maxLines = 1;
            boolean isHeader = false;
            for (Node c = tr.getFirstChild(); c != null; c = c.getNext()) {
                TableCell tc = (TableCell) c;
                isHeader |= tc.isHeader();
                List<Row> wrapped = wrapSpans(collectInlines(c, tc.isHeader() ? STYLE_BOLD : STYLE_PLAIN, null, 0),
                        23, 0, 0, false, colW - 24);
                cellLines.add(wrapped);
                maxLines = Math.max(maxLines, wrapped.size());
                aligns.add(tc.getAlignment());
            }
            for (int ln = 0; ln < maxLines; ln++) {
                Row row = baseRow(23, indent, quote, false);
                if (firstTableRow && ln == 0) {
                    row.spaceBefore = 12;
                    firstTableRow = false;
                }
                row.tableRow = true;
                row.tableHeader = isHeader;
                row.tableTop = (ln == 0);
                row.tableBottom = (ln == maxLines - 1);
                row.contentWidth = colW * cols;
                row.tableColumns = new int[cols + 1];
                for (int c = 0; c <= cols; c++) {
                    row.tableColumns[c] = indent + c * colW;
                }
                StringBuilder sem = new StringBuilder();
                for (int c = 0; c < cellLines.size(); c++) {
                    if (ln < cellLines.get(c).size()) {
                        Row cl = cellLines.get(c).get(ln);
                        int extra = 0;
                        if (aligns.get(c) == TableCell.Alignment.RIGHT) {
                            extra = Math.max(0, colW - 24 - cl.contentWidth);
                        } else if (aligns.get(c) == TableCell.Alignment.CENTER) {
                            extra = Math.max(0, (colW - 24 - cl.contentWidth) / 2);
                        }
                        for (int k = 0; k < cl.runs.size(); k++) {
                            Run run = cl.runs.get(k);
                            row.runs.add(new Run(run.text, run.style, indent + c * colW + 12 + extra + run.x, run.width, run.linkUrl));
                        }
                        if (sem.length() > 0) sem.append(" | ");
                        sem.append(cl.semantic);
                    }
                }
                row.semantic = sem.toString();
                out.add(row);
            }
        }
    }

    private static String plainText(List<Span> spans) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < spans.size(); i++) sb.append(spans.get(i).text);
        return sb.toString();
    }

    private static void appendTextWithAutolinks(List<Span> out, String text, int style, String existingUrl) {
        if (text == null || text.isEmpty()) {
            out.add(new Span("", style, existingUrl));
            return;
        }
        if (existingUrl != null || (style & STYLE_MONO) != 0 || (!text.contains("http://") && !text.contains("https://"))) {
            out.add(new Span(text, style, existingUrl));
            return;
        }
        int idx = 0;
        int len = text.length();
        while (idx < len) {
            int h1 = text.indexOf("https://", idx);
            int h2 = text.indexOf("http://", idx);
            int start = (h1 < 0) ? h2 : (h2 < 0 ? h1 : Math.min(h1, h2));
            if (start < 0) {
                out.add(new Span(text.substring(idx), style, null));
                break;
            }
            if (start > idx) {
                out.add(new Span(text.substring(idx, start), style, null));
            }
            int end = start;
            while (end < len) {
                char c = text.charAt(end);
                if (Character.isWhitespace(c) || c == '<' || c == '>' || c == '"' || c == '\'' || c == ')' || c == ']' || c == '）' || c == '】') {
                    break;
                }
                end++;
            }
            while (end > start && (text.charAt(end - 1) == '.' || text.charAt(end - 1) == ',' || text.charAt(end - 1) == ';' || text.charAt(end - 1) == '。' || text.charAt(end - 1) == '，')) {
                end--;
            }
            String url = text.substring(start, end);
            out.add(new Span(url, style | STYLE_LINK, url));
            idx = end;
        }
    }

    private static boolean isAsciiWord(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '_' || c == '-';
    }

    private static boolean isPathological(String text) {
        int prefix = 0;
        int delimiters = 0;
        boolean leading = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                prefix = 0;
                delimiters = 0;
                leading = true;
                continue;
            }
            if (leading && (c == ' ' || c == '\t' || c == '>')) {
                prefix += (c == '\t') ? 4 : 1;
                if (prefix > MAX_DEPTH * 2) return true;
            } else {
                leading = false;
            }
            if (c == '[' || c == '*' || c == '_') {
                if (++delimiters > 1024) return true;
            }
        }
        return false;
    }

    private static boolean exceedsDepth(Node root) {
        Node n = root;
        int depth = 0;
        int count = 0;
        while (n != null) {
            if (++count > 32768 || depth > MAX_DEPTH) return true;
            if (n.getFirstChild() != null) {
                n = n.getFirstChild();
                depth++;
                continue;
            }
            while (n != null && n.getNext() == null) {
                n = n.getParent();
                depth--;
            }
            if (n != null) {
                n = n.getNext();
            }
        }
        return false;
    }

    private static GeneralPath buildSelectiveRoundPath(float x, float y, float w, float h,
                                                       float topRadius, float bottomRadius) {
        float maxR = Math.max(0f, Math.min(w / 2f, h / 2f));
        float tr = Math.min(maxR, Math.max(0f, topRadius));
        float br = Math.min(maxR, Math.max(0f, bottomRadius));
        float kt = tr * BEZIER_KAPPA;
        float kb = br * BEZIER_KAPPA;

        GeneralPath p = new GeneralPath();
        p.moveTo(x + tr, y);
        p.lineTo(x + w - tr, y);
        if (tr > 0f) {
            p.curveTo(x + w - tr + kt, y, x + w, y + tr - kt, x + w, y + tr);
        }
        p.lineTo(x + w, y + h - br);
        if (br > 0f) {
            p.curveTo(x + w, y + h - br + kb, x + w - br + kb, y + h, x + w - br, y + h);
        }
        p.lineTo(x + br, y + h);
        if (br > 0f) {
            p.curveTo(x + br - kb, y + h, x, y + h - br + kb, x, y + h - br);
        }
        p.lineTo(x, y + tr);
        if (tr > 0f) {
            p.curveTo(x, y + tr - kt, x + tr - kt, y, x + tr, y);
        }
        p.closePath();
        return p;
    }

    private static void paintCardGroup(Graphics2D g, int x, int y, int w, int h,
                                       int radius, boolean roundTop, boolean roundBottom,
                                       Color fill, Color border, float strokeWidth,
                                       int shadedHeaderH) {
        float tr = roundTop ? radius : 4f;
        float br = roundBottom ? radius : 4f;
        GeneralPath outer = buildSelectiveRoundPath(x, y, w, h, tr, br);
        if (fill != null) {
            g.setColor(fill);
            g.fill(outer);
        }
        if (shadedHeaderH > 0 && shadedHeaderH < h) {
            GeneralPath headPath = buildSelectiveRoundPath(x, y, w, shadedHeaderH, tr, 0f);
            g.setColor(InkMetrics.INK_LIGHT);
            g.fill(headPath);
            g.setColor(InkMetrics.INK_BLACK);
            g.setStroke(new BasicStroke(1f));
            g.drawLine(x + 1, y + shadedHeaderH, x + w - 1, y + shadedHeaderH);
        }
        if (border != null && strokeWidth > 0f) {
            g.setColor(border);
            g.setStroke(new BasicStroke(strokeWidth));
            g.draw(outer);
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        ensureLayout();
        activeHits.clear();
        if (pages.isEmpty()) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            InkMetrics.configureGraphics(g);
            g.setColor(InkMetrics.INK_WHITE);
            g.fillRect(0, 0, w, h);

            int padX = InkMetrics.PAD_X;
            int usableW = w - padX * 2;
            List<Row> sheet = pages.get(pageIndex);
            int n = sheet.size();
            int[] rowY = new int[n];
            int curY = 12;
            for (int i = 0; i < n; i++) {
                curY += sheet.get(i).spaceBefore;
                rowY[i] = curY;
                curY += sheet.get(i).height;
            }

            // Pass 1: Unified rounded card containers across contiguous rows on this page
            for (int i = 0; i < n; ) {
                Row r = sheet.get(i);
                if (r.userCard) {
                    int end = i;
                    while (end + 1 < n && sheet.get(end + 1).userCard && sheet.get(end + 1).blockSeq == r.blockSeq) {
                        end++;
                    }
                    int gy = rowY[i];
                    int gh = (rowY[end] + sheet.get(end).height) - gy;
                    paintCardGroup(g, padX + r.cardX, gy, r.cardW, gh,
                            InkMetrics.RADIUS_BUBBLE,
                            r.userCardTop, sheet.get(end).userCardBottom,
                            InkMetrics.INK_LIGHT, InkMetrics.INK_BLACK, 1.8f, 0);
                    i = end + 1;
                } else if (r.reasoningHeader || r.reasoningBody) {
                    int end = i;
                    while (end + 1 < n
                            && (sheet.get(end + 1).reasoningHeader || sheet.get(end + 1).reasoningBody)
                            && sheet.get(end + 1).blockSeq == r.blockSeq) {
                        end++;
                    }
                    int gy = rowY[i];
                    int gh = (rowY[end] + sheet.get(end).height) - gy;
                    boolean hasExpandedBody = (end > i || r.reasoningBody);
                    int headH = (r.reasoningHeader && end > i) ? r.height : 0;
                    paintCardGroup(g, padX, gy, usableW, gh,
                            InkMetrics.RADIUS_CARD,
                            r.reasoningHeader, sheet.get(end).reasoningBottom,
                            hasExpandedBody ? InkMetrics.INK_WHITE : InkMetrics.INK_LIGHT,
                            InkMetrics.INK_BLACK, 1.4f, headH);
                    i = end + 1;
                } else if (r.toolCard) {
                    int end = i;
                    while (end + 1 < n && sheet.get(end + 1).toolCard && sheet.get(end + 1).blockSeq == r.blockSeq) {
                        end++;
                    }
                    int gy = rowY[i];
                    int gh = (rowY[end] + sheet.get(end).height) - gy;
                    int headH = r.toolCardTop ? r.height : 0;
                    paintCardGroup(g, padX + r.cardX, gy, r.cardW, gh,
                            InkMetrics.RADIUS_CARD,
                            r.toolCardTop, sheet.get(end).toolCardBottom,
                            InkMetrics.INK_WHITE, InkMetrics.INK_BLACK, 1.5f, headH);
                    i = end + 1;
                } else if (r.codeFill) {
                    int end = i;
                    while (end + 1 < n && sheet.get(end + 1).codeFill
                            && !sheet.get(end + 1).toolCard
                            && sheet.get(end + 1).codeSeq == r.codeSeq) {
                        end++;
                    }
                    int gy = rowY[i];
                    int gh = (rowY[end] + sheet.get(end).height) - gy;
                    int cx = padX + Math.max(0, r.indent - 16);
                    int cw = Math.max(32, usableW - Math.max(0, r.indent - 16));
                    paintCardGroup(g, cx, gy, cw, gh,
                            InkMetrics.RADIUS_CARD,
                            r.codeTop, sheet.get(end).codeBottom,
                            InkMetrics.INK_LIGHT, InkMetrics.INK_BLACK, 1.3f, 0);
                    i = end + 1;
                } else {
                    i++;
                }
            }

            // Pass 2: Per-row decorations, tables, blockquotes, text runs, and interactive pills
            for (int i = 0; i < n; i++) {
                final Row r = sheet.get(i);
                int y = rowY[i];

                if (r.reasoningHeader) {
                    final String id = r.reasoningId;
                    activeHits.add(new HitZone(new Rectangle(padX, y, usableW, r.height), new Runnable() {
                        @Override public void run() { toggleReasoning(id); }
                    }, false, null));
                } else if (r.reasoningBody) {
                    g.setColor(InkMetrics.INK_MUTED);
                    g.fillRoundRect(padX + 14, y + 3, 4, Math.max(4, r.height - 6), 4, 4);
                }

                if (r.toolCard && r.toolApprovalButtons) {
                    paintToolApprovalButtons(g, padX + r.cardX + 16, y + 9, r);
                    continue;
                }

                if (r.tableHeader) {
                    g.setColor(InkMetrics.INK_LIGHT);
                    g.fillRect(padX + r.indent, y, r.contentWidth, r.height);
                }

                if (r.thematicRule) {
                    g.setColor(InkMetrics.INK_MUTED);
                    g.setStroke(new BasicStroke(1.5f));
                    g.drawLine(padX + r.indent, y + r.height / 2, padX + usableW, y + r.height / 2);
                    continue;
                }

                // Blockquote rounded vertical bars
                g.setColor(InkMetrics.INK_BLACK);
                for (int q = 0; q < Math.min(4, r.quoteDepth); q++) {
                    g.fillRoundRect(padX + q * 12, y + 2, 4, Math.max(4, r.height - 4), 4, 4);
                }

                // Assistant header badge dot
                if (r.assistantMetaDot) {
                    int dy = y + r.ascent - 12;
                    g.setColor(InkMetrics.INK_BLACK);
                    g.fillOval(padX, dy, 9, 9);
                }

                // Heading subtle bottom rule (H1 / H2)
                if (r.headingRule) {
                    g.setColor(r.headingLevel == 1 ? InkMetrics.INK_BLACK : InkMetrics.INK_LIGHT);
                    g.setStroke(new BasicStroke(r.headingLevel == 1 ? 1.5f : 1.2f));
                    g.drawLine(padX + r.indent, y + r.height - 3, padX + usableW, y + r.height - 3);
                }

                // Table grid lines
                if (r.tableRow && r.tableColumns != null) {
                    g.setColor(InkMetrics.INK_BLACK);
                    g.setStroke(new BasicStroke(1.1f));
                    for (int c = 0; c < r.tableColumns.length; c++) {
                        int gx = padX + r.tableColumns[c];
                        g.drawLine(gx, y, gx, y + r.height);
                    }
                    if (r.tableTop || i == 0 || !sheet.get(i - 1).tableRow) {
                        g.drawLine(padX + r.indent, y, padX + r.indent + r.contentWidth, y);
                    }
                    if (r.tableBottom || i == n - 1 || !sheet.get(i + 1).tableRow) {
                        g.drawLine(padX + r.indent, y + r.height, padX + r.indent + r.contentWidth, y + r.height);
                    }
                }

                // Text runs, inline code pills & link hit zones
                for (int k = 0; k < r.runs.size(); k++) {
                    final Run run = r.runs.get(k);
                    int rx = padX + run.x;
                    int base = y + r.ascent;
                    if (!r.codeFill && !r.toolCard && (run.style & STYLE_MONO) != 0 && !run.text.isEmpty()) {
                        int pillTop = y + 4;
                        int pillH = Math.max(18, r.height - 8);
                        g.setColor(r.userCard ? InkMetrics.INK_WHITE : InkMetrics.INK_LIGHT);
                        g.fillRoundRect(rx - 4, pillTop, run.width + 8, pillH, 10, 10);
                        g.setColor(InkMetrics.INK_MUTED);
                        g.setStroke(new BasicStroke(1f));
                        g.drawRoundRect(rx - 4, pillTop, run.width + 8, pillH, 10, 10);
                    }
                    g.setFont(fontFor(r.fontPx, run.style));
                    g.setColor((run.style & STYLE_MUTED) != 0 ? InkMetrics.INK_MUTED : InkMetrics.INK_BLACK);
                    g.drawString(run.text, rx, base);
                    if ((run.style & STYLE_STRIKE) != 0) {
                        g.setStroke(new BasicStroke(1.3f));
                        g.drawLine(rx, base - r.ascent / 3, rx + run.width, base - r.ascent / 3);
                    }
                    if ((run.style & STYLE_LINK) != 0) {
                        g.setStroke(new BasicStroke(1.5f));
                        g.drawLine(rx, base + 3, rx + run.width, base + 3);
                        if (run.linkUrl != null && onLinkTap != null) {
                            final String url = run.linkUrl;
                            activeHits.add(new HitZone(new Rectangle(rx, y, Math.max(24, run.width), r.height), new Runnable() {
                                @Override public void run() { onLinkTap.accept(url); }
                            }, false, null));
                        }
                    }
                }

                // Header turn action pills
                if (!r.pills.isEmpty()) {
                    paintHeaderPills(g, padX, y, r.height, r.pills);
                }
            }
        } finally {
            g.dispose();
        }
    }

    private void paintHeaderPills(Graphics2D g, int padX, int rowY, int rowH, List<Pill> pills) {
        Font f = fontFor(19, STYLE_BOLD);
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        int pillH = 36;
        int py = rowY + (rowH - pillH) / 2;

        for (int i = 0; i < pills.size(); i++) {
            Pill pill = pills.get(i);
            int px = padX + pill.x;
            boolean invert = (pressedHit != null && pressedHit.pill == pill);
            Color fill = invert
                    ? InkMetrics.INK_BLACK
                    : (pill.onLightCard ? InkMetrics.INK_WHITE : InkMetrics.INK_LIGHT);
            g.setColor(fill);
            g.fillRoundRect(px, py, pill.width, pillH, pillH, pillH);
            g.setColor(InkMetrics.INK_BLACK);
            g.setStroke(new BasicStroke(1.3f));
            g.drawRoundRect(px, py, pill.width, pillH, pillH, pillH);

            g.setColor(invert ? InkMetrics.INK_WHITE : InkMetrics.INK_BLACK);
            int tx = px + (pill.width - fm.stringWidth(pill.label)) / 2;
            int ty = py + (pillH + fm.getAscent() - fm.getDescent()) / 2;
            g.drawString(pill.label, tx, ty);

            if (pill.action != null) {
                int hitH = Math.max(48, rowH);
                int hitY = rowY - Math.max(0, (hitH - rowH) / 2);
                activeHits.add(new HitZone(new Rectangle(px - 2, hitY, pill.width + 4, hitH),
                        pill.action, true, pill));
            }
        }
    }

    private void paintToolApprovalButtons(Graphics2D g, int x, int y, final Row r) {
        int btnW = 168;
        int btnH = 52;
        int arc = InkMetrics.RADIUS_BTN * 2;
        Font f = InkMetrics.font(22, Font.BOLD);
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();

        // Approve button (inverted black rounded)
        g.setColor(InkMetrics.INK_BLACK);
        g.fillRoundRect(x, y, btnW, btnH, arc, arc);
        g.setColor(InkMetrics.INK_WHITE);
        String yes = "允许执行";
        g.drawString(yes, x + (btnW - fm.stringWidth(yes)) / 2, y + (btnH + fm.getAscent() - fm.getDescent()) / 2);
        if (r.approveAction != null) {
            activeHits.add(new HitZone(new Rectangle(x, y, btnW, btnH), r.approveAction, false, null));
        }

        // Deny button (white framed rounded)
        int dx = x + btnW + 18;
        g.setColor(InkMetrics.INK_WHITE);
        g.fillRoundRect(dx, y, 128, btnH, arc, arc);
        g.setColor(InkMetrics.INK_BLACK);
        g.setStroke(new BasicStroke(1.8f));
        g.drawRoundRect(dx, y, 128, btnH, arc, arc);
        String no = "拒绝";
        g.drawString(no, dx + (128 - fm.stringWidth(no)) / 2, y + (btnH + fm.getAscent() - fm.getDescent()) / 2);
        if (r.denyAction != null) {
            activeHits.add(new HitZone(new Rectangle(dx, y, 128, btnH), r.denyAction, false, null));
        }
    }

    /** Verifies no page exceeds vertical or horizontal bounds (used by automated layout tests). */
    public boolean layoutFits() {
        ensureLayout();
        int w = getWidth() > 0 ? getWidth() : InkMetrics.SCREEN_W;
        int h = getHeight() > 0 ? getHeight() : (InkMetrics.CONTAINER_H - InkMetrics.HEADER_H - InkMetrics.FOOTER_H);
        int maxW = w - InkMetrics.PAD_X * 2 + 4;
        int maxH = h - 24;
        for (int p = 0; p < pages.size(); p++) {
            int usedH = 0;
            List<Row> sheet = pages.get(p);
            for (int i = 0; i < sheet.size(); i++) {
                Row r = sheet.get(i);
                usedH += r.spaceBefore + r.height;
                for (int k = 0; k < r.runs.size(); k++) {
                    Run run = r.runs.get(k);
                    if (run.x < 0 || run.x + run.width > maxW) {
                        return false;
                    }
                }
                for (int k = 0; k < r.pills.size(); k++) {
                    Pill pill = r.pills.get(k);
                    if (pill.x < 0 || pill.x + pill.width > maxW) {
                        return false;
                    }
                }
            }
            if (usedH > maxH) {
                return false;
            }
        }
        return true;
    }

    /** Returns plain semantic text currently visible on the active page. */
    public String visibleText() {
        ensureLayout();
        if (pages.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        List<Row> sheet = pages.get(pageIndex);
        for (int i = 0; i < sheet.size(); i++) {
            sb.append(sheet.get(i).semantic).append('\n');
        }
        return sb.toString();
    }

    /** Returns plain semantic text across all paginated sheets in reading order. */
    public String fullText() {
        ensureLayout();
        StringBuilder sb = new StringBuilder();
        for (int p = 0; p < pages.size(); p++) {
            List<Row> sheet = pages.get(p);
            for (int i = 0; i < sheet.size(); i++) {
                sb.append(sheet.get(i).semantic).append('\n');
            }
        }
        return sb.toString();
    }
}
