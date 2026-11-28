package com.slisea.chess;

import com.amazon.kindle.booklet.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.net.URI;
import javax.swing.*;

/** Thin device adapter; board/rules remain desktop-testable without Kindle jars. */
public final class ChessBooklet extends AbstractBooklet {
    private BookletContext context;
    private ChessPanel board;
    private JPanel root;
    private Container container;
    private ComponentAdapter resizeListener;
    @Override public String getName() { return "中国象棋"; }
    @Override public void create(BookletContext ctx) {
        super.create(ctx); context=ctx;
        // Kindle's lifecycle owns an app-specific event queue during create.
        // invokeAndWait here blocks that queue and causes the LOAD timeout.
        build(ctx);
    }
    private void build(BookletContext ctx) {
        board=new ChessPanel(new File("/mnt/us/kindle-diy/chess/game.txt"),new Runnable(){ public void run(){ leave(); }});
        root=new JPanel(new BorderLayout()); root.setBackground(Color.WHITE); root.add(board,BorderLayout.CENTER);
        container=ctx.bAq(); container.setLayout(new BorderLayout()); container.add(root,BorderLayout.CENTER);
        resizeListener=new ComponentAdapter(){ public void componentResized(ComponentEvent e){ inset(); } public void componentMoved(ComponentEvent e){ inset(); }};
        container.addComponentListener(resizeListener); inset(); container.validate(); container.repaint();
    }
    private void inset() {
        int top=0; try { top=container.getLocationOnScreen().y; } catch(IllegalComponentStateException ignored) { }
        int pad=top<=0?100:0;
        root.setBorder(BorderFactory.createEmptyBorder(pad,0,0,0)); root.revalidate();
    }
    private static void runEDT(Runnable r) {
        if(SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }
    private void onEDT(final boolean start) {
        final ChessPanel target=board;
        runEDT(new Runnable(){ public void run(){ if(target!=null) { if(start) target.activate(); else target.deactivate(); } }});
    }
    @Override public void start(URI uri) { super.start(uri); onEDT(true); }
    @Override public void stop() { onEDT(false); super.stop(); }
    @Override public void destroy() { onEDT(false); if(container!=null&&resizeListener!=null) container.removeComponentListener(resizeListener); super.destroy(); }
    private void leave() {
        try {
            BookletServices svc=(BookletServices)context.getService(BookletServices.class);
            svc.a(this,URI.create("app://com.slisea.apps"),new BookletServices.SwitchStatus(){ public void mv(int s){} });
        } catch(Exception e) { board.activate(); }
    }
}
