package checkers.messages;

import checkers.messages.Command.CreateGame;
import checkers.messages.Command.JoinGame;
import checkers.messages.Command.MakeMove;
import checkers.messages.Command.Resign;
import checkers.messages.Event.CommandRejected;
import checkers.messages.Event.GameCreated;
import checkers.messages.Event.GameFinished;
import checkers.messages.Event.MoveMade;
import checkers.messages.Event.PlayerJoined;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JsonTest {

    @Test
    void commandsRoundTrip() {
        List<Command> commands = List.of(
                new CreateGame("c1", "K7F2QX", "p1", "Alice"),
                new JoinGame("c2", "K7F2QX", "p2", "Bob"),
                new MakeMove("c3", "K7F2QX", "p1", "c3:e5:g3"),
                new Resign("c4", "K7F2QX", "p2"));
        for (Command command : commands) {
            assertEquals(command, Json.readCommand(Json.write(command)));
        }
    }

    @Test
    void eventsRoundTrip() {
        List<Event> events = List.of(
                new GameCreated("K7F2QX", "c1", "p1", "Alice"),
                new PlayerJoined("K7F2QX", "c2", "p2", "Bob"),
                new MoveMade("K7F2QX", "c3", "p1", "c3-d4", 1),
                new GameFinished("K7F2QX", "c4", Side.WHITE, FinishReason.RESIGNATION),
                new CommandRejected("K7F2QX", "c5", "p2", RejectionReason.NOT_YOUR_TURN, "Not your turn"));
        for (Event event : events) {
            assertEquals(event, Json.readEvent(Json.write(event)));
        }
    }

    @Test
    void commandJsonHasATypeField() {
        String json = text(Json.write(new MakeMove("c3", "K7F2QX", "p1", "c3-d4")));
        assertEquals("{\"type\":\"MakeMove\",\"commandId\":\"c3\",\"gameId\":\"K7F2QX\",\"playerId\":\"p1\",\"move\":\"c3-d4\"}", json);
    }

    @Test
    void stateRoundTripsAndSkipsNulls() {
        GameState state = new GameState("K7F2QX", GameStatus.WAITING_FOR_OPPONENT, new GameState.Player("p1", "Alice"),
                null, Map.of("c3", "WHITE_MAN", "a1", "WHITE_KING"), Side.WHITE, List.of(), 0, null, null, null,
                null, null, null);
        String json = text(Json.write(state));
        assertEquals("{\"gameId\":\"K7F2QX\",\"status\":\"WAITING_FOR_OPPONENT\",\"white\":{\"playerId\":\"p1\",\"name\":\"Alice\"},"
                + "\"board\":{\"a1\":\"WHITE_KING\",\"c3\":\"WHITE_MAN\"},\"turn\":\"WHITE\",\"legalMoves\":[],\"moveNumber\":0}", json);
        assertEquals(state, Json.readState(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void unknownFieldsAreIgnored() {
        String json = "{\"type\":\"Resign\",\"commandId\":\"c4\",\"gameId\":\"K7F2QX\",\"playerId\":\"p2\",\"newField\":42}";
        assertEquals(new Resign("c4", "K7F2QX", "p2"), Json.readCommand(json.getBytes(StandardCharsets.UTF_8)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not json",
            "{}",
            "{\"type\":\"Castle\",\"commandId\":\"c1\",\"gameId\":\"g\",\"playerId\":\"p\"}",
            "{\"type\":\"Resign\",\"commandId\":\"c1\",\"gameId\":\"g\"}",
            "{\"type\":\"CreateGame\",\"commandId\":\"c1\",\"gameId\":\"g\",\"playerId\":\"p\",\"playerName\":\" \"}",
    })
    void invalidCommandsAreRejected(String json) {
        assertThrows(InvalidMessageException.class, () -> Json.readCommand(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void nullValueIsRejected() {
        assertThrows(InvalidMessageException.class, () -> Json.readCommand(null));
    }

    private static String text(byte[] json) {
        return new String(json, StandardCharsets.UTF_8);
    }
}
