package checkers.rules;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static checkers.rules.Positions.moves;
import static checkers.rules.Positions.whiteToMove;
import static org.junit.jupiter.api.Assertions.assertEquals;

class KingMovesTest {

    @Test
    void kingMovesAnyDistance() {
        assertEquals(Set.of(
                        "d4-c3", "d4-b2", "d4-a1",
                        "d4-e5", "d4-f6", "d4-g7", "d4-h8",
                        "d4-c5", "d4-b6", "d4-a7",
                        "d4-e3", "d4-f2", "d4-g1"),
                moves(whiteToMove("Kd4", "")));
    }

    @Test
    void kingStopsBeforeAPiece() {
        assertEquals(Set.of("a1-b2", "a1-c3", "d4-c5", "d4-e5"), moves(whiteToMove("Ka1 d4", "")));
    }

    @Test
    void kingCapturesFromADistanceAndChoosesWhereToLand() {
        assertEquals(Set.of("a1:e5", "a1:f6", "a1:g7", "a1:h8"), moves(whiteToMove("Ka1", "d4")));
    }

    @Test
    void landingSquaresEndAtTheNextPiece() {
        assertEquals(Set.of("a1:d4", "a1:e5", "a1:f6"), moves(whiteToMove("Ka1 g7", "c3")));
    }

    @Test
    void kingCannotJumpTwoPiecesInARow() {
        assertEquals(Set.of("a1-b2"), moves(whiteToMove("Ka1", "c3 d4")));
    }

    @Test
    void kingMustLandWhereTheCaptureCanContinue() {
        assertEquals(Set.of("a1:e5:g3", "a1:e5:h2"), moves(whiteToMove("Ka1", "c3 f4")));
    }

    @Test
    void turkishStrikeCapturedPiecesBlockTheKing() {
        assertEquals(Set.of("a1:e5:c7:a5"), moves(whiteToMove("Ka1", "c3 d6 b6 b4 c5")));
    }
}
