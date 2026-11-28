package com.slisea.settings;

import com.amazon.kindle.booklet.BookletContext;
import com.amazon.kindle.booklet.ChromeHeaderBar;
import com.amazon.kindle.settings.SettingsBooklet;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;

/**
 * 接管设置界面的 chrome 标题栏按钮。
 *
 * 原生行为：点右上角 ✕ 时，chrome 把 close 发给 appmgrd，appmgrd 关闭当前 booklet
 * 并回落到历史里的上一个应用——因为自建主页是通过 lipc 直接拉起的、不在历史里，
 * 回落目标是原生 KPPMainApp。
 *
 * 这里通过 ChromeHeaderBar.a(BookletContext, ActionListener) 替换掉标题栏按钮的
 * 监听器（框架自带的公开扩展点），让 ✕ 直接回到自建主页，而不是依赖历史栈。
 */
public class DiySettingsBooklet extends SettingsBooklet {

    private static final String LOG = "/mnt/us/diag/settings.log";
    private static final String HOME_APP = "app://com.slisea.home";

    @Override
    public void create(BookletContext ctx) {
        super.create(ctx);
        installCloseHandler(ctx);
    }

    private void installCloseHandler(BookletContext ctx) {
        StringBuilder sb = new StringBuilder("chrome-listener:");
        try {
            ChromeHeaderBar bar = (ChromeHeaderBar) ctx.getService(ChromeHeaderBar.class);
            if (bar == null) {
                appendLog(sb.append(" bar=null").toString());
                return;
            }
            bar.a(ctx, new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    String cmd = e.getActionCommand();
                    appendLog("chrome-button: cmd=" + cmd);
                    // 关闭类按钮才回主页；其它按钮交回框架默认行为
                    if (cmd != null && (cmd.contains("close") || cmd.contains("Close"))) {
                        startHome();
                    }
                }
            });
            sb.append(" registered");
        } catch (Throwable t) {
            sb.append(" err=").append(t.getClass().getSimpleName()).append(":").append(t.getMessage());
        }
        appendLog(sb.toString());
    }

    private void startHome() {
        try {
            Runtime.getRuntime().exec(new String[]{
                    "lipc-set-prop", "com.lab126.appmgrd", "start", HOME_APP
            });
        } catch (IOException ignored) {
        }
    }

    private void appendLog(String line) {
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(LOG, true), "UTF-8");
            w.write(line + "\n");
        } catch (IOException ignored) {
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignored) { }
            }
        }
    }
}
