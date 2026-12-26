package checkers.rules;

import checkers.rules.IllegalMoveException.Reason;
import checkers.rules.MoveGenerator.Candidate;

import java.util.List;
import java.util.Objects;

public record Position(Board board, Color turn) {

    public Position {
        Objects.requireNonNull(board, "board");
        Objects.requireNonNull(turn, "turn");
    }

    public static Position initial() {
        return new Position(Board.initial(), Color.WHITE);
    }

    public List<Move> legalMoves() {
        return MoveGenerator.legalMoves(board, turn).stream().map(Candidate::move).toList();
    }

    public Position play(Move move) {
        List<Candidate> candidates = MoveGenerator.legalMoves(board, turn);
        for (Candidate candidate : candidates) {
            if (candidate.move().path().equals(move.path())) {
                return new Position(apply(candidate), turn.opponent());
            }
        }
        throw rejection(move, candidates);
    }

    public GameResult result() {
        if (!MoveGenerator.legalMoves(board, turn).isEmpty()) {
            return GameResult.ONGOING;
        }
        return turn == Color.WHITE ? GameResult.BLACK_WON : GameResult.WHITE_WON;
    }

    private Board apply(Candidate candidate) {
        Move move = candidate.move();
        Piece piece = board.get(move.from());
        boolean promotes = !piece.isKing()
                && move.path().stream().skip(1).anyMatch(square -> square.rank() == turn.promotionRank());
        Board next = board.without(move.from());
        for (Square captured : candidate.captured()) {
            next = next.without(captured);
        }
        return next.with(move.to(), promotes ? piece.promoted() : piece);
    }

    private IllegalMoveException rejection(Move move, List<Candidate> candidates) {
        if (candidates.isEmpty()) {
            return new IllegalMoveException(Reason.GAME_OVER, "The game is over");
        }
        Piece piece = board.get(move.from());
        if (piece == null) {
            return new IllegalMoveException(Reason.NO_PIECE, "No piece on " + move.from());
        }
        if (piece.color() != turn) {
            return new IllegalMoveException(Reason.NOT_YOUR_PIECE, "The piece on " + move.from() + " is not yours");
        }
        boolean captureRequired = candidates.getFirst().move().capture();
        if (captureRequired && candidates.stream().anyMatch(candidate -> startsWith(candidate.move(), move))) {
            return new IllegalMoveException(Reason.CAPTURE_INCOMPLETE, "The capture must continue after " + move);
        }
        if (captureRequired && !move.capture()) {
            return new IllegalMoveException(Reason.CAPTURE_REQUIRED, "A capture is mandatory");
        }
        return new IllegalMoveException(Reason.ILLEGAL_MOVE, "Illegal move " + move);
    }

    private static boolean startsWith(Move longer, Move prefix) {
        List<Square> path = longer.path();
        return path.size() > prefix.path().size() && path.subList(0, prefix.path().size()).equals(prefix.path());
    }
}
