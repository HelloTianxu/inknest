package com.slisea.words;

import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/** Offline reader UI. All disk operations are serialized off the UI thread. */
public final class WordsPanel extends JPanel {
    static float FONT_SCALE=1f; // Desktop test can emulate the Kindle point-to-pixel ratio.
    private static Font font(int style,int size) {return new Font("SansSerif",style,Math.round(size*FONT_SCALE));}
    private final File dataDir,stateFile;
    private final Runnable exit;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r -> { Thread t=new Thread(r,"inknest-words-io"); t.setDaemon(true); return t; });
    private WordDictionary dictionary;
    private LearningStore store;
    private final File aiFile;
    private EnhancementStore enhancements;
    private AiSettings aiSettings=new AiSettings("","","");
    private EnhancementStore.Entry savedEnhancement,draftEnhancement;
    private final List<String> enhancedPages=new ArrayList<String>();
    private int enhancedPage,modelPage;
    private boolean showingDraft,netBusy,aiLoaded;
    private AiClient netClient;
    private volatile int netToken;
    private String aiStatus="",selectedModel="";
    private List<String> models=new ArrayList<String>();
    private JTextField apiUrl,modelInput;
    private JPasswordField apiKey;
    private JCheckBox allowHttp;
    private AiSettings pendingRequest;
    private Runnable confirmedRequest;
    private final Object streamLock=new Object();
    private final StringBuilder streamReasoning=new StringBuilder(),streamBody=new StringBuilder();
    private boolean streamDirty,streamView,showReasoning,streamTabChosen;
    private javax.swing.Timer streamTimer;
    private JTextArea liveText;
    private JLabel liveStatus;
    private long streamStarted;
    private boolean active,closed,busy,ready,revealed;
    private int token,page,index,listPage;
    private String view="home",mode="",current="",display="",body="",status="正在读取离线词库…";
    private List<String> queue=new ArrayList<String>(),daily=new ArrayList<String>(),saved=new ArrayList<String>(),due=new ArrayList<String>();
    private int learned,done,goal=10,total;
    private boolean currentSaved;
    private long nextDue;
    private final JPanel center=new JPanel(new BorderLayout(0,8));
    private final JLabel footer=label("",8,false);
    private final JPanel bottomBar=panel(new BorderLayout(0,4));
    private final List<String> pages=new ArrayList<String>();
    private interface Work { void run() throws Exception; }
    public WordsPanel(File dataDir,File stateFile,Runnable exit) {
        this(dataDir,stateFile,new File(stateFile.getAbsoluteFile().getParentFile(),"ai-test.properties"),exit);
    }
    public WordsPanel(File dataDir,File stateFile,File aiFile,Runnable exit) {
        super(new BorderLayout(0,10)); this.dataDir=dataDir; this.stateFile=stateFile; this.aiFile=aiFile; this.exit=exit;
        setBackground(Color.WHITE); setBorder(BorderFactory.createEmptyBorder(12,22,12,22));
        center.setBackground(Color.WHITE); add(center,BorderLayout.CENTER); add(bottomBar,BorderLayout.SOUTH);
        render();
    }
    public void activate() { if(closed) return; active=true; if(!ready&&!busy) initialize(); else if(ready&&!busy) home(); }
    public void deactivate() { active=false; token++; cancelNetwork(); }
    private void cancelNetwork() {netToken++;if(netClient!=null)netClient.cancel();netClient=null;netBusy=false;if(streamTimer!=null){streamTimer.stop();streamTimer=null;}}
    public void close() { deactivate(); closed=true; worker.shutdown(); }
    private void initialize() {
        submit(() -> { dictionary=new WordDictionary(dataDir); File parent=stateFile.getAbsoluteFile().getParentFile(); if(!parent.getCanonicalFile().equals(parent.getAbsoluteFile())) throw new IOException("学习目录含符号链接"); if(!parent.isDirectory()&&!parent.mkdirs()) throw new IOException("无法创建学习目录"); store=new LearningStore(stateFile); enhancements=new EnhancementStore(new File(parent,"enhancements")); refreshCounts(); ready=true; },() -> { view="home"; status="离线词库已就绪"; });
    }
    private void submit(final Work work,final Runnable after) {
        if(busy||closed) return;
        busy=true; final int version=token; render();
        worker.execute(() -> {
            String error=null;
            try { work.run(); } catch(Exception e) { error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage(); }
            catch(LinkageError e) { error="设备运行库不兼容："+e.getClass().getSimpleName(); }
            final String failure=error;
            SwingUtilities.invokeLater(() -> {
                busy=false; if(closed) return;
                if(failure!=null) { status="未完成："+failure; if(ready) {view="home";pages.clear();revealed=false;} }
                else if(version==token&&active) after.run();
                else if(ready) view="home";
                if(active) render();
            });
        });
    }
    private void refreshCounts() throws IOException {
        long now=System.currentTimeMillis();
        daily=presentWords(store.dailyWords(dictionary.words(),now)); saved=presentWords(store.savedWords()); due=presentWords(store.dueWords(now));
        learned=store.learnedCount(); done=store.dailyCompleted(now); goal=store.dailyGoal(); total=dictionary.size();
    }
    private void home() { submit(() -> refreshCounts(),() -> {view="home";status="先回忆，再揭晓；按真实记忆程度反馈";}); }
    private List<String> presentWords(List<String> input) {
        List<String> result=new ArrayList<String>();for(String key:input) if(dictionary.display(key)!=null)result.add(key);return result;
    }
    private static JLabel label(String s,int size,boolean bold) {
        JLabel l=new JLabel(s); l.putClientProperty("html.disable",Boolean.TRUE); l.setFont(font(bold?Font.BOLD:Font.PLAIN,size)); l.setForeground(Color.BLACK);
        l.setBorder(BorderFactory.createEmptyBorder(4,0,4,0)); return l;
    }
    private static JPanel panel(LayoutManager l) { JPanel p=new JPanel(l);p.setBackground(Color.WHITE);return p; }
    private JButton button(String s,Runnable action) {
        JButton b=new JButton(s); b.setFont(font(Font.BOLD,9));b.setBackground(Color.WHITE);b.setForeground(Color.BLACK);b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(2,2,2,2,Color.BLACK),BorderFactory.createEmptyBorder(8,10,8,10)));
        b.setEnabled(!busy);b.addActionListener(e -> {if(active&&!busy) {if(netBusy){cancelNetwork();aiStatus="已取消请求，未保存结果";} action.run();}});return b;
    }
    private JButton navButton(String text,Runnable action,boolean primary) {
        JButton b=button(text,action);b.setFont(font(Font.BOLD,9));
        b.setBorder(BorderFactory.createEmptyBorder(12,10,12,10));
        b.setOpaque(true);b.setBackground(primary?Color.BLACK:new Color(238,238,238));b.setForeground(primary?Color.WHITE:Color.BLACK);return b;
    }
    private JPanel separated(JPanel content) {
        content.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(2,0,0,0,Color.BLACK),BorderFactory.createEmptyBorder(12,0,0,0)));return content;
    }
    private JPanel buttons() { return panel(new GridLayout(1,0,10,0)); }
    private void render() {
        center.removeAll();
        JPanel top=panel(new BorderLayout(0,6));
        JLabel title=label("AI单词学习器",13,true);top.add(title,BorderLayout.WEST);
        top.add(label("左右翻页 · 学以致用",8,false),BorderLayout.EAST);
        JPanel nav=buttons();nav.add(navButton("返回应用",() -> {deactivate();exit.run();},false));
        if(ready) {nav.add(navButton("学习首页",() -> home(),true));nav.add(navButton("学习设置",() -> {view="settings";render();},false));}
        bottomBar.removeAll();bottomBar.setVisible(!view.equals("enhance"));
        if(!view.equals("enhance"))bottomBar.add(separated(nav),BorderLayout.SOUTH);
        top.setBorder(BorderFactory.createMatteBorder(0,0,1,0,Color.BLACK));
        center.add(top,BorderLayout.NORTH);
        if(!ready) {
            JTextArea text=text("离线 GPT-4 单词解析\n\n首次打开会读取词库索引和学习记录。\n内容来自 Ceelog / DictionaryByGPT4。\n\n如词库缺失或存档损坏，原文件会保留，不会静默重置。");
            JPanel p=panel(new BorderLayout());p.add(text,BorderLayout.CENTER);p.add(button("重新读取",() -> initialize()),BorderLayout.SOUTH);center.add(p,BorderLayout.CENTER);
        } else if(view.equals("home")) renderHome();
        else if(view.equals("study")) renderStudy();
        else if(view.equals("saved")||view.equals("search")) renderList();
        else if(view.equals("enhance")) renderEnhance();
        else if(view.equals("ai-config")) renderAiConfig();
        else if(view.equals("models")) renderModels();
        else if(view.equals("ai-confirm")) renderAiConfirm();
        else renderSettings();
        footer.setText(busy?"正在处理，请稍候…":status);
        if((!view.equals("study")&&!view.equals("enhance")&&!view.equals("home")) || busy || status.startsWith("未完成")) bottomBar.add(footer,BorderLayout.NORTH);
        revalidate();repaint();
    }
    private JTextArea text(String s) {
        JTextArea a=new JTextArea(s);a.setEditable(false);a.setLineWrap(true);a.setWrapStyleWord(true);a.setForeground(Color.BLACK);a.setBackground(Color.WHITE);
        a.setFont(font(Font.PLAIN,9));a.setBorder(BorderFactory.createEmptyBorder(8,4,4,4));return a;
    }
    private JButton tile(String title,String metric,String subtitle,Runnable action,boolean dark) {
        JButton b=button(title,action);b.setLayout(new BorderLayout(0,10));b.setText("");b.setActionCommand(title);
        b.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(2,2,2,2,Color.BLACK),BorderFactory.createEmptyBorder(26,24,24,24)));
        Color foreground=dark?Color.WHITE:Color.BLACK;b.setBackground(dark?Color.BLACK:Color.WHITE);b.setOpaque(true);
        JLabel heading=label(title,14,true),number=label(metric,25,true),caption=label(subtitle,9,false);
        for(JLabel l:new JLabel[]{heading,number,caption}){l.setForeground(foreground);l.addMouseListener(new java.awt.event.MouseAdapter(){public void mouseClicked(java.awt.event.MouseEvent e){if(b.isEnabled())b.doClick();}});}
        number.setVerticalAlignment(SwingConstants.CENTER);b.add(heading,BorderLayout.NORTH);b.add(number,BorderLayout.CENTER);b.add(caption,BorderLayout.SOUTH);return b;
    }
    private void renderHome() {
        JPanel p=panel(new BorderLayout(0,18));
        p.add(label("词库 "+total+" 词     已学 "+learned+" 词",9,false),BorderLayout.NORTH);
        JPanel cards=panel(new GridBagLayout());GridBagConstraints c=new GridBagConstraints();
        c.fill=GridBagConstraints.BOTH;c.weightx=1;c.weighty=1;c.insets=new Insets(0,0,14,14);c.gridx=0;c.gridy=0;
        cards.add(tile("每日单词",done+" / "+daily.size(),"今日计划 · 每天积累",() -> begin("每日单词"),true),c);
        c.gridx=1;c.weightx=.8;c.insets=new Insets(0,0,14,0);
        cards.add(tile("积极复习",due.size()+" 词","到期词汇 · 巩固记忆",() -> begin("到期复习"),false),c);
        c.gridx=0;c.gridy=1;c.weightx=1;c.weighty=.78;c.insets=new Insets(0,0,0,14);
        cards.add(tile("我的生词本",saved.size()+" 词","收藏难词 · 随时回看",() -> {queue=new ArrayList<String>(saved);listPage=0;view="saved";render();},false),c);
        c.gridx=1;c.weightx=.8;c.insets=new Insets(0,0,0,0);
        cards.add(tile("随机学习","30 词","打乱顺序 · 换个视角",() -> begin("随机学习"),false),c);
        p.add(cards,BorderLayout.CENTER);
        p.add(navButton("查找单词",() -> {queue=new ArrayList<String>();listPage=0;view="search";render();},false),BorderLayout.SOUTH);
        p.setBorder(BorderFactory.createEmptyBorder(10,0,8,0));center.add(p,BorderLayout.CENTER);
    }
    private void begin(String kind) {
        submit(() -> {
            refreshCounts(); mode=kind; index=0;
            if(kind.equals("每日单词")) {queue=new ArrayList<String>(daily); while(index<queue.size()&&store.completedToday(queue.get(index),System.currentTimeMillis())) index++;}
            else if(kind.equals("到期复习")) queue=new ArrayList<String>(due);
            else {queue=new ArrayList<String>(dictionary.words());Collections.shuffle(queue);if(queue.size()>30) queue=new ArrayList<String>(queue.subList(0,30));}
            if(index<queue.size()) loadWord();
        },() -> { if(index>=queue.size()){view="home";status=kind.equals("每日单词")?"今日计划已完成，明天继续；也可随机学习":"当前没有到期词，稍后再来";} else {view="study";resetCard();} });
    }
    private void loadWord() throws IOException {
        String key=queue.get(index),name=dictionary.display(key),content=dictionary.content(key);
        if(name==null||content==null) throw new IOException("词库中已无此词，历史记录保留");
        current=key;display=name;body=content;currentSaved=store.isSaved(current);
        LearningStore.Review r=store.info(current);nextDue=r==null?0:r.dueAt;
        savedEnhancement=enhancements.get(current);draftEnhancement=null;showingDraft=false;enhancedPages.clear();enhancedPage=0;
    }
    private void resetCard() {revealed=false;page=0;pages.clear();status="先想一想这个词的意思，再揭晓解析";}
    private void renderStudy() {
        JPanel p=panel(new BorderLayout(0,8));
        JPanel h=panel(new BorderLayout(0,6));
        h.add(label(mode+"  "+(index+1)+" / "+queue.size()+(nextDue==0?"":"  · 复习 "+new java.text.SimpleDateFormat("MM-dd HH:mm").format(new Date(nextDue))),8,false),BorderLayout.NORTH);
        JPanel wordRow=panel(new BorderLayout(12,0));
        JLabel word=label(display,18,true);
        int wordSize=18,wordWidth=Math.max(240,getWidth()-520);
        while(wordSize>8&&getFontMetrics(font(Font.BOLD,wordSize)).stringWidth(display)>wordWidth)wordSize--;
        word.setFont(font(Font.BOLD,wordSize));wordRow.add(word,BorderLayout.CENTER);
        JPanel tools=buttons();
        tools.add(button(currentSaved?"★ 已收藏":"＋ 生词本",() -> submit(() -> {store.toggleSaved(current);currentSaved=store.isSaved(current);},() -> {status=currentSaved?"已加入生词本":"已移出生词本；学习进度保留";})));
        JButton enhance=button(savedEnhancement==null?"AI增强助记":"AI增强 · 已存",() -> {view="enhance";aiStatus="";enhancedPages.clear();streamView=false;if(savedEnhancement==null&&draftEnhancement==null)prepareGeneration();else render();});
        if(savedEnhancement!=null){enhance.setBackground(Color.BLACK);enhance.setForeground(Color.WHITE);enhance.setOpaque(true);}
        tools.add(enhance);
        wordRow.add(tools,BorderLayout.EAST);h.add(wordRow,BorderLayout.CENTER);p.add(h,BorderLayout.NORTH);
        if(!revealed) {
            p.add(text("\n\n这个单词是什么意思？\n\n试着在心中说出词义，或者造一个句子。\n\n揭晓后可阅读释义、例句、词源和故事。"),BorderLayout.CENTER);
            JPanel actions=panel(new GridLayout(2,1,0,8));actions.add(button("揭晓解析",() -> {revealed=true;paginate();render();}));actions.add(wordNavigation());p.add(actions,BorderLayout.SOUTH);
        } else {
            JLabel pageInfo=label("",8,false);pageInfo.setHorizontalAlignment(SwingConstants.RIGHT);
            final MarkdownView[] ref=new MarkdownView[1];
            MarkdownView content=new MarkdownView(body,FONT_SCALE,page,n -> {page=n;if(ref[0]!=null)pageInfo.setText((n+1)+" / "+ref[0].pageCount());});ref[0]=content;content.setInteractive(active&&!busy);
            p.add(content,BorderLayout.CENTER);
            JPanel bottom=panel(new BorderLayout(0,8));bottom.add(pageInfo,BorderLayout.NORTH);
            JPanel actionRows=panel(new GridLayout(2,1,0,10));
            JPanel rate=buttons();rate.add(button("忘记 · 10分钟",() -> next(true,0)));rate.add(button("模糊 · 明天",() -> next(true,1)));rate.add(button("认识 · 记住了",() -> next(true,2)));actionRows.add(rate);
            actionRows.add(wordNavigation());bottom.add(actionRows,BorderLayout.SOUTH);
            p.add(separated(bottom),BorderLayout.SOUTH);
        }
        center.add(p,BorderLayout.CENTER);
    }
    private JPanel wordNavigation() {
        JPanel nav=buttons();
        JButton prev=navButton("上一词",() -> browse(-1),false);prev.setEnabled(!busy&&index>0);nav.add(prev);
        JButton next=navButton("下一词",() -> browse(1),true);next.setEnabled(!busy&&index+1<queue.size());nav.add(next);
        return nav;
    }
    private void browse(int delta) {
        int target=index+delta;if(target<0||target>=queue.size())return;
        submit(() -> {index=target;loadWord();},() -> {resetCard();status="仅浏览切换，未改变学习记录";});
    }
    private void next(boolean rate,int rating) {
        submit(() -> {
            if(rate) store.rate(current,rating,System.currentTimeMillis());
            index++;
            if(mode.equals("每日单词")) while(index<queue.size()&&store.completedToday(queue.get(index),System.currentTimeMillis()))index++;
            try {if(index<queue.size()) loadWord();refreshCounts();}
            catch(IOException e){throw new IOException(rate?"评分已保存；下一词加载失败，请返回每日/复习重开":"下一词读取失败，请返回重开",e);}
        },() -> {
            if(index>=queue.size()){view="home";status=rate?"本组学习完成，进度已保存":"本组已浏览完，跳过未计入完成";}
            else resetCard();
        });
    }
    private void paginate() {paginateText(body,pages,510);}
    private void paginateText(String source,List<String> target,int reserved) {
        target.clear();
        Font font=font(Font.PLAIN,9); FontMetrics fm=getFontMetrics(font);
        int width=Math.max(300,getWidth()-72),lineCount=Math.max(4,(getHeight()-reserved)/Math.max(1,fm.getHeight()));
        lineCount=Math.min(24,lineCount);
        String clean=plainText(source);List<String> lines=new ArrayList<String>();
        for(String paragraph:clean.split("\n",-1)) {
            StringBuilder line=new StringBuilder();
            for(int off=0;off<paragraph.length();) {
                int cp=paragraph.codePointAt(off);String c=new String(Character.toChars(cp));off+=Character.charCount(cp);
                if(line.length()>0&&fm.stringWidth(line.toString()+c)>width) {
                    int space=line.lastIndexOf(" ");
                    if(space>line.length()/2 && cp<128 && Character.isLetter(cp)) {
                        lines.add(line.substring(0,space));String tail=line.substring(space+1);line.setLength(0);line.append(tail);
                    } else {lines.add(line.toString());line.setLength(0);}
                }
                line.append(c);
            }
            lines.add(line.toString());
        }
        for(int i=0;i<lines.size();i+=lineCount) {StringBuilder b=new StringBuilder();for(int j=i;j<Math.min(lines.size(),i+lineCount);j++) b.append(lines.get(j)).append('\n');target.add(b.toString());}
        if(target.isEmpty()) target.add("本词暂无解析");
    }
    public static String plainText(String markdown) {
        return markdown.replace("\r\n","\n").replace('\r','\n').replace('\u2028','\n').replace('\u2029','\n')
                .replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "【").replace("**", "").replace("`", "")
                .replaceAll("(?m)^【([^\n]+)$", "【$1】").replaceAll("\n[ \t]*\n(?:[ \t]*\n)+", "\n\n");
    }
    private void renderList() {
        if(view.equals("saved")) {
            Collections.sort(queue);
            SavedWordsView notebook=new SavedWordsView(queue,key -> dictionary.display(key),key -> {
                if(!active||busy)return;
                submit(() -> {index=queue.indexOf(key);mode="生词本";loadWord();},() -> {view="study";resetCard();});
            },FONT_SCALE);
            center.add(notebook,BorderLayout.CENTER);return;
        }
        JPanel p=panel(new BorderLayout(0,8));
        if(view.equals("search")) {
            JPanel search=panel(new BorderLayout(10,0));JTextField field=new JTextField();field.setFont(font(Font.PLAIN,12));search.add(field,BorderLayout.CENTER);
            Runnable run=() -> {String q=field.getText().trim();submit(() -> {queue=dictionary.search(q,100);listPage=0;},() -> {status="找到 "+queue.size()+" 词（最多100）";});};
            search.add(button("搜索",run),BorderLayout.EAST);field.addActionListener(e -> {if(!busy)run.run();});p.add(search,BorderLayout.NORTH);
        } else p.add(label("我的生词本 · "+queue.size()+" 词",13,true),BorderLayout.NORTH);
        JPanel list=panel(new GridLayout(5,1,0,8));
        for(int i=listPage*5;i<Math.min(queue.size(),listPage*5+5);i++) {final int at=i;list.add(button(dictionary.display(queue.get(i)),() -> submit(() -> {index=at;mode=view.equals("saved")?"生词本":"查词";loadWord();},() -> {view="study";resetCard();})));}
        if(queue.isEmpty()) list.add(label(view.equals("saved")?"还没有收藏，学词时点“加入生词本”":"输入英文单词或片段",10,false));p.add(list,BorderLayout.CENTER);
        JPanel nav=buttons();JButton prev=button("上页",() -> {listPage--;render();});prev.setEnabled(!busy&&listPage>0);nav.add(prev);
        nav.add(label((listPage+1)+" / "+Math.max(1,(queue.size()+4)/5),10,false));JButton next=button("下页",() -> {listPage++;render();});next.setEnabled(!busy&&(listPage+1)*5<queue.size());nav.add(next);p.add(nav,BorderLayout.SOUTH);center.add(p,BorderLayout.CENTER);
    }
    private void renderEnhance() {
        JPanel p=panel(new BorderLayout(0,8));
        EnhancementStore.Entry shown=showingDraft?draftEnhancement:savedEnhancement;
        JPanel h=panel(new GridLayout(2,1));h.add(label("AI增强释义 · "+display,13,true));
        h.add(label(shown==null?"尚未保存增强释义":(showingDraft?"预览 · 未保存":"已保存 · 离线可读")+"  /  "+shown.model,8,false));p.add(h,BorderLayout.NORTH);
        JLabel pageCorner=label("",8,false);pageCorner.setHorizontalAlignment(SwingConstants.RIGHT);
        if(netBusy&&streamView) {
            JPanel live=panel(new BorderLayout(0,6));
            JPanel tabs=buttons();
            JButton reasoning=button("思考（服务返回）",() -> {}),answer=button("正文",() -> {});
            for(java.awt.event.ActionListener l:reasoning.getActionListeners())reasoning.removeActionListener(l);
            for(java.awt.event.ActionListener l:answer.getActionListeners())answer.removeActionListener(l);
            reasoning.addActionListener(e -> {streamTabChosen=true;showReasoning=true;updateLiveText();});answer.addActionListener(e -> {streamTabChosen=true;showReasoning=false;updateLiveText();});
            tabs.add(reasoning);tabs.add(answer);live.add(tabs,BorderLayout.NORTH);
            liveText=text("");liveText.setLineWrap(true);live.add(new JScrollPane(liveText),BorderLayout.CENTER);
            liveStatus=label("已连接请求，等待模型输出…",8,false);live.add(liveStatus,BorderLayout.SOUTH);p.add(live,BorderLayout.CENTER);updateLiveText();
        } else if(shown==null) p.add(text("将当前单词发送到你配置的模型，生成更清楚的解释与记忆线索。\n\n核心意象、语义辨析、情景例句、联想助记和自测。\n\n生成后先预览，点击保存才写入该词的离线增强释义。\n重新生成不会覆盖旧内容，直到你再次确认保存。\n\n仅发送当前单词与固定Prompt，不上传离线原文、收藏或学习记录。\nAI内容可能有误，请核对。"),BorderLayout.CENTER);
        else {
            final MarkdownView[] ref=new MarkdownView[1];
            MarkdownView a=new MarkdownView(shown.content,FONT_SCALE,enhancedPage,n -> {enhancedPage=n;if(ref[0]!=null)pageCorner.setText((n+1)+" / "+ref[0].pageCount());});ref[0]=a;a.setInteractive(active&&!busy&&!netBusy);p.add(a,BorderLayout.CENTER);
        }
        JPanel actions=panel(new BorderLayout(0,10));
        actions.add(pageCorner,BorderLayout.NORTH);
        JPanel controls=buttons();
        final boolean cancelling=netBusy;
        controls.add(button(cancelling?"取消生成":shown==null?"生成增强助记":"重新生成",() -> {if(!cancelling)prepareGeneration();else render();}));
        if(showingDraft&&draftEnhancement!=null&&!netBusy) {
            controls.add(navButton("保存正文",() -> {final EnhancementStore.Entry accepted=draftEnhancement;submit(() -> enhancements.save(accepted),() -> {savedEnhancement=accepted;showingDraft=false;draftEnhancement=null;enhancedPages.clear();aiStatus="已保存到离线词库";view="enhance";});},true));
        }
        controls.add(navButton("返回当前单词",() -> {view="study";render();},true));
        actions.add(separated(controls),BorderLayout.SOUTH);
        JPanel bottom=panel(new BorderLayout(0,4));
        if(netBusy||!aiStatus.isEmpty())bottom.add(label(netBusy?"流式生成中 · 可随时取消":aiStatus,8,false),BorderLayout.NORTH);
        bottom.add(actions,BorderLayout.SOUTH);p.add(bottom,BorderLayout.SOUTH);center.add(p,BorderLayout.CENTER);
    }
    private void prepareGeneration() {
        submit(() -> {aiSettings=AiSettings.load(aiFile);aiLoaded=true;},() -> {
            if(!aiSettings.configured()){openAiConfigFields();aiStatus="请先填写API地址并选择模型";view="ai-config";}
            else {pendingRequest=aiSettings;generateOnline();}
        });
    }
    private void confirmRequest(AiSettings settings,Runnable request) {
        pendingRequest=settings;confirmedRequest=request;view="ai-confirm";render();
    }
    private void renderAiConfirm() {
        JPanel p=panel(new BorderLayout(0,10));p.add(label("确认联网请求",13,true),BorderLayout.NORTH);
        String host="";try{host=new java.net.URI(pendingRequest.baseUrl).getHost();}catch(Exception ignored){}
        p.add(text("目标服务："+host+"\n模型："+pendingRequest.model+"\n\n只发送当前单词与固定助记Prompt，或获取模型列表。\n服务商可能计费并记录请求；AK仅发往该服务，不跟随重定向。\n\n"+(pendingRequest.insecure()?"警告：当前为HTTP明文连接，AK和请求可能被局域网旁观者看到。仅用于你信任的本地服务。":"HTTPS使用系统证书校验，不跳过安全验证。")+"\n\n生成结果需手动保存才成为离线释义。"),BorderLayout.CENTER);
        JPanel b=buttons();b.add(button("取消",() -> {view="enhance";render();}));b.add(button("确认发送",() -> {Runnable request=confirmedRequest;confirmedRequest=null;if(request!=null)request.run();}));p.add(b,BorderLayout.SOUTH);center.add(p,BorderLayout.CENTER);
    }
    private interface NetworkWork {Object run(AiClient client) throws IOException;}
    private void network(final NetworkWork work,final java.util.function.Consumer<Object> done) {
        final int version=++netToken;final AiClient client=new AiClient();netClient=client;netBusy=true;render();
        Thread t=new Thread(() -> {
            Object value=null;String error=null;
            try{value=work.run(client);}catch(IOException e){error=e.getMessage();}catch(RuntimeException e){error="请求处理失败，原释义保留";}catch(LinkageError e){error="设备网络库兼容错误";}
            final Object result=value;final String failure=error;
            SwingUtilities.invokeLater(() -> {if(closed||!active||version!=netToken)return;netBusy=false;netClient=null;if(streamTimer!=null){streamTimer.stop();streamTimer=null;}if(failure!=null)aiStatus=failure;else {try{done.accept(result);}catch(RuntimeException invalid){aiStatus="模型结果格式不符合保存要求，原释义未改变";}}render();});
        },"inknest-words-api");t.setDaemon(true);t.start();
    }
    private void updateLiveText() {
        if(liveText==null)return;
        synchronized(streamLock) {
            if(!streamTabChosen&&streamBody.length()>0)showReasoning=false;
            String value=showReasoning?streamReasoning.toString():streamBody.toString();
            String shown=value.isEmpty()?(showReasoning?"等待服务返回思考字段；服务可能不提供该字段。":"等待正文输出…"):value;
            if(!shown.equals(liveText.getText())) {liveText.setText(shown);liveText.setCaretPosition(liveText.getDocument().getLength());}
            if(liveStatus!=null)liveStatus.setText("思考 "+streamReasoning.length()+" 字 · 正文 "+streamBody.length()+" 字 · "+((System.currentTimeMillis()-streamStarted)/1000)+"秒");
            streamDirty=false;
        }
    }
    private void generateOnline() {
        final String word=current;final AiSettings config=pendingRequest;view="enhance";aiStatus="";
        synchronized(streamLock){streamReasoning.setLength(0);streamBody.setLength(0);streamDirty=false;}
        streamView=true;showReasoning=true;streamTabChosen=false;streamStarted=System.currentTimeMillis();
        final int generation=netToken+1;
        streamTimer=new javax.swing.Timer(800,e -> {if(active&&netBusy&&generation==netToken&&view.equals("enhance"))updateLiveText();});streamTimer.start();
        network(c -> c.generateStreaming(config,word,(reasoning,content) -> {
            synchronized(streamLock){if(generation!=netToken)return;streamReasoning.append(reasoning);streamBody.append(content);streamDirty=true;}
        }),result -> {
            if(!word.equals(current))return;
            draftEnhancement=new EnhancementStore.Entry(word,(String)result,config.model,AiPrompt.VERSION,System.currentTimeMillis());
            showingDraft=true;streamView=false;enhancedPages.clear();enhancedPage=0;aiStatus="正文生成完成；思考不保存，满意后请保存";
        });
    }
    private void openAiConfig() {
        submit(() -> {aiSettings=AiSettings.load(aiFile);aiLoaded=true;},() -> {openAiConfigFields();view="ai-config";aiStatus="";});
    }
    private void openAiConfigFields() {
        apiUrl=new JTextField(aiSettings.baseUrl);apiKey=new JPasswordField(aiSettings.apiKey);modelInput=new JTextField(aiSettings.model);
        for(JTextField f:new JTextField[]{apiUrl,apiKey,modelInput}) {f.setFont(font(Font.PLAIN,9));f.setPreferredSize(new Dimension(600,58));}
        allowHttp=new JCheckBox("允许可信局域网HTTP（明文风险）",false);allowHttp.setBackground(Color.WHITE);allowHttp.setFont(font(Font.PLAIN,8));
    }
    private AiSettings readAiFields() {
        try{
            AiSettings settings=new AiSettings(apiUrl.getText(),new String(apiKey.getPassword()),modelInput.getText());
            if(settings.insecure()&&!allowHttp.isSelected()) {aiStatus="HTTP有明文风险，需先勾选确认";return null;}
            return settings;
        }catch(IllegalArgumentException e){aiStatus="配置格式不正确：请填写完整API根地址和模型";return null;}
    }
    private void renderAiConfig() {
        if(apiUrl==null)openAiConfigFields();
        JPanel p=panel(new BorderLayout(0,8));p.add(label("OpenAI兼容API设置",13,true),BorderLayout.NORTH);
        JPanel form=panel(new GridLayout(9,1,0,5));
        form.add(label("API根地址（例如 https://host/v1）",9,true));form.add(apiUrl);
        form.add(label("AK / API Key（遮蔽显示，仅本机保存）",9,true));form.add(apiKey);
        form.add(label("模型ID（可手填或从List勾选）",9,true));form.add(modelInput);form.add(allowHttp);
        form.add(label("AK保存在受限本地目录；不是加密保险箱。",8,false));form.add(label("获取模型将发送AK；生成可能产生服务商费用。",8,false));
        JPanel wrap=panel(new BorderLayout());wrap.add(form,BorderLayout.NORTH);p.add(wrap,BorderLayout.CENTER);
        JPanel b=panel(new GridLayout(2,1,0,6));b.add(label(netBusy?"正在获取模型列表…":aiStatus,8,false));
        JPanel controls=buttons();controls.add(button("获取模型List",() -> {
            AiSettings settings=readAiFields();if(settings==null){render();return;}
            pendingRequest=settings;view="models";models.clear();modelPage=0;selectedModel=settings.model;
            network(c -> c.listModels(settings),result -> {models=(List<String>)result;aiStatus=models.isEmpty()?"服务未返回可选模型":"勾选一个生成模型";});
        }));
        controls.add(button("保存API设置",() -> {AiSettings settings=readAiFields();if(settings==null){render();return;}submit(() -> settings.save(aiFile),() -> {aiSettings=settings;aiStatus="配置已保存；AK不进入词库或Git";view="ai-config";});}));
        controls.add(button("返回设置",() -> {view="settings";render();}));b.add(controls);p.add(b,BorderLayout.SOUTH);center.add(p,BorderLayout.CENTER);
    }
    private void renderModels() {
        JPanel p=panel(new BorderLayout(0,8));p.add(label("模型列表 · 勾选一个模型",13,true),BorderLayout.NORTH);
        JPanel list=panel(new GridLayout(7,1,0,6));ButtonGroup group=new ButtonGroup();
        for(int i=modelPage*7;i<Math.min(models.size(),modelPage*7+7);i++) {final String name=models.get(i);JRadioButton r=new JRadioButton(name,name.equals(selectedModel));r.setFont(font(Font.PLAIN,9));r.setBackground(Color.WHITE);r.addActionListener(e -> selectedModel=name);group.add(r);list.add(r);}
        if(models.isEmpty())list.add(label(netBusy?"正在读取…":"无模型，请返回手动填写",9,false));p.add(list,BorderLayout.CENTER);
        JPanel bottom=panel(new GridLayout(3,1,0,6));bottom.add(label(aiStatus,8,false));JPanel paging=buttons();
        JButton prev=button("上页",() -> {modelPage--;render();});prev.setEnabled(!netBusy&&modelPage>0);paging.add(prev);
        JButton next=button("下页",() -> {modelPage++;render();});next.setEnabled(!netBusy&&(modelPage+1)*7<models.size());paging.add(next);bottom.add(paging);
        JPanel confirm=buttons();confirm.add(button("返回API设置",() -> {view="ai-config";render();}));
        confirm.add(button("使用勾选模型",() -> {if(!selectedModel.isEmpty()){modelInput.setText(selectedModel);view="ai-config";aiStatus="已选择模型，点击保存API设置生效";render();}}));bottom.add(confirm);p.add(bottom,BorderLayout.SOUTH);center.add(p,BorderLayout.CENTER);
    }
    private void renderSettings() {
        JPanel p=panel(new BorderLayout(0,14));
        p.add(label("每日新词目标："+goal+"（更改从下一天起生效）",11,true),BorderLayout.NORTH);
        p.add(text("间隔复习（艾宾浩斯式学习计划）\n\n认识：到期后依次间隔1、2、4、7、15、30、60天。\n忘记：10分钟后再复习。\n模糊：次日复习。提前练习不会连续升级。\n\n计划是学习辅助，不保证记忆效果。\n\n词库：Ceelog / 威威 · DictionaryByGPT4\n许可：CC BY-SA 4.0，完整许可随词库提供。\n词义、例句、词根词缀、文化背景、变形、记忆和故事均来自上游AI解析；可能存在事实错误。\n\n离线词库免费离线使用；增强助记仅在确认后联网，费用由所选API服务决定。"),BorderLayout.CENTER);
        JPanel settingsActions=panel(new GridLayout(2,1,0,8));
        settingsActions.add(button("AI增强助记 · API设置",() -> openAiConfig()));
        JPanel goals=buttons();for(int n:new int[]{5,10,20,30}) goals.add(button(n+"词 / 天",() -> submit(() -> {store.setDailyGoal(n);refreshCounts();},() -> {status="目标已保存；今日清单保持不变";})));settingsActions.add(goals);p.add(settingsActions,BorderLayout.SOUTH);center.add(p,BorderLayout.CENTER);
    }
}
