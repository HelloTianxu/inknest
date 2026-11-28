package com.slisea.words;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Synthetic-only fixtures. Caller supplies a trap-cleaned temporary directory. */
public final class WordDictionaryTest {
    private static int checks;
    private interface Action { void run() throws Exception; }
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static void bad(Action action, String message) throws Exception {
        try { action.run(); throw new AssertionError("Accepted " + message); }
        catch (IOException expected) { checks++; }
    }
    private static File fixture(File root, String name, String index, byte[] content) throws IOException {
        File dir = new File(root, name);
        if (!dir.mkdir()) throw new IOException("Fixture directory exists");
        Files.write(new File(dir, "index.tsv").toPath(), index.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "content.dat").toPath(), content);
        return dir;
    }
    private static void rejects(File root, String name, String index, byte[] content) throws Exception {
        final File dir = fixture(root, name, index, content);
        bad(new Action() { public void run() throws Exception { new WordDictionary(dir); } }, name);
    }
    private static byte[] utf8(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--real".equals(args[0])) {
            long bytes = 0;
            int maximum = 0;
            try (WordDictionary dictionary = new WordDictionary(new File(args[1]))) {
                for (String word : dictionary.words()) {
                    String content = dictionary.content(word);
                    check(content != null, "read " + word);
                    int length = utf8(content).length;
                    maximum = Math.max(maximum, length);
                    bytes += length;
                }
                check(dictionary.size() == 7954, "real key count");
                check(bytes == 16031601, "real byte count");
                System.out.println("REAL entries=" + dictionary.size() + " bytes=" + bytes + " max_entry_bytes=" + maximum
                        + " max_heap=" + Runtime.getRuntime().maxMemory());
            }
            return;
        }
        File root = new File(args[0]);
        File converted = new File(args[1]);
        try (WordDictionary dictionary = new WordDictionary(converted)) {
            List<String> expected = Arrays.asList("alpha", "alphabet", "d/a", "empty", "omega", "strasse", "xalpha", "éclair");
            check(dictionary.words().equals(expected), "sorted lowercase keys");
            check(dictionary.size() == 8, "merged key count");
            check("Alpha".equals(dictionary.display("ALPHA")), "first display retained");
            check("### Meaning\n甲\u2028乙\u2029丙\n<script>not executed</script>\n\n---\n\nsecond\n\n---\n\nsecond".equals(dictionary.content("Alpha")), "all duplicate content retained");
            check("".equals(dictionary.content("empty")), "empty content preserved");
            check("street\n\n---\n\nroad".equals(dictionary.content("Straße")), "unicode casefold duplicates");
            check("slash word".equals(dictionary.content("D/A")), "word never used as path");
            check(dictionary.content("missing") == null && dictionary.display(null) == null, "missing returns null");
            check(dictionary.search("ALP", 9).equals(Arrays.asList("alpha", "alphabet", "xalpha")), "prefix then substring");
            check(dictionary.search("alp", 1).equals(Arrays.asList("alpha")), "limit");
            check(dictionary.search("", Integer.MAX_VALUE).equals(expected), "bounded allocation for huge limit");
            check(dictionary.search(null, 2).equals(expected.subList(0, 2)), "null query");
            check(dictionary.search("a", 0).isEmpty() && dictionary.search("a", -1).isEmpty(), "nonpositive limit");
            try { dictionary.words().add("bad"); throw new AssertionError("mutable words"); }
            catch (UnsupportedOperationException expectedFailure) { checks++; }
            try { dictionary.search("a", 1).clear(); throw new AssertionError("mutable search"); }
            catch (UnsupportedOperationException expectedFailure) { checks++; }
            Locale old = Locale.getDefault();
            try { Locale.setDefault(new Locale("tr", "TR")); check(dictionary.display("ALPHA").equals("Alpha"), "locale independence"); }
            finally { Locale.setDefault(old); }
            for (int i = 0; i < 500; i++) dictionary.content("alpha");
        }
        final WordDictionary closed = new WordDictionary(converted);
        closed.close(); closed.close();
        bad(new Action() { public void run() throws Exception { closed.content("alpha"); } }, "read after close");
        byte[] maximumBytes = new byte[65536];
        Arrays.fill(maximumBytes, (byte) 'x');
        File maximumEntry = fixture(root, "maximum-entry", "a\ta\t0\t65536\n", maximumBytes);
        try (WordDictionary dictionary = new WordDictionary(maximumEntry)) {
            check(dictionary.content("a").length() == 65536, "exact 64 KiB entry allowed");
        }
        File supplementary = fixture(root, "supplementary", "a\ta\t0\t4\n", utf8("😀"));
        try (WordDictionary dictionary = new WordDictionary(supplementary)) {
            check(dictionary.content("a").equals("😀"), "four-byte UTF-8 round trip");
        }
        rejects(root, "negative", "a\ta\t-1\t1\n", utf8("x"));
        rejects(root, "overflow", "a\ta\t9223372036854775808\t1\n", utf8("x"));
        rejects(root, "oversize", "a\ta\t0\t65537\n", new byte[65537]);
        rejects(root, "past-end", "a\ta\t0\t2\n", utf8("x"));
        rejects(root, "gap", "a\ta\t1\t1\n", utf8("xx"));
        rejects(root, "overlap", "a\ta\t0\t1\nb\tb\t0\t1\n", utf8("xx"));
        rejects(root, "uncovered", "a\ta\t0\t1\n", utf8("xx"));
        rejects(root, "duplicate", "a\ta\t0\t1\na\ta\t1\t1\n", utf8("xx"));
        rejects(root, "unsorted", "b\tb\t0\t1\na\ta\t1\t1\n", utf8("xx"));
        rejects(root, "uppercase", "A\tA\t0\t1\n", utf8("x"));
        rejects(root, "control", "a\ta\u0000\t0\t1\n", utf8("x"));
        rejects(root, "extra-column", "a\ta\t0\t1\tz\n", utf8("x"));
        rejects(root, "leading-zero", "a\ta\t00\t1\n", utf8("x"));
        rejects(root, "missing-lf", "a\ta\t0\t1", utf8("x"));
        rejects(root, "crlf", "a\ta\t0\t1\r\n", utf8("x"));
        rejects(root, "utf8-boundary", "a\ta\t0\t1\nb\tb\t1\t1\n", utf8("é"));
        final File malformed = fixture(root, "malformed", "a\ta\t0\t3\n", new byte[] {65, (byte) 0xc0, (byte) 0xaf});
        try (final WordDictionary dictionary = new WordDictionary(malformed)) {
            bad(new Action() { public void run() throws Exception { dictionary.content("a"); } }, "overlong UTF-8");
        }
        final File indexBad = fixture(root, "bad-index-utf8", "a\ta\t0\t1\n", utf8("x"));
        Files.write(new File(indexBad, "index.tsv").toPath(), new byte[] {(byte) 0xc0, (byte) 0xaf, 10});
        bad(new Action() { public void run() throws Exception { new WordDictionary(indexBad); } }, "malformed UTF-8 index");
        final File huge = fixture(root, "huge-index", "a\ta\t0\t1\n", utf8("x"));
        try (RandomAccessFile file = new RandomAccessFile(new File(huge, "index.tsv"), "rw")) { file.setLength(2 * 1024 * 1024); }
        bad(new Action() { public void run() throws Exception { new WordDictionary(huge); } }, "oversized index");
        final File symlink = new File(root, "symlink");
        check(symlink.mkdir(), "create symlink fixture");
        Files.write(new File(symlink, "index.tsv").toPath(), utf8("a\ta\t0\t1\n"));
        Files.createSymbolicLink(new File(symlink, "content.dat").toPath(), new File(huge, "content.dat").toPath());
        bad(new Action() { public void run() throws Exception { new WordDictionary(symlink); } }, "content symlink outside directory");
        final File mutated = fixture(root, "mutated", "a\ta\t0\t1\n", utf8("x"));
        try (final WordDictionary dictionary = new WordDictionary(mutated)) {
            Files.write(new File(mutated, "content.dat").toPath(), utf8("longer"));
            bad(new Action() { public void run() throws Exception { dictionary.content("a"); } }, "changed content length");
        }
        System.out.println("WordDictionaryTest passed checks=" + checks);
    }
}
