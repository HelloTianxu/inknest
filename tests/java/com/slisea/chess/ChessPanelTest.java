package com.slisea.chess;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Headless screenshots use the production Swing renderer, not a UI mockup. */
public final class ChessPanelTest {
    private static ChessPanel panel;
    private static int assertions;
    private static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); assertions++; System.out.println("PASS "+name); }
    private static Object field(String name) throws Exception { Field f=ChessPanel.class.getDeclaredField(name); f.setAccessible(true); return f.get(panel); }
    private static ChessGame game() throws Exception { return (ChessGame)field("game"); }
    private static BufferedImage paint(String file) throws Exception {
        BufferedImage image=new BufferedImage(panel.getWidth(),panel.getHeight(),BufferedImage.TYPE_INT_RGB); Graphics2D g=image.createGraphics();
        try { panel.paint(g); } finally { g.dispose(); }
        if(file!=null) { File out=new File(file); if(!out.getParentFile().isDirectory()&&!out.getParentFile().mkdirs()) throw new IOException("mkdir"); ImageIO.write(image,"png",out); }
        return image;
    }
    private static void tap(int x,int y) throws Exception { panel.dispatchEvent(new MouseEvent(panel,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),0,x,y,1,false)); paint(null); }
    public static void main(final String[] args) throws Exception {
        final Throwable[] error=new Throwable[1];
        SwingUtilities.invokeAndWait(new Runnable(){ public void run(){ try {
            panel=new ChessPanel(null,new Runnable(){ public void run(){} }); panel.setSize(1000,1280); panel.activate();
            paint(args.length>0?args[0]+"/chess-board.png":null);
            tap(300,1233); check(field("screen").equals("setup"),"new opens confirmation/setup");
            paint(args.length>0?args[0]+"/chess-setup.png":null);
            tap(700,290); tap(700,1190); check(!(Boolean)field("ai"),"same-device PvP starts");
            tap(116,786); check((Integer)field("selected")==54,"red pawn selected");
            paint(args.length>0?args[0]+"/chess-selected.png":null);
            tap(116,690); check(game().ply()==1&&game().pieceAt(45)==7,"legal destination plays move");
            tap(116,690); check(game().ply()==1,"wrong side cannot move red pawn");
            tap(116,498); tap(116,594); check(game().ply()==2&&game().pieceAt(36)==-7,"black PvP move");
            tap(500,1233); check(game().ply()==1,"PvP undo one ply");
            tap(680,1233); check((Boolean)field("flipped"),"flip orientation");
            // Black pawn at index 27 projects to col8,row6 after flip.
            tap(884,786); tap(884,690); check(game().ply()==2,"flipped touch maps back to correct square");
            tap(860,1233); check(field("screen").equals("help"),"help opens"); tap(500,1190);
            tap(300,1233); tap(270,1190); check(game().ply()==2,"cancel new game preserves board");
            panel.setSize(800,1024); paint(null);
            panel.dispatchEvent(new MouseEvent(panel,MouseEvent.MOUSE_PRESSED,0,0,400,986,1,false)); check(game().ply()==1,"scaled viewport touch mapping");
            panel.deactivate(); int ply=game().ply(); panel.dispatchEvent(new MouseEvent(panel,MouseEvent.MOUSE_PRESSED,0,0,400,986,1,false)); check(game().ply()==ply,"inactive panel ignores touches");
        } catch(Throwable t){error[0]=t;} }});
        if(error[0]!=null) throw new AssertionError(error[0]);
        SwingUtilities.invokeAndWait(new Runnable(){ public void run(){ try {
            panel=new ChessPanel(null,new Runnable(){ public void run(){} }); panel.setSize(1000,1280);
            ChessGame fixture=new ChessGame(); fixture.play(new ChessGame.Move(54,45)); fixture.play(new ChessGame.Move(33,42));
            Field f=ChessPanel.class.getDeclaredField("game"); f.setAccessible(true); f.set(panel,fixture);
            BufferedImage marked=paint(args.length>0?args[0]+"/chess-lastmove-preview.png":null);
            // display col6,row3 -> col6,row4; the river occupies rows4..5.
            check((marked.getRGB(693,543)&0xffffff)==0,"last straight route is emphasized");
            check((marked.getRGB(747,596)&0xffffff)==0xffffff,"no horizontal cross arm for vertical move");
            check((marked.getRGB(690,470)&0xffffff)==0xffffff,"no extension behind move origin");
            check((marked.getRGB(735,541)&0xffffff)==0xffffff,"last move no longer draws square border");
            check((marked.getRGB(692,642)&0xffffff)==0xffffff,"river blank is not extended by last-move line");
            Field flipped=ChessPanel.class.getDeclaredField("flipped"); flipped.setAccessible(true); flipped.set(panel,true);
            marked=paint(null);
            check((marked.getRGB(309,744)&0xffffff)==0,"straight route follows flipped destination");
            check((marked.getRGB(308,642)&0xffffff)==0xffffff,"flipped river gap remains blank");
            flipped.set(panel,false);
            // A white destination piece must occlude the emphasis completely inside its disc.
            fixture=new ChessGame(); fixture.play(new ChessGame.Move(56,47)); f.set(panel,fixture);
            BufferedImage withLast=paint(null);
            int[] cells=new int[90]; for(int i=0;i<90;i++) cells[i]=fixture.pieceAt(i);
            f.set(panel,ChessGame.fromPosition(cells,fixture.turn())); BufferedImage withoutLast=paint(null);
            boolean same=true; for(int y=667;y<713;y++) for(int x=285;x<331;x++) if(withLast.getRGB(x,y)!=withoutLast.getRGB(x,y)) same=false;
            check(same,"grid emphasis never overlays piece glyph interior");
            java.lang.reflect.Method grid=ChessPanel.class.getDeclaredMethod("lastMoveGrid",Graphics2D.class,int.class,int.class); grid.setAccessible(true);
            BufferedImage edges=new BufferedImage(1000,1280,BufferedImage.TYPE_INT_RGB); Graphics2D eg=edges.createGraphics();
            try {
                eg.setColor(Color.WHITE); eg.fillRect(0,0,1000,1280);
                grid.invoke(panel,eg,0,8); grid.invoke(panel,eg,8,89); grid.invoke(panel,eg,13,76);
                grid.invoke(panel,eg,54,37); // Horse: no invented elbow or diagonal.
            } finally { eg.dispose(); }
            check((edges.getRGB(100,210)&0xffffff)==0xffffff&&(edges.getRGB(884,1100)&0xffffff)==0xffffff,"route stops at actual endpoints");
            check((edges.getRGB(160,210)&0xffffff)==0&&(edges.getRGB(884,1040)&0xffffff)==0,"horizontal and edge vertical routes are drawn");
            check((edges.getRGB(500,642)&0xffffff)==0xffffff&&(edges.getRGB(500,550)&0xffffff)==0,"long vertical route preserves river gap");
            check((edges.getRGB(116,786)&0xffffff)==0xffffff&&(edges.getRGB(160,690)&0xffffff)==0xffffff,"non-straight move adds no route");
        } catch(Throwable t){error[0]=t;} }});
        if(error[0]!=null) throw new AssertionError(error[0]);
        final Thread[] worker=new Thread[1];
        SwingUtilities.invokeAndWait(new Runnable(){ public void run(){ try {
            panel=new ChessPanel(null,new Runnable(){ public void run(){} }); panel.setSize(1000,1280); panel.activate(); paint(null);
            tap(300,1233); tap(700,590); tap(190,810); tap(700,1190);
            check(game().turn()==1&&(Integer)field("human")==-1,"human black starts with AI red");
            worker[0]=(Thread)field("aiWorker");
        } catch(Throwable t){error[0]=t;} }});
        if(error[0]!=null) throw new AssertionError(error[0]);
        worker[0].join(4000); check(!worker[0].isAlive(),"AI panel worker terminates within bounded wait");
        SwingUtilities.invokeAndWait(new Runnable(){ public void run(){ try {
            check(game().ply()==1&&game().turn()==-1,"AI opening applied on EDT");
            // Black pawn moves in automatically flipped view; then immediately cancel via new game.
            paint(null); tap(884,786); tap(884,690); worker[0]=(Thread)field("aiWorker");
            tap(300,1233); tap(700,290); tap(700,1190);
            check(game().ply()==0&&!(Boolean)field("ai"),"new PvP game cancels old AI");
        } catch(Throwable t){error[0]=t;} }});
        if(error[0]!=null) throw new AssertionError(error[0]);
        worker[0].join(4000); check(!worker[0].isAlive(),"cancelled AI worker terminated");
        SwingUtilities.invokeAndWait(new Runnable(){ public void run(){ try { check(game().ply()==0,"stale AI callback cannot alter new game"); panel.deactivate(); } catch(Throwable t){error[0]=t;} }});
        if(error[0]!=null) throw new AssertionError(error[0]);
        Path dir=Files.createTempDirectory("inknest-chess-save-test-").toRealPath();
        try {
            File file=dir.resolve("game.txt").toFile(); ChessSave save=new ChessSave(file); check(save.load()==null,"missing save starts fresh");
            ChessGame g=new ChessGame(); g.play(g.legalMoves().get(0));
            String data=new ChessSave.State(g,true,-1,3,true).encode(); save.save(data); ChessSave.State s=save.load();
            check(s.ai&&s.human==-1&&s.level==3&&s.flipped&&s.game.encode().equals(g.encode()),"save roundtrip includes choices and history");
            save.save(new ChessSave.State(new ChessGame(),false,1,1,false).encode()); check(save.load().game.ply()==0,"existing save replaced atomically");
            Files.write(file.toPath(),"foreign file".getBytes("UTF-8")); boolean bad=false; try {save.load();} catch(IOException e){bad=true;} check(bad,"malformed save rejected");
            Files.delete(file.toPath()); Files.createSymbolicLink(file.toPath(),dir.resolve("outside")); bad=false; try {save.save(data);}catch(IOException e){bad=true;} check(bad&&!Files.exists(dir.resolve("outside")),"symlink save rejected without touching target");
            Files.delete(file.toPath());
            try(java.util.stream.Stream<Path> children=Files.list(dir)) { check(children.count()==0,"no temporary save residue"); }
        } finally {
            try(java.util.stream.Stream<Path> children=Files.list(dir)) { for(Path p:(Iterable<Path>)children::iterator) Files.delete(p); }
            Files.delete(dir); check(!Files.exists(dir),"temporary test directory removed");
        }
        System.out.println("PASS panel/save assertions="+assertions);
    }
}
