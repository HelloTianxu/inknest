package com.slisea.inkui;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;

/**
 * Automated unit, geometry, DPI-invariance, stack-safety and hit-testing suite for {@code com.slisea.inkui}.
 *
 * <p>Runs under {@code -Xmx32m} and inside {@code environment/agui_runtime_check.py} against
 * device-owned {@code rt.jar + agui.jar}. Ends explicitly with {@code System.exit(0)} so the
 * non-daemon AWT shutdown thread cannot hang test runners.
 *
 * <p>SPDX-License-Identifier: MIT
 */
public final class InkUiTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
        checks++;
    }

    public static void main(String[] args) {
        try {
            testMetricsAndDpiInvariance();
            testButtonsAndIcons();
            testSegBarGridAndSelection();
            testPageListPaginationAndActions();
            testScaffoldAndNonDestructiveOverlay();
            testMarkdownConversationAndSafetyBounds();
            testTopComposerKeyboardSafety();
            System.out.println("InkUiTest: " + checks + " checks passed");
            System.out.flush();
        } finally {
            InkMetrics.setDpiOverride(null);
        }
        System.exit(0);
    }

    private static void testMetricsAndDpiInvariance() {
        InkMetrics.setDpiOverride(Integer.valueOf(72));
        check(InkMetrics.toPointSize(28) == 28, "72 DPI maps 28px to 28pt");

        InkMetrics.setDpiOverride(Integer.valueOf(300));
        int pt300 = InkMetrics.toPointSize(28);
        check(pt300 >= 6 && pt300 <= 8, "300 DPI scales 28px font to ~7pt (" + pt300 + ")");

        // Crucial invariant: physical widget dimensions MUST NOT shrink at 300 DPI!
        InkButton btn = new InkButton("发送消息", InkButton.Style.PRIMARY);
        check(btn.getPreferredSize().height == InkMetrics.BTN_H, "Button height stays 64px at 300 DPI");
        InkIconButton icon = new InkIconButton(InkIconButton.ICON_MENU);
        check(icon.getPreferredSize().width == InkMetrics.MIN_TOUCH, "Icon width stays 64px at 300 DPI");

        InkMetrics.setDpiOverride(Integer.valueOf(72));
        JPanel probe = new JPanel();
        Font f = InkMetrics.font(24, Font.PLAIN);
        FontMetrics fm = probe.getFontMetrics(f);
        String truncated = InkMetrics.ellipsize("这是一段非常长的中文标题用于测试省略号截断行为", fm, 160);
        check(truncated.endsWith("…") && fm.stringWidth(truncated) <= 160, "ellipsize respects pixel cap");

        // Surrogate pair (emoji / supplementary plane) integrity
        String astral = "A\uD83D\uDE80B\uD83D\uDE80C\uD83D\uDE80D\uD83D\uDE80E";
        List<String> wrapped = InkMetrics.wrapPlain(astral, fm, 48);
        check(wrapped.size() >= 2, "wrapPlain splits supplementary characters cleanly");
        for (int i = 0; i < wrapped.size(); i++) {
            String line = wrapped.get(i);
            for (int j = 0; j < line.length(); j++) {
                char c = line.charAt(j);
                if (Character.isHighSurrogate(c)) {
                    check(j + 1 < line.length() && Character.isLowSurrogate(line.charAt(j + 1)),
                            "No broken surrogate pair in wrapped line");
                    j++;
                }
            }
        }
    }

    private static void testButtonsAndIcons() {
        final AtomicInteger clicks = new AtomicInteger();
        InkButton btn = new InkButton("确认", InkButton.Style.PRIMARY, new Runnable() {
            @Override public void run() { clicks.incrementAndGet(); }
        });
        btn.setSize(160, 64);
        btn.doClick();
        check(clicks.get() == 1, "Enabled InkButton fires action");

        btn.setEnabled(false);
        btn.doClick();
        check(clicks.get() == 1, "Disabled InkButton ignores click");

        final AtomicInteger iconClicks = new AtomicInteger();
        InkIconButton globe = new InkIconButton(InkIconButton.ICON_GLOBE, 64, true, new Runnable() {
            @Override public void run() { iconClicks.incrementAndGet(); }
        });
        globe.setActiveState(true);
        check(globe.isActiveState(), "InkIconButton tracks active inverted state");
        globe.doClick();
        check(iconClicks.get() == 1, "InkIconButton fires click");
    }

    private static void testSegBarGridAndSelection() {
        final AtomicInteger chosen = new AtomicInteger(-1);
        InkSegBar seg = new InkSegBar(
                new String[]{"默认", "低", "中", "高", "超高", "Max"},
                3, 56, 0, new java.util.function.IntConsumer() {
                    @Override public void accept(int v) { chosen.set(v); }
                });
        InkMetrics.layoutTree(seg, 900, 112);
        check(seg.getPreferredSize().height == 112, "2x3 InkSegBar height = 112px");
        check(seg.indexAt(450, 80) == 4, "Bottom-middle cell maps to index 4 (超高)");

        seg.dispatchEvent(new MouseEvent(seg, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 450, 80, 1, false));
        check(seg.selectedIndex() == 4 && "超高".equals(seg.selectedValue()) && chosen.get() == 4,
                "Mouse release selects grid segment");
    }

    private static void testPageListPaginationAndActions() {
        final AtomicInteger openedId = new AtomicInteger(-1);
        final AtomicInteger moreId = new AtomicInteger(-1);
        InkPageList list = new InkPageList(100);
        List<InkPageList.Item> items = new ArrayList<InkPageList.Item>();
        for (int i = 0; i < 11; i++) {
            final int id = i;
            items.add(new InkPageList.Item(String.valueOf(i), "会话 " + i, "摘要 " + i, "标签", i == 0,
                    new Runnable() { @Override public void run() { openedId.set(id); } },
                    new Runnable() { @Override public void run() { moreId.set(id); } }));
        }
        list.setItems(items);
        InkMetrics.layoutTree(list, 1072, 420); // 4 rows per page -> 3 pages for 11 items
        check(list.rowsPerPage() == 4, "420px height fits 4 x 100px rows");
        check(list.pageCount() == 3, "11 items across 4/page = 3 pages");

        // Click body of row 1 -> opens item 1
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 200, 150, 1, false));
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 200, 150, 1, false));
        check(openedId.get() == 1 && moreId.get() == -1, "Row body click triggers onOpen");

        // Click trailing '⋯' box of row 2 -> triggers onMore, NOT onOpen
        int moreX = 1072 - InkMetrics.PAD_X - 20;
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, moreX, 250, 1, false));
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, moreX, 250, 1, false));
        check(moreId.get() == 2 && openedId.get() == 1, "Trailing more box triggers onMore only");

        list.nextPage();
        check(list.pageIndex() == 1, "Advances to page 2");
        list.nextPage();
        list.nextPage();
        check(list.pageIndex() == 2, "Clamps at final page");

        // Leading checkbox zone toggles onCheck without triggering onOpen or onMore
        final AtomicInteger checkedId = new AtomicInteger(-1);
        List<InkPageList.Item> checkItems = new ArrayList<InkPageList.Item>();
        checkItems.add(new InkPageList.Item("c0", "待选会话", "摘要", "", false,
                new Runnable() { @Override public void run() { openedId.set(99); } },
                new Runnable() { @Override public void run() { moreId.set(99); } })
                .withCheckbox(false, new Runnable() { @Override public void run() { checkedId.set(0); } }));
        list.setItems(checkItems);
        list.setPageIndex(0);
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 42, 50, 1, false));
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 42, 50, 1, false));
        check(checkedId.get() == 0 && openedId.get() == 1 && moreId.get() == 2,
                "Leading checkbox zone triggers onCheck only");
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 220, 50, 1, false));
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 220, 50, 1, false));
        check(openedId.get() == 99, "Title zone beside checkbox still triggers onOpen");
    }

    private static void testScaffoldAndNonDestructiveOverlay() {
        InkScaffold scaffold = new InkScaffold("主标题", "副标题");
        JPanel body = new JPanel();
        scaffold.setBody(body);
        scaffold.setFooter(new JPanel());
        InkMetrics.layoutTree(scaffold, InkMetrics.SCREEN_W, InkMetrics.CONTAINER_H);

        check(body.getHeight() == InkMetrics.CONTAINER_H - InkMetrics.HEADER_H - InkMetrics.FOOTER_H,
                "Body receives exact remaining height between 80px header and 80px footer");

        JPanel overlay = new JPanel();
        scaffold.showOverlay(overlay, 460);
        InkMetrics.layoutTree(scaffold, InkMetrics.SCREEN_W, InkMetrics.CONTAINER_H);
        check(scaffold.hasOverlay() && overlay.getHeight() == 460 && scaffold.getBody() == body,
                "Overlay docks at top with requested height while keeping underlying Body intact");

        scaffold.hideOverlay();
        check(!scaffold.hasOverlay() && scaffold.getBody() == body, "Hiding overlay preserves Body");
    }

    private static void testMarkdownConversationAndSafetyBounds() {
        final AtomicBoolean approved = new AtomicBoolean(false);
        final AtomicReference<String> tappedUrl = new AtomicReference<String>();
        InkMarkdownView view = new InkMarkdownView();
        view.setOnLinkTap(new java.util.function.Consumer<String>() {
            @Override public void accept(String url) { tappedUrl.set(url); }
        });

        List<InkMarkdownView.Block> blocks = new ArrayList<InkMarkdownView.Block>();
        blocks.add(InkMarkdownView.Block.user("u1", "你", "请对比算法复杂度并给出链接。"));
        blocks.add(InkMarkdownView.Block.reasoning("r1", "这是一段默认折叠的思考内容，只有在用户点击折叠条后才会展开显示详细推理步骤。", false));
        blocks.add(InkMarkdownView.Block.tool("t1", "mcp_exec", "cmd=status", true,
                new Runnable() { @Override public void run() { approved.set(true); } },
                new Runnable() { @Override public void run() {} }));
        blocks.add(InkMarkdownView.Block.assistant("a1", "助手 · DeepSeek",
                "# 标题一\n\n访问 [CommonMark](https://commonmark.org) 了解规范，支持 **粗体**、*斜体*、~~删除线~~ 与 `inline_code`。\n\n"
                + "| 阶段 | 复杂度 | 备注 |\n| --- | :---: | ---: |\n| 构建 | O(N) | 线性扫描 |\n| 切页 | O(N) | 零重排 |\n\n"
                + "```java\nint x = 42;\n```"));
        view.setBlocks(blocks);

        InkScaffold host = new InkScaffold("测试", "");
        host.setBody(view);
        BufferedImage rendered = InkMetrics.renderDeviceScreen(host, "12:00", false);
        check(rendered.getWidth() == InkMetrics.SCREEN_W && rendered.getHeight() == InkMetrics.SCREEN_H,
                "Offscreen render produces 1072x1448 image");
        check(view.layoutFits(), "All laid-out rows fit strictly within viewport bounds");
        check(!view.isReasoningExpanded("r1"), "Reasoning starts collapsed when defaultExpanded=false");
        check(!view.visibleText().contains("详细推理步骤"), "Collapsed reasoning text is hidden");

        view.toggleReasoning("r1");
        InkMetrics.renderDeviceScreen(host, "12:00", false);
        check(view.isReasoningExpanded("r1") && view.visibleText().contains("详细推理步骤"),
                "Toggling reasoning reveals reasoning body");
        check(view.layoutFits(), "Expanded reasoning still fits page bounds");

        // Pathological 120-level nested blockquote must degrade gracefully without StackOverflowError
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 120; i++) deep.append("> ");
        deep.append("深层嵌套防栈溢出测试");
        view.setMarkdown(deep.toString());
        InkMetrics.renderDeviceScreen(host, "12:00", false);
        check(view.layoutFits() && view.pageCount() >= 1, "120-deep blockquote handled safely without stack overflow");

        // Multi-page document + touch page turning
        StringBuilder longDoc = new StringBuilder();
        for (int i = 1; i <= 60; i++) {
            longDoc.append("## 章节 ").append(i).append("\n这是一段用于验证自动多页切分与翻页边界的正文内容。\n\n");
        }
        view.setMarkdown(longDoc.toString());
        InkMetrics.renderDeviceScreen(host, "12:00", false);
        check(view.pageCount() >= 3 && view.layoutFits(), "Long markdown splits across multiple pages cleanly");
        view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 800, 300, 1, false));
        check(view.pageIndex() == 1, "Right-side tap turns forward one page");
        view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 120, 300, 1, false));
        check(view.pageIndex() == 0, "Left-side tap turns backward one page");
        // Action pills on user/assistant headers require press+release and stay inside layout bounds
        final AtomicBoolean rewriteClicked = new AtomicBoolean(false);
        List<InkMarkdownView.Block> pillBlocks = new ArrayList<InkMarkdownView.Block>();
        pillBlocks.add(InkMarkdownView.Block.user("u-act", "你", "短问题圆角自适应气泡")
                .withActions(Arrays.asList(new InkMarkdownView.Action("重写", new Runnable() {
                    @Override public void run() { rewriteClicked.set(true); }
                }))));
        view.setBlocks(pillBlocks);
        InkMetrics.renderDeviceScreen(host, "12:00", false);
        check(view.layoutFits(), "Adaptive rounded user bubble with action pills fits viewport");
        java.awt.Rectangle pillRect = view.findActionPillBounds("u-act", "重写");
        check(pillRect != null, "findActionPillBounds locates header pill");
        int px = pillRect.x + pillRect.width / 2;
        int py = pillRect.y + pillRect.height / 2;
        view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, px, py, 1, false));
        // Simulate real-device repaint between press and release rebuilding activeHits
        InkMetrics.renderDeviceScreen(host, "12:00", false);
        view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, px, py, 1, false));
        check(rewriteClicked.get(), "Press + repaint + release on header action pill invokes callback");
    }

    private static void testTopComposerKeyboardSafety() {
        final AtomicReference<String> submitted = new AtomicReference<String>();
        InkTopComposer composer = new InkTopComposer("", new java.util.function.Consumer<String>() {
            @Override public void accept(String text) { submitted.set(text); }
        }, null);
        check(InkTopComposer.COMPOSER_HEIGHT <= InkMetrics.SAFE_KEYBOARD_Y,
                "Composer height (" + InkTopComposer.COMPOSER_HEIGHT + ") stays within 520px keyboard-safe limit");

        InkScaffold scaffold = new InkScaffold("对话", "");
        scaffold.showOverlay(composer, InkTopComposer.COMPOSER_HEIGHT);
        BufferedImage img = InkMetrics.renderDeviceScreen(scaffold, "12:00", true);
        check(img != null && composer.getY() + composer.getHeight() <= InkMetrics.HEADER_H + InkTopComposer.COMPOSER_HEIGHT,
                "Composer renders cleanly with keyboard safety mask");

        // Empty submit is rejected
        composer.submit();
        check(submitted.get() == null, "Blank draft is not submitted");

        // Quick snippet populates draft and submit succeeds
        composer.setQuickSnippets(Arrays.asList("总结"), Arrays.asList("请总结核心要点"), null);
        composer.setDraft("你好 Kindle");
        composer.submit();
        check("你好 Kindle".equals(submitted.get()), "Non-empty draft submits cleanly");
    }
}
