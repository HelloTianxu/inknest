package com.slisea.words;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Properties;

/**
 * Offline, explicitly committed generated definitions. Production directory:
 * /mnt/us/kindle-diy/words/enhancements. No automatic writes happen on get/has;
 * the UI must call save only after explicit user approval. No endpoint or API
 * credential is part of this format. Up to 20000 records, 64 KiB UTF-8 content
 * each. Reads never silently reset corrupt/foreign files. Atomic rename support
 * is required; unsupported filesystems fail without destroying the old entry.
 */
public final class EnhancementStore {
    private static final String MAGIC = "slisea.words.enhancement";
    private static final int MAX_RECORDS = 20000;
    private static final int MAX_CONTENT = 64 * 1024;
    private static final int MAX_FILE = 512 * 1024; // Standard Properties escaping overhead.
    private final Path directory;

    public static final class Entry {
        public final String word;
        public final String content;
        public final String model;
        public final String promptVersion;
        public final long generatedAt;

        public Entry(String word, String content, String model, String promptVersion, long generatedAt) {
            this.word = key(word);
            if (content == null || content.trim().isEmpty() || content.length() > MAX_CONTENT)
                throw new IllegalArgumentException("Invalid enhancement content");
            // Content may contain paragraphs and tabs, but not other control codes.
            AiSettings.Storage.text(content.replace("\n", " ").replace("\r", " ").replace("\t", " "),
                    MAX_CONTENT, "Invalid enhancement content");
            if (content.getBytes(StandardCharsets.UTF_8).length > MAX_CONTENT)
                throw new IllegalArgumentException("Enhancement content exceeds 64 KiB UTF-8");
            AiSettings.Storage.text(model, 200, "Invalid enhancement model");
            AiSettings.Storage.text(promptVersion, 100, "Invalid enhancement prompt version");
            if (model.trim().isEmpty() || promptVersion.trim().isEmpty())
                throw new IllegalArgumentException("Enhancement source metadata is required");
            if (generatedAt < 0 || generatedAt > 253402300799999L)
                throw new IllegalArgumentException("Invalid enhancement generation time");
            this.content = content;
            this.model = model.trim();
            this.promptVersion = promptVersion.trim();
            this.generatedAt = generatedAt;
        }
    }

    public EnhancementStore(File directory) throws IOException {
        synchronized (AiSettings.Storage.LOCK) {
            this.directory = AiSettings.Storage.path(directory);
            AiSettings.Storage.directory(this.directory, false);
            countRecords();
        }
    }

    public Entry get(String word) throws IOException {
        String normalized = key(word);
        synchronized (AiSettings.Storage.LOCK) {
            byte[] bytes = AiSettings.Storage.read(file(normalized), MAX_FILE);
            return bytes == null ? null : decode(bytes, normalized);
        }
    }

    public boolean has(String word) throws IOException { return get(word) != null; }

    /** The sole persistence operation: call only on an explicit user commit. */
    public void save(Entry entry) throws IOException {
        if (entry == null) throw new IllegalArgumentException("Enhancement entry is required");
        synchronized (AiSettings.Storage.LOCK) {
            Path target = file(entry.word);
            byte[] next = encode(entry);
            byte[] previous = AiSettings.Storage.read(target, MAX_FILE);
            if (previous != null) decode(previous, entry.word);
            int count = countRecords();
            if (previous == null && count >= MAX_RECORDS)
                throw new IOException("Enhancement record limit reached");
            AiSettings.Storage.atomic(target, previous, next, MAX_FILE, false);
        }
    }

    private int countRecords() throws IOException {
        AiSettings.Storage.check(directory);
        int count = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path path : stream) {
                if (Files.isSymbolicLink(path)) throw new IOException("Symbolic link rejected");
                // Count every directory entry, including foreign files, to bound scanning.
                if (++count > MAX_RECORDS) throw new IOException("Enhancement record limit reached");
            }
        }
        return count;
    }

    private Path file(String normalized) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder(64);
            char[] hex = "0123456789abcdef".toCharArray();
            for (byte value : digest) {
                name.append(hex[(value & 255) >>> 4]);
                name.append(hex[value & 15]);
            }
            return directory.resolve(name.toString() + ".properties");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by Java", impossible);
        }
    }

    private static String key(String word) {
        AiSettings.Storage.text(word, 128, "Invalid enhancement word");
        String normalized = word.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > 128)
            throw new IllegalArgumentException("Invalid enhancement word");
        return normalized;
    }

    private static byte[] encode(Entry entry) throws IOException {
        Properties p = new Properties();
        p.setProperty("magic", MAGIC);
        p.setProperty("version", "1");
        p.setProperty("word", entry.word);
        p.setProperty("content", entry.content);
        p.setProperty("model", entry.model);
        p.setProperty("promptVersion", entry.promptVersion);
        p.setProperty("generatedAt", Long.toString(entry.generatedAt));
        return AiSettings.Storage.encode(p, MAX_FILE);
    }

    private static Entry decode(byte[] bytes, String expectedWord) throws IOException {
        try {
            Properties p = AiSettings.Storage.properties(bytes, 7);
            if (p.size() != 7 || !MAGIC.equals(p.getProperty("magic"))
                    || !"1".equals(p.getProperty("version"))
                    || !expectedWord.equals(p.getProperty("word")))
                throw new IllegalArgumentException();
            String time = p.getProperty("generatedAt");
            if (time == null || time.length() > 15) throw new IllegalArgumentException();
            long generatedAt = Long.parseLong(time);
            if (!Long.toString(generatedAt).equals(time)) throw new IllegalArgumentException();
            Entry entry = new Entry(p.getProperty("word"), p.getProperty("content"),
                    p.getProperty("model"), p.getProperty("promptVersion"), generatedAt);
            if (!entry.word.equals(expectedWord)) throw new IllegalArgumentException();
            return entry;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid enhancement record; original file preserved");
        }
    }
}
