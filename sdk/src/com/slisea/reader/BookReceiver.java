package com.slisea.reader;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.SecureRandom;
import java.util.*;

/** A single-worker, bounded HTTP upload window. Never fetches a remote URL. */
public final class BookReceiver implements Closeable {
    private static final long WINDOW_MS=15*60*1000L, REQUEST_MS=15000L;
    private final BookStore store;
    private final byte[] page;
    private final String code;
    private volatile ServerSocket server;
    private volatile Socket active;
    private volatile long expires;
    private int denied;
    private boolean started;
    public BookReceiver(BookStore store, byte[] page) {
        if(store==null || page==null)throw new NullPointerException();
        this.store=store; this.page=page.clone();
        code=String.format(Locale.US,"%08d",new SecureRandom().nextInt(100000000));
    }
    public String code(){return code;}
    /** port=0 requests an ephemeral port (tests); returns the actual listener port. */
    public synchronized int start(int port)throws IOException {
        if(server!=null)return server.getLocalPort();
        if(started)throw new IOException("接收窗口已关闭，请重新开启新的配对窗口");
        ServerSocket listener=new ServerSocket();
        try { listener.setReuseAddress(true);listener.bind(new InetSocketAddress(port),2);listener.setSoTimeout(1000); }
        catch(IOException e){listener.close();throw e;}
        server=listener;started=true;expires=System.nanoTime()+WINDOW_MS*1000000L;
        Thread worker=new Thread(new Runnable(){public void run(){loop();}},"inknest-book-receiver");
        worker.setDaemon(true);worker.start();return listener.getLocalPort();
    }
    public boolean running(){return server!=null && System.nanoTime()<expires;}
    private void loop(){
        try {
            while(running()) {
                ServerSocket listener=server;if(listener==null)break;
                Socket socket;
                try{socket=listener.accept();}catch(SocketTimeoutException idle){continue;}
                synchronized(this){if(server!=listener){socket.close();break;}active=socket;}
                try{socket.setSoTimeout(4000);handle(socket);}
                catch(IOException ignored){}
                finally{try{socket.close();}catch(IOException ignored){}active=null;}
            }
        }catch(IOException ignored){}finally{close();}
    }
    private void handle(Socket socket)throws IOException {
        InputStream in=socket.getInputStream();OutputStream out=socket.getOutputStream();
        long deadline=Math.min(expires,System.nanoTime()+REQUEST_MS*1000000L);
        String[] request=line(socket,in,2048,deadline).split(" ",-1);
        if(request.length!=3 || !("HTTP/1.1".equals(request[2])||"HTTP/1.0".equals(request[2]))) {
            reply(out,400,"text/plain; charset=utf-8","无效请求");return;
        }
        Map<String,String> headers=new HashMap<String,String>();int total=0;
        try {
            for(int count=0;;count++) {
                String h=line(socket,in,2048,deadline);total+=h.length()+2;
                if(count>32||total>8192)throw new IOException("请求头过大");
                if(h.length()==0)break;
                int colon=h.indexOf(':');
                if(colon<1)throw new IOException("无效请求头");
                String key=h.substring(0,colon).toLowerCase(Locale.US);
                if(!key.matches("[!#$%&'*+.^_`|~0-9a-z-]+")||headers.containsKey(key))
                    throw new IOException("拒绝重复或无效请求头");
                headers.put(key,h.substring(colon+1).trim());
            }
        }catch(IOException badHeaders){reply(out,400,"text/plain; charset=utf-8","无效或重复请求头");return;}
        String host=headers.get("host"),origin=headers.get("origin");
        if(!allowedHost(socket,host) || (origin!=null&&!origin.equals("http://"+host))) {
            reply(out,403,"text/plain; charset=utf-8","Host或Origin不允许");return;
        }
        if(headers.containsKey("transfer-encoding")){reply(out,400,"text/plain; charset=utf-8","不支持Transfer-Encoding");return;}
        if("GET".equals(request[0])&&"/".equals(request[1])) {reply(out,200,"text/html; charset=utf-8",page);return;}
        if(!"POST".equals(request[0])||!"/api/books".equals(request[1])) {reply(out,404,"text/plain; charset=utf-8","不存在");return;}
        if(!code.equals(headers.get("x-pair-code"))) {
            denied++;reply(out,403,"text/plain; charset=utf-8","配对码不正确");if(denied>=10)close();return;
        }
        String length=headers.get("content-length");int size=-1;
        if(length!=null&&length.matches("[0-9]{1,10}"))try{size=Integer.parseInt(length);}catch(NumberFormatException ignored){}
        if(size<1||size>BookStore.MAX_BYTES){reply(out,413,"text/plain; charset=utf-8","书籍必须为1字节至256MiB");return;}
        String name;
        try{name=BookStore.safeName(decodeName(headers.get("x-book-name")));}
        catch(IOException e){reply(out,400,"text/plain; charset=utf-8",e.getMessage());return;}
        final int declaredSize=size;
        final long bodyDeadline=Math.min(expires,System.nanoTime()+10*60*1000000000L);
        final InputStream raw=in; final Socket connection=socket;
        InputStream body=new InputStream(){
            private long left=declaredSize;
            public int read()throws IOException{byte[] one=new byte[1];int n=read(one,0,1);return n<0?-1:one[0]&255;}
            public int read(byte[] b,int off,int len)throws IOException{
                if(left==0)return -1;
                if(!running())throw new IOException("接收窗口已关闭");
                long ms=(bodyDeadline-System.nanoTime())/1000000L;
                if(ms<=0)throw new SocketTimeoutException("上传超过10分钟或接收窗口已过期");
                connection.setSoTimeout((int)Math.min(30000,Math.max(1,ms)));
                int n=raw.read(b,off,(int)Math.min(left,len));
                if(n<0)throw new EOFException("上传正文未完整接收");
                left-=n;return n;
            }
        };
        try {BookStore.Book book=store.save(name,body,size);reply(out,201,"text/plain; charset=utf-8","已保存："+book.file.getName()+"。请在Kindle刷新书架。加密/DRM书籍仍需原生阅读器支持。");}
        catch(EOFException e){throw e;}
        catch(SocketTimeoutException e){throw e;}
        catch(IOException e){reply(out,400,"text/plain; charset=utf-8",e.getMessage());}
    }
    private static boolean allowedHost(Socket socket,String host) {
        if(host==null)return false;
        String address=socket.getLocalAddress().getHostAddress();
        String literal=(address.indexOf(':')>=0?"["+address+"]":address)+":"+socket.getLocalPort();
        return literal.equals(host)||(socket.getLocalAddress().isLoopbackAddress()&&("localhost:"+socket.getLocalPort()).equals(host));
    }
    /** Strict UTF8 percent decoding, unlike URLDecoder's replacement of malformed UTF8. */
    private static String decodeName(String encoded)throws IOException {
        if(encoded==null||encoded.length()>1024)throw new IOException("缺少或过长的书籍文件名");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        for(int i=0;i<encoded.length();i++) {
            char c=encoded.charAt(i);
            if(c=='%') {
                if(i+2>=encoded.length())throw new IOException("文件名URL编码无效");
                int a=Character.digit(encoded.charAt(++i),16),b=Character.digit(encoded.charAt(++i),16);
                if(a<0||b<0)throw new IOException("文件名URL编码无效");bytes.write(a*16+b);
            }else if(c<=127)bytes.write(c=='+'?' ':c);
            else throw new IOException("文件名须为URL编码UTF8");
        }
        try{return Charset.forName("UTF-8").newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray())).toString();}
        catch(CharacterCodingException e){throw new IOException("文件名不是有效UTF8");}
    }
    private static void remaining(Socket socket,long deadline)throws IOException {
        long ms=(deadline-System.nanoTime())/1000000L;
        if(ms<=0)throw new SocketTimeoutException("deadline");
        socket.setSoTimeout((int)Math.min(4000,Math.max(1,ms)));
    }
    private static String line(Socket socket,InputStream in,int max,long deadline)throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();boolean cr=false;
        while(b.size()<max){
            remaining(socket,deadline);int c=in.read();if(c<0)throw new EOFException();
            if(cr){if(c==10)return new String(b.toByteArray(),"US-ASCII");throw new IOException("必须使用CRLF");}
            if(c==13){cr=true;continue;}
            if(c<32||c>126)throw new IOException("无效HTTP字符");b.write(c);
        }
        throw new IOException("HTTP行过长");
    }
    private static void reply(OutputStream out,int status,String type,String text)throws IOException {reply(out,status,type,text.getBytes("UTF-8"));}
    private static void reply(OutputStream out,int status,String type,byte[] body)throws IOException {
        String h="HTTP/1.1 "+status+" Response\r\nContent-Type: "+type+"\r\nContent-Length: "+body.length
                +"\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer"
                +"\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self' http: https:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n\r\n";
        out.write(h.getBytes("US-ASCII"));out.write(body);out.flush();
    }
    public synchronized void close(){
        ServerSocket listener=server;server=null;
        if(listener!=null)try{listener.close();}catch(IOException ignored){}
        Socket socket=active;if(socket!=null)try{socket.close();}catch(IOException ignored){}
    }
}
