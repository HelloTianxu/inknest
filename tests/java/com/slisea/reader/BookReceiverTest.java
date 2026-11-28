package com.slisea.reader;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.lang.reflect.Field;
import java.util.*;

/** Standalone Java8 test; no firmware jars, external libraries, device or network downloads. */
public final class BookReceiverTest {
    private static int passed;
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);passed++;System.out.println("PASS "+name);}
    private interface Operation{void run()throws Exception;}
    private static void refused(Operation operation,String name)throws Exception {
        boolean rejected=false;try{operation.run();}catch(IOException expected){rejected=true;}check(rejected,name);
    }
    public static void main(String[] args)throws Exception {
        final File root=Files.createTempDirectory("inknest-books-test-").toFile();
        BookReceiver receiver=null,locked=null,expired=null,slow=null;
        try {
            final BookStore store=new BookStore(root);
            byte[] utf8="\ufeff第一章\r\n你好世界\r结束".getBytes("UTF-8");
            BookStore.Book book=store.save("测试.TXT",utf8);
            check("测试".equals(book.title)&&book.file.getName().equals("测试.txt"),"public Book file/title and normalized extension");
            check("第一章\n你好世界\n结束".equals(new String(Files.readAllBytes(book.file.toPath()),"UTF-8")),"UTF8 BOM and line endings normalized");
            BookStore.Book gb=store.save("国标.txt","中文GB18030：你好𠀀".getBytes("GB18030"));
            check("中文GB18030：你好𠀀".equals(new String(Files.readAllBytes(gb.file.toPath()),"UTF-8")),"GB18030 including four-byte character becomes UTF8");
            final byte[] text="新上传正文".getBytes("UTF-8");
            File foreign=new File(root,"existing.txt");Files.write(foreign.toPath(),"未知旧书".getBytes("UTF-8"));
            BookStore.Book duplicate=store.save("existing.txt",text);
            check(!duplicate.file.equals(foreign)&&"未知旧书".equals(new String(Files.readAllBytes(foreign.toPath()),"UTF-8")),"duplicate upload never overwrites unknown book");
            byte[] mobi=new byte[100];System.arraycopy("BOOKMOBI".getBytes("US-ASCII"),0,mobi,60,8);
            for(String ext:new String[]{"mobi","azw","azw3"})check(store.save("sample."+ext,mobi).file.isFile(),ext+" supported");
            check(store.save("sample.pdf","%PDF-1.7\nexample".getBytes("US-ASCII")).file.isFile(),"PDF supported");
            refused(new Operation(){public void run()throws Exception{store.save("../../escape.txt",text);}},"path traversal rejected");
            refused(new Operation(){public void run()throws Exception{store.save("bad\\path.txt",text);}},"backslash traversal rejected");
            refused(new Operation(){public void run()throws Exception{store.save(".hidden.txt",text);}},"hidden file rejected");
            refused(new Operation(){public void run()throws Exception{store.save("bad\u202ename.txt",text);}},"bidi format characters rejected");
            refused(new Operation(){public void run()throws Exception{store.save("bad.epub",text);}},"EPUB explicitly rejected");
            refused(new Operation(){public void run()throws Exception{store.save("bad.pdf",text);}},"fake PDF rejected");
            refused(new Operation(){public void run()throws Exception{store.save("bad.mobi",text);}},"fake MOBI rejected");
            refused(new Operation(){public void run()throws Exception{store.save("binary.txt",new byte[]{0,1,2});}},"binary TXT rejected");
            refused(new Operation(){public void run()throws Exception{store.save("empty.txt",new byte[0]);}},"empty file rejected");
            check(BookStore.MAX_BYTES==256*1024*1024,"256MiB upload limit configured");
            refused(new Operation(){public void run()throws Exception{store.save("large.txt",new ByteArrayInputStream(new byte[0]),(long)BookStore.MAX_BYTES+1);}},"oversized stream declaration rejected without allocation");
            Files.write(new File(root,"unfinished.part").toPath(),text);new File(root,"folder.txt").mkdir();
            Path link=new File(root,"symbolic.txt").toPath();Files.createSymbolicLink(link,foreign.toPath());
            int shelfSize=store.list().size();
            check(shelfSize==8,"shelf scans supported regular files only (not symlinks, folders or temp files)");
            BookStore.Book linkedDuplicate=store.save("symbolic.txt",text);
            check(!linkedDuplicate.file.toPath().equals(link)&&Files.isSymbolicLink(link),"existing symlink never overwritten");
            byte[] page="<!doctype html><title>Upload</title>".getBytes("UTF-8");
            receiver=new BookReceiver(store,page);page[0]='X';int port=receiver.start(0);
            check(receiver.code().matches("[0-9]{8}"),"eight digit pairing code");
            check(receiver.running()&&receiver.start(0)==port,"start idempotent while running");
            String home=request(port,"GET / HTTP/1.1\r\nHost: localhost:"+port+"\r\n\r\n",null);
            check(home.startsWith("HTTP/1.1 200")&&home.contains("<!doctype html>")&&!home.contains("测试")&&!home.contains(receiver.code()),"GET page cloned and leaks neither shelf nor code");
            check(home.contains("Referrer-Policy: no-referrer")&&home.contains("Cache-Control: no-store"),"browser privacy headers");
            check(status(request(port,"GET /api/books HTTP/1.1\r\nHost: localhost:"+port+"\r\n\r\n",null),404),"no unauthenticated shelf endpoint");
            check(status(request(port,"GET / HTTP/1.1\r\nHost: attacker.example\r\n\r\n",null),403),"page rejects foreign Host");
            check(status(request(port,"GET / HTTP/1.1\r\nHost: localhost\r\n\r\n",null),403),"Host must match actual listener port");
            String pair=receiver.code(),base=header(port,pair,"手机 书籍.txt",text.length);
            check(status(request(port,base+"\r\n",text),201),"paired URL-encoded Chinese name uploaded");
            check(status(request(port,header(port,pair,"reader.txt",text.length)+"Origin: http://127.0.0.1:"+port+"\r\n\r\n",text),201),"same Origin upload allowed");
            check(status(request(port,header(port,pair,"foreign.txt",text.length)+"Origin: https://attacker.invalid\r\n\r\n",null),403),"foreign Origin rejected");
            check(status(request(port,header(port,pair,"foreign.txt",text.length)+"Origin: null\r\n\r\n",null),403),"opaque Origin rejected");
            check(status(request(port,base+"Transfer-Encoding: chunked\r\n\r\n",null),400),"TE rejected even with Content-Length");
            check(status(request(port,base+"content-length: "+text.length+"\r\n\r\n",null),400),"case-insensitive duplicate header rejected");
            check(status(request(port,base+"Host: localhost:"+port+"\r\n\r\n",null),400),"duplicate Host rejected");
            check(status(request(port,header(port,pair,"large.txt",BookStore.MAX_BYTES+1)+"\r\n",null),413),"oversize rejected before reading body");
            check(status(request(port,header(port,pair,"empty.txt",0)+"\r\n",null),413),"zero Content-Length rejected");
            check(status(request(port,"POST /api/books HTTP/1.1\r\nHost: localhost:"+port+"\r\nX-Pair-Code: "+pair+"\r\nContent-Length: +12\r\nX-Book-Name: test.txt\r\n\r\n",null),413),"nondecimal Content-Length rejected");
            check(status(request(port,header(port,pair,"../../x.txt",text.length)+"\r\n",null),400),"percent encoded path traversal rejected");
            String badName="POST /api/books HTTP/1.1\r\nHost: localhost:"+port+"\r\nX-Pair-Code: "+pair+"\r\nContent-Length: 1\r\nX-Book-Name: ";
            check(status(request(port,badName+"%C0%AF.txt\r\n\r\n",null),400),"malformed UTF8 filename rejected");
            check(status(request(port,badName+"%ZZ.txt\r\n\r\n",null),400),"malformed percent encoding rejected");
            check(status(request(port,header(port,pair,"upload.epub",text.length)+"\r\n",text),400),"EPUB upload explicitly refused");
            int before=store.list().size();
            Socket truncated=new Socket("127.0.0.1",port);
            try{truncated.setSoTimeout(5000);truncated.getOutputStream().write((header(port,pair,"truncated.txt",text.length)+"\r\n").getBytes("US-ASCII"));truncated.getOutputStream().write(text,0,1);truncated.shutdownOutput();check(truncated.getInputStream().read()==-1,"truncated body closes connection");}finally{truncated.close();}
            check(store.list().size()==before,"truncated upload leaves no book");
            final Socket trickle=new Socket("127.0.0.1",port);
            Thread drip=new Thread(new Runnable(){public void run(){try{for(int i=0;i<20;i++){trickle.getOutputStream().write('G');trickle.getOutputStream().flush();Thread.sleep(1000);}}catch(Exception ended){}}},"book-deadline-test");
            try{trickle.setSoTimeout(18000);long start=System.nanoTime();drip.start();check(trickle.getInputStream().read()==-1&&(System.nanoTime()-start)/1000000<17000,"absolute 15-second deadline rejects slow trickle");}
            finally{trickle.close();drip.interrupt();drip.join(1500);check(!drip.isAlive(),"deadline test thread cleaned up");}
            locked=new BookReceiver(store,"page".getBytes("UTF-8"));int lockedPort=locked.start(0);String wrong=locked.code().equals("00000000")?"00000001":"00000000";
            for(int i=0;i<10;i++)check(status(request(lockedPort,header(lockedPort,wrong,"x.txt",1)+"\r\n",null),403),"wrong code attempt "+(i+1));
            check(!locked.running(),"ten wrong pairing codes close receiver");
            final BookReceiver closed=locked;refused(new Operation(){public void run()throws Exception{closed.start(0);}},"closed pairing window cannot reuse code");
            expired=new BookReceiver(store,new byte[0]);expired.start(0);Field expiration=BookReceiver.class.getDeclaredField("expires");expiration.setAccessible(true);expiration.setLong(expired,System.nanoTime()-1);
            check(!expired.running(),"15 minute window expiration enforced");expired.close();
            slow=new BookReceiver(store,new byte[0]);int slowPort=slow.start(0);
            Socket stalled=new Socket("127.0.0.1",slowPort);
            try{stalled.setSoTimeout(6000);stalled.getOutputStream().write("GET / HTTP/1.1\r\n".getBytes("US-ASCII"));long start=System.nanoTime();int first=stalled.getInputStream().read();check((first==-1||first=='H')&&(System.nanoTime()-start)/1000000<5500,"stalled request bounded by socket timeout");}finally{stalled.close();slow.close();}
            Socket active=new Socket("127.0.0.1",port);
            try{active.setSoTimeout(5000);active.getOutputStream().write("GET / HTTP/1.1\r\n".getBytes("US-ASCII"));Field current=BookReceiver.class.getDeclaredField("active");current.setAccessible(true);long until=System.nanoTime()+1000000000L;while(current.get(receiver)==null&&System.nanoTime()<until)Thread.yield();receiver.close();boolean ended;try{ended=active.getInputStream().read()==-1;}catch(SocketException reset){ended=true;}check(ended,"close shuts down active socket");}finally{active.close();}
            check(!receiver.running(),"receiver shutdown state");ServerSocket rebound=new ServerSocket(port);rebound.close();check(true,"listening port released");
            File[] remaining=root.listFiles();if(remaining!=null)for(File file:remaining)check(!file.getName().startsWith(".inknest-book-"),"no partial upload artifact: "+file.getName());
        }finally {
            if(receiver!=null)receiver.close();if(locked!=null)locked.close();if(expired!=null)expired.close();if(slow!=null)slow.close();
            delete(root);check(!root.exists(),"temporary test directory removed");
        }
        System.out.println("PASS total="+passed);
    }
    private static String header(int port,String code,String name,int size)throws Exception {
        return "POST /api/books HTTP/1.1\r\nHost: 127.0.0.1:"+port+"\r\nX-Pair-Code: "+code+"\r\nX-Book-Name: "+URLEncoder.encode(name,"UTF-8")+"\r\nContent-Length: "+size+"\r\n";
    }
    private static boolean status(String response,int status){return response.startsWith("HTTP/1.1 "+status+" ");}
    private static String request(int port,String headers,byte[] body)throws Exception {
        Socket socket=new Socket("127.0.0.1",port);
        try{socket.setSoTimeout(6000);OutputStream out=socket.getOutputStream();out.write(headers.getBytes("US-ASCII"));if(body!=null)out.write(body);out.flush();ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;try{while((n=socket.getInputStream().read(buffer))!=-1)bytes.write(buffer,0,n);}catch(SocketException reset){if(bytes.size()==0)throw reset;}return new String(bytes.toByteArray(),"UTF-8");}finally{socket.close();}
    }
    private static void delete(File file)throws IOException {
        if(!Files.isSymbolicLink(file.toPath())){File[] kids=file.listFiles();if(kids!=null)for(File child:kids)delete(child);}
        if(Files.exists(file.toPath(),LinkOption.NOFOLLOW_LINKS))Files.delete(file.toPath());
    }
}
