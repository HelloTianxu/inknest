package com.slisea.words;

import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

/** Ten-row notebook with a stable A-Z drag target. Index movement never opens words. */
public final class SavedWordsView extends JPanel {
    public static final int PAGE_SIZE=10;
    private final List<String> words;
    private final Function<String,String> display;
    private final Consumer<String> open;
    private final float scale;
    private final JPanel rows=new JPanel(new GridLayout(PAGE_SIZE,1));
    private final JLabel info=new JLabel(),hint=new JLabel("按字典序 · 右侧滑动定位",SwingConstants.RIGHT);
    private final JButton previous=new JButton("上一页"),next=new JButton("下一页");
    private final AlphabetBar alphabet=new AlphabetBar();
    private int start;
    private char selected='A';
    public SavedWordsView(List<String> input,Function<String,String> display,Consumer<String> open,float scale){
        super(new BorderLayout(12,10));this.words=new ArrayList<String>(input);Collections.sort(this.words);this.display=display;this.open=open;this.scale=scale;
        setBackground(Color.WHITE);rows.setBackground(Color.WHITE);
        JPanel header=new JPanel(new BorderLayout());header.setBackground(Color.WHITE);
        JLabel title=new JLabel("我的生词本 · "+words.size()+" 词");title.setFont(font(12,true));hint.setFont(font(8,false));header.add(title,BorderLayout.WEST);header.add(hint,BorderLayout.EAST);add(header,BorderLayout.NORTH);
        add(rows,BorderLayout.CENTER);alphabet.setPreferredSize(new Dimension(68,800));add(alphabet,BorderLayout.EAST);
        JPanel footer=new JPanel(new BorderLayout(12,0));footer.setBackground(Color.WHITE);footer.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(2,0,0,0,Color.BLACK),BorderFactory.createEmptyBorder(10,0,0,0)));
        style(previous);style(next);info.setHorizontalAlignment(SwingConstants.CENTER);info.setFont(font(8,false));
        previous.addActionListener(e -> {start=Math.max(0,start-PAGE_SIZE);selectFromStart();updateRows();});
        next.addActionListener(e -> {if(start+PAGE_SIZE<words.size())start+=PAGE_SIZE;selectFromStart();updateRows();});
        footer.add(previous,BorderLayout.WEST);footer.add(info,BorderLayout.CENTER);footer.add(next,BorderLayout.EAST);add(footer,BorderLayout.SOUTH);updateRows();
    }
    private Font font(int size,boolean bold){return new Font("SansSerif",bold?Font.BOLD:Font.PLAIN,Math.max(1,Math.round(size*scale)));}
    private void style(JButton b){b.setFont(font(9,true));b.setBackground(new Color(238,238,238));b.setForeground(Color.BLACK);b.setFocusPainted(false);b.setBorder(BorderFactory.createEmptyBorder(10,22,10,22));}
    private void selectFromStart(){if(!words.isEmpty()){char c=Character.toUpperCase(words.get(start).charAt(0));selected=c>='A'&&c<='Z'?c:'#';}}
    private void updateRows(){
        rows.removeAll();
        for(int i=start;i<Math.min(words.size(),start+PAGE_SIZE);i++){
            final String key=words.get(i);String title=display.apply(key);if(title==null)title=key;
            JButton b=new JButton(title);b.setActionCommand(key);b.setFont(font(12,false));b.setHorizontalAlignment(SwingConstants.LEFT);b.setBackground(Color.WHITE);b.setForeground(Color.BLACK);b.setFocusPainted(false);
            b.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(0,0,1,0,new Color(190,190,190)),BorderFactory.createEmptyBorder(5,16,5,8)));
            b.addActionListener(e -> open.accept(key));rows.add(b);
        }
        if(words.isEmpty()){JLabel empty=new JLabel("暂无生词，学词时点“＋ 生词本”");empty.setFont(font(9,false));rows.add(empty);}
        // Always keep ten equally sized slots, including short final pages.
        while(rows.getComponentCount()<PAGE_SIZE){JPanel blank=new JPanel();blank.setBackground(Color.WHITE);rows.add(blank);}
        previous.setEnabled(start>0);next.setEnabled(start+PAGE_SIZE<words.size());
        info.setText(words.isEmpty()?"0 词":(start+1)+"–"+Math.min(words.size(),start+PAGE_SIZE)+" / "+words.size()+" 词");
        rows.revalidate();rows.repaint();alphabet.repaint();
    }
    /** Lower bound; missing letters go to the next available group, not an unrelated page. */
    public void jumpTo(char letter){
        char target=Character.toUpperCase(letter);if(target<'A'||target>'Z'||words.isEmpty())return;selected=target;
        String key=String.valueOf(target).toLowerCase(Locale.ROOT);int lo=0,hi=words.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(words.get(mid).compareTo(key)<0)lo=mid+1;else hi=mid;}
        start=Math.min(lo,words.size()-1);boolean found=words.get(start).startsWith(key);
        hint.setText(found?selected+" · 从该字母开始":selected+" · 无该字母，定位邻近词");updateRows();
    }
    public int firstIndex(){return start;}
    public List<String> visibleWords(){return new ArrayList<String>(words.subList(start,Math.min(words.size(),start+PAGE_SIZE)));}
    public JComponent indexBar(){return alphabet;}
    private final class AlphabetBar extends JPanel {
        AlphabetBar(){
            setBackground(new Color(245,245,245));
            MouseAdapter pointer=new MouseAdapter(){
                public void mousePressed(MouseEvent e){choose(e.getY());}
                public void mouseReleased(MouseEvent e){choose(e.getY());}
                public void mouseDragged(MouseEvent e){choose(e.getY());}
            };addMouseListener(pointer);addMouseMotionListener(new MouseMotionAdapter(){public void mouseDragged(MouseEvent e){choose(e.getY());}});
        }
        private void choose(int y){if(getHeight()<=0)return;int i=Math.max(0,Math.min(25,(int)((long)y*26/getHeight())));char c=(char)('A'+i);if(c!=selected||start==0)jumpTo(c);}
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();try{
                Font f=font(7,true);int cell=Math.max(1,getHeight()/26);FontMetrics fm=g.getFontMetrics(f);
                if(fm.getHeight()>cell-2)f=f.deriveFont(Font.BOLD,Math.max(1f,f.getSize2D()*(cell-2f)/fm.getHeight()));
                g.setFont(f);fm=g.getFontMetrics();
                for(int i=0;i<26;i++){
                    int top=i*getHeight()/26,bottom=(i+1)*getHeight()/26;char c=(char)('A'+i);boolean active=c==selected;
                    if(active){g.setColor(Color.BLACK);g.fillRect(0,top,getWidth(),bottom-top);}
                    boolean available=false;for(String w:words)if(!w.isEmpty()&&Character.toUpperCase(w.charAt(0))==c){available=true;break;}
                    g.setColor(active?Color.WHITE:available?Color.BLACK:Color.GRAY);String text=String.valueOf(c);
                    g.drawString(text,(getWidth()-fm.stringWidth(text))/2,top+(bottom-top-fm.getHeight())/2+fm.getAscent());
                }
            }finally{g.dispose();}
        }
    }
}
