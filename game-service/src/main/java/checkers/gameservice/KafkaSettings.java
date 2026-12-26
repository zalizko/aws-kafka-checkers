package checkers.gameservice;

import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.errors.LogAndContinueExceptionHandler;
import org.apache.kafka.streams.errors.LogAndContinueProcessingExceptionHandler;
import org.springframework.boot.context.properties.ConfigurationProperties;

import checkers.messages.MessageSerdes;
import checkers.messages.Topics;

import java.util.Map;
import java.util.Objects;
import java.util.Properties;

@ConfigurationProperties("checkers.kafka")
record KafkaSettings(String bootstrapServers, String stateDir, String processingGuarantee,
                     MessageSerdes.Format format, String schemaRegistry, String region,
                     Map<String, String> properties) {

    static final String APPLICATION_ID = "game-service";

    KafkaSettings {
        Objects.requireNonNull(bootstrapServers, "checkers.kafka.bootstrap-servers is not set");
        properties = properties == null ? Map.of() : Map.copyOf(properties);
        if (processingGuarantee == null || processingGuarantee.isBlank()) {
            processingGuarantee = StreamsConfig.EXACTLY_ONCE_V2;
        }
        format = format == null ? MessageSerdes.Format.JSON : format;
    }

    MessageSerdes serdes() {
        return MessageSerdes.of(format, region, schemaRegistry);
    }

    Properties streams() {
        Properties config = new Properties();
        config.put(StreamsConfig.APPLICATION_ID_CONFIG, APPLICATION_ID);
        config.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        if (stateDir != null && !stateDir.isBlank()) {
            config.put(StreamsConfig.STATE_DIR_CONFIG, stateDir);
        }
        config.put(StreamsConfig.PROCESSING_GUARANTEE_CONFIG, processingGuarantee);
        if (processingGuarantee.equals(StreamsConfig.AT_LEAST_ONCE)) {
            config.put(StreamsConfig.COMMIT_INTERVAL_MS_CONFIG, 1000);
        }
        config.put(StreamsConfig.DESERIALIZATION_EXCEPTION_HANDLER_CLASS_CONFIG, LogAndContinueExceptionHandler.class);
        config.put(StreamsConfig.PROCESSING_EXCEPTION_HANDLER_CLASS_CONFIG, LogAndContinueProcessingExceptionHandler.class);
        config.put(StreamsConfig.ERRORS_DEAD_LETTER_QUEUE_TOPIC_NAME_CONFIG, Topics.COMMANDS_DLQ);
        config.putAll(properties);
        return config;
    }
}
