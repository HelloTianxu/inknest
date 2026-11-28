package com.slisea.words;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Small ink-only Markdown renderer. No HTML execution, browser or external assets.
 * Paginate after font-metric layout, never split/truncate a glyph row at a page edge. */
public final class MarkdownView extends JPanel {
    private final String source;
    private final float fontScale;
    private final IntConsumer changed;
    private int page,layoutWidth=-1,layoutHeight=-1;
    private final List<List<Row>> pages=new ArrayList<List<Row>>();
    private boolean interactive=true;
    private static final class Span {final String text;final boolean bold;Span(String t,boolean b){text=t;bold=b;}}
    private static final class Row {
        final List<Span> spans; final int size,indent,leading; final boolean heading,quote,rule;
        int height,ascent,space;
        Row(List<Span> s,int size,int indent,boolean heading,boolean quote,boolean rule,int leading){this.spans=s;this.size=size;this.indent=indent;this.heading=heading;this.quote=quote;this.rule=rule;this.leading=leading;}
    }
    public MarkdownView(String source,float fontScale,int page,IntConsumer changed) {
        this.source=source==null?"":source;this.fontScale=fontScale;this.page=Math.max(0,page);this.changed=changed;
        setBackground(Color.WHITE);setOpaque(true);
        addMouseListener(new MouseAdapter(){@Override public void mouseClicked(MouseEvent e){if(interactive)turn(e.getX()<getWidth()/2?-1:1);}});
        addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){ensureLayout();repaint();}});
    }
    public void setInteractive(boolean value){interactive=value;}
    public int pageIndex(){ensureLayout();return page;}
    public int pageCount(){ensureLayout();return pages.size();}
    public void turn(int delta){ensureLayout();int next=Math.max(0,Math.min(pages.size()-1,page+delta));if(next!=page){page=next;if(changed!=null)changed.accept(page);repaint();}}
    private Font font(int size,boolean bold){return new Font("SansSerif",bold?Font.BOLD:Font.PLAIN,Math.max(1,Math.round(size*fontScale)));}
    private FontMetrics metrics(int size,boolean bold){return getFontMetrics(font(size,bold));}
    private int pad(){return 10;}
    private void ensureLayout(){
        int w=getWidth(),h=getHeight();if(w<80||h<80)return;
        if(w==layoutWidth&&h==layoutHeight&&!pages.isEmpty())return;
        layoutWidth=w;layoutHeight=h;pages.clear();
        List<Row> all=parse(w-pad()*2);List<Row> current=new ArrayList<Row>();int used=0,available=h-pad()*2;
        for(int i=0;i<all.size();i++){
            Row r=all.get(i);int needed=r.height+r.space;
            // Keep a heading with at least the next body row when feasible.
            int together=needed;if(r.heading&&i+1<all.size())together+=all.get(i+1).height+all.get(i+1).space;
            if(!current.isEmpty()&&used+together>available){pages.add(current);current=new ArrayList<Row>();used=0;}
            if(current.isEmpty())r.space=0;
            if(!current.isEmpty()&&used+r.height+r.space>available){pages.add(current);current=new ArrayList<Row>();used=0;r.space=0;}
            current.add(r);used+=r.height+r.space;
        }
        if(!current.isEmpty()||pages.isEmpty())pages.add(current);
        page=Math.min(page,pages.size()-1);if(changed!=null)changed.accept(page);
    }
    private List<Row> parse(int width){
        List<Row> out=new ArrayList<Row>();
        String normalized=source.replace("\r\n","\n").replace('\r','\n').replace('\u2028','\n').replace('\u2029','\n');
        boolean blank=true,code=false;
        for(String raw:normalized.split("\n",-1)){
            String line=raw.trim();if(line.isEmpty()){blank=true;continue;}
            if(line.startsWith("```")){code=!code;blank=true;continue;}
            boolean rule=line.matches("[-*_]{3,}"),heading=false,quote=false;int indent=0,size=9;
            if(!code&&line.matches("^#{1,6}\\s+.*")){heading=true;line=line.replaceFirst("^#{1,6}\\s+","");size=11;}
            else if(!code&&line.matches("^【[^】]+】$")){heading=true;line=line.substring(1,line.length()-1);size=11;}
            else if(!code&&line.matches("^\\*\\*[^*]+\\*\\*[:：]?$")){heading=true;line=line.replace("**","");size=11;}
            if(!code&&line.startsWith(">")){quote=true;indent=22;line=line.replaceFirst("^>\\s*","");}
            if(!code&&line.matches("^[-*+]\\s+.*")){line="• "+line.substring(1).trim();indent=12;}
            else if(!code&&line.matches("^[0-9]+[.)、]\\s*.*"))indent=8;
            int before=heading?18:blank?12:4;
            if(rule){Row r=new Row(new ArrayList<Span>(),9,0,false,false,true,0);r.height=14;r.space=12;out.add(r);blank=true;continue;}
            List<Span> spans=inline(line,heading||code);List<Row> wrapped=wrap(spans,size,indent,heading,quote,width-indent);
            if(!wrapped.isEmpty())wrapped.get(0).space=before;
            out.addAll(wrapped);blank=false;
        }
        return out;
    }
    private static List<Span> inline(String line,boolean allBold){
        List<Span> spans=new ArrayList<Span>();boolean bold=allBold;StringBuilder text=new StringBuilder();
        // Links retain readable labels; URLs/images/HTML are never fetched or interpreted.
        line=line.replaceAll("!?\\[([^\\]]+)\\]\\([^)]*\\)","$1");
        for(int i=0;i<line.length();){
            if(line.startsWith("**",i)||line.startsWith("__",i)) {if(text.length()>0){spans.add(new Span(text.toString(),bold));text.setLength(0);}bold=allBold||!bold;i+=2;}
            else if(line.charAt(i)=='`'){i++;}
            else {text.append(line.charAt(i++));}
        }
        if(text.length()>0)spans.add(new Span(text.toString(),bold));return spans;
    }
    private List<Row> wrap(List<Span> input,int size,int indent,boolean heading,boolean quote,int width){
        List<Row> rows=new ArrayList<Row>();List<Span> spans=new ArrayList<Span>();int used=0;
        for(Span span:input){
            // Group Latin words; CJK glyphs stay individual wrapping units.
            java.util.regex.Matcher matcher=java.util.regex.Pattern.compile("[A-Za-z0-9]+(?:['’_-][A-Za-z0-9]+)*|\\s+|.").matcher(span.text);
            while(matcher.find()){
                String token=matcher.group();int n=metrics(size,span.bold).stringWidth(token);
                if(used+n>width&&!spans.isEmpty()){rows.add(row(spans,size,indent,heading,quote));spans=new ArrayList<Span>();used=0;if(token.trim().isEmpty())continue;}
                if(n>width){
                    for(int off=0;off<token.length();){int cp=token.codePointAt(off);String glyph=new String(Character.toChars(cp));off+=Character.charCount(cp);int gw=metrics(size,span.bold).stringWidth(glyph);
                        if(used+gw>width&&!spans.isEmpty()){rows.add(row(spans,size,indent,heading,quote));spans=new ArrayList<Span>();used=0;}append(spans,glyph,span.bold);used+=gw;}
                }else {if(used==0&&token.trim().isEmpty())continue;append(spans,token,span.bold);used+=n;}
            }
        }
        if(!spans.isEmpty())rows.add(row(spans,size,indent,heading,quote));return rows;
    }
    private static void append(List<Span> spans,String text,boolean bold){if(!spans.isEmpty()&&spans.get(spans.size()-1).bold==bold){Span prev=spans.remove(spans.size()-1);spans.add(new Span(prev.text+text,bold));}else spans.add(new Span(text,bold));}
    private Row row(List<Span> spans,int size,int indent,boolean heading,boolean quote){
        Row r=new Row(spans,size,indent,heading,quote,false,heading?8:6);
        FontMetrics normal=metrics(size,false),bold=metrics(size,true);r.ascent=Math.max(normal.getAscent(),bold.getAscent());
        r.height=Math.max(normal.getHeight(),bold.getHeight())+r.leading;return r;
    }
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);ensureLayout();if(pages.isEmpty())return;
        Graphics2D g=(Graphics2D)graphics.create();try{
            g.setColor(Color.BLACK);int y=pad();
            for(Row r:pages.get(page)){
                y+=r.space;
                if(r.rule){g.fillRect(pad(),y+5,Math.max(0,getWidth()-2*pad()),1);y+=r.height;continue;}
                int x=pad()+r.indent;
                if(r.quote)g.fillRect(pad()+4,y+2,3,Math.max(1,r.height-6));
                for(Span s:r.spans){g.setFont(font(r.size,s.bold));g.drawString(s.text,x,y+r.ascent);x+=g.getFontMetrics().stringWidth(s.text);}
                y+=r.height;
            }
        }finally{g.dispose();}
    }
    /** Test/QA: layout rows fit the current physical content rectangle. */
    public boolean layoutFits(){ensureLayout();for(List<Row> p:pages){int height=0;for(Row r:p){height+=r.height+r.space;int w=r.indent;for(Span s:r.spans)w+=metrics(r.size,s.bold).stringWidth(s.text);if(w>getWidth()-2*pad())return false;}if(height>getHeight()-2*pad())return false;}return true;}
    public String visibleText(){ensureLayout();StringBuilder b=new StringBuilder();if(!pages.isEmpty())for(Row r:pages.get(page)){for(Span s:r.spans)b.append(s.text);b.append('\n');}return b.toString();}
}
