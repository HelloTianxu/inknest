package com.slisea.chess;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Offline, deterministic iterative-deepening alpha-beta. No threads or network are created.
 * Budget is best effort at a move-generation boundary, not a real-time scheduling guarantee.
 * Thread interruption cancels without clearing the flag. Input is never mutated.
 */
public final class ChessAI {
    private static final int WIN = 1000000;
    private static final int[] VALUE = {0, 20000, 120, 120, 300, 600, 330, 70};
    private static final long[] DEFAULT_BUDGET = {300, 800, 1500};
    private static final int[] MAX_DEPTH = {3, 5, 7};

    /** level is clamped to 1..3; budget<=0 returns the first legal move without searching.
     * The supplied budget is capped to the level's Kindle-friendly 300/800/1500 ms.
     * Cancellation returns null (or the last completed iteration if interrupted mid-search).
     */
    public ChessGame.Move choose(ChessGame game, int level, long budgetMillis) {
        if (game == null) throw new IllegalArgumentException("Game is required");
        if (Thread.currentThread().isInterrupted()) return null;
        int difficulty = Math.max(1, Math.min(3, level)) - 1;
        long millis = Math.max(0, Math.min(budgetMillis, DEFAULT_BUDGET[difficulty]));
        Search search = new Search(System.nanoTime(), millis * 1000000L);
        ChessGame position = game.copy();
        List<ChessGame.Move> legal = position.legalMoves();
        if (legal.isEmpty() || Thread.currentThread().isInterrupted()) return null;
        ChessGame.Move best = legal.get(0);
        if (millis == 0) return best;
        order(position, legal, null);
        for (int depth = 1; depth <= MAX_DEPTH[difficulty]; depth++) {
            try {
                search.check();
                order(position, legal, best);
                int alpha = -WIN * 2;
                ChessGame.Move iterationBest = best;
                for (ChessGame.Move move : legal) {
                    search.check();
                    position.push(move);
                    int score;
                    try { score = -search.negamax(position, depth - 1, -WIN * 2, -alpha, 1); }
                    finally { position.undo(); }
                    if (score > alpha) { alpha = score; iterationBest = move; }
                }
                search.check();
                best = iterationBest;
                if (alpha > WIN - 1000) break;
            } catch (Stopped ignored) { break; }
        }
        return best;
    }

    private static final class Stopped extends RuntimeException {
        private static final long serialVersionUID = 1L;
        @Override public synchronized Throwable fillInStackTrace() { return this; }
    }
    private static final Stopped STOPPED = new Stopped();
    private static final class Search {
        final long start, budget;
        Search(long start, long budget) { this.start = start; this.budget = budget; }
        void check() {
            if (Thread.currentThread().isInterrupted() || System.nanoTime() - start >= budget) throw STOPPED;
        }
        int negamax(ChessGame game, int depth, int alpha, int beta, int distance) {
            check();
            List<ChessGame.Move> moves = game.legalMoves();
            check();
            if (moves.isEmpty()) {
                String result = game.result();
                if (result.startsWith("和棋")) return 0;
                return -WIN + distance;
            }
            if (depth == 0) return evaluate(game);
            order(game, moves, null);
            int best = -WIN * 2;
            for (ChessGame.Move move : moves) {
                check();
                game.push(move);
                int score;
                try { score = -negamax(game, depth - 1, -beta, -alpha, distance + 1); }
                finally { game.undo(); }
                best = Math.max(best, score);
                alpha = Math.max(alpha, score);
                if (alpha >= beta) break;
            }
            return best;
        }
    }
    private static void order(final ChessGame game, List<ChessGame.Move> moves, final ChessGame.Move preferred) {
        Collections.sort(moves, new Comparator<ChessGame.Move>() {
            @Override public int compare(ChessGame.Move a, ChessGame.Move b) {
                return priority(game, b, preferred) - priority(game, a, preferred);
            }
        });
    }
    private static int priority(ChessGame game, ChessGame.Move move, ChessGame.Move preferred) {
        if (move.equals(preferred)) return 100000;
        int target = Math.abs(game.pieceAt(move.to));
        return target == 0 ? 0 : 10000 + VALUE[target] * 10 - VALUE[Math.abs(game.pieceAt(move.from))];
    }
    private static int evaluate(ChessGame game) {
        int score = 0;
        for (int i = 0; i < 90; i++) {
            int p = game.pieceAt(i);
            if (p == 0) continue;
            int side = p > 0 ? ChessGame.RED : ChessGame.BLACK;
            int type = Math.abs(p), x = i % 9, advance = side == ChessGame.RED ? 9 - i / 9 : i / 9;
            int bonus = 0;
            if (type == ChessGame.PAWN) bonus = advance * 6 + (advance >= 5 ? 35 + (4 - Math.abs(x - 4)) * 4 : 0);
            else if (type == ChessGame.HORSE) bonus = (4 - Math.abs(x - 4)) * 6 + Math.min(advance, 6) * 3;
            else if (type == ChessGame.ROOK || type == ChessGame.CANNON) bonus = (4 - Math.abs(x - 4)) * 3 + Math.min(advance, 6) * 2;
            score += side * (VALUE[type] + bonus);
        }
        return score * game.turn();
    }
}
