package com.slisea.words;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MIT project code. Dictionary data is independently licensed CC-BY-SA-4.0.
 * Keeps only the bounded index in memory. Markdown is returned as untrusted text:
 * callers must not interpret it as HTML or execute its scripts/links.
 * Missing keys return null; null/empty search matches all, nonpositive limits none.
 * close() is idempotent, prohibits further content reads, and holds no file handles.
 */
public final class WordDictionary implements Closeable {
    private static final long MAX_INDEX = 2L * 1024 * 1024;
    private static final int MAX_ENTRY = 64 * 1024;
    private static final int MAX_ENTRIES = 32768;
    private final File directory;
    private final File data;
    private final long dataLength;
    private final Map<String, Entry> entries;
    private final List<String> keys;
    private volatile boolean closed;

    private static final class Entry {
        final String display;
        final long offset;
        final int length;
        Entry(String display, long offset, int length) {
            this.display = display;
            this.offset = offset;
            this.length = length;
        }
    }

    public WordDictionary(File directory) throws IOException {
        if (directory == null) throw new IOException("Missing dictionary directory");
        this.directory = directory.getCanonicalFile();
        if (!this.directory.isDirectory()) throw new IOException("Not a dictionary directory");
        File index = checkedFile("index.tsv");
        this.data = checkedFile("content.dat");
        long indexLength = index.length();
        if (indexLength <= 0 || indexLength >= MAX_INDEX) throw new IOException("Index must be smaller than 2 MiB");
        this.dataLength = data.length();
        Map<String, Entry> loaded = new HashMap<String, Entry>();
        List<String> ordered = new ArrayList<String>();
        long expectedOffset = 0;
        long consumed = 0;
        String previous = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(index),
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)));
             RandomAccessFile content = new RandomAccessFile(data, "r")) {
            String line;
            while ((line = readLine(reader)) != null) {
                consumed += line.getBytes(StandardCharsets.UTF_8).length + 1L;
                if (consumed > indexLength || ordered.size() >= MAX_ENTRIES) throw new IOException("Index grew or has too many entries");
                String[] fields = line.split("\t", -1);
                if (fields.length != 4) throw new IOException("Index row must have four fields");
                String key = fields[0];
                validateField(key);
                validateField(fields[1]);
                if (!key.equals(key.toLowerCase(Locale.ROOT)) || (previous != null && previous.compareTo(key) >= 0))
                    throw new IOException("Keys must be unique, lowercase and sorted");
                long offset = decimal(fields[2]);
                long length = decimal(fields[3]);
                if (offset != expectedOffset || length < 0 || length > MAX_ENTRY
                        || offset > dataLength || length > dataLength - offset)
                    throw new IOException("Invalid content range for " + key);
                requireBoundary(content, offset, dataLength);
                requireBoundary(content, offset + length, dataLength);
                loaded.put(key, new Entry(fields[1], offset, (int) length));
                ordered.add(key);
                expectedOffset = offset + length;
                previous = key;
            }
        }
        if (ordered.isEmpty() || expectedOffset != dataLength || consumed != indexLength)
            throw new IOException("Incomplete dictionary index/content coverage");
        this.entries = Collections.unmodifiableMap(loaded);
        this.keys = Collections.unmodifiableList(ordered);
    }

    private File checkedFile(String name) throws IOException {
        File file = new File(directory, name);
        if (!file.getCanonicalFile().equals(file) || !file.isFile())
            throw new IOException("Dictionary component must be a regular local file: " + name);
        return file;
    }

    // ASCII LF only: reject CR, missing final LF, oversized lines before allocation.
    private static String readLine(BufferedReader reader) throws IOException {
        StringBuilder line = new StringBuilder();
        int c;
        while ((c = reader.read()) != -1) {
            if (c == '\n') return line.toString();
            if (c == '\r' || line.length() >= 2048) throw new IOException("Invalid or oversized index line");
            line.append((char) c);
        }
        if (line.length() != 0) throw new IOException("Index must end with LF");
        return null;
    }

    private static void validateField(String value) throws IOException {
        if (value.length() == 0 || !value.equals(value.trim()) || value.getBytes(StandardCharsets.UTF_8).length > 512)
            throw new IOException("Invalid index text field");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c) || c == '\u2028' || c == '\u2029')
                throw new IOException("Control character in index");
        }
    }

    private static long decimal(String text) throws IOException {
        if (text.length() == 0 || text.length() > 19 || (text.length() > 1 && text.charAt(0) == '0'))
            throw new IOException("Invalid decimal range");
        for (int i = 0; i < text.length(); i++)
            if (text.charAt(i) < '0' || text.charAt(i) > '9') throw new IOException("Invalid decimal range");
        try { return Long.parseLong(text); }
        catch (NumberFormatException e) { throw new IOException("Range overflow", e); }
    }

    private static void requireBoundary(RandomAccessFile file, long at, long size) throws IOException {
        if (at == size) return;
        file.seek(at);
        int b = file.read();
        if (b < 0 || (b >= 0x80 && b < 0xc2) || b > 0xf4) throw new IOException("Invalid UTF-8 entry boundary");
    }

    private static String normalize(String key) {
        // Keys generated by Python are casefolded. Common non-ASCII casefold
        // expansions supplement locale-independent lowercasing for user queries.
        return key == null ? "" : key.trim().toLowerCase(Locale.ROOT).replace("ß", "ss").replace('\u03c2', '\u03c3');
    }

    public List<String> words() { return keys; }
    public int size() { return keys.size(); }

    public String display(String key) {
        Entry entry = entries.get(normalize(key));
        return entry == null ? null : entry.display;
    }

    public String content(String key) throws IOException {
        if (closed) throw new IOException("Dictionary is closed");
        Entry entry = entries.get(normalize(key));
        if (entry == null) return null;
        checkedFile("content.dat");
        byte[] bytes = new byte[entry.length];
        try (RandomAccessFile file = new RandomAccessFile(data, "r")) {
            if (file.length() != dataLength) throw new IOException("Dictionary content changed size");
            file.seek(entry.offset);
            file.readFully(bytes);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new IOException("Malformed UTF-8 content for " + key, e);
        }
    }

    /** Prefix matches first, then other substring matches; stable index order. */
    public List<String> search(String query, int limit) {
        if (limit <= 0) return Collections.emptyList();
        String needle = normalize(query);
        List<String> result = new ArrayList<String>(Math.min(limit, keys.size()));
        for (String key : keys) {
            if (key.startsWith(needle)) result.add(key);
            if (result.size() == limit) return Collections.unmodifiableList(result);
        }
        for (String key : keys) {
            if (!key.startsWith(needle) && key.contains(needle)) result.add(key);
            if (result.size() == limit) break;
        }
        return Collections.unmodifiableList(result);
    }

    @Override public void close() { closed = true; }
}
