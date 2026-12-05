package com.slisea.chat;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;

public final class RichMarkdownViewTest {
    private static int checks;
    private static void ok(boolean condition,String name){if(!condition)throw new AssertionError(name);checks++;System.out.println("PASS "+name);}
    private static String all(RichMarkdownView view){StringBuilder text=new StringBuilder();int count=view.pageCount();for(int i=0;i<count;i++){text.append(view.visibleText());view.turn(1);}return text.toString();}
    private static RichMarkdownView view(String source){RichMarkdownView v=new RichMarkdownView(source,3.2f,0,n -> {});v.setSize(1028,900);v.pageCount();return v;}
    private static void preview(RichMarkdownView v,File dir,String name,int index)throws Exception{if(dir==null)return;v.turn(-v.pageCount());v.turn(index);BufferedImage image=new BufferedImage(v.getWidth(),v.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();try{v.paint(g);}finally{g.dispose();}ImageIO.write(image,"png",new File(dir,name+".png"));}
    public static void main(String[] args)throws Exception{
        final File dir=args.length>0?new File(args[0]):null;if(dir!=null&&!dir.isDirectory()&&!dir.mkdirs())throw new IllegalStateException("preview directory");
        final Throwable[] failure={null};SwingUtilities.invokeAndWait(() -> {try{
            String normal="# 阅读质量 · CommonMark\n\n二级标题\n----------\n\n这是 **重点和 *嵌套斜体***，~~已删除~~，`code **literal**`。中文、English 和补充平面字符 😀 𠮷。\n\n> 引用第一层\n>\n> > 引用第二层，保持段落层次。\n\n3. 第一个步骤\n   - 内层无序项目\n   - 另一个项目\n4. 第二个步骤\n\n- [x] 已完成任务\n- [ ] 待完成任务\n\n[CommonMark 官方](https://commonmark.org) 与 ![示例图片](https://invalid.invalid/private.png)。\n\n<script>alert('never execute')</script>\n";
            RichMarkdownView n=view(normal);String text=all(n);
            ok(n.layoutFits(),"mixed AST content fits all pages");
            for(String token:new String[]{"阅读质量","二级标题","重点和","嵌套斜体","已删除","code **literal**","😀","𠮷","引用第二层","内层无序项目","3.","4.","待完成任务","CommonMark 官方","示例图片","<script>"})ok(text.contains(token),"preserves semantic token "+token);
            ok(!text.contains("https://invalid.invalid"),"image resource not loaded or exposed as executable markup");
            ok(!text.contains("**重点"),"CommonMark emphasis delimiters parsed");
            preview(n,dir,"markdown-reading",0);preview(n,dir,"markdown-reading-page2",1);
            StringBuilder code=new StringBuilder("## 代码与空行\n\n```java\n");
            code.append("    if (a ** b) {\n\n        String s = \"<tag> & **raw**\";\n    }\n");
            for(int i=0;i<45;i++)code.append("    line_").append(i).append(" = value;\n");code.append("```\n");
            RichMarkdownView c=view(code.toString());String ct=all(c);ok(c.layoutFits(),"code rows fit every page");ok(ct.contains("    if (a ** b) {\n\n"),"code indentation literal markup and empty line retained");ok(ct.contains("<tag> & **raw**"),"code HTML and emphasis untouched");ok(ct.contains("line_44"),"long code final row retained");ok(c.pageCount()>1,"code block paginates by rows");preview(c,dir,"markdown-code",0);
            StringBuilder table=new StringBuilder("## 表格\n\n| 项目 | 描述 | 状态 |\n|:---|:---:|---:|\n");
            for(int i=0;i<18;i++)table.append("| 行").append(i).append(" | **重点** 中文长描述自动换行，不能裁字 | 完成").append(i).append(" |\n");
            RichMarkdownView t=view(table.toString());String tt=all(t);ok(t.layoutFits(),"grid cells fit all pages");for(int i=0;i<18;i++)ok(tt.contains("完成"+i),"table final column row "+i+" retained");ok(t.pageCount()>1,"table paginates without whole-block bitmap");preview(t,dir,"markdown-table",0);
            RichMarkdownView wide=view("| A | B | C | D | E | F | G |\n|---|---|---|---|---|---|---|\n| 1 | 2 | 3 | 4 | 5 | 6 | LAST_CELL |\n");String wt=all(wide);ok(wt.contains("窄屏逐列显示")&&wt.contains("LAST_CELL"),"wide tables explicitly stack columns without loss");ok(wide.layoutFits(),"stacked table fits");
            StringBuilder longText=new StringBuilder();for(int i=0;i<500;i++)longText.append("paragraph_").append(i).append(" 中文说明 **重点** with link [safe](https://invalid.invalid).\n\n");
            ok(longText.toString().getBytes(StandardCharsets.UTF_8).length<65536,"stress input remains within 64KiB");RichMarkdownView stress=view(longText.toString());ok(stress.layoutFits(),"long document fits under 32MiB heap");ok(all(stress).contains("paragraph_499"),"long document last paragraph retained");
            StringBuilder deep=new StringBuilder();for(int i=0;i<300;i++)deep.append("> ");deep.append("DEEP_SENTINEL");RichMarkdownView d=view(deep.toString());String dt=all(d);ok(dt.contains("嵌套过深")&&dt.replace("\n","").contains("DEEP_SENTINEL"),"depth guard preserves raw text without stack overflow");
            StringBuilder line=new StringBuilder();for(int i=0;i<60000;i++)line.append('X');RichMarkdownView linear=view("```\n"+line+"\n```\n");ok(linear.layoutFits(),"60KiB unbroken line wraps with bounded layout");ok(all(linear).replace("\n","").length()==60000,"unbroken code content complete");
            boolean rejected=false;try{view(new String(new char[65537]));}catch(IllegalArgumentException expected){rejected=true;}ok(rejected,"oversized input explicitly rejected");
            n.turn(-1000);ok(n.pageIndex()==0,"page lower clamp");n.turn(1000);ok(n.pageIndex()==n.pageCount()-1,"page upper clamp");n.setSize(800,700);ok(n.layoutFits(),"resize repaginates without clipping");
        }catch(Throwable e){failure[0]=e;}});
        if(failure[0]!=null)throw new AssertionError("Markdown tests",failure[0]);System.out.println("RichMarkdownViewTest: "+checks+" checks passed; maxHeap="+Runtime.getRuntime().maxMemory());
    }
}
