package checkers.monitoring;

import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConsumerLagReporterTest {

    private static final String GROUP = "consumer-fetch-manager-metrics";

    @Test
    void takesTheLargestClientLevelLagOfTheMainConsumers() {
        Map<MetricName, Metric> metrics = new HashMap<>();
        put(metrics, GROUP, "records-lag-max", Map.of("client-id", "game-service-1-StreamThread-1-consumer"), 7.0);
        put(metrics, GROUP, "records-lag-max", Map.of("client-id", "game-service-1-StreamThread-2-consumer"), 3.0);
        put(metrics, GROUP, "records-lag-max", Map.of("client-id", "game-service-1-StreamThread-1-restore-consumer"), 500.0);
        put(metrics, GROUP, "records-lag-max", Map.of("client-id", "c", "topic", "game-commands", "partition", "0"), 90.0);
        put(metrics, GROUP, "records-lag-avg", Map.of("client-id", "c"), 50.0);
        put(metrics, "producer-metrics", "records-lag-max", Map.of("client-id", "p"), 60.0);

        assertEquals(OptionalDouble.of(7.0), ConsumerLagReporter.maxLag(metrics));
    }

    @Test
    void reportsNothingBeforeTheFirstFetch() {
        Map<MetricName, Metric> metrics = new HashMap<>();
        put(metrics, GROUP, "records-lag-max", Map.of("client-id", "gateway-consumer"), Double.NaN);
        assertEquals(OptionalDouble.empty(), ConsumerLagReporter.maxLag(metrics));
    }

    private static void put(Map<MetricName, Metric> metrics, String group, String name, Map<String, String> tags,
                            double value) {
        MetricName metricName = new MetricName(name, group, "", tags);
        metrics.put(metricName, new Metric() {
            @Override
            public MetricName metricName() {
                return metricName;
            }

            @Override
            public Object metricValue() {
                return value;
            }
        });
    }
}
