package checkers.rules;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static checkers.rules.Positions.sq;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoveTest {

    @Test
    void parsesSimpleMove() {
        Move move = Move.parse("c3-d4");
        assertEquals(List.of(sq("c3"), sq("d4")), move.path());
        assertFalse(move.capture());
        assertEquals("c3-d4", move.toString());
    }

    @Test
    void parsesCaptureSequence() {
        Move move = Move.parse("c3:e5:g3");
        assertTrue(move.capture());
        assertEquals(sq("c3"), move.from());
        assertEquals(sq("g3"), move.to());
        assertEquals("c3:e5:g3", move.toString());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"c3", "c3-d4-e5", "c3-d4:e5", "x1-a2", "c3:", "c3--d4"})
    void rejectsInvalidText(String text) {
        assertThrows(IllegalArgumentException.class, () -> Move.parse(text));
    }
}
