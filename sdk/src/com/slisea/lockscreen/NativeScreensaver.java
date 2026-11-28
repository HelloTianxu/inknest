package com.slisea.lockscreen;
import java.io.*;

/** Owns only a dedicated native override directory, never system screensaver assets. */
public final class NativeScreensaver {
    private final File dir;
    private final File marker;
    public NativeScreensaver(File dir){this.dir=dir;marker=new File(dir,".slisea-owned");}
    private void ownership()throws IOException{
        if(dir.exists() && !marker.isFile())throw new IOException("已有其他锁屏配置，拒绝覆盖");
        if(!dir.exists()){
            if(!dir.mkdirs())throw new IOException("无法创建原生锁屏目录");
            if(!marker.createNewFile())throw new IOException("无法记录目录所有权");
        }
        String[] names=dir.list();if(names==null)throw new IOException("无法读取锁屏目录");
        for(String name:names)if(!name.equals(".slisea-owned")&&!name.equals("bg_ss00.png")&&!name.equals("bg_ss00.png.new"))
            throw new IOException("目录存在其他文件，拒绝修改");
    }
    public synchronized void apply(File photo)throws IOException{
        byte[] png=read(photo); PhotoStore.validatePng(png); ownership();
        if(dir.getUsableSpace()<png.length+1024*1024L)throw new IOException("系统分区剩余空间不足");
        File tmp=new File(dir,"bg_ss00.png.new");
        try{
            FileOutputStream out=new FileOutputStream(tmp);
            try{out.write(png);out.getFD().sync();}finally{out.close();}
            if(!tmp.renameTo(new File(dir,"bg_ss00.png")))throw new IOException("原子发布失败");
        }finally{if(tmp.exists()&&!tmp.delete())tmp.deleteOnExit();}
    }
    public synchronized void restore()throws IOException{
        if(!dir.exists())return;
        ownership();
        for(String name:new String[]{"bg_ss00.png.new","bg_ss00.png",".slisea-owned"}){
            File f=new File(dir,name);if(f.exists()&&!f.delete())throw new IOException("恢复失败："+name);
        }
        if(!dir.delete())throw new IOException("无法移除自定义目录");
    }
    public boolean applied(){return marker.isFile()&&new File(dir,"bg_ss00.png").isFile();}
    public static byte[] read(File file)throws IOException{
        if(file.length()>PhotoStore.MAX_BYTES)throw new IOException("文件过大");
        FileInputStream in=new FileInputStream(file);ByteArrayOutputStream b=new ByteArrayOutputStream();
        try{byte[] block=new byte[8192];int n;while((n=in.read(block))>=0){if(b.size()+n>PhotoStore.MAX_BYTES)throw new IOException("文件过大");b.write(block,0,n);}return b.toByteArray();}finally{in.close();}
    }
}
