package checkers.gateway;

import checkers.gameservice.GameServiceApplication;
import checkers.messages.GameStatus;
import checkers.messages.Side;
import checkers.messages.Topics;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@Testcontainers
class GatewayEndToEndTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

    @TempDir
    static Path stateDir;

    private static ConfigurableApplicationContext gameService;
    private static ConfigurableApplicationContext gateway;
    private static String baseUrl;

    @BeforeAll
    static void start() throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(Topics.COMMANDS, 3, (short) 1),
                    new NewTopic(Topics.EVENTS, 3, (short) 1),
                    new NewTopic(Topics.STATE, 3, (short) 1).configs(Map.of("cleanup.policy", "compact")),
                    new NewTopic(Topics.COMMANDS_DLQ, 3, (short) 1))).all().get();
        }
        String kafka = "--checkers.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers();
        gameService = new SpringApplicationBuilder(GameServiceApplication.class)
                .web(WebApplicationType.NONE)
                .run(kafka, "--spring.config.name=game-service-test", "--spring.application.name=game-service",
                        "--checkers.kafka.state-dir=" + stateDir);
        gateway = new SpringApplicationBuilder(GatewayApplication.class).run(kafka, "--server.port=0");
        baseUrl = "localhost:" + gateway.getEnvironment().getProperty("local.server.port");
    }

    @AfterAll
    static void stop() {
        gateway.close();
        gameService.close();
    }

    @Test
    void twoPlayersPlayAGameToTheEnd() throws Exception {
        try (Player alice = Player.connect(UUID.randomUUID().toString());
             Player bob = Player.connect(UUID.randomUUID().toString())) {
            alice.send("/games/create", Map.of("playerName", "Alice"));
            GameView created = alice.awaitGame(view -> view.status() == GameStatus.WAITING_FOR_OPPONENT);
            String gameId = created.gameId();
            assertEquals(Side.WHITE, created.you());

            bob.send("/games/" + gameId + "/join", Map.of("playerName", "Bob"));
            GameView started = bob.awaitGame(view -> view.status() == GameStatus.IN_PROGRESS);
            assertEquals(Side.BLACK, started.you());
            assertEquals("Alice", started.whiteName());
            assertEquals("Bob", started.blackName());
            alice.awaitGame(view -> view.status() == GameStatus.IN_PROGRESS);

            bob.send("/games/" + gameId + "/move", Map.of("move", "f6-e5"));
            assertEquals("NOT_YOUR_TURN", bob.awaitError().reason());
            bob.send("/games/create", Map.of("playerName", " "));
            assertEquals("INVALID_REQUEST", bob.awaitError().reason());

            GameView view = playMoves(alice, bob, gameId, started, 10);

            bob.close();
            try (Player bobAgain = Player.connect(bob.id)) {
                List<GameView> games = bobAgain.snapshot();
                assertEquals(gameId, games.getFirst().gameId());
                assertEquals(Side.BLACK, games.getFirst().you());
                assertEquals(view.moveNumber(), games.getFirst().moveNumber());

                view = playMoves(alice, bobAgain, gameId, view, 50);
                if (view.status() == GameStatus.IN_PROGRESS) {
                    Player loser = view.turn() == Side.WHITE ? alice : bobAgain;
                    loser.send("/games/" + gameId + "/resign", Map.of());
                    view = alice.awaitGame(v -> v.status() == GameStatus.FINISHED);
                }
                GameView seenByBob = bobAgain.awaitGame(v -> v.status() == GameStatus.FINISHED);
                assertNotNull(view.winner());
                assertEquals(view.winner(), seenByBob.winner());
                assertEquals(view.moveNumber(), seenByBob.moveNumber());
            }
        }
    }

    @Test
    void connectionWithoutPlayerIdIsRefused() throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new StringMessageConverter());
        CompletableFuture<String> refusal = new CompletableFuture<>();
        client.connectAsync("ws://" + baseUrl + "/ws", new WebSocketHttpHeaders(), new StompHeaders(),
                new StompSessionHandlerAdapter() {
                    @Override
                    public void afterConnected(StompSession session, StompHeaders connectedHeaders) {
                        refusal.complete("connected");
                    }

                    @Override
                    public void handleFrame(StompHeaders headers, Object payload) {
                        refusal.complete("ERROR frame: " + headers.getFirst("message"));
                    }
                });
        assertTrue(refusal.get(10, TimeUnit.SECONDS).startsWith("ERROR frame"));
    }

    @Test
    void issuesPlayerIds() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://" + baseUrl + "/api/players"))
                        .POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertTrue(response.body().matches("\\{\"playerId\":\"[0-9a-f-]{36}\"}"), response.body());
    }

    private static GameView playMoves(Player white, Player black, String gameId, GameView view, int moves) {
        for (int i = 0; i < moves && view.status() == GameStatus.IN_PROGRESS; i++) {
            int next = view.moveNumber() + 1;
            Player mover = view.turn() == Side.WHITE ? white : black;
            mover.send("/games/" + gameId + "/move", Map.of("move", view.legalMoves().getFirst()));
            view = white.awaitGame(v -> v.moveNumber() == next);
            black.awaitGame(v -> v.moveNumber() == next);
        }
        return view;
    }

    private static final class Player implements AutoCloseable {

        final String id;
        private final StompSession session;
        private final BlockingQueue<GameView> games = new LinkedBlockingQueue<>();
        private final BlockingQueue<ErrorView> errors = new LinkedBlockingQueue<>();

        private Player(String id, StompSession session) {
            this.id = id;
            this.session = session;
            session.subscribe("/user/queue/games", handler(GameView.class, games::add));
            session.subscribe("/user/queue/errors", handler(ErrorView.class, errors::add));
        }

        static Player connect(String id) throws Exception {
            WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
            client.setMessageConverter(new JacksonJsonMessageConverter());
            StompHeaders headers = new StompHeaders();
            headers.add(PlayerIdInterceptor.HEADER, id);
            StompSession session = client.connectAsync("ws://" + baseUrl + "/ws", new WebSocketHttpHeaders(), headers,
                    new StompSessionHandlerAdapter() {
                    }).get(10, TimeUnit.SECONDS);
            return new Player(id, session);
        }

        void send(String destination, Object body) {
            session.send("/app" + destination, body);
        }

        List<GameView> snapshot() throws Exception {
            CompletableFuture<GameView[]> reply = new CompletableFuture<>();
            session.subscribe("/app/games", handler(GameView[].class, reply::complete));
            return List.of(reply.get(10, TimeUnit.SECONDS));
        }

        GameView awaitGame(Predicate<GameView> condition) {
            long deadline = System.nanoTime() + TIMEOUT.toNanos();
            try {
                while (System.nanoTime() < deadline) {
                    GameView view = games.poll(100, TimeUnit.MILLISECONDS);
                    if (view != null && condition.test(view)) {
                        return view;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return fail("No matching game view within " + TIMEOUT);
        }

        ErrorView awaitError() throws InterruptedException {
            ErrorView error = errors.poll(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertNotNull(error, "No error within " + TIMEOUT);
            return error;
        }

        @Override
        public void close() {
            if (session.isConnected()) {
                session.disconnect();
            }
        }

        private static <T> StompFrameHandler handler(Class<T> type, Consumer<T> sink) {
            return new StompFrameHandler() {
                @Override
                public Type getPayloadType(StompHeaders headers) {
                    return type;
                }

                @Override
                public void handleFrame(StompHeaders headers, Object payload) {
                    sink.accept(type.cast(payload));
                }
            };
        }
    }
}
