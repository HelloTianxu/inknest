package com.slisea.lockscreen;

import java.io.*;
import java.util.*;
import java.util.zip.CRC32;

/** Bounded photo storage; no shell or user-supplied paths. */
public final class PhotoStore {
    public static final int WIDTH = 1072, HEIGHT = 1448, MAX_BYTES = 2 * 1024 * 1024, MAX_PHOTOS = 12;
    private final File dir;
    public PhotoStore(File dir) throws IOException {
        this.dir = dir;
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建照片目录");
    }
    public synchronized List<String> list() {
        String[] names = dir.list();
        List<String> out = new ArrayList<String>();
        if (names != null) for (String name : names) if (validId(name)) out.add(name);
        Collections.sort(out);
        return out;
    }
    public static boolean validId(String id) { return id != null && id.matches("photo-[a-f0-9]{32}\\.png"); }
    public synchronized File get(String id) throws IOException {
        if (!validId(id)) throw new IOException("无效照片编号");
        File f = new File(dir, id);
        if (!f.isFile()) throw new IOException("照片不存在");
        return f;
    }
    public synchronized String save(byte[] bytes) throws IOException {
        validatePng(bytes);
        if (list().size() >= MAX_PHOTOS) throw new IOException("最多保存12张，请先删除照片");
        String id = "photo-" + UUID.randomUUID().toString().replace("-", "") + ".png";
        File tmp = new File(dir, id + ".new");
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            try { out.write(bytes); out.getFD().sync(); } finally { out.close(); }
            if (!tmp.renameTo(new File(dir, id))) throw new IOException("保存失败");
        } finally { if (tmp.exists() && !tmp.delete()) tmp.deleteOnExit(); }
        return id;
    }
    public synchronized void delete(String id) throws IOException {
        if (!get(id).delete()) throw new IOException("删除失败");
    }
    /** Validate dimensions, chunk boundaries and CRC before handing PNG to native renderer. */
    public static void validatePng(byte[] b) throws IOException {
        byte[] magic = {(byte)137,80,78,71,13,10,26,10};
        if (b.length < 57 || b.length > MAX_BYTES) throw new IOException("照片大小无效");
        for (int i=0;i<8;i++) if(b[i]!=magic[i]) throw new IOException("仅接受PNG图片");
        int at=8; boolean first=true, data=false, end=false;
        while(at < b.length) {
            if(b.length-at < 12) throw new IOException("PNG不完整");
            int n=integer(b,at);
            if(n<0 || n>b.length-at-12) throw new IOException("PNG块长度无效");
            String type=new String(b,at+4,4,"US-ASCII");
            CRC32 crc=new CRC32(); crc.update(b,at+4,n+4);
            if(crc.getValue()!=(((long)integer(b,at+8+n)) & 0xffffffffL)) throw new IOException("PNG校验失败");
            if(first) {
                if(!"IHDR".equals(type)||n!=13||integer(b,at+8)!=WIDTH||integer(b,at+12)!=HEIGHT)
                    throw new IOException("尺寸必须为1072×1448");
                int depth=b[at+16]&255, color=b[at+17]&255;
                if(depth!=8 || (color!=0 && color!=2 && color!=6) || b[at+18]!=0 || b[at+19]!=0 || b[at+20]!=0)
                    throw new IOException("不支持此PNG格式");
                first=false;
            } else if("IHDR".equals(type)) throw new IOException("重复PNG头");
            if("IDAT".equals(type)) data=true;
            if("IEND".equals(type)) { if(n!=0 || at+12!=b.length) throw new IOException("PNG结束无效"); end=true; }
            if("acTL".equals(type)) throw new IOException("不接受动画PNG");
            at += n+12;
        }
        if(!data||!end) throw new IOException("PNG缺少图片数据");
    }
    private static int integer(byte[] b,int p) { return (b[p]&255)<<24|(b[p+1]&255)<<16|(b[p+2]&255)<<8|(b[p+3]&255); }
}
