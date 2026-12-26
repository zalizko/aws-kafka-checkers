package checkers.gameservice;

import checkers.gameservice.GameLogic.Outcome;
import checkers.messages.Command.AcceptDraw;
import checkers.messages.Command.CreateGame;
import checkers.messages.Command.DeclineDraw;
import checkers.messages.Command.JoinGame;
import checkers.messages.Command.MakeMove;
import checkers.messages.Command.OfferDraw;
import checkers.messages.Command.Resign;
import checkers.messages.Event;
import checkers.messages.Event.CommandRejected;
import checkers.messages.Event.DrawDeclined;
import checkers.messages.Event.DrawOffered;
import checkers.messages.Event.GameCreated;
import checkers.messages.Event.GameFinished;
import checkers.messages.Event.MoveMade;
import checkers.messages.Event.PlayerJoined;
import checkers.messages.FinishReason;
import checkers.messages.GameState.Player;
import checkers.messages.GameStatus;
import checkers.messages.RejectionReason;
import checkers.messages.Side;
import checkers.rules.Board;
import checkers.rules.Color;
import checkers.rules.DrawCounters;
import checkers.rules.Piece;
import checkers.rules.Position;
import checkers.rules.Square;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class GameLogicTest {

    private static final String GAME = "K7F2QX";
    private static final Player ALICE = new Player("alice", "Alice");
    private static final Player BOB = new Player("bob", "Bob");
    private static final Duration MOVE_TIME = Duration.ofMinutes(2);
    private static final GameLogic LOGIC = new GameLogic(MOVE_TIME);
    private static final long NOW = 1_798_000_000_000L;

    private int commandCounter;

    @Test
    void createsAGameThatWaitsForAnOpponent() {
        Outcome outcome = LOGIC.handle(null, new CreateGame("c1", GAME, "alice", "Alice"), NOW);
        assertEquals(Game.created(GAME, ALICE), outcome.updated());
        assertEquals(GameStatus.WAITING_FOR_OPPONENT, outcome.updated().status());
        assertEquals(List.of(new GameCreated(GAME, "c1", "alice", "Alice")), outcome.events());
    }

    @Test
    void refusesToCreateAnExistingGame() {
        assertRejected(RejectionReason.GAME_ALREADY_EXISTS,
                LOGIC.handle(waiting(), new CreateGame("c1", GAME, "bob", "Bob"), NOW));
    }

    @Test
    void secondPlayerJoinsAsBlack() {
        Outcome outcome = LOGIC.handle(waiting(), new JoinGame("c2", GAME, "bob", "Bob"), NOW);
        assertEquals(GameStatus.IN_PROGRESS, outcome.updated().status());
        assertEquals(BOB, outcome.updated().black());
        assertEquals(Color.BLACK, outcome.updated().colorOf("bob"));
        assertEquals(List.of(new PlayerJoined(GAME, "c2", "bob", "Bob")), outcome.events());
    }

    @Test
    void refusesInvalidJoins() {
        assertRejected(RejectionReason.GAME_NOT_FOUND, LOGIC.handle(null, new JoinGame("c", GAME, "bob", "Bob"), NOW));
        assertRejected(RejectionReason.ALREADY_IN_GAME, LOGIC.handle(waiting(), new JoinGame("c", GAME, "alice", "A"), NOW));
        assertRejected(RejectionReason.GAME_FULL, LOGIC.handle(started(), new JoinGame("c", GAME, "carol", "Carol"), NOW));
    }

    @Test
    void acceptedMovePassesTheTurn() {
        Outcome outcome = LOGIC.handle(started(), move("alice", "c3-d4"), NOW);
        Game game = outcome.updated();
        assertEquals(1, game.moveNumber());
        assertEquals("c3-d4", game.lastMove());
        assertEquals(Color.BLACK, game.position().turn());
        assertEquals(List.of(new MoveMade(GAME, "c1", "alice", "c3-d4", 1)), outcome.events());
    }

    @Test
    void refusesMovesWithAReason() {
        assertRejected(RejectionReason.GAME_NOT_FOUND, LOGIC.handle(null, move("alice", "c3-d4"), NOW));
        assertRejected(RejectionReason.GAME_NOT_STARTED, LOGIC.handle(waiting(), move("alice", "c3-d4"), NOW));
        assertRejected(RejectionReason.NOT_A_PLAYER, LOGIC.handle(started(), move("carol", "c3-d4"), NOW));
        assertRejected(RejectionReason.NOT_YOUR_TURN, LOGIC.handle(started(), move("bob", "f6-e5"), NOW));
        assertRejected(RejectionReason.INVALID_MOVE, LOGIC.handle(started(), move("alice", "c3 to d4"), NOW));
        assertRejected(RejectionReason.ILLEGAL_MOVE, LOGIC.handle(started(), move("alice", "c3-e5"), NOW));
        assertRejected(RejectionReason.NOT_YOUR_PIECE, LOGIC.handle(started(), move("alice", "f6-e5"), NOW));
        assertRejected(RejectionReason.CAPTURE_REQUIRED, LOGIC.handle(in(position("c3 h2", "d4")), move("alice", "h2-g3"), NOW));
    }

    @Test
    void eventUsesTheNotationOfTheRules() {
        Outcome outcome = LOGIC.handle(in(position("c3 h2", "d4 h8")), move("alice", "c3-e5"), NOW);
        assertEquals("c3:e5", ((MoveMade) outcome.events().getFirst()).move());
    }

    @Test
    void capturingTheLastPieceFinishesTheGame() {
        Outcome outcome = LOGIC.handle(in(position("c3", "d4")), move("alice", "c3:e5"), NOW);
        assertEquals(GameStatus.FINISHED, outcome.updated().status());
        assertEquals(Color.WHITE, outcome.updated().winner());
        assertEquals(List.of(
                new MoveMade(GAME, "c1", "alice", "c3:e5", 1),
                new GameFinished(GAME, "c1", Side.WHITE, FinishReason.NO_MOVES)), outcome.events());
        assertRejected(RejectionReason.GAME_FINISHED, LOGIC.handle(outcome.updated(), move("bob", "a1-b2"), NOW));
    }

    @Test
    void resignationGivesTheWinToTheOpponent() {
        Outcome outcome = LOGIC.handle(started(), new Resign("c9", GAME, "alice"), NOW);
        assertEquals(GameStatus.FINISHED, outcome.updated().status());
        assertEquals(Color.BLACK, outcome.updated().winner());
        assertEquals(FinishReason.RESIGNATION, outcome.updated().finishReason());
        assertEquals(List.of(new GameFinished(GAME, "c9", Side.BLACK, FinishReason.RESIGNATION)), outcome.events());
        assertRejected(RejectionReason.GAME_FINISHED, LOGIC.handle(outcome.updated(), new Resign("c10", GAME, "bob"), NOW));
        assertRejected(RejectionReason.GAME_NOT_STARTED, LOGIC.handle(waiting(), new Resign("c11", GAME, "alice"), NOW));
    }

    @Test
    void theSideToMoveHasTheMoveTimeFromTheJoinAndFromEachMove() {
        Game started = LOGIC.handle(waiting(), new JoinGame("c2", GAME, "bob", "Bob"), NOW).updated();
        assertEquals(NOW + MOVE_TIME.toMillis(), started.turnDeadline());
        Game moved = LOGIC.handle(started, move("alice", "c3-d4"), NOW + 5_000).updated();
        assertEquals(NOW + 5_000 + MOVE_TIME.toMillis(), moved.turnDeadline());
        assertNull(moved.finished(Color.WHITE, FinishReason.RESIGNATION).turnDeadline());
    }

    @Test
    void theSideToMoveLosesOnTime() {
        Game game = started();
        assertNull(LOGIC.timeout(game, game.turnDeadline() - 1));
        Outcome outcome = LOGIC.timeout(game, game.turnDeadline());
        assertEquals(GameStatus.FINISHED, outcome.updated().status());
        assertEquals(Color.BLACK, outcome.updated().winner());
        assertEquals(List.of(new GameFinished(GAME, "timeout-0", Side.BLACK, FinishReason.TIMEOUT)), outcome.events());
        assertNull(LOGIC.timeout(outcome.updated(), game.turnDeadline() + 1), "a finished game has no clock");
    }

    @Test
    void aMoveAfterTheDeadlineFindsTheGameLostOnTime() {
        Game game = started();
        Outcome outcome = LOGIC.handle(game, move("alice", "c3-d4"), game.turnDeadline() + 1);
        assertEquals(FinishReason.TIMEOUT, outcome.updated().finishReason());
        assertEquals(FinishReason.TIMEOUT, ((GameFinished) outcome.events().get(0)).reason());
        assertEquals(RejectionReason.GAME_FINISHED, ((CommandRejected) outcome.events().get(1)).reason());
    }

    @Test
    void anAcceptedDrawOfferEndsTheGameWithoutAWinner() {
        Outcome offered = LOGIC.handle(started(), new OfferDraw("c1", GAME, "alice"), NOW);
        assertEquals(Color.WHITE, offered.updated().drawOfferedBy());
        assertEquals(List.of(new DrawOffered(GAME, "c1", "alice")), offered.events());
        assertRejected(RejectionReason.DRAW_ALREADY_OFFERED,
                LOGIC.handle(offered.updated(), new OfferDraw("c2", GAME, "alice"), NOW));
        assertRejected(RejectionReason.NO_DRAW_OFFER,
                LOGIC.handle(offered.updated(), new AcceptDraw("c3", GAME, "alice"), NOW));

        Outcome accepted = LOGIC.handle(offered.updated(), new AcceptDraw("c4", GAME, "bob"), NOW);
        assertEquals(GameStatus.FINISHED, accepted.updated().status());
        assertNull(accepted.updated().winner());
        assertEquals(List.of(new GameFinished(GAME, "c4", null, FinishReason.AGREEMENT)), accepted.events());
    }

    @Test
    void offersCrossingEachOtherAreADraw() {
        Game offered = LOGIC.handle(started(), new OfferDraw("c1", GAME, "alice"), NOW).updated();
        Outcome outcome = LOGIC.handle(offered, new OfferDraw("c2", GAME, "bob"), NOW);
        assertEquals(FinishReason.AGREEMENT, outcome.updated().finishReason());
    }

    @Test
    void aDrawOfferIsDeclinedExplicitlyOrByTheOpponentsMove() {
        Game whiteToMove = play(started(), NOW, "c3-d4", "f6-g5");
        Game offeredByBlack = LOGIC.handle(whiteToMove, new OfferDraw("c1", GAME, "bob"), NOW).updated();
        Outcome declined = LOGIC.handle(offeredByBlack, new DeclineDraw("c2", GAME, "alice"), NOW);
        assertNull(declined.updated().drawOfferedBy());
        assertEquals(List.of(new DrawDeclined(GAME, "c2", "alice")), declined.events());
        assertRejected(RejectionReason.NO_DRAW_OFFER,
                LOGIC.handle(declined.updated(), new DeclineDraw("c3", GAME, "alice"), NOW));

        assertNull(play(offeredByBlack, NOW, "b2-c3").drawOfferedBy(), "white moved instead of answering");
        Game offeredByWhite = LOGIC.handle(started(), new OfferDraw("c4", GAME, "alice"), NOW).updated();
        assertEquals(Color.WHITE, play(offeredByWhite, NOW, "c3-d4").drawOfferedBy(), "the offer stays for black");
    }

    @Test
    void theThirdRepetitionOfAPositionIsADraw() {
        Game game = play(in(position("Ka1 c1", "Kh2 f8")), NOW, "a1-b2", "h2-g3", "b2-a1", "g3-h2", "a1-b2", "h2-g3",
                "b2-a1");
        Outcome outcome = LOGIC.handle(game, move("bob", "g3-h2"), NOW);
        assertNull(outcome.updated().winner());
        assertEquals(FinishReason.REPETITION, outcome.updated().finishReason());
        assertEquals(new GameFinished(GAME, outcome.events().getFirst().commandId(), null, FinishReason.REPETITION),
                outcome.events().getLast());
    }

    private MakeMove move(String player, String move) {
        return new MakeMove("c" + ++commandCounter, GAME, player, move);
    }

    private static Game waiting() {
        return Game.created(GAME, ALICE);
    }

    private static Game started() {
        return waiting().joined(BOB, NOW + MOVE_TIME.toMillis());
    }

    private static Game in(Position position) {
        return new Game(GAME, ALICE, BOB, GameStatus.IN_PROGRESS, position, 0, null, null, null,
                NOW + MOVE_TIME.toMillis(), null, DrawCounters.start(position));
    }

    private static Position position(String white, String black) {
        Board board = Board.empty();
        for (String square : white.split(" ")) {
            board = square.startsWith("K") ? board.with(Square.parse(square.substring(1)), Piece.WHITE_KING)
                    : board.with(Square.parse(square), Piece.WHITE_MAN);
        }
        for (String square : black.split(" ")) {
            board = square.startsWith("K") ? board.with(Square.parse(square.substring(1)), Piece.BLACK_KING)
                    : board.with(Square.parse(square), Piece.BLACK_MAN);
        }
        return new Position(board, Color.WHITE);
    }

    private static Game play(Game game, long now, String... moves) {
        for (String move : moves) {
            String player = game.position().turn() == Color.WHITE ? "alice" : "bob";
            Outcome outcome = LOGIC.handle(game, new MakeMove("m", GAME, player, move), now);
            assertNotNull(outcome.updated(), outcome.events().toString());
            game = outcome.updated();
        }
        return game;
    }

    private static void assertRejected(RejectionReason reason, Outcome outcome) {
        assertNull(outcome.updated());
        assertEquals(1, outcome.events().size());
        Event event = outcome.events().getFirst();
        assertEquals(reason, ((CommandRejected) event).reason(), event.toString());
    }
}
