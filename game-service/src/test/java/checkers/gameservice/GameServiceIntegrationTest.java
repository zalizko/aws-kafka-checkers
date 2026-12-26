package checkers.gameservice;

import checkers.messages.Command;
import checkers.messages.Command.CreateGame;
import checkers.messages.Command.JoinGame;
import checkers.messages.Command.MakeMove;
import checkers.messages.Command.Resign;
import checkers.messages.Event;
import checkers.messages.Event.CommandRejected;
import checkers.messages.Event.GameFinished;
import checkers.messages.Event.MoveMade;
import checkers.messages.GameIds;
import checkers.messages.GameState;
import checkers.messages.GameStatus;
import checkers.messages.Json;
import checkers.messages.RejectionReason;
import checkers.messages.Side;
import checkers.messages.Topics;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@Testcontainers
class GameServiceIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

    @TempDir
    static Path stateDir;

    private static KafkaProducer<String, byte[]> producer;
    private static TopicReader events;
    private static TopicReader states;
    private static TopicReader deadLetters;

    @BeforeAll
    static void createTopicsAndClients() throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(Topics.COMMANDS, 3, (short) 1),
                    new NewTopic(Topics.EVENTS, 3, (short) 1),
                    new NewTopic(Topics.STATE, 3, (short) 1).configs(Map.of("cleanup.policy", "compact")),
                    new NewTopic(Topics.COMMANDS_DLQ, 3, (short) 1))).all().get();
        }
        producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class));
        events = new TopicReader(Topics.EVENTS);
        states = new TopicReader(Topics.STATE);
        deadLetters = new TopicReader(Topics.COMMANDS_DLQ);
    }

    @AfterAll
    static void closeClients() {
        producer.close();
        events.close();
        states.close();
        deadLetters.close();
    }

    @Test
    void playsAGameToTheEndAcrossARestart() throws Exception {
        String gameId = GameIds.random();
        GameState state;
        try (ConfigurableApplicationContext ignored = startService()) {
            send(new CreateGame(newId(), gameId, "white", "Alice"));
            send(new JoinGame(newId(), gameId, "black", "Bob"));
            state = awaitState(gameId, s -> s.status() == GameStatus.IN_PROGRESS);

            String outOfTurn = newId();
            send(new MakeMove(outOfTurn, gameId, "black", "f6-e5"));
            CommandRejected rejected = (CommandRejected) awaitEvent(gameId, e -> e.commandId().equals(outOfTurn));
            assertEquals(RejectionReason.NOT_YOUR_TURN, rejected.reason());

            state = playMoves(gameId, state, 10);
            assertEquals(10, state.moveNumber());
        }

        try (ConfigurableApplicationContext ignored = startService()) {
            state = playMoves(gameId, state, 30);
            if (state.status() == GameStatus.IN_PROGRESS) {
                send(new Resign(newId(), gameId, state.turn() == Side.WHITE ? "white" : "black"));
                state = awaitState(gameId, s -> s.status() == GameStatus.FINISHED);
            }
        }

        assertNotNull(state.winner());
        int movesPlayed = state.moveNumber();
        events.readToEnd();
        List<Event> gameEvents = events.records().stream()
                .filter(r -> r.key().equals(gameId))
                .map(r -> Json.readEvent(r.value()))
                .toList();
        assertEquals(movesPlayed, gameEvents.stream().filter(MoveMade.class::isInstance).count());
        assertEquals(1, gameEvents.stream().filter(GameFinished.class::isInstance).count());

        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            assertTrue(admin.listTopics().names().get().contains("game-service-board-store-changelog"));
        }
    }

    @Test
    void unreadableCommandsGoToTheDeadLetterTopic() {
        try (ConfigurableApplicationContext ignored = startService()) {
            send("BROKEN", "not json".getBytes(StandardCharsets.UTF_8));
            send("WRONGKEY", Json.write(new CreateGame(newId(), "OTHER1", "p", "Alice")));
            ConsumerRecord<String, byte[]> broken = awaitRecord(deadLetters, r -> "BROKEN".equals(r.key()));
            ConsumerRecord<String, byte[]> wrongKey = awaitRecord(deadLetters, r -> "WRONGKEY".equals(r.key()));
            assertEquals("not json", new String(broken.value(), StandardCharsets.UTF_8));
            assertTrue(header(wrongKey, "__streams.errors.message").contains("does not match"),
                    header(wrongKey, "__streams.errors.message"));
            assertEquals(Topics.COMMANDS, header(broken, "__streams.errors.topic"));
            assertNotNull(header(broken, "__streams.errors.offset"));
        }
    }

    private static GameState playMoves(String gameId, GameState state, int moves) {
        for (int i = 0; i < moves && state.status() == GameStatus.IN_PROGRESS; i++) {
            int next = state.moveNumber() + 1;
            String player = state.turn() == Side.WHITE ? "white" : "black";
            send(new MakeMove(newId(), gameId, player, state.legalMoves().getFirst()));
            state = awaitState(gameId, s -> s.moveNumber() == next);
        }
        return state;
    }

    private static ConfigurableApplicationContext startService() {
        return new SpringApplicationBuilder(GameServiceApplication.class)
                .run("--checkers.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                        "--checkers.kafka.state-dir=" + stateDir);
    }

    private static void send(Command command) {
        send(command.gameId(), Json.write(command));
    }

    private static void send(String key, byte[] value) {
        try {
            producer.send(new ProducerRecord<>(Topics.COMMANDS, key, value)).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("Could not send a command", e);
        }
    }

    private static GameState awaitState(String gameId, Predicate<GameState> condition) {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            states.poll();
            Optional<GameState> latest = states.records().reversed().stream()
                    .filter(r -> r.key().equals(gameId))
                    .findFirst()
                    .map(r -> Json.readState(r.value()));
            if (latest.isPresent() && condition.test(latest.get())) {
                return latest.get();
            }
        }
        return fail("No matching state of game " + gameId + " within " + TIMEOUT);
    }

    private static Event awaitEvent(String gameId, Predicate<Event> condition) {
        return Json.readEvent(awaitRecord(events,
                r -> r.key().equals(gameId) && condition.test(Json.readEvent(r.value()))).value());
    }

    private static ConsumerRecord<String, byte[]> awaitRecord(TopicReader reader,
                                                              Predicate<ConsumerRecord<String, byte[]>> condition) {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            reader.poll();
            Optional<ConsumerRecord<String, byte[]>> match = reader.records().stream().filter(condition).findFirst();
            if (match.isPresent()) {
                return match.get();
            }
        }
        return fail("No matching record in " + reader.topic + " within " + TIMEOUT);
    }

    private static String header(ConsumerRecord<String, byte[]> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private static String newId() {
        return UUID.randomUUID().toString();
    }

    private static final class TopicReader implements AutoCloseable {

        private final String topic;
        private final KafkaConsumer<String, byte[]> consumer;
        private final List<TopicPartition> partitions;
        private final List<ConsumerRecord<String, byte[]>> records = new ArrayList<>();

        TopicReader(String topic) {
            this.topic = topic;
            this.consumer = new KafkaConsumer<>(Map.of(
                    ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                    ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed",
                    ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                    ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class));
            partitions = consumer.partitionsFor(topic).stream()
                    .map(info -> new TopicPartition(topic, info.partition()))
                    .toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
        }

        void poll() {
            consumer.poll(Duration.ofMillis(100)).forEach(records::add);
        }

        void readToEnd() {
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            while (partitions.stream().anyMatch(tp -> consumer.position(tp) < end.get(tp))) {
                poll();
            }
        }

        List<ConsumerRecord<String, byte[]>> records() {
            return records;
        }

        @Override
        public void close() {
            consumer.close();
        }
    }
}
