package com.slisea.chess;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;
import static com.slisea.chess.ChessGame.*;

/** Standalone assertions; no JUnit, proprietary SDK, or network. */
public final class ChessRulesTest {
    private static int assertions;
    public static void main(String[] args) throws Exception {
        initialAndPerft(); pieces(); safetyAndEndings(); repetitionAndUndo(); quietDraw(); saves(); ai();
        System.out.println("ChessRulesTest: " + assertions + " assertions passed (perft 44/1920/79666)");
    }
    private static void ok(boolean value, String message) {
        assertions++; if (!value) throw new AssertionError(message);
    }
    private static void equal(Object expected, Object actual, String message) {
        ok(expected.equals(actual), message + ": expected " + expected + ", got " + actual);
    }
    private static ChessGame.Move move(int from, int to) { return new ChessGame.Move(from, to); }
    private static int[] base() {
        int[] b = new int[90]; b[4] = -KING; b[85] = KING; b[49] = PAWN; return b;
    }
    private static boolean allows(ChessGame game, int from, int to) { return game.legalMovesFrom(from).contains(move(from, to)); }
    private static ChessGame red(int[] b) { return ChessGame.fromPosition(b, RED); }
    private static long perft(ChessGame game, int depth) {
        if (depth == 0) return 1;
        long nodes = 0;
        for (ChessGame.Move m : game.legalMoves()) {
            game.push(m); nodes += perft(game, depth - 1); game.undo();
        }
        return nodes;
    }
    private static void initialAndPerft() {
        ChessGame g = new ChessGame();
        equal(RED, g.turn(), "red starts"); equal(-ROOK, g.pieceAt(0), "black back rank");
        equal(ROOK, g.pieceAt(89), "red back rank"); equal("", g.result(), "ongoing");
        equal(44, g.legalMoves().size(), "initial legal count");
        equal(1920L, perft(g, 2), "perft 2"); equal(79666L, perft(g, 3), "perft 3");
        equal(0, g.ply(), "perft leaves no history"); ok(g.lastMove() == null && !g.undo(), "no initial undo");
        ok(move(1, 2).equals(move(1, 2)) && move(1, 2).hashCode() == move(1, 2).hashCode(), "move equality");
        ok(!g.play(null) && !g.play(move(-1, 200)) && !g.play(move(0, 9)), "invalid plays rejected");
        List<ChessGame.Move> detached = g.legalMoves(); detached.clear(); equal(44, g.legalMoves().size(), "list defensive");
    }
    private static void pieces() {
        int[] b = base(); b[67] = HORSE;
        ok(allows(red(b), 67, 48), "horse clear leg"); b[58] = PAWN;
        ok(!allows(red(b), 67, 48), "horse blocked leg");
        b = base(); b[83] = ELEPHANT;
        ok(allows(red(b), 83, 63), "elephant diagonal"); b[73] = PAWN;
        ok(!allows(red(b), 83, 63), "elephant blocked eye");
        b = base(); b[47] = ELEPHANT;
        ok(!allows(red(b), 47, 31), "elephant cannot cross river");
        b = base(); b[84] = ADVISOR;
        ok(allows(red(b), 84, 76), "advisor diagonal palace");
        ok(!allows(red(b), 84, 74) && !allows(red(b), 84, 75), "advisor cannot leave palace or move straight");
        ok(allows(red(b), 85, 76) && !allows(red(b), 85, 75), "king orthogonal palace");
        b = base(); b[64] = CANNON; b[19] = -HORSE;
        ok(!allows(red(b), 64, 19), "cannon cannot capture with no screen");
        ok(allows(red(b), 64, 55), "cannon quiet move"); b[46] = PAWN;
        ok(allows(red(b), 64, 19), "cannon one screen");
        ok(!allows(red(b), 64, 37), "cannon cannot jump to empty square"); b[37] = -PAWN;
        ok(!allows(red(b), 64, 19), "cannon two screens");
        b = base(); b[54] = PAWN;
        ok(allows(red(b), 54, 45) && !allows(red(b), 54, 55) && !allows(red(b), 54, 63), "pawn before river");
        b = base(); b[36] = PAWN;
        ok(allows(red(b), 36, 37) && allows(red(b), 36, 27) && !allows(red(b), 36, 45), "pawn after river");
        b = base(); b[27] = -PAWN; ChessGame black = ChessGame.fromPosition(b, BLACK);
        ok(allows(black, 27, 36) && !allows(black, 27, 28), "black pawn orientation");
        b = base(); b[45] = -PAWN; black = ChessGame.fromPosition(b, BLACK);
        ok(allows(black, 45, 46) && !allows(black, 45, 36), "black pawn river");
        b = base(); b[63] = ROOK; b[45] = PAWN;
        ok(allows(red(b), 63, 54) && !allows(red(b), 63, 36), "rook blocked");
    }
    private static void safetyAndEndings() {
        int[] b = base(); b[49] = ROOK;
        ok(!allows(red(b), 49, 48), "cannot expose facing kings");
        b[49] = 0; ChessGame facing = red(b);
        ok(facing.inCheck(RED) && facing.inCheck(BLACK), "flying kings check");
        ok(!allows(facing, 85, 4), "no king capture pseudo move");
        b = base(); b[81] = -ROOK; ChessGame check = red(b);
        ok(check.inCheck(RED) && !check.inCheck(BLACK), "rook check");
        for (ChessGame.Move m : check.legalMoves()) {
            ChessGame copy = check.copy(); ok(copy.play(m) && !copy.inCheck(RED), "every check evasion safe");
        }
        b = new int[90]; b[4] = -KING; b[85] = KING; b[49] = PAWN; b[12] = ROOK; b[14] = ROOK;
        ChessGame stuck = ChessGame.fromPosition(b, BLACK);
        ok(!stuck.inCheck(BLACK), "stalemate not in check"); equal("红方胜", stuck.result(), "stalemate loses");
        ok(stuck.legalMoves().isEmpty() && !stuck.play(move(4, 3)), "terminal rejects play");
        b[13] = PAWN; ChessGame mate = ChessGame.fromPosition(b, BLACK);
        ok(mate.inCheck(BLACK), "mate in check"); equal("红方胜", mate.result(), "checkmate loses");
    }
    private static void repetitionAndUndo() {
        ChessGame game = new ChessGame(); String initial = game.encode();
        int[][] cycle = {{82, 63}, {1, 18}, {63, 82}, {18, 1}};
        for (int n = 0; n < 2; n++) for (int[] step : cycle) ok(game.play(move(step[0], step[1])), "repetition move");
        ok(game.result().contains("三次重复") && game.result().contains("非竞赛"), "simplified repetition draw explicit");
        equal(8, game.ply(), "repetition ply"); equal(move(18, 1), game.lastMove(), "last move");
        ChessGame restored = ChessGame.decode(game.encode()); equal(game.result(), restored.result(), "draw survives replay");
        ok(game.undo() && game.result().isEmpty(), "undo reopens repetition");
        ok(game.play(move(18, 1)) && game.result().contains("三次重复"), "replay same repetition");
        while (game.undo()) { }
        equal(initial, game.encode(), "all undo restores save");
    }
    private static void quietDraw() {
        // Deterministically walk a sparse material position, avoiding repetition and terminal moves.
        Random random = new Random(9173); int[] b = base(); b[81] = ROOK; b[8] = -ROOK;
        ChessGame g = red(b);
        for (int ply = 0; ply < 120; ply++) {
            List<ChessGame.Move> moves = g.legalMoves(); boolean played = false;
            int offset = random.nextInt(moves.size());
            for (int j = 0; j < moves.size(); j++) {
                ChessGame.Move m = moves.get((offset + j) % moves.size());
                if (g.pieceAt(m.to) != 0) continue;
                g.play(m);
                if (g.result().isEmpty() && !g.inCheck(g.turn()) || (ply == 119 && g.result().contains("120半回合"))) { played = true; break; }
                g.undo();
            }
            ok(played, "quiet walk at " + ply);
        }
        ok(g.result().contains("120半回合"), "120 quiet halfmoves draw");
        equal(g.encode(), ChessGame.decode(g.encode()).encode(), "quiet draw replays");
        ok(g.undo() && g.result().isEmpty(), "quiet draw undo");
        // A capture resets the counter and undo restores captured material.
        b = base(); b[63] = ROOK; b[54] = -PAWN; g = red(b); String before = g.encode();
        ok(g.play(move(63, 54)) && g.pieceAt(54) == ROOK, "capture applied");
        ok(g.undo(), "capture undo"); equal(before, g.encode(), "capture undo exact");
    }
    private static void bad(String save, String label) {
        try { ChessGame.decode(save); throw new AssertionError("Accepted " + label); }
        catch (IllegalArgumentException expected) { assertions++; }
    }
    private static String signed(String payload) {
        CRC32 crc = new CRC32(); crc.update(payload.getBytes(StandardCharsets.UTF_8));
        return payload + "|" + Long.toHexString(crc.getValue());
    }
    private static void saves() {
        ChessGame g = new ChessGame();
        for (int n = 0; n < 12; n++) ok(g.play(g.legalMoves().get(n % g.legalMoves().size())), "save game move");
        String encoded = g.encode(); ChessGame restored = ChessGame.decode(encoded);
        equal(encoded, restored.encode(), "canonical roundtrip"); equal(g.ply(), restored.ply(), "history roundtrip");
        for (int i = 0; i < 90; i++) equal(g.pieceAt(i), restored.pieceAt(i), "board roundtrip");
        ChessGame copy = g.copy(); ok(copy.undo(), "copy undo"); equal(encoded, g.encode(), "copy isolation");
        bad(null, "null"); bad("", "empty"); bad(encoded + "x", "bad crc"); bad(encoded.replace("XQ1", "XQ2"), "version");
        String start = new ChessGame().encode(); String[] parts = start.split("\\|", -1);
        String prefix = "XQ1|1|" + parts[2] + "|";
        bad(signed(prefix + "0-9"), "illegal replay despite valid crc");
        bad(signed(prefix + "90-91"), "out of range move");
        bad(signed(prefix + "54--45"), "malformed move");
        bad(signed("XQ1|0|" + parts[2] + "|"), "invalid side");
        bad(signed("XQ1|1|0|"), "invalid board length");
        bad(signed("XQ1|1|" + parts[2].replaceFirst("-5", "8") + "|"), "invalid piece");
        bad(signed("XQ1|1|" + parts[2].replaceFirst("-1,", "0,") + "|"), "missing king");
        StringBuilder over = new StringBuilder(prefix);
        for (int n = 0; n <= MAX_HISTORY; n++) { if (n > 0) over.append(','); over.append("82-63"); }
        bad(signed(over.toString()), "history overflow");
        bad(new String(new char[50001]), "save length bound");
        int[] b = base(); ChessGame detached = red(b); b[85] = 0;
        equal(KING, detached.pieceAt(85), "root input defensive");
    }
    private static void ai() throws Exception {
        final ChessAI ai = new ChessAI(); final ChessGame game = new ChessGame(); String before = game.encode();
        for (int level = 1; level <= 3; level++) {
            long start = System.nanoTime(); ChessGame.Move selected = ai.choose(game, level, 35);
            long ms = (System.nanoTime() - start) / 1000000L;
            ok(game.legalMoves().contains(selected), "AI legal level " + level);
            ok(ms < 600, "AI respects short budget, elapsed=" + ms);
            equal(before, game.encode(), "AI no mutation");
            System.out.println("AI level " + level + " budget=35ms elapsed=" + ms + "ms move=" + selected);
        }
        ok(game.legalMoves().contains(ai.choose(game, 0, 0)), "zero budget fallback");
        ok(game.legalMoves().contains(ai.choose(game, 9, -1)), "negative budget fallback");
        Thread.currentThread().interrupt();
        try { ok(ai.choose(game, 3, 1500) == null && Thread.currentThread().isInterrupted(), "pre-cancel preserves interrupt"); }
        finally { Thread.interrupted(); }
        final AtomicReference<Throwable> error = new AtomicReference<Throwable>();
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicReference<Boolean> interrupted = new AtomicReference<Boolean>();
        Thread worker = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    started.countDown();
                    ChessGame.Move m = ai.choose(game, 3, Long.MAX_VALUE);
                    interrupted.set(Thread.currentThread().isInterrupted());
                    if (m != null && !game.legalMoves().contains(m)) throw new AssertionError("Cancelled search returned illegal move");
                } catch (Throwable t) { error.set(t); }
            }
        }, "chess-cancel-test");
        worker.start();
        try {
            ok(started.await(1, TimeUnit.SECONDS), "search worker started");
            Thread.sleep(15); // Let the worker enter search, rather than testing only pre-cancellation.
            long cancelledAt = System.nanoTime();
            worker.interrupt(); worker.join(1000);
            ok(!worker.isAlive() && error.get() == null, "active cancellation returns promptly");
            ok(Boolean.TRUE.equals(interrupted.get()), "active cancellation preserves interrupt");
            System.out.println("AI active cancellation elapsed=" + ((System.nanoTime() - cancelledAt) / 1000000L) + "ms");
        } finally { worker.interrupt(); worker.join(2000); }
        equal(before, game.encode(), "cancelled AI no mutation");
        for (int level = 1; level <= 3; level++) {
            long budget = new long[] {300, 800, 1500}[level - 1];
            long start = System.nanoTime(); ChessGame.Move m = ai.choose(game, level, budget);
            long elapsed = (System.nanoTime() - start) / 1000000L;
            ok(game.legalMoves().contains(m), "normal budget AI legal");
            ok(elapsed < budget + 400, "normal budget bounded: " + elapsed);
            equal(before, game.encode(), "normal budget no mutation");
            System.out.println("AI level " + level + " budget=" + budget + "ms elapsed=" + elapsed + "ms move=" + m);
        }
        int[] b = new int[90]; b[4] = -KING; b[85] = KING; b[49] = PAWN; b[12] = ROOK; b[14] = ROOK;
        ok(ai.choose(ChessGame.fromPosition(b, BLACK), 2, 20) == null, "terminal AI returns null");
    }
}
