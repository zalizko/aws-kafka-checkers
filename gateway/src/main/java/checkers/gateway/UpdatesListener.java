package checkers.gateway;

import checkers.messages.Event;
import checkers.messages.Event.CommandRejected;
import checkers.messages.GameState;
import checkers.messages.MessageSerdes;
import checkers.monitoring.ConsumerLagReporter;
import checkers.messages.Topics;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
class UpdatesListener implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(UpdatesListener.class);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(5);

    private final KafkaSettings kafka;
    private final GameStore store;
    private final PlayerNotifier notifier;
    private final MessageSerdes serdes;
    private final MetricsSettings metrics;
    private final String groupId = "gateway-" + UUID.randomUUID();

    private volatile boolean running;
    private volatile KafkaConsumer<String, byte[]> consumer;
    private Thread thread;
    private ConsumerLagReporter lag;

    UpdatesListener(KafkaSettings kafka, GameStore store, PlayerNotifier notifier, MessageSerdes serdes,
                    MetricsSettings metrics) {
        this.kafka = kafka;
        this.store = store;
        this.notifier = notifier;
        this.serdes = serdes;
        this.metrics = metrics;
    }

    @Override
    public void start() {
        running = true;
        thread = new Thread(this::run, "updates-listener");
        thread.start();
        lag = ConsumerLagReporter.start("gateway", () -> {
            KafkaConsumer<String, byte[]> current = consumer;
            return current == null ? Map.of() : current.metrics();
        }, metrics.cloudwatch() ? kafka.region() : null, metrics.interval());
    }

    @Override
    public void stop() {
        running = false;
        lag.close();
        KafkaConsumer<String, byte[]> current = consumer;
        if (current != null) {
            current.wakeup();
        }
        try {
            thread.join(Duration.ofSeconds(30));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void run() {
        while (running) {
            try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(kafka.consumer(groupId))) {
                this.consumer = consumer;
                consumer.subscribe(List.of(Topics.STATE, Topics.EVENTS), new StartPositions(consumer));
                log.info("Consumer group {} reads {} and {}", groupId, Topics.STATE, Topics.EVENTS);
                while (running) {
                    for (ConsumerRecord<String, byte[]> record : consumer.poll(Duration.ofMillis(500))) {
                        handle(record);
                    }
                }
            } catch (WakeupException e) {
                log.info("Stopping");
            } catch (Exception e) {
                if (running) {
                    log.error("Reading updates failed, starting again", e);
                    pause();
                }
            } finally {
                consumer = null;
            }
        }
    }

    private void handle(ConsumerRecord<String, byte[]> record) {
        try {
            if (record.topic().equals(Topics.STATE)) {
                if (record.value() == null) {
                    store.remove(record.key());
                    return;
                }
                GameState state = serdes.stateDeserializer().deserialize(record.topic(), record.value());
                store.put(state);
                notifier.sendGame(state);
            } else {
                Event event = serdes.eventDeserializer().deserialize(record.topic(), record.value());
                if (event instanceof CommandRejected rejected) {
                    notifier.sendError(rejected.playerId(),
                            new ErrorView(rejected.gameId(), rejected.reason().name(), rejected.message()));
                }
            }
        } catch (RuntimeException e) {
            log.warn("Skipping unreadable record in {} at partition {}, offset {}: {}", record.topic(),
                    record.partition(), record.offset(), e.getMessage());
        }
    }

    private void pause() {
        long until = System.nanoTime() + RETRY_DELAY.toNanos();
        while (running && System.nanoTime() < until) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private record StartPositions(KafkaConsumer<String, byte[]> consumer) implements ConsumerRebalanceListener {

        @Override
        public void onPartitionsAssigned(Collection<TopicPartition> partitions) {
            consumer.seekToBeginning(partitions.stream().filter(p -> p.topic().equals(Topics.STATE)).toList());
            consumer.seekToEnd(partitions.stream().filter(p -> p.topic().equals(Topics.EVENTS)).toList());
        }

        @Override
        public void onPartitionsRevoked(Collection<TopicPartition> partitions) {
        }
    }
}
