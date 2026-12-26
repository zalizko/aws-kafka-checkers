package checkers.rules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static checkers.rules.Positions.whiteToMove;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DrawCountersTest {

    @Test
    void thirdRepetitionOfAPositionIsADraw() {
        Game game = new Game(whiteToMove("Ka1 c1", "Kh2 f8"));
        game.play("a1-b2", "h2-g3", "b2-a1", "g3-h2");
        assertNull(game.counters.draw(), "the start position occurred twice");
        game.play("a1-b2", "h2-g3", "b2-a1");
        assertNull(game.counters.draw());
        game.play("g3-h2");
        assertEquals(DrawCounters.Reason.REPETITION, game.counters.draw());
    }

    @Test
    void aManMoveForgetsEarlierPositions() {
        Game game = new Game(whiteToMove("Ka1 c1", "Kh2 f8"));
        game.play("a1-b2", "h2-g3", "b2-a1", "g3-h2", "c1-d2", "f8-e7");
        assertEquals(1, game.counters.positions().size());
        assertEquals(0, game.counters.kingMoves());
    }

    @Test
    void fifteenMovesOfKingsOnlyIsADraw() {
        Game game = new Game(whiteToMove("Ka1 c1", "Kh2 f8"));
        String[] cycle = {"a1-b2", "h2-g3", "b2-a1", "g3-h2"};
        for (int i = 0; i < 29; i++) {
            game.play(cycle[i % cycle.length]);
            game.counters = new DrawCounters(List.of(), game.counters.kingMoves(), 0);
        }
        assertNull(game.counters.draw(), "29 single moves are 14.5 moves");
        game.play(cycle[29 % cycle.length]);
        assertEquals(DrawCounters.Reason.KING_MOVES, game.counters.draw());
    }

    @Test
    void threeKingsHaveFifteenMovesToCatchALoneKing() {
        Game game = new Game(whiteToMove("Ka1 Kc1 Ka3", "Kh2"));
        String[] whiteMoves = {"a1-b2", "b2-a1"};
        String[] blackMoves = {"h2-g3", "g3-h2"};
        for (int i = 0; i < 14; i++) {
            game.play(whiteMoves[i % 2], blackMoves[i % 2]);
            game.counters = new DrawCounters(List.of(), 0, game.counters.threeKingsMoves());
        }
        assertEquals(14, game.counters.threeKingsMoves());
        assertNull(game.counters.draw());
        game.play(whiteMoves[0]);
        assertEquals(DrawCounters.Reason.THREE_KINGS, game.counters.draw());
    }

    @Test
    void keyListsTheSideToMoveAndTheDarkSquares() {
        assertEquals("W wwwwwwwwwwww........bbbbbbbbbbbb", DrawCounters.key(Position.initial()));
    }

    private static final class Game {
        Position position;
        DrawCounters counters;

        Game(Position start) {
            position = start;
            counters = DrawCounters.start(start);
        }

        void play(String... moves) {
            for (String text : moves) {
                Move move = Move.parse(text);
                Position next = position.play(move);
                counters = counters.after(position, move, next);
                position = next;
            }
        }
    }
}
