package com.slisea.reader;
import java.io.File;
import java.net.URI;
import java.net.URISyntaxException;
/** Kindle appmgr requires an explicit empty authority: file:/// not File.toURI's file:/. */
public final class NativeBookUri {
    private NativeBookUri() { }
    public static URI of(File file) {
        if (file == null) throw new NullPointerException("file");
        try { return new URI("file", "", file.getAbsolutePath(), null); }
        catch (URISyntaxException e) { throw new IllegalArgumentException("无效书籍路径", e); }
    }
}
