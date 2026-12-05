package com.slisea.words;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Properties;
import java.util.Set;

/**
 * Immutable AI connection settings. Production callers use
 * /var/local/slisea-words/ai.properties, owned/writable by javauser, never /mnt/us.
 * The key has local POSIX file protection, NOT encryption. HTTP is permitted for
 * local endpoints; callers must visibly warn users when insecure() is true.
 * Files use versioned standard Properties (ISO-8859-1 plus Unicode escapes).
 */
public final class AiSettings {
    public final String baseUrl;
    public final String apiKey;
    public final String model;
    /** Optional standard chat hint; support depends on the selected model/provider. */
    public final String reasoningEffort;
    private static final int MAX_BYTES = 16 * 1024;
    private static final String MAGIC = "slisea.words.ai-settings";

    public AiSettings(String baseUrl, String apiKey, String model) {
        this(baseUrl, apiKey, model, "default");
    }

    public AiSettings(String baseUrl, String apiKey, String model, String effort) {
        if (!("default".equals(effort) || "low".equals(effort)
                || "medium".equals(effort) || "high".equals(effort) || "xhigh".equals(effort) || "max".equals(effort)))
            throw new IllegalArgumentException("Invalid AI reasoning effort");
        this.reasoningEffort = effort;
        if (baseUrl == null || apiKey == null || model == null)
            throw new IllegalArgumentException("AI settings fields must not be null");
        Storage.text(baseUrl, 2048, "Invalid AI endpoint");
        Storage.text(apiKey, 4096, "Invalid API key");
        Storage.text(model, 200, "Invalid AI model");
        String url = baseUrl.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (!url.isEmpty()) {
            try {
                URI uri = new URI(url);
                String scheme = uri.getScheme();
                if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                        || uri.isOpaque() || uri.getHost() == null || uri.getHost().isEmpty()
                        || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                        || uri.getRawFragment() != null || uri.getPort() > 65535
                        || uri.getRawAuthority().endsWith(":"))
                    throw new IllegalArgumentException("Invalid AI endpoint");
                // Encoded control characters are unsafe in an HTTP request target too.
                String decoded = uri.getPath();
                if (decoded != null) Storage.text(decoded, 2048, "Invalid AI endpoint");
            } catch (URISyntaxException invalid) {
                // Never attach a URI exception: its message can contain credentials.
                throw new IllegalArgumentException("Invalid AI endpoint");
            }
        } else if (!baseUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Invalid AI endpoint");
        }
        this.baseUrl = url;
        this.apiKey = apiKey;
        this.model = model.trim();
    }

    public boolean configured() { return !baseUrl.isEmpty() && !model.isEmpty(); }
    public boolean insecure() { return baseUrl.regionMatches(true, 0, "http:", 0, 5); }

    /** Deliberately omits all supplied values, including the API key. */
    @Override public String toString() {
        return "AiSettings[configured=" + configured() + ", insecure=" + insecure() + "]";
    }

    public static AiSettings load(File file) throws IOException {
        synchronized (Storage.LOCK) {
            Path path = settingsPath(file);
            byte[] bytes = Storage.read(path, MAX_BYTES);
            if (bytes == null) return new AiSettings("", "", "");
            AiSettings settings = decode(bytes);
            Storage.permissions(path.getParent(), true);
            Storage.permissions(path, false);
            return settings;
        }
    }

    public void save(File file) throws IOException {
        synchronized (Storage.LOCK) {
            Path path = settingsPath(file);
            Properties p = new Properties();
            p.setProperty("magic", MAGIC);
            p.setProperty("version", "1");
            p.setProperty("baseUrl", baseUrl);
            p.setProperty("apiKey", apiKey);
            p.setProperty("model", model);
            if (!"default".equals(reasoningEffort)) p.setProperty("reasoningEffort", reasoningEffort);
            byte[] next = Storage.encode(p, MAX_BYTES);
            byte[] previous = Storage.read(path, MAX_BYTES);
            if (previous != null) decode(previous); // Foreign/corrupt files are never replaced.
            Storage.directory(path.getParent(), true);
            if (previous != null) Storage.permissions(path, false);
            Storage.atomic(path, previous, next, MAX_BYTES, true);
        }
    }

    private static Path settingsPath(File file) throws IOException {
        Path path = Storage.path(file);
        if (path.normalize().startsWith(path.getFileSystem().getPath("/mnt/us")))
            throw new IOException("AI credentials must not be stored on user storage");
        return path;
    }

    private static AiSettings decode(byte[] bytes) throws IOException {
        try {
            Properties p = Storage.properties(bytes, 6);
            if ((p.size() != 5 && p.size() != 6) || !MAGIC.equals(p.getProperty("magic"))
                    || !"1".equals(p.getProperty("version")))
                throw new IllegalArgumentException();
            for (String name : p.stringPropertyNames())
                if (!("magic".equals(name) || "version".equals(name) || "baseUrl".equals(name)
                        || "apiKey".equals(name) || "model".equals(name) || "reasoningEffort".equals(name)))
                    throw new IllegalArgumentException();
            return new AiSettings(p.getProperty("baseUrl"), p.getProperty("apiKey"),
                    p.getProperty("model"), p.getProperty("reasoningEffort", "default"));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid AI settings; original file preserved");
        }
    }

    /** Shared bounded disk primitives; one lock serializes all instances in this JVM.
     * NOFOLLOW plus ancestor checks reject existing symlinks; this is not a sandbox
     * against an unrelated process concurrently replacing writable ancestors.
     */
    static final class Storage {
        static final Object LOCK = new Object();
        private Storage() { }

        static void text(String value, int limit, String error) {
            if (value == null || value.length() > limit) throw new IllegalArgumentException(error);
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (Character.isISOControl(c)) throw new IllegalArgumentException(error);
                if (Character.isHighSurrogate(c)) {
                    if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i)))
                        throw new IllegalArgumentException(error);
                } else if (Character.isLowSurrogate(c)) throw new IllegalArgumentException(error);
            }
        }

        static Path path(File file) throws IOException {
            if (file == null) throw new IOException("Storage path is required");
            Path path = file.toPath().toAbsolutePath();
            for (Path part : path)
                if ("..".equals(part.toString())) throw new IOException("Parent traversal rejected");
            check(path);
            return path;
        }

        static void check(Path path) throws IOException {
            for (Path current = path; current != null; current = current.getParent()) {
                try {
                    BasicFileAttributes a = Files.readAttributes(current, BasicFileAttributes.class,
                            LinkOption.NOFOLLOW_LINKS);
                    if (a.isSymbolicLink()) throw new IOException("Symbolic link rejected");
                    if (!current.equals(path) && !a.isDirectory())
                        throw new IOException("Invalid storage ancestor");
                } catch (NoSuchFileException absent) { /* Missing directories may be created on save. */ }
            }
        }

        static void directory(Path directory, boolean secure) throws IOException {
            if (directory == null) throw new IOException("Storage directory is required");
            check(directory);
            try {
                createDirectories(directory, secure);
            } catch (UnsupportedOperationException unsupported) {
                throw new IOException("Private POSIX permissions unavailable");
            }
            check(directory);
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Invalid storage directory");
            if (secure) permissions(directory, true);
        }

        private static void createDirectories(Path directory, boolean secure) throws IOException {
            check(directory);
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Invalid storage directory");
                return; // Never chmod an unrelated existing ancestor (e.g. /var/local).
            }
            createDirectories(directory.getParent(), secure);
            if (secure) Files.createDirectory(directory,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            else Files.createDirectory(directory);
        }

        static void permissions(Path path, boolean directory) throws IOException {
            check(path);
            Set<PosixFilePermission> desired = PosixFilePermissions.fromString(
                    directory ? "rwx------" : "rw-------");
            try {
                // NOFOLLOW prevents changing the target if this leaf was swapped.
                java.nio.file.attribute.PosixFileAttributeView view = Files.getFileAttributeView(path,
                        java.nio.file.attribute.PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
                if (view == null) throw new IOException("Private POSIX permissions unavailable");
                if (!view.readAttributes().permissions().equals(desired)) view.setPermissions(desired);
                check(path);
                if (!view.readAttributes().permissions().equals(desired) || !Files.isWritable(path))
                    throw new IOException("Private storage permissions could not be verified");
            } catch (UnsupportedOperationException unsupported) {
                throw new IOException("Private POSIX permissions unavailable");
            }
        }

        static byte[] read(Path path, int maxBytes) throws IOException {
            check(path);
            BasicFileAttributes a;
            try {
                a = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (NoSuchFileException absent) { return null; }
            if (!a.isRegularFile() || a.size() > maxBytes)
                throw new IOException("Invalid or oversized storage file");
            try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ,
                    LinkOption.NOFOLLOW_LINKS)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ByteBuffer buffer = ByteBuffer.allocate(8192);
                int count;
                while ((count = channel.read(buffer)) != -1) {
                    if (out.size() > maxBytes - count) throw new IOException("Storage size limit exceeded");
                    out.write(buffer.array(), 0, count);
                    ((java.nio.Buffer) buffer).clear(); // Keep the Java 8 method descriptor.
                }
                return out.toByteArray();
            }
        }

        static Properties properties(byte[] bytes, final int maxProperties) throws IOException {
            Properties p = new Properties() {
                @Override public synchronized Object put(Object key, Object value) {
                    if (containsKey(key) || size() >= maxProperties)
                        throw new IllegalArgumentException("Invalid storage properties");
                    return super.put(key, value);
                }
            };
            p.load(new ByteArrayInputStream(bytes));
            return p;
        }

        static byte[] encode(Properties p, int maxBytes) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            p.store(out, "Slisea words - local storage v1");
            byte[] bytes = out.toByteArray();
            if (bytes.length > maxBytes) throw new IOException("Storage size limit exceeded");
            return bytes;
        }

        static void atomic(Path path, byte[] previous, byte[] next, int maxBytes, boolean secure)
                throws IOException {
            check(path);
            Path temporary = secure ? Files.createTempFile(path.getParent(), ".ai-", ".tmp",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                    : Files.createTempFile(path.getParent(), ".enhancement-", ".tmp");
            boolean moved = false;
            try {
                if (secure) permissions(temporary, false);
                try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                        LinkOption.NOFOLLOW_LINKS)) {
                    ByteBuffer buffer = ByteBuffer.wrap(next);
                    while (buffer.hasRemaining()) channel.write(buffer);
                    channel.force(true);
                }
                if (!Arrays.equals(previous, read(path, maxBytes)))
                    throw new IOException("Storage changed externally; retry after reloading");
                check(path);
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                moved = true;
            } finally {
                if (!moved) Files.deleteIfExists(temporary);
            }
        }
    }
}
