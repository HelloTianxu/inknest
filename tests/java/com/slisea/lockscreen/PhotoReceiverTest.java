package com.slisea.lockscreen;
import java.io.*;
import java.net.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.*;

public class PhotoReceiverTest {
    private static void check(boolean yes,String name){if(!yes)throw new AssertionError(name);System.out.println("PASS "+name);}
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("kindle-photos-test-").toFile();
        PhotoReceiver server=null;
        try{
            PhotoStore store=new PhotoStore(root);
            BufferedImage image=new BufferedImage(PhotoStore.WIDTH,PhotoStore.HEIGHT,BufferedImage.TYPE_BYTE_GRAY);
            ByteArrayOutputStream b=new ByteArrayOutputStream();ImageIO.write(image,"png",b);byte[] png=b.toByteArray();
            PhotoStore.validatePng(png);check(true,"valid grayscale PNG");
            byte[] damaged=png.clone();damaged[20]^=1;boolean refused=false;
            try{PhotoStore.validatePng(damaged);}catch(IOException e){refused=true;}check(refused,"CRC rejects corrupt image");
            refused=false;try{store.get("../../etc/passwd");}catch(IOException e){refused=true;}check(refused,"path traversal rejected");
            ByteArrayOutputStream wrong=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_BYTE_GRAY),"png",wrong);
            refused=false;try{PhotoStore.validatePng(wrong.toByteArray());}catch(IOException e){refused=true;}check(refused,"wrong dimensions rejected");
            server=new PhotoReceiver(store,"<html>test</html>".getBytes("UTF-8"));int port=server.start(0);
            check(request(port,"GET / HTTP/1.1\r\nHost: localhost\r\n\r\n",null).startsWith("HTTP/1.1 200"),"page available");
            String headers="POST /api/photos HTTP/1.1\r\nHost: localhost\r\nContent-Length: "+png.length+"\r\nX-Pair-Code: ";
            String wrongCode=server.code().equals("00000000")?"00000001":"00000000";
            check(request(port,headers+wrongCode+"\r\n\r\n",null).startsWith("HTTP/1.1 403"),"unpaired upload refused");
            check(request(port,headers+server.code()+"\r\n\r\n",png).startsWith("HTTP/1.1 201"),"paired upload saved");
            check(store.list().size()==1,"exactly one photo saved");
            File override=new File(root,"native"); NativeScreensaver nativeScreen=new NativeScreensaver(override);
            nativeScreen.apply(store.get(store.list().get(0)));check(nativeScreen.applied(),"native override published");
            nativeScreen.restore();check(!override.exists(),"restore removes only owned override");
            override.mkdir();new File(override,"foreign.png").createNewFile();refused=false;
            try{nativeScreen.apply(store.get(store.list().get(0)));}catch(IOException e){refused=true;}
            check(refused && new File(override,"foreign.png").exists(),"foreign configuration protected");
            check(request(port,"POST /api/photos HTTP/1.1\r\nHost: attacker.invalid\r\nX-Pair-Code: "+server.code()+"\r\nContent-Length: 1\r\n\r\n",null).startsWith("HTTP/1.1 403"),"foreign Host rejected");
            check(request(port,"POST /api/photos HTTP/1.1\r\nHost: localhost\r\nOrigin: http://attacker.invalid\r\nX-Pair-Code: "+server.code()+"\r\nContent-Length: 1\r\n\r\n",null).startsWith("HTTP/1.1 403"),"foreign Origin rejected");
            check(request(port,"POST /api/photos HTTP/1.1\r\nHost: localhost\r\nX-Pair-Code: "+server.code()+"\r\nTransfer-Encoding: chunked\r\n\r\n",null).startsWith("HTTP/1.1 400"),"chunked upload rejected");
            Socket truncated=new Socket("127.0.0.1",port);
            try{truncated.setSoTimeout(5000);truncated.getOutputStream().write((headers+server.code()+"\r\n\r\n").getBytes("US-ASCII"));truncated.getOutputStream().write(png,0,8);truncated.shutdownOutput();check(truncated.getInputStream().read()==-1,"incomplete upload closes connection");}finally{truncated.close();}
            check(store.list().size()==1,"incomplete upload creates no file");
            check(request(port,"POST /api/photos HTTP/1.1\r\nHost: localhost\r\nX-Pair-Code: "+server.code()+"\r\nContent-Length: 999999999\r\n\r\n",null).startsWith("HTTP/1.1 413"),"oversize rejected before allocating");
            for(int i=1;i<PhotoStore.MAX_PHOTOS;i++)store.save(png);
            refused=false;try{store.save(png);}catch(IOException e){refused=true;}check(refused,"photo count bounded");
            store.delete(store.list().get(0));check(store.list().size()==11,"delete photo");
            Socket halfOpen=new Socket("127.0.0.1",port);
            try{halfOpen.setSoTimeout(5000);halfOpen.getOutputStream().write("GET / HTTP/1.1\r\n".getBytes("US-ASCII"));server.close();boolean closed;try{closed=halfOpen.getInputStream().read()==-1;}catch(SocketException reset){closed=true;}check(closed,"shutdown closes half-open connection");}finally{halfOpen.close();}
            check(!server.running(),"receiver shutdown");
            ServerSocket rebound=new ServerSocket(port);rebound.close();check(true,"port released");
        }finally{if(server!=null)server.close();delete(root);check(!root.exists(),"temporary files removed");}
    }
    private static String request(int port,String h,byte[] b)throws Exception{
        Socket s=new Socket("127.0.0.1",port);try{s.setSoTimeout(5000);s.getOutputStream().write(h.getBytes("US-ASCII"));if(b!=null)s.getOutputStream().write(b);s.getOutputStream().flush();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;while((n=s.getInputStream().read(buffer))>=0)out.write(buffer,0,n);return new String(out.toByteArray(),"UTF-8");}finally{s.close();}
    }
    private static void delete(File f)throws IOException{File[] kids=f.listFiles();if(kids!=null)for(File k:kids)delete(k);if(f.exists()&&!f.delete())throw new IOException("cleanup failed: "+f);}
}
