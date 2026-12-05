package com.slisea.chat;

import com.slisea.words.AiClient;
import com.slisea.words.AiSettings;
import com.slisea.words.ChatPreferences;
import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Ink-first chat. Disk/network work is serialized off the EDT; no polling service.
 * Only completed user/assistant pairs enter history. Drafts never leave the selected
 * endpoint unless the user presses Send. */
public final class ChatPanel extends JPanel {
    static float FONT_SCALE=1f;
    private final File directory;
    private final Runnable exit,hideKeyboard;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r -> {
        Thread t=new Thread(r,"inknest-chat-worker"); t.setDaemon(true); return t;
    });
    private final ExecutorService canceller=Executors.newSingleThreadExecutor(r -> {
        Thread t=new Thread(r,"inknest-chat-cancel");t.setDaemon(true);return t;
    });
    private ChatPreferences preferences=ChatPreferences.defaults();
    private volatile BrowserPlugin browser;
    private volatile String toolStatus="";
    private JTextArea defaultPromptField;
    private JCheckBox browserBox,skillBox,environmentBox;
    private ChatStore store;
    private List<ChatStore.Summary> conversations=new ArrayList<ChatStore.Summary>();
    private ChatStore.Conversation current;
    private AiSettings config=new AiSettings("","","");
    private boolean active,closed,busy,ready,networkBusy,reasoningExpanded,reasoningComplete;
    private String reasoningConversation="",selectedEffort="default";
    private int reasoningMessage=-1;
    private JTextArea reasoningText;
    private JScrollPane reasoningScroll;
    private JButton reasoningToggle;
    private volatile int generation;
    private volatile AiClient client;
    private String view="home",status="正在读取…",draft="",sendError="";
    private int slot=1,listPage,messageIndex,page,modelPage;
    private List<String> models=new ArrayList<String>();
    private JTextArea composer,promptField;
    private JTextField titleField,urlField,modelField;
    private JPasswordField keyField;
    private JCheckBox allowHttp;
    private final JPanel content=panel(new BorderLayout(0,10));
    private final JLabel footer=label("",8,false);
    private final Object streamLock=new Object();
    private final StringBuilder streamBody=new StringBuilder(),streamReasoning=new StringBuilder();
    private javax.swing.Timer timer;
    private JTextArea live;
    private JLabel streamStatus;
    private List<AiClient.Message> pendingMessages;
    private AiSettings pendingConfig;
    private ChatStore.Conversation pendingConversation;
    private ChatStore.Conversation unsaved;
    private int rewritePairIndex=-1,rollbackIndex=-1;
    private boolean bodyStarted;
    private JPopupMenu messageMenu;
    private boolean pendingRegeneration;

    public ChatPanel(File directory,Runnable exit) { this(directory,exit,() -> { }); }
    public ChatPanel(File directory,Runnable exit,Runnable hideKeyboard) {
        super(new BorderLayout(0,10)); this.directory=directory; this.exit=exit; this.hideKeyboard=hideKeyboard;
        setBackground(Color.WHITE); setBorder(BorderFactory.createEmptyBorder(12,22,12,22));
        add(content,BorderLayout.CENTER); add(footer,BorderLayout.SOUTH); render();
    }
    public void activate() { if(closed)return; active=true; if(!ready&&!busy)load(); else render(); }
    public void deactivate() { rememberDraft(); active=false; cancelNetwork(); }
    public void close() { if(closed)return;deactivate(); closed=true; worker.shutdown();canceller.shutdown(); }
    private File settingsFile() { return new File(directory,"provider-"+slot+".properties"); }
    private interface Task<T> { T run() throws Exception; }
    private <T> void io(Task<T> task,Consumer<T> done) {
        if(busy||closed)return; busy=true; render();
        worker.execute(() -> {
            T value=null; String error=null;
            try {value=task.run();} catch(Exception e) {error="本地操作失败；原记录保留，请检查存储或重开应用";}
            catch(LinkageError e) {error="设备运行库不兼容，操作未完成";}
            final T result=value; final String failure=error;
            SwingUtilities.invokeLater(() -> {
                busy=false; if(closed)return;
                if(failure!=null)status=failure; else done.accept(result);
                if(active)render();
            });
        });
    }
    private void load() {
        final File settings=settingsFile();
        io(() -> {store=new ChatStore(new File(directory,"conversations")); config=AiSettings.load(settings); preferences=ChatPreferences.load(new File(directory,"preferences.properties")); return store.summaries();}, result -> {
            conversations=result; ready=true; status="本地历史 · 点击发送才请求模型"; view="home";
        });
    }
    private static Font font(int size,boolean bold) {return new Font("SansSerif",bold?Font.BOLD:Font.PLAIN,Math.max(1,Math.round(size*FONT_SCALE)));}
    private static JPanel panel(LayoutManager layout) {JPanel p=new JPanel(layout);p.setBackground(Color.WHITE);return p;}
    private static JLabel label(String text,int size,boolean bold) {
        JLabel l=new JLabel(text);l.putClientProperty("html.disable",Boolean.TRUE);l.setFont(font(size,bold));l.setForeground(Color.BLACK);
        l.setBorder(BorderFactory.createEmptyBorder(5,0,5,0));return l;
    }
    private JTextArea text(String value,boolean editable) {
        JTextArea a=new JTextArea(value);a.setEditable(editable);a.setLineWrap(true);a.setWrapStyleWord(true);
        a.setFont(font(9,false));a.setBackground(Color.WHITE);a.setForeground(Color.BLACK);a.setBorder(BorderFactory.createEmptyBorder(8,6,8,6));return a;
    }
    private JButton button(String title,Runnable action) {
        JButton b=new JButton(title);b.putClientProperty("html.disable",Boolean.TRUE);b.setFont(font(9,true));b.setForeground(Color.BLACK);b.setBackground(Color.WHITE);b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(1,1,1,1,Color.BLACK),BorderFactory.createEmptyBorder(12,10,12,10)));
        b.setEnabled(!busy);b.addActionListener(e -> {if(active&&!busy)action.run();});return b;
    }
    private JButton primary(String title,Runnable action) {JButton b=button(title,action);b.setOpaque(true);b.setBackground(Color.BLACK);b.setForeground(Color.WHITE);return b;}
    private JPanel row() {return panel(new GridLayout(1,0,10,0));}
    private void rememberDraft() {if(composer!=null&&"compose".equals(view))draft=composer.getText();}
    private void show(String next) {rememberDraft();hideKeyboard.run();view=next;render();}
    private void render() {
        content.removeAll(); JPanel header=panel(new BorderLayout(10,0));
        header.add(label("墨巢 AI 聊天",13,true),BorderLayout.WEST);
        header.add(label("服务 "+slot+" · "+(config.model.isEmpty()?"尚未配置":shorten(config.model,22)),8,false),BorderLayout.EAST);
        header.setBorder(new MatteBorder(0,0,1,0,Color.BLACK));content.add(header,BorderLayout.NORTH);
        if(!ready) {
            JPanel p=panel(new BorderLayout());p.add(text("参考 RikkaHub 的 Kindle 原生聊天客户端。\n\n历史和API配置仅存本机私有目录。\n不运行Android，不在本机运行大模型。\n\n如历史损坏，不会静默清空或覆盖。",false),BorderLayout.CENTER);
            JPanel r=row();r.add(button("重新读取",() -> load()));r.add(button("返回应用",() -> {deactivate();exit.run();}));p.add(r,BorderLayout.SOUTH);content.add(p,BorderLayout.CENTER);
        } else if("home".equals(view))renderHome();
        else if("preferences".equals(view))renderPreferences();
        else if("new".equals(view))renderNew();
        else if("compose".equals(view))renderCompose();
        else if("config".equals(view))renderConfig();
        else if("models".equals(view))renderModels();
        else if("rollback".equals(view))renderRollback();
        else if("delete".equals(view))renderDelete();
        else if("rename".equals(view))renderRename();
        else renderChat();
        footer.setText(busy?"正在处理本地数据…":status);
        boolean notice=busy||status.startsWith("未完成")||status.startsWith("本地操作失败")||status.startsWith("设备")||status.startsWith("请")||status.startsWith("HTTP")||status.startsWith("配置格式")||status.startsWith("标题")||status.startsWith("单次")||status.startsWith("每个")||status.startsWith("当前有")||status.startsWith("先保存")||status.startsWith("回答或");
        if(notice){if(footer.getParent()!=this)add(footer,BorderLayout.SOUTH);}else remove(footer);
        revalidate();repaint();
    }
    private static String shorten(String value,int length) {return value.length()<=length?value:value.substring(0,length)+"…";}
    private void refreshHome() {
        rememberDraft();io(() -> store.summaries(),result -> {conversations=result;listPage=Math.min(listPage,Math.max(0,(result.size()-1)/6));view="home";status="历史保存在本机；AI回答请自行核实";});
    }
    private void renderHome() {
        JPanel p=panel(new BorderLayout(0,12));JPanel actions=row();
        actions.add(primary("＋ 新对话",() -> {titleField=field("");promptField=text(preferences.defaultPrompt,true);view="new";render();}));
        actions.add(button("服务与模型",() -> openConfig()));actions.add(button("插件 / Skill",() -> openPreferences()));p.add(actions,BorderLayout.NORTH);
        JPanel list=panel(new GridLayout(6,1,0,10));
        for(int i=listPage*6;i<Math.min(conversations.size(),listPage*6+6);i++) {
            final ChatStore.Summary c=conversations.get(i);
            list.add(button(shorten(c.title,24)+"  ·  "+c.messageCount/2+"轮",() -> {
                if(unsaved!=null&&!unsaved.id.equals(c.id)){status="当前有未保存回答，请先返回原对话重试保存";render();return;}
                io(() -> {ChatStore.Conversation loaded=store.load(c.id);if(loaded==null)throw new IOException("Conversation removed");return loaded;},result -> {if(current==null||!current.id.equals(result.id)){draft="";rewritePairIndex=-1;}current=result;sendError="";messageIndex=Math.max(0,result.messages.size()-1);page=0;view="chat";status="左右点正文翻页 · 历史不会自动上传";});
            }));
        }
        if(conversations.isEmpty())list.add(label("还没有对话，点击“新对话”开始",10,false));
        p.add(list,BorderLayout.CENTER);JPanel bottom=panel(new GridLayout(2,1,0,8));JPanel paging=row();
        JButton prev=button("上一页",() -> {listPage--;render();});prev.setEnabled(!busy&&listPage>0);paging.add(prev);
        paging.add(label((listPage+1)+" / "+Math.max(1,(conversations.size()+5)/6),9,false));
        JButton next=button("下一页",() -> {listPage++;render();});next.setEnabled(!busy&&(listPage+1)*6<conversations.size());paging.add(next);bottom.add(paging);
        bottom.add(button("返回应用",() -> {deactivate();exit.run();}));p.add(bottom,BorderLayout.SOUTH);content.add(p,BorderLayout.CENTER);
    }
    private JTextField field(String value) {JTextField f=new JTextField(value);f.setFont(font(9,false));f.setPreferredSize(new Dimension(600,58));return f;}
    private void renderNew() {
        JPanel p=panel(new BorderLayout(0,10));JPanel top=panel(new GridLayout(3,1,0,6));
        top.add(label("会话标题（可留空）",10,true));top.add(titleField);top.add(label("助手设定 / System Prompt（仅作用于本对话）",9,true));p.add(top,BorderLayout.NORTH);
        JScrollPane promptScroll=new JScrollPane(promptField);promptScroll.setPreferredSize(new Dimension(600,220));
        JPanel form=panel(new BorderLayout(0,10));form.add(top,BorderLayout.NORTH);form.add(promptScroll,BorderLayout.CENTER);
        JPanel r=row();r.add(button("返回",() -> show("home")));
        r.add(primary("创建对话",() -> {
            if(unsaved!=null){status="先保存现有回答，再创建对话";render();return;}
            final String title=titleField.getText().trim().isEmpty()?"新对话":titleField.getText().trim();final String prompt=promptField.getText();
            if(title.length()>80||prompt.length()>4000){status="标题最多80字，助手设定最多4000字";render();return;}
            hideKeyboard.run();io(() -> store.create(title,prompt),result -> {current=result;rewritePairIndex=-1;sendError="";draft="";composer=null;messageIndex=0;page=0;view="chat";status="输入问题，发送前会显示目标服务与发送范围";});
        }));form.add(r,BorderLayout.SOUTH);p.add(form,BorderLayout.NORTH);content.add(p,BorderLayout.CENTER);
    }
    private void renderChat() {
        if(current==null){view="home";renderHome();return;}
        JPanel p=panel(new BorderLayout(0,8));JPanel top=panel(new BorderLayout(8,0));top.add(label(shorten(current.title,26),11,true),BorderLayout.CENTER);
        JButton history=button("会话",() -> {cancelNetwork();refreshHome();});history.setEnabled(!busy&&!networkBusy&&unsaved==null);top.add(history,BorderLayout.EAST);p.add(top,BorderLayout.NORTH);
        JPanel reading=panel(new BorderLayout(0,6));
        if(networkBusy) {
            reading.add(reasoningPanel(),BorderLayout.NORTH);
            live=text("",false);reading.add(new JScrollPane(live),BorderLayout.CENTER);streamStatus=label("",8,false);reading.add(streamStatus,BorderLayout.SOUTH);updateStream();
        } else {
            ChatStore.Conversation shown=unsaved==null?current:unsaved;
            if(!shown.messages.isEmpty())messageIndex=Math.min(messageIndex,shown.messages.size()-1);
            String body=shown.messages.isEmpty()?"## 开始一段对话\n\n输入你的问题，点击发送。\n\n仅发送本对话的助手设定与完整历史，不读取书籍、单词记录或其他会话。\n\nAI可能产生错误，服务商可能收费。":shown.messages.get(messageIndex).content;
            JLabel position=label(shown.messages.isEmpty()?"新对话":("user".equals(shown.messages.get(messageIndex).role)?"你":"助手")+" · 消息 "+(messageIndex+1)+" / "+shown.messages.size(),8,true);
            JPanel readingHeader=panel(new BorderLayout(0,6));readingHeader.add(position,BorderLayout.NORTH);
            if(reasoningComplete&&current.id.equals(reasoningConversation)&&messageIndex==reasoningMessage)readingHeader.add(reasoningPanel(),BorderLayout.CENTER);
            reading.add(readingHeader,BorderLayout.NORTH);JLabel pages=label("左右轻点翻页",8,false);
            final RichMarkdownView[] reference=new RichMarkdownView[1];
            RichMarkdownView markdown=new RichMarkdownView(body,FONT_SCALE,page,n -> {page=n;if(reference[0]!=null)pages.setText("左右翻页 · "+(n+1)+" / "+reference[0].pageCount());});reference[0]=markdown;
            JPanel messageFooter=panel(new BorderLayout());messageFooter.add(pages,BorderLayout.CENTER);
            if(!shown.messages.isEmpty()&&unsaved==null){final JButton settings=button("⋯",() -> {});settings.setName("message-settings");settings.setFont(font(8,true));settings.setBorder(BorderFactory.createEmptyBorder(3,14,3,14));
                settings.addActionListener(e -> {if(active&&!busy&&!networkBusy)openMessageMenu(settings);});messageFooter.add(settings,BorderLayout.EAST);}
            if(!sendError.isEmpty()) {
                reading.add(label("发送未完成 · 草稿已保留",11,true),BorderLayout.NORTH);
                reading.add(text(sendError+"\n\n旧对话未改变。点击下方“继续草稿”可修改后重新发送；不会自动重试。",false),BorderLayout.CENTER);
            } else reading.add(markdown,BorderLayout.CENTER);
            reading.add(messageFooter,BorderLayout.SOUTH);
            if(toolStatus.startsWith("插件失败：")){JPanel notice=panel(new BorderLayout());notice.add(label(toolStatus,7,false),BorderLayout.NORTH);notice.add(messageFooter,BorderLayout.SOUTH);reading.add(notice,BorderLayout.SOUTH);}
        }
        p.add(reading,BorderLayout.CENTER);
        JPanel bottom=panel(new BorderLayout(0,8));
        if(networkBusy)bottom.add(primary("停止生成（可能仍计费）",() -> {cancelNetwork();status="已停止；未保存部分输出，输入保留可重试";render();}),BorderLayout.SOUTH);
        else if(unsaved!=null)bottom.add(primary("回答未落盘 · 重试保存",() -> saveAnswer(unsaved)),BorderLayout.SOUTH);
        else {
            JPanel controls=row();JButton prev=button("上一条",() -> {rememberDraft();messageIndex--;page=0;render();});prev.setEnabled(!busy&&messageIndex>0);controls.add(prev);
            JButton next=button("下一条",() -> {rememberDraft();messageIndex++;page=0;render();});next.setEnabled(!busy&&messageIndex+1<current.messages.size());controls.add(next);
            bottom.add(controls,BorderLayout.NORTH);
            JPanel actions=row();actions.add(button("服务 / 模型",() -> openConfig()));actions.add(primary(draft.isEmpty()?"编写消息":"继续草稿",() -> {composer=text(draft,true);composer.setName("chat-composer");view="compose";render();}));bottom.add(actions,BorderLayout.SOUTH);
        }
        bottom.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(1,0,0,0,Color.BLACK),BorderFactory.createEmptyBorder(10,0,0,0)));p.add(bottom,BorderLayout.SOUTH);content.add(p,BorderLayout.CENTER);
    }
    private void openMessageMenu(JButton anchor) {
        final int at=messageIndex;messageMenu=new JPopupMenu();messageMenu.setBackground(Color.WHITE);
        menuItem("重新生成",() -> beginRewrite(at,false));
        menuItem("编辑后重新生成",() -> beginRewrite(at,true));
        menuItem("回滚到当前",() -> {rollbackIndex=at;view="rollback";render();});
        menuItem("重命名对话",() -> {titleField=field(current.title);view="rename";render();});
        menuItem("删除对话",() -> show("delete"));
        if(anchor.isShowing())messageMenu.show(anchor,Math.min(0,anchor.getWidth()-Math.round(160*FONT_SCALE)), -messageMenu.getPreferredSize().height);
    }
    private void menuItem(String title,Runnable action){JMenuItem item=new JMenuItem(title);item.putClientProperty("html.disable",Boolean.TRUE);item.setFont(font(9,false));item.setBackground(Color.WHITE);item.setForeground(Color.BLACK);item.setBorder(BorderFactory.createEmptyBorder(12,16,12,16));item.addActionListener(e -> {if(active&&!busy&&!networkBusy){messageMenu.setVisible(false);action.run();}});messageMenu.add(item);}
    private void beginRewrite(int at,boolean edit) {
        if(at<0||at>=current.messages.size())return;
        rewritePairIndex=at-(at%2);draft=current.messages.get(rewritePairIndex).content;composer=null;
        if(edit){composer=text(draft,true);composer.setName("chat-composer");view="compose";status="成功后替换该轮及之后历史；失败保留原记录";render();}
        else prepare(false);
    }
    private void renderRollback() {
        int keep=rollbackIndex%2==1?rollbackIndex+1:rollbackIndex;
        JPanel p=panel(new BorderLayout());p.add(text("回滚到消息 "+(rollbackIndex+1)+"？\n\n将移除 "+(current.messages.size()-keep)+" 条已保存消息。"+(rollbackIndex%2==0?"当前提问恢复为可编辑草稿，此前完整对话保留。":"保留到当前回答为止。")+"\n\n此操作不会请求模型。",false),BorderLayout.CENTER);
        JPanel actions=row();actions.add(button("取消回滚",() -> show("chat")));actions.add(primary("确认回滚",() -> {
            final String restored=rollbackIndex%2==0?current.messages.get(rollbackIndex).content:"";
            final ChatStore.Conversation next=current.withMessages(new ArrayList<AiClient.Message>(current.messages.subList(0,keep)));
            io(() -> store.save(next),saved -> {current=saved;draft=restored;composer=null;rewritePairIndex=-1;reasoningComplete=false;sendError="";messageIndex=Math.max(0,keep-1);page=0;view="chat";status="";});
        }));p.add(actions,BorderLayout.SOUTH);content.add(p,BorderLayout.CENTER);
    }
    private void renderCompose() {
        JPanel p=panel(new BorderLayout(0,10));JPanel form=panel(new BorderLayout(0,10));
        form.add(label("编写消息 · 回车换行，不会直接发送",10,true),BorderLayout.NORTH);
        JScrollPane input=new JScrollPane(composer);input.setPreferredSize(new Dimension(600,250));form.add(input,BorderLayout.CENTER);
        JPanel controls=row();controls.add(button("返回（保留草稿）",() -> show("chat")));controls.add(primary("发送",() -> prepare(false)));
        JPanel below=panel(new BorderLayout(0,8));below.add(controls,BorderLayout.NORTH);
        String host="未配置";try{host=new java.net.URI(config.baseUrl).getHost();}catch(Exception ignored) { }
        below.add(label("发送至 "+shorten(host==null?"未配置":host,28)+" · 含本会话历史 · 可能计费"+(config.insecure()?" · HTTP明文":""),7,false),BorderLayout.SOUTH);
        form.add(below,BorderLayout.SOUTH);
        p.add(form,BorderLayout.NORTH);content.add(p,BorderLayout.CENTER);
    }
    private void renderRename() {
        JPanel p=panel(new BorderLayout(0,12));JPanel top=panel(new GridLayout(2,1));top.add(label("重命名当前会话",11,true));top.add(titleField);p.add(top,BorderLayout.NORTH);
        p.add(text("助手设定：\n"+current.prompt+"\n\n重新生成只替换最后一轮回答；成功且保存后才替换，失败保留旧答案。\n\n删除会移除本机会话，不代表安全擦除或删除服务商记录。",false),BorderLayout.CENTER);
        JPanel actions=panel(new GridLayout(2,2,10,10));actions.add(button("返回对话",() -> show("chat")));
        actions.add(button("保存标题",() -> {String title=titleField.getText().trim();if(title.isEmpty()||title.length()>80){status="标题需1至80字";render();return;}io(() -> store.save(current.withTitle(title)),result -> {current=result;sendError="";view="chat";status="标题已保存";});}));
        JButton regenerate=button("重新生成末轮",() -> prepare(true));regenerate.setEnabled(!busy&&!current.messages.isEmpty());actions.add(regenerate);
        actions.add(button("删除此会话",() -> show("delete")));p.add(actions,BorderLayout.SOUTH);content.add(p,BorderLayout.CENTER);
    }
    private void renderDelete() {
        JPanel p=panel(new BorderLayout());p.add(text("确认删除“"+current.title+"”？\n\n将永久移除本机的 "+current.messages.size()+" 条消息。\n不会删除其他会话，也不影响服务商保留的记录。",false),BorderLayout.CENTER);
        JPanel r=row();r.add(button("保留",() -> show("chat")));r.add(button("确认删除",() -> {final String id=current.id;io(() -> {store.delete(id);return store.summaries();},result -> {current=null;draft="";composer=null;conversations=result;listPage=0;view="home";status="本机会话已删除";});}));p.add(r,BorderLayout.SOUTH);content.add(p,BorderLayout.CENTER);
    }
    private void prepare(boolean regenerate) {
        rememberDraft();if(networkBusy||busy||current==null||unsaved!=null)return;
        if(!config.configured()){status="请先配置当前服务与模型";openConfig();return;}
        List<AiClient.Message> history=new ArrayList<AiClient.Message>(rewritePairIndex>=0?current.messages.subList(0,rewritePairIndex):current.messages);
        if(regenerate) {if(history.size()<2)return;history.remove(history.size()-1);}
        else {if(draft.trim().isEmpty()){status="请输入问题";render();return;}if(draft.length()>16000){status="单次输入最多16000字";render();return;}history.add(new AiClient.Message("user",draft));}
        if(history.size()>79){status="每个会话最多40轮，请新建对话";render();return;}
        pendingMessages=history;pendingConfig=config;pendingConversation=current;pendingRegeneration=regenerate;hideKeyboard.run();startRequest();
    }
    private void startRequest() {
        final List<AiClient.Message> history=new ArrayList<AiClient.Message>(pendingMessages);
        final ChatStore.Conversation original=pendingConversation;final AiSettings selected=pendingConfig;final boolean regenerate=pendingRegeneration;
        final ChatPreferences enabled=preferences;
        final List<AiClient.Message> request=new ArrayList<AiClient.Message>();String system=enabled.systemPrompt(original.prompt,new java.util.Date(),java.util.TimeZone.getDefault());if(!system.trim().isEmpty())request.add(new AiClient.Message("system",system));request.addAll(history);
        synchronized(streamLock){streamBody.setLength(0);streamReasoning.setLength(0);}reasoningExpanded=true;bodyStarted=false;reasoningComplete=false;reasoningConversation=original.id;reasoningMessage=-1;sendError="";view="chat";status="生成中 · 完整回答才保存";
        final BrowserPlugin plugin=enabled.browserEnabled?new BrowserPlugin():null;browser=plugin;toolStatus="";
        runNetwork(c -> {
            AiClient.Listener listener=new AiClient.Listener(){
                public void onRoundStart(int round){
                    synchronized(streamLock){if(c!=client)return;streamReasoning.setLength(0);streamBody.setLength(0);}
                    SwingUtilities.invokeLater(() -> {if(c!=client)return;reasoningExpanded=true;bodyStarted=false;if(reasoningScroll!=null){reasoningScroll.setVisible(true);((JComponent)reasoningScroll.getParent()).revalidate();}updateStream();});
                }
                public void onDelta(String reasoning,String body){synchronized(streamLock){if(c!=client)return;streamReasoning.append(reasoning);streamBody.append(body);}}
            };
            String completed;
            if(plugin==null)completed=c.chatStreaming(selected,request,listener);
            else completed=c.chatWithTools(selected,request,listener,(name,arguments) -> {
                toolStatus="插件正在执行："+name;
                String result;
                try {
                    if("browser_search".equals(name))result=plugin.search(ChatPreferences.argument(arguments,"query"));
                    else if("browser_read".equals(name))result=plugin.read(ChatPreferences.argument(arguments,"url"));
                    else throw new IOException("不允许的插件工具");
                } catch(IOException failed) {toolStatus="插件失败："+failed.getMessage();throw new AiClient.ToolUnavailableException();}
                toolStatus="插件结果已返回模型 · "+name;return result;
            });
            return new AiClient.Message("assistant",completed,c.completedReplay());
        },answer -> {
            history.add((AiClient.Message)answer);
            unsaved=original.withMessages(history);messageIndex=history.size()-1;page=0;
            reasoningComplete=true;reasoningMessage=messageIndex;
            if(!regenerate)draft="";composer=null;saveAnswer(unsaved);
        });
        timer=new javax.swing.Timer(800,e -> {if(active&&networkBusy)updateStream();});timer.start();
    }
    private void saveAnswer(final ChatStore.Conversation answer) {
        status="完整回答已接收，正在保存…";
        io(() -> store.save(answer),result -> {current=result;rewritePairIndex=-1;sendError="";unsaved=null;view="chat";status="已保存 · 含完整协议重放记录";});
    }
    private interface NetworkTask {Object run(AiClient c) throws IOException;}
    private void runNetwork(NetworkTask task,Consumer<Object> done) {
        if(networkBusy||closed)return;final int version=++generation;final AiClient requestClient=new AiClient();client=requestClient;networkBusy=true;render();
        worker.execute(() -> {
            Object value=null;String error=null;
            try{value=task.run(requestClient);}catch(IOException e){error=e.getMessage();}catch(RuntimeException e){error="请求处理失败，旧记录保留";}catch(LinkageError e){error="设备网络运行库不兼容（"+e.getClass().getSimpleName()+"）；请安装隔离类名的修正版";}
            final Object result=value;final String failure=error;
            SwingUtilities.invokeLater(() -> {
                if(closed||!active||version!=generation)return;
                if(streamBody.length()>0&&!bodyStarted){bodyStarted=true;reasoningExpanded=false;}
                networkBusy=false;client=null;stopTimer();
                if(failure!=null){status="未完成："+failure;if("chat".equals(view))sendError=status;}
                else {try {done.accept(result);}catch(RuntimeException invalid){status="回答或会话超出保存限制，旧记录保留；请新建对话";}}
                render();
            });
        });
    }
    private void cancelNetwork() {
        BrowserPlugin runningBrowser=browser;browser=null;if(runningBrowser!=null)runningBrowser.cancel();
        generation++;AiClient previous=client;client=null;if(previous!=null&&!closed)canceller.execute(() -> previous.cancel());networkBusy=false;stopTimer();
    }
    private void stopTimer() {if(timer!=null){timer.stop();timer=null;}}
    private JPanel reasoningPanel() {
        JPanel box=panel(new BorderLayout(0,4));
        reasoningText=text("",false);reasoningScroll=new JScrollPane(reasoningText);
        reasoningScroll.setPreferredSize(new Dimension(600,220));reasoningScroll.setVisible(reasoningExpanded);
        reasoningToggle=button(reasoningExpanded?"收起思考":"展开思考",() -> {
            reasoningExpanded=!reasoningExpanded;reasoningScroll.setVisible(reasoningExpanded);
            updateReasoning();box.revalidate();box.repaint();
        });
        box.add(reasoningToggle,BorderLayout.NORTH);box.add(reasoningScroll,BorderLayout.CENTER);updateReasoning();return box;
    }
    private void updateReasoning() {
        synchronized(streamLock) {
            if(reasoningToggle==null)return;
            reasoningToggle.setText(reasoningExpanded?"收起思考":"展开思考");
            if(reasoningText!=null) {
                String value=streamReasoning.length()==0?(reasoningComplete?"此服务未返回可展示的思考内容。":"等待服务返回思考字段；服务可能不提供。") : streamReasoning.toString();
                if(!value.equals(reasoningText.getText())){reasoningText.setText(value);if(networkBusy)reasoningText.setCaretPosition(reasoningText.getDocument().getLength());}
            }
        }
    }
    private void updateStream() {
        if(live==null)return;
        synchronized(streamLock) {
            if(!bodyStarted&&streamBody.length()>0){bodyStarted=true;reasoningExpanded=false;if(reasoningScroll!=null){reasoningScroll.setVisible(false);((JComponent)reasoningScroll.getParent()).revalidate();}}
            String body=streamBody.length()==0?"等待正文输出…":streamBody.toString();
            if(!body.equals(live.getText())){live.setText(body);live.setCaretPosition(live.getDocument().getLength());}
            if(streamStatus!=null)streamStatus.setText(toolStatus.isEmpty()?"正文 "+streamBody.length()+" 字 · 思考 "+streamReasoning.length()+" 字":toolStatus);
        }
        updateReasoning();
    }
    private void openPreferences() {
        defaultPromptField=text(preferences.defaultPrompt,true);
        browserBox=option("浏览器插件：允许模型搜索、读取公开网页",preferences.browserEnabled);
        skillBox=option("上网搜索 Skill：检索策略与来源引用",preferences.searchSkillEnabled);
        environmentBox=option("Session环境：设备类型、时间和时区",preferences.environmentEnabled);
        view="preferences";status="";render();
    }
    private JCheckBox option(String title,boolean enabled){JCheckBox b=new JCheckBox(title,enabled);b.setBackground(Color.WHITE);b.setFont(font(8,false));return b;}
    private void renderPreferences() {
        JPanel p=panel(new BorderLayout(0,8));JPanel upper=panel(new BorderLayout(0,8));JPanel controls=row();
        controls.add(button("返回",() -> show("home")));
        controls.add(primary("保存设置",() -> {
            try{final ChatPreferences next=new ChatPreferences(defaultPromptField.getText(),browserBox.isSelected(),skillBox.isSelected(),environmentBox.isSelected());
                hideKeyboard.run();io(() -> {next.save(new File(directory,"preferences.properties"));return next;},value -> {preferences=value;view="home";status="";});
            }catch(IllegalArgumentException invalid){status="请将默认提示词限制在4000字以内";render();}
        }));upper.add(controls,BorderLayout.NORTH);
        JPanel flags=panel(new GridLayout(3,1));flags.add(browserBox);flags.add(skillBox);flags.add(environmentBox);upper.add(flags,BorderLayout.CENTER);upper.add(label("默认提示词（仅新会话采用）",9,true),BorderLayout.SOUTH);p.add(upper,BorderLayout.NORTH);
        JPanel body=panel(new BorderLayout(0,8));JScrollPane input=new JScrollPane(defaultPromptField);input.setPreferredSize(new Dimension(600,240));body.add(input,BorderLayout.NORTH);
        body.add(text("插件默认关闭。开启后，发送消息允许模型按需查询公开网络；查询词/URL会发送给搜索站点与目标网站，结果回传当前模型。最多3轮、6次工具调用，不自动绕过验证。\n\nSkill是声明式提示规则，不执行任意代码。首批仅内置 browser / web-search v1，不提供第三方安装或Shell。网页属于不可信资料。\n\n环境只含平台、设备时钟和时区，不含密钥/IP/序列号。当前设备时区："+java.util.TimeZone.getDefault().getID()+"。设备时钟不准会影响注入时间。",false),BorderLayout.CENTER);p.add(body,BorderLayout.CENTER);content.add(p,BorderLayout.CENTER);
    }
    private void openConfig() {
        final File file=settingsFile();io(() -> AiSettings.load(file),settings -> {config=settings;configFields();view="config";status="";});
    }
    private void configFields() {
        selectedEffort=config.reasoningEffort;
        urlField=field(config.baseUrl);modelField=field(config.model);keyField=new JPasswordField(config.apiKey);keyField.setFont(font(9,false));
        for(JTextField field:new JTextField[]{urlField,keyField,modelField}){field.setMinimumSize(new Dimension(0,48));field.setPreferredSize(new Dimension(600,60));field.addActionListener(e -> saveConfig());}
        allowHttp=new JCheckBox("允许HTTP明文（仅可信网络）");allowHttp.setBackground(Color.WHITE);allowHttp.setFont(font(8,false));
    }
    private AiSettings readConfig() {
        try {
            AiSettings value=new AiSettings(urlField.getText(),new String(keyField.getPassword()),modelField.getText(),selectedEffort);
            if(value.insecure()&&!allowHttp.isSelected()){status="请确认HTTP明文风险后再操作";return null;}return value;
        } catch(IllegalArgumentException invalid) {status="地址、密钥或模型格式不正确";return null;}
    }
    private static final class WidthPanel extends JPanel implements Scrollable {
        WidthPanel(LayoutManager layout){super(layout);setBackground(Color.WHITE);}
        public Dimension getPreferredScrollableViewportSize(){return new Dimension(800,700);}
        public int getScrollableUnitIncrement(Rectangle r,int orientation,int direction){return 40;}
        public int getScrollableBlockIncrement(Rectangle r,int orientation,int direction){return Math.max(40,r.height-40);}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return false;}
    }
    private JScrollPane fittedScroll(Component component){JScrollPane pane=new JScrollPane(component);pane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);pane.setMinimumSize(new Dimension(0,0));return pane;}
    private void saveConfig() {
        if(!active||busy||networkBusy)return;AiSettings settings=readConfig();if(settings==null){render();return;}
        final File file=settingsFile();hideKeyboard.run();io(() -> {settings.save(file);return settings;},result -> {config=result;status="配置已保存 · 请求档位 "+config.reasoningEffort;});
    }
    private void renderConfig() {
        JPanel p=panel(new BorderLayout(0,10));JPanel top=panel(new BorderLayout(0,8));top.add(label("服务槽位（切换前请保存）",10,true),BorderLayout.NORTH);JPanel slots=row();
        for(int i=1;i<=4;i++){final int n=i;JButton b=button((slot==i?"● ":"")+i,() -> {slot=n;openConfig();});b.setEnabled(!busy&&!networkBusy);slots.add(b);}top.add(slots,BorderLayout.SOUTH);p.add(top,BorderLayout.NORTH);
        JPanel form=panel(new GridLayout(9,1,0,4));form.add(label("API根地址（如 https://host/v1，不自动补/v1）",8,true));form.add(urlField);
        form.add(label("API Key（遮蔽 · 独立于单词应用）",8,true));form.add(keyField);form.add(label("模型ID（可手填）",8,true));form.add(modelField);form.add(allowHttp);
        form.add(label("仅存私有目录，权限保护不是加密。",8,false));form.add(label("获取模型会发送密钥；无后台请求。",8,false));
        JPanel effort=panel(new BorderLayout(0,4));effort.add(label("思考档位（仅支持 reasoning_effort 的模型）",8,true),BorderLayout.NORTH);
        JPanel choices=panel(new GridLayout(2,3,8,6));String[] values={"default","low","medium","high","xhigh","max"},names={"默认","低","中","高","超高","Max"};ButtonGroup effortGroup=new ButtonGroup();
        for(int i=0;i<values.length;i++){final String value=values[i];JRadioButton option=new JRadioButton(names[i],value.equals(selectedEffort));option.setFont(font(9,false));option.setBackground(Color.WHITE);option.setEnabled(!busy&&!networkBusy);option.addActionListener(e -> selectedEffort=value);effortGroup.add(option);choices.add(option);}
        effort.add(choices,BorderLayout.CENTER);effort.add(label("DeepSeek：中/高/超高均映射high；Max独立。",7,false),BorderLayout.SOUTH);
        JPanel formWrap=new WidthPanel(new BorderLayout(0,8));formWrap.add(effort,BorderLayout.NORTH);formWrap.add(form,BorderLayout.CENTER);p.add(fittedScroll(formWrap),BorderLayout.CENTER);
        JPanel r=row();r.add(button("返回",() -> {cancelNetwork();view=current==null?"home":"chat";render();}));
        JButton fetch=button("获取模型",() -> {AiSettings settings=readConfig();if(settings==null){render();return;}models.clear();modelPage=0;view="models";status="正在请求当前填写的服务…";runNetwork(c -> c.listModels(settings),result -> {models=(List<String>)result;status="选择模型后仍需保存设置";});});fetch.setEnabled(!busy&&!networkBusy);r.add(fetch);
        JButton save=primary("保存",() -> saveConfig());save.setEnabled(!busy&&!networkBusy);r.add(save);top.add(r,BorderLayout.CENTER);content.add(p,BorderLayout.CENTER);
    }
    private void renderModels() {
        JPanel p=panel(new BorderLayout(0,10));p.add(label("模型列表 · 选择一个",11,true),BorderLayout.NORTH);JPanel list=panel(new GridLayout(7,1,0,6));
        for(int i=modelPage*7;i<Math.min(models.size(),modelPage*7+7);i++){final String name=models.get(i);list.add(button(shorten(name,42),() -> {modelField.setText(name);view="config";status="模型已选中，点击保存生效";render();}));}
        if(models.isEmpty())list.add(label(networkBusy?"读取中…":"无可用列表，可返回手填模型",9,false));p.add(list,BorderLayout.CENTER);JPanel r=row();
        r.add(button(networkBusy?"取消请求":"返回设置",() -> {cancelNetwork();view="config";render();}));
        JButton prev=button("上一页",() -> {modelPage--;render();});prev.setEnabled(!busy&&!networkBusy&&modelPage>0);r.add(prev);
        JButton next=button("下一页",() -> {modelPage++;render();});next.setEnabled(!busy&&!networkBusy&&(modelPage+1)*7<models.size());r.add(next);p.add(r,BorderLayout.SOUTH);content.add(p,BorderLayout.CENTER);
    }
}
