package checkers.monitoring;

import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.Dimension;
import software.amazon.awssdk.services.cloudwatch.model.MetricDatum;
import software.amazon.awssdk.services.cloudwatch.model.StandardUnit;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public final class ConsumerLagReporter implements AutoCloseable {

    public static final String NAMESPACE = "Checkers";
    public static final String METRIC = "ConsumerLag";

    private static final Logger log = LoggerFactory.getLogger(ConsumerLagReporter.class);

    private final String service;
    private final Supplier<Map<MetricName, ? extends Metric>> metrics;
    private final CloudWatchClient cloudWatch;
    private final ScheduledExecutorService timer;

    private ConsumerLagReporter(String service, Supplier<Map<MetricName, ? extends Metric>> metrics,
                                CloudWatchClient cloudWatch, Duration interval) {
        this.service = service;
        this.metrics = metrics;
        this.cloudWatch = cloudWatch;
        this.timer = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("lag-reporter").factory());
        timer.scheduleAtFixedRate(this::report, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    public static ConsumerLagReporter start(String service, Supplier<Map<MetricName, ? extends Metric>> metrics,
                                            String region, Duration interval) {
        CloudWatchClient cloudWatch = region == null ? null : CloudWatchClient.builder()
                .region(Region.of(region))
                .httpClient(UrlConnectionHttpClient.create())
                .build();
        return new ConsumerLagReporter(service, metrics, cloudWatch, interval);
    }

    static OptionalDouble maxLag(Map<MetricName, ? extends Metric> metrics) {
        return metrics.entrySet().stream()
                .filter(e -> e.getKey().group().equals("consumer-fetch-manager-metrics")
                        && e.getKey().name().equals("records-lag-max")
                        && !e.getKey().tags().containsKey("topic")
                        && !e.getKey().tags().getOrDefault("client-id", "").endsWith("restore-consumer"))
                .map(e -> e.getValue().metricValue())
                .filter(value -> value instanceof Double lag && Double.isFinite(lag))
                .mapToDouble(value -> (Double) value)
                .max();
    }

    private void report() {
        try {
            OptionalDouble lag = maxLag(metrics.get());
            if (lag.isEmpty()) {
                log.debug("{}: no consumer lag measured yet", service);
                return;
            }
            log.debug("{}: consumer lag {} records", service, (long) lag.getAsDouble());
            if (cloudWatch != null) {
                MetricDatum datum = MetricDatum.builder()
                        .metricName(METRIC)
                        .dimensions(Dimension.builder().name("Service").value(service).build())
                        .timestamp(Instant.now())
                        .unit(StandardUnit.COUNT)
                        .value(lag.getAsDouble())
                        .build();
                cloudWatch.putMetricData(request -> request.namespace(NAMESPACE).metricData(datum));
            }
        } catch (RuntimeException e) {
            log.warn("{}: could not report the consumer lag: {}", service, e.toString());
        }
    }

    @Override
    public void close() {
        timer.shutdownNow();
        if (cloudWatch != null) {
            cloudWatch.close();
        }
    }
}
