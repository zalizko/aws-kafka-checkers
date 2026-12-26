package checkers.gameservice;

import checkers.messages.FinishReason;
import checkers.messages.GameState;
import checkers.messages.GameState.Player;
import checkers.messages.GameStatus;
import checkers.messages.Json;
import checkers.messages.Side;
import checkers.rules.Board;
import checkers.rules.Color;
import checkers.rules.DrawCounters;
import checkers.rules.Move;
import checkers.rules.Piece;
import checkers.rules.Position;
import checkers.rules.Square;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GameTest {

    @Test
    void stateRoundTripsThroughJson() {
        Board board = Board.empty()
                .with(Square.parse("a1"), Piece.WHITE_KING)
                .with(Square.parse("c3"), Piece.WHITE_MAN)
                .with(Square.parse("f6"), Piece.BLACK_MAN);
        Game game = new Game("K7F2QX", new Player("alice", "Alice"), new Player("bob", "Bob"), GameStatus.IN_PROGRESS,
                new Position(board, Color.BLACK), 17, "c1-a3", null, null, 1_798_000_000_000L, Color.WHITE,
                new DrawCounters(List.of("B W.w.....", "W W.w....."), 3, 0));

        GameState state = game.toState();
        assertEquals(Side.BLACK, state.turn());
        assertEquals("WHITE_KING", state.board().get("a1"));
        assertEquals(game.position().legalMoves().stream().map(Move::toString).toList(), state.legalMoves());
        assertEquals(game, Game.fromState(Json.readState(Json.write(state))));
    }

    @Test
    void finishedGameHasNoLegalMoves() {
        Game game = Game.created("K7F2QX", new Player("alice", "Alice"))
                .joined(new Player("bob", "Bob"), 1_798_000_000_000L)
                .finished(Color.BLACK, FinishReason.RESIGNATION);
        GameState state = game.toState();
        assertEquals(List.of(), state.legalMoves());
        assertEquals(Side.BLACK, state.winner());
        assertEquals(game, Game.fromState(state));
    }

    @Test
    void gamesSavedBeforeDrawsCountFromTheirCurrentPosition() {
        Game game = Game.created("K7F2QX", new Player("alice", "Alice"));
        GameState saved = game.toState();
        GameState old = new GameState(saved.gameId(), saved.status(), saved.white(), saved.black(), saved.board(),
                saved.turn(), saved.legalMoves(), saved.moveNumber(), saved.lastMove(), saved.winner(),
                saved.finishReason(), null, null, null);
        assertEquals(DrawCounters.start(game.position()), Game.fromState(old).drawCounters());
    }
}
