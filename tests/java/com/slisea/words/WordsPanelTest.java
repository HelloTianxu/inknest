package com.slisea.words;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import javax.swing.*;
import javax.imageio.ImageIO;

public final class WordsPanelTest {
    private static WordsPanel panel;
    private static int checks;
    private static final Throwable[] failure=new Throwable[1];
    private static void ok(boolean b,String name){if(!b)throw new AssertionError(name);checks++;System.out.println("PASS "+name);}
    private static Object field(String n)throws Exception{Field f=WordsPanel.class.getDeclaredField(n);f.setAccessible(true);return f.get(panel);}
    private interface Checked{void run()throws Exception;}
    private static void ui(Checked r)throws Exception{SwingUtilities.invokeAndWait(() -> {try{r.run();}catch(Throwable t){failure[0]=t;}});if(failure[0]!=null)throw new AssertionError(failure[0]);}
    private static void idle()throws Exception{long end=System.nanoTime()+8_000_000_000L;final boolean[] busy={true};while(System.nanoTime()<end){ui(() -> busy[0]=(Boolean)field("busy"));if(!busy[0])return;Thread.sleep(10);}throw new AssertionError("UI worker deadline");}
    private static void networkIdle()throws Exception{long end=System.nanoTime()+8_000_000_000L;final boolean[] b={true};while(System.nanoTime()<end){ui(() -> b[0]=(Boolean)field("netBusy"));if(!b[0])return;Thread.sleep(10);}throw new AssertionError("network UI deadline");}
    private static JButton find(Container c,String prefix){for(Component x:c.getComponents()){if(x instanceof JButton&&(((JButton)x).getText().startsWith(prefix)||((JButton)x).getActionCommand().startsWith(prefix)))return(JButton)x;if(x instanceof Container){JButton b=find((Container)x,prefix);if(b!=null)return b;}}return null;}
    private static void click(String s)throws Exception{ui(() -> {JButton b=find(panel,s);if(b==null)throw new AssertionError("missing "+s);b.doClick();});idle();}
    private static void layout(Container c){c.doLayout();for(Component x:c.getComponents())if(x instanceof Container)layout((Container)x);}
    private static void largeFonts(Component c){if(c.getFont()!=null)c.setFont(c.getFont().deriveFont(c.getFont().getStyle(),c.getFont().getSize2D()*4f));if(c instanceof Container)for(Component x:((Container)c).getComponents())largeFonts(x);}
    private static JTextArea textArea(Container c){for(Component x:c.getComponents()){if(x instanceof JTextArea)return(JTextArea)x;if(x instanceof Container){JTextArea a=textArea((Container)x);if(a!=null)return a;}}return null;}
    private static MarkdownView markdown(Container c){for(Component x:c.getComponents()){if(x instanceof MarkdownView)return(MarkdownView)x;if(x instanceof Container){MarkdownView a=markdown((Container)x);if(a!=null)return a;}}return null;}
    private static void assertStudyLayout()throws Exception{ui(() -> {
        layout(panel);MarkdownView a=markdown(panel);ok(a!=null&&a.getHeight()>700,"compact layout reserves large content region");
        ok(a.layoutFits(),"Markdown rows fit page horizontally and vertically");
        ok(find(panel,"上一页")==null&&find(panel,"下一页")==null,"ordinary word has no page buttons");
        int before=a.pageIndex();a.turn(1);ok(a.pageIndex()==Math.min(before+1,a.pageCount()-1),"ordinary word touch navigation changes page");a.turn(-1);
        JButton nav=find(panel,"返回应用");Point point=SwingUtilities.convertPoint(nav,0,0,panel);ok(point.y>1200,"global navigation at bottom");
        ok(!SwingUtilities.isDescendingFrom((Component)field("footer"),panel),"redundant study status consumes no row");
    });}
    private static void shot(String file)throws Exception{ui(() -> {
        layout(panel);
        BufferedImage im=new BufferedImage(1072,1348,BufferedImage.TYPE_INT_RGB);Graphics2D g=im.createGraphics();try{panel.paint(g);}finally{g.dispose();}ImageIO.write(im,"png",new File(file));
    });}
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("inknest-words-panel-").toRealPath();
        com.sun.net.httpserver.HttpServer server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/v1/models",e -> {byte[] b="{\"data\":[{\"id\":\"test-model\"}]}".getBytes("UTF-8");e.sendResponseHeaders(200,b.length);e.getResponseBody().write(b);e.close();});
        server.createContext("/v1/chat/completions",e -> {try{while(e.getRequestBody().read()!=-1){}int n=calls.incrementAndGet();byte[] b=("data: {\"choices\":[{\"index\":0,\"delta\":{\"reasoning_content\":\"Mock thinking only\"},\"finish_reason\":null}]}\n\ndata: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Enhanced explanation "+n+"\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n").getBytes("UTF-8");e.getResponseHeaders().set("Content-Type","text/event-stream");e.sendResponseHeaders(200,b.length);e.getResponseBody().write(b);}finally{e.close();}});server.start();
        try{
            File state=temp.resolve("progress.properties").toFile();
            ui(() -> {WordsPanel.FONT_SCALE=4f;panel=new WordsPanel(new File(args[0]),state,() -> {});panel.setSize(1072,1348);panel.activate();});idle();
            ui(() -> ok((Boolean)field("ready"),"dictionary initialized"));
            if(args.length>1)shot(args[1]+"/words-home-preview.png");
            click("每日单词");ui(() -> ok(field("view").equals("study")&&!(Boolean)field("revealed"),"daily starts recall before reveal"));
            click("＋ 生词本");ui(() -> ok((Boolean)field("currentSaved"),"save current word"));
            click("揭晓");ui(() -> ok((Boolean)field("revealed")&&!((java.util.List<?>)field("pages")).isEmpty(),"explanation revealed and paginated"));
            assertStudyLayout();
            if(args.length>1)shot(args[1]+"/words-study-preview.png");
            final byte[] savedBefore=Files.readAllBytes(state.toPath());
            click("AI增强助记");ui(() -> ok(field("view").equals("ai-config"),"unconfigured enhancement opens API setup"));
            ok(calls.get()==0,"no request without configuration");
            click("学习首页");click("每日单词");click("揭晓");
            ok(java.util.Arrays.equals(savedBefore,Files.readAllBytes(state.toPath())),"opening enhancement never modifies learning state");
            click("学习设置");click("AI增强助记 · API设置");
            if(args.length>1)shot(args[1]+"/words-api-preview.png");
            ui(() -> {((JTextField)field("apiUrl")).setText("http://127.0.0.1:"+server.getAddress().getPort()+"/v1");((JPasswordField)field("apiKey")).setText("test-local-key");((JCheckBox)field("allowHttp")).setSelected(true);});
            click("获取模型List");networkIdle();ui(() -> {ok(field("view").equals("models")&&((java.util.List<?>)field("models")).contains("test-model"),"model list from configured API");Field f=WordsPanel.class.getDeclaredField("selectedModel");f.setAccessible(true);f.set(panel,"test-model");});
            click("使用勾选模型");click("保存API设置");
            click("学习首页");click("每日单词");click("AI增强助记");networkIdle();ui(() -> ok(calls.get()==1,"configured unsaved word generates directly without confirmation menu"));
            final String[] enhancedWord={""};ui(() -> {enhancedWord[0]=(String)field("current");ok(field("draftEnhancement")!=null&&field("savedEnhancement")==null,"generation is preview only");});
            EnhancementStore enhanced=new EnhancementStore(temp.resolve("enhancements").toFile());ok(!enhanced.has(enhancedWord[0]),"preview does not write offline entry");
            ui(() -> {
                StringBuilder longText=new StringBuilder();for(int i=0;i<90;i++)longText.append("示例句子 ").append(i).append("：清晰理解词义并主动回忆。\n");
                Field draft=WordsPanel.class.getDeclaredField("draftEnhancement");draft.setAccessible(true);draft.set(panel,new EnhancementStore.Entry(enhancedWord[0],longText.toString(),"test-model",AiPrompt.VERSION,1));
                ((java.util.List<?>)field("enhancedPages")).clear();Method render=WordsPanel.class.getDeclaredMethod("render");render.setAccessible(true);render.invoke(panel);layout(panel);
                ok(find(panel,"返回应用")==null&&find(panel,"API设置")==null&&find(panel,"学习首页")==null,"enhancement has no redundant global navigation");
                ok(find(panel,"上页")==null&&find(panel,"下页")==null,"enhancement has no page button row");
                MarkdownView content=markdown(panel);content.dispatchEvent(new java.awt.event.MouseEvent(content,java.awt.event.MouseEvent.MOUSE_CLICKED,0,0,content.getWidth()-10,50,1,false));
                ok((Integer)field("enhancedPage")==1,"right content tap advances page");layout(panel);content=markdown(panel);
                content.dispatchEvent(new java.awt.event.MouseEvent(content,java.awt.event.MouseEvent.MOUSE_CLICKED,0,0,10,50,1,false));ok((Integer)field("enhancedPage")==0,"left content tap returns page");
                draft.set(panel,new EnhancementStore.Entry(enhancedWord[0],"Enhanced explanation 1","test-model",AiPrompt.VERSION,1));((java.util.List<?>)field("enhancedPages")).clear();render.invoke(panel);
            });
            if(args.length>1)shot(args[1]+"/words-enhance-preview.png");
            click("保存正文");ok(enhanced.get(enhancedWord[0]).content.equals("Enhanced explanation 1"),"explicit save creates offline enhancement");
            click("返回当前单词");ui(() -> ok(find(panel,"AI增强 · 已存").getBackground().equals(Color.BLACK),"saved enhancement button has inverse color"));
            click("AI增强 · 已存");ok(calls.get()==1,"saved enhancement opens offline without network");click("重新生成");networkIdle();ok(enhanced.get(enhancedWord[0]).content.equals("Enhanced explanation 1"),"regeneration retains prior saved content");
            click("保存正文");ok(enhanced.get(enhancedWord[0]).content.equals("Enhanced explanation 2"),"explicit second save replaces old enhancement");
            click("返回当前单词");click("揭晓");
            final String[] first={""};ui(() -> first[0]=(String)field("current"));
            click("认识");ui(() -> ok(!first[0].equals(field("current")),"rating persists then advances"));
            click("学习首页");ui(() -> ok((Integer)field("done")==1,"daily completion visible"));
            click("我的生词本");ui(() -> ok(field("view").equals("saved")&&((java.util.List<?>)field("queue")).size()==1,"saved list independent of learning"));
            click("学习首页");click("积极复习");ui(() -> ok(field("view").equals("home"),"empty due queue handled"));
            click("随机学习");ui(() -> ok(field("view").equals("study")&&((java.util.List<?>)field("queue")).size()==30,"random group from actual dictionary"));
            click("下一词");ui(() -> ok((Integer)field("index")==1,"next word browses without feedback"));
            click("上一词");ui(() -> ok((Integer)field("index")==0,"previous word browses without feedback"));
            click("学习设置");click("20词");ui(() -> ok((Integer)field("goal")==20,"goal setting saved"));
            if(args.length>1)shot(args[1]+"/words-settings-preview.png");
            ui(() -> panel.close());
            ui(() -> {
                StringBuilder fixture=new StringBuilder("# Clear heading\n\n**important** normal text\n\n> Quote with meaning.\n\n");
                for(int i=0;i<90;i++)fixture.append("- token").append(i).append(" 中英混排解释和example。\n");
                MarkdownView md=new MarkdownView(fixture.toString(),4f,0,n -> {});md.setSize(760,820);
                ok(md.layoutFits()&&md.pageCount()>1,"styled Markdown paginates without overflow");
                StringBuilder collected=new StringBuilder();int total=md.pageCount();for(int i=0;i<total;i++){collected.append(md.visibleText());md.turn(1);}
                for(int i=0;i<90;i++)if(!collected.toString().contains("token"+i+" "))throw new AssertionError("lost token "+i);
                ok(!collected.toString().contains("**")&&collected.toString().contains("important"),"emphasis markers styled not displayed and text retained");
                md.setSize(600,620);ok(md.layoutFits(),"Markdown recalculates after viewport resize");
            });
            ui(() -> {
                java.util.List<String> input=new java.util.ArrayList<String>();for(char c='a';c<='z';c++)for(int i=0;i<3;i++)input.add(c+"word"+i);java.util.Collections.reverse(input);
                final int[] opened={0};SavedWordsView list=new SavedWordsView(input,k -> k,k -> opened[0]++,4f);list.setSize(1028,1100);layout(list);
                ok(list.visibleWords().size()==10&&list.visibleWords().get(0).equals("aword0"),"notebook sorts and shows ten words");
                list.jumpTo('M');ok(list.visibleWords().get(0).equals("mword0"),"alphabet jump begins exact first matching word");
                JComponent bar=list.indexBar();
                bar.dispatchEvent(new java.awt.event.MouseEvent(bar,java.awt.event.MouseEvent.MOUSE_PRESSED,0,0,30,0,1,false));
                bar.dispatchEvent(new java.awt.event.MouseEvent(bar,java.awt.event.MouseEvent.MOUSE_DRAGGED,1,0,30,bar.getHeight()-1,0,false));
                ok(list.visibleWords().get(0).equals("zword0")&&opened[0]==0,"fast full-height drag reaches Z without opening words");
                bar.dispatchEvent(new java.awt.event.MouseEvent(bar,java.awt.event.MouseEvent.MOUSE_DRAGGED,2,0,30,-30,0,false));
                ok(list.firstIndex()==0,"drag above rail clamps to A");
                list.jumpTo('Z');ok(list.visibleWords().size()==3,"final page shows remaining words not oversized rows");
                SavedWordsView empty=new SavedWordsView(new java.util.ArrayList<String>(),k -> k,k -> {},4f);empty.jumpTo('Z');ok(empty.visibleWords().isEmpty(),"empty notebook index safe");
                if(args.length>1){list.jumpTo('M');layout(list);BufferedImage im=new BufferedImage(1028,1100,BufferedImage.TYPE_INT_RGB);Graphics2D g=im.createGraphics();try{list.paint(g);}finally{g.dispose();}ImageIO.write(im,"png",new File(args[1]+"/words-notebook-preview.png"));}
            });
            LearningStore restored=new LearningStore(state);ok(restored.dailyGoal()==20&&restored.isSaved(first[0])&&restored.info(first[0])!=null,"restart retains goal saved word and review");
            ok(!WordsPanel.plainText("### 分析词义\n\n\n**meaning**").contains("###"),"markdown plain text normalization");
        }finally{
            server.stop(0);
            if(panel!=null)ui(() -> panel.close());
            try(java.util.stream.Stream<Path> s=Files.walk(temp)){for(Path p:(Iterable<Path>)s.sorted(java.util.Comparator.reverseOrder())::iterator)Files.delete(p);}ok(!Files.exists(temp),"UI test state cleaned");
        }
        System.out.println("WordsPanelTest checks="+checks);
    }
}
