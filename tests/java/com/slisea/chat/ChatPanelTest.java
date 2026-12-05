package com.slisea.chat;

import com.slisea.words.AiSettings;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Field;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Synthetic-only headless UI integration. No device, real provider or credential access.
 * Args: private test state directory, optional persistent preview output directory. */
public final class ChatPanelTest {
    private static ChatPanel panel;
    private static int checks;
    private static final List<String> layoutFailures=new ArrayList<String>();
    private static final AtomicReference<Throwable> asynchronousFailure=new AtomicReference<Throwable>();
    private static final AtomicInteger hidden=new AtomicInteger(), exits=new AtomicInteger();
    private interface Checked { void run() throws Exception; }
    private interface Condition { boolean test() throws Exception; }
    private static void ok(boolean value,String name) {
        if(!value)throw new AssertionError(name);
        checks++;System.out.println("PASS "+name);
    }
    private static void ui(Checked action)throws Exception {
        AtomicReference<Throwable> error=new AtomicReference<Throwable>();
        SwingUtilities.invokeAndWait(() -> {try{action.run();}catch(Throwable t){error.set(t);}});
        if(error.get()!=null)throw new AssertionError("EDT test action",error.get());
        if(asynchronousFailure.get()!=null)throw new AssertionError("Uncaught asynchronous failure",asynchronousFailure.get());
    }
    private static Object field(String name)throws Exception {
        Field f=ChatPanel.class.getDeclaredField(name);f.setAccessible(true);return f.get(panel);
    }
    private static void waitFor(Condition condition,String name)throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(System.nanoTime()<end){final boolean[] done={false};ui(() -> done[0]=condition.test());if(done[0])return;Thread.sleep(10);}
        throw new AssertionError("Deadline: "+name);
    }
    private static void idle()throws Exception {waitFor(() -> !(Boolean)field("busy"),"local IO");}
    private static void settled()throws Exception {waitFor(() -> !(Boolean)field("busy")&&!(Boolean)field("networkBusy"),"network and save");}
    private static JButton button(Container root,String text) {
        for(Component c:root.getComponents()) {
            if(c instanceof JButton&&((JButton)c).getText().equals(text))return (JButton)c;
            if(c instanceof Container){JButton found=button((Container)c,text);if(found!=null)return found;}
        }
        return null;
    }
    private static JRadioButton radio(Container root,String text) {
        for(Component c:root.getComponents()){if(c instanceof JRadioButton&&text.equals(((JRadioButton)c).getText()))return (JRadioButton)c;if(c instanceof Container){JRadioButton r=radio((Container)c,text);if(r!=null)return r;}}return null;
    }
    private static void click(String text)throws Exception {
        ui(() -> {JButton b=button(panel,text);ok(b!=null&&b.isEnabled(),"enabled action: "+text);b.doClick(0);});idle();
    }
    private static void menu(String title)throws Exception {
        click("⋯");ui(() -> {JPopupMenu popup=(JPopupMenu)field("messageMenu");boolean found=false;for(Component c:popup.getComponents())if(c instanceof JMenuItem&&title.equals(((JMenuItem)c).getText())){((JMenuItem)c).doClick(0);found=true;break;}ok(found,"message menu action: "+title);});idle();
    }
    private static void edit(String name,String text)throws Exception {
        ui(() -> ((javax.swing.text.JTextComponent)field(name)).setText(text));
    }
    private static String value(String name)throws Exception {final String[] result={null};ui(() -> result[0]=(String)field(name));return result[0];}
    private static ChatStore.Conversation current()throws Exception {final ChatStore.Conversation[] c={null};ui(() -> c[0]=(ChatStore.Conversation)field("current"));return c[0];}
    private static void view(String expected)throws Exception {ok(expected.equals(value("view")),"view="+expected);}
    private static void layout(Container root){root.doLayout();for(Component c:root.getComponents())if(c instanceof Container)layout((Container)c);}
    private static RichMarkdownView markdown(Container root){for(Component c:root.getComponents()){if(c instanceof RichMarkdownView)return(RichMarkdownView)c;if(c instanceof Container){RichMarkdownView result=markdown((Container)c);if(result!=null)return result;}}return null;}
    private static void checkScrollWidths(Container root){for(Component c:root.getComponents()){if(c instanceof JScrollPane){JScrollPane pane=(JScrollPane)c;Component view=pane.getViewport().getView();ok(view.getWidth()<=pane.getViewport().getWidth(),"config viewport content fits physical width");ok(!pane.getHorizontalScrollBar().isVisible(),"no horizontal scrolling in config");}if(c instanceof Container)checkScrollWidths((Container)c);}}
    private static void geometry(String action,boolean aboveKeyboard)throws Exception {
        ui(() -> {
            layout(panel);JButton b=button(panel,action);if(b==null)throw new AssertionError("Missing geometry action "+action);
            Point p=SwingUtilities.convertPoint(b,0,0,panel);Insets in=b.getInsets();
            boolean fits=p.x>=0&&p.y>=0&&p.x+b.getWidth()<=1072&&p.y+b.getHeight()<=1232
                    &&b.getWidth()-in.left-in.right>=b.getFontMetrics(b.getFont()).stringWidth(b.getText())
                    &&b.getHeight()-in.top-in.bottom>=b.getFontMetrics(b.getFont()).getHeight();
            recordLayout(fits,"button fits 1072x1232 at scale3.2: "+action+" rect="+p.x+","+p.y+","+b.getWidth()+","+b.getHeight());
            if(aboveKeyboard)recordLayout(p.y+b.getHeight()<=650,"keyboard-safe upper action: "+action+" bottom="+(p.y+b.getHeight()));
        });
    }
    private static void recordLayout(boolean fits,String name){if(fits){checks++;System.out.println("PASS "+name);}else{layoutFailures.add(name);System.out.println("FAIL LAYOUT "+name);}}
    private static void shot(Path previews,String name)throws Exception {
        if(previews==null)return;
        ui(() -> {layout(panel);BufferedImage image=new BufferedImage(1072,1232,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();try{panel.paint(g);}finally{g.dispose();}ImageIO.write(image,"png",previews.resolve(name+".png").toFile());});
    }
    private static void compose(String message)throws Exception {
        click(value("draft").isEmpty()?"编写消息":"继续草稿");edit("composer",message);
    }
    private static void directSend(Mock mock)throws Exception {
        final int before=mock.calls.get();
        click("发送");view("chat");
        ui(() -> ok(button(panel,"发送前确认")==null&&button(panel,"确认发送")==null,"direct send has no confirmation page or actions"));
        waitFor(() -> mock.calls.get()==before+1,"one direct-send POST");
        ok(mock.calls.get()==before+1,"one click starts exactly one POST");
    }
    private static String visibleText(Component component) {
        if(!component.isVisible())return "";
        StringBuilder text=new StringBuilder();
        if(component instanceof JLabel)text.append(((JLabel)component).getText()).append('\n');
        if(component instanceof javax.swing.text.JTextComponent)text.append(((javax.swing.text.JTextComponent)component).getText()).append('\n');
        if(component instanceof RichMarkdownView)text.append(((RichMarkdownView)component).visibleText()).append('\n');
        if(component instanceof Container)for(Component child:((Container)component).getComponents())text.append(visibleText(child));
        return text.toString();
    }
    private static void visibleSendError(String name)throws Exception {
        view("chat");
        ui(() -> {
            String error=(String)field("sendError");
            ok(error!=null&&!error.trim().isEmpty()&&error.matches("(?s).*[\\u4e00-\\u9fff].*"),name+" has explicit Chinese sendError");
            layout(panel);
            ok(visibleText((Component)field("content")).contains(error),name+" appears in chat body, not only footer");
            JButton retry=button(panel,"继续草稿");
            ok(retry!=null&&retry.isEnabled(),name+" exposes retryable retained draft");
        });
    }
    private static final class Mock implements AutoCloseable {
        final HttpServer server;
        final ExecutorService executor=Executors.newSingleThreadExecutor(r -> {Thread t=new Thread(r,"chat-ui-mock");t.setDaemon(true);return t;});
        final AtomicInteger calls=new AtomicInteger(),modelCalls=new AtomicInteger();
        final List<String> bodies=Collections.synchronizedList(new ArrayList<String>());
        final AtomicReference<String> mode=new AtomicReference<String>("success");
        final AtomicReference<Throwable> failure=new AtomicReference<Throwable>();
        final CountDownLatch partial=new CountDownLatch(1),reasoningOnly=new CountDownLatch(1),allowBody=new CountDownLatch(1),release=new CountDownLatch(1),released=new CountDownLatch(1);
        Mock()throws IOException {
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.setExecutor(executor);
            server.createContext("/v1/models",e -> {
                try{modelCalls.incrementAndGet();auth(e);reply(e,200,"application/json","{\"data\":[{\"id\":\"mock-model\"},{\"id\":\"mock-second\"}]}");}
                catch(Throwable t){failure.set(t);}finally{e.close();}
            });
            server.createContext("/v1/chat/completions",e -> {
                boolean hold="hold".equals(mode.get());
                try {
                    auth(e);if(!"POST".equals(e.getRequestMethod()))throw new AssertionError("Expected POST");
                    ByteArrayOutputStream body=new ByteArrayOutputStream();byte[] buffer=new byte[1024];int n;
                    while((n=e.getRequestBody().read(buffer))!=-1){body.write(buffer,0,n);if(body.size()>512*1024)throw new AssertionError("request cap");}
                    bodies.add(new String(body.toByteArray(),StandardCharsets.UTF_8));int number=calls.incrementAndGet();
                    if("failure".equals(mode.get())){reply(e,500,"application/json","{\"error\":\"do-not-display synthetic-private-error\"}");return;}
                    if("truncated".equals(mode.get())){reply(e,200,"text/event-stream",event("content","INCOMPLETE_RESPONSE_MARKER",null));return;}
                    if(hold) {
                        e.getResponseHeaders().set("Content-Type","text/event-stream");e.sendResponseHeaders(200,0);
                        e.getResponseBody().write(event("reasoning_content","LIVE_REASONING_MARKER",null).getBytes(StandardCharsets.UTF_8));e.getResponseBody().flush();reasoningOnly.countDown();
                        if(!allowBody.await(4,TimeUnit.SECONDS))throw new AssertionError("body release deadline");
                        e.getResponseBody().write(event("content","UNSAVED_PARTIAL_MARKER",null).getBytes(StandardCharsets.UTF_8));e.getResponseBody().flush();partial.countDown();
                        if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("cancel mock release deadline");
                        return;
                    }
                    String answer=number==1?"## 合成回答一\n\n这是一条本地测试回复。":"## 合成回答二\n\n已结合上一轮的完整历史。";
                    reply(e,200,"text/event-stream",event("reasoning_content","SYNTHETIC_REASONING_NOT_SAVED",null)+event("content",answer,"stop")+"data: [DONE]\n\n");
                }catch(IOException expectedDisconnect){if(!hold)failure.set(expectedDisconnect);}
                catch(Throwable t){failure.set(t);}finally{e.close();if(hold)released.countDown();}
            });server.start();
        }
        String url(){return "http://127.0.0.1:"+server.getAddress().getPort()+"/v1";}
        private void auth(HttpExchange e){if(!"Bearer test-chat-local-only".equals(e.getRequestHeaders().getFirst("Authorization")))throw new AssertionError("synthetic auth mismatch");}
        static String event(String key,String value,String finish){return "data: {\"choices\":[{\"index\":0,\"delta\":{\""+key+"\":\""+value.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n")+"\"},\"finish_reason\":"+(finish==null?"null":"\""+finish+"\"")+"}]}\n\n";}
        static void reply(HttpExchange e,int status,String type,String body)throws IOException {byte[] bytes=body.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type",type);e.sendResponseHeaders(status,bytes.length);e.getResponseBody().write(bytes);}
        public void close()throws Exception {
            int port=server.getAddress().getPort();release.countDown();server.stop(0);executor.shutdownNow();ok(executor.awaitTermination(2,TimeUnit.SECONDS),"mock executor terminated");
            boolean refused=false;try(Socket socket=new Socket()){socket.connect(new InetSocketAddress("127.0.0.1",port),200);}catch(IOException e){refused=true;}ok(refused,"localhost test listener released");
        }
    }
    public static void main(String[] args)throws Exception {
        if(args.length<1||args.length>2)throw new IllegalArgumentException("state directory [preview directory]");
        Path state=Paths.get(args[0]).toRealPath();Path previews=args.length==2?Paths.get(args[1]).toAbsolutePath():null;
        if(previews!=null)Files.createDirectories(previews);
        Thread.UncaughtExceptionHandler old=Thread.getDefaultUncaughtExceptionHandler();Thread.setDefaultUncaughtExceptionHandler((t,e) -> asynchronousFailure.compareAndSet(null,e));
        Mock mock=new Mock();ExecutorService worker=null;
        try {
            ui(() -> {ChatPanel.FONT_SCALE=3.2f;panel=new ChatPanel(state.toFile(),() -> exits.incrementAndGet(),() -> hidden.incrementAndGet());panel.setSize(1072,1232);panel.activate();});idle();
            ui(() -> ok((Boolean)field("ready"),"empty private store initializes"));view("home");shot(previews,"chat-home");
            click("插件 / Skill");view("preferences");edit("defaultPromptField","configured default prompt");
            ui(() -> {ok(!((JCheckBox)field("browserBox")).isSelected(),"browser permission defaults off");ok(((JCheckBox)field("environmentBox")).isSelected(),"environment injection default on");});
            click("保存设置");view("home");
            click("＋ 新对话");ui(() -> ok(((JTextArea)field("promptField")).getText().equals("configured default prompt"),"new session uses saved default prompt"));edit("titleField","合成测试会话");edit("promptField","你是本地测试助手。\n只使用合成示例，不访问真实配置。");
            geometry("创建对话",true);shot(previews,"chat-new");click("创建对话");view("chat");
            ChatStore store=new ChatStore(state.resolve("conversations").toFile());String id=current().id;
            ok(store.load(id).prompt.equals("你是本地测试助手。\n只使用合成示例，不访问真实配置。"),"custom multiline prompt persisted");
            ok(store.load(id).messages.isEmpty()&&mock.calls.get()==0,"new conversation never sends");
            compose("第一条测试消息\n回车只换行");geometry("发送",true);geometry("返回（保留草稿）",true);shot(previews,"chat-compose");
            ok(mock.calls.get()==0,"typing multiline input never sends");click("返回（保留草稿）");ok(value("draft").contains("回车只换行"),"return retains draft");
            click("继续草稿");ui(() -> ok(((JTextArea)field("composer")).getText().equals("第一条测试消息\n回车只换行"),"composer restores draft"));click("返回（保留草稿）");
            click("服务 / 模型");view("config");
            ui(() -> {layout(panel);ok(((JLabel)field("footer")).getParent()==null,"idle status footer removed from layout");});
            for(int slot=1;slot<=4;slot++) {
                if(slot>1)click(Integer.toString(slot));
                edit("urlField",mock.url());edit("modelField","slot-model-"+slot);edit("keyField","test-chat-local-only");
                if(slot==1){click("保存");ok(!Files.exists(state.resolve("provider-1.properties")),"HTTP save denied without risk opt-in");ok(mock.calls.get()==0&&mock.modelCalls.get()==0,"HTTP refusal sends nothing");click("获取模型");ok(mock.modelCalls.get()==0,"HTTP model fetch denied without opt-in");}
                ui(() -> {((JCheckBox)field("allowHttp")).setSelected(true);radio(panel,"Max").doClick(0);});click("保存");
                ok(AiSettings.load(state.resolve("provider-"+slot+".properties").toFile()).reasoningEffort.equals("max"),"effort persisted per provider slot "+slot);
                ok(AiSettings.load(state.resolve("provider-"+slot+".properties").toFile()).model.equals("slot-model-"+slot),"independent provider slot "+slot+" saved");
            }
            click("1");ui(() -> ok(((JTextField)field("modelField")).getText().equals("slot-model-1"),"slot switch restores its own model"));
            ui(() -> {((JCheckBox)field("allowHttp")).setSelected(true);((JTextField)field("modelField")).setText("enter-saved-model");((JTextField)field("modelField")).postActionEvent();});idle();
            ok(AiSettings.load(state.resolve("provider-1.properties").toFile()).model.equals("enter-saved-model"),"Enter on model field saves configuration without extra click");
            ui(() -> {layout(panel);checkScrollWidths(panel);});
            ui(() -> ((JCheckBox)field("allowHttp")).setSelected(true));click("获取模型");settled();view("models");click("mock-model");click("保存");
            ok(mock.modelCalls.get()==1,"one explicit localhost model request");
            for(int slot=2;slot<=4;slot++)ok(AiSettings.load(state.resolve("provider-"+slot+".properties").toFile()).model.equals("slot-model-"+slot),"slot1 update preserves slot"+slot);
            click("返回");click("继续草稿");view("compose");
            ok(mock.calls.get()==0,"opening saved draft sends no request");
            ui(() -> ok(button(panel,"发送前确认")==null&&button(panel,"确认发送")==null,"composer has direct send and no confirmation actions"));
            click("返回（保留草稿）");view("chat");ok(value("draft").startsWith("第一条"),"return before sending keeps draft");ok(mock.calls.get()==0,"typing and returning send zero POSTs");
            click("继续草稿");directSend(mock);settled();
            ok(mock.calls.get()==1&&store.load(id).messages.size()==2,"successful first SSE round auto-persists exactly two messages");
            ok(mock.bodies.get(0).contains("你是本地测试助手")&&mock.bodies.get(0).contains("第一条测试消息"),"first request contains selected prompt and input");
            ok(mock.bodies.get(0).contains("\"reasoning_effort\":\"max\""),"selected effort sent in actual chat payload");
            ok(mock.bodies.get(0).contains("Session环境")&&mock.bodies.get(0).contains("时区"),"session environment sent to model");
            ok(value("draft").isEmpty(),"successful committed round clears input");
            ok(!store.load(id).messages.get(1).content.contains("SYNTHETIC_REASONING"),"reasoning excluded from saved answer");
            click("展开思考");ui(() -> ok(((JTextArea)field("reasoningText")).getText().contains("SYNTHETIC_REASONING_NOT_SAVED"),"completed response retains expandable provider reasoning in memory"));
            click("收起思考");
            ui(() -> {layout(panel);RichMarkdownView m=markdown(panel);ok(m!=null&&m.layoutFits(),"completed answer Markdown fits actual 1072x1232 content");});shot(previews,"chat-answer");
            compose("第二条测试消息");directSend(mock);settled();
            ok(mock.calls.get()==2&&store.load(id).messages.size()==4,"second SSE round persists full four-message history");
            String second=mock.bodies.get(1);ok(second.contains("第一条测试消息")&&second.contains("合成回答一")&&second.contains("第二条测试消息"),"multi-turn payload contains preceding complete round");
            ok(!second.contains("SYNTHETIC_REASONING"),"reasoning never enters next request");
            byte[] committed=Files.readAllBytes(state.resolve("conversations").resolve(id+".chat"));
            mock.mode.set("failure");compose("失败后保留的输入");directSend(mock);settled();
            ok(mock.calls.get()==3&&value("draft").equals("失败后保留的输入"),"HTTP failure retains draft and does not retry");
            ok(java.util.Arrays.equals(committed,Files.readAllBytes(state.resolve("conversations").resolve(id+".chat"))),"HTTP failure leaves committed bytes untouched");
            ok(!value("status").contains("synthetic-private-error")&&!value("sendError").contains("synthetic-private-error"),"provider error body is not exposed");
            visibleSendError("HTTP500");shot(previews,"chat-send-error");
            mock.mode.set("hold");compose("主动停止后保留的输入");directSend(mock);ok(mock.reasoningOnly.await(2,TimeUnit.SECONDS),"reasoning arrives before body");
            waitFor(() -> ((JTextArea)field("reasoningText")).getText().contains("LIVE_REASONING_MARKER"),"reasoning streams visibly before answer");
            ui(() -> ok(((JScrollPane)field("reasoningScroll")).isVisible(),"thinking panel initially expanded during long reasoning"));
            mock.allowBody.countDown();ok(mock.partial.await(3,TimeUnit.SECONDS),"mock partial SSE reached client");
            final long liveAfter=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(850);
            waitFor(() -> {
                JTextArea text=(JTextArea)field("live");
                return System.nanoTime()>=liveAfter&&text!=null&&text.getText().contains("UNSAVED_PARTIAL_MARKER");
            },"800ms stream timer publishes partial body without leaving chat");
            ui(() -> {
                JTextArea text=(JTextArea)field("live");javax.swing.Timer refresh=(javax.swing.Timer)field("timer");
                ok((Boolean)field("networkBusy")&&"chat".equals(field("view")),"hold stream remains active on chat view after timer tick");
                ok(!((JScrollPane)field("reasoningScroll")).isVisible(),"first body automatically collapses thinking");
                ok(refresh!=null&&refresh.isRunning(),"stream refresh timer remains live after 800ms");
                ok(text.isShowing()||SwingUtilities.isDescendingFrom(text,panel),"stream text stays attached to active panel");
                ok(text.getText().contains("UNSAVED_PARTIAL_MARKER")&&!text.getText().contains("LIVE_REASONING_MARKER"),"live body visible after throttled timer, reasoning not mixed in");
            });
            click("展开思考");
            ui(() -> ok(((JTextArea)field("reasoningText")).getText().contains("LIVE_REASONING_MARKER")&&((JScrollPane)field("reasoningScroll")).isVisible(),"reasoning expands separately from body"));
            ui(() -> ok(((JTextArea)field("live")).getText().contains("UNSAVED_PARTIAL_MARKER"),"body remains visible while reasoning expanded"));
            click("收起思考");
            ui(() -> ok(!((JScrollPane)field("reasoningScroll")).isVisible(),"reasoning collapses without cancelling stream"));
            ok(mock.calls.get()==4,"timer and reasoning/body switches never send extra POSTs");
            shot(previews,"chat-live");
            long cancelStart=System.nanoTime();click("停止生成（可能仍计费）");ok(System.nanoTime()-cancelStart<TimeUnit.SECONDS.toNanos(1),"cancel returns promptly without blocking EDT on socket");mock.release.countDown();ok(mock.released.await(2,TimeUnit.SECONDS),"cancel mock handler exits");settled();
            ok(mock.calls.get()==4&&value("draft").equals("主动停止后保留的输入"),"stop preserves draft with no automatic resend");
            ok(java.util.Arrays.equals(committed,Files.readAllBytes(state.resolve("conversations").resolve(id+".chat"))),"cancel never persists assistant partial");
            menu("删除对话");view("delete");ok(store.load(id)!=null,"delete entry first opens confirmation");click("保留");ok(store.load(id)!=null,"delete cancellation preserves history");
            mock.mode.set("truncated");compose("断流后保留的输入");directSend(mock);settled();
            ok(mock.calls.get()==5&&value("draft").equals("断流后保留的输入"),"truncated SSE preserves draft without retry");
            ok(java.util.Arrays.equals(committed,Files.readAllBytes(state.resolve("conversations").resolve(id+".chat"))),"truncated SSE never commits partial round");
            visibleSendError("truncated SSE");
            click("继续草稿");edit("composer","离开应用后保留的草稿");ui(() -> panel.deactivate());
            ok(value("draft").equals("离开应用后保留的草稿"),"deactivate snapshots unsent composer text");
            ui(() -> {JButton send=button(panel,"发送");send.doClick(0);});ok(mock.calls.get()==5,"inactive controls never send");
            ui(() -> panel.activate());click("返回（保留草稿）");
            click("会话");view("home");ok(mock.calls.get()==5,"browsing history never sends");shot(previews,"chat-history");
            ui(() -> panel.close());worker=(ExecutorService)field("worker");ok(worker.awaitTermination(2,TimeUnit.SECONDS),"first UI worker terminated");
            ui(() -> {panel=new ChatPanel(state.toFile(),() -> exits.incrementAndGet(),() -> hidden.incrementAndGet());panel.setSize(1072,1232);panel.activate();});idle();
            click("合成测试会话  ·  2轮");ok(current().messages.size()==4,"reopened panel restores two completed rounds");ok(mock.calls.get()==5,"restart and read are offline");
            mock.mode.set("failure");menu("编辑后重新生成");view("compose");edit("composer","rewritten question");directSend(mock);settled();
            ok(store.load(id).messages.size()==4&&store.load(id).messages.get(2).content.equals("第二条测试消息"),"failed edit regeneration preserves original and subsequent history");
            mock.mode.set("success");click("继续草稿");directSend(mock);settled();
            ok(store.load(id).messages.size()==4&&store.load(id).messages.get(2).content.equals("rewritten question"),"successful edited regeneration replaces selected round atomically");
            click("上一条");click("上一条");menu("回滚到当前");view("rollback");click("取消回滚");ok(store.load(id).messages.size()==4,"cancel rollback leaves history untouched");
            menu("回滚到当前");click("确认回滚");ok(store.load(id).messages.size()==2,"assistant rollback keeps complete selected turn");
            click("上一条");menu("回滚到当前");click("确认回滚");ok(store.load(id).messages.isEmpty()&&value("draft").contains("第一条"),"user rollback preserves question as draft and only earlier complete turns");
            mock.mode.set("success");click("继续草稿");directSend(mock);settled();
            menu("删除对话");click("确认删除");ok(store.load(id)==null&&store.list().isEmpty(),"confirmed delete removes only selected local conversation");
            for(int slot=1;slot<=4;slot++)ok(Files.exists(state.resolve("provider-"+slot+".properties")),"conversation deletion keeps provider slot "+slot);
            ok(hidden.get()>0&&exits.get()==0,"navigation requests keyboard dismissal without leaving application");
            if(mock.failure.get()!=null)throw new AssertionError("localhost handler failure",mock.failure.get());
            if(!layoutFailures.isEmpty())throw new AssertionError("Layout acceptance failures: "+layoutFailures);
        }finally {
            try{if(panel!=null){ui(() -> panel.close());worker=(ExecutorService)field("worker");ok(worker.awaitTermination(2,TimeUnit.SECONDS),"final UI worker terminated");ui(() -> ok(field("timer")==null,"stream timer released"));}}
            finally{try{mock.close();}finally{Thread.setDefaultUncaughtExceptionHandler(old);}}
        }
        if(asynchronousFailure.get()!=null)throw new AssertionError("asynchronous exception",asynchronousFailure.get());
        System.out.println("ChatPanelTest: "+checks+" checks passed (synthetic, localhost only; not device keyboard acceptance)");
    }
}
