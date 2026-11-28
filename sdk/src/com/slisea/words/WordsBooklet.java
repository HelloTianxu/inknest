package com.slisea.words;

import com.amazon.kindle.booklet.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.net.URI;

public final class WordsBooklet extends AbstractBooklet {
    private BookletContext context;
    private WordsPanel panel;
    private JPanel root;
    private Container container;
    private ComponentAdapter resize;
    @Override public String getName(){return "AI单词学习器";}
    @Override public void create(BookletContext ctx) {
        super.create(ctx);context=ctx;
        panel=new WordsPanel(new File("/mnt/us/kindle-diy/words/dictionary"),new File("/mnt/us/kindle-diy/words/progress.properties"),new File("/var/local/slisea-words/ai.properties"),() -> leave());
        root=new JPanel(new BorderLayout());root.setBackground(Color.WHITE);root.add(panel,BorderLayout.CENTER);
        container=ctx.bAq();container.setLayout(new BorderLayout());container.add(root,BorderLayout.CENTER);
        resize=new ComponentAdapter(){public void componentResized(ComponentEvent e){inset();}public void componentMoved(ComponentEvent e){inset();}};
        container.addComponentListener(resize);inset();container.validate();container.repaint();
    }
    private void inset(){int top=0;try{top=container.getLocationOnScreen().y;}catch(IllegalComponentStateException ignored){}root.setBorder(BorderFactory.createEmptyBorder(top<=0?100:0,0,0,0));root.revalidate();}
    @Override public void start(URI uri){super.start(uri);final WordsPanel p=panel;SwingUtilities.invokeLater(() -> {if(p!=null)p.activate();});}
    @Override public void stop(){final WordsPanel p=panel;SwingUtilities.invokeLater(() -> {if(p!=null)p.deactivate();});super.stop();}
    @Override public void destroy(){final WordsPanel p=panel;SwingUtilities.invokeLater(() -> {if(p!=null)p.close();});if(container!=null)container.removeComponentListener(resize);super.destroy();}
    private void leave(){
        try{BookletServices svc=(BookletServices)context.getService(BookletServices.class);svc.a(this,URI.create("app://com.slisea.apps"),new BookletServices.SwitchStatus(){public void mv(int s){}});}
        catch(Exception e){panel.activate();}
    }
}
