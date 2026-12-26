package checkers.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class MoveGenerator {

    record Candidate(Move move, List<Square> captured) {
    }

    private record Direction(int file, int rank) {
    }

    private static final List<Direction> DIRECTIONS = List.of(
            new Direction(1, 1), new Direction(-1, 1), new Direction(1, -1), new Direction(-1, -1));

    private MoveGenerator() {
    }

    static List<Candidate> legalMoves(Board board, Color color) {
        Map<Square, Piece> own = new LinkedHashMap<>();
        board.pieces().forEach((square, piece) -> {
            if (piece.color() == color) {
                own.put(square, piece);
            }
        });

        List<Candidate> captures = new ArrayList<>();
        own.forEach((square, piece) -> {
            List<Square> path = new ArrayList<>(List.of(square));
            continueCapture(board.without(square), piece, path, new ArrayList<>(), captures);
        });
        if (!captures.isEmpty()) {
            return captures;
        }

        List<Candidate> moves = new ArrayList<>();
        own.forEach((square, piece) -> addSimpleMoves(board, square, piece, moves));
        return moves;
    }

    private static void continueCapture(Board board, Piece piece, List<Square> path, List<Square> captured,
                                        List<Candidate> out) {
        Square at = path.getLast();
        boolean continued = false;
        for (Direction direction : DIRECTIONS) {
            Square victim = victim(board, piece, at, direction, captured);
            if (victim == null) {
                continue;
            }
            continued = true;
            captured.add(victim);
            List<Square> landings = landings(board, piece, victim, direction);
            List<Square> continuing = landings.stream()
                    .filter(landing -> canCapture(board, promote(piece, landing), landing, captured))
                    .toList();
            for (Square landing : continuing.isEmpty() ? landings : continuing) {
                path.add(landing);
                continueCapture(board, promote(piece, landing), path, captured, out);
                path.removeLast();
            }
            captured.removeLast();
        }
        if (!continued && path.size() > 1) {
            out.add(new Candidate(new Move(path, true), List.copyOf(captured)));
        }
    }

    private static Square victim(Board board, Piece piece, Square from, Direction direction, List<Square> captured) {
        Square square = from.step(direction.file(), direction.rank());
        if (piece.isKing()) {
            while (square != null && board.get(square) == null) {
                square = square.step(direction.file(), direction.rank());
            }
        }
        if (square == null || captured.contains(square)) {
            return null;
        }
        Piece target = board.get(square);
        if (target == null || target.color() == piece.color()) {
            return null;
        }
        Square landing = square.step(direction.file(), direction.rank());
        return landing != null && board.get(landing) == null ? square : null;
    }

    private static List<Square> landings(Board board, Piece piece, Square victim, Direction direction) {
        List<Square> landings = new ArrayList<>();
        Square square = victim.step(direction.file(), direction.rank());
        while (square != null && board.get(square) == null) {
            landings.add(square);
            if (!piece.isKing()) {
                break;
            }
            square = square.step(direction.file(), direction.rank());
        }
        return landings;
    }

    private static boolean canCapture(Board board, Piece piece, Square at, List<Square> captured) {
        return DIRECTIONS.stream().anyMatch(direction -> victim(board, piece, at, direction, captured) != null);
    }

    private static Piece promote(Piece piece, Square square) {
        return !piece.isKing() && square.rank() == piece.color().promotionRank() ? piece.promoted() : piece;
    }

    private static void addSimpleMoves(Board board, Square from, Piece piece, List<Candidate> out) {
        for (Direction direction : DIRECTIONS) {
            if (!piece.isKing() && direction.rank() != piece.color().forward()) {
                continue;
            }
            Square to = from.step(direction.file(), direction.rank());
            while (to != null && board.get(to) == null) {
                out.add(new Candidate(new Move(List.of(from, to), false), List.of()));
                if (!piece.isKing()) {
                    break;
                }
                to = to.step(direction.file(), direction.rank());
            }
        }
    }
}
