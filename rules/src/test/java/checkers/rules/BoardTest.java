package checkers.rules;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static checkers.rules.Positions.sq;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BoardTest {

    @Test
    void initialBoardHasTwelvePiecesPerSide() {
        Board board = Board.initial();
        assertEquals(12, board.pieces().values().stream().filter(p -> p == Piece.WHITE_MAN).count());
        assertEquals(12, board.pieces().values().stream().filter(p -> p == Piece.BLACK_MAN).count());
        assertEquals(Optional.of(Piece.WHITE_MAN), board.pieceAt(sq("a1")));
        assertEquals(Optional.of(Piece.BLACK_MAN), board.pieceAt(sq("h8")));
        assertEquals(Optional.empty(), board.pieceAt(sq("d4")));
        assertEquals("""
                8 . b . b . b . b
                7 b . b . b . b .
                6 . b . b . b . b
                5 . . . . . . . .
                4 . . . . . . . .
                3 w . w . w . w .
                2 . w . w . w . w
                1 w . w . w . w .
                  a b c d e f g h""", board.toString());
    }

    @Test
    void piecesStandOnDarkSquaresOnly() {
        assertThrows(IllegalArgumentException.class, () -> Board.empty().with(sq("a2"), Piece.WHITE_MAN));
    }

    @Test
    void isImmutableAndComparedByContent() {
        Board empty = Board.empty();
        Board one = empty.with(sq("c3"), Piece.WHITE_KING);
        assertEquals(Optional.empty(), empty.pieceAt(sq("c3")));
        assertEquals(one, Board.empty().with(sq("c3"), Piece.WHITE_KING));
        assertEquals(one.hashCode(), Board.empty().with(sq("c3"), Piece.WHITE_KING).hashCode());
        assertEquals(empty, one.without(sq("c3")));
    }
}
