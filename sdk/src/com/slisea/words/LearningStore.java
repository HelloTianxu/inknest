package com.slisea.words;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.Set;

/**
 * Bounded offline learning state. All public operations are synchronized.
 * Keys are trimmed, Locale.ROOT lowercase words (1..128 non-control characters).
 * A null file is an in-memory store. A disk store's parent must already exist.
 * Disk writes use a forced, same-directory temporary file and atomic rename;
 * unsupported atomic moves fail rather than falling back to destructive writes.
 * Failed writes leave the in-memory state unchanged. External changes, malformed
 * files, and symbolic links (including ancestor directories) are rejected.
 *
 * Properties use the standard load(InputStream)/store(OutputStream) format:
 * ISO-8859-1 with Unicode escapes, NOT raw UTF-8. Version 1 is strict.
 */
public final class LearningStore {
    private static final String MAGIC = "slisea.words.learning";
    private static final int MAX_WORDS = 20000;
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final long MINUTE = 60 * 1000L;
    private static final long DAY = 24 * 60 * MINUTE;
    private static final long MAX_TIME = 253402300799999L;
    private static final int[] INTERVALS = {1, 2, 4, 7, 15, 30, 60};
    // Also serialize read/compare/rename across distinct instances in this JVM.
    private static final Object FILE_LOCK = new Object();

    /** Immutable snapshot; info returns null for a word never rated. */
    public static final class Review {
        public final int stage;
        public final long dueAt;
        public final long lastReviewed;
        public final int reviews;

        private Review(Entry entry) {
            stage = entry.stage;
            dueAt = entry.dueAt;
            lastReviewed = entry.lastReviewed;
            reviews = entry.reviews;
        }
    }

    private static final class Entry {
        final int stage;
        final long dueAt;
        final long lastReviewed;
        final int reviews;
        final long firstLearned;
        final boolean saved;

        Entry(int stage, long dueAt, long lastReviewed, int reviews,
              long firstLearned, boolean saved) {
            this.stage = stage;
            this.dueAt = dueAt;
            this.lastReviewed = lastReviewed;
            this.reviews = reviews;
            this.firstLearned = firstLearned;
            this.saved = saved;
        }

        Entry withSaved(boolean value) {
            return new Entry(stage, dueAt, lastReviewed, reviews, firstLearned, value);
        }
    }

    private static final class State {
        int goal = 10;
        String dailyDate = "";
        List<String> daily = new ArrayList<String>();
        Map<String, Entry> entries = new LinkedHashMap<String, Entry>();

        State() { }
        State(State original) {
            goal = original.goal;
            dailyDate = original.dailyDate;
            daily = new ArrayList<String>(original.daily);
            entries = new LinkedHashMap<String, Entry>(original.entries);
        }
    }

    private final Path file;
    private State state;
    private byte[] expectedBytes;

    public LearningStore(File file) throws IOException {
        // Do not normalize away a symbolic-link component followed by "..".
        this.file = file == null ? null : file.toPath().toAbsolutePath();
        synchronized (FILE_LOCK) {
            expectedBytes = this.file == null ? null : readDisk(this.file);
            state = expectedBytes == null ? new State() : decode(expectedBytes);
        }
    }

    public synchronized int dailyGoal() { return state.goal; }

    /** Changing the goal takes effect on the next generated local-day list. */
    public synchronized void setDailyGoal(int n) throws IOException {
        if (!validGoal(n)) throw new IllegalArgumentException("Goal must be 5, 10, 20 or 30");
        if (state.goal == n) return;
        State next = new State(state);
        next.goal = n;
        commit(next);
    }

    /**
     * First call in a local date freezes a persisted, day-seeded shuffled list.
     * Already-rated words are skipped; saved-only words remain eligible. Repeated
     * calls that day return the same list, even after rating or changing the goal.
     * Dates use the current default time zone, sampled afresh on every operation.
     */
    public synchronized List<String> dailyWords(List<String> allWords, long now) throws IOException {
        String today = localDate(now);
        if (today.equals(state.dailyDate)) return new ArrayList<String>(state.daily);
        if (allWords == null || allWords.size() > MAX_WORDS)
            throw new IllegalArgumentException("Word list must contain at most 20000 words");
        State next = new State(state);
        next.dailyDate = today;
        next.daily.clear();
        Set<String> selected = new HashSet<String>();
        for (String supplied : allWords) {
            String word = key(supplied);
            Entry entry = state.entries.get(word);
            if (entry == null || entry.stage < 0) selected.add(word);
        }
        List<String> candidates = new ArrayList<String>(selected);
        Collections.sort(candidates);
        Collections.shuffle(candidates, new Random(today.hashCode()));
        next.daily.addAll(candidates.subList(0, Math.min(next.goal, candidates.size())));
        commit(next);
        return new ArrayList<String>(state.daily);
    }

    public synchronized List<String> dueWords(long now) {
        checkTime(now);
        List<String> result = new ArrayList<String>();
        for (Map.Entry<String, Entry> item : state.entries.entrySet()) {
            Entry entry = item.getValue();
            if (entry.stage >= 0 && entry.dueAt <= now) result.add(item.getKey());
        }
        Collections.sort(result, new Comparator<String>() {
            public int compare(String a, String b) {
                int due = Long.compare(state.entries.get(a).dueAt, state.entries.get(b).dueAt);
                return due == 0 ? a.compareTo(b) : due;
            }
        });
        return result;
    }

    public synchronized List<String> savedWords() {
        List<String> result = new ArrayList<String>();
        for (Map.Entry<String, Entry> item : state.entries.entrySet())
            if (item.getValue().saved) result.add(item.getKey());
        Collections.sort(result);
        return result;
    }

    public synchronized boolean isSaved(String word) {
        Entry entry = state.entries.get(key(word));
        return entry != null && entry.saved;
    }

    public synchronized void toggleSaved(String word) throws IOException {
        word = key(word);
        State next = new State(state);
        Entry entry = next.entries.get(word);
        if (entry == null) next.entries.put(word, new Entry(-1, 0, 0, 0, 0, true));
        else if (entry.saved && entry.stage < 0) next.entries.remove(word);
        else next.entries.put(word, entry.withSaved(!entry.saved));
        commit(next);
    }

    /** Any first feedback (including forgotten/fuzzy) counts as learned. */
    public synchronized int learnedCount() {
        int count = 0;
        for (Entry entry : state.entries.values()) if (entry.stage >= 0) count++;
        return count;
    }

    /** Unique words first rated on this local date, not the number of reviews. */
    public synchronized int learnedToday(long now) {
        String today = localDate(now);
        int count = 0;
        for (Entry entry : state.entries.values())
            if (entry.stage >= 0 && today.equals(localDate(entry.firstLearned))) count++;
        return count;
    }

    /** Unique words on the persisted current-day list rated on this local date. */
    public synchronized int dailyCompleted(long now) {
        String today = localDate(now);
        if (!today.equals(state.dailyDate)) return 0;
        int count = 0;
        for (String word : state.daily) if (completedOn(word, today)) count++;
        return count;
    }

    public synchronized boolean completedToday(String word, long now) {
        return completedOn(key(word), localDate(now));
    }

    private boolean completedOn(String word, String date) {
        Entry entry = state.entries.get(word);
        return entry != null && entry.stage >= 0 && date.equals(localDate(entry.lastReviewed));
    }

    public synchronized Review info(String word) {
        Entry entry = state.entries.get(key(word));
        return entry == null || entry.stage < 0 ? null : new Review(entry);
    }

    /**
     * 0 forgotten: stage 0 / ten minutes. 1 fuzzy: keep stage / one day.
     * 2 known: first rating goes to stage 1 / one day, then 2/4/7/15/30/60
     * elapsed days (24h each), capped at stage 7. Promotion requires BOTH dueAt
     * reached and ten minutes elapsed since the last feedback. Early "known"
     * still records a review/completion but preserves the stage and dueAt.
     */
    public synchronized void rate(String word, int rating, long now) throws IOException {
        word = key(word);
        checkTime(now);
        if (now > MAX_TIME - 60 * DAY) throw new IllegalArgumentException("Time too large");
        if (rating < 0 || rating > 2) throw new IllegalArgumentException("Rating must be 0, 1 or 2");
        Entry old = state.entries.get(word);
        boolean first = old == null || old.stage < 0;
        int stage = first ? 0 : old.stage;
        long due = first ? now : old.dueAt;
        if (rating == 0) {
            stage = 0;
            due = now + 10 * MINUTE;
        } else if (rating == 1) {
            due = now + DAY;
        } else if (first || (now >= old.dueAt && now - old.lastReviewed >= 10 * MINUTE)) {
            stage = Math.min(stage + 1, INTERVALS.length);
            due = now + INTERVALS[stage - 1] * DAY;
        }
        if (!first && old.reviews == Integer.MAX_VALUE)
            throw new IOException("Review count limit reached");
        State next = new State(state);
        next.entries.put(word, new Entry(stage, due, now, first ? 1 : old.reviews + 1,
                first ? now : old.firstLearned, old != null && old.saved));
        commit(next);
    }

    private void commit(State next) throws IOException {
        Set<String> union = new HashSet<String>(next.entries.keySet());
        union.addAll(next.daily);
        if (union.size() > MAX_WORDS) throw new IOException("Learning store word limit reached");
        if (file != null) {
            byte[] bytes = encode(next);
            synchronized (FILE_LOCK) {
                assertUnchanged();
                Path parent = file.getParent();
                if (parent == null || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Learning store parent directory does not exist");
                Path temporary = Files.createTempFile(parent, ".learning-", ".tmp");
                boolean moved = false;
                try {
                    try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                            LinkOption.NOFOLLOW_LINKS)) {
                        ByteBuffer buffer = ByteBuffer.wrap(bytes);
                        while (buffer.hasRemaining()) channel.write(buffer);
                        channel.force(true);
                    }
                    assertUnchanged();
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                    moved = true;
                    expectedBytes = bytes;
                    state = next;
                } finally {
                    // A successful rename consumed the temp path; do not let a
                    // later cleanup error misreport an already committed write.
                    if (!moved) Files.deleteIfExists(temporary);
                }
            }
        } else {
            state = next;
        }
    }

    private void assertUnchanged() throws IOException {
        if (!Arrays.equals(expectedBytes, readDisk(file)))
            throw new IOException("Learning store changed externally; reopen it before writing");
    }

    private static byte[] readDisk(Path file) throws IOException {
        for (Path path = file; path != null; path = path.getParent()) {
            if (Files.isSymbolicLink(path)) throw new IOException("Symbolic link rejected: " + path);
        }
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (java.nio.file.NoSuchFileException absent) {
            return null;
        }
        if (!attributes.isRegularFile() || attributes.size() > MAX_BYTES)
            throw new IOException("Learning store must be a regular file of at most 8 MiB");
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ByteBuffer buffer = ByteBuffer.allocate(8192);
            int count;
            while ((count = channel.read(buffer)) != -1) {
                if (out.size() > MAX_BYTES - count) throw new IOException("Learning store exceeds 8 MiB");
                out.write(buffer.array(), 0, count);
                ((java.nio.Buffer) buffer).clear(); // Java 8 descriptor even with newer compiler bootstrap.
            }
            return out.toByteArray();
        }
    }

    private static byte[] encode(State state) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("magic", MAGIC);
        properties.setProperty("version", "1");
        properties.setProperty("goal", String.valueOf(state.goal));
        properties.setProperty("day", state.dailyDate);
        properties.setProperty("daily.count", String.valueOf(state.daily.size()));
        for (int i = 0; i < state.daily.size(); i++)
            properties.setProperty("daily." + i, state.daily.get(i));
        for (Map.Entry<String, Entry> item : state.entries.entrySet()) {
            Entry e = item.getValue();
            properties.setProperty("word." + item.getKey(), e.stage + "," + e.dueAt + ","
                    + e.lastReviewed + "," + e.reviews + "," + e.firstLearned + "," + (e.saved ? "1" : "0"));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        properties.store(out, "Offline word learning - do not edit while open");
        byte[] bytes = out.toByteArray();
        if (bytes.length > MAX_BYTES) throw new IOException("Learning store exceeds 8 MiB");
        return bytes;
    }

    private static State decode(byte[] bytes) throws IOException {
        try {
            Properties p = new Properties() {
                @Override public synchronized Object put(Object key, Object value) {
                    if (!(key instanceof String) || !(value instanceof String)
                            || ((String) key).length() > 133 || ((String) value).length() > 128)
                        throw new IllegalArgumentException("Oversized property");
                    if (containsKey(key)) throw new IllegalArgumentException("Duplicate property");
                    if (size() >= MAX_WORDS + 35) throw new IllegalArgumentException("Too many properties");
                    return super.put(key, value);
                }
            };
            p.load(new ByteArrayInputStream(bytes));
            if (!MAGIC.equals(p.getProperty("magic")) || !"1".equals(p.getProperty("version")))
                throw new IllegalArgumentException("Unknown learning store format");
            State state = new State();
            state.goal = intValue(p.getProperty("goal"), 5, 30);
            if (!validGoal(state.goal)) throw new IllegalArgumentException("Invalid daily goal");
            state.dailyDate = p.getProperty("day");
            if (state.dailyDate == null || (!state.dailyDate.isEmpty() && !validDate(state.dailyDate)))
                throw new IllegalArgumentException("Invalid daily date");
            int count = intValue(p.getProperty("daily.count"), 0, 30);
            if (state.dailyDate.isEmpty() && count != 0) throw new IllegalArgumentException("Missing daily date");
            Set<String> dailySet = new HashSet<String>();
            for (int i = 0; i < count; i++) {
                String word = p.getProperty("daily." + i);
                if (!key(word).equals(word) || !dailySet.add(word))
                    throw new IllegalArgumentException("Invalid daily word");
                state.daily.add(word);
            }
            for (String property : p.stringPropertyNames()) {
                if (property.equals("magic") || property.equals("version") || property.equals("goal")
                        || property.equals("day") || property.equals("daily.count")) continue;
                if (property.startsWith("daily.")) {
                    int index = intValue(property.substring(6), 0, 29);
                    if (index >= count) throw new IllegalArgumentException("Unexpected daily index");
                } else if (property.startsWith("word.")) {
                    String word = property.substring(5);
                    if (!key(word).equals(word)) throw new IllegalArgumentException("Invalid word key");
                    String[] fields = p.getProperty(property).split(",", -1);
                    if (fields.length != 6) throw new IllegalArgumentException("Invalid word record");
                    int stage = intValue(fields[0], -1, 7);
                    long due = longValue(fields[1], 0, MAX_TIME);
                    long last = longValue(fields[2], 0, MAX_TIME);
                    int reviews = intValue(fields[3], 0, Integer.MAX_VALUE);
                    long first = longValue(fields[4], 0, MAX_TIME);
                    boolean saved = intValue(fields[5], 0, 1) == 1;
                    if (stage < 0 ? (due != 0 || last != 0 || reviews != 0 || first != 0 || !saved)
                            : reviews == 0) throw new IllegalArgumentException("Inconsistent word record");
                    state.entries.put(word, new Entry(stage, due, last, reviews, first, saved));
                } else throw new IllegalArgumentException("Unknown property");
            }
            dailySet.addAll(state.entries.keySet());
            if (dailySet.size() > MAX_WORDS) throw new IllegalArgumentException("Too many words");
            return state;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid learning store; original file preserved", invalid);
        }
    }

    private static int intValue(String value, int min, int max) {
        return (int) longValue(value, min, max);
    }

    private static long longValue(String value, long min, long max) {
        if (value == null || value.length() > 19) throw new IllegalArgumentException("Missing/long number");
        long number = Long.parseLong(value);
        if (!Long.toString(number).equals(value) || number < min || number > max)
            throw new IllegalArgumentException("Invalid number");
        return number;
    }

    private static String key(String word) {
        if (word == null) throw new IllegalArgumentException("Word is required");
        String normalized = word.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > 128)
            throw new IllegalArgumentException("Word must be 1..128 characters");
        for (int i = 0; i < normalized.length(); i++)
            if (Character.isISOControl(normalized.charAt(i))) throw new IllegalArgumentException("Control character in word");
        return normalized;
    }

    private static boolean validGoal(int goal) { return goal == 5 || goal == 10 || goal == 20 || goal == 30; }

    private static void checkTime(long now) {
        if (now < 0 || now > MAX_TIME) throw new IllegalArgumentException("Time must be between 1970 and 9999");
    }

    private static String localDate(long now) {
        checkTime(now);
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(now);
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setTimeZone(calendar.getTimeZone());
        return format.format(calendar.getTime());
    }

    private static boolean validDate(String date) {
        if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return false;
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        Date parsed = format.parse(date, position);
        return parsed != null && position.getIndex() == date.length();
    }
}
