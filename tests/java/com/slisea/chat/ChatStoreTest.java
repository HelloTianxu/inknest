package com.slisea.chat;

import com.slisea.words.AiClient.Message;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Uses only the explicitly supplied, disposable test directory. */
public final class ChatStoreTest {
    private static int checks;
    interface Task { void run() throws Exception; }
    static void check(boolean yes, String what) { if (!yes) throw new AssertionError(what); checks++; }
    static void fails(Task task, String what) throws Exception {
        try { task.run(); } catch (IOException expected) { checks++; return; }
        catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("Accepted " + what);
    }
    static String repeated(String s, int n) { StringBuilder b = new StringBuilder(); for (int i=0;i<n;i++) b.append(s); return b.toString(); }
    static List<Message> pair(String a, String b) { return Arrays.asList(new Message("user",a),new Message("assistant",b)); }
    static Path file(Path dir, String id) { return dir.resolve(id + ".chat"); }
    static void unchanged(Path file, byte[] expected) throws Exception { check(Arrays.equals(Files.readAllBytes(file),expected),"old bytes preserved"); }

    public static void main(String[] args) throws Exception {
        Path root = java.nio.file.Paths.get(args[0]).toRealPath();
        Path dir = root.resolve("history");
        ChatStore replayStore=new ChatStore(root.resolve("replay-v2").toFile());
        ChatStore.Conversation replayConversation=replayStore.create("protocol","prompt");
        String replay=com.slisea.words.ChatReplay.encode("model","[{\"role\":\"assistant\",\"content\":\"answer\",\"reasoning_content\":\"private thinking\"}]","answer");
        replayConversation=replayStore.save(replayConversation.withMessages(Arrays.asList(new Message("user","question"),new Message("assistant","answer",replay))));
        ChatStore.Conversation recovered=new ChatStore(root.resolve("replay-v2").toFile()).load(replayConversation.id);
        check(recovered.messages.get(1).replay.equals(replay),"SCH2 preserves complete replay across restart");
        try(java.io.DataInputStream versionInput=new java.io.DataInputStream(Files.newInputStream(file(root.resolve("replay-v2"),replayConversation.id)))){check(versionInput.readInt()==0x53434832,"replay uses version2 format");}
        final ChatStore.Conversation replayBefore=recovered;
        fails(()->replayBefore.withMessages(Arrays.asList(new Message("user","q"),new Message("assistant","changed",replay))),"replay final must match visible answer");
        replayStore.save(recovered.withMessages(Collections.<Message>emptyList()));
        check(replayStore.load(recovered.id).messages.isEmpty(),"rollback removes replay together with answer");
        ChatStore store = new ChatStore(dir.toFile());
        check(store.list().isEmpty(),"empty history");
        check(store.summaries().isEmpty(),"empty summary history");
        check(Files.getPosixFilePermissions(dir).equals(PosixFilePermissions.fromString("rwx------")),"0700 directory");
        check(store.load(UUID.randomUUID().toString()) == null,"missing returns null");
        ChatStore.Conversation first = store.create("中文😀", "System\n你好");
        check(first.messages.isEmpty() && first.updated > 0,"create immediately persists empty conversation");
        check(first.id.equals(UUID.fromString(first.id).toString()),"canonical UUID");
        Path path = file(dir,first.id);
        check(Files.getPosixFilePermissions(path).equals(PosixFilePermissions.fromString("rw-------")),"0600 file");
        List<Message> input = new ArrayList<Message>(pair("hi\n😀", "answer\t中文"));
        ChatStore.Conversation proposed = first.withMessages(input).withTitle("new title");
        input.clear();
        check(proposed.messages.size()==2 && first.messages.isEmpty(),"defensive immutable copies");
        try { proposed.messages.clear(); throw new AssertionError("mutable list"); }
        catch (UnsupportedOperationException expected) { checks++; }
        ChatStore.Conversation saved = store.save(proposed);
        check(saved.updated > first.updated,"monotonically updated save");
        ChatStore.Conversation loaded = new ChatStore(dir.toFile()).load(first.id);
        check(loaded.title.equals("new title") && loaded.prompt.equals(first.prompt)
            && loaded.messages.get(0).content.equals("hi\n😀") && loaded.messages.get(1).content.equals("answer\t中文"),"roundtrip metadata and UTF8");
        byte[] original = Files.readAllBytes(path);
        fails(() -> store.save(first.withTitle("stale")),"same-instance stale snapshot"); unchanged(path,original);
        ChatStore.Conversation independent = new ChatStore(dir.toFile()).save(loaded.withTitle("newer"));
        fails(() -> store.save(saved.withTitle("stale")),"cross-instance stale snapshot");
        ChatStore.Conversation forged = new ChatStore.Conversation(first.id,"forged","",saved.updated,pair("u","a"));
        fails(() -> store.save(forged),"no loaded snapshot");
        ChatStore other = new ChatStore(root.resolve("other").toFile());
        fails(() -> other.save(independent),"snapshot from another directory");
        ChatStore.Conversation second = store.create("second","");
        ChatStore.Conversation newest = store.save(independent.withTitle("newest"));
        check(store.list().get(0).id.equals(newest.id),"updated descending");
        List<ChatStore.Summary> rows=store.summaries();
        check(rows.get(0).id.equals(newest.id) && rows.get(0).updated==newest.updated
            && rows.get(0).title.equals(newest.title) && rows.get(0).messageCount==2,"summary fields and descending order");
        check(rows.get(1).id.equals(second.id) && rows.get(1).messageCount==0,"empty conversation summary");
        try { rows.clear(); throw new AssertionError("mutable summary list"); }
        catch(UnsupportedOperationException expected) { checks++; }
        for(java.lang.reflect.Field field:ChatStore.Summary.class.getDeclaredFields()) {
            check(java.lang.reflect.Modifier.isFinal(field.getModifiers()),"summary fields final");
            check(field.getType()==String.class || field.getType()==long.class || field.getType()==int.class,
                "summary has no body, snapshot or enclosing-instance reference");
        }
        ChatStore.Conversation listed = store.list().get(0);
        store.save(listed.withTitle("list snapshot works")); checks++;
        original = Files.readAllBytes(path);
        for (String id : new String[]{"../victim","",first.id.toUpperCase(),"1-1-1-1-1",first.id+"/x",null}) {
            fails(() -> store.load(id),"bad load id"); fails(() -> store.delete(id),"bad delete id");
        }
        fails(() -> new ChatStore(root.resolve("a/../b").toFile()),"directory traversal");
        fails(() -> new ChatStore(new java.io.File("/mnt/us/test-chat")),"public partition");
        Files.createSymbolicLink(root.resolve("alias"),dir);
        fails(() -> new ChatStore(root.resolve("alias").toFile()),"symlink directory");
        fails(() -> new ChatStore(root.resolve("alias/sub").toFile()),"symlink ancestor");
        Path evil = file(dir,UUID.randomUUID().toString());
        Files.createSymbolicLink(evil,path);
        fails(() -> store.list(),"symlink entry");
        fails(() -> store.summaries(),"summary rejects symlink");
        fails(() -> store.load(evil.getFileName().toString().substring(0,36)),"symlink leaf read");
        fails(() -> store.delete(evil.getFileName().toString().substring(0,36)),"symlink leaf delete");
        Files.delete(evil); unchanged(path,original);
        Path bad = file(dir,UUID.randomUUID().toString());
        byte[] badBytes = new byte[]{0,1,2}; Files.write(bad,badBytes);
        fails(() -> store.list(),"corrupt list must explicitly fail");
        fails(() -> store.summaries(),"corrupt summary must explicitly fail");
        String badId = bad.getFileName().toString().substring(0,36);
        fails(() -> store.load(badId),"corrupt load"); fails(() -> store.delete(badId),"corrupt delete preserves record");
        unchanged(bad,badBytes); Files.delete(bad);
        Path foreign=root.resolve("foreign"); Files.write(foreign,new byte[]{7});
        Files.copy(foreign,dir.resolve("foreign.txt"));
        fails(() -> store.list(),"foreign entry"); Files.delete(dir.resolve("foreign.txt"));
        Files.createDirectory(dir.resolve("subdir")); fails(() -> store.list(),"directory entry"); Files.delete(dir.resolve("subdir"));
        for (String invalid : new String[]{"", " \t\n", "\u2003", "\uD800", "\uDC00", "bad\u0000"}) {
            fails(() -> newest.withTitle(invalid),"bad title");
            fails(() -> newest.withMessages(pair(invalid,"a")),"bad body");
        }
        fails(() -> store.create(null,""),"null title"); fails(() -> store.create("ok",null),"null prompt");
        fails(() -> store.create("x","\uD800"),"invalid prompt Unicode");
        fails(() -> newest.withMessages(null),"null messages");
        fails(() -> newest.withMessages(Arrays.asList(new Message("user","u"))),"half turn");
        fails(() -> newest.withMessages(Arrays.asList(new Message("assistant","a"),new Message("user","u"))),"wrong roles");
        fails(() -> newest.withMessages(Arrays.asList(new Message("system","p"),new Message("assistant","a"))),"saved system role");
        fails(() -> newest.withMessages(Arrays.asList(null,new Message("assistant","a"))),"null message");
        fails(() -> newest.withMessages(pair(null,"a")),"null content");
        fails(() -> newest.withTitle(repeated("中",86)),"UTF8 title >256");
        store.save(store.load(first.id).withTitle(repeated("a",256))); checks++;
        fails(() -> store.create("ok",repeated("a",16385)),"prompt >16KiB");
        ChatStore.Conversation promptMax=store.create("prompt",repeated("a",16384));
        check(promptMax.prompt.length()==16384,"prompt exact boundary"); store.delete(promptMax.id);
        ChatStore.Conversation limits=store.create("t", "");
        ChatStore.Conversation full=store.save(limits.withMessages(pair(repeated("a",65536),repeated("中",21845))));
        check(full.messages.get(0).content.length()==65536,"64KiB message boundary");
        final ChatStore.Conversation messageBase=full;
        fails(() -> messageBase.withMessages(pair(repeated("a",65537),"a")),"message >64KiB");
        fails(() -> messageBase.withMessages(pair(repeated("中",21846),"a")),"UTF8 message boundary");
        List<Message> total=new ArrayList<Message>(); total.addAll(pair(repeated("a",65536),repeated("a",65536)));
        total.addAll(pair(repeated("a",65536),repeated("a",65535)));
        full=store.save(full.withMessages(total)); check(full.messages.size()==4,"exact 256KiB aggregate including title");
        total.set(3,new Message("assistant",repeated("a",65536)));
        final ChatStore.Conversation totalBase=full;
        fails(() -> totalBase.withMessages(total),"aggregate overflow");
        List<Message> eighty=new ArrayList<Message>(); for(int i=0;i<40;i++) eighty.addAll(pair("u","a"));
        full=store.save(full.withMessages(eighty)); check(full.messages.size()==80,"80 messages accepted");
        eighty.addAll(pair("u","a"));
        final ChatStore.Conversation countBase=full;
        fails(() -> countBase.withMessages(eighty),"82 messages rejected");
        // External bytes changed without changing length/mtime: digest still rejects.
        ChatStore.Conversation snap=store.load(limits.id); Path lp=file(dir,limits.id);
        byte[] good=Files.readAllBytes(lp), changed=good.clone(); changed[changed.length-1]='b';
        java.nio.file.attribute.FileTime time=Files.getLastModifiedTime(lp);
        Files.write(lp,changed); Files.setLastModifiedTime(lp,time);
        fails(() -> store.save(snap.withTitle("stale")),"same-size same-mtime external edit"); unchanged(lp,changed);
        Files.write(lp,good);
        ChatStore.Conversation inodeSnap=store.load(limits.id);
        Path replacement=root.resolve("replacement"); Files.write(replacement,good);
        Files.setLastModifiedTime(replacement,Files.getLastModifiedTime(lp));
        Files.move(replacement,lp,StandardCopyOption.REPLACE_EXISTING);
        fails(() -> store.save(inodeSnap.withTitle("stale")),"same bytes replaced inode");
        ChatStore.Conversation deletedSnap=store.load(limits.id); store.delete(limits.id);
        fails(() -> store.save(deletedSnap),"deleted snapshot cannot resurrect");
        check(store.load(limits.id)==null,"delete removes record"); store.delete(limits.id); checks++;
        // Decode rejects trailing bytes, oversized/malformed encodings and wrong embedded UUID.
        for (int mode=0;mode<5;mode++) {
            byte[] malformed;
            if(mode==0) malformed=Arrays.copyOf(original,original.length+1);
            else if(mode==1) malformed=Arrays.copyOf(original,original.length-1);
            else { malformed=original.clone(); if(mode==2) malformed[8]='z'; if(mode==3) malformed[47]=(byte)255; if(mode==4) malformed[0]=0; }
            Files.write(path,malformed);
            fails(() -> store.load(first.id),"invalid record variant"); unchanged(path,malformed);
        }
        Files.write(path,original);
        Files.write(bad,new byte[ChatStore.MAX_TOTAL_BYTES+4097]);
        fails(() -> store.load(badId),"oversized physical record"); Files.delete(bad);
        while(store.list().size()<50) store.create("entry","");
        check(store.list().size()==50,"50 conversation boundary");
        fails(() -> store.create("overflow",""),"51st record");
        for(ChatStore.Conversation c:store.list()) store.delete(c.id);
        check(store.list().isEmpty(),"all records removed");
        try(java.nio.file.DirectoryStream<Path> entries=Files.newDirectoryStream(dir)) {
            check(!entries.iterator().hasNext(),"no temporary write residue");
        }
        check(!Files.exists(root.resolve("replacement")),"replacement consumed");
        Path budgetDir=root.resolve("budget"); ChatStore budgetStore=new ChatStore(budgetDir.toFile());
        List<Message> large=new ArrayList<Message>();
        large.addAll(pair(repeated("a",65536),repeated("a",65536)));
        large.addAll(pair(repeated("a",65536),repeated("a",65535)));
        ChatStore.Conversation last=null;
        for(int i=0;i<47;i++) last=budgetStore.save(budgetStore.create("t","").withMessages(large));
        final ChatStore.Conversation overflow=budgetStore.create("t","");
        byte[] emptyRecord=Files.readAllBytes(file(budgetDir,overflow.id));
        fails(() -> budgetStore.save(overflow.withMessages(large)),"12MiB global disk budget");
        unchanged(file(budgetDir,overflow.id),emptyRecord);
        budgetStore.save(last.withTitle("x")); checks++;
        budgetStore.delete(last.id);
        check(budgetStore.save(overflow.withMessages(large)).messages.size()==4,"deleting releases disk budget");
        long disk=0;
        try(java.nio.file.DirectoryStream<Path> files=Files.newDirectoryStream(budgetDir)) {
            for(Path p:files){check(p.getFileName().toString().endsWith(".chat"),"no staging residue after quota failure");disk+=Files.size(p);}
        }
        check(disk<=ChatStore.MAX_STORE_BYTES,"physical encoded records fit budget");
        // Near-full 12MiB data set and all 50 rows: browser must retain no bodies.
        for(int i=0;i<3;i++) budgetStore.create("empty", "");
        List<ChatStore.Summary> summaries=budgetStore.summaries();
        check(summaries.size()==50,"full history summary count");
        int populated=0; long previous=Long.MAX_VALUE;
        for(ChatStore.Summary row:summaries) {
            check(row.updated<=previous,"full summary sorted newest first");previous=row.updated;
            if(row.messageCount==4)populated++;else check(row.messageCount==0,"empty summary count");
        }
        check(populated==47,"full summary reports message counts without retaining content");
        check(disk>11L*1024*1024,"summary fixture exceeds 11MiB encoded history");
        Path bodyFile=file(budgetDir,overflow.id); byte[] beforeCorrupt=Files.readAllBytes(bodyFile);
        byte[] brokenBody=beforeCorrupt.clone();brokenBody[brokenBody.length-1]=(byte)255;
        Files.write(bodyFile,brokenBody);
        fails(() -> budgetStore.summaries(),"summary validates last message UTF8, not just headers");
        unchanged(bodyFile,brokenBody);Files.write(bodyFile,beforeCorrupt);
        check(budgetStore.summaries().size()==50,"summary reload after externally repaired body");
        System.out.println("ChatStoreTest: "+checks+" checks passed (private temporary storage only, maxHeap="
            +Runtime.getRuntime().maxMemory()+")");
    }
}
