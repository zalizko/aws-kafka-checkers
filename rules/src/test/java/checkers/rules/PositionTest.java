package checkers.rules;

import checkers.rules.IllegalMoveException.Reason;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static checkers.rules.Positions.blackToMove;
import static checkers.rules.Positions.board;
import static checkers.rules.Positions.moves;
import static checkers.rules.Positions.play;
import static checkers.rules.Positions.sq;
import static checkers.rules.Positions.whiteToMove;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PositionTest {

    @Test
    void playMovesThePieceAndPassesTheTurn() {
        Position initial = Position.initial();
        Position next = play(initial, "c3-d4");
        assertEquals(Color.BLACK, next.turn());
        assertEquals(Optional.of(Piece.WHITE_MAN), next.board().pieceAt(sq("d4")));
        assertEquals(Optional.empty(), next.board().pieceAt(sq("c3")));
        assertEquals(Board.initial(), initial.board());
    }

    @Test
    void openingWithForcedCaptures() {
        Position position = play(Position.initial(), "c3-d4", "f6-e5");
        assertEquals(Set.of("d4:f6"), moves(position));
        position = play(position, "d4:f6");
        assertEquals(Set.of("e7:g5", "g7:e5"), moves(position));
        assertEquals(11, position.board().pieces().values().stream().filter(p -> p == Piece.BLACK_MAN).count());
    }

    @Test
    void capturedPiecesAreRemovedAfterTheMove() {
        Position next = play(whiteToMove("c1", "d2 f4 h8"), "c1:e3:g5");
        assertEquals(board("g5", "h8"), next.board());
    }

    @Test
    void manReachingTheLastRankBecomesKing() {
        assertEquals(board("Kb8", "h8"), play(whiteToMove("c7", "h8"), "c7-b8").board());
        assertEquals(board("Kh8", "a7"), play(whiteToMove("f6", "g7 a7"), "f6:h8").board());
        assertEquals(board("Kd4", "Ka1"), play(blackToMove("Kd4", "b2"), "b2-a1").board());
    }

    @Test
    void manPromotedDuringCaptureStaysKing() {
        assertEquals(board("Kh4", ""), play(whiteToMove("b6", "c7 f6"), "b6:d8:h4").board());
    }

    @Test
    void rejectsIllegalMovesWithAReason() {
        assertReason(Reason.NO_PIECE, Position.initial(), "d4-e5");
        assertReason(Reason.NOT_YOUR_PIECE, Position.initial(), "b6-a5");
        assertReason(Reason.ILLEGAL_MOVE, Position.initial(), "c3-e5");
        assertReason(Reason.CAPTURE_REQUIRED, whiteToMove("c3 h2", "d4"), "h2-g3");
        assertReason(Reason.CAPTURE_INCOMPLETE, whiteToMove("c1", "d2 f4"), "c1:e3");
        assertReason(Reason.ILLEGAL_MOVE, whiteToMove("Ka1", "c3 f4"), "a1:d4");
        assertReason(Reason.GAME_OVER, whiteToMove("", "d6"), "d6-c5");
    }

    @Test
    void sideWithoutPiecesLoses() {
        assertEquals(GameResult.ONGOING, Position.initial().result());
        Position next = play(whiteToMove("c3", "b4 b6 d6 d4"), "c3:a5:c7:e5:c3");
        assertEquals(GameResult.WHITE_WON, next.result());
    }

    @Test
    void sideWithoutMovesLoses() {
        assertEquals(GameResult.BLACK_WON, whiteToMove("a1", "b2 c3").result());
    }

    private static void assertReason(Reason reason, Position position, String move) {
        IllegalMoveException e = assertThrows(IllegalMoveException.class, () -> position.play(Move.parse(move)));
        assertEquals(reason, e.reason(), e.getMessage());
    }
}
