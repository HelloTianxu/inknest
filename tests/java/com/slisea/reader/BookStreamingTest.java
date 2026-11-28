package com.slisea.reader;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.lang.reflect.*;
/** Run with -Xmx64m: files are generated on demand, never allocated in one array. */
public final class BookStreamingTest {
    private static int count;
    private static void check(boolean yes,String name){if(!yes)throw new AssertionError(name);count++;System.out.println("PASS "+name);}
    private interface Job{void run()throws Exception;}
    private static void reject(Job j,String name)throws Exception{try{j.run();}catch(IOException expected){check(true,name);return;}throw new AssertionError(name);}
    private static InputStream generated(final long size, final boolean pdf) {
        return new InputStream(){long at;byte[] header;
            {try{header="%PDF-1.7\n".getBytes("US-ASCII");}catch(Exception e){throw new RuntimeException(e);}}
            public int read(){if(at>=size)return -1;return pdf&&at<header.length?header[(int)at++]&255:advance();}
            private int advance(){at++;return 'a';}
            public int read(byte[] b,int off,int len){if(at>=size)return -1;int n=(int)Math.min(len,size-at);Arrays.fill(b,off,off+n,(byte)'a');if(pdf&&at<header.length){int h=Math.min(n,header.length-(int)at);System.arraycopy(header,(int)at,b,off,h);}at+=n;return n;}
        };
    }
    private static void clean(Path p)throws IOException{if(Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS))try(DirectoryStream<Path> ds=Files.newDirectoryStream(p)){for(Path c:ds)clean(c);}Files.deleteIfExists(p);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("inknest-stream-test-");
        try{
            BookStore store=new BookStore(root.toFile());
            long txtSize=20L*1024*1024;
            BookStore.Book text=store.save("large.txt",generated(txtSize,false),txtSize);
            check(text.file.length()==txtSize,"20MiB TXT streams under 64MiB heap");
            BookStore.Book binary=store.save("limit.pdf",generated(BookStore.MAX_BYTES,true),BookStore.MAX_BYTES);
            check(binary.file.length()==BookStore.MAX_BYTES,"exact 256MiB binary accepted under 64MiB heap");
            reject(()->store.save("too-large.txt",generated(0,false),(long)BookStore.MAX_BYTES+1),"256MiB plus one refused before reading");
            reject(()->store.save("short.txt",generated(3,false),12),"truncated input rejected");
            check(!Files.exists(root.resolve("short.txt")),"truncated body never published");
            byte[] unicode="\ufeff中文\r\n𠀀\r结束\n".getBytes("UTF-8");
            InputStream tiny=new ByteArrayInputStream(unicode){@Override public synchronized int read(byte[] b,int o,int l){return super.read(b,o,Math.min(l,1));}};
            BookStore.Book u=store.save("unicode.txt",tiny,unicode.length);
            check("中文\n𠀀\n结束\n".equals(new String(Files.readAllBytes(u.file.toPath()),"UTF-8")),"one-byte reads preserve Unicode BOM and CRLF");
            byte[] gb="中文𠀀\r\n末尾".getBytes("GB18030");
            BookStore.Book g=store.save("gb.txt",new ByteArrayInputStream(gb),gb.length);
            check("中文𠀀\n末尾".equals(new String(Files.readAllBytes(g.file.toPath()),"UTF-8")),"strict GB18030 retry converts streaming file");
            final boolean[] closed={false};InputStream owned=new ByteArrayInputStream(new byte[]{65}){public void close(){closed[0]=true;}};
            store.save("owner.txt",owned,1);check(!closed[0],"caller input ownership preserved");
            reject(()->store.save("control.txt",new ByteArrayInputStream(new byte[]{65,0}),2),"streamed binary control rejected");
            Class<?> type=Class.forName("com.slisea.reader.BookStore$LimitedOutputStream");
            Constructor<?> ctor=type.getDeclaredConstructor(OutputStream.class);ctor.setAccessible(true);
            OutputStream limited=(OutputStream)ctor.newInstance(new ByteArrayOutputStream());
            Field used=type.getDeclaredField("count");used.setAccessible(true);used.setLong(limited,BookStore.MAX_BYTES-1L);
            limited.write(65);reject(()->limited.write(66),"converted byte output bound enforced");
            for(File f:root.toFile().listFiles())if(f.getName().endsWith(".part"))throw new AssertionError("temporary residue: "+f);
            check(true,"all success and failure temporary files cleaned");
        }finally{clean(root);}
        check(!Files.exists(root),"stream test directory removed");System.out.println("PASS streaming total="+count);
    }
}
