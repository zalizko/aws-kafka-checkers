package checkers.gameservice;

import checkers.messages.Command;
import checkers.messages.Command.CreateGame;
import checkers.messages.Command.JoinGame;
import checkers.messages.Command.MakeMove;
import checkers.messages.Event;
import checkers.messages.Event.CommandRejected;
import checkers.messages.Event.GameCreated;
import checkers.messages.Event.GameFinished;
import checkers.messages.Event.MoveMade;
import checkers.messages.Event.PlayerJoined;
import checkers.messages.FinishReason;
import checkers.messages.GameState;
import checkers.messages.GameStatus;
import checkers.messages.Json;
import checkers.messages.MessageSerdes;
import checkers.messages.RejectionReason;
import checkers.messages.Side;
import checkers.messages.Topics;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.test.TestRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameTopologyTest {

    private static final String GAME = "GAME23";
    private static final Duration MOVE_TIME = Duration.ofSeconds(30);
    private static final Instant START = Instant.parse("2026-12-26T12:00:00Z");

    private TopologyTestDriver driver;
    private TestInputTopic<String, byte[]> commands;
    private TestOutputTopic<String, Event> events;
    private TestOutputTopic<String, GameState> states;
    private TestOutputTopic<String, byte[]> deadLetters;
    private KeyValueStore<String, GameState> boards;

    @BeforeEach
    void startDriver() {
        MessageSerdes json = MessageSerdes.json();
        driver = new TopologyTestDriver(GameTopology.build(json, new GameLogic(MOVE_TIME)),
                new KafkaSettings("unused:9092", null, "at_least_once", null, null, null, Map.of()).streams(),
                START);
        commands = driver.createInputTopic(Topics.COMMANDS, new StringSerializer(), new ByteArraySerializer());
        events = driver.createOutputTopic(Topics.EVENTS, new StringDeserializer(), json.eventDeserializer());
        states = driver.createOutputTopic(Topics.STATE, new StringDeserializer(), json.stateDeserializer());
        deadLetters = driver.createOutputTopic(Topics.COMMANDS_DLQ, new StringDeserializer(), new ByteArrayDeserializer());
        boards = driver.getKeyValueStore(GameTopology.STORE);
    }

    @AfterEach
    void closeDriver() {
        driver.close();
    }

    @Test
    void createsJoinsAndMovesKeepingTheBoardInTheStore() {
        send(new CreateGame(id(), GAME, "white", "Alice"));
        send(new JoinGame(id(), GAME, "black", "Bob"));
        send(new MakeMove(id(), GAME, "white", "c3-d4"));

        List<Event> written = events.readValuesToList();
        assertInstanceOf(GameCreated.class, written.get(0));
        assertInstanceOf(PlayerJoined.class, written.get(1));
        assertEquals("c3-d4", assertInstanceOf(MoveMade.class, written.get(2)).move());

        List<GameState> written2 = states.readValuesToList();
        assertEquals(3, written2.size());
        GameState latest = written2.getLast();
        assertEquals(GameStatus.IN_PROGRESS, latest.status());
        assertEquals(Side.BLACK, latest.turn());
        assertEquals(latest, boards.get(GAME));
    }

    @Test
    void rejectionsChangeNeitherStoreNorState() {
        send(new CreateGame(id(), GAME, "white", "Alice"));
        send(new JoinGame(id(), GAME, "black", "Bob"));
        GameState before = boards.get(GAME);
        states.readValuesToList();

        send(new MakeMove(id(), GAME, "black", "f6-e5"));
        send(new MakeMove(id(), "NOGAME", "white", "c3-d4"));

        List<CommandRejected> rejections = events.readValuesToList().stream()
                .filter(CommandRejected.class::isInstance).map(CommandRejected.class::cast).toList();
        assertEquals(List.of(RejectionReason.NOT_YOUR_TURN, RejectionReason.GAME_NOT_FOUND),
                rejections.stream().map(CommandRejected::reason).toList());
        assertTrue(states.isEmpty());
        assertEquals(before, boards.get(GAME));
        assertNull(boards.get("NOGAME"));
    }

    @Test
    void unreadableCommandsGoToTheDeadLetterTopicAndProcessingGoesOn() {
        commands.pipeInput("BROKEN", "not json".getBytes(StandardCharsets.UTF_8));
        commands.pipeInput("WRONGKEY", Json.write(new CreateGame(id(), "OTHER1", "p", "Alice")));
        send(new CreateGame(id(), GAME, "white", "Alice"));

        List<TestRecord<String, byte[]>> dead = deadLetters.readRecordsToList();
        assertEquals(List.of("BROKEN", "WRONGKEY"), dead.stream().map(TestRecord::key).toList());
        assertEquals("not json", new String(dead.getFirst().value(), StandardCharsets.UTF_8));
        Map<String, String> headers = headers(dead.get(1));
        assertEquals(Topics.COMMANDS, headers.get("__streams.errors.topic"));
        assertTrue(headers.get("__streams.errors.message").contains("does not match"), headers.toString());

        assertInstanceOf(GameCreated.class, events.readValue());
        assertNull(boards.get("OTHER1"));
    }

    @Test
    void theClockCheckFinishesAGameWhoseSideToMoveRanOutOfTime() {
        send(new CreateGame(id(), GAME, "white", "Alice"));
        send(new JoinGame(id(), GAME, "black", "Bob"));
        assertEquals(START.plus(MOVE_TIME).toEpochMilli(), boards.get(GAME).turnDeadline());
        events.readValuesToList();
        states.readValuesToList();

        driver.advanceWallClockTime(MOVE_TIME.minusSeconds(1));
        assertTrue(events.isEmpty());

        driver.advanceWallClockTime(Duration.ofSeconds(1));
        TestRecord<String, Event> finished = events.readRecord();
        assertEquals(GAME, finished.key());
        assertEquals(new GameFinished(GAME, "timeout-0", Side.BLACK, FinishReason.TIMEOUT), finished.value());
        GameState state = states.readValue();
        assertEquals(GameStatus.FINISHED, state.status());
        assertNull(state.turnDeadline());
        assertEquals(state, boards.get(GAME));

        driver.advanceWallClockTime(MOVE_TIME);
        assertTrue(events.isEmpty(), "a finished game has no clock");
    }

    private void send(Command command) {
        commands.pipeInput(command.gameId(), Json.write(command));
    }

    private static Map<String, String> headers(TestRecord<String, byte[]> record) {
        return StreamSupport.stream(record.headers().spliterator(), false)
                .collect(Collectors.toMap(Header::key, h -> new String(h.value(), StandardCharsets.UTF_8), (a, b) -> b));
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
