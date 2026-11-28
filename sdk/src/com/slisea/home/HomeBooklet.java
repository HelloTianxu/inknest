package com.slisea.home;

import com.amazon.kindle.booklet.AbstractBooklet;
import com.amazon.kindle.booklet.BookletContext;

import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.*;
import java.net.URI;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;

/**
 * 主页 booklet：上半栏万年历，下半栏系统运行监控，底部导航。
 *
 * 作为首屏由 kppmainapp 作业直接启动。
 */
public class HomeBooklet extends AbstractBooklet {

    private static final String BATTERY = "/sys/class/power_supply/max77696-battery/capacity";
    private static final String LOADAVG = "/proc/loadavg";
    private static final String MEMINFO = "/proc/meminfo";
    private static final String UPTIME = "/proc/uptime";
    private static final String OPERSTATE = "/sys/class/net/wlan0/operstate";
    private static final String STAT = "/proc/stat";

    private JLabel monthLabel;
    private JLabel dateLabel;
    private JLabel lunarLabel;
    private JLabel ganzhiLabel;
    private JLabel[][] cells = new JLabel[6][7];
    private CalendarPanel calendarPanel;

    private JLabel loadValue;
    private JLabel cpuValue;
    private JLabel memValue;
    private JLabel batteryValue;
    private JLabel uptimeValue;
    private JLabel storageValue;
    private JLabel netValue;

    private long[] prevCpu;
    private JPanel rootPanel;
    private JPanel bodyPanel;
    private JPanel navPanel;
    private BookletContext ctxRef;
    private final com.amazon.kindle.booklet.ChromeHeaderRequest headerReq =
            new com.amazon.kindle.booklet.ChromeHeaderRequest("zh");

    @Override
    public void create(BookletContext ctx) {
        super.create(ctx);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);

        JPanel body = new JPanel(new GridLayout(2, 1, 0, 0));
        body.setBackground(Color.WHITE);
        calendarPanel = new CalendarPanel();
        body.add(calendarPanel);
        body.add(buildMonitor());
        bodyPanel = body;

        root.add(body, BorderLayout.CENTER);
        navPanel = buildNav();
        root.add(navPanel, BorderLayout.SOUTH);
        rootPanel = root;

        Container c = ctx.bAq();
        c.setLayout(new BorderLayout());
        c.add(root, BorderLayout.CENTER);
        c.validate();
        c.repaint();

        // 主页不需要 chrome 标题栏（空白一条 + 关闭按钮），直接隐藏
        ctxRef = ctx;

        // 容器可能从 y=0 开始（状态栏覆盖层），也可能已经在 chrome 之下。
        // 按实际位置决定是否补顶部留白，避免被状态栏遮挡或留出多余空白。
        c.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                applyTopInset(c);
            }

            @Override
            public void componentMoved(ComponentEvent e) {
                applyTopInset(c);
            }
        });
        applyTopInset(c);

        refreshCalendar();
        refreshMonitor();

        Timer timer = new Timer(60000, e -> {
            refreshCalendar();
            refreshMonitor();
        });
        timer.setInitialDelay(60000);
        timer.start();
    }

    @Override
    public void start(URI uri) {
        super.start(uri);
        refreshCalendar();
        refreshMonitor();
        // chrome 在 booklet 激活后才生效，延后一帧再配置
        final BookletContext ctx = ctxRef;
        SwingUtilities.invokeLater(() -> hideChrome(ctx));
        // chrome 可能被框架在激活后重置，做几次延迟重试
        for (int delay : new int[]{1500, 4000, 8000}) {
            Timer t = new Timer(delay, e -> hideChrome(ctx));
            t.setRepeats(false);
            t.start();
        }
    }

    @Override
    public String getName() {
        return "主页";
    }

    @Override
    public com.amazon.kindle.booklet.ChromeHeaderRequest getChromeHeaderRequest() {
        return headerReq;
    }

    private void hideChrome(BookletContext ctx) {
        StringBuilder sb = new StringBuilder("chrome:");
        sb.append(" active=").append(isActive());
        try {
            // 清空搜索栏按钮（右上角图标），并设置标题
            com.amazon.kindle.booklet.ChromeSearchBarRequest sbReq =
                    new com.amazon.kindle.booklet.ChromeSearchBarRequest("zh");
            sbReq.a("", new com.amazon.kindle.booklet.ChromeSearchBarButton[0]);
            headerReq.a(sbReq);
            headerReq.h("SLISEA的K-PAD", "", "", false);
            setChromeHeaderRequest(headerReq);
            syncHeaderRequest();
            sb.append(" primary=").append(headerReq.bAE());
            sb.append(" syncHeader=ok");
        } catch (Throwable t) {
            sb.append(" err=").append(t.getClass().getSimpleName()).append(":").append(t.getMessage());
        }
        appendLog(sb.toString());
    }

    private void appendLog(String line) {
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream("/mnt/us/diag/home.log", true), "UTF-8");
            w.write(line + "\n");
        } catch (IOException ignored) {
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignored) { }
            }
        }
    }

    private void applyTopInset(Container c) {
        int top = -1;
        try {
            top = c.getLocationOnScreen().y;
        } catch (IllegalComponentStateException ignored) {
        }
        int pad = (top <= 0) ? 100 : 0;
        if (rootPanel != null && rootPanel.getBorder() instanceof javax.swing.border.EmptyBorder
                && ((javax.swing.border.EmptyBorder) rootPanel.getBorder()).getBorderInsets().top != pad) {
            rootPanel.setBorder(BorderFactory.createEmptyBorder(pad, 0, 0, 0));
            rootPanel.revalidate();
        }
        logLayout(c, top, pad);
    }

    private void logLayout(Container c) {
        logLayout(c, -1, -1);
    }

    private void logLayout(Container c, int top, int pad) {
        StringBuilder sb = new StringBuilder();
        sb.append("container=").append(c.getWidth()).append("x").append(c.getHeight());
        sb.append(" screenY=").append(top).append(" pad=").append(pad);
        sb.append(" insets=").append(c.getInsets().top).append(",").append(c.getInsets().left)
          .append(",").append(c.getInsets().bottom).append(",").append(c.getInsets().right);
        sb.append(" root=").append(rootPanel.getBounds());
        sb.append(" body=").append(bodyPanel.getBounds());
        sb.append(" cal=").append(calendarPanel.getBounds());
        sb.append(" nav=").append(navPanel.getBounds());
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream("/mnt/us/diag/home.log", true), "UTF-8");
            w.write(sb.toString() + "\n");
        } catch (IOException ignored) {
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignored) { }
            }
        }
    }

    // ------------------------------------------------------------ 万年历面板

    private final class CalendarPanel extends JPanel {
        private JPanel grid;

        CalendarPanel() {
            setLayout(new BorderLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(4, 16, 4, 16));

            monthLabel = new JLabel(" ");
            monthLabel.setFont(new Font("SansSerif", Font.BOLD, 16));
            monthLabel.setForeground(Color.BLACK);

            dateLabel = new JLabel(" ");
            dateLabel.setFont(new Font("SansSerif", Font.BOLD, 11));
            dateLabel.setForeground(Color.BLACK);

            lunarLabel = new JLabel(" ", SwingConstants.RIGHT);
            lunarLabel.setFont(new Font("SansSerif", Font.PLAIN, 11));
            lunarLabel.setForeground(Color.BLACK);

            ganzhiLabel = new JLabel(" ", SwingConstants.RIGHT);
            ganzhiLabel.setFont(new Font("SansSerif", Font.PLAIN, 11));
            ganzhiLabel.setForeground(Color.BLACK);

            JPanel left = new JPanel(new GridLayout(2, 1, 0, 0));
            left.setOpaque(false);
            left.add(monthLabel);
            left.add(dateLabel);

            JPanel right = new JPanel(new GridLayout(2, 1, 0, 0));
            right.setOpaque(false);
            right.add(lunarLabel);
            right.add(ganzhiLabel);

            JPanel head = new JPanel(new BorderLayout());
            head.setOpaque(false);
            head.setPreferredSize(new Dimension(1040, 170));
            head.add(left, BorderLayout.CENTER);
            head.add(right, BorderLayout.EAST);
            right.setPreferredSize(new Dimension(500, 170));

            grid = new JPanel(new GridLayout(7, 7, 1, 1));
            grid.setOpaque(false);
            grid.setBorder(new MatteBorder(2, 0, 0, 0, Color.BLACK));
            grid.setPreferredSize(new Dimension(1040, 460));

            String[] week = {"日", "一", "二", "三", "四", "五", "六"};
            for (int i = 0; i < 7; i++) {
                JLabel w = new JLabel(week[i], SwingConstants.CENTER);
                w.setFont(new Font("SansSerif", Font.BOLD, 10));
                w.setForeground(Color.BLACK);
                grid.add(w);
            }
            for (int r = 0; r < 6; r++) {
                for (int col = 0; col < 7; col++) {
                    JLabel cell = new JLabel("", SwingConstants.CENTER);
                    cell.setFont(new Font("SansSerif", Font.PLAIN, 9));
                    cell.setForeground(Color.BLACK);
                    cell.setOpaque(false);
                    cells[r][col] = cell;
                    grid.add(cell);
                }
            }

            add(head, BorderLayout.NORTH);
            add(grid, BorderLayout.CENTER);
        }
    }

    private void refreshCalendar() {
        Calendar now = new GregorianCalendar();
        int year = now.get(Calendar.YEAR);
        int month = now.get(Calendar.MONTH) + 1;
        int day = now.get(Calendar.DAY_OF_MONTH);
        int weekday = now.get(Calendar.DAY_OF_WEEK) - 1;

        monthLabel.setText(year + " 年 " + month + " 月");
        dateLabel.setText(day + " 日  " + LunarCalendar.weekdayText(weekday));

        int[] lunar = LunarCalendar.solarToLunar(year, month, day);
        if (lunar != null) {
            lunarLabel.setText("农历 " + LunarCalendar.lunarText(lunar[0], lunar[1], lunar[2], lunar[3] == 1));
            ganzhiLabel.setText(LunarCalendar.ganzhiText(lunar[0]) + "年  " + LunarCalendar.zodiacText(lunar[0]) + "年");
        } else {
            lunarLabel.setText("农历 超出范围");
            ganzhiLabel.setText(" ");
        }

        Calendar first = new GregorianCalendar(year, month - 1, 1);
        int firstWeekday = first.get(Calendar.DAY_OF_WEEK) - 1;
        int daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH);

        for (int r = 0; r < 6; r++) {
            for (int col = 0; col < 7; col++) {
                JLabel cell = cells[r][col];
                int index = r * 7 + col;
                int dayNum = index - firstWeekday + 1;
                if (dayNum >= 1 && dayNum <= daysInMonth) {
                    cell.setText(String.valueOf(dayNum));
                    if (dayNum == day) {
                        cell.setOpaque(true);
                        cell.setBackground(Color.BLACK);
                        cell.setForeground(Color.WHITE);
                        cell.setFont(new Font("SansSerif", Font.BOLD, 9));
                    } else {
                        cell.setOpaque(false);
                        cell.setForeground(Color.BLACK);
                        cell.setFont(new Font("SansSerif", Font.PLAIN, 9));
                    }
                } else {
                    cell.setText("");
                    cell.setOpaque(false);
                }
            }
        }
    }

    // ------------------------------------------------------------ 监控面板

    private JPanel buildMonitor() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(4, 16, 4, 16));

        JLabel title = new JLabel("系统运行状态");
        title.setFont(new Font("SansSerif", Font.BOLD, 12));
        title.setForeground(Color.BLACK);
        title.setBorder(BorderFactory.createEmptyBorder(0, 0, 2, 0));

        JPanel rows = new JPanel();
        rows.setOpaque(false);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));

        loadValue = mkValue();
        cpuValue = mkValue();
        memValue = mkValue();
        batteryValue = mkValue();
        uptimeValue = mkValue();
        storageValue = mkValue();
        netValue = mkValue();

        rows.add(mkRow("系统负载", loadValue));
        rows.add(mkRow("CPU 占用", cpuValue));
        rows.add(mkRow("内存占用", memValue));
        rows.add(mkRow("电池电量", batteryValue));
        rows.add(mkRow("运行时长", uptimeValue));
        rows.add(mkRow("存储空间", storageValue));
        rows.add(mkRow("网络状态", netValue));

        panel.add(title, BorderLayout.NORTH);
        panel.add(rows, BorderLayout.CENTER);
        return panel;
    }

    private JLabel mkValue() {
        JLabel l = new JLabel("-");
        l.setFont(new Font("SansSerif", Font.BOLD, 12));
        l.setForeground(Color.BLACK);
        return l;
    }

    private JPanel mkRow(String name, JLabel value) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setBorder(new MatteBorder(1, 0, 0, 0, Color.BLACK));

        JLabel n = new JLabel(name);
        n.setFont(new Font("SansSerif", Font.PLAIN, 10));
        n.setForeground(Color.BLACK);
        n.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        n.setPreferredSize(new Dimension(210, 26));

        JPanel vp = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        vp.setOpaque(false);
        vp.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        vp.add(value);

        row.add(n, BorderLayout.WEST);
        row.add(vp, BorderLayout.CENTER);
        return row;
    }

    private void refreshMonitor() {
        String load = firstField(LOADAVG);
        loadValue.setText(load == null ? "-" : load);

        long[] cpu = readCpu();
        if (cpu != null) {
            if (prevCpu != null) {
                long dTotal = cpu[0] - prevCpu[0];
                long dIdle = cpu[1] - prevCpu[1];
                if (dTotal > 0) {
                    long used = dTotal - dIdle;
                    cpuValue.setText(Math.round(used * 100.0 / dTotal) + " %");
                } else {
                    cpuValue.setText("-");
                }
            } else {
                cpuValue.setText("采样中…");
            }
            prevCpu = cpu;
        } else {
            cpuValue.setText("-");
        }

        long[] mem = readMem();
        if (mem != null && mem[0] > 0) {
            long usedKb = mem[0] - mem[1];
            int pct = (int) Math.round(usedKb * 100.0 / mem[0]);
            memValue.setText(usedKb / 1024 + " MB / " + mem[0] / 1024 + " MB  (" + pct + "%)");
        } else {
            memValue.setText("-");
        }

        String cap = firstField(BATTERY);
        batteryValue.setText(cap == null ? "-" : cap + " %");

        String up = firstField(UPTIME);
        if (up != null) {
            try {
                uptimeValue.setText(formatDuration((long) Double.parseDouble(up)));
            } catch (NumberFormatException e) {
                uptimeValue.setText("-");
            }
        } else {
            uptimeValue.setText("-");
        }

        File us = new File("/mnt/us");
        long total = us.getTotalSpace();
        long free = us.getUsableSpace();
        if (total > 0) {
            storageValue.setText((total - free) / (1024 * 1024) + " MB / " + total / (1024 * 1024) + " MB");
        } else {
            storageValue.setText("-");
        }

        String link = firstField(OPERSTATE);
        String ip = exec("ip -4 addr show wlan0 | sed -n 's/.*inet \\([0-9.]*\\).*/\\1/p' | head -1");
        if ("up".equals(link)) {
            netValue.setText("已连接  " + (ip == null || ip.isEmpty() ? "无 IP" : ip));
        } else {
            netValue.setText("未连接");
        }
    }

    // ------------------------------------------------------------ 底部导航

    private JPanel buildNav() {
        JPanel bar = new JPanel(new GridLayout(1, 4, 1, 0));
        bar.setOpaque(false);
        bar.setBorder(new MatteBorder(2, 0, 0, 0, Color.BLACK));
        bar.setPreferredSize(new Dimension(1072, 62));

        JButton home = mkNavButton("主页");
        home.addActionListener(e -> {
            refreshCalendar();
            refreshMonitor();
        });

        JButton apps = mkNavButton("应用");
        apps.addActionListener(e -> switchTo("com.slisea.apps"));

        JButton settings = mkNavButton("设置");
        settings.addActionListener(e -> switchTo("com.lab126.booklet.settings"));

        JLabel build = new JLabel("启动 " + new SimpleDateFormat("HH:mm:ss").format(new Date()), SwingConstants.CENTER);
        build.setFont(new Font("SansSerif", Font.PLAIN, 9));
        build.setForeground(Color.BLACK);

        bar.add(home);
        bar.add(apps);
        bar.add(settings);
        bar.add(build);
        return bar;
    }

    /**
     * 通过框架的 BookletServices 切换应用。
     *
     * 关键区别：lipc-set-prop start 只是把目标应用拉到前台，不写历史栈；
     * 而框架的 a(Booklet, String, SwitchStatus) 会把当前 booklet 记入历史，
     * 于是目标应用点 ✕ 时 appmgrd 的历史回退（close）才能正确落回主页。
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
                appendLog("switch: " + appId + " framework failed "
                        + t.getClass().getSimpleName() + ":" + t.getMessage());
            }
        }
        // 兜底：框架服务不可用时退回 lipc
        exec("lipc-set-prop com.lab126.appmgrd start app://" + appId);
        appendLog("switch: " + appId + " via lipc");
    }

    private JButton mkNavButton(String text) {
        JButton b = new JButton(text);
        b.setFont(new Font("SansSerif", Font.BOLD, 11));
        b.setBackground(Color.WHITE);
        b.setForeground(Color.BLACK);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        return b;
    }

    // ------------------------------------------------------------ 数据读取

    private long[] readCpu() {
        for (String line : readLines(STAT)) {
            if (line.startsWith("cpu ")) {
                String[] f = line.trim().split("\\s+");
                if (f.length < 5) {
                    return null;
                }
                try {
                    long total = 0;
                    for (int i = 1; i < f.length && i <= 7; i++) {
                        total += Long.parseLong(f[i]);
                    }
                    long idle = Long.parseLong(f[4]) + (f.length > 5 ? Long.parseLong(f[5]) : 0);
                    return new long[]{total, idle};
                } catch (NumberFormatException e) {
                    return null;
                }
            }
        }
        return null;
    }

    private long[] readMem() {
        long total = 0;
        long avail = 0;
        for (String line : readLines(MEMINFO)) {
            if (line.startsWith("MemTotal:")) {
                total = parseKb(line);
            } else if (line.startsWith("MemAvailable:")) {
                avail = parseKb(line);
            } else if (line.startsWith("MemFree:") && avail == 0) {
                avail = parseKb(line);
            }
        }
        if (total == 0) {
            return null;
        }
        return new long[]{total, avail};
    }

    private long parseKb(String line) {
        String[] f = line.trim().split("\\s+");
        if (f.length < 2) {
            return 0;
        }
        try {
            return Long.parseLong(f[1]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String firstField(String path) {
        for (String line : readLines(path)) {
            String t = line.trim();
            if (!t.isEmpty()) {
                return t.split("\\s+")[0];
            }
        }
        return null;
    }

    private String formatDuration(long seconds) {
        long d = seconds / 86400;
        long h = (seconds % 86400) / 3600;
        long m = (seconds % 3600) / 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) {
            sb.append(d).append(" 天 ");
        }
        if (d > 0 || h > 0) {
            sb.append(h).append(" 小时 ");
        }
        return sb.append(m).append(" 分").toString();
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

    private void writeFile(String path, String content) {
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(path), "UTF-8");
            w.write(content);
        } catch (IOException ignored) {
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignored) { }
            }
        }
    }

    private java.util.List<String> readLines(String path) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(path));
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
}
