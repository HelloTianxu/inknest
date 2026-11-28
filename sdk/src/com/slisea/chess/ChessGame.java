package com.slisea.chess;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.nio.charset.StandardCharsets;

/** Pure Java 8 Xiangqi rules. Index = y * 9 + x; Black starts at y=0.
 * Repetition is a simple threefold draw, NOT competition perpetual-check/chase adjudication.
 * Instances are mutable and are not thread safe; give background workers a copy.
 */
public final class ChessGame {
    public static final int RED = 1, BLACK = -1;
    public static final int KING = 1, ADVISOR = 2, ELEPHANT = 3, HORSE = 4,
            ROOK = 5, CANNON = 6, PAWN = 7;
    public static final int MAX_HISTORY = 4096;
    private static final int MAX_SAVE_LENGTH = 50000;
    private final int[] board;
    private final int[] root;
    private final int rootTurn;
    private int side, quiet;
    private final ArrayList<Entry> history = new ArrayList<Entry>();
    private final Map<String, Integer> repetitions = new HashMap<String, Integer>();
    private String position;
    private String outcome;
    private List<Move> moves;

    public static final class Move {
        public final int from, to;
        public Move(int from, int to) { this.from = from; this.to = to; }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Move)) return false;
            Move m = (Move) other;
            return from == m.from && to == m.to;
        }
        @Override public int hashCode() { return from * 97 + to; }
        @Override public String toString() { return from + "-" + to; }
    }

    private static final class Entry {
        final Move move;
        final int captured, quiet;
        final String position;
        Entry(Move move, int captured, int quiet, String position) {
            this.move = move; this.captured = captured;
            this.quiet = quiet; this.position = position;
        }
    }

    public ChessGame() { this(initialBoard(), RED); }
    private ChessGame(int[] initial, int turn) {
        board = initial.clone(); root = initial.clone(); rootTurn = turn; side = turn;
        position = positionKey(); repetitions.put(position, 1);
    }
    private ChessGame(ChessGame source) {
        board = source.board.clone(); root = source.root.clone(); rootTurn = source.rootTurn;
        side = source.side; quiet = source.quiet; position = source.position;
        history.addAll(source.history); repetitions.putAll(source.repetitions);
        // Entries and moves are immutable; cached lists are never exposed directly.
        outcome = source.outcome; moves = source.moves;
    }

    /** Creates an analysis root with zero history. Structural validation does not prove reachability. */
    public static ChessGame fromPosition(int[] pieces, int turn) {
        if (pieces == null || pieces.length != 90 || (turn != RED && turn != BLACK))
            throw new IllegalArgumentException("Invalid board or turn");
        int[][] count = new int[2][8];
        int[] limit = {0, 1, 2, 2, 2, 2, 2, 5};
        for (int i = 0; i < 90; i++) {
            int p = pieces[i];
            if (p < -7 || p > 7) throw new IllegalArgumentException("Invalid piece");
            if (p == 0) continue;
            int s = p > 0 ? RED : BLACK, type = Math.abs(p), x = i % 9, y = i / 9;
            if (++count[s == RED ? 0 : 1][type] > limit[type])
                throw new IllegalArgumentException("Too many pieces");
            if ((type == KING || type == ADVISOR) && !palace(x, y, s))
                throw new IllegalArgumentException("Piece outside palace");
            if (type == ELEPHANT && (s == RED ? y < 5 : y > 4))
                throw new IllegalArgumentException("Elephant across river");
        }
        if (count[0][KING] != 1 || count[1][KING] != 1)
            throw new IllegalArgumentException("Both kings required");
        return new ChessGame(pieces, turn);
    }

    public int pieceAt(int index) { checkIndex(index); return board[index]; }
    public int turn() { return side; }
    public int ply() { return history.size(); }
    public Move lastMove() { return history.isEmpty() ? null : history.get(history.size() - 1).move; }
    public ChessGame copy() { return new ChessGame(this); }
    public String result() { ensureState(); return outcome; }
    public List<Move> legalMoves() { ensureState(); return new ArrayList<Move>(moves); }
    public List<Move> legalMovesFrom(int index) {
        checkIndex(index); ensureState();
        ArrayList<Move> selected = new ArrayList<Move>();
        for (Move m : moves) if (m.from == index) selected.add(m);
        return selected;
    }
    public boolean play(Move move) {
        if (move == null) return false;
        ensureState();
        if (!moves.contains(move)) return false;
        push(move); return true;
    }
    public boolean undo() {
        if (history.isEmpty()) return false;
        int n = repetitions.get(position);
        if (n == 1) repetitions.remove(position); else repetitions.put(position, n - 1);
        Entry entry = history.remove(history.size() - 1);
        board[entry.move.from] = board[entry.move.to]; board[entry.move.to] = entry.captured;
        side = -side; quiet = entry.quiet; position = entry.position;
        outcome = null; moves = null;
        return true;
    }

    // Package-private search fast path; caller must use a move from legalMoves().
    void push(Move move) {
        int captured = board[move.to];
        history.add(new Entry(move, captured, quiet, position));
        board[move.to] = board[move.from]; board[move.from] = 0;
        quiet = captured == 0 ? quiet + 1 : 0; side = -side;
        position = positionKey(); Integer n = repetitions.get(position);
        repetitions.put(position, n == null ? 1 : n + 1);
        outcome = null; moves = null;
    }

    public boolean inCheck(int player) {
        if (player != RED && player != BLACK) throw new IllegalArgumentException("Invalid side");
        int king = -1;
        for (int i = 0; i < 90; i++) if (board[i] == player * KING) { king = i; break; }
        if (king < 0) return true;
        for (int i = 0; i < 90; i++)
            if (board[i] * player < 0 && attacks(i, king)) return true;
        return false;
    }

    private void ensureState() {
        if (outcome != null) return;
        ArrayList<Move> legal = generateLegal();
        outcome = "";
        if (legal.isEmpty()) outcome = side == RED ? "黑方胜" : "红方胜";
        else if (repetitions.get(position) >= 3)
            outcome = "和棋（三次重复，简化规则，非竞赛长将长捉判定）";
        else if (quiet >= 120) outcome = "和棋（120半回合无吃子）";
        else if (history.size() >= MAX_HISTORY) outcome = "和棋（棋谱达到上限）";
        moves = outcome.isEmpty() ? Collections.unmodifiableList(legal) : Collections.<Move>emptyList();
    }
    private ArrayList<Move> generateLegal() {
        ArrayList<Move> legal = new ArrayList<Move>(48);
        for (int from = 0; from < 90; from++) {
            int piece = board[from];
            if (piece * side <= 0) continue;
            for (int to = 0; to < 90; to++) {
                if (board[to] * side > 0 || Math.abs(board[to]) == KING || !attacks(from, to)) continue;
                int captured = board[to]; board[to] = piece; board[from] = 0;
                boolean safe = !inCheck(side);
                board[from] = piece; board[to] = captured;
                if (safe) legal.add(new Move(from, to));
            }
        }
        return legal;
    }
    private boolean attacks(int from, int to) {
        if (from == to) return false;
        int p = board[from], s = p > 0 ? RED : BLACK;
        int x = from % 9, y = from / 9, tx = to % 9, ty = to / 9;
        int dx = tx - x, dy = ty - y, ax = Math.abs(dx), ay = Math.abs(dy);
        switch (Math.abs(p)) {
        case KING:
            if (dx == 0 && board[to] == -s * KING && screens(from, to) == 0) return true;
            return ax + ay == 1 && palace(tx, ty, s);
        case ADVISOR: return ax == 1 && ay == 1 && palace(tx, ty, s);
        case ELEPHANT:
            return ax == 2 && ay == 2 && (s == RED ? ty >= 5 : ty <= 4)
                    && board[(y + dy / 2) * 9 + x + dx / 2] == 0;
        case HORSE:
            if (ax == 2 && ay == 1) return board[y * 9 + x + dx / 2] == 0;
            if (ax == 1 && ay == 2) return board[(y + dy / 2) * 9 + x] == 0;
            return false;
        case ROOK: return (dx == 0 || dy == 0) && screens(from, to) == 0;
        case CANNON:
            return (dx == 0 || dy == 0) && screens(from, to) == (board[to] == 0 ? 0 : 1);
        case PAWN:
            return dx == 0 && dy == -s || dy == 0 && ax == 1 && (s == RED ? y <= 4 : y >= 5);
        default: return false;
        }
    }
    private int screens(int from, int to) {
        int step = from % 9 == to % 9 ? (to > from ? 9 : -9) : (to > from ? 1 : -1);
        int count = 0;
        for (int i = from + step; i != to; i += step) if (board[i] != 0) count++;
        return count;
    }
    private static boolean palace(int x, int y, int s) {
        return x >= 3 && x <= 5 && (s == RED ? y >= 7 && y <= 9 : y >= 0 && y <= 2);
    }
    private static void checkIndex(int i) {
        if (i < 0 || i >= 90) throw new IndexOutOfBoundsException("Board index: " + i);
    }
    private String positionKey() {
        char[] key = new char[91];
        for (int i = 0; i < 90; i++) key[i] = (char) ('h' + board[i]);
        key[90] = side == RED ? 'r' : 'b'; return new String(key);
    }
    private static int[] initialBoard() {
        int[] b = new int[90];
        int[] back = {ROOK, HORSE, ELEPHANT, ADVISOR, KING, ADVISOR, ELEPHANT, HORSE, ROOK};
        for (int x = 0; x < 9; x++) { b[x] = -back[x]; b[81 + x] = back[x]; }
        b[19] = b[25] = -CANNON; b[64] = b[70] = CANNON;
        for (int x = 0; x < 9; x += 2) { b[27 + x] = -PAWN; b[54 + x] = PAWN; }
        return b;
    }

    /** Versioned, bounded, checksummed root + complete move history; never trusts a final-board snapshot. */
    public String encode() {
        StringBuilder text = new StringBuilder("XQ1|").append(rootTurn).append('|');
        for (int i = 0; i < 90; i++) { if (i != 0) text.append(','); text.append(root[i]); }
        text.append('|');
        for (int i = 0; i < history.size(); i++) {
            if (i != 0) text.append(','); text.append(history.get(i).move);
        }
        String payload = text.toString(); return payload + '|' + checksum(payload);
    }
    public static ChessGame decode(String text) throws IllegalArgumentException {
        if (text == null || text.length() > MAX_SAVE_LENGTH) throw new IllegalArgumentException("Invalid save size");
        try {
            String[] fields = text.split("\\|", -1);
            if (fields.length != 5 || !"XQ1".equals(fields[0])) throw new IllegalArgumentException("Invalid save version");
            String payload = text.substring(0, text.lastIndexOf('|'));
            if (!checksum(payload).equals(fields[4])) throw new IllegalArgumentException("Save checksum mismatch");
            String[] cells = fields[2].split(",", -1);
            if (cells.length != 90) throw new IllegalArgumentException("Invalid board size");
            int[] initial = new int[90];
            for (int i = 0; i < 90; i++) initial[i] = Integer.parseInt(cells[i]);
            ChessGame game = fromPosition(initial, Integer.parseInt(fields[1]));
            if (!fields[3].isEmpty()) {
                String[] records = fields[3].split(",", -1);
                if (records.length > MAX_HISTORY) throw new IllegalArgumentException("Too many moves");
                for (String record : records) {
                    String[] pair = record.split("-", -1);
                    if (pair.length != 2) throw new IllegalArgumentException("Invalid move record");
                    Move move = new Move(Integer.parseInt(pair[0]), Integer.parseInt(pair[1]));
                    if (!game.play(move)) throw new IllegalArgumentException("Illegal move in save");
                }
            }
            if (!game.encode().equals(text)) throw new IllegalArgumentException("Noncanonical save");
            return game;
        } catch (NumberFormatException e) { throw new IllegalArgumentException("Invalid save number", e); }
    }
    private static String checksum(String payload) {
        CRC32 crc = new CRC32(); crc.update(payload.getBytes(StandardCharsets.UTF_8));
        return Long.toHexString(crc.getValue());
    }
}
