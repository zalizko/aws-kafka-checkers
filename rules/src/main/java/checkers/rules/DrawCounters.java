package checkers.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public record DrawCounters(List<String> positions, int kingMoves, int threeKingsMoves) {

    public enum Reason { REPETITION, KING_MOVES, THREE_KINGS }

    static final int REPETITIONS = 3;
    static final int KING_MOVES_LIMIT = 2 * 15;
    static final int THREE_KINGS_LIMIT = 15;

    public DrawCounters {
        positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
    }

    public static DrawCounters start(Position position) {
        return new DrawCounters(List.of(key(position)), 0, 0);
    }

    public DrawCounters after(Position before, Move move, Position after) {
        boolean capture = after.board().pieces().size() < before.board().pieces().size();
        boolean manMoved = !before.board().get(move.from()).isKing();
        boolean irreversible = capture || manMoved;

        List<String> nextPositions = new ArrayList<>(irreversible ? List.of() : positions);
        nextPositions.add(key(after));

        Color stronger = threeKingsSide(after.board());
        int nextThreeKings = 0;
        if (stronger != null && stronger == threeKingsSide(before.board())) {
            nextThreeKings = threeKingsMoves + (before.turn() == stronger ? 1 : 0);
        }
        return new DrawCounters(nextPositions, irreversible ? 0 : kingMoves + 1, nextThreeKings);
    }

    public Reason draw() {
        if (!positions.isEmpty() && Collections.frequency(positions, positions.getLast()) >= REPETITIONS) {
            return Reason.REPETITION;
        }
        if (kingMoves >= KING_MOVES_LIMIT) {
            return Reason.KING_MOVES;
        }
        return threeKingsMoves >= THREE_KINGS_LIMIT ? Reason.THREE_KINGS : null;
    }

    public static String key(Position position) {
        StringBuilder key = new StringBuilder(position.turn() == Color.WHITE ? "W " : "B ");
        for (int rank = 0; rank < 8; rank++) {
            for (int file = 0; file < 8; file++) {
                Square square = new Square(file, rank);
                if (square.isDark()) {
                    Piece piece = position.board().get(square);
                    key.append(piece == null ? '.' : piece.symbol());
                }
            }
        }
        return key.toString();
    }

    private static Color threeKingsSide(Board board) {
        for (Color side : Color.values()) {
            long kings = board.pieces().values().stream().filter(p -> p.color() == side && p.isKing()).count();
            List<Piece> enemy = board.pieces().values().stream().filter(p -> p.color() != side).toList();
            if (kings >= 3 && enemy.size() == 1 && enemy.getFirst().isKing()) {
                return side;
            }
        }
        return null;
    }
}
