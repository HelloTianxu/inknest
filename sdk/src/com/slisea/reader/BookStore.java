package com.slisea.reader;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;

/** Local-only bookshelf. No shell, remote fetches, or Amazon library database access. */
public final class BookStore {
    public static final int MAX_BYTES = 256 * 1024 * 1024;
    public static final String DEFAULT_DIRECTORY = "/mnt/us/documents/InkNest";
    private final File dir;
    private static final String TITLES_FILE = ".inknest-titles.properties";
    private static final String TITLES_VERSION = "inknest-titles-v1";
    private static final int MAX_TITLES_BYTES = 256 * 1024;

    public static final class Details {
        public final String title, format, path;
        public final long bytes, modifiedAt;
        public final boolean hasReadingData;
        private Details(String title, File file, boolean hasReadingData) {
            this.title = title; this.format = extension(file.getName()).toUpperCase(Locale.US);
            this.path = file.getAbsolutePath(); this.bytes = file.length();
            this.modifiedAt = file.lastModified(); this.hasReadingData = hasReadingData;
        }
    }

    public static final class Book {
        public final File file;
        public final String title;
        private Book(File file, String title) { this.file = file; this.title = title; }
    }

    public BookStore() throws IOException { this(new File(DEFAULT_DIRECTORY)); }
    public BookStore(File directory) throws IOException {
        if (directory == null) throw new NullPointerException("directory");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建书籍目录");
        dir = directory.getCanonicalFile();
    }

    /** Scan only our directory, regular supported book files; do not follow symlinks. */
    public synchronized List<Book> list() {
        List<Book> books = new ArrayList<Book>();
        Properties titles;
        try { titles = readTitles(); }
        catch (IOException e) { titles = new Properties(); System.err.println("InkNest titles: " + e.getMessage()); }
        File[] files = dir.listFiles();
        if (files != null) for (File file : files) {
            if (Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)
                    && supported(extension(file.getName())) && file.length() <= MAX_BYTES)
                books.add(new Book(file, displayTitle(titles, file.getName())));
        }
        Collections.sort(books, new Comparator<Book>() {
            public int compare(Book a, Book b) { return a.file.getName().compareToIgnoreCase(b.file.getName()); }
        });
        return books;
    }

    /** Small-fixture compatibility API; network uploads use the streaming overload. */
    public Book save(String filename, byte[] body) throws IOException {
        if (body == null) throw new IOException("缺少书籍内容");
        return save(filename, new ByteArrayInputStream(body), body.length);
    }

    /** Bounded-memory ingest. Caller owns input; filesystem work never locks the shelf during upload. */
    public Book save(String filename, InputStream input, long size) throws IOException {
        String name = safeName(filename), ext = extension(name);
        if ("epub".equals(ext)) throw new IOException("EPUB不能直接阅读，请先转换为TXT、MOBI、AZW3或PDF");
        if (!supported(ext)) throw new IOException("仅支持TXT、MOBI、AZW、AZW3、PDF；EPUB需先转换");
        if (input == null || size < 1 || size > MAX_BYTES) throw new IOException("书籍必须为1字节至256MiB");
        long reserve = size + ("txt".equals(ext) ? Math.min((long)MAX_BYTES, size * 2) : 0) + 8 * 1024 * 1024L;
        if (dir.getUsableSpace() < reserve) throw new IOException("可用空间不足，需为原文件和TXT转换预留空间");
        File raw = File.createTempFile(".inknest-book-", ".part", dir), converted = null;
        try {
            try (FileOutputStream out = new FileOutputStream(raw)) {
                byte[] buffer = new byte[32768]; long left = size;
                while (left > 0) {
                    int n = input.read(buffer, 0, (int)Math.min(buffer.length, left));
                    if (n < 0) throw new EOFException("上传正文未完整接收");
                    if (n == 0) throw new IOException("输入流没有进展");
                    out.write(buffer, 0, n); left -= n;
                }
                out.getFD().sync();
            }
            File ready = raw;
            if ("txt".equals(ext)) {
                converted = File.createTempFile(".inknest-text-", ".part", dir);
                try { normalizeFile(raw, converted, "UTF-8"); }
                catch (CharacterCodingException invalidUtf8) {
                    try { normalizeFile(raw, converted, "GB18030"); }
                    catch (CharacterCodingException invalidGb) { throw new IOException("TXT不是有效UTF8或GB18030文本"); }
                }
                ready = converted;
            } else {
                byte[] header = new byte[78]; int at = 0;
                try (InputStream in = new FileInputStream(raw)) {
                    while (at < header.length) { int n = in.read(header, at, header.length - at); if (n < 0) break; at += n; }
                }
                if ("pdf".equals(ext)) {
                    if (at < 8 || !"%PDF-".equals(new String(header, 0, 5, "US-ASCII"))) throw new IOException("不是有效PDF文件");
                } else if (at < 78 || !"BOOKMOBI".equals(new String(header, 60, 8, "US-ASCII"))) {
                    throw new IOException("不是有效MOBI/AZW/AZW3文件（不支持KFX或重命名格式）");
                }
            }
            synchronized (this) {
                Properties titles;
                try { titles = readTitles(); }
                catch (IOException e) { titles = new Properties(); System.err.println("InkNest titles: " + e.getMessage()); }
                for (int attempt = 0; attempt < 32; attempt++) {
                    String candidate = attempt == 0 ? name : title(name) + "-" + UUID.randomUUID().toString().substring(0, 8) + "." + ext;
                    File target = new File(dir, candidate);
                    try { Files.move(ready.toPath(), target.toPath()); return new Book(target, displayTitle(titles, candidate)); }
                    catch (FileAlreadyExistsException collision) { /* never overwrite */ }
                }
            }
            throw new IOException("同名书籍冲突，请重试");
        } finally {
            try { if (converted != null) Files.deleteIfExists(converted.toPath()); }
            finally { Files.deleteIfExists(raw.toPath()); }
        }
    }

    private static void normalizeFile(File raw, File target, String encoding) throws IOException {
        CharsetDecoder decoder = Charset.forName(encoding).newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        try (Reader in = new BufferedReader(new InputStreamReader(new FileInputStream(raw), decoder), 16384);
             FileOutputStream file = new FileOutputStream(target)) {
            LimitedOutputStream limited = new LimitedOutputStream(file);
            Writer out = new BufferedWriter(new OutputStreamWriter(limited, "UTF-8"), 16384);
            char[] buffer = new char[8192], normalized = new char[8192];
            boolean first = true, previousCR = false; int n;
            while ((n = in.read(buffer)) != -1) {
                int used = 0;
                for (int i = 0; i < n; i++) {
                    char c = buffer[i];
                    if (first) { first = false; if (c == '\ufeff') continue; }
                    if (c == 0 || (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'))
                        throw new IOException("TXT包含二进制控制字符");
                    if (c == '\n' && previousCR) { previousCR = false; continue; }
                    previousCR = c == '\r'; normalized[used++] = previousCR ? '\n' : c;
                }
                out.write(normalized, 0, used);
            }
            out.flush();
            if (limited.count == 0) throw new IOException("TXT文本为空");
            file.getFD().sync();
        }
    }
    private static final class LimitedOutputStream extends OutputStream {
        private final OutputStream out; private long count;
        LimitedOutputStream(OutputStream out) { this.out = out; }
        @Override public void write(int b) throws IOException {
            if (count >= MAX_BYTES) throw new IOException("转换为UTF8后超过256MiB");
            out.write(b); count++;
        }
        @Override public void write(byte[] b, int off, int len) throws IOException {
            if (count + len > MAX_BYTES) throw new IOException("转换为UTF8后超过256MiB");
            out.write(b, off, len); count += len;
        }
        @Override public void flush() throws IOException { out.flush(); }
    }

    /** Changes only the shelf label; the original file and native reading data never move. */
    public synchronized Book rename(Book book, String displayName) throws IOException {
        File file = managedFile(book);
        String name = safeTitle(displayName);
        Properties titles = readTitles();
        titles.setProperty("title." + file.getName(), name);
        writeTitles(titles);
        return new Book(file, name);
    }

    /** Compatibility API: preserve reading data unless the caller explicitly requests removal. */
    public synchronized void delete(Book book) throws IOException { delete(book, false); }

    /** Delete exactly this body and optionally its basename.sdr, never follow symbolic links. */
    public synchronized void delete(Book book, boolean removeReadingData) throws IOException {
        File file = managedFile(book);
        Properties titles = readTitles();
        File sdr = new File(dir, title(file.getName()) + ".sdr");
        List<Path> readingPaths = new ArrayList<Path>();
        if (removeReadingData) {
            // Different formats with the same basename can share one .sdr; do not destroy another book's data.
            File[] siblings = dir.listFiles();
            if (siblings == null) throw new IOException("无法读取书架目录，未删除");
            for (File sibling : siblings) {
                if (!sibling.equals(file) && supported(extension(sibling.getName()))
                        && title(sibling.getName()).equalsIgnoreCase(title(file.getName())))
                    throw new IOException("同名的其他格式图书可能共用阅读记录，未删除；请先处理同名图书或取消删除阅读记录");
            }
            if (Files.exists(sdr.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                if (!dir.equals(sdr.getAbsoluteFile().getParentFile()) || Files.isSymbolicLink(sdr.toPath())
                        || !Files.isDirectory(sdr.toPath(), LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("阅读记录路径不是独立普通目录，未删除");
                collectReadingPaths(sdr.toPath(), sdr.toPath(), readingPaths, 0);
            }
        }
        // Preflight validates the entire tree before any user data is removed.
        boolean cleanup = titles.remove("title." + file.getName()) != null;
        boolean bodyRemoved = false;
        try {
            for (Path path : readingPaths) {
                if (Files.isSymbolicLink(path) || !path.toFile().getCanonicalFile().toPath().startsWith(sdr.toPath()))
                    throw new IOException("阅读记录路径发生变化：" + path);
                Files.delete(path);
            }
            if (removeReadingData && Files.exists(sdr.toPath(), LinkOption.NOFOLLOW_LINKS))
                throw new IOException("阅读记录仍有残留：" + sdr);
            managedFile(book); Files.delete(file.toPath()); bodyRemoved = true;
            if (cleanup) writeTitles(titles);
        } catch (IOException e) {
            throw new IOException((bodyRemoved ? "正文已删除，但显示名或阅读记录清理未完成："
                    : "删除未完成，正文保留；阅读记录可能已部分删除：") + e.getMessage(), e);
        }
    }

    private static void collectReadingPaths(Path root, Path path, List<Path> paths, int depth) throws IOException {
        if (depth > 32 || paths.size() >= 4096) throw new IOException("阅读记录目录超过安全清理限额，未删除");
        if (Files.isSymbolicLink(path) || !path.toFile().getCanonicalFile().toPath().startsWith(root))
            throw new IOException("阅读记录包含符号链接或越界路径，未删除：" + path);
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
                for (Path child : entries) collectReadingPaths(root, child, paths, depth + 1);
            }
        } else if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("阅读记录包含特殊文件，未删除：" + path);
        }
        if (paths.size() >= 4096) throw new IOException("阅读记录目录超过安全清理限额，未删除");
        paths.add(path); // postorder: children before directories
    }

    public synchronized Details details(Book book) throws IOException {
        File file = managedFile(book);
        Properties titles = readTitles();
        File sdr = new File(dir, title(file.getName()) + ".sdr");
        return new Details(displayTitle(titles, file.getName()), file,
                Files.isDirectory(sdr.toPath(), LinkOption.NOFOLLOW_LINKS));
    }

    private File managedFile(Book book) throws IOException {
        if (book == null || book.file == null) throw new IOException("未选择图书");
        File file = book.file.getAbsoluteFile();
        if (!dir.equals(file.getParentFile()) || !dir.equals(file.getCanonicalFile().getParentFile())
                || !supported(extension(file.getName()))
                || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("图书不存在或不是书架内的普通文件，请刷新书架");
        safeName(file.getName());
        return file;
    }

    private static String safeTitle(String value) throws IOException {
        if (value == null) throw new IOException("显示名不能为空");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c) || Character.isSurrogate(c)
                    || Character.getType(c) == Character.FORMAT || c == '/' || c == '\\')
                throw new IOException("显示名禁止控制字符、方向标记或路径分隔符");
        }
        String name = Normalizer.normalize(value.trim(), Normalizer.Form.NFC);
        if (name.length() == 0 || name.length() > 80) throw new IOException("显示名须为1至80个字符");
        return name;
    }

    private static String displayTitle(Properties titles, String filename) {
        String custom = titles.getProperty("title." + filename);
        return custom == null ? title(filename) : custom;
    }

    private Properties readTitles() throws IOException {
        Properties titles = new Properties();
        File file = new File(dir, TITLES_FILE);
        if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return titles;
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)
                || Files.size(file.toPath()) > MAX_TITLES_BYTES)
            throw new IOException("书架显示名文件不是普通文件或超过256KiB，拒绝操作");
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        Set<OpenOption> options = new HashSet<OpenOption>();
        options.add(StandardOpenOption.READ); options.add(LinkOption.NOFOLLOW_LINKS);
        InputStream in = java.nio.channels.Channels.newInputStream(Files.newByteChannel(file.toPath(), options));
        try {
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) != -1) {
                if (data.size() + n > MAX_TITLES_BYTES) throw new IOException("书架显示名文件超过256KiB");
                data.write(buf, 0, n);
            }
        } finally { in.close(); }
        try { titles.load(new StringReader(decode(data.toByteArray(), "UTF-8"))); }
        catch (IllegalArgumentException e) { throw new IOException("书架显示名文件损坏，拒绝覆盖", e); }
        if (!TITLES_VERSION.equals(titles.getProperty("version")))
            throw new IOException("书架显示名文件格式未知，拒绝覆盖");
        for (String key : titles.stringPropertyNames()) {
            if ("version".equals(key)) continue;
            if (!key.startsWith("title.")) throw new IOException("书架显示名文件含未知字段，拒绝覆盖");
            safeName(key.substring(6));
            String value = titles.getProperty(key);
            if (!safeTitle(value).equals(value)) throw new IOException("书架显示名记录无效，拒绝覆盖");
        }
        return titles;
    }

    private void writeTitles(Properties titles) throws IOException {
        File target = new File(dir, TITLES_FILE);
        readTitles(); // recheck existing target ownership and refuse symlink/unknown content
        titles.setProperty("version", TITLES_VERSION);
        StringWriter writer = new StringWriter();
        titles.store(writer, "InkNest shelf display names; original book paths are unchanged");
        byte[] bytes = writer.toString().getBytes("UTF-8");
        if (bytes.length > MAX_TITLES_BYTES) throw new IOException("书架显示名记录超过256KiB");
        File temp = File.createTempFile(".inknest-titles-", ".part", dir);
        try {
            FileOutputStream out = new FileOutputStream(temp);
            try { out.write(bytes); out.getFD().sync(); } finally { out.close(); }
            readTitles();
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (temp.exists() && !temp.delete()) throw new IOException("无法清理显示名临时文件");
        }
    }

    public static String safeName(String filename) throws IOException {
        if (filename == null) throw new IOException("缺少书籍文件名");
        String name = Normalizer.normalize(filename, Normalizer.Form.NFC);
        if (name.length()==0 || name.length()>140 || !name.equals(name.trim()) || name.startsWith(".")
                || name.endsWith(".") || name.indexOf('/')>=0 || name.indexOf('\\')>=0)
            throw new IOException("无效文件名（禁止路径和隐藏文件）");
        for (int i=0; i<name.length(); i++) {
            char c=name.charAt(i);
            if (Character.isISOControl(c) || Character.isSurrogate(c) || Character.getType(c)==Character.FORMAT
                    || ":*?\"<>|".indexOf(c)>=0) throw new IOException("文件名含不安全字符");
        }
        if (name.getBytes("UTF-8").length > 220) throw new IOException("文件名过长");
        int dot=name.lastIndexOf('.');
        if(dot<1 || dot==name.length()-1) throw new IOException("文件名须包含扩展名");
        return name.substring(0,dot)+"."+extension(name);
    }
    private static String extension(String name) {
        int dot=name.lastIndexOf('.'); return dot<0 ? "" : name.substring(dot+1).toLowerCase(Locale.US);
    }
    private static String title(String name) { int dot=name.lastIndexOf('.'); return dot>0 ? name.substring(0,dot) : name; }
    private static boolean supported(String ext) {
        return "txt".equals(ext)||"mobi".equals(ext)||"azw".equals(ext)||"azw3".equals(ext)||"pdf".equals(ext);
    }
    private static String decode(byte[] bytes,String encoding) throws CharacterCodingException {
        return Charset.forName(encoding).newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }
}
