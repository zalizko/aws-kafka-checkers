package checkers.gameservice;

import checkers.messages.MessageSerdes;
import checkers.monitoring.ConsumerLagReporter;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.streams.CloseOptions;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.errors.StreamsUncaughtExceptionHandler.StreamThreadExceptionResponse;
import org.apache.kafka.streams.processor.StateRestoreListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
class GameStreams implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(GameStreams.class);

    private final KafkaSettings kafka;
    private final MessageSerdes serdes;
    private final GameSettings game;
    private final MetricsSettings metrics;
    private volatile KafkaStreams streams;
    private ConsumerLagReporter lag;

    GameStreams(KafkaSettings kafka, MessageSerdes serdes, GameSettings game, MetricsSettings metrics) {
        this.kafka = kafka;
        this.serdes = serdes;
        this.game = game;
        this.metrics = metrics;
    }

    @Override
    public void start() {
        KafkaStreams streams = new KafkaStreams(GameTopology.build(serdes, new GameLogic(game.moveTime())), kafka.streams());
        streams.setStateListener((now, before) -> log.info("Kafka Streams {} -> {}", before, now));
        streams.setGlobalStateRestoreListener(new RestoreLogger());
        streams.setUncaughtExceptionHandler(e -> {
            log.error("Stream thread failed, replacing it", e);
            return StreamThreadExceptionResponse.REPLACE_THREAD;
        });
        streams.start();
        this.streams = streams;
        lag = ConsumerLagReporter.start("game-service", streams::metrics,
                metrics.cloudwatch() ? kafka.region() : null, metrics.interval());
    }

    @Override
    public void stop() {
        lag.close();
        streams.close(CloseOptions.groupMembershipOperation(CloseOptions.GroupMembershipOperation.LEAVE_GROUP)
                .withTimeout(Duration.ofSeconds(30)));
        streams = null;
    }

    @Override
    public boolean isRunning() {
        return streams != null;
    }

    private static final class RestoreLogger implements StateRestoreListener {

        @Override
        public void onRestoreStart(TopicPartition partition, String store, long startOffset, long endOffset) {
            log.info("Restoring {} from {} offsets {}..{}", store, partition, startOffset, endOffset);
        }

        @Override
        public void onBatchRestored(TopicPartition partition, String store, long batchEndOffset, long restored) {
        }

        @Override
        public void onRestoreEnd(TopicPartition partition, String store, long totalRestored) {
            log.info("Restored {} records of {} from {}", totalRestored, store, partition);
        }
    }
}
