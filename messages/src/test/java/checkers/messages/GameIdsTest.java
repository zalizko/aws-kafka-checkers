package checkers.messages;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameIdsTest {

    @Test
    void randomIdsAreValidAndDistinct() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String id = GameIds.random();
            assertTrue(GameIds.isValid(id), id);
            ids.add(id);
        }
        assertEquals(1000, ids.size());
    }

    @Test
    void validatesFormat() {
        assertTrue(GameIds.isValid("K7F2QX"));
        assertFalse(GameIds.isValid("K7F2Q"));
        assertFalse(GameIds.isValid("k7f2qx"));
        assertFalse(GameIds.isValid("K7F2Q0"));
        assertFalse(GameIds.isValid(null));
    }
}
