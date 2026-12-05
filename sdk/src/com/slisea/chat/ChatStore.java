package com.slisea.chat;

import com.slisea.words.AiClient;
import com.slisea.words.ChatReplay;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Private chat history. Production: /var/local/slisea-chat/conversations.
 * No key, endpoint or reasoning field exists in this format. Permissions are POSIX
 * 0700 directories and 0600 files, not encryption. Up to 50 conversations,
 * 80 messages (40 complete pairs) each; 64 KiB/message, 256 KiB aggregate UTF-8
 * including title/prompt, and 12 MiB total encoded records (staging <=260 KiB).
 * Title: 1..256 UTF-8 bytes; optional prompt: <=16 KiB. Rejects /mnt/us, traversal,
 * symlinks, malformed/foreign records, incomplete turn pairs and stale writes.
 * A damaged record makes list fail explicitly; it is never discarded or repaired.
 * Saves require an original loaded snapshot (retained by withTitle/withMessages).
 * Atomic rename is mandatory; unsupported filesystems fail, preserving old bytes.
 * Ancestor checks and NOFOLLOW are not a sandbox against a hostile process that
 * concurrently replaces writable ancestors. A static lock serializes JVM instances;
 * the snapshot check catches external changes observed before the final rename.
 */
public final class ChatStore {
    public static final int MAX_CONVERSATIONS = 50;
    public static final int MAX_MESSAGES = 80;
    public static final int MAX_MESSAGE_BYTES = 64 * 1024;
    public static final int MAX_TOTAL_BYTES = 256 * 1024;
    public static final int MAX_PROMPT_BYTES = 16 * 1024;
    public static final int MAX_TITLE_BYTES = 256;
    public static final long MAX_STORE_BYTES = 12L * 1024 * 1024;
    private static final int MAX_FILE_BYTES = MAX_TOTAL_BYTES + 4096;
    private static final int MAGIC_V2=0x53434832;
    private static final int MAGIC = 0x53434831; // SCH1, versioned binary UTF-8 format
    private static final Object LOCK = new Object();
    private final Path directory;

    /** Lightweight browser row: no message, prompt or snapshot references retained. */
    public static final class Summary {
        public final String id, title;
        public final long updated;
        public final int messageCount;
        private Summary(Conversation conversation) {
            id = conversation.id; title = conversation.title;
            updated = conversation.updated; messageCount = conversation.messages.size();
        }
    }

    public static final class Conversation {
        public final String id, title, prompt;
        public final long updated;
        public final List<AiClient.Message> messages;
        private final Snapshot snapshot;
        private final Path origin;

        public Conversation(String id, String title, String prompt, long updated, List<AiClient.Message> messages) {
            this(id, title, prompt, updated, messages, null, null);
        }
        private Conversation(String id, String title, String prompt, long updated,
                List<AiClient.Message> messages, Snapshot snapshot, Path origin) {
            validId(id);
            int total = text(title, MAX_TITLE_BYTES, false) + text(prompt, MAX_PROMPT_BYTES, true);
            if (updated < 0 || updated > 253402300799999L) throw new IllegalArgumentException("Invalid chat timestamp");
            if (messages == null || messages.size() > MAX_MESSAGES || messages.size() % 2 != 0)
                throw new IllegalArgumentException("Only complete chat turn pairs may be saved");
            List<AiClient.Message> copy = new ArrayList<AiClient.Message>(messages);
            if (copy.size() > MAX_MESSAGES || copy.size() % 2 != 0)
                throw new IllegalArgumentException("Only complete chat turn pairs may be saved");
            for (int i = 0; i < copy.size(); i++) {
                AiClient.Message m = copy.get(i);
                if (m == null || !(i % 2 == 0 ? "user" : "assistant").equals(m.role))
                    throw new IllegalArgumentException("Invalid saved chat roles");
                total += text(m.content, MAX_MESSAGE_BYTES, false);
                if(!m.replay.isEmpty()){
                    if(!"assistant".equals(m.role))throw new IllegalArgumentException("Replay belongs only to assistant");
                    try{ChatReplay.validate(m.replay,m.content);}catch(IOException invalid){throw new IllegalArgumentException("Invalid replay");}
                    total+=text(m.replay,ChatReplay.MAX_BYTES,false);
                }
                if (total > MAX_TOTAL_BYTES) throw new IllegalArgumentException("Chat exceeds 256 KiB UTF-8");
            }
            this.id = id; this.title = title; this.prompt = prompt; this.updated = updated;
            this.messages = Collections.unmodifiableList(copy);
            this.snapshot = snapshot; this.origin = origin;
        }
        public Conversation withTitle(String title) {
            return new Conversation(id, title, prompt, updated, messages, snapshot, origin);
        }
        public Conversation withMessages(List<AiClient.Message> messages) {
            return new Conversation(id, title, prompt, updated, messages, snapshot, origin);
        }
    }

    public ChatStore(File dir) throws IOException {
        if (dir == null) throw new IOException("Chat directory is required");
        Path path = dir.toPath().toAbsolutePath();
        for (Path part : path) if ("..".equals(part.toString())) throw new IOException("Parent traversal rejected");
        directory = path.normalize();
        if (directory.startsWith(directory.getFileSystem().getPath("/mnt/us")))
            throw new IOException("Chat history must be stored on the private partition");
        synchronized (LOCK) { mkdir(directory); permissions(directory, true); entries(); }
    }

    /** Reads and fully validates one record at a time, retaining only tiny rows.
     * Use this for the Kindle history browser; list() retains every full record.
     * Corruption is reported, including malformed message bodies beyond the header.
     */
    public synchronized List<Summary> summaries() throws IOException {
        synchronized (LOCK) {
            List<Summary> result = new ArrayList<Summary>();
            for (Path path : entries()) result.add(summary(path));
            Collections.sort(result, new Comparator<Summary>() {
                public int compare(Summary a, Summary b) {
                    int order = Long.compare(b.updated, a.updated);
                    return order != 0 ? order : a.id.compareTo(b.id);
                }
            });
            return Collections.unmodifiableList(result);
        }
    }

    /** Separate stack frame releases the decoded body/snapshot before the next file. */
    private Summary summary(Path path) throws IOException {
        Snapshot snapshot = read(path);
        if (snapshot == null) throw changed();
        return new Summary(decode(snapshot, idFromPath(path)));
    }

    /** Returns full immutable records sorted newest first; corrupt records throw.
     * This compatibility API retains all bodies and is not for the Kindle browser.
     */
    public synchronized List<Conversation> list() throws IOException {
        synchronized (LOCK) {
            List<Conversation> result = new ArrayList<Conversation>();
            for (Path path : entries()) {
                Snapshot snapshot = read(path);
                if (snapshot == null) throw changed();
                result.add(decode(snapshot, idFromPath(path)));
            }
            Collections.sort(result, new Comparator<Conversation>() {
                public int compare(Conversation a, Conversation b) {
                    int order = Long.compare(b.updated, a.updated);
                    return order != 0 ? order : a.id.compareTo(b.id);
                }
            });
            return Collections.unmodifiableList(result);
        }
    }

    public synchronized Conversation create(String title, String prompt) throws IOException {
        synchronized (LOCK) {
            if (entries().size() >= MAX_CONVERSATIONS) throw new IOException("Chat conversation limit reached (50)");
            Conversation next;
            try { next = new Conversation(UUID.randomUUID().toString(), title, prompt,
                    System.currentTimeMillis(), Collections.<AiClient.Message>emptyList()); }
            catch (IllegalArgumentException invalid) { throw new IOException("Invalid new chat conversation"); }
            Path path = file(next.id);
            if (read(path) != null) throw new IOException("Chat identifier collision");
            return write(path, null, next);
        }
    }

    /** Missing records return null; malformed records never masquerade as missing. */
    public synchronized Conversation load(String id) throws IOException {
        synchronized (LOCK) {
            Path path = file(id);
            Snapshot snapshot = read(path);
            return snapshot == null ? null : decode(snapshot, id);
        }
    }

    public synchronized Conversation save(Conversation c) throws IOException {
        synchronized (LOCK) {
            if (c == null || c.snapshot == null || !directory.equals(c.origin))
                throw new IOException("Load the chat before saving; snapshot is required");
            Path path = file(c.id);
            if (!c.snapshot.same(read(path))) throw changed();
            long now = Math.max(System.currentTimeMillis(), c.updated + 1);
            Conversation next;
            try { next = new Conversation(c.id, c.title, c.prompt, now, c.messages); }
            catch (IllegalArgumentException invalid) { throw new IOException("Invalid chat conversation"); }
            return write(path, c.snapshot, next);
        }
    }

    public synchronized void delete(String id) throws IOException {
        synchronized (LOCK) {
            Path path = file(id);
            Snapshot previous = read(path);
            if (previous == null) return;
            decode(previous, id); // Corrupt/foreign files must not be destroyed by this API.
            if (!previous.same(read(path))) throw changed();
            check(path);
            Files.delete(path);
        }
    }

    private Conversation write(Path target, Snapshot previous, Conversation next) throws IOException {
        check(directory);
        byte[] bytes = encode(next);
        budget(target, bytes.length);
        Path temp = Files.createTempFile(directory, ".chat-", ".tmp",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        boolean moved = false;
        try {
            permissions(temp, false);
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            Snapshot current = read(target);
            if (previous == null ? current != null : !previous.same(current)) throw changed();
            check(target);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            moved = true;
            Snapshot saved = read(target);
            if (saved == null || !Arrays.equals(bytes, saved.bytes)) throw changed();
            return decode(saved, next.id);
        } finally {
            if (!moved) { check(temp); Files.deleteIfExists(temp); }
        }
    }

    /** Includes replacement bytes and all existing records; temp staging adds <=260KiB. */
    private void budget(Path replacement, int bytes) throws IOException {
        long total = bytes;
        for (Path path : entries()) {
            BasicFileAttributes a = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!a.isRegularFile() || a.size() > MAX_FILE_BYTES) throw new IOException("Invalid or oversized chat file");
            if (!path.equals(replacement)) total += a.size();
            if (total > MAX_STORE_BYTES) throw new IOException("Chat history exceeds 12 MiB disk budget");
        }
    }

    private List<Path> entries() throws IOException {
        check(directory);
        permissions(directory, true);
        List<Path> paths = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path path : stream) {
                check(path);
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Unexpected chat directory entry; preserved");
                idFromPath(path);
                paths.add(path);
                if (paths.size() > MAX_CONVERSATIONS) throw new IOException("Chat conversation limit exceeded");
            }
        }
        return paths;
    }

    private Path file(String id) throws IOException {
        try { validId(id); } catch (IllegalArgumentException invalid) { throw new IOException("Invalid chat identifier"); }
        return directory.resolve(id + ".chat");
    }
    private static String idFromPath(Path path) throws IOException {
        String name = path.getFileName().toString();
        if (!name.endsWith(".chat")) throw new IOException("Unexpected chat file; preserved");
        String id = name.substring(0, name.length() - 5);
        try { validId(id); } catch (IllegalArgumentException invalid) { throw new IOException("Invalid chat filename; preserved"); }
        return id;
    }
    private static void validId(String id) {
        if (id == null || !id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new IllegalArgumentException("Invalid chat identifier");
        if (!UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException("Invalid chat identifier");
    }
    private static int text(String text, int max, boolean emptyAllowed) {
        if (text == null || text.length() > max) throw new IllegalArgumentException("Invalid chat text");
        boolean meaningful = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= text.length() || !Character.isLowSurrogate(text.charAt(i)))
                    throw new IllegalArgumentException("Invalid chat Unicode");
            } else if (Character.isLowSurrogate(c)) throw new IllegalArgumentException("Invalid chat Unicode");
            if (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')
                throw new IllegalArgumentException("Invalid chat control character");
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) meaningful = true;
        }
        if (!emptyAllowed && !meaningful) throw new IllegalArgumentException("Empty chat text");
        int size = text.getBytes(StandardCharsets.UTF_8).length;
        if (size > max) throw new IllegalArgumentException("Chat text exceeds UTF-8 limit");
        return size;
    }

    private static byte[] encode(Conversation c) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            boolean replay=false;for(AiClient.Message message:c.messages)if(!message.replay.isEmpty())replay=true;
            out.writeInt(replay?MAGIC_V2:MAGIC); put(out, c.id); put(out, c.title); put(out, c.prompt);
            out.writeLong(c.updated); out.writeInt(c.messages.size());
            for (AiClient.Message m : c.messages) { put(out, m.role); put(out, m.content); if(replay)put(out,m.replay); }
        }
        byte[] result = bytes.toByteArray();
        if (result.length > MAX_FILE_BYTES) throw new IOException("Chat file size exceeded");
        return result;
    }
    private Conversation decode(Snapshot snapshot, String id) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(snapshot.bytes))) {
            int magic=in.readInt();if(magic!=MAGIC&&magic!=MAGIC_V2)throw new IOException();
            String storedId = get(in, 36), title = get(in, MAX_TITLE_BYTES), prompt = get(in, MAX_PROMPT_BYTES);
            long updated = in.readLong();
            int count = in.readInt();
            if (!id.equals(storedId) || count < 0 || count > MAX_MESSAGES || count % 2 != 0) throw new IOException();
            List<AiClient.Message> messages = new ArrayList<AiClient.Message>();
            for (int i = 0; i < count; i++) messages.add(new AiClient.Message(get(in,9),get(in,MAX_MESSAGE_BYTES),magic==MAGIC_V2?get(in,ChatReplay.MAX_BYTES):""));
            if (in.read() != -1) throw new IOException();
            return new Conversation(id, title, prompt, updated, messages, snapshot, directory);
        } catch (IOException invalid) {
            throw new IOException("Invalid chat record; original file preserved");
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid chat record; original file preserved");
        }
    }
    private static void put(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8); out.writeInt(bytes.length); out.write(bytes);
    }
    private static String get(DataInputStream in, int max) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > max || count > in.available()) throw new EOFException();
        byte[] bytes = new byte[count]; in.readFully(bytes);
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static final class Snapshot {
        final byte[] bytes, digest;
        final FileTime modified;
        final Object key;
        Snapshot(byte[] bytes, BasicFileAttributes a) {
            this.bytes = bytes; this.modified = a.lastModifiedTime(); this.key = a.fileKey();
            try { digest = MessageDigest.getInstance("SHA-256").digest(bytes); }
            catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        }
        boolean same(Snapshot other) {
            return other != null && modified.equals(other.modified)
                && (key == null ? other.key == null : key.equals(other.key)) && Arrays.equals(digest, other.digest);
        }
    }
    private static Snapshot read(Path path) throws IOException {
        check(path);
        BasicFileAttributes before;
        try { before = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
        catch (NoSuchFileException absent) { return null; }
        if (!before.isRegularFile() || before.size() > MAX_FILE_BYTES) throw new IOException("Invalid or oversized chat file");
        permissions(path, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.allocate(8192);
            int n;
            while ((n = channel.read(buffer)) != -1) {
                if (out.size() > MAX_FILE_BYTES - n) throw new IOException("Chat file size exceeded");
                out.write(buffer.array(), 0, n); ((java.nio.Buffer) buffer).clear();
            }
        }
        check(path);
        BasicFileAttributes after = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!after.isRegularFile() || before.size() != after.size() || out.size() != after.size()
                || !before.lastModifiedTime().equals(after.lastModifiedTime())
                || !(before.fileKey() == null ? after.fileKey() == null : before.fileKey().equals(after.fileKey())))
            throw changed();
        return new Snapshot(out.toByteArray(), after);
    }
    private static IOException changed() { return new IOException("Chat changed externally; reload before saving"); }
    private static void check(Path path) throws IOException {
        for (Path current = path; current != null; current = current.getParent()) {
            try {
                BasicFileAttributes a = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (a.isSymbolicLink()) throw new IOException("Chat symbolic link rejected");
                if (!current.equals(path) && !a.isDirectory()) throw new IOException("Invalid chat ancestor");
            } catch (NoSuchFileException missing) { /* May be created later. */ }
        }
    }
    private static void mkdir(Path path) throws IOException {
        check(path);
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid chat directory");
            return;
        }
        if (path.getParent() == null) throw new IOException("Invalid chat directory");
        mkdir(path.getParent());
        try { Files.createDirectory(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))); }
        catch (UnsupportedOperationException unsupported) { throw new IOException("Private POSIX storage required"); }
        check(path);
    }
    private static void permissions(Path path, boolean directory) throws IOException {
        check(path);
        Set<PosixFilePermission> desired = PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------");
        try {
            PosixFileAttributeView view = Files.getFileAttributeView(path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null) throw new IOException("Private POSIX storage required");
            if (!view.readAttributes().permissions().equals(desired)) view.setPermissions(desired);
            check(path);
            if (!view.readAttributes().permissions().equals(desired) || !Files.isWritable(path))
                throw new IOException("Private chat permissions could not be verified");
        } catch (UnsupportedOperationException unsupported) { throw new IOException("Private POSIX storage required"); }
    }
}
