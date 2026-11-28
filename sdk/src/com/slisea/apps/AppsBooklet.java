package com.slisea.apps;

import com.amazon.kindle.booklet.AbstractBooklet;
import com.amazon.kindle.booklet.BookletContext;

import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

/**
 * 应用页 booklet：列出设备上已安装的自制程序，点击即运行。
 *
 * 这个页面替换原生书库，后续自制程序都装到这里。
 *
 * 应用安装格式（设备路径）：
 *   /mnt/us/apps/<id>/app.conf
 *   app.conf 内容：
 *     NAME=显示名称
 *     DESC=一句话说明
 *     EXEC=sh /mnt/us/apps/<id>/run.sh
 *
 * 装一个应用 = 往 /mnt/us/apps/ 放一个目录，页面下次进入即列出。
 * 不读取旧的 launcher/apps.conf，占位程序不属于已安装应用。
 */
public class AppsBooklet extends AbstractBooklet {

    private static final String APPS_DIR = "/mnt/us/apps";
    private static final String LEGACY_CONF = "/mnt/us/launcher/apps.conf";
    private static final String LOG = "/mnt/us/diag/apps.log";

    /** 每页显示的应用数量 */
    private static final int PAGE_SIZE = 9;

    private JPanel rowsPanel;
    private JLabel statusLabel;
    private JLabel pageLabel;
    private JButton prevBtn;
    private JButton nextBtn;
    private BookletContext ctxRef;

    private List<AppEntry> apps = new ArrayList<AppEntry>();
    private int page = 0;

    @Override
    public void create(BookletContext ctx) {
        ctxRef = ctx;
        super.create(ctx);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);

        root.add(buildHeader(), BorderLayout.NORTH);

        rowsPanel = new JPanel();
        rowsPanel.setLayout(new BoxLayout(rowsPanel, BoxLayout.Y_AXIS));
        rowsPanel.setBackground(Color.WHITE);

        JPanel center = new JPanel(new BorderLayout());
        center.setBackground(Color.WHITE);
        center.add(rowsPanel, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);

        root.add(buildNav(), BorderLayout.SOUTH);

        Container c = ctx.bAq();
        c.setLayout(new BorderLayout());
        c.add(root, BorderLayout.CENTER);
        c.validate();
        c.repaint();

        reload();
    }

    @Override
    public void start(java.net.URI uri) {
        super.start(uri);
        reload();
    }

    @Override
    public String getName() {
        return "墨巢应用";
    }

    // ------------------------------------------------------------ 顶部

    private JPanel buildHeader() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(Color.WHITE);
        bar.setBorder(new MatteBorder(0, 0, 2, 0, Color.BLACK));

        JLabel title = new JLabel("墨巢应用");
        title.setFont(new Font("SansSerif", Font.BOLD, 14));
        title.setForeground(Color.BLACK);
        title.setBorder(BorderFactory.createEmptyBorder(12, 24, 8, 0));
        bar.add(title, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        right.setOpaque(false);

        prevBtn = mkSmallButton("上页");
        prevBtn.addActionListener(e -> {
            if (page > 0) {
                page--;
                render();
            }
        });

        pageLabel = new JLabel("");
        pageLabel.setFont(new Font("SansSerif", Font.PLAIN, 10));
        pageLabel.setForeground(Color.BLACK);

        nextBtn = mkSmallButton("下页");
        nextBtn.addActionListener(e -> {
            int maxPage = (apps.size() - 1) / PAGE_SIZE;
            if (page < maxPage) {
                page++;
                render();
            }
        });

        right.add(prevBtn);
        right.add(pageLabel);
        right.add(nextBtn);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JButton mkSmallButton(String text) {
        JButton b = new JButton(text);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setForeground(Color.BLACK);
        b.setBackground(Color.WHITE);
        b.setFocusPainted(false);
        b.setPreferredSize(new Dimension(88, 44));
        return b;
    }

    // ------------------------------------------------------------ 应用列表

    private void reload() {
        apps = loadApps();
        int maxPage = apps.isEmpty() ? 0 : (apps.size() - 1) / PAGE_SIZE;
        if (page > maxPage) {
            page = maxPage;
        }
        render();
        appendLog("reload: " + apps.size() + " apps");
    }

    private void render() {
        if (rowsPanel == null) {
            return;
        }
        rowsPanel.removeAll();

        int total = apps.size();
        if (total == 0) {
            JLabel empty = new JLabel("还没有安装应用。把程序放到 " + APPS_DIR + "/ 即可。");
            empty.setFont(new Font("SansSerif", Font.PLAIN, 11));
            empty.setForeground(Color.BLACK);
            empty.setBorder(BorderFactory.createEmptyBorder(40, 24, 0, 24));
            rowsPanel.add(empty);
        } else {
            int from = page * PAGE_SIZE;
            int to = Math.min(from + PAGE_SIZE, total);
            for (int i = from; i < to; i++) {
                rowsPanel.add(buildRow(apps.get(i)));
                rowsPanel.add(makeSeparator());
            }
        }

        int maxPage = total == 0 ? 0 : (total - 1) / PAGE_SIZE;
        // 只有一页时整个翻页控件隐藏，避免出现两个空按钮
        boolean multi = maxPage > 0;
        prevBtn.setVisible(multi);
        nextBtn.setVisible(multi);
        pageLabel.setVisible(multi);
        if (multi) {
            pageLabel.setText((page + 1) + " / " + (maxPage + 1));
        }
        statusLabel.setText(total == 0 ? "空" : "共 " + total + " 个应用");

        rowsPanel.revalidate();
        rowsPanel.repaint();
    }

    private JComponent makeSeparator() {
        JPanel line = new JPanel();
        line.setBackground(Color.BLACK);
        line.setPreferredSize(new Dimension(1072, 1));
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        return line;
    }

    private JComponent buildRow(final AppEntry app) {
        JPanel row = new JPanel(new BorderLayout());
        row.setBackground(Color.WHITE);
        // Compact two-line rows: retain enough height for Kindle's 300-DPI glyphs.
        row.setPreferredSize(new Dimension(1072, 116));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 116));
        row.setMinimumSize(new Dimension(0, 116));
        row.setBorder(BorderFactory.createEmptyBorder(6, 22, 6, 22));

        JLabel name = new JLabel(app.name);
        name.setFont(new Font("SansSerif", Font.BOLD, 11));
        name.setForeground(Color.BLACK);

        JLabel desc = new JLabel(app.desc);
        desc.setFont(new Font("SansSerif", Font.PLAIN, 8));
        desc.setForeground(Color.DARK_GRAY);

        name.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        name.setVerticalAlignment(SwingConstants.CENTER);
        desc.setVerticalAlignment(SwingConstants.CENTER);
        JPanel text = new JPanel(new GridLayout(2, 1, 0, 0));
        text.setOpaque(false);
        text.add(name);
        text.add(desc);

        JLabel arrow = new JLabel("›");
        arrow.setFont(new Font("SansSerif", Font.BOLD, 13));
        arrow.setPreferredSize(new Dimension(32, 50));
        arrow.setHorizontalAlignment(SwingConstants.RIGHT);
        arrow.setForeground(Color.BLACK);

        row.add(text, BorderLayout.CENTER);
        row.add(arrow, BorderLayout.EAST);

        row.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                runApp(app);
            }
        });
        return row;
    }

    private void runApp(final AppEntry app) {
        statusLabel.setText("运行中：" + app.name);
        appendLog("run: " + app.id + " -> " + app.exec);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String out = exec(app.exec);
                final String tail = lastLine(out);
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        statusLabel.setText("已完成：" + app.name
                                + (tail.isEmpty() ? "" : "  ·  " + tail));
                        // 程序可能直接画到了 framebuffer，重绘本页把界面恢复回来
                        Container c = ctxRef == null ? null : ctxRef.bAq();
                        if (c != null) {
                            c.validate();
                            c.repaint();
                        }
                    }
                });
            }
        }, "app-run").start();
    }

    // ------------------------------------------------------------ 应用发现

    private List<AppEntry> loadApps() {
        List<AppEntry> out = new ArrayList<AppEntry>();
        File dir = new File(APPS_DIR);
        File[] subs = dir.listFiles();
        if (subs != null) {
            for (File sub : subs) {
                if (!sub.isDirectory()) {
                    continue;
                }
                File conf = new File(sub, "app.conf");
                if (!conf.isFile()) {
                    continue;
                }
                AppEntry e = parseConf(sub.getName(), conf);
                if (e != null) {
                    out.add(e);
                }
            }
        }

        Collections.sort(out, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    private AppEntry parseConf(String id, File conf) {
        AppEntry e = new AppEntry();
        e.id = id;
        for (String line : readLines(conf.getAbsolutePath())) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            int eq = t.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String k = t.substring(0, eq).trim();
            String v = t.substring(eq + 1).trim();
            if ("NAME".equals(k)) {
                e.name = v;
            } else if ("DESC".equals(k)) {
                e.desc = v;
            } else if ("EXEC".equals(k)) {
                e.exec = v;
            }
        }
        if (e.name == null || e.name.isEmpty()) {
            e.name = id;
        }
        if (e.desc == null) {
            e.desc = "";
        }
        if (e.exec == null || e.exec.isEmpty()) {
            return null;
        }
        return e;
    }

    // ------------------------------------------------------------ 底部导航

    private JPanel buildNav() {
        JPanel bar = new JPanel(new GridLayout(1, 4, 1, 0));
        bar.setOpaque(false);
        bar.setBorder(new MatteBorder(2, 0, 0, 0, Color.BLACK));
        bar.setPreferredSize(new Dimension(1072, 62));

        JButton home = mkNavButton("主页");
        home.addActionListener(e -> switchTo("com.slisea.home"));

        JButton appsBtn = mkNavButton("应用");
        appsBtn.addActionListener(e -> reload());

        JButton settings = mkNavButton("设置");
        settings.addActionListener(e -> switchTo("com.lab126.booklet.settings"));

        statusLabel = new JLabel("", SwingConstants.CENTER);
        statusLabel.setFont(new Font("SansSerif", Font.PLAIN, 9));
        statusLabel.setForeground(Color.BLACK);

        bar.add(home);
        bar.add(appsBtn);
        bar.add(settings);
        bar.add(statusLabel);
        return bar;
    }

    private JButton mkNavButton(String text) {
        JButton b = new JButton(text);
        b.setFont(new Font("SansSerif", Font.BOLD, 13));
        b.setForeground(Color.BLACK);
        b.setBackground(Color.WHITE);
        b.setFocusPainted(false);
        b.setBorderPainted(false);
        return b;
    }

    /**
     * 通过框架 BookletServices 切换应用，保证历史栈正确（✕ 能回到上一页）。
     */
    private void switchTo(String appId) {
        BookletContext ctx = ctxRef;
        if (ctx != null) {
            try {
                Object svc = ctx.getService(com.amazon.kindle.booklet.BookletServices.class);
                if (svc instanceof com.amazon.kindle.booklet.BookletServices) {
                    ((com.amazon.kindle.booklet.BookletServices) svc).a(
                            this, appId, new com.amazon.kindle.booklet.BookletServices.SwitchStatus() {
                                @Override
                                public void mv(int status) { }
                            });
                    appendLog("switch: " + appId + " via framework");
                    return;
                }
            } catch (Throwable t) {
                appendLog("switch: " + appId + " failed "
                        + t.getClass().getSimpleName() + ":" + t.getMessage());
            }
        }
        exec("lipc-set-prop com.lab126.appmgrd start app://" + appId);
        appendLog("switch: " + appId + " via lipc");
    }

    // ------------------------------------------------------------ 工具

    private String lastLine(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        String[] parts = s.split("\n");
        String last = parts[parts.length - 1].trim();
        return last.length() > 40 ? last.substring(0, 40) + "…" : last;
    }

    private String exec(String command) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", command});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            r.close();
            return sb.toString().trim();
        } catch (IOException e) {
            return "";
        }
    }

    private java.util.List<String> readLines(String path) {
        List<String> out = new ArrayList<String>();
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                out.add(line);
            }
        } catch (IOException ignored) {
        } finally {
            if (r != null) {
                try {
                    r.close();
                } catch (IOException ignored) {
                }
            }
        }
        return out;
    }

    private void appendLog(String line) {
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(LOG, true), "UTF-8");
            w.write(line + "\n");
        } catch (IOException ignored) {
        } finally {
            if (w != null) {
                try {
                    w.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static class AppEntry {
        String id;
        String name;
        String desc;
        String exec;
    }
}
