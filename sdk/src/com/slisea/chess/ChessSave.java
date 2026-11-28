package com.slisea.chess;

import java.io.*;
import java.nio.file.Files;

/** Small, versioned local save. Never replaces a foreign/symlink destination. */
public final class ChessSave {
    private final File file;
    public ChessSave(File file) { this.file = file; }
    public static final class State {
        public final ChessGame game;
        public final boolean ai, flipped;
        public final int human, level;
        public State(ChessGame game, boolean ai, int human, int level, boolean flipped) {
            this.game=game; this.ai=ai; this.human=human; this.level=level; this.flipped=flipped;
        }
        public String encode() { return "INKNEST-CHESS-1\n"+(ai?1:0)+"\n"+human+"\n"+level+"\n"+(flipped?1:0)+"\n"+game.encode(); }
    }
    private void check() throws IOException {
        File parent=file.getAbsoluteFile().getParentFile();
        if (!parent.getCanonicalFile().equals(parent.getAbsoluteFile())) throw new IOException("存档目录含符号链接");
        if (Files.isSymbolicLink(file.toPath()) || !file.getCanonicalFile().equals(file.getAbsoluteFile())) throw new IOException("存档含符号链接");
        if (file.exists() && (!file.isFile() || file.length()>65536)) throw new IOException("存档格式或大小异常");
    }
    public synchronized State load() throws IOException {
        check(); if (!file.exists()) return null;
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        InputStream in=new FileInputStream(file);
        try { byte[] b=new byte[2048]; int n; while((n=in.read(b))!=-1) { if(out.size()+n>65536) throw new IOException("存档过大"); out.write(b,0,n); } } finally { in.close(); }
        try { return decode(new String(out.toByteArray(),"UTF-8")); }
        catch(IllegalArgumentException e) { throw new IOException("存档损坏，原文件已保留",e); }
    }
    public static State decode(String s) {
        String[] a=s.split("\n",6);
        if(a.length!=6 || !a[0].equals("INKNEST-CHESS-1") || !a[1].matches("[01]") || !a[2].matches("1|-1") || !a[3].matches("[123]") || !a[4].matches("[01]")) throw new IllegalArgumentException("Invalid save header");
        return new State(ChessGame.decode(a[5]),a[1].equals("1"),Integer.parseInt(a[2]),Integer.parseInt(a[3]),a[4].equals("1"));
    }
    public synchronized void save(String encoded) throws IOException {
        byte[] bytes=encoded.getBytes("UTF-8"); if(bytes.length>65536) throw new IOException("存档过大");
        check(); File parent=file.getAbsoluteFile().getParentFile();
        if(!parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建存档目录");
        check(); File tmp=File.createTempFile("chess-", ".tmp", parent);
        try {
            FileOutputStream out=new FileOutputStream(tmp);
            try { out.write(bytes); out.getFD().sync(); } finally { out.close(); }
            check(); if(!tmp.renameTo(file)) throw new IOException("无法原子替换存档");
        } finally { if(tmp.exists() && !tmp.delete()) throw new IOException("无法清理临时存档"); }
    }
}
