package com.slisea.reader;

import java.io.*;
import java.lang.reflect.Constructor;
import java.nio.file.*;
import java.util.*;

/** Standalone local management tests: no framework, device, network or retained fixtures. */
public final class BookManagementTest {
    private static int checks;
    private interface Job { void run() throws Exception; }
    private static void check(boolean pass, String text) { if (!pass) throw new AssertionError(text); checks++; System.out.println("PASS " + text); }
    private static void reject(Job job, String text) throws Exception { try { job.run(); } catch (IOException expected) { check(true, text); return; } throw new AssertionError(text); }
    private static BookStore.Book forged(File file) throws Exception {
        Constructor<BookStore.Book> c=BookStore.Book.class.getDeclaredConstructor(File.class,String.class);c.setAccessible(true);return c.newInstance(file,"forged");
    }
    private static void clean(Path path) throws IOException {
        if (Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)) try(DirectoryStream<Path> entries=Files.newDirectoryStream(path)) { for(Path entry:entries)clean(entry); }
        Files.deleteIfExists(path);
    }
    public static void main(String[] args) throws Exception {
        Path temp=Files.createTempDirectory("inknest-management-");
        try {
            File directory=temp.resolve("books").toFile();BookStore store=new BookStore(directory);
            byte[] body="原创测试文本。\n".getBytes("UTF-8");
            BookStore.Book original=store.save("original.txt",body), other=store.save("other.txt",body);
            File sdr=new File(directory,"original.sdr");check(sdr.mkdir(),"native reading directory fixture created");
            Files.write(new File(sdr,"reading-state").toPath(),new byte[]{1,2,3});
            BookStore.Book renamed=store.rename(original,"  墨巢：测试 & <html>  ");
            check("墨巢：测试 & <html>".equals(renamed.title),"rename trims display title and allows punctuation");
            check(renamed.file.equals(original.file)&&original.file.isFile(),"rename does not move original file");
            check(Arrays.equals(body,Files.readAllBytes(original.file.toPath())),"rename preserves body bytes");
            check(new File(sdr,"reading-state").isFile(),"rename preserves native reading data");
            BookStore again=new BookStore(directory);
            check("墨巢：测试 & <html>".equals(again.details(original).title),"title persists across store instances");
            check(again.list().get(0).file.isFile()&&again.list().size()==2,"metadata is hidden from shelf scan");
            store.rename(other,"墨巢：测试 & <html>");check(store.details(other).title.equals(renamed.title),"duplicate display titles permitted for distinct books");
            store.rename(other,"Cafe\u0301");check("Café".equals(store.details(other).title),"display title normalized to NFC");
            BookStore.Details detail=store.details(original);
            check("TXT".equals(detail.format)&&detail.bytes==body.length&&detail.modifiedAt>0,"details expose format size and modified time");
            check(detail.path.equals(original.file.getAbsolutePath())&&detail.hasReadingData,"details report real path and native data directory");
            reject(()->store.rename(original," "),"empty display title rejected");
            reject(()->store.rename(original,String.join("",Collections.nCopies(81,"字"))),"title above 80 characters rejected");
            reject(()->store.rename(original,"bad\n"),"control characters rejected before trimming");
            reject(()->store.rename(original,"bad\u202Ename"),"bidi format characters rejected");
            reject(()->store.rename(original,"path/name"),"path separators rejected");
            BookStore.Book duplicate=store.save("original.txt",body);check(!duplicate.file.equals(original.file)&&!duplicate.title.equals(renamed.title),"duplicate body uses distinct filename and independent title");
            File foreign=temp.resolve("outside.txt").toFile();Files.write(foreign.toPath(),body);
            reject(()->store.delete(forged(foreign)),"foreign book rejected");check(foreign.isFile(),"foreign file retained");
            File link=new File(directory,"link.txt");Files.createSymbolicLink(link.toPath(),foreign.toPath());
            reject(()->store.details(forged(link)),"book symlink rejected for details");
            reject(()->store.delete(forged(link)),"book symlink rejected for deletion");
            reject(()->store.rename(forged(link),"rename"),"book symlink rejected for rename");
            store.delete(original);
            check(!original.file.exists()&&new File(sdr,"reading-state").isFile(),"delete removes only body and retains native reading data");
            check(other.file.isFile()&&duplicate.file.isFile()&&foreign.isFile(),"delete preserves other books and foreign files");
            reject(()->store.details(original),"missing book details rejected");
            reject(()->store.rename(original,"missing"),"missing book rename rejected");
            reject(()->store.delete(original),"missing book delete rejected");
            BookStore.Book fresh=store.save("original.txt",body);check("original".equals(fresh.title),"deleted title metadata does not leak to new same-named body");
            File metadata=new File(directory,".inknest-titles.properties");byte[] good=Files.readAllBytes(metadata.toPath());
            Files.delete(metadata.toPath());Files.createSymbolicLink(metadata.toPath(),foreign.toPath());
            reject(()->store.rename(other,"blocked"),"metadata symlink rejects rename");
            reject(()->store.delete(other),"metadata symlink rejects delete before touching body");
            check(other.file.isFile()&&Arrays.equals(body,Files.readAllBytes(foreign.toPath())),"metadata symlink target and book untouched");
            check(store.list().size()==3,"bad metadata list falls back to filenames without losing shelf");
            Files.delete(metadata.toPath());Files.write(metadata.toPath(),"unknown=foreign\n".getBytes("UTF-8"));
            reject(()->store.rename(other,"blocked"),"foreign metadata rejected without overwrite");
            check(new String(Files.readAllBytes(metadata.toPath()),"UTF-8").equals("unknown=foreign\n"),"foreign metadata preserved");
            Files.write(metadata.toPath(),new byte[256*1024+1]);reject(()->store.details(other),"oversized metadata rejected");
            Files.write(metadata.toPath(),"version=inknest-titles-v1\ntitle.other.txt=\\uZZZZ\n".getBytes("UTF-8"));
            reject(()->store.rename(other,"blocked"),"malformed properties rejected");
            Files.write(metadata.toPath(),new byte[]{(byte)0xc3,(byte)0x28});
            reject(()->store.rename(other,"blocked"),"malformed UTF8 metadata rejected");
            Files.write(metadata.toPath(),"version=inknest-titles-v1\nunknown=field\n".getBytes("UTF-8"));
            reject(()->store.rename(other,"blocked"),"unknown metadata field rejected");
            Files.write(metadata.toPath(),"version=inknest-titles-v1\ntitle.other.txt=  bad  \n".getBytes("UTF-8"));
            reject(()->store.rename(other,"blocked"),"invalid persisted display name rejected");
            Files.write(metadata.toPath(),good);check("Café".equals(new BookStore(directory).details(other).title),"restored metadata remains readable");
            BookStore.Book stale=store.save("stale.txt",body);Files.delete(stale.file.toPath());Files.createSymbolicLink(stale.file.toPath(),foreign.toPath());
            reject(()->store.delete(stale),"stale Book replaced by symlink rejected");
            check(foreign.isFile(),"stale handle does not delete symlink destination");
            File fauxSdr=new File(directory,"other.sdr");Files.createSymbolicLink(fauxSdr.toPath(),sdr.toPath());
            check(!store.details(other).hasReadingData,"details do not follow native data symlink");
            BookStore.Book complete=store.save("complete.txt",body); store.rename(complete,"删除隐私测试");
            Path completeSdr=new File(directory,"complete.sdr").toPath(); Files.createDirectories(completeSdr.resolve("nested"));
            Files.write(completeSdr.resolve("state.mbp1"),body);Files.write(completeSdr.resolve("nested/note.mbs"),body);
            Path near=new File(directory,"complete-extra.sdr").toPath();Files.createDirectory(near);Files.write(near.resolve("keep"),body);
            store.delete(complete,true);
            check(!complete.file.exists()&&!Files.exists(completeSdr),"explicit delete removes body and nested exact sdr");
            check(Files.exists(near.resolve("keep")),"similar-prefix reading directory preserved");
            check("complete".equals(store.save("complete.txt",body).title),"complete delete removes display name metadata");
            BookStore.Book noSdr=store.save("no-reading.txt",body);store.delete(noSdr,true);
            check(!noSdr.file.exists(),"complete deletion succeeds when reading data absent");
            BookStore.Book shared=store.save("shared.txt",body);store.save("shared.pdf","%PDF-1.7\ntest".getBytes("US-ASCII"));
            reject(()->store.delete(shared,true),"same basename different format blocks reading-data delete");
            check(shared.file.isFile(),"shared-basename rejection preserves body");
            store.delete(shared,false);check(!shared.file.exists(),"shared-basename body-only deletion allowed");
            BookStore.Book unsafe=store.save("unsafe.txt",body);Path unsafeSdr=new File(directory,"unsafe.sdr").toPath();
            Files.createSymbolicLink(unsafeSdr,foreign.toPath());
            reject(()->store.delete(unsafe,true),"sdr root symlink rejected before body deletion");
            check(unsafe.file.isFile()&&foreign.isFile(),"sdr root symlink target and body preserved");
            Files.delete(unsafeSdr);Files.createDirectory(unsafeSdr);Files.write(unsafeSdr.resolve("normal"),body);
            Files.createSymbolicLink(unsafeSdr.resolve("outside"),foreign.toPath());
            reject(()->store.delete(unsafe,true),"nested sdr symlink blocks entire preflight");
            check(Files.exists(unsafeSdr.resolve("normal"))&&unsafe.file.isFile(),"failed tree preflight does not partly delete data");
            Files.delete(unsafeSdr.resolve("outside"));store.delete(unsafe,true);
            check(!unsafe.file.exists()&&!Files.exists(unsafeSdr)&&foreign.isFile(),"validated tree removed without touching outside file");
            BookStore.Book special=store.save("special.txt",body);Files.write(new File(directory,"special.sdr").toPath(),body);
            reject(()->store.delete(special,true),"non-directory sdr rejected");
            check(special.file.isFile(),"invalid sdr type preserves body");
            BookStore.Book deep=store.save("deep.txt",body);Path deepPath=new File(directory,"deep.sdr").toPath();
            for(int depth=0;depth<34;depth++){Files.createDirectory(deepPath);deepPath=deepPath.resolve("d");}
            reject(()->store.delete(deep,true),"excessive reading-tree depth rejected before deletion");
            check(deep.file.isFile(),"depth limit preserves body");
            for(File file:directory.listFiles())check(!file.getName().endsWith(".part"),"no temporary management artifact: "+file.getName());
        } finally { clean(temp); }
        check(!Files.exists(temp),"temporary management directory removed");
        System.out.println("PASS total="+checks);
    }
}
