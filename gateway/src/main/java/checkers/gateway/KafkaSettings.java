package checkers.gateway;

import checkers.messages.MessageSerdes;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;
import java.util.Objects;
import java.util.Properties;

@ConfigurationProperties("checkers.kafka")
record KafkaSettings(String bootstrapServers, MessageSerdes.Format format, String schemaRegistry, String region,
                     Map<String, String> properties) {

    KafkaSettings {
        Objects.requireNonNull(bootstrapServers, "checkers.kafka.bootstrap-servers is not set");
        properties = properties == null ? Map.of() : Map.copyOf(properties);
        format = format == null ? MessageSerdes.Format.JSON : format;
    }

    MessageSerdes serdes() {
        return MessageSerdes.of(format, region, schemaRegistry);
    }

    Properties consumer(String groupId) {
        Properties config = common();
        config.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed");
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        return config;
    }

    Properties producer() {
        Properties config = common();
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        return config;
    }

    private Properties common() {
        Properties config = new Properties();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.putAll(properties);
        return config;
    }
}
