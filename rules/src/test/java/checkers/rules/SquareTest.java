package checkers.rules;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SquareTest {

    @Test
    void parsesAndPrintsAlgebraicNames() {
        assertEquals(new Square(0, 0), Square.parse("a1"));
        assertEquals(new Square(7, 7), Square.parse("h8"));
        assertEquals(new Square(2, 2), Square.parse("C3"));
        for (int file = 0; file < 8; file++) {
            for (int rank = 0; rank < 8; rank++) {
                Square square = new Square(file, rank);
                assertEquals(square, Square.parse(square.toString()));
            }
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"a", "a0", "a9", "i1", "c33", "11"})
    void rejectsInvalidNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> Square.parse(name));
    }

    @Test
    void a1AndH8AreDark() {
        assertTrue(Square.parse("a1").isDark());
        assertTrue(Square.parse("h8").isDark());
        assertFalse(Square.parse("a2").isDark());
        assertFalse(Square.parse("b1").isDark());
    }
}
