package checkers.gameservice;

import checkers.gameservice.GameLogic.Outcome;
import checkers.messages.Command;
import checkers.messages.Command.CreateGame;
import checkers.messages.Command.JoinGame;
import checkers.messages.Command.MakeMove;
import checkers.messages.Event;
import checkers.messages.GameIds;
import checkers.messages.GameState;
import checkers.messages.GameStatus;
import checkers.messages.Json;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class ExactlyOnceExperimentTest {

    private static final int GAMES = 24;
    private static final int MOVES_PER_GAME = 40;
    private static final Duration TIMEOUT = Duration.ofSeconds(90);

    private static final GameLogic PLAN_LOGIC = new GameLogic(Duration.ofMinutes(2));

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

    @TempDir
    Path dir;

    @Test
    void aKilledServiceAppliesEveryCommandExactlyOnce() throws Exception {
        String guarantee = System.getProperty("experiment.guarantee", "exactly_once_v2");
        createTopics();
        Map<String, Planned> games = planGames();
        int expectedEvents = games.values().stream().mapToInt(g -> g.events().size()).sum();

        try (Reader events = new Reader(Topics.EVENTS); Reader states = new Reader(Topics.STATE)) {
            Process first = start("first", guarantee);
            sendInterleaved(games);
            events.awaitAtLeast(expectedEvents / 4);
            first.destroyForcibly().waitFor();
            int seenBeforeKill = events.records.size();

            Process second = start("second", guarantee);
            try {
                events.awaitAtLeast(expectedEvents);
                Thread.sleep(3000);
                events.readToEnd();
                states.readToEnd();
            } finally {
                second.destroy();
                second.waitFor();
            }

            Map<String, List<Event>> actualEvents = byGame(events.records, Json::readEvent);
            Map<String, List<GameState>> actualStates = byGame(states.records, Json::readState);
            int wrongGames = 0;
            for (var game : games.entrySet()) {
                List<Event> actual = actualEvents.getOrDefault(game.getKey(), List.of());
                List<GameState> stateHistory = actualStates.getOrDefault(game.getKey(), List.of());
                boolean ok = actual.equals(game.getValue().events())
                        && !stateHistory.isEmpty() && sameGame(stateHistory.getLast(), game.getValue().finalState());
                if (!ok) {
                    wrongGames++;
                    long rejected = actual.stream().filter(Event.CommandRejected.class::isInstance).count();
                    long repeatedMoves = actual.stream().filter(Event.MoveMade.class::isInstance).count()
                            - actual.stream().filter(Event.MoveMade.class::isInstance)
                            .map(e -> ((Event.MoveMade) e).moveNumber()).distinct().count();
                    System.out.printf("Game %s: expected %d events, got %d (%d rejections, %d repeated moves); "
                                    + "last state %s%n", game.getKey(), game.getValue().events().size(), actual.size(),
                            rejected, repeatedMoves, stateHistory.isEmpty() ? "missing"
                                    : sameGame(stateHistory.getLast(), game.getValue().finalState()) ? "matches" : "differs");
                }
            }
            System.out.printf("Experiment (%s): %d commands, %d events expected, %d committed before the kill, "
                            + "%d after the restart, %d of %d games differ%n", guarantee,
                    games.values().stream().mapToInt(g -> g.commands().size()).sum(), expectedEvents, seenBeforeKill,
                    events.records.size(), wrongGames, GAMES);

            if (guarantee.equals("exactly_once_v2")) {
                assertTrue(seenBeforeKill < expectedEvents, "The service was killed after it had finished");
                assertEquals(expectedEvents, events.records.size());
                assertEquals(0, wrongGames);
            }
        }
    }

    private static boolean sameGame(GameState actual, GameState planned) {
        return withoutClock(actual).equals(withoutClock(planned));
    }

    private static GameState withoutClock(GameState s) {
        return new GameState(s.gameId(), s.status(), s.white(), s.black(), s.board(), s.turn(), s.legalMoves(),
                s.moveNumber(), s.lastMove(), s.winner(), s.finishReason(), null, s.drawOfferedBy(), s.drawCounters());
    }

    private record Planned(List<Command> commands, List<Event> events, GameState finalState) {
    }

    private static Map<String, Planned> planGames() {
        Map<String, Planned> games = new LinkedHashMap<>();
        for (int i = 0; i < GAMES; i++) {
            String gameId = GameIds.random();
            List<Command> commands = new ArrayList<>();
            List<Event> events = new ArrayList<>();
            Game game = null;
            commands.add(new CreateGame(id(), gameId, "white-" + i, "White " + i));
            commands.add(new JoinGame(id(), gameId, "black-" + i, "Black " + i));
            for (int c = 0; ; c++) {
                if (c >= commands.size()) {
                    GameState state = game.toState();
                    if (state.status() != GameStatus.IN_PROGRESS || state.moveNumber() >= MOVES_PER_GAME) {
                        break;
                    }
                    String player = (state.turn() == Side.WHITE ? "white-" : "black-") + i;
                    commands.add(new MakeMove(id(), gameId, player, state.legalMoves().getFirst()));
                }
                Outcome outcome = PLAN_LOGIC.handle(game, commands.get(c), System.currentTimeMillis());
                events.addAll(outcome.events());
                game = outcome.updated() == null ? game : outcome.updated();
            }
            games.put(gameId, new Planned(commands, events, game.toState()));
        }
        return games;
    }

    private static void sendInterleaved(Map<String, Planned> games) throws Exception {
        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class))) {
            int longest = games.values().stream().mapToInt(g -> g.commands().size()).max().orElse(0);
            for (int c = 0; c < longest; c++) {
                for (Planned game : games.values()) {
                    if (c < game.commands().size()) {
                        Command command = game.commands().get(c);
                        producer.send(new ProducerRecord<>(Topics.COMMANDS, command.gameId(), Json.write(command)));
                    }
                }
            }
            producer.flush();
        }
    }

    private Process start(String name, String guarantee) throws Exception {
        String java = ProcessHandle.current().info().command().orElse("java");
        Path log = dir.resolve(name + ".log");
        Process process = new ProcessBuilder(java, "-jar", System.getProperty("game-service.jar"),
                "--checkers.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                "--checkers.kafka.state-dir=" + Files.createDirectories(dir.resolve(name)),
                "--checkers.kafka.processing-guarantee=" + guarantee,
                "--checkers.kafka.properties.session.timeout.ms=6000",
                "--logging.level.checkers=warn")
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        return process;
    }

    private static void createTopics() throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(Topics.COMMANDS, 3, (short) 1),
                    new NewTopic(Topics.EVENTS, 3, (short) 1),
                    new NewTopic(Topics.STATE, 3, (short) 1).configs(Map.of("cleanup.policy", "compact")),
                    new NewTopic(Topics.COMMANDS_DLQ, 3, (short) 1))).all().get();
        }
    }

    private static <T> Map<String, List<T>> byGame(List<ConsumerRecord<String, byte[]>> records,
                                                   java.util.function.Function<byte[], T> read) {
        Map<String, List<T>> result = new HashMap<>();
        for (ConsumerRecord<String, byte[]> record : records) {
            result.computeIfAbsent(record.key(), key -> new ArrayList<>()).add(read.apply(record.value()));
        }
        return result;
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }

    private static final class Reader implements AutoCloseable {

        private final KafkaConsumer<String, byte[]> consumer;
        private final List<TopicPartition> partitions;
        private final List<ConsumerRecord<String, byte[]>> records = new ArrayList<>();

        Reader(String topic) {
            consumer = new KafkaConsumer<>(Map.of(
                    ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                    ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed",
                    ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                    ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class));
            partitions = consumer.partitionsFor(topic).stream()
                    .map(p -> new TopicPartition(topic, p.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
        }

        void awaitAtLeast(int count) {
            long deadline = System.nanoTime() + TIMEOUT.toNanos();
            while (records.size() < count) {
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("Only " + records.size() + " of " + count + " records within " + TIMEOUT);
                }
                poll();
            }
        }

        void readToEnd() {
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            while (partitions.stream().anyMatch(tp -> consumer.position(tp) < end.get(tp))) {
                poll();
            }
        }

        private void poll() {
            consumer.poll(Duration.ofMillis(100)).forEach(records::add);
        }

        @Override
        public void close() {
            consumer.close();
        }
    }
}
