package checkers.gameservice;

import checkers.gameservice.GameLogic.Outcome;
import checkers.messages.Command;
import checkers.messages.Event;
import checkers.messages.GameState;
import checkers.messages.GameStatus;
import checkers.messages.MessageSerdes;
import checkers.messages.Topics;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.Topology;
import org.apache.kafka.streams.processor.PunctuationType;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.state.Stores;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

final class GameTopology {

    static final String STORE = "board-store";
    private static final String SOURCE = "commands";
    private static final String PROCESSOR = "game-logic";
    private static final String EVENTS = "events";
    private static final String STATE = "state";
    static final Duration CLOCK_CHECK = Duration.ofSeconds(1);

    private GameTopology() {
    }

    static Topology build(MessageSerdes serdes, GameLogic logic) {
        Topology topology = new Topology();
        topology.addSource(SOURCE, Serdes.String().deserializer(), serdes.commandDeserializer(), Topics.COMMANDS);
        topology.addProcessor(PROCESSOR, () -> new CommandProcessor(logic), SOURCE);
        topology.addStateStore(Stores.keyValueStoreBuilder(
                Stores.inMemoryKeyValueStore(STORE), Serdes.String(), JsonSerdes.STATE), PROCESSOR);
        topology.addSink(EVENTS, Topics.EVENTS, Serdes.String().serializer(), serdes.eventSerializer(), PROCESSOR);
        topology.addSink(STATE, Topics.STATE, Serdes.String().serializer(), serdes.stateSerializer(), PROCESSOR);
        return topology;
    }

    static final class CommandProcessor implements Processor<String, Command, String, Object> {

        private static final Logger log = LoggerFactory.getLogger(CommandProcessor.class);

        private final GameLogic logic;
        private ProcessorContext<String, Object> context;
        private KeyValueStore<String, GameState> boards;

        CommandProcessor(GameLogic logic) {
            this.logic = logic;
        }

        @Override
        public void init(ProcessorContext<String, Object> context) {
            this.context = context;
            this.boards = context.getStateStore(STORE);
            context.schedule(CLOCK_CHECK, PunctuationType.WALL_CLOCK_TIME, this::checkClocks);
        }

        @Override
        public void process(Record<String, Command> record) {
            Command command = record.value();
            if (!command.gameId().equals(record.key())) {
                throw new IllegalArgumentException("Record key " + record.key() + " does not match gameId " + command.gameId());
            }
            GameState stored = boards.get(command.gameId());
            Outcome outcome = logic.handle(stored == null ? null : Game.fromState(stored), command,
                    context.currentSystemTimeMs());
            context.recordMetadata().ifPresent(source -> log.info("Game {} (partition {}, offset {}): {} -> {}",
                    command.gameId(), source.partition(), source.offset(), command.getClass().getSimpleName(),
                    outcome.events().stream().map(GameTopology::describe).toList()));
            publish(record.withValue(null), outcome);
        }

        private void checkClocks(long now) {
            List<String> expired = new ArrayList<>();
            try (KeyValueIterator<String, GameState> games = boards.all()) {
                games.forEachRemaining(game -> {
                    Long deadline = game.value.turnDeadline();
                    if (game.value.status() == GameStatus.IN_PROGRESS && deadline != null && deadline <= now) {
                        expired.add(game.key);
                    }
                });
            }
            for (String gameId : expired) {
                Outcome outcome = logic.timeout(Game.fromState(boards.get(gameId)), now);
                log.info("Game {}: out of time -> {}", gameId, outcome.events().stream().map(GameTopology::describe).toList());
                publish(new Record<>(gameId, null, now), outcome);
            }
        }

        private void publish(Record<String, Object> origin, Outcome outcome) {
            for (Event event : outcome.events()) {
                context.forward(origin.withValue(event), EVENTS);
            }
            if (outcome.updated() != null) {
                GameState state = outcome.updated().toState();
                boards.put(origin.key(), state);
                context.forward(origin.withValue(state), STATE);
            }
        }
    }

    private static String describe(Event event) {
        return event instanceof Event.CommandRejected rejected
                ? "CommandRejected(" + rejected.reason() + ")"
                : event.getClass().getSimpleName();
    }
}
