package com.slisea.reader;

import com.amazon.kindle.booklet.*;
import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.util.List;

/** Local bookshelf; delegates rendering, page turns and reading state to Kindle. */
public final class ReaderBooklet extends AbstractBooklet {
    private BookStore store;
    private ReaderReturnAction returnAction;
    private volatile BookReceiver receiver;
    private final Object receiverLock = new Object();
    private boolean receiverAllowed, working;
    private BookletContext context;
    private JPanel rows;
    private JLabel status, address, code, hint, pageLabel;
    private JButton receive, previous, next;
    private int page;
    private BookStore.Book selected;
    private JPanel root, center, managementControls;
    private Component currentContent;
    private static final int PAGE_SIZE = 4;
    @Override public String getName() { return "我的书架"; }
    @Override public void create(BookletContext ctx) {
        super.create(ctx); context = ctx;
        root = panel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(8, 20, 8, 20));
        JPanel header = panel(new BorderLayout());
        JPanel heading = panel(new GridLayout(2, 1));
        heading.add(label("我的书架", 18)); heading.add(label("浏览器推送 · Kindle 原生阅读", 10));
        header.add(heading, BorderLayout.NORTH);
        JPanel controls = panel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        receive = button("开启小说接收"); receive.addActionListener(e -> toggle()); controls.add(receive);
        JButton refresh = button("刷新书架"); refresh.addActionListener(e -> refresh()); controls.add(refresh);
        header.add(controls, BorderLayout.SOUTH); root.add(header, BorderLayout.NORTH);
        center = panel(new BorderLayout(0, 8));
        JPanel pairing = panel(new GridLayout(3, 1, 0, 4));
        pairing.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(1, 1, 1, 1, Color.BLACK), BorderFactory.createEmptyBorder(8, 12, 8, 12)));
        address = label("访问地址：接收未开启", 10); code = label("配对码：—", 12);
        hint = label("支持 TXT / MOBI / AZW3 / PDF；EPUB 请先转换。", 9);
        pairing.add(address); pairing.add(code); pairing.add(hint); center.add(pairing, BorderLayout.NORTH);
        rows = panel(new GridLayout(PAGE_SIZE, 1, 0, 3)); center.add(rows, BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER); currentContent = center;
        JPanel footer = panel(new BorderLayout());
        status = label("", 9); footer.add(status, BorderLayout.NORTH);
        JPanel navigation = panel(new FlowLayout(FlowLayout.LEFT, 8, 3));
        JButton back = button("返回应用"); back.addActionListener(e -> { stopReceiver(); switchTo(URI.create("app://com.slisea.apps")); }); navigation.add(back);
        previous = button("上页"); previous.addActionListener(e -> { if (page > 0) { page--; refresh(); } }); navigation.add(previous);
        pageLabel = label("", 9); navigation.add(pageLabel);
        next = button("下页"); next.addActionListener(e -> { page++; refresh(); }); navigation.add(next);
        footer.add(navigation, BorderLayout.SOUTH); root.add(footer, BorderLayout.SOUTH);
        Container c = ctx.bAq(); c.setLayout(new BorderLayout()); c.add(root, BorderLayout.CENTER); c.validate(); c.repaint();
        try { store = new BookStore(); returnAction = new ReaderReturnAction(); refresh(); } catch (Exception e) { status.setText("初始化失败：" + e.getMessage()); receive.setEnabled(false); }
    }
    @Override public void start(URI uri) { super.start(uri); if (returnAction != null) returnAction.disarm(); if (store != null) refresh(); }
    @Override public void stop() { stopReceiver(); super.stop(); }
    @Override public void destroy() { stopReceiver(); if (returnAction != null) returnAction.close(); super.destroy(); }
    private static JPanel panel(LayoutManager layout) { JPanel p = new JPanel(layout); p.setBackground(Color.WHITE); return p; }
    private static JLabel label(String text, int size) {
        JLabel l = new JLabel(); l.putClientProperty("html.disable", Boolean.TRUE); l.setText(text); l.setFont(new Font("SansSerif", Font.BOLD, size)); l.setForeground(Color.BLACK);
        l.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0)); return l;
    }
    private static JButton button(String text) {
        JButton b = new JButton(text); b.setFont(new Font("SansSerif", Font.BOLD, 10)); b.setForeground(Color.BLACK); b.setBackground(Color.WHITE); b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(1, 1, 1, 1, Color.BLACK), BorderFactory.createEmptyBorder(6, 10, 6, 10))); return b;
    }
    private void refresh() {
        if (store == null) return;
        try {
            if (selected != null) { showList(); }
            List<BookStore.Book> books = store.list(); int max = Math.max(0, (books.size() - 1) / PAGE_SIZE); page = Math.min(page, max);
            rows.removeAll();
            if (books.isEmpty()) rows.add(label("暂无小说。开启接收，用手机或电脑浏览器推送。", 10));
            for (int i = page * PAGE_SIZE; i < Math.min(books.size(), (page + 1) * PAGE_SIZE); i++) {
                final BookStore.Book book = books.get(i);
                JPanel row = panel(new BorderLayout(8, 0)); row.setBorder(new MatteBorder(0, 0, 1, 0, Color.BLACK));
                JPanel text = panel(new BorderLayout(0, 8)); text.add(label(book.title, 12), BorderLayout.CENTER);
                String ext = book.file.getName().substring(book.file.getName().lastIndexOf('.') + 1).toUpperCase(java.util.Locale.US);
                JPanel meta = panel(new BorderLayout(12, 0));
                meta.add(label(ext + " · " + ((book.file.length() + 1023) / 1024) + " KB", 9), BorderLayout.WEST);
                JButton manage = button("管理"); manage.setFont(new Font("SansSerif", Font.PLAIN, 9));
                manage.addActionListener(e -> showDetails(book));
                JPanel secondary = panel(new FlowLayout(FlowLayout.RIGHT, 0, 0)); secondary.add(manage);
                meta.add(secondary, BorderLayout.EAST); text.add(meta, BorderLayout.SOUTH); row.add(text, BorderLayout.CENTER);
                JButton open = button("阅读"); open.setFont(new Font("SansSerif", Font.BOLD, 15));
                open.setPreferredSize(new Dimension(190, 140)); open.setBorder(BorderFactory.createCompoundBorder(
                        new MatteBorder(3, 3, 3, 3, Color.BLACK), BorderFactory.createEmptyBorder(14, 18, 14, 18)));
                open.addActionListener(e -> openBook(book));
                JPanel primary = panel(new BorderLayout()); primary.setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 0));
                primary.add(open, BorderLayout.CENTER); row.add(primary, BorderLayout.EAST); rows.add(row);
            }
            previous.setVisible(max > 0); next.setVisible(max > 0); pageLabel.setVisible(max > 0); pageLabel.setText((page + 1) + " / " + (max + 1));
            previous.setEnabled(page > 0); next.setEnabled(page < max);
            if (receiver != null && !receiver.running()) stopReceiver();
            status.setText("共 " + books.size() + " 本 · 阅读进度由原生阅读器保存"); rows.revalidate(); rows.repaint();
        } catch (Exception e) { status.setText("刷新失败：" + e.getMessage()); }
    }
    private void setContent(JComponent content) {
        if (currentContent != null) root.remove(currentContent);
        currentContent = content;
        root.add(content, BorderLayout.CENTER); root.revalidate(); root.repaint();
    }
    private void showList() {
        selected = null; setContent(center);
    }
    private JPanel managementPanel(String heading) {
        JPanel view = panel(new BorderLayout(0, 12));
        view.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        JPanel top = panel(new BorderLayout()); top.add(label(heading, 14), BorderLayout.NORTH);
        JPanel controls = panel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        JButton back = button("返回列表"); back.addActionListener(e -> { if (!working) { hideKeyboard(); showList(); refresh(); } }); controls.add(back);
        managementControls = controls; top.add(controls, BorderLayout.SOUTH);
        view.add(top, BorderLayout.NORTH);
        setContent(view);
        return view;
    }
    private void showDetails(BookStore.Book book) {
        if (working) return;
        stopReceiver();
        showList();
        try {
            BookStore.Details d = store.details(book); selected = book;
            JPanel view = managementPanel("图书详情");
            JTextArea info = new JTextArea("书名：" + d.title + "\n\n格式：" + d.format
                    + "\n大小：" + d.bytes + " 字节（" + ((d.bytes + 1023) / 1024) + " KB）"
                    + "\n修改时间：" + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new java.util.Date(d.modifiedAt))
                    + "\n原生阅读附属数据：" + (d.hasReadingData ? "存在（不解析阅读进度）" : "未发现")
                    + "\n\n文件位置：\n" + d.path);
            info.setEditable(false); info.setLineWrap(true); info.setWrapStyleWord(true);
            info.setFont(new Font("SansSerif", Font.PLAIN, 10)); info.setForeground(Color.BLACK); info.setBackground(Color.WHITE);
            view.add(new JScrollPane(info), BorderLayout.CENTER);
            JPanel controls = managementControls;
            JButton rename = button("重命名"); rename.addActionListener(e -> showRename(book)); controls.add(rename);
            JButton delete = button("删除图书"); delete.addActionListener(e -> showDelete(book)); controls.add(delete);
            view.revalidate(); view.repaint(); status.setText("管理时已关闭接收；重命名仅改书架显示名");
        } catch (Exception e) { status.setText("详情失败：" + e.getMessage()); }
    }
    private void hideKeyboard() {
        try { com.amazon.kindle.util.lipc.LipcService.getInstance().getDefaultSource()
                .getTarget("com.lab126.keyboard").setProperty("close", ""); }
        catch (Exception ignored) { }
    }
    private void showRename(final BookStore.Book book) {
        JPanel view = managementPanel("重命名图书");
        JPanel form = panel(new BorderLayout(0, 12));
        form.add(label("仅改显示名，正文路径与原生阅读数据不动。", 9), BorderLayout.NORTH);
        final JTextField input = new JTextField(book.title); input.setFont(new Font("SansSerif", Font.PLAIN, 12));
        input.setForeground(Color.BLACK); input.setPreferredSize(new Dimension(800, 76));
        JPanel field = panel(new BorderLayout(0, 12)); field.add(input, BorderLayout.NORTH);
        JPanel below = panel(new BorderLayout());
        final JLabel feedback = label("输入名称后点保存，或按键盘回车。", 9);
        JPanel controls = panel(new FlowLayout(FlowLayout.LEFT, 12, 8));
        JButton save = button("保存名称"), cancel = button("取消");
        java.awt.event.ActionListener saveName = e -> {
            try {
                selected = store.rename(book, input.getText()); hideKeyboard(); showDetails(selected);
                status.setText("名称已保存，阅读文件路径未改变");
            } catch (Exception error) { feedback.setText("保存失败：" + error.getMessage()); }
        };
        save.addActionListener(saveName); input.addActionListener(saveName);
        cancel.addActionListener(e -> { hideKeyboard(); showDetails(book); });
        controls.add(save); controls.add(cancel); below.add(controls, BorderLayout.NORTH); below.add(feedback, BorderLayout.CENTER);
        field.add(below, BorderLayout.CENTER); form.add(field, BorderLayout.CENTER); view.add(form, BorderLayout.CENTER);
        view.revalidate(); view.repaint(); input.requestFocusInWindow();
    }
    private void showDelete(final BookStore.Book book) {
        JPanel view = managementPanel("确认删除图书");
        JPanel body = panel(new BorderLayout(0, 12));
        JTextArea warning = new JTextArea("确定删除《" + book.title + "》？\n\n删除不可直接撤销。默认同时删除对应 .sdr 阅读记录及墨巢显示名。\n取消勾选则保留书签、批注等附属数据。\n\n不清除系统索引、历史备份或云端副本，不是闪存安全擦除。");
        warning.setEditable(false); warning.setLineWrap(true); warning.setWrapStyleWord(true);
        warning.setFont(new Font("SansSerif", Font.PLAIN, 10)); warning.setForeground(Color.BLACK); warning.setBackground(Color.WHITE);
        final JCheckBox readingData = new JCheckBox("同时删除阅读记录", true);
        readingData.setFont(new Font("SansSerif", Font.BOLD, 11)); readingData.setForeground(Color.BLACK); readingData.setBackground(Color.WHITE);
        body.add(readingData, BorderLayout.NORTH); body.add(new JScrollPane(warning), BorderLayout.CENTER); view.add(body, BorderLayout.CENTER);
        final JLabel result = label("请确认删除范围。", 9); body.add(result, BorderLayout.SOUTH);
        JPanel controls = managementControls;
        final JButton remove = button("删除正文及阅读记录");
        readingData.addActionListener(e -> remove.setText(readingData.isSelected() ? "删除正文及阅读记录" : "仅删除正文"));
        remove.addActionListener(e -> {
            if (working) return;
            working = true; remove.setEnabled(false); readingData.setEnabled(false);
            final boolean includeReadingData = readingData.isSelected();
            result.setText("正在删除…");
            Thread worker = new Thread(() -> {
                String failure = null;
                try { store.delete(book, includeReadingData); } catch (Exception error) { failure = error.getMessage(); }
                final String message = failure;
                SwingUtilities.invokeLater(() -> {
                    working = false;
                    if (message == null) { showList(); refresh(); status.setText(includeReadingData
                            ? "正文、对应阅读记录及显示名已删除" : "正文及显示名已删除；阅读记录保留"); }
                    else { result.setText("未完成：" + message); remove.setEnabled(true); readingData.setEnabled(true); }
                });
            }, "inknest-delete-book"); worker.setDaemon(true); worker.start();
        }); controls.add(remove); view.revalidate(); view.repaint();
    }
    private void openBook(BookStore.Book book) {
        if (!book.file.isFile()) { status.setText("文件已不存在，请刷新书架。"); return; }
        stopReceiver(); if (returnAction != null) returnAction.arm(); switchTo(NativeBookUri.of(book.file));
    }
    private void switchTo(URI uri) {
        try {
            BookletServices svc = (BookletServices) context.getService(BookletServices.class);
            svc.a(this, uri, new BookletServices.SwitchStatus() { public void mv(int s) { } });
        } catch (Exception e) { status.setText("打开失败：" + e.getMessage()); }
    }
    private void toggle() {
        if (selected != null) { status.setText("请先返回列表，再开启接收"); return; }
        if (receiver != null) { stopReceiver(); return; }
        if (working || store == null) return;
        working = true; receiverAllowed = true; status.setText("开启中…");
        Thread t = new Thread(() -> {
            String error = null;
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                InputStream in = ReaderBooklet.class.getResourceAsStream("/reader/index.html");
                if (in == null) throw new IOException("缺少浏览器页面");
                try { byte[] buf = new byte[4096]; int n; while ((n = in.read(buf)) != -1) b.write(buf, 0, n); } finally { in.close(); }
                final BookReceiver r = new BookReceiver(store, b.toByteArray());
                synchronized (receiverLock) { if (receiverAllowed) { r.start(8082); receiver = r; } }
                SwingUtilities.invokeLater(() -> { if (receiver == r) { receive.setText("关闭小说接收"); address.setText("访问地址：http://" + ip() + ":8082"); code.setText("配对码：" + r.code()); hint.setText("同一 WiFi · 15 分钟有效 · 退出书架停止接收"); } });
            } catch (Exception e) { error = e.getMessage(); }
            final String result = error;
            SwingUtilities.invokeLater(() -> { working = false; refresh(); if (result != null) status.setText("开启失败：" + result); });
        }, "reader-receiver-start"); t.setDaemon(true); t.start();
    }
    private void stopReceiver() {
        synchronized (receiverLock) { receiverAllowed = false; BookReceiver r = receiver; receiver = null; if (r != null) r.close(); }
        if (receive != null) receive.setText("开启小说接收");
        if (address != null) address.setText("访问地址：接收未开启"); if (code != null) code.setText("配对码：—");
        if (hint != null) hint.setText("支持 TXT / MOBI / AZW3 / PDF；EPUB 请先转换。");
    }
    private static String ip() {
        try { java.util.Enumeration<NetworkInterface> ns = NetworkInterface.getNetworkInterfaces(); while (ns.hasMoreElements()) { NetworkInterface n = ns.nextElement(); if (!"wlan0".equals(n.getName())) continue; java.util.Enumeration<InetAddress> as = n.getInetAddresses(); while (as.hasMoreElements()) { InetAddress a = as.nextElement(); if (a instanceof Inet4Address) return a.getHostAddress(); } } } catch (Exception ignored) { }
        return "未连接WiFi";
    }
}
