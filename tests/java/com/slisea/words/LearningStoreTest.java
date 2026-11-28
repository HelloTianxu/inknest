package com.slisea.words;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

public final class LearningStoreTest {
    private static final long MINUTE = 60000L;
    private static final long DAY = 1440 * MINUTE;
    private static int checks;
    private static Path root;

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Provide a scratch directory");
        root = new File(args[0]).toPath().toRealPath();
        TimeZone initial = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            dailyAndGoals();
            reviewsAndCounts();
            localDaysAndTimezone();
            roundTripAndDiskSafety();
            malformedAndLimits();
            concurrency();
            noTemporaryFiles();
            System.out.println("LearningStoreTest: " + checks + " checks passed");
        } finally {
            TimeZone.setDefault(initial);
        }
    }

    private static long time(String text) throws Exception {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).parse(text).getTime();
    }

    private static void dailyAndGoals() throws Exception {
        LearningStore store = new LearningStore(null);
        long now = time("2026-01-02 12:00");
        equal(10, store.dailyGoal(), "default daily goal");
        for (int goal : new int[] {5, 10, 20, 30}) {
            store.setDailyGoal(goal);
            equal(goal, store.dailyGoal(), "accepted goal");
        }
        badArgument(() -> store.setDailyGoal(9));
        equal(30, store.dailyGoal(), "invalid goal does not change state");
        store.setDailyGoal(5);
        List<String> words = Arrays.asList(" Apple ", "apple", "Beta", "cat", "dog", "eagle", "fish", "goat");
        store.toggleSaved("BETA");
        List<String> today = store.dailyWords(words, now);
        equal(5, today.size(), "daily list meets goal after deduplication");
        equal(5, new java.util.HashSet<String>(today).size(), "daily list is unique");
        LearningStore sameSeed = new LearningStore(null);
        sameSeed.setDailyGoal(5);
        List<String> reversed = new ArrayList<String>(words);
        Collections.reverse(reversed);
        equal(today, sameSeed.dailyWords(reversed, now), "seeded shuffle independent of corpus order");
        String learned = today.get(0);
        store.rate(learned.toUpperCase(Locale.ROOT), 2, now);
        store.rate("outside", 0, now);
        equal(1, store.dailyCompleted(now), "only daily rated words complete daily task");
        equal(2, store.learnedToday(now), "learning count includes outside words");
        store.setDailyGoal(30);
        equal(today, store.dailyWords(Collections.singletonList("different"), now), "same day stable after rating and goal changes");
        today.clear();
        equal(5, store.dailyWords(words, now).size(), "daily return is defensive copy");
        List<String> tomorrow = store.dailyWords(words, now + DAY);
        equal(6, tomorrow.size(), "next day allows short list");
        check(!tomorrow.contains(learned), "next day skips learned words");
        equal(0, store.dailyCompleted(now + DAY), "completion resets next day");
        equal(0, store.learnedToday(now + DAY), "first-learning count resets");
        check(store.info("never") == null, "unknown review is null");
        store.savedWords().clear();
        check(store.isSaved("beta"), "saved return is defensive copy");
        LearningStore empty = new LearningStore(null);
        equal(Collections.emptyList(), empty.dailyWords(Collections.<String>emptyList(), now), "empty corpus freezes empty daily list");
        equal(Collections.emptyList(), empty.dailyWords(words, now), "empty daily list remains stable");
    }

    private static void reviewsAndCounts() throws Exception {
        LearningStore store = new LearningStore(null);
        long now = time("2026-01-02 12:00");
        store.toggleSaved("zebra");
        store.toggleSaved("APPLE");
        equal(Arrays.asList("apple", "zebra"), store.savedWords(), "saved alphabetical");
        equal(0, store.learnedCount(), "saving is not learning");
        check(store.info("apple") == null, "saved-only has no review");
        store.toggleSaved("ZEBRA");
        check(!store.isSaved("zebra"), "saved-only can be removed");
        store.rate("Apple", 2, now);
        LearningStore.Review snapshot = store.info(" APPLE ");
        equal(1, snapshot.stage, "first known stage 1");
        equal(now + DAY, snapshot.dueAt, "first known one day");
        store.rate("APPLE", 2, now);
        store.rate("apple", 2, now + 11 * MINUTE);
        equal(1, store.info("apple").stage, "early recognition does not farm stages");
        equal(now + DAY, store.info("apple").dueAt, "early known preserves due date");
        equal(3, store.info("apple").reviews, "early review is still counted");
        equal(1, snapshot.reviews, "review snapshots immutable");
        equal(1, store.learnedCount(), "case-insensitive unique learning");
        equal(1, store.learnedToday(now), "repeat ratings only count once");
        check(store.completedToday("apple", now), "completedToday records feedback");
        check(!store.completedToday("zebra", now), "saved-only not completed");
        store.rate("apple", 2, now + DAY);
        equal(2, store.info("apple").stage, "due recognition advances");
        equal(now + 3 * DAY, store.info("apple").dueAt, "stage 2 interval two days");
        equal(0, store.learnedToday(now + DAY), "old word reviewed today not newly learned");
        store.rate("apple", 1, now + DAY + MINUTE);
        equal(2, store.info("apple").stage, "fuzzy retains stage");
        equal(now + 2 * DAY + MINUTE, store.info("apple").dueAt, "fuzzy due one day");
        store.rate("apple", 0, now + DAY + 2 * MINUTE);
        equal(0, store.info("apple").stage, "forgotten resets stage");
        equal(now + DAY + 12 * MINUTE, store.info("apple").dueAt, "forgotten due ten minutes");
        store.rate("apple", 2, now + DAY + 11 * MINUTE);
        equal(0, store.info("apple").stage, "known before ten minutes rejected");
        store.rate("apple", 2, now + DAY + 12 * MINUTE);
        equal(0, store.info("apple").stage, "due but recent feedback prevents farming");
        store.rate("apple", 2, now + DAY + 22 * MINUTE);
        equal(1, store.info("apple").stage, "ten quiet minutes plus due restores stage 1");
        int[] intervals = {2, 4, 7, 15, 30, 60, 60};
        for (int i = 0; i < intervals.length; i++) {
            long due = store.info("apple").dueAt;
            store.rate("apple", 2, due);
            equal(Math.min(i + 2, 7), store.info("apple").stage, "known interval progression");
            equal(due + intervals[i] * DAY, store.info("apple").dueAt, "known interval duration");
        }
        check(store.isSaved("apple"), "learning preserves saved status");
        store.toggleSaved("apple");
        equal(1, store.learnedCount(), "unsaving does not erase learning");
        LearningStore due = new LearningStore(null);
        due.rate("late", 2, now);
        due.rate("beta", 0, now);
        due.rate("alpha", 0, now);
        due.rate("middle", 0, now + MINUTE);
        due.rate("fuzzy", 1, now);
        equal(0, due.info("fuzzy").stage, "first fuzzy stage zero");
        equal(now + DAY, due.info("fuzzy").dueAt, "first fuzzy one day");
        equal(Collections.emptyList(), due.dueWords(now), "future words excluded");
        equal(Arrays.asList("alpha", "beta"), due.dueWords(now + 10 * MINUTE), "inclusive due and alphabetic tie break");
        equal(Arrays.asList("alpha", "beta", "middle", "fuzzy", "late"), due.dueWords(now + DAY), "due sorted by dueAt then word");
        badArgument(() -> due.rate("word", 3, now));
        badArgument(() -> due.rate("word", -1, now));
        badArgument(() -> due.rate("", 0, now));
        badArgument(() -> due.rate("a\nb", 0, now));
        badArgument(() -> due.rate("word", 0, -1));
    }

    private static void localDaysAndTimezone() throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        try {
            long before = time("2026-03-07 23:59");
            LearningStore store = new LearningStore(null);
            List<String> words = Arrays.asList("one", "two");
            store.dailyWords(words, before);
            store.rate("one", 2, before);
            equal(1, store.dailyCompleted(before), "completed before local midnight");
            equal(Arrays.asList("two"), store.dailyWords(words, before + 2 * MINUTE), "local midnight refresh");
            equal(0, store.dailyCompleted(before + 2 * MINUTE), "local midnight resets completion");
            long dstMorning = time("2026-03-08 01:59");
            equal(Arrays.asList("two"), store.dailyWords(words, dstMorning + 2 * MINUTE), "DST jump remains same date");
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Honolulu"));
            equal(1, store.learnedToday(before + 2 * MINUTE), "current timezone used for historical timestamps");
            check(store.completedToday("one", before + 2 * MINUTE), "timezone change updates completed day");
        } finally {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        }
    }

    private static void roundTripAndDiskSafety() throws Exception {
        File file = root.resolve("roundtrip.properties").toFile();
        long now = time("2026-01-02 12:00");
        LearningStore store = new LearningStore(file);
        store.setDailyGoal(5);
        List<String> list = store.dailyWords(Arrays.asList("Apple", "école", "中文", "with space", "x=y:z"), now);
        store.rate("apple", 2, now);
        store.rate("école", 0, now);
        store.toggleSaved("中文");
        store.toggleSaved("D/A");
        store.toggleSaved("catherineⅱ");
        LearningStore reopened = new LearningStore(file);
        equal(5, reopened.dailyGoal(), "goal persisted");
        equal(list, reopened.dailyWords(Collections.singletonList("other"), now), "daily list persisted unchanged");
        equal(2, reopened.dailyCompleted(now), "daily completed persisted");
        equal(2, reopened.learnedToday(now), "first learned timestamp persisted");
        equal(store.info("apple").dueAt, reopened.info("apple").dueAt, "due roundtrip");
        equal(store.info("école").lastReviewed, reopened.info("école").lastReviewed, "unicode review roundtrip");
        check(reopened.isSaved("中文"), "unicode saved roundtrip");
        check(reopened.isSaved("d/a"), "slash in key roundtrip");
        check(reopened.isSaved("catherineⅱ"), "roman numeral in key roundtrip");
        store.toggleSaved("new");
        byte[] latest = Files.readAllBytes(file.toPath());
        ioFailure(() -> reopened.rate("other", 2, now));
        check(reopened.info("other") == null, "stale store write rolled back");
        check(Arrays.equals(latest, Files.readAllBytes(file.toPath())), "stale store cannot clobber disk");
        byte[] corruption = "foreign data must survive".getBytes(StandardCharsets.US_ASCII);
        Files.write(file.toPath(), corruption);
        ioFailure(() -> store.setDailyGoal(20));
        equal(5, store.dailyGoal(), "failed goal write rolled back");
        ioFailure(() -> store.toggleSaved("cannot-save"));
        check(!store.isSaved("cannot-save"), "failed bookmark rolled back");
        ioFailure(() -> store.dailyWords(Collections.singletonList("next"), now + DAY));
        equal(list, store.dailyWords(Collections.<String>emptyList(), now), "failed next-day save rolled back");
        ioFailure(() -> new LearningStore(file));
        check(Arrays.equals(corruption, Files.readAllBytes(file.toPath())), "corruption preserved byte for byte");
        LearningStore missing = new LearningStore(root.resolve("missing/words.properties").toFile());
        ioFailure(() -> missing.rate("test", 2, now));
        equal(0, missing.learnedCount(), "missing parent write rolls back");
        check(!Files.exists(root.resolve("missing")), "no parent creation on failure");
        Path target = root.resolve("link-target.properties");
        LearningStore targetStore = new LearningStore(target.toFile());
        targetStore.setDailyGoal(5);
        byte[] targetBefore = Files.readAllBytes(target);
        Path link = root.resolve("link.properties");
        Files.createSymbolicLink(link, target);
        ioFailure(() -> new LearningStore(link.toFile()));
        Path dangling = root.resolve("dangling.properties");
        Files.createSymbolicLink(dangling, root.resolve("absent-target"));
        ioFailure(() -> new LearningStore(dangling.toFile()));
        Path dirLink = root.resolve("dir-link");
        Files.createSymbolicLink(dirLink, root);
        ioFailure(() -> new LearningStore(dirLink.resolve("fresh.properties").toFile()));
        Path swap = root.resolve("swapped.properties");
        LearningStore swapped = new LearningStore(swap.toFile());
        Files.createSymbolicLink(swap, target);
        ioFailure(() -> swapped.rate("test", 2, now));
        equal(0, swapped.learnedCount(), "symlink swap rolls back");
        check(Arrays.equals(targetBefore, Files.readAllBytes(target)), "symlink target untouched");
        ioFailure(() -> new LearningStore(root.toFile()));
    }

    private static Properties base() {
        Properties p = new Properties();
        p.setProperty("magic", "slisea.words.learning");
        p.setProperty("version", "1");
        p.setProperty("goal", "10");
        p.setProperty("day", "");
        p.setProperty("daily.count", "0");
        return p;
    }

    private static byte[] bytes(Properties p) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.store(out, "test");
        return out.toByteArray();
    }

    private static void rejects(byte[] data) throws Exception {
        Path path = root.resolve("malformed.properties");
        Files.write(path, data);
        ioFailure(() -> new LearningStore(path.toFile()));
        check(Arrays.equals(data, Files.readAllBytes(path)), "malformed file is never rewritten");
    }

    private static void malformedAndLimits() throws Exception {
        rejects(new byte[0]);
        rejects("magic=other\nversion=1\n".getBytes(StandardCharsets.US_ASCII));
        Properties p = base(); p.setProperty("version", "2"); rejects(bytes(p));
        p = base(); p.setProperty("goal", "11"); rejects(bytes(p));
        p = base(); p.setProperty("word.A", "1,1,1,1,1,0"); rejects(bytes(p));
        p = base(); p.setProperty("word.a", "1,1,1,0,1,0"); rejects(bytes(p));
        p = base(); p.setProperty("word.a", "8,1,1,1,1,0"); rejects(bytes(p));
        p = base(); p.setProperty("word.a", "-1,0,0,0,0,0"); rejects(bytes(p));
        p = base(); p.setProperty("word.a", "1,1,1,1,1,2"); rejects(bytes(p));
        p = base(); p.setProperty("other", "1"); rejects(bytes(p));
        p = base(); p.setProperty("day", "2026-02-30"); rejects(bytes(p));
        p = base(); p.setProperty("daily.count", "1"); rejects(bytes(p));
        p = base(); p.setProperty("day", "2026-01-02"); p.setProperty("daily.count", "2");
        p.setProperty("daily.0", "same"); p.setProperty("daily.1", "same"); rejects(bytes(p));
        byte[] good = bytes(base());
        ByteArrayOutputStream duplicate = new ByteArrayOutputStream();
        duplicate.write(good); duplicate.write("goal=5\n".getBytes(StandardCharsets.US_ASCII)); rejects(duplicate.toByteArray());
        duplicate.reset(); duplicate.write(good); duplicate.write("word.a=\\uXXXY\n".getBytes(StandardCharsets.US_ASCII)); rejects(duplicate.toByteArray());
        byte[] oversized = new byte[8 * 1024 * 1024 + 1];
        rejects(oversized);
        p = base();
        for (int i = 0; i < 20000; i++) p.setProperty("word.w" + i, "-1,0,0,0,0,1");
        Path limitFile = root.resolve("limit.properties");
        Files.write(limitFile, bytes(p));
        LearningStore full = new LearningStore(limitFile.toFile());
        equal(20000, full.savedWords().size(), "20000-word bound accepted");
        ioFailure(() -> full.toggleSaved("overflow"));
        check(!full.isSaved("overflow"), "word bound failure rolls back");
        full.toggleSaved("w0");
        full.toggleSaved("replacement");
        equal(20000, new LearningStore(limitFile.toFile()).savedWords().size(), "removing saved-only word frees capacity");
        p.setProperty("word.overflow", "-1,0,0,0,0,1"); rejects(bytes(p));
    }

    private static void concurrency() throws Exception {
        final LearningStore store = new LearningStore(root.resolve("concurrent.properties").toFile());
        final long now = time("2026-01-02 12:00");
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<Throwable> error = new AtomicReference<Throwable>();
        List<Thread> threads = new ArrayList<Thread>();
        for (int i = 0; i < 6; i++) {
            Thread worker = new Thread(() -> {
                try {
                    start.await();
                    for (int j = 0; j < 8; j++) {
                        store.rate("shared", 2, now);
                        store.toggleSaved("shared");
                        store.dailyWords(Arrays.asList("shared", "other"), now);
                        store.savedWords();
                        store.dueWords(now);
                    }
                } catch (Throwable failure) { error.compareAndSet(null, failure); }
            }, "learning-store-test-" + i);
            worker.setDaemon(true);
            threads.add(worker);
            worker.start();
        }
        start.countDown();
        for (Thread worker : threads) {
            worker.join(10000);
            check(!worker.isAlive(), "worker terminates");
        }
        if (error.get() != null) throw new AssertionError("Concurrent operation failed", error.get());
        equal(48, store.info("shared").reviews, "concurrent reviews not lost");
        equal(1, store.info("shared").stage, "concurrent early recognition cannot farm stages");
        check(!store.isSaved("shared"), "concurrent even toggles preserved");
        equal(48, new LearningStore(root.resolve("concurrent.properties").toFile()).info("shared").reviews,
                "concurrent disk state consistent");
    }

    private static void noTemporaryFiles() throws IOException {
        try (java.nio.file.DirectoryStream<Path> paths = Files.newDirectoryStream(root, ".learning-*.tmp")) {
            check(!paths.iterator().hasNext(), "successful and failed saves leave no temporary files");
        }
    }

    private interface Throwing { void run() throws Exception; }
    private static void ioFailure(Throwing task) throws Exception {
        try { task.run(); throw new AssertionError("Expected IOException"); }
        catch (IOException expected) { checks++; }
    }
    private static void badArgument(Throwing task) throws Exception {
        try { task.run(); throw new AssertionError("Expected IllegalArgumentException"); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static void equal(Object expected, Object actual, String message) {
        check(expected.equals(actual), message + ": expected " + expected + ", got " + actual);
    }
}
