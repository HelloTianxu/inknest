package com.slisea.chess;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Native Swing ink-only board. All game changes happen on the EDT. */
public final class ChessPanel extends JPanel {
    private ChessGame game=new ChessGame();
    private boolean ai=true, flipped, active, thinking, saveBlocked, loading;
    private int human=1, level=2, selected=-1, generation;
    private String screen="board", note="点选己方棋子，再点落点", saveNote="";
    private boolean nextAi=true; private int nextHuman=1, nextLevel=2;
    private final ChessSave save;
    private final Runnable exit;
    private Thread aiWorker;
    private final Object saveLock=new Object(); private String pendingSave; private boolean saving;
    // Serial IO across booklet instances; worker exits when empty (no permanent thread).
    private static final List<Runnable> IO_QUEUE=new ArrayList<Runnable>();
    private static boolean ioRunning;
    private static void enqueueIO(Runnable task) {
        synchronized(IO_QUEUE) {
            IO_QUEUE.add(task); if(ioRunning) return; ioRunning=true;
            Thread worker=new Thread(new Runnable(){ public void run() {
                while(true) {
                    Runnable next;
                    synchronized(IO_QUEUE) { if(IO_QUEUE.isEmpty()) { ioRunning=false; return; } next=IO_QUEUE.remove(0); }
                    try { next.run(); } catch(RuntimeException e) { System.err.println("Chess IO: "+e); }
                }
            }},"inknest-chess-io"); worker.setDaemon(true); worker.start();
        }
    }
    private final List<Hit> hits=new ArrayList<Hit>();
    private List<ChessGame.Move> targets=new ArrayList<ChessGame.Move>();
    private double scale=1, ox, oy;
    private static final int W=1000,H=1280,S=96,BX=116,BY=210;
    private static final Color INK=Color.BLACK, PAPER=Color.WHITE;
    private static final String[] RED={"","帅","仕","相","马","车","炮","兵"};
    private static final String[] BLACK={"","将","士","象","马","车","砲","卒"};
    private static final class Hit {
        final Rectangle r; final String action;
        Hit(int x,int y,int w,int h,String action) { r=new Rectangle(x,y,w,h); this.action=action; }
    }
    public ChessPanel(File saveFile,Runnable exit) {
        this.exit=exit; save=saveFile==null?null:new ChessSave(saveFile);
        setBackground(PAPER); setPreferredSize(new Dimension(W,H));
        addMouseListener(new MouseAdapter(){ public void mousePressed(MouseEvent e) { tap((e.getX()-ox)/scale,(e.getY()-oy)/scale); }});
        if(save!=null) {
            loading=true; note="正在恢复棋局…";
            enqueueIO(new Runnable(){ public void run() {
                ChessSave.State loaded=null; String error=null;
                try { loaded=save.load(); } catch(Exception e) { error="旧存档异常，已保留；本局暂不保存"; }
                final ChessSave.State s=loaded; final String failure=error;
                SwingUtilities.invokeLater(new Runnable(){ public void run() {
                    loading=false;
                    if(s!=null) { game=s.game; ai=s.ai; human=s.human; level=s.level; flipped=s.flipped; note="已恢复上次棋局"; }
                    else note="点选己方棋子，再点落点";
                    if(failure!=null) { saveBlocked=true; saveNote=failure; }
                    repaint(); startAI();
                }});
            }});
        }
    }
    public void activate() { active=true; startAI(); repaint(); }
    public void deactivate() { active=false; cancelAI(); persist(); }
    private void cancelAI() { generation++; if(aiWorker!=null) aiWorker.interrupt(); thinking=false; }
    private void clearSelection() { selected=-1; targets.clear(); }
    private void persist() {
        if(save==null || saveBlocked || loading) return;
        synchronized(saveLock) {
            pendingSave=new ChessSave.State(game,ai,human,level,flipped).encode();
            if(saving) return; saving=true;
        }
        enqueueIO(new Runnable(){ public void run() {
            while(true) {
                String data;
                synchronized(saveLock) { data=pendingSave; pendingSave=null; if(data==null) { saving=false; return; } }
                String error="";
                try { save.save(data); } catch(Exception e) { error="保存失败，本局仍可继续"; }
                final String result=error;
                SwingUtilities.invokeLater(new Runnable(){ public void run() { saveNote=result; repaint(); }});
            }
        }});
    }
    private void startAI() {
        if(!active || loading || !ai || thinking || game.turn()==human || !game.result().isEmpty() || !screen.equals("board")) return;
        final int token=++generation; final ChessGame copy=game.copy(); final int difficulty=level;
        thinking=true; note="AI 思考中 · 可以悔棋或返回"; repaint();
        aiWorker=new Thread(new Runnable(){ public void run() {
            ChessGame.Move found=null; String error=null;
            try { found=new ChessAI().choose(copy,difficulty,difficulty==1?300:difficulty==2?800:1500); }
            catch(RuntimeException e) { error="AI 未能完成，请点重试"; }
            final ChessGame.Move move=found; final String failure=error;
            SwingUtilities.invokeLater(new Runnable(){ public void run() {
                if(token!=generation || !active) return;
                thinking=false;
                if(failure!=null || move==null || !game.play(move)) note=failure==null?"AI 未落子，点重试继续":failure;
                else { clearSelection(); note="AI 已落子，请走棋"; persist(); }
                repaint();
            }});
        }},"inknest-chess-ai"); aiWorker.setDaemon(true); aiWorker.start();
    }
    private void tap(double x,double y) {
        if(!active) return;
        for(Hit h:new ArrayList<Hit>(hits)) if(h.r.contains(x,y)) { if(!loading || h.action.equals("exit")) action(h.action); return; }
        if(loading) return;
        if(!screen.equals("board") || thinking || !game.result().isEmpty() || (ai && game.turn()!=human)) return;
        int col=(int)Math.round((x-BX)/S),row=(int)Math.round((y-BY)/S);
        if(col<0||col>8||row<0||row>9||Math.abs(x-(BX+col*S))>S*.48||Math.abs(y-(BY+row*S))>S*.48) return;
        int index=flipped?89-row*9-col:row*9+col;
        for(ChessGame.Move m:targets) if(m.to==index) { if(game.play(m)) { clearSelection(); note="落子完成"; persist(); repaint(); startAI(); } return; }
        if(game.pieceAt(index)*game.turn()>0) {
            if(selected==index) { clearSelection(); note="已取消选择"; }
            else { selected=index; targets=game.legalMovesFrom(index); note=targets.isEmpty()?"此子暂无合法落点":"实心小点可走，细角标可吃子"; }
        } else note="请选择己方棋子或标记的合法落点";
        repaint();
    }
    private void action(String a) {
        if(a.equals("exit")) { deactivate(); exit.run(); }
        else if(a.equals("new")) { cancelAI(); nextAi=ai; nextHuman=human; nextLevel=level; screen="setup"; }
        else if(a.equals("cancel")) { screen="board"; startAI(); }
        else if(a.equals("pvp")) nextAi=false;
        else if(a.equals("ai")) nextAi=true;
        else if(a.equals("red")) nextHuman=1;
        else if(a.equals("black")) nextHuman=-1;
        else if(a.startsWith("level")) nextLevel=Integer.parseInt(a.substring(5));
        else if(a.equals("begin")) {
            cancelAI(); game=new ChessGame(); ai=nextAi; human=nextHuman; level=nextLevel; flipped=ai&&human==-1;
            clearSelection(); screen="board"; note="新局开始 · 红方先行"; persist(); startAI();
        } else if(a.equals("flip")) { flipped=!flipped; persist(); }
        else if(a.equals("undo")) {
            cancelAI(); boolean changed=game.undo();
            if(ai && game.turn()!=human && game.ply()>0) game.undo();
            clearSelection(); note=changed?"已悔棋":"当前无棋可悔"; persist(); startAI();
        } else if(a.equals("help")) { cancelAI(); screen="help"; }
        else if(a.equals("retry")) startAI();
        repaint();
    }
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics); Graphics2D g=(Graphics2D)graphics.create();
        try {
            scale=Math.min(getWidth()/(double)W,getHeight()/(double)H); if(scale<=0) return;
            ox=(getWidth()-W*scale)/2; oy=(getHeight()-H*scale)/2;
            g.translate(ox,oy); g.scale(scale,scale);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(PAPER); g.fillRect(0,0,W,H); hits.clear();
            if(screen.equals("setup")) drawSetup(g); else if(screen.equals("help")) drawHelp(g); else drawBoard(g);
        } finally { g.dispose(); }
    }
    /** Calibrate actual glyph metrics: Kindle's font points are DPI-scaled. */
    private void font(Graphics2D g,int pixels,boolean bold) {
        Font f=new Font("SansSerif",bold?Font.BOLD:Font.PLAIN,24);
        int h=g.getFontMetrics(f).getHeight(); g.setFont(f.deriveFont(bold?Font.BOLD:Font.PLAIN,Math.max(1f,24f*pixels/Math.max(1,h))));
    }
    private void text(Graphics2D g,String text,int x,int y,int size,boolean bold,boolean centered) {
        font(g,size,bold); FontMetrics fm=g.getFontMetrics(); g.drawString(text,centered?x-fm.stringWidth(text)/2:x,y+(fm.getAscent()-fm.getDescent())/2);
    }
    private void line(Graphics2D g,int x1,int y1,int x2,int y2,float width) { g.setStroke(new BasicStroke(width)); g.drawLine(x1,y1,x2,y2); }
    private void button(Graphics2D g,String label,int x,int y,int w,int h,String action,boolean chosen) {
        g.setColor(chosen?INK:PAPER); g.fillRoundRect(x,y,w,h,12,12); g.setColor(INK); g.setStroke(new BasicStroke(2)); g.drawRoundRect(x,y,w,h,12,12);
        g.setColor(chosen?PAPER:INK); text(g,label,x+w/2,y+h/2,30,true,true); g.setColor(INK); hits.add(new Hit(x,y,w,h,action));
    }
    private String side(int side) { return side==1?"红方 · 双圈白子":"黑方 · 实心黑子"; }
    private void heading(Graphics2D g,String subtitle) {
        g.setColor(INK); text(g,"中国象棋",42,45,52,true,false); text(g,"一 局 一 世 界",830,45,25,false,true);
        text(g,subtitle,44,95,27,false,false); line(g,42,126,958,126,3);
    }
    private void drawBoard(Graphics2D g) {
        heading(g,(ai?"人机对弈 · "+new String[]{"","入门","标准","进阶"}[level]+" · 你执"+(human==1?"红":"黑"):"双人对弈 · 同机轮流落子")+"    第 "+(game.ply()/2+1)+" 回合");
        int top=flipped?1:-1;
        text(g,side(top)+(ai?(top==human?" / 你":" / AI"):""),500,145,23,true,true);
        g.setStroke(new BasicStroke(3)); g.drawRect(BX-48,BY-48,S*8+96,S*9+96);
        for(int r=0;r<10;r++) line(g,BX,BY+r*S,BX+8*S,BY+r*S,r==0||r==9?3:2);
        for(int c=0;c<9;c++) {
            if(c==0||c==8) line(g,BX+c*S,BY,BX+c*S,BY+9*S,3);
            else { line(g,BX+c*S,BY,BX+c*S,BY+4*S,2); line(g,BX+c*S,BY+5*S,BX+c*S,BY+9*S,2); }
        }
        for(int r:new int[]{0,7}) { line(g,BX+3*S,BY+r*S,BX+5*S,BY+(r+2)*S,2); line(g,BX+5*S,BY+r*S,BX+3*S,BY+(r+2)*S,2); }
        text(g,"楚 河",BX+2*S,BY+S*9/2,37,false,true); text(g,"汉 界",BX+6*S,BY+S*9/2,37,false,true);
        for(int r:new int[]{2,7}) for(int c:new int[]{1,7}) marker(g,BX+c*S,BY+r*S,true,true);
        for(int r:new int[]{3,6}) for(int c=0;c<9;c+=2) marker(g,BX+c*S,BY+r*S,c>0,c<8);
        ChessGame.Move last=game.lastMove();
        if(last!=null) lastMoveGrid(g,flipped?89-last.from:last.from,flipped?89-last.to:last.to);
        for(int i=0;i<90;i++) {
            int p=game.pieceAt(i); if(p==0) continue; int d=flipped?89-i:i,x=BX+d%9*S,y=BY+d/9*S;
            // Filled discs avoid AGUI's stroked-ellipse path artifacts on device.
            g.setColor(INK); g.fillOval(x-38,y-38,76,76);
            if(p>0) {
                g.setColor(PAPER); g.fillOval(x-35,y-35,70,70);
                g.setColor(INK); g.fillOval(x-32,y-32,64,64);
                g.setColor(PAPER); g.fillOval(x-30,y-30,60,60);
            }
            g.setColor(p>0?INK:PAPER); text(g,p>0?RED[p]:BLACK[-p],x,y,53,true,true); g.setColor(INK);
            if(selected==i) corners(g,x,y,7,19);
        }
        for(ChessGame.Move m:targets) { int d=flipped?89-m.to:m.to,x=BX+d%9*S,y=BY+d/9*S;
            if(game.pieceAt(m.to)==0) { g.setColor(PAPER); g.fillOval(x-13,y-13,26,26); g.setColor(INK); g.fillOval(x-9,y-9,18,18); }
            else corners(g,x,y,4,13);
        }
        String result=game.result(); String shortResult=result.contains("三次重复")?"和棋 · 三次重复（休闲规则）":result; String state=!result.isEmpty()?shortResult:(thinking?"AI 正在思考…":(game.turn()==1?"红方":"黑方")+"走棋"+(game.inCheck(game.turn())?" · 将军！":""));
        text(g,state,500,1140,33,true,true);
        String detail=saveNote.isEmpty()?note:saveNote; text(g,detail,500,1174,23,false,true);
        button(g,"返回",42,1204,164,58,"exit",false); button(g,"新局",230,1204,164,58,"new",false);
        button(g,"悔棋",418,1204,164,58,"undo",false); button(g,"翻转",606,1204,164,58,"flip",false);
        button(g,ai&&game.turn()!=human&&!thinking&&result.isEmpty()?"重试":"说明",794,1204,164,58,ai&&game.turn()!=human&&!thinking&&result.isEmpty()?"retry":"help",false);
    }
    /** Only the last move's straight route, underneath pieces. No cross arms,
     * invented diagonal/elbow paths, or extension through the river's blank gap. */
    private void lastMoveGrid(Graphics2D g,int from,int to) {
        int x1=BX+from%9*S,y1=BY+from/9*S,x2=BX+to%9*S,y2=BY+to/9*S;
        int width=4;
        g.setColor(INK);
        if(y1==y2) g.fillRect(Math.min(x1,x2),y1-width/2,Math.abs(x2-x1),width);
        else if(x1==x2) {
            int lo=Math.min(y1,y2),hi=Math.max(y1,y2);
            if(from%9==0 || from%9==8) g.fillRect(x1-width/2,lo,width,hi-lo);
            else {
                int upper=Math.min(hi,BY+4*S),lower=Math.max(lo,BY+5*S);
                if(upper>lo) g.fillRect(x1-width/2,lo,width,upper-lo);
                if(hi>lower) g.fillRect(x1-width/2,lower,width,hi-lower);
            }
        }
    }
    /** Only filled axis-aligned rectangles; none can intersect the glyph disc. */
    private void corners(Graphics2D g,int x,int y,int thickness,int length) {
        g.setColor(INK);
        for(int dx:new int[]{-1,1}) for(int dy:new int[]{-1,1}) {
            int edgeX=x+dx*46, edgeY=y+dy*46;
            g.fillRect(dx<0?edgeX:edgeX-length,dy<0?edgeY:edgeY-thickness,length,thickness);
            g.fillRect(dx<0?edgeX:edgeX-thickness,dy<0?edgeY:edgeY-length,thickness,length);
        }
    }
    private void marker(Graphics2D g,int x,int y,boolean left,boolean right) {
        for(int dx:new int[]{-1,1}) { if(dx==-1&&!left||dx==1&&!right) continue; for(int dy:new int[]{-1,1}) { line(g,x+dx*8,y+dy*8,x+dx*20,y+dy*8,2); line(g,x+dx*8,y+dy*8,x+dx*8,y+dy*20,2); } }
    }
    private void drawSetup(Graphics2D g) {
        heading(g,"开一局新棋 · 确认后替换当前棋局");
        text(g,"选择对弈方式",60,197,36,true,false);
        button(g,"人机对弈",60,245,420,106,"ai",nextAi); button(g,"双人对弈",520,245,420,106,"pvp",!nextAi);
        text(g,nextAi?"离线思考，无需 WiFi":"两位棋友在同一台 Kindle 上轮流落子",60,401,29,false,false);
        if(nextAi) {
            text(g,"我的执子",60,491,36,true,false);
            button(g,"执红 · 先手",60,543,420,96,"red",nextHuman==1); button(g,"执黑 · 后手",520,543,420,96,"black",nextHuman==-1);
            text(g,"AI 难度",60,714,36,true,false);
            button(g,"入门",60,767,266,92,"level1",nextLevel==1); button(g,"标准",367,767,266,92,"level2",nextLevel==2); button(g,"进阶",674,767,266,92,"level3",nextLevel==3);
            text(g,"轻量本地搜索 · 不是专业竞技引擎",60,912,28,false,false);
        } else {
            text(g,"红方先行 · 支持随时翻转棋盘",60,568,34,true,false);
            text(g,"双圈白子代表红方，实心黑子代表黑方。",60,645,29,false,false);
            text(g,"棋子朝向不自动翻转，避免落子时画面跳动。",60,709,29,false,false);
        }
        line(g,60,1030,940,1030,2); text(g,"当前棋局将被新局替换；返回可保留原局。",500,1085,29,false,true);
        button(g,"返回原局",60,1150,420,94,"cancel",false); button(g,"开始对弈",520,1150,420,94,"begin",true);
    }
    private void drawHelp(Graphics2D g) {
        heading(g,"对弈说明 · 专为墨水屏设计");
        String[] lines={"操作","点选己方棋子，再点击标出的合法落点。","粗四角框为选中，细角标可吃，小黑点可走。","上一手仅加粗直走线；斜走不额外画线。","规则","马走日（蹩腿），象走田（塞眼、不过河）。","士、将不出九宫；炮隔一子吃子；兵过河可横走。","禁止送将和将帅照面；将死、困毙均判负。","和棋采用休闲规则：三次同局面、连续120个","半回合未吃子判和；不作竞赛长将长捉裁决。","悔棋与保存","双人退一手；人机退回你的上一回合。","每次落子自动保存；返回应用后暂停 AI。","执黑时 AI 红方先行。新局会替换旧存档。"};
        int y=195;
        for(String s:lines) { boolean title=s.length()<=5; text(g,s,60,y,title?34:28,title,false); y+=title?58:56; }
        button(g,"返回棋局",60,1150,880,94,"cancel",true);
    }
}
