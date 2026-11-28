package com.slisea.reader;
import java.io.File;
import java.net.URI;
public final class NativeBookUriTest {
    public static void main(String[] args) {
        String[] paths={"/mnt/us/documents/InkNest/book.txt", "/mnt/us/documents/InkNest/中文 书名.txt", "/mnt/us/documents/InkNest/100% #1.txt"};
        for(String path:paths) {
            URI uri=NativeBookUri.of(new File(path));
            if(!uri.toString().startsWith("file:///mnt/"))throw new AssertionError(uri);
            if(!uri.getPath().equals(path))throw new AssertionError(uri);
            if(uri.toASCIIString().contains(" ")||uri.toASCIIString().contains("中文"))throw new AssertionError(uri);
            System.out.println("PASS native URI "+uri.toASCIIString());
        }
    }
}
