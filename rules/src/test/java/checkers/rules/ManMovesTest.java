package checkers.rules;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static checkers.rules.Positions.blackToMove;
import static checkers.rules.Positions.moves;
import static checkers.rules.Positions.whiteToMove;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ManMovesTest {

    @Test
    void openingMoves() {
        assertEquals(Set.of("a3-b4", "c3-b4", "c3-d4", "e3-d4", "e3-f4", "g3-f4", "g3-h4"),
                moves(Position.initial()));
        assertEquals(Set.of("b6-a5", "b6-c5", "d6-c5", "d6-e5", "f6-e5", "f6-g5", "h6-g5"),
                moves(new Position(Board.initial(), Color.BLACK)));
    }

    @Test
    void menMoveForwardOnly() {
        assertEquals(Set.of("d4-c5", "d4-e5"), moves(whiteToMove("d4", "")));
        assertEquals(Set.of("e5-d4", "e5-f4"), moves(blackToMove("", "e5")));
    }

    @Test
    void menDoNotMoveOntoOccupiedSquares() {
        assertEquals(Set.of("d4-e5", "c5-b6", "c5-d6"), moves(whiteToMove("d4 c5", "")));
    }

    @Test
    void captureForwardIsMandatory() {
        assertEquals(Set.of("c3:e5"), moves(whiteToMove("c3 h2", "d4")));
    }

    @Test
    void menCaptureBackward() {
        assertEquals(Set.of("e5:c3"), moves(whiteToMove("e5", "d4")));
    }

    @Test
    void noCaptureWhenLandingSquareIsTaken() {
        assertEquals(Set.of("c3-b4"), moves(whiteToMove("c3", "d4 e5")));
    }

    @Test
    void noCaptureOverTheEdge() {
        assertEquals(Set.of("g3-f4"), moves(whiteToMove("g3", "h4")));
    }

    @Test
    void ownPiecesAreNotCaptured() {
        assertEquals(Set.of("c3-b4", "d4-c5", "d4-e5"), moves(whiteToMove("c3 d4", "")));
    }

    @Test
    void captureSequenceMustBeCompleted() {
        assertEquals(Set.of("c1:e3:g5"), moves(whiteToMove("c1", "d2 f4")));
    }

    @Test
    void playerMayChooseAShorterCapture() {
        assertEquals(Set.of("e3:c5", "e3:g5:e7"), moves(whiteToMove("e3", "d4 f4 f6")));
    }

    @Test
    void capturedPieceCannotBeJumpedTwice() {
        assertEquals(Set.of("c3:a5:c7:e5:c3", "c3:e5:c7:a5:c3"), moves(whiteToMove("c3", "b4 b6 d6 d4")));
    }

    @Test
    void manPromotedDuringCaptureContinuesAsKing() {
        assertEquals(Set.of("b6:d8:g5", "b6:d8:h4"), moves(whiteToMove("b6", "c7 f6")));
    }
}
