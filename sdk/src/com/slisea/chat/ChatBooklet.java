package com.slisea.chat;

import com.amazon.kindle.booklet.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.net.URI;

/** Native Kindle booklet; no Android runtime or background network service. */
public final class ChatBooklet extends AbstractBooklet {
    private BookletContext context;
    private ChatPanel panel;
    private JPanel root;
    private Container container;
    private ComponentAdapter resize;
    @Override public String getName() { return "墨巢 AI 聊天"; }
    @Override public void create(BookletContext ctx) {
        super.create(ctx); context=ctx;
        panel=new ChatPanel(new File("/var/local/slisea-chat"), () -> leave(), () -> hideKeyboard());
        root=new JPanel(new BorderLayout()); root.setBackground(Color.WHITE); root.add(panel,BorderLayout.CENTER);
        container=ctx.bAq(); container.setLayout(new BorderLayout()); container.add(root,BorderLayout.CENTER);
        resize=new ComponentAdapter() {
            public void componentResized(ComponentEvent e) { inset(); }
            public void componentMoved(ComponentEvent e) { inset(); }
        };
        container.addComponentListener(resize); inset(); container.validate(); container.repaint();
    }
    private void inset() {
        int top=0; try { top=container.getLocationOnScreen().y; } catch(IllegalComponentStateException ignored) { }
        root.setBorder(BorderFactory.createEmptyBorder(top<=0?100:0,0,0,0)); root.revalidate();
    }
    @Override public void start(URI uri) { super.start(uri); final ChatPanel p=panel; SwingUtilities.invokeLater(() -> {if(p!=null)p.activate();}); }
    @Override public void stop() { final ChatPanel p=panel; SwingUtilities.invokeLater(() -> {if(p!=null)p.deactivate();}); super.stop(); }
    @Override public void destroy() { final ChatPanel p=panel; SwingUtilities.invokeLater(() -> {if(p!=null)p.close();}); if(container!=null)container.removeComponentListener(resize); super.destroy(); }
    private void hideKeyboard() {
        try {com.amazon.kindle.util.lipc.LipcService.getInstance().getDefaultSource().getTarget("com.lab126.keyboard").setProperty("close", "");}
        catch(Exception ignored) { }
    }
    private void leave() {
        try {
            BookletServices services=(BookletServices)context.getService(BookletServices.class);
            services.a(this,URI.create("app://com.slisea.apps"),new BookletServices.SwitchStatus(){public void mv(int status) { }});
        } catch(Exception failure) { panel.activate(); }
    }
}
