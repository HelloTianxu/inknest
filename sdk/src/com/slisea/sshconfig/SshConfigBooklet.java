package com.slisea.sshconfig;

import com.amazon.kindle.booklet.AbstractBooklet;
import com.amazon.kindle.booklet.BookletContext;

import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.io.*;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * SSH 配置 booklet。
 *
 * 这是一个标准的 Kindle booklet：继承 AbstractBooklet，用 Swing 构建界面，
 * 由 appmgrd 按 jar 的 Main-Class 加载。
 */
public class SshConfigBooklet extends AbstractBooklet {

    private static final String CONF = "/mnt/us/launcher/config.conf";
    private static final String BLOG = "/var/local/kindle-diy/boot.log";

    private JLabel statusValue;
    private JLabel ipValue;
    private JLabel portValue;
    private JButton toggleButton;
    private JTextArea logArea;
    private JPanel root;
    private BookletContext ctxRef;

    @Override
    public void create(BookletContext ctx) {
        ctxRef = ctx;
        super.create(ctx);

        root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.setBorder(BorderFactory.createEmptyBorder(12, 20, 12, 20));

        JLabel title = new JLabel("SSH 配置");
        title.setFont(new Font("SansSerif", Font.BOLD, 18));
        title.setForeground(Color.BLACK);
        title.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));

        statusValue = mkValue();
        ipValue = mkValue();
        portValue = mkValue();

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.add(mkRow("状态", statusValue));
        info.add(mkRow("IP 地址", ipValue));
        info.add(mkRow("端口", portValue));

        toggleButton = new JButton("开启 SSH");
        toggleButton.setFont(new Font("SansSerif", Font.BOLD, 12));
        toggleButton.setBackground(Color.WHITE);
        toggleButton.setForeground(Color.BLACK);
        toggleButton.setFocusPainted(false);
        toggleButton.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(2, 2, 2, 2, Color.BLACK),
                BorderFactory.createEmptyBorder(8, 20, 8, 20)));
        toggleButton.addActionListener(e -> onToggle());

        JButton refresh = new JButton("刷新状态");
        refresh.setFont(new Font("SansSerif", Font.BOLD, 12));
        refresh.setBackground(Color.WHITE);
        refresh.setForeground(Color.BLACK);
        refresh.setFocusPainted(false);
        refresh.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(2, 2, 2, 2, Color.BLACK),
                BorderFactory.createEmptyBorder(8, 20, 8, 20)));
        refresh.addActionListener(e -> refresh());

        // 这个页面不依赖 chrome 的关闭按钮：自己提供返回入口，
        // 走框架 BookletServices 跳转，保证历史栈正确
        JButton back = new JButton("返回设置");
        back.setFont(new Font("SansSerif", Font.BOLD, 12));
        back.setBackground(Color.WHITE);
        back.setForeground(Color.BLACK);
        back.setFocusPainted(false);
        back.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(2, 2, 2, 2, Color.BLACK),
                BorderFactory.createEmptyBorder(8, 20, 8, 20)));
        back.addActionListener(e -> switchTo("com.lab126.booklet.settings"));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 8));
        buttons.setOpaque(false);
        buttons.add(back);
        buttons.add(Box.createHorizontalStrut(16));
        buttons.add(toggleButton);
        buttons.add(Box.createHorizontalStrut(16));
        buttons.add(refresh);

        logArea = new JTextArea();
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 8));
        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setBackground(Color.WHITE);
        logArea.setForeground(Color.BLACK);

        JLabel logTitle = new JLabel("运行日志");
        logTitle.setFont(new Font("SansSerif", Font.BOLD, 12));
        logTitle.setForeground(Color.BLACK);
        logTitle.setBorder(BorderFactory.createEmptyBorder(14, 0, 6, 0));

        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.setOpaque(false);
        logPanel.add(logTitle, BorderLayout.NORTH);
        logPanel.add(new JScrollPane(logArea), BorderLayout.CENTER);

        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(title, BorderLayout.NORTH);
        head.add(info, BorderLayout.CENTER);
        head.add(buttons, BorderLayout.SOUTH);

        root.add(head, BorderLayout.NORTH);
        root.add(logPanel, BorderLayout.CENTER);

        Container c = ctx.bAq();
        c.setLayout(new BorderLayout());
        c.add(root, BorderLayout.CENTER);
        c.validate();
        c.repaint();

        refresh();
    }

    @Override
    public void start(URI uri) {
        super.start(uri);
        refresh();
    }

    @Override
    public String getName() {
        return "SSH 配置";
    }

    /**
     * 通过框架 BookletServices 切换应用，保证历史栈正确。
     * 不依赖 chrome 的 ✕（这个页面本来就没有标题栏）。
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
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            Runtime.getRuntime().exec(new String[]{"sh", "-c",
                    "lipc-set-prop com.lab126.appmgrd start app://" + appId});
        } catch (java.io.IOException ignored) {
        }
    }

    // ---------------------------------------------------------------- UI 工具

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

        JLabel n = new JLabel(name + "：");
        n.setFont(new Font("SansSerif", Font.PLAIN, 12));
        n.setForeground(Color.BLACK);
        n.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));

        JPanel vp = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        vp.setOpaque(false);
        vp.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        vp.add(value);

        row.add(n, BorderLayout.WEST);
        row.add(vp, BorderLayout.CENTER);
        return row;
    }

    // ---------------------------------------------------------------- 业务

    private void refresh() {
        String en = cfgGet("SSH_ENABLED");
        if (en == null || en.length() == 0) {
            en = "0";
        }
        String port = cfgGet("SSH_PORT");
        if (port == null || port.length() == 0) {
            port = "2222";
        }
        boolean listening = isListening(port);

        String s;
        if ("1".equals(en)) {
            s = listening ? "运行中" : "已开启，等待启动";
        } else {
            s = "已关闭";
        }
        statusValue.setText(s);
        ipValue.setText(wlanIp());
        portValue.setText(port);
        toggleButton.setText("1".equals(en) ? "关闭 SSH" : "开启 SSH");

        logArea.setText(tail(BLOG, 20));
        logArea.setCaretPosition(0);
    }

    private void onToggle() {
        String en = cfgGet("SSH_ENABLED");
        final String next = "1".equals(en) ? "0" : "1";
        cfgSet("SSH_ENABLED", next);
        toggleButton.setText("1".equals(next) ? "关闭 SSH" : "开启 SSH");
        statusValue.setText("1".equals(next) ? "已开启，正在拉起服务…" : "正在关闭…");
        new Thread(() -> {
            try {
                if ("1".equals(next)) {
                    Runtime.getRuntime().exec(new String[]{
                        "sh", "-c", "initctl start kindle-diy >/dev/null 2>&1 || true"
                    }).waitFor();
                }
                for (int i = 0; i < 6; i++) {
                    Thread.sleep(2000);
                    String port = cfgGet("SSH_PORT");
                    if (port == null || port.isEmpty()) port = "2222";
                    boolean up = isListening(port);
                    if (("1".equals(next) && up) || ("0".equals(next) && !up)) {
                        break;
                    }
                }
            } catch (Exception ignored) {
            }
            SwingUtilities.invokeLater(this::refresh);
        }).start();
    }

    // ---------------------------------------------------------------- 文件/网络

    private String cfgGet(String key) {
        for (String line : readLines(CONF)) {
            if (line.startsWith(key + "=")) {
                return line.substring(key.length() + 1).trim();
            }
        }
        return null;
    }

    private void cfgSet(String key, String value) {
        List<String> lines = readLines(CONF);
        boolean found = false;
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (line.startsWith(key + "=")) {
                sb.append(key).append('=').append(value).append('\n');
                found = true;
            } else {
                sb.append(line).append('\n');
            }
        }
        if (!found) {
            sb.append(key).append('=').append(value).append('\n');
        }
        writeFile(CONF, sb.toString());
    }

    private boolean isListening(String port) {
        String hex;
        try {
            hex = String.format("%04X", Integer.parseInt(port));
        } catch (NumberFormatException e) {
            return false;
        }
        for (String line : readLines("/proc/net/tcp")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 4) {
                continue;
            }
            if (f[1].endsWith(":" + hex) && "0A".equals(f[3])) {
                return true;
            }
        }
        return false;
    }

    private String wlanIp() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", "ip -4 addr show wlan0 | sed -n 's/.*inet \\([0-9.]*\\).*/\\1/p' | head -1"});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String s = r.readLine();
            r.close();
            if (s != null && s.trim().length() > 0) {
                return s.trim();
            }
        } catch (IOException ignored) {
        }
        return "-";
    }

    private List<String> readLines(String path) {
        List<String> out = new ArrayList<String>();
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

    private String tail(String path, int n) {
        List<String> lines = readLines(path);
        int from = Math.max(0, lines.size() - n);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < lines.size(); i++) {
            sb.append(lines.get(i)).append('\n');
        }
        return sb.toString();
    }

    private void writeFile(String path, String content) {
        File target = new File(path);
        File tmp = new File(path + ".tmp");
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8");
            w.write(content);
            w.flush();
            w.close();
            w = null;
            if (!tmp.renameTo(target)) {
                Writer direct = new OutputStreamWriter(new FileOutputStream(target), "UTF-8");
                try {
                    direct.write(content);
                } finally {
                    direct.close();
                }
                tmp.delete();
            }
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
}
