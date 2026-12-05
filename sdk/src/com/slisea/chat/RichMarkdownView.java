package com.slisea.chat;

import org.commonmark.Extension;
import org.commonmark.node.*;
import org.commonmark.parser.Parser;
import org.commonmark.ext.gfm.tables.*;
import org.commonmark.ext.gfm.strikethrough.*;
import org.commonmark.ext.task.list.items.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

/** CommonMark 0.21 AST + native ink layout. No HTML engine, URL loading or bitmaps.
 * Source is bounded at 64KiB UTF-8. Pathological depth is displayed literally,
 * never recursively rendered. Unsupported math/diagram syntax stays readable text.
 * Rows, not whole block screenshots, are paginated; table cells wrap independently.
 */
public final class RichMarkdownView extends JPanel {
    private static final int BOLD=1, ITALIC=2, MONO=4, STRIKE=8, LINK=16;
    private static final int MAX_DEPTH=48;
    private static final Parser PARSER=Parser.builder().extensions(Arrays.<Extension>asList(
        TablesExtension.create(),StrikethroughExtension.create(),TaskListItemsExtension.create())).build();
    private final String source;
    private final float scale;
    private final IntConsumer changed;
    private Node document;
    private boolean literal,interactive=true;
    private int page,lastWidth=-1,lastHeight=-1;
    private final List<List<Row>> pages=new ArrayList<List<Row>>();
    private static final class Span {
        final String text;final int style;
        Span(String text,int style){this.text=text;this.style=style;}
    }
    private static final class Run {
        final String text;final int style;final int x;
        Run(String text,int style,int x){this.text=text;this.style=style;this.x=x;}
    }
    private static final class Row {
        final List<Run> runs=new ArrayList<Run>();
        int size=9,height,ascent,space,indent,quote,width;boolean code,heading,rule,table,header,tableStart,tableEnd;
        int[] columns;
        String semantic="";
    }
    public RichMarkdownView(String source,float fontScale,int page,IntConsumer changed){
        this.source=source==null?"":source;
        if(this.source.length()>65536||this.source.getBytes(StandardCharsets.UTF_8).length>65536)throw new IllegalArgumentException("Markdown exceeds 64KiB UTF-8");
        if(!(fontScale>0)||fontScale>6)throw new IllegalArgumentException("Invalid font scale");
        this.scale=fontScale;this.page=Math.max(0,page);this.changed=changed;
        setOpaque(true);setBackground(Color.WHITE);
        literal=pathological(this.source);
        if(!literal){try{document=PARSER.parse(this.source);literal=tooDeep(document);}catch(StackOverflowError tooDeep){literal=true;document=null;}}
        addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(interactive)turn(e.getX()<getWidth()/2?-1:1);}});
        addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){ensure();repaint();}});
    }
    public void setInteractive(boolean value){interactive=value;}
    public int pageIndex(){ensure();return page;}
    public int pageCount(){ensure();return pages.size();}
    public void turn(int delta){ensure();int next=Math.max(0,Math.min(pages.size()-1,page+delta));if(next!=page){page=next;if(changed!=null)changed.accept(page);repaint();}}
    private Font font(int size,int style){return new Font((style&MONO)!=0?"Monospaced":"SansSerif",((style&BOLD)!=0?Font.BOLD:0)|((style&ITALIC)!=0?Font.ITALIC:0),Math.max(1,Math.round(size*scale)));}
    private int pad(){return 12;}
    private int gap(){return Math.max(4,Math.round(2*scale));}
    private int unit(){return Math.max(16,Math.round(8*scale));}
    private static boolean pathological(String text){
        int prefix=0,delimiters=0;boolean leading=true;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(c=='\n'){prefix=0;delimiters=0;leading=true;continue;}
            if(leading&&(c==' '||c=='\t'||c=='>')){prefix+=c=='\t'?4:1;if(prefix>MAX_DEPTH*2)return true;}
            else leading=false;
            if(c=='['||c=='*'||c=='_'){if(++delimiters>1024)return true;}
        }
        return false;
    }
    private static boolean tooDeep(Node root){
        Node n=root;int depth=0,count=0;
        while(n!=null){if(++count>32768||depth>MAX_DEPTH)return true;if(n.getFirstChild()!=null){n=n.getFirstChild();depth++;continue;}while(n!=null&&n.getNext()==null){n=n.getParent();depth--;}if(n!=null)n=n.getNext();}
        return false;
    }
    private void ensure(){
        int width=getWidth(),height=getHeight();if(width<120||height<80)return;
        if(width==lastWidth&&height==lastHeight&&!pages.isEmpty())return;
        lastWidth=width;lastHeight=height;pages.clear();
        List<Row> rows=new ArrayList<Row>();int usable=width-2*pad();
        if(literal){addText(rows,"[嵌套过深，以下按原文显示]",BOLD,9,0,0,false,usable,8);code(rows,source,0,0,usable);}
        else blocks(document,rows,0,0,usable,0);
        List<Row> sheet=new ArrayList<Row>();int used=0,available=height-2*pad();
        for(int i=0;i<rows.size();i++){
            Row r=rows.get(i);int keep=r.height+r.space;
            if(r.heading&&i+1<rows.size())keep+=rows.get(i+1).height+rows.get(i+1).space;
            if(!sheet.isEmpty()&&used+keep>available){pages.add(sheet);sheet=new ArrayList<Row>();used=0;}
            if(sheet.isEmpty())r.space=0;
            if(!sheet.isEmpty()&&used+r.height+r.space>available){pages.add(sheet);sheet=new ArrayList<Row>();used=0;r.space=0;}
            sheet.add(r);used+=r.height+r.space;
        }
        if(!sheet.isEmpty()||pages.isEmpty())pages.add(sheet);
        page=Math.min(page,pages.size()-1);if(changed!=null)changed.accept(page);
    }
    private void blocks(Node parent,List<Row> out,int indent,int quote,int width,int depth){
        if(depth>MAX_DEPTH)return;
        for(Node n=parent.getFirstChild();n!=null;n=n.getNext())block(n,out,indent,quote,width,depth);
    }
    private void block(Node n,List<Row> out,int indent,int quote,int width,int depth){
        indent=Math.min(indent,Math.max(0,width/3));
        if(n instanceof Heading){int level=((Heading)n).getLevel();int size=level==1?15:level==2?13:level==3?11:10;List<Row> a=wrap(inlines(n,BOLD,0),size,indent,quote,false,width-indent);if(!a.isEmpty()){a.get(0).space=14;for(Row r:a)r.heading=true;}out.addAll(a);}
        else if(n instanceof Paragraph){List<Row> a=wrap(inlines(n,0,0),9,indent,quote,false,width-indent);if(!a.isEmpty())a.get(0).space=gap()+4;out.addAll(a);}
        else if(n instanceof BlockQuote)blocks(n,out,indent+unit(),quote+1,width,depth+1);
        else if(n instanceof BulletList||n instanceof OrderedList){int number=n instanceof OrderedList?((OrderedList)n).getStartNumber():0;
            for(Node item=n.getFirstChild();item!=null;item=item.getNext()){
                String marker=n instanceof OrderedList?Integer.toString(number++)+".":"•";
                Node firstChild=item.getFirstChild();if(firstChild instanceof TaskListItemMarker)marker=((TaskListItemMarker)firstChild).isChecked()?"[x]":"[ ]";
                int markerWidth=getFontMetrics(font(9,0)).stringWidth(marker)+Math.max(6,gap());
                int start=out.size(),childIndent=Math.min(indent+Math.max(unit(),markerWidth),Math.max(0,width/3));
                blocks(item,out,childIndent,quote,width,depth+1);
                if(out.size()==start)addText(out,"",0,9,childIndent,quote,false,width-childIndent,0);
                Row first=out.get(start);first.runs.add(0,new Run(marker,0,indent));first.semantic=marker+" "+first.semantic;
            }
        }
        else if(n instanceof FencedCodeBlock){FencedCodeBlock c=(FencedCodeBlock)n;if(!c.getInfo().isEmpty())addText(out,c.getInfo(),BOLD|MONO,8,indent,quote,true,width-indent,10);code(out,c.getLiteral(),indent,quote,width);}
        else if(n instanceof IndentedCodeBlock)code(out,((IndentedCodeBlock)n).getLiteral(),indent,quote,width);
        else if(n instanceof HtmlBlock)code(out,((HtmlBlock)n).getLiteral(),indent,quote,width);
        else if(n instanceof ThematicBreak){Row r=row(9,indent,quote,false);r.rule=true;r.height=14;r.space=10;out.add(r);}
        else if(n instanceof TableBlock)table(n,out,indent,quote,width);
        else if(n instanceof LinkReferenceDefinition){/* Definitions are rendered at their reference sites. */}
        else blocks(n,out,indent,quote,width,depth+1);
    }
    private List<Span> inlines(Node parent,int style,int depth){
        List<Span> result=new ArrayList<Span>();if(depth>MAX_DEPTH)return result;
        for(Node n=parent.getFirstChild();n!=null;n=n.getNext()){
            if(n instanceof Text)result.add(new Span(((Text)n).getLiteral(),style));
            else if(n instanceof Code)result.add(new Span(((Code)n).getLiteral(),style|MONO));
            else if(n instanceof SoftLineBreak)result.add(new Span(" ",style));
            else if(n instanceof HardLineBreak)result.add(new Span("\n",style));
            else if(n instanceof HtmlInline)result.add(new Span(((HtmlInline)n).getLiteral(),style|MONO));
            else if(n instanceof TaskListItemMarker)result.add(new Span(((TaskListItemMarker)n).isChecked()?"[✓] ":"[ ] ",style));
            else if(n instanceof org.commonmark.node.Image){result.add(new Span("[图片：",style));result.addAll(inlines(n,style,depth+1));result.add(new Span("]",style));}
            else {int s=style;if(n instanceof StrongEmphasis)s|=BOLD;if(n instanceof Emphasis)s|=ITALIC;if(n instanceof Strikethrough)s|=STRIKE;if(n instanceof Link)s|=LINK;result.addAll(inlines(n,s,depth+1));}
        }
        return result;
    }
    private void code(List<Row> out,String content,int indent,int quote,int width){
        String normalized=content.replace("\r\n","\n").replace('\r','\n');String[] lines=normalized.split("\n",-1);
        int count=lines.length;if(count>1&&lines[count-1].isEmpty())count--;
        for(int i=0;i<count;i++){String line=lines[i];addText(out,line,MONO,8,indent+8,quote,true,width-indent-16,i==0?gap()+4:0);}
    }
    private void addText(List<Row> out,String text,int style,int size,int indent,int quote,boolean code,int width,int space){
        List<Row> rows=wrap(Arrays.asList(new Span(text,style)),size,indent,quote,code,width);if(!rows.isEmpty())rows.get(0).space=space;out.addAll(rows);
    }
    private Row row(int size,int indent,int quote,boolean code){
        Row r=new Row();r.size=size;r.indent=indent;r.quote=quote;r.code=code;
        FontMetrics fm=getFontMetrics(font(size,code?MONO:0)),bold=getFontMetrics(font(size,BOLD));r.ascent=Math.max(fm.getAscent(),bold.getAscent());r.height=Math.max(fm.getHeight(),bold.getHeight())+gap();return r;
    }
    /** Linear scan, bounded run builders: codepoint integrity, no growing-string measurement. */
    private List<Row> wrap(List<Span> spans,int size,int indent,int quote,boolean code,int available){
        available=Math.max(24,available);List<Row> rows=new ArrayList<Row>();Row row=row(size,indent,quote,code);int used=0;
        StringBuilder run=new StringBuilder(),semantic=new StringBuilder();int runStyle=0,runX=indent;
        for(Span span:spans){
            if(run.length()>0){row.runs.add(new Run(run.toString(),runStyle,runX));run.setLength(0);}runStyle=span.style;runX=indent+used;
            FontMetrics fm=getFontMetrics(font(size,span.style));
            for(int i=0;i<span.text.length();){
                // Keep ordinary Latin words whole when possible. An overlong token
                // still falls back to codepoint wrapping, with one lookahead only.
                if(!code&&asciiWord(span.text.charAt(i))&&(i==0||!asciiWord(span.text.charAt(i-1)))){
                    int end=i+1;while(end<span.text.length()&&asciiWord(span.text.charAt(end)))end++;
                    int tokenWidth=fm.stringWidth(span.text.substring(i,end));
                    if(used>0&&tokenWidth<=available&&used+tokenWidth>available){
                        if(run.length()>0){row.runs.add(new Run(run.toString(),runStyle,runX));run.setLength(0);}
                        row.semantic=semantic.toString();row.width=used;rows.add(row);row=row(size,indent,quote,code);used=0;semantic.setLength(0);runX=indent;
                    }
                }
                int cp=span.text.codePointAt(i);i+=Character.charCount(cp);
                if(cp=='\r')continue;
                String glyph=cp=='\t'?"    ":new String(Character.toChars(cp));int width=fm.stringWidth(glyph);
                if(cp=='\n'||used+width>available&&used>0){
                    if(run.length()>0){row.runs.add(new Run(run.toString(),runStyle,runX));run.setLength(0);}
                    row.semantic=semantic.toString();row.width=used;rows.add(row);row=row(size,indent,quote,code);used=0;semantic.setLength(0);runX=indent;
                    if(cp=='\n')continue;
                }
                run.append(glyph);semantic.append(glyph);used+=width;
            }
        }
        if(run.length()>0)row.runs.add(new Run(run.toString(),runStyle,runX));row.semantic=semantic.toString();row.width=used;rows.add(row);return rows;
    }
    private static boolean asciiWord(char c){return c>='a'&&c<='z'||c>='A'&&c<='Z'||c>='0'&&c<='9'||c=='_'||c=='\''||c=='-';}
    private void table(Node table,List<Row> out,int indent,int quote,int width){
        List<TableRow> sourceRows=new ArrayList<TableRow>();
        for(Node section=table.getFirstChild();section!=null;section=section.getNext())for(Node r=section.getFirstChild();r!=null;r=r.getNext())if(r instanceof TableRow)sourceRows.add((TableRow)r);
        int columns=0;for(TableRow r:sourceRows){int n=0;for(Node c=r.getFirstChild();c!=null;c=c.getNext())n++;columns=Math.max(columns,n);}
        if(columns==0)return;
        int cellWidth=(width-indent)/columns;
        if(columns>6||cellWidth<Math.round(40*scale)){
            addText(out,"表格（窄屏逐列显示）",BOLD,8,indent,quote,false,width-indent,10);
            List<String> labels=new ArrayList<String>();for(Node c=sourceRows.get(0).getFirstChild();c!=null;c=c.getNext())labels.add(plain(inlines(c,BOLD,0)));
            for(int r=0;r<sourceRows.size();r++){int col=0;for(Node c=sourceRows.get(r).getFirstChild();c!=null;c=c.getNext(),col++){
                String label=r==0?"表头 "+(col+1):"第"+r+"行 · "+(col<labels.size()?labels.get(col):"列"+(col+1));
                addText(out,label,BOLD,8,indent,quote,false,width-indent,6);
                List<Row> lines=wrap(inlines(c,0,0),9,indent+8,quote,false,width-indent-8);out.addAll(lines);
            }}return;
        }
        for(TableRow sourceRow:sourceRows){
            List<List<Row>> cells=new ArrayList<List<Row>>();List<TableCell.Alignment> alignments=new ArrayList<TableCell.Alignment>();int max=1;boolean header=false;
            for(Node c=sourceRow.getFirstChild();c!=null;c=c.getNext()){
                TableCell cell=(TableCell)c;header|=cell.isHeader();List<Row> lines=wrap(inlines(c,cell.isHeader()?BOLD:0,0),8,0,0,false,cellWidth-16);cells.add(lines);max=Math.max(max,lines.size());alignments.add(cell.getAlignment());
            }
            for(int line=0;line<max;line++){
                Row r=row(8,indent,quote,false);r.table=true;r.tableStart=line==0;r.tableEnd=line==max-1;r.header=header;r.columns=new int[columns+1];r.width=cellWidth*columns;
                for(int col=0;col<=columns;col++)r.columns[col]=indent+col*cellWidth;
                StringBuilder text=new StringBuilder();
                for(int col=0;col<cells.size();col++)if(line<cells.get(col).size()){
                    Row c=cells.get(col).get(line);int extra=0;
                    if(alignments.get(col)==TableCell.Alignment.RIGHT)extra=Math.max(0,cellWidth-16-c.width);
                    else if(alignments.get(col)==TableCell.Alignment.CENTER)extra=Math.max(0,(cellWidth-16-c.width)/2);
                    for(Run run:c.runs)r.runs.add(new Run(run.text,run.style,indent+col*cellWidth+8+extra+run.x));
                    if(text.length()>0)text.append(" | ");text.append(c.semantic);
                }
                r.semantic=text.toString();out.add(r);
            }
        }
    }
    private static String plain(List<Span> spans){StringBuilder text=new StringBuilder();for(Span s:spans)text.append(s.text);return text.toString();}
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);ensure();if(pages.isEmpty())return;
        Graphics2D g=(Graphics2D)graphics.create();try{
            int y=pad();for(Row r:pages.get(page)){y+=r.space;
                if(r.code||r.header){g.setColor(new Color(r.header?225:242,r.header?225:242,r.header?225:242));g.fillRect(pad()+r.indent-4,y,Math.max(1,getWidth()-2*pad()-r.indent+4),r.height);}
                g.setColor(Color.BLACK);
                if(r.rule){g.drawLine(pad(),y+6,getWidth()-pad(),y+6);y+=r.height;continue;}
                for(int q=0;q<Math.min(4,r.quote);q++){int x=pad()+q*6;g.fillRect(x,y,2,r.height);}
                if(r.table){for(int x:r.columns)g.drawLine(pad()+x,y,pad()+x,y+r.height);if(r.tableStart||r==pages.get(page).get(0))g.drawLine(pad()+r.indent,y,pad()+r.indent+r.width,y);if(r.tableEnd||r==pages.get(page).get(pages.get(page).size()-1))g.drawLine(pad()+r.indent,y+r.height,pad()+r.indent+r.width,y+r.height);}
                for(Run run:r.runs){g.setFont(font(r.size,run.style));int x=pad()+run.x,baseline=y+r.ascent;g.drawString(run.text,x,baseline);int w=g.getFontMetrics().stringWidth(run.text);if((run.style&STRIKE)!=0)g.drawLine(x,baseline-r.ascent/3,x+w,baseline-r.ascent/3);if((run.style&LINK)!=0)g.drawLine(x,baseline+2,x+w,baseline+2);}
                y+=r.height;
            }
        }finally{g.dispose();}
    }
    public boolean layoutFits(){ensure();for(List<Row> sheet:pages){int h=0;for(Row r:sheet){h+=r.space+r.height;for(Run run:r.runs)if(run.x<0||run.x+getFontMetrics(font(r.size,run.style)).stringWidth(run.text)>getWidth()-2*pad()+2)return false;}if(h>getHeight()-2*pad())return false;}return true;}
    public String visibleText(){ensure();StringBuilder text=new StringBuilder();if(!pages.isEmpty())for(Row r:pages.get(page))text.append(r.semantic).append('\n');return text.toString();}
}
