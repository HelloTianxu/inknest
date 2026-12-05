package com.slisea.words;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

/** Local-only executable regression suite; no network or device dependencies. */
public final class AiStorageTest {
    private static int checks;
    private static final String SECRET = "test-secret-never-echo-this";
    interface Action { void run() throws Exception; }

    public static void main(String[] args) throws Exception {
        Path root = new File(args[0]).getCanonicalFile().toPath();
        settings(root);
        reasoningSettings(root);
        enhancements(root);
        symlinks(root);
        concurrency(root);
        limits(root);
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            check(!paths.anyMatch(p -> p.getFileName().toString().endsWith(".tmp")), "no temporary residue");
        }
        System.out.println("AiStorageTest: " + checks + " checks passed (offline, Java 8 API)");
    }

    private static void settings(Path root) throws Exception {
        final File file = root.resolve("private/nested/ai.properties").toFile();
        check(!AiSettings.load(file).configured(), "missing settings are empty");
        check(!Files.exists(file.toPath().getParent()), "load does not create missing directories");
        final AiSettings settings = new AiSettings("  HTTPS://example.com/v1///  ", SECRET, " 模型😀 ");
        check(settings.baseUrl.equals("HTTPS://example.com/v1"), "URL trimmed without trailing slash");
        check(settings.configured() && !settings.insecure(), "HTTPS settings configured");
        check(!settings.toString().contains(SECRET), "toString does not disclose key");
        settings.save(file);
        AiSettings loaded = AiSettings.load(file);
        check(loaded.apiKey.equals(SECRET) && loaded.model.equals("模型😀"), "settings unicode roundtrip");
        check(Files.getPosixFilePermissions(file.toPath()).equals(PosixFilePermissions.fromString("rw-------")), "file 0600");
        check(Files.getPosixFilePermissions(file.toPath().getParent()).equals(PosixFilePermissions.fromString("rwx------")), "parent 0700");
        check(Files.getPosixFilePermissions(file.toPath().getParent().getParent()).equals(PosixFilePermissions.fromString("rwx------")), "new ancestor 0700");
        Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-r--r--"));
        Files.setPosixFilePermissions(file.toPath().getParent(), PosixFilePermissions.fromString("rwxr-xr-x"));
        AiSettings.load(file);
        check(Files.getPosixFilePermissions(file.toPath()).equals(PosixFilePermissions.fromString("rw-------")), "load repairs file permissions");
        check(Files.getPosixFilePermissions(file.toPath().getParent()).equals(PosixFilePermissions.fromString("rwx------")), "load repairs parent permissions");
        new AiSettings("http://127.0.0.1:8080/v1", "", "local").save(file);
        loaded = AiSettings.load(file);
        check(loaded.configured() && loaded.insecure() && loaded.apiKey.isEmpty(), "HTTP optional key for local endpoint");
        new AiSettings("", "", "").save(file);
        check(!AiSettings.load(file).configured(), "empty unconfigured roundtrip");
        check(!new AiSettings("https://host", "", "").configured(), "missing model unconfigured");
        check(!new AiSettings("", "", "model").configured(), "missing URL unconfigured");
        for (final String url : new String[] {"/", "https://", "file:///tmp/a", "ftp://host", "https://user:" + SECRET + "@host", "https://host?x=" + SECRET,
                "https://host#fragment", "https://host\r\nX:y", "\nhttps://host", "https://host/\u0000", "https://host/%0a", "https://host/%7f", "https://host:99999", "https://host:", "https://host:-1", "https://host/ space"}) {
            invalid(new Action() { public void run() { new AiSettings(url, SECRET, "m"); } });
        }
        for (final String key : new String[] {SECRET + "\r", SECRET + "\n", SECRET + "\u0000", repeat("a", 4097)})
            invalid(new Action() { public void run() { new AiSettings("https://host", key, "m"); } });
        invalid(new Action() { public void run() { new AiSettings("https://host", SECRET, repeat("m", 201)); } });
        invalid(new Action() { public void run() { new AiSettings("https://host", SECRET, "m\n"); } });
        invalid(new Action() { public void run() { new AiSettings(null, SECRET, "m"); } });
        invalid(new Action() { public void run() { new AiSettings("https://host", "\ud800", "m"); } });
        settings.save(file);
        final byte[] original = Files.readAllBytes(file.toPath());
        for (String property : new String[] {"version", "magic", "extra", "apiKey"}) {
            Properties p = properties(original);
            p.setProperty(property, property.equals("apiKey") ? SECRET + "\n" : "foreign");
            Files.write(file.toPath(), bytes(p));
            final byte[] corrupt = Files.readAllBytes(file.toPath());
            io(new Action() { public void run() throws Exception { AiSettings.load(file); } });
            io(new Action() { public void run() throws Exception { settings.save(file); } });
            check(Arrays.equals(corrupt, Files.readAllBytes(file.toPath())), "corrupt settings preserved");
        }
        for (String corrupt : new String[] {"apiKey=" + SECRET + "\n", "magic=\\uGGGG\napiKey=" + SECRET,
                new String(original, StandardCharsets.ISO_8859_1) + "\napiKey=" + SECRET + "\n"}) {
            Files.write(file.toPath(), corrupt.getBytes(StandardCharsets.ISO_8859_1));
            io(new Action() { public void run() throws Exception { AiSettings.load(file); } });
            io(new Action() { public void run() throws Exception { settings.save(file); } });
        }
        Files.write(file.toPath(), new byte[16385]);
        io(new Action() { public void run() throws Exception { AiSettings.load(file); } });
        io(new Action() { public void run() throws Exception { settings.save(file); } });
        Files.write(file.toPath(), original);
        final AiSettings escaped = new AiSettings("https://host", repeat("密", 4096), "m");
        io(new Action() { public void run() throws Exception { escaped.save(file); } });
        check(Arrays.equals(original, Files.readAllBytes(file.toPath())), "oversized encoded settings preserve original");
        io(new Action() { public void run() throws Exception {
            AiSettings.Storage.atomic(file.toPath(), new byte[] {1}, original, 16384, true);
        } });
        check(Arrays.equals(original, Files.readAllBytes(file.toPath())), "failed atomic compare preserves settings");
        final Path unrelated = root.resolve("unrelated-ancestor");
        Files.createDirectory(unrelated);
        Files.setPosixFilePermissions(unrelated, PosixFilePermissions.fromString("rwxr-xr-x"));
        settings.save(unrelated.resolve("new/private/ai.properties").toFile());
        check(Files.getPosixFilePermissions(unrelated).equals(PosixFilePermissions.fromString("rwxr-xr-x")), "save does not chmod unrelated ancestors");
        io(new Action() { public void run() throws Exception { settings.save(new File("/mnt/us/ai.properties")); } });
    }

    private static void reasoningSettings(Path root) throws Exception {
        final File file=root.resolve("reasoning-settings/ai.properties").toFile();
        check("default".equals(AiSettings.load(file).reasoningEffort),"missing config defaults effort");
        final AiSettings legacy=new AiSettings("https://host/v1",SECRET,"model");
        check("default".equals(legacy.reasoningEffort),"three argument constructor defaults effort");
        legacy.save(file);
        final byte[] old=Files.readAllBytes(file.toPath());
        check(properties(old).size()==5&&!properties(old).containsKey("reasoningEffort"),"legacy config remains exactly five fields");
        check("default".equals(AiSettings.load(file).reasoningEffort),"five-field config loads with default effort");
        for(String effort:new String[]{"low","medium","high","xhigh","max","default"}) {
            AiSettings next=new AiSettings(legacy.baseUrl,SECRET,legacy.model,effort);
            next.save(file);AiSettings loaded=AiSettings.load(file);Properties p=properties(Files.readAllBytes(file.toPath()));
            check(loaded.reasoningEffort.equals(effort)&&loaded.apiKey.equals(SECRET)&&loaded.model.equals(legacy.model),"reasoning effort and original settings roundtrip");
            check(p.size()==("default".equals(effort)?5:6),"only non-default effort adds sixth field");
            check("default".equals(effort)?!p.containsKey("reasoningEffort"):effort.equals(p.getProperty("reasoningEffort")),"stored effort canonical field");
            check(Files.getPosixFilePermissions(file.toPath()).equals(PosixFilePermissions.fromString("rw-------")),"effort file stays private");
        }
        // A manually written explicit default is valid, but a subsequent save omits it.
        Properties explicit=properties(old);explicit.setProperty("reasoningEffort","default");Files.write(file.toPath(),bytes(explicit));
        AiSettings.load(file).save(file);check(properties(Files.readAllBytes(file.toPath())).size()==5,"explicit default canonicalizes to legacy shape");
        for(final String effort:new String[]{null,"","auto","none","HIGH"," high","high ","low\n","\ud800",SECRET})
            invalid(new Action(){public void run(){new AiSettings("https://host",SECRET,"model",effort);}});
        for(String effort:new String[]{"","auto","none","HIGH"," high","high ","low\n","\ud800",SECRET}) {
            Properties invalid=properties(old);invalid.setProperty("reasoningEffort",effort);Files.write(file.toPath(),bytes(invalid));
            byte[] bad=Files.readAllBytes(file.toPath());
            io(new Action(){public void run()throws Exception{AiSettings.load(file);}});
            io(new Action(){public void run()throws Exception{legacy.save(file);}});
            check(Arrays.equals(bad,Files.readAllBytes(file.toPath())),"invalid effort config preserved on load and save");
        }
        for(int variant=0;variant<4;variant++) {
            Properties invalid=properties(old);
            if(variant==0)invalid.setProperty("unknown",SECRET); // Six properties must not mean arbitrary sixth key.
            if(variant==1){invalid.remove("model");invalid.setProperty("reasoningEffort","high");} // Five properties with missing required field.
            if(variant==2){invalid.setProperty("reasoningEffort","low");invalid.setProperty("unknown",SECRET);}
            if(variant==3){invalid.remove("apiKey");invalid.setProperty("unknown",SECRET);invalid.setProperty("reasoningEffort","medium");}
            Files.write(file.toPath(),bytes(invalid));byte[] bad=Files.readAllBytes(file.toPath());
            io(new Action(){public void run()throws Exception{AiSettings.load(file);}});
            io(new Action(){public void run()throws Exception{legacy.save(file);}});
            check(Arrays.equals(bad,Files.readAllBytes(file.toPath())),"unknown or missing field preserved");
        }
        Files.write(file.toPath(),(new String(old,StandardCharsets.ISO_8859_1)+"\nreasoningEffort=low\nreasoningEffort=high\n").getBytes(StandardCharsets.ISO_8859_1));
        io(new Action(){public void run()throws Exception{AiSettings.load(file);}});
        Files.write(file.toPath(),old);
        check("default".equals(AiSettings.load(file).reasoningEffort),"old format still readable after rejected variants");
    }

    private static void enhancements(Path root) throws Exception {
        final Path directory = root.resolve("enhancements");
        final EnhancementStore store = new EnhancementStore(directory.toFile());
        check(store.get("absent") == null && !store.has("absent"), "missing enhancement");
        for (String word : new String[] {" Hello ", "D/A", "../secret", "../../private", "苹果", "😀", "\\path\\file", "/absolute"}) {
            EnhancementStore.Entry entry = new EnhancementStore.Entry(word, "解释😀\nExamples:\n\t你好\r\n", "模型", "prompt-1", 100);
            store.save(entry);
            check(store.has(word), "saved enhancement present");
            EnhancementStore.Entry result = store.get(word);
            check(result.word.equals(entry.word) && result.content.equals(entry.content) && result.model.equals("模型")
                    && result.promptVersion.equals("prompt-1") && result.generatedAt == 100, "entry metadata roundtrip");
        }
        try (java.nio.file.DirectoryStream<Path> paths = Files.newDirectoryStream(directory)) {
            for (Path p : paths) check(p.getFileName().toString().matches("[0-9a-f]{64}\\.properties"), "hash-only filenames");
        }
        check(!Files.exists(root.resolve("secret")), "traversal word cannot escape directory");
        check(!Files.exists(root.resolve("absolute")), "absolute word cannot escape directory");
        store.save(new EnhancementStore.Entry("HELLO", "second version", "new-model", "prompt-2", 200));
        EnhancementStore.Entry changed = new EnhancementStore(directory.toFile()).get(" hello ");
        check(changed.content.equals("second version") && changed.generatedAt == 200 && changed.promptVersion.equals("prompt-2"), "explicit replace/reopen");
        final Path target = hashFile(directory, "hello");
        final byte[] original = Files.readAllBytes(target);
        for (final String content : new String[] {"", " \n", repeat("中", 21846), repeat("a", 65537), "bad\u0000", "\ud800"})
            invalid(new Action() { public void run() { new EnhancementStore.Entry("hello", content, "m", "v1", 0); } });
        for (final String word : new String[] {"", "  ", "a\n", repeat("a", 129)})
            invalid(new Action() { public void run() throws Exception { store.get(word); } });
        invalid(new Action() { public void run() { new EnhancementStore.Entry("a", "c", "", "v1", 0); } });
        invalid(new Action() { public void run() { new EnhancementStore.Entry("a", "c", "m", "", 0); } });
        invalid(new Action() { public void run() { new EnhancementStore.Entry("a", "c", "m", "v1", -1); } });
        check(Arrays.equals(original, Files.readAllBytes(target)), "invalid updates preserve previous record");
        store.save(new EnhancementStore.Entry("boundary", repeat("a", 65536), "m", "v1", 0));
        check(store.get("boundary").content.length() == 65536, "64 KiB inclusive boundary");
        for (String property : new String[] {"word", "magic", "version", "apiKey", "generatedAt", "content"}) {
            Properties p = properties(original);
            p.setProperty(property, property.equals("content") ? "" : SECRET);
            Files.write(target, bytes(p));
            byte[] corrupt = Files.readAllBytes(target);
            io(new Action() { public void run() throws Exception { store.get("hello"); } });
            io(new Action() { public void run() throws Exception { store.has("hello"); } });
            io(new Action() { public void run() throws Exception { store.save(new EnhancementStore.Entry("hello", "next", "m", "v", 0)); } });
            check(Arrays.equals(corrupt, Files.readAllBytes(target)), "foreign/corrupt record preserved");
        }
        Files.write(target, new byte[512 * 1024 + 1]);
        io(new Action() { public void run() throws Exception { store.get("hello"); } });
        Files.write(target, original);
        // Deterministic write failure: destination becomes a directory, not a regular record.
        final Path blocked = hashFile(directory, "blocked");
        Files.createDirectory(blocked);
        io(new Action() { public void run() throws Exception { store.save(new EnhancementStore.Entry("blocked", "c", "m", "v", 0)); } });
        check(Files.isDirectory(blocked) && Arrays.equals(original, Files.readAllBytes(target)), "failed save leaves earlier data intact");
    }

    private static void symlinks(Path root) throws Exception {
        final Path privateDir = root.resolve("symlink-private");
        Files.createDirectory(privateDir);
        final File realFile = privateDir.resolve("ai.properties").toFile();
        final AiSettings settings = new AiSettings("https://host", SECRET, "m");
        settings.save(realFile);
        final Path fileLink = root.resolve("settings-link");
        Files.createSymbolicLink(fileLink, realFile.toPath());
        io(new Action() { public void run() throws Exception { AiSettings.load(fileLink.toFile()); } });
        io(new Action() { public void run() throws Exception { settings.save(fileLink.toFile()); } });
        final Path parentLink = root.resolve("parent-link");
        Files.createSymbolicLink(parentLink, privateDir);
        io(new Action() { public void run() throws Exception { AiSettings.load(parentLink.resolve("missing").toFile()); } });
        io(new Action() { public void run() throws Exception { settings.save(parentLink.resolve("new/nested").toFile()); } });
        io(new Action() { public void run() throws Exception { new EnhancementStore(parentLink.toFile()); } });
        io(new Action() { public void run() throws Exception { AiSettings.load(parentLink.resolve("../symlink-private/ai.properties").toFile()); } });
        final Path directory = root.resolve("symlink-enhancements");
        final EnhancementStore store = new EnhancementStore(directory.toFile());
        final Path link = hashFile(directory, "linked");
        Files.createSymbolicLink(link, realFile.toPath());
        io(new Action() { public void run() throws Exception { store.get("linked"); } });
        io(new Action() { public void run() throws Exception { store.save(new EnhancementStore.Entry("linked", "c", "m", "v", 0)); } });
        check(AiSettings.load(realFile).apiKey.equals(SECRET), "symlink referent remains intact");
        final Path dangling = root.resolve("dangling");
        Files.createSymbolicLink(dangling, root.resolve("never-created"));
        io(new Action() { public void run() throws Exception { settings.save(dangling.toFile()); } });
        io(new Action() { public void run() throws Exception { new EnhancementStore(dangling.toFile()); } });
    }

    private static void concurrency(Path root) throws Exception {
        final Path directory = root.resolve("concurrent");
        final AtomicReference<Throwable> failed = new AtomicReference<Throwable>();
        Thread[] threads = new Thread[4];
        for (int i = 0; i < threads.length; i++) {
            final int index = i;
            threads[i] = new Thread(new Runnable() { public void run() {
                try {
                    EnhancementStore store = new EnhancementStore(directory.toFile());
                    for (int j = 0; j < 8; j++) {
                        store.save(new EnhancementStore.Entry("shared", "thread " + index, "m", "v" + j, j));
                        if (store.get("shared") == null) throw new AssertionError("lost committed entry");
                        new AiSettings("https://host", SECRET, "m" + index).save(root.resolve("concurrent-settings/ai.properties").toFile());
                    }
                } catch (Throwable e) { failed.compareAndSet(null, e); }
            }});
            threads[i].start();
        }
        for (Thread thread : threads) thread.join();
        if (failed.get() != null) throw new AssertionError("concurrent storage failed", failed.get());
        check(new EnhancementStore(directory.toFile()).get("shared") != null, "cross-instance JVM locking");
    }

    private static void limits(Path root) throws Exception {
        final Path directory = root.resolve("record-limit");
        final EnhancementStore store = new EnhancementStore(directory.toFile());
        store.save(new EnhancementStore.Entry("existing", "first", "m", "v", 0));
        for (int i = 1; i < 20000; i++) Files.createFile(directory.resolve("foreign-" + i));
        io(new Action() { public void run() throws Exception { store.save(new EnhancementStore.Entry("new", "c", "m", "v", 0)); } });
        store.save(new EnhancementStore.Entry("existing", "replacement", "m", "v", 1));
        check(store.get("existing").content.equals("replacement"), "replace remains allowed at 20000 records");
        Files.createFile(directory.resolve("one-too-many"));
        io(new Action() { public void run() throws Exception { new EnhancementStore(directory.toFile()); } });
    }

    private static Path hashFile(Path directory, String word) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(word.getBytes(StandardCharsets.UTF_8));
        StringBuilder name = new StringBuilder();
        for (byte b : hash) name.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return directory.resolve(name + ".properties");
    }
    private static Properties properties(byte[] bytes) throws Exception {
        Properties p = new Properties(); p.load(new ByteArrayInputStream(bytes)); return p;
    }
    private static byte[] bytes(Properties p) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); p.store(out, "test"); return out.toByteArray();
    }
    private static String repeat(String text, int n) {
        StringBuilder out = new StringBuilder(); for (int i = 0; i < n; i++) out.append(text); return out.toString();
    }
    private static void io(Action action) throws Exception { failure(action, IOException.class); }
    private static void invalid(Action action) throws Exception { failure(action, IllegalArgumentException.class); }
    private static void failure(Action action, Class<? extends Exception> expected) throws Exception {
        try { action.run(); } catch (Exception failure) {
            if (!expected.isInstance(failure)) throw failure;
            StringWriter trace = new StringWriter(); failure.printStackTrace(new PrintWriter(trace));
            check(!trace.toString().contains(SECRET), "error/cause must not disclose key");
            return;
        }
        throw new AssertionError("Expected " + expected.getSimpleName());
    }
    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description); checks++;
    }
}
