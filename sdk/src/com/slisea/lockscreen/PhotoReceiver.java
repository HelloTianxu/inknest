package com.slisea.lockscreen;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;

/** Single-request-at-a-time HTTP receiver: bounded bodies, socket deadline, explicit pairing. */
public final class PhotoReceiver implements Closeable {
    private final PhotoStore store;
    private final byte[] page;
    private final String code;
    private volatile ServerSocket server;
    private volatile Socket active;
    private Thread worker;
    private volatile long expires;
    private int denied;
    public PhotoReceiver(PhotoStore store, byte[] page) {
        this.store=store; this.page=page;
        this.code=String.format(Locale.US,"%08d",new SecureRandom().nextInt(100000000));
    }
    public String code() { return code; }
    public synchronized int start(int port) throws IOException {
        if(server!=null) return server.getLocalPort();
        server=new ServerSocket(); server.setReuseAddress(true); server.bind(new InetSocketAddress(port),2);
        server.setSoTimeout(1000); expires=System.currentTimeMillis()+15*60*1000L;
        worker=new Thread(new Runnable(){ public void run(){ loop(); }},"lockscreen-photo-receiver");
        worker.setDaemon(true); worker.start(); return server.getLocalPort();
    }
    public boolean running(){ return server!=null; }
    private void loop(){
        try {
            while(server!=null && System.currentTimeMillis()<expires){
                Socket s;
                ServerSocket listener=server;
                if(listener==null)break;
                try { s=listener.accept(); } catch(SocketTimeoutException e){ continue; }
                synchronized(this){
                    if(server!=listener){s.close();break;}
                    active=s;
                }
                try { s.setSoTimeout(4000); handle(s); } catch(IOException ignored) { }
                finally { try{s.close();}catch(IOException ignored){} active=null; }
            }
        }catch(IOException ignored){} finally{ close(); }
    }
    private void handle(Socket s) throws IOException {
        InputStream in=s.getInputStream(); OutputStream out=s.getOutputStream();
        long deadline=Math.min(expires,System.currentTimeMillis()+15000);
        String request=line(in,2048,deadline);
        String[] r=request.split(" ");
        if(r.length!=3 || !r[2].equals("HTTP/1.1") && !r[2].equals("HTTP/1.0")){ reply(out,400,"text/plain","Bad request".getBytes("UTF-8")); return; }
        Map<String,String> headers=new HashMap<String,String>(); int total=request.length();
        for(int count=0;;count++){
            String h=line(in,2048,deadline); total+=h.length();
            if(count>32 || total>8192) throw new IOException("headers too large");
            if(h.length()==0)break;
            int colon=h.indexOf(':'); if(colon<1)throw new IOException("bad header");
            String key=h.substring(0,colon).toLowerCase(Locale.US);
            if(headers.containsKey(key))throw new IOException("duplicate header");
            headers.put(key,h.substring(colon+1).trim());
        }
        if("GET".equals(r[0]) && "/".equals(r[1])) { reply(out,200,"text/html; charset=utf-8",page); return; }
        if(!"POST".equals(r[0]) || !"/api/photos".equals(r[1])){ reply(out,404,"text/plain",new byte[0]);return; }
        String host=headers.get("host"), origin=headers.get("origin");
        String expected=s.getLocalAddress().getHostAddress()+":"+s.getLocalPort();
        if(host==null || !(host.equals(expected) || (s.getLocalAddress().isLoopbackAddress() && host.equals("localhost")))
                || (origin!=null && !origin.equals("http://"+host))){reply(out,403,"text/plain",new byte[0]);return;}
        if(!code.equals(headers.get("x-pair-code"))){ denied++; reply(out,403,"text/plain","配对码不正确".getBytes("UTF-8"));if(denied>=10)close();return; }
        if(headers.containsKey("transfer-encoding")){reply(out,400,"text/plain",new byte[0]);return;}
        int size;
        try{size=Integer.parseInt(headers.get("content-length"));}catch(Exception e){size=-1;}
        if(size<1 || size>PhotoStore.MAX_BYTES){reply(out,413,"text/plain","文件过大".getBytes("UTF-8"));return;}
        byte[] body=new byte[size]; int at=0;
        while(at<size){if(System.currentTimeMillis()>deadline)throw new IOException("deadline"); int n=in.read(body,at,size-at);if(n<0)throw new EOFException();at+=n;}
        try{String id=store.save(body);reply(out,201,"text/plain",("已保存："+id+"，请在Kindle选择并应用").getBytes("UTF-8"));}
        catch(IOException e){reply(out,400,"text/plain",e.getMessage().getBytes("UTF-8"));}
    }
    private static String line(InputStream in,int max,long deadline)throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        while(b.size()<max){if(System.currentTimeMillis()>deadline)throw new IOException("deadline");int c=in.read();if(c<0)throw new EOFException();if(c==10)return new String(b.toByteArray(),"US-ASCII").replace("\r","");b.write(c);}throw new IOException("line too long");
    }
    private static void reply(OutputStream out,int status,String type,byte[] body)throws IOException{
        String h="HTTP/1.1 "+status+" Response\r\nContent-Type: "+type+"\r\nContent-Length: "+body.length+"\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nContent-Security-Policy: default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' blob: data:; connect-src 'self'; frame-ancestors 'none'\r\n\r\n";
        out.write(h.getBytes("US-ASCII"));out.write(body);out.flush();
    }
    public synchronized void close(){
        ServerSocket old=server;server=null;
        if(old!=null)try{old.close();}catch(IOException ignored){}
        Socket socket=active;if(socket!=null)try{socket.close();}catch(IOException ignored){}
    }
}
