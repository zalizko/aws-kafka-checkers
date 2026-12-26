package checkers.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.apache.kafka.clients.admin.FeatureMetadata;
import org.apache.kafka.clients.admin.ListTopicsOptions;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.Node;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.StoreQueryParameters;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.Topology;
import org.apache.kafka.streams.errors.StreamsUncaughtExceptionHandler.StreamThreadExceptionResponse;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.state.QueryableStoreTypes;
import org.apache.kafka.streams.state.ReadOnlyKeyValueStore;

public final class NtailCheck {

    static final String PREFIX_ROOT = "ntail-check-";
    static final String STORE = "counts";
    static final long TIMEOUT_SEC = 60;

    enum Status {
        OK("✅ OK"), WARN("⚠️ WARN"), FAIL("❌ FAIL"), SKIP("⏭ SKIP");

        final String label;

        Status(String label) {
            this.label = label;
        }
    }

    record Outcome(Status status, String details) {
    }

    record Result(String name, Status status, String details, long millis) {
    }

    @FunctionalInterface
    interface Check {
        Outcome run() throws Exception;
    }

    private final Properties base;
    private final int compactionWaitSec;
    private final String prefix;
    private final String topicA;
    private final String topicB;
    private final String topicCompact;
    private final List<Result> results = new ArrayList<>();
    private final Set<String> groups = new LinkedHashSet<>();
    private final Map<String, Long> expectedCounts = new TreeMap<>();
    private final List<Path> stateDirs = new ArrayList<>();

    private Admin admin;
    private boolean topicsCreated;
    private boolean transactionsOk;
    private boolean compactTuned;
    private long compactionWrittenAt;
    private String alosAppId;

    private NtailCheck(Properties base, int compactionWaitSec) {
        this.base = base;
        this.compactionWaitSec = compactionWaitSec;
        String run = UUID.randomUUID().toString().substring(0, 6);
        this.prefix = PREFIX_ROOT + run + "-";
        this.topicA = prefix + "a";
        this.topicB = prefix + "b";
        this.topicCompact = prefix + "compact";
    }

    public static void main(String[] args) throws Exception {
        String file = KafkaProps.DEFAULT_FILE;
        int compactionWait = 0;
        for (String arg : args) {
            if (arg.startsWith("--compaction-wait=")) {
                compactionWait = Integer.parseInt(arg.substring("--compaction-wait=".length()));
            } else {
                file = arg;
            }
        }
        new NtailCheck(KafkaProps.load(file), compactionWait).runAll();
    }

    private void runAll() {
        System.out.println("Cluster:  " + base.getProperty("bootstrap.servers"));
        System.out.println("Protocol: " + base.getProperty("security.protocol", "PLAINTEXT")
                + Optional.ofNullable(base.getProperty(SaslConfigs.SASL_MECHANISM)).map(m -> " / " + m).orElse(""));
        System.out.println("Prefix of temporary topics and groups: " + prefix);
        System.out.println();

        Properties adminProps = KafkaProps.copy(base);
        adminProps.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, "60000");
        adminProps.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, "30000");
        try (Admin a = Admin.create(adminProps)) {
            this.admin = a;
            if (step("Connection and cluster metadata", this::cluster).status() == Status.OK) {
                step("Clean up leftovers of earlier runs", this::cleanupLeftovers);
                step("Create topics via Admin API", this::createTopics);
                if (topicsCreated) {
                    step("Topic configs", this::topicConfigs);
                    step("Compaction: write 50 versions of one key", this::compactionWrite);
                    step("Producer + consumer group (classic), latency", this::produceConsume);
                    step("KIP-848 group protocol (group.protocol=consumer)", this::newGroupProtocol);
                    step("Idempotent producer", this::idempotentProducer);
                    step("Transactions: commit, abort, read_committed", this::transactions);
                    step("Transactions: group offsets in a transaction", this::transactionalOffsets);
                    step("Kafka Streams: state store and changelog", this::streamsAlos);
                    step("Kafka Streams: restore state store from changelog", this::streamsRestore);
                    step("Kafka Streams: exactly_once_v2", this::streamsEos);
                    step("Compaction: old versions are removed", this::compactionVerify);
                }
                step("Delete temporary consumer groups", this::deleteGroups);
                step("Delete temporary topics", this::deleteTopics);
            }
        } finally {
            deleteStateDirs();
        }
        printReport();
    }

    private Outcome cluster() throws Exception {
        DescribeClusterResult cluster = admin.describeCluster();
        String clusterId = cluster.clusterId().get(TIMEOUT_SEC, TimeUnit.SECONDS);
        Collection<Node> nodes = cluster.nodes().get(TIMEOUT_SEC, TimeUnit.SECONDS);
        Node controller = cluster.controller().get(TIMEOUT_SEC, TimeUnit.SECONDS);

        String features;
        try {
            FeatureMetadata metadata = admin.describeFeatures().featureMetadata().get(TIMEOUT_SEC, TimeUnit.SECONDS);
            features = metadata.finalizedFeatures().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(e -> e.getKey() + "=" + e.getValue().maxVersionLevel())
                    .collect(Collectors.joining(", "));
            if (features.isEmpty()) {
                features = "none";
            }
        } catch (Exception e) {
            features = "not supported (" + describe(e) + ")";
        }

        Set<String> topics = admin.listTopics(new ListTopicsOptions().listInternal(true))
                .names().get(TIMEOUT_SEC, TimeUnit.SECONDS);
        String nodeList = nodes.stream().map(n -> n.id() + "@" + n.host() + ":" + n.port())
                .collect(Collectors.joining(", "));
        return ok("clusterId: %s; brokers: %d (%s); controller: %s; finalized features: %s; existing topics: %d%s"
                .formatted(clusterId, nodes.size(), nodeList, controller == null ? "?" : controller.id(), features,
                        topics.size(), topics.isEmpty() ? "" : " (" + String.join(", ", new java.util.TreeSet<>(topics)) + ")"));
    }

    private Outcome cleanupLeftovers() throws Exception {
        List<String> topics = admin.listTopics().names().get(TIMEOUT_SEC, TimeUnit.SECONDS).stream()
                .filter(t -> t.startsWith(PREFIX_ROOT)).sorted().toList();
        if (!topics.isEmpty()) {
            admin.deleteTopics(topics).all().get(TIMEOUT_SEC, TimeUnit.SECONDS);
        }
        List<String> oldGroups = admin.listGroups().all().get(TIMEOUT_SEC, TimeUnit.SECONDS).stream()
                .map(g -> g.groupId()).filter(g -> g.startsWith(PREFIX_ROOT)).sorted().toList();
        List<String> deletedGroups = new ArrayList<>();
        for (String group : oldGroups) {
            try {
                admin.deleteConsumerGroups(List.of(group)).all().get(TIMEOUT_SEC, TimeUnit.SECONDS);
                deletedGroups.add(group);
            } catch (Exception ignored) {
            }
        }
        if (topics.isEmpty() && oldGroups.isEmpty()) {
            return ok("nothing to clean up");
        }
        return ok("deleted topics: %s; groups: %s".formatted(topics, deletedGroups));
    }

    private Outcome createTopics() throws Exception {
        admin.createTopics(List.of(
                new NewTopic(topicA, Optional.of(1), Optional.empty()),
                new NewTopic(topicB, Optional.of(1), Optional.empty()))).all().get(TIMEOUT_SEC, TimeUnit.SECONDS);

        String compactNote;
        Map<String, String> tuned = Map.of(
                TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_COMPACT,
                TopicConfig.SEGMENT_MS_CONFIG, "60000",
                TopicConfig.MIN_CLEANABLE_DIRTY_RATIO_CONFIG, "0.01");
        try {
            admin.createTopics(List.of(new NewTopic(topicCompact, Optional.of(1), Optional.empty()).configs(tuned)))
                    .all().get(TIMEOUT_SEC, TimeUnit.SECONDS);
            compactTuned = true;
            compactNote = "compacted topic created with segment.ms=60000 and min.cleanable.dirty.ratio=0.01";
        } catch (Exception e) {
            admin.createTopics(List.of(new NewTopic(topicCompact, Optional.of(1), Optional.empty())
                    .configs(Map.of(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_COMPACT))))
                    .all().get(TIMEOUT_SEC, TimeUnit.SECONDS);
            compactNote = "segment.ms / min.cleanable.dirty.ratio rejected (" + describe(e)
                    + "), compacted topic created with cleanup.policy=compact only";
        }
        topicsCreated = true;

        Map<String, TopicDescription> descriptions = admin.describeTopics(List.of(topicA, topicB, topicCompact))
                .allTopicNames().get(TIMEOUT_SEC, TimeUnit.SECONDS);
        int replicas = descriptions.get(topicA).partitions().get(0).replicas().size();
        return ok("created 3 topics with 1 partition each, default replication factor: %d; %s"
                .formatted(replicas, compactNote));
    }

    private Outcome topicConfigs() throws Exception {
        String plain = configString(topicA, TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.RETENTION_MS_CONFIG,
                TopicConfig.RETENTION_BYTES_CONFIG, TopicConfig.MAX_MESSAGE_BYTES_CONFIG,
                TopicConfig.SEGMENT_BYTES_CONFIG, TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG);
        String compact = configString(topicCompact, TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.SEGMENT_MS_CONFIG,
                TopicConfig.MIN_CLEANABLE_DIRTY_RATIO_CONFIG, TopicConfig.DELETE_RETENTION_MS_CONFIG);
        return ok("regular topic: " + plain + "; compacted topic: " + compact);
    }

    private Outcome compactionWrite() throws Exception {
        try (KafkaProducer<String, String> producer = producer(false, null)) {
            for (int i = 0; i < 50; i++) {
                producer.send(new ProducerRecord<>(topicCompact, "k", "v" + i)).get(TIMEOUT_SEC, TimeUnit.SECONDS);
            }
            producer.send(new ProducerRecord<>(topicCompact, "other", "x")).get(TIMEOUT_SEC, TimeUnit.SECONDS);
        }
        compactionWrittenAt = System.currentTimeMillis();
        return ok("wrote 50 versions of key k and 1 record of key other; verified at the end");
    }

    private Outcome produceConsume() throws Exception {
        List<Long> latencies = new ArrayList<>();
        try (KafkaProducer<String, String> producer = producer(false, null)) {
            for (int i = 0; i < 20; i++) {
                String key = "game-" + (i % 3 + 1);
                long start = System.nanoTime();
                producer.send(new ProducerRecord<>(topicA, key, "plain-" + i)).get(TIMEOUT_SEC, TimeUnit.SECONDS);
                latencies.add((System.nanoTime() - start) / 1_000_000);
                expectedCounts.merge(key, 1L, Long::sum);
            }
        }

        String group = prefix + "classic";
        groups.add(group);
        long start = System.currentTimeMillis();
        List<ConsumerRecord<String, String>> records;
        try (KafkaConsumer<String, String> consumer = consumer(group, "read_uncommitted", Map.of())) {
            consumer.subscribe(List.of(topicA));
            records = pollUntil(consumer, 20, Duration.ofSeconds(45));
            consumer.commitSync(Duration.ofSeconds(TIMEOUT_SEC));
        }
        long firstDataMs = System.currentTimeMillis() - start;
        if (records.size() != 20) {
            return fail("wrote 20, read " + records.size());
        }
        boolean ordered = isOrderedPerKey(records, "plain-");
        long committed = committedOffset(group, new TopicPartition(topicA, 0));

        List<Long> rest = latencies.subList(1, latencies.size()).stream().sorted().toList();
        String latency = "produce acks=all: first send %d ms (incl. metadata fetch), median %d ms, max %d ms"
                .formatted(latencies.get(0), rest.get(rest.size() / 2), rest.get(rest.size() - 1));
        String details = "wrote 20, read 20; per-key order %s; committed group offset: %d; %s; group join and read took %d ms"
                .formatted(ordered ? "preserved" : "BROKEN", committed, latency, firstDataMs);
        return ordered && committed == 20 ? ok(details) : fail(details);
    }

    private Outcome newGroupProtocol() throws Exception {
        String group = prefix + "kip848";
        groups.add(group);
        long start = System.currentTimeMillis();
        try (KafkaConsumer<String, String> consumer = consumer(group, "read_uncommitted",
                Map.of(ConsumerConfig.GROUP_PROTOCOL_CONFIG, "consumer"))) {
            consumer.subscribe(List.of(topicA));
            List<ConsumerRecord<String, String>> records = pollUntil(consumer, 20, Duration.ofSeconds(45));
            if (records.size() < 20) {
                return warn("read " + records.size() + " of 20 in 45 s; the classic protocol is enough for the game");
            }
            consumer.commitSync(Duration.ofSeconds(TIMEOUT_SEC));
            return ok("read 20 records in %d ms".formatted(System.currentTimeMillis() - start));
        } catch (Exception e) {
            return warn("not supported: " + describe(e) + "; the classic protocol is enough for the game");
        }
    }

    private Outcome idempotentProducer() throws Exception {
        try (KafkaProducer<String, String> producer = producer(true, null)) {
            for (int i = 0; i < 5; i++) {
                String key = "game-" + (i % 3 + 1);
                producer.send(new ProducerRecord<>(topicA, key, "idempotent-" + i)).get(TIMEOUT_SEC, TimeUnit.SECONDS);
                expectedCounts.merge(key, 1L, Long::sum);
            }
        }
        return ok("enable.idempotence=true, acks=all: 5 records sent (broker issued a producer id)");
    }

    private Outcome transactions() throws Exception {
        try (KafkaProducer<String, String> producer = producer(true, prefix + "tx")) {
            producer.initTransactions();

            producer.beginTransaction();
            for (int i = 0; i < 3; i++) {
                producer.send(new ProducerRecord<>(topicB, "tx", "committed-" + i));
            }
            producer.commitTransaction();

            producer.beginTransaction();
            for (int i = 0; i < 2; i++) {
                producer.send(new ProducerRecord<>(topicB, "tx", "aborted-" + i));
            }
            producer.flush();
            producer.abortTransaction();
        }

        List<String> committed = readAll(topicB, "read_committed", 3);
        List<String> uncommitted = readAll(topicB, "read_uncommitted", 5);
        boolean ok = committed.equals(List.of("committed-0", "committed-1", "committed-2"))
                && uncommitted.size() == 5;
        transactionsOk = ok;
        String details = "read_committed sees %s; read_uncommitted sees %d records (incl. aborted)"
                .formatted(committed, uncommitted.size());
        return ok ? ok(details) : fail(details);
    }

    private Outcome transactionalOffsets() throws Exception {
        if (!transactionsOk) {
            return skip("transactions do not work");
        }
        long expectedTotal = expectedCounts.values().stream().mapToLong(Long::longValue).sum();
        String group = prefix + "eos";
        groups.add(group);
        try (KafkaConsumer<String, String> consumer = consumer(group, "read_committed", Map.of());
             KafkaProducer<String, String> producer = producer(true, prefix + "tx2")) {
            producer.initTransactions();
            consumer.subscribe(List.of(topicA));
            List<ConsumerRecord<String, String>> records = pollUntil(consumer, (int) expectedTotal, Duration.ofSeconds(45));
            if (records.isEmpty()) {
                return fail("no records read");
            }

            producer.beginTransaction();
            Map<TopicPartition, OffsetAndMetadata> offsets = new HashMap<>();
            for (ConsumerRecord<String, String> record : records) {
                producer.send(new ProducerRecord<>(topicB, record.key(), "copy-" + record.value()));
                offsets.merge(new TopicPartition(record.topic(), record.partition()),
                        new OffsetAndMetadata(record.offset() + 1),
                        (x, y) -> x.offset() >= y.offset() ? x : y);
            }
            producer.sendOffsetsToTransaction(offsets, consumer.groupMetadata());
            producer.commitTransaction();

            long expectedOffset = offsets.get(new TopicPartition(topicA, 0)).offset();
            long committed = committedOffset(group, new TopicPartition(topicA, 0));
            String details = "read and copied %d records in one transaction; group offset after commit: %d (expected %d)"
                    .formatted(records.size(), committed, expectedOffset);
            return committed == expectedOffset ? ok(details) : fail(details);
        }
    }

    private Outcome streamsAlos() throws Exception {
        alosAppId = prefix + "alos";
        groups.add(alosAppId);
        Properties props = streamsProps(alosAppId, "at_least_once");
        long start = System.currentTimeMillis();
        try (KafkaStreams streams = startStreams(props)) {
            long runningMs = System.currentTimeMillis() - start;
            Map<String, Long> counts = awaitCounts(streams, Duration.ofSeconds(60));
            String changelog = alosAppId + "-" + STORE + "-changelog";
            boolean changelogExists = admin.listTopics().names().get(TIMEOUT_SEC, TimeUnit.SECONDS).contains(changelog);
            String changelogInfo = changelogExists
                    ? "changelog " + changelog + " auto-created by Streams (" + configString(changelog,
                    TopicConfig.CLEANUP_POLICY_CONFIG) + ")"
                    : "changelog topic NOT found";
            String details = "RUNNING after %d ms; counts in state store: %s (expected %s); %s"
                    .formatted(runningMs, counts, expectedCounts, changelogInfo);
            closeAndLeave(streams);
            return counts.equals(expectedCounts) && changelogExists ? ok(details) : fail(details);
        }
    }

    private Outcome streamsRestore() throws Exception {
        if (alosAppId == null) {
            return skip("previous check did not run");
        }
        Properties props = streamsProps(alosAppId, "at_least_once");
        long start = System.currentTimeMillis();
        try (KafkaStreams streams = startStreams(props)) {
            Map<String, Long> counts = awaitCounts(streams, Duration.ofSeconds(60));
            String details = "with an empty state.dir the store was restored in %d ms: %s"
                    .formatted(System.currentTimeMillis() - start, counts);
            closeAndLeave(streams);
            return counts.equals(expectedCounts) ? ok(details) : fail(details + " (expected " + expectedCounts + ")");
        }
    }

    private Outcome streamsEos() throws Exception {
        if (!transactionsOk) {
            return skip("transactions do not work");
        }
        String appId = prefix + "eos-streams";
        groups.add(appId);
        Properties props = streamsProps(appId, "exactly_once_v2");
        long start = System.currentTimeMillis();
        try (KafkaStreams streams = startStreams(props)) {
            Map<String, Long> counts = awaitCounts(streams, Duration.ofSeconds(60));
            String details = "RUNNING and counts computed in %d ms: %s"
                    .formatted(System.currentTimeMillis() - start, counts);
            closeAndLeave(streams);
            return counts.equals(expectedCounts) ? ok(details) : fail(details + " (expected " + expectedCounts + ")");
        }
    }

    private Outcome compactionVerify() throws Exception {
        if (compactionWrittenAt == 0) {
            return skip("write step did not run");
        }
        if (compactionWaitSec <= 0) {
            return skip("not waited for; run with --compaction-wait=300 to verify");
        }
        if (!compactTuned) {
            return skip("topic created without segment.ms, quick compaction cannot be expected");
        }
        long sinceWrite = System.currentTimeMillis() - compactionWrittenAt;
        if (sinceWrite < 65_000) {
            Thread.sleep(65_000 - sinceWrite);
        }
        try (KafkaProducer<String, String> producer = producer(false, null)) {
            producer.send(new ProducerRecord<>(topicCompact, "roll", "x")).get(TIMEOUT_SEC, TimeUnit.SECONDS);
        }
        long deadline = System.currentTimeMillis() + compactionWaitSec * 1000L;
        long versions = 50;
        while (System.currentTimeMillis() < deadline) {
            versions = readAllRecords(topicCompact).stream().filter(r -> "k".equals(r.key())).count();
            if (versions < 50) {
                long waited = (System.currentTimeMillis() - compactionWrittenAt) / 1000;
                return ok("after %d s key k has %d of 50 versions left".formatted(waited, versions));
            }
            Thread.sleep(15_000);
        }
        return warn("old versions not removed within %d s (key k versions: %d); compaction may just run less often, re-check later on game-state"
                .formatted(compactionWaitSec, versions));
    }

    private Outcome deleteGroups() throws Exception {
        if (groups.isEmpty()) {
            return ok("no groups were created");
        }
        Map<String, String> failed = new TreeMap<>();
        for (String group : groups) {
            String error = null;
            for (int attempt = 0; attempt < 5; attempt++) {
                try {
                    admin.deleteConsumerGroups(List.of(group)).all().get(TIMEOUT_SEC, TimeUnit.SECONDS);
                    error = null;
                    break;
                } catch (Exception e) {
                    error = describe(e);
                    Thread.sleep(2_000);
                }
            }
            if (error != null) {
                failed.put(group, error);
            }
        }
        if (failed.isEmpty()) {
            return ok("deleted groups: " + groups.size());
        }
        return warn("deleted %d of %d; failed: %s".formatted(groups.size() - failed.size(), groups.size(), failed));
    }

    private Outcome deleteTopics() throws Exception {
        List<String> ours = admin.listTopics().names().get(TIMEOUT_SEC, TimeUnit.SECONDS).stream()
                .filter(t -> t.startsWith(prefix)).sorted().toList();
        if (ours.isEmpty()) {
            return ok("no temporary topics");
        }
        admin.deleteTopics(ours).all().get(TIMEOUT_SEC, TimeUnit.SECONDS);
        return ok("deleted topics: %d (%s)".formatted(ours.size(), String.join(", ", ours)));
    }

    private KafkaProducer<String, String> producer(boolean idempotent, String transactionalId) {
        Properties props = KafkaProps.copy(base);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, String.valueOf(idempotent));
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, "30000");
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, "30000");
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, "60000");
        props.put(ProducerConfig.LINGER_MS_CONFIG, "0");
        if (transactionalId != null) {
            props.put(ProducerConfig.TRANSACTIONAL_ID_CONFIG, transactionalId);
        }
        return new KafkaProducer<>(props, new StringSerializer(), new StringSerializer());
    }

    private KafkaConsumer<String, String> consumer(String group, String isolation, Map<String, String> extra) {
        Properties props = KafkaProps.copy(base);
        if (group != null) {
            props.put(ConsumerConfig.GROUP_ID_CONFIG, group);
        }
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, isolation);
        props.put(ConsumerConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, "60000");
        props.putAll(extra);
        return new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer());
    }

    private Properties streamsProps(String appId, String guarantee) throws IOException {
        Path parent = Files.createDirectories(Path.of("build", "ntail-check-state"));
        Path stateDir = Files.createTempDirectory(parent, "streams-");
        stateDirs.add(stateDir);
        Properties props = KafkaProps.copy(base);
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, appId);
        props.put(StreamsConfig.STATE_DIR_CONFIG, stateDir.toString());
        props.put(StreamsConfig.PROCESSING_GUARANTEE_CONFIG, guarantee);
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        props.put(StreamsConfig.STATESTORE_CACHE_MAX_BYTES_CONFIG, 0);
        props.put(StreamsConfig.COMMIT_INTERVAL_MS_CONFIG, 1000);
        props.put(StreamsConfig.NUM_STREAM_THREADS_CONFIG, 1);
        props.put(StreamsConfig.consumerPrefix(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG), "earliest");
        props.put("processing.exception.handler.global.enabled", "true");
        return props;
    }

    private Topology topology() {
        StreamsBuilder builder = new StreamsBuilder();
        builder.stream(topicA, Consumed.with(Serdes.String(), Serdes.String()))
                .groupByKey()
                .count(Materialized.<String, Long, KeyValueStore<Bytes, byte[]>>as(STORE));
        return builder.build();
    }

    private KafkaStreams startStreams(Properties props) throws Exception {
        AtomicReference<Throwable> error = new AtomicReference<>();
        KafkaStreams streams = new KafkaStreams(topology(), props);
        streams.setUncaughtExceptionHandler(e -> {
            error.set(e);
            return StreamThreadExceptionResponse.SHUTDOWN_CLIENT;
        });
        streams.start();
        long deadline = System.currentTimeMillis() + 90_000;
        while (streams.state() != KafkaStreams.State.RUNNING) {
            if (error.get() != null) {
                streams.close(Duration.ofSeconds(10));
                throw new IllegalStateException("Streams failed: " + describe(error.get()), error.get());
            }
            if (streams.state() == KafkaStreams.State.ERROR || streams.state() == KafkaStreams.State.NOT_RUNNING
                    || System.currentTimeMillis() > deadline) {
                KafkaStreams.State state = streams.state();
                streams.close(Duration.ofSeconds(10));
                throw new IllegalStateException("Streams did not reach RUNNING, state: " + state);
            }
            Thread.sleep(200);
        }
        return streams;
    }

    @SuppressWarnings("deprecation")
    private static void closeAndLeave(KafkaStreams streams) {
        streams.close(new KafkaStreams.CloseOptions().leaveGroup(true).timeout(Duration.ofSeconds(30)));
    }

    private Map<String, Long> awaitCounts(KafkaStreams streams, Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        Map<String, Long> counts = Map.of();
        while (System.currentTimeMillis() < deadline) {
            try {
                ReadOnlyKeyValueStore<String, Long> store = streams.store(
                        StoreQueryParameters.fromNameAndType(STORE, QueryableStoreTypes.keyValueStore()));
                Map<String, Long> current = new TreeMap<>();
                try (var it = store.all()) {
                    it.forEachRemaining(kv -> current.put(kv.key, kv.value));
                }
                counts = current;
                if (counts.equals(expectedCounts)) {
                    return counts;
                }
            } catch (RuntimeException ignored) {
            }
            Thread.sleep(300);
        }
        return counts;
    }

    private static List<ConsumerRecord<String, String>> pollUntil(KafkaConsumer<String, String> consumer, int count,
                                                                  Duration timeout) {
        List<ConsumerRecord<String, String>> records = new ArrayList<>();
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (records.size() < count && System.currentTimeMillis() < deadline) {
            consumer.poll(Duration.ofMillis(500)).forEach(records::add);
        }
        return records;
    }

    private List<String> readAll(String topic, String isolation, int expected) {
        TopicPartition tp = new TopicPartition(topic, 0);
        List<String> values = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = consumer(null, isolation, Map.of())) {
            consumer.assign(List.of(tp));
            consumer.seekToBeginning(List.of(tp));
            long deadline = System.currentTimeMillis() + 15_000;
            while (System.currentTimeMillis() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> values.add(r.value()));
                if (values.size() >= expected) {
                    long extra = System.currentTimeMillis() + 2_000;
                    while (System.currentTimeMillis() < extra) {
                        consumer.poll(Duration.ofMillis(500)).forEach(r -> values.add(r.value()));
                    }
                    break;
                }
            }
        }
        return values;
    }

    private List<ConsumerRecord<String, String>> readAllRecords(String topic) {
        TopicPartition tp = new TopicPartition(topic, 0);
        List<ConsumerRecord<String, String>> records = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = consumer(null, "read_uncommitted", Map.of())) {
            consumer.assign(List.of(tp));
            consumer.seekToBeginning(List.of(tp));
            long end = consumer.endOffsets(List.of(tp)).get(tp);
            long deadline = System.currentTimeMillis() + 30_000;
            while (consumer.position(tp) < end && System.currentTimeMillis() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(records::add);
            }
        }
        return records;
    }

    private static boolean isOrderedPerKey(List<ConsumerRecord<String, String>> records, String valuePrefix) {
        Map<String, Integer> last = new HashMap<>();
        for (ConsumerRecord<String, String> record : records) {
            int index = Integer.parseInt(record.value().substring(valuePrefix.length()));
            Integer previous = last.put(record.key(), index);
            if (previous != null && previous >= index) {
                return false;
            }
        }
        return true;
    }

    private long committedOffset(String group, TopicPartition tp) throws Exception {
        OffsetAndMetadata offset = admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata()
                .get(TIMEOUT_SEC, TimeUnit.SECONDS).get(tp);
        return offset == null ? -1 : offset.offset();
    }

    private String configString(String topic, String... keys) throws Exception {
        ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, topic);
        Config config = admin.describeConfigs(List.of(resource)).all().get(TIMEOUT_SEC, TimeUnit.SECONDS).get(resource);
        return Stream.of(keys).map(key -> {
            ConfigEntry entry = config.get(key);
            return key + "=" + (entry == null ? "—" : entry.value());
        }).collect(Collectors.joining(", "));
    }

    private Outcome step(String name, Check check) {
        System.out.print("• " + name + " … ");
        System.out.flush();
        long start = System.currentTimeMillis();
        Outcome outcome;
        try {
            outcome = check.run();
        } catch (Exception e) {
            outcome = fail(describe(e));
        }
        long millis = System.currentTimeMillis() - start;
        results.add(new Result(name, outcome.status(), outcome.details(), millis));
        System.out.println(outcome.status().label + " (" + millis + " ms)");
        return outcome;
    }

    private void printReport() {
        System.out.println();
        System.out.println("| # | Check | Result | Details |");
        System.out.println("|---|---|---|---|");
        for (int i = 0; i < results.size(); i++) {
            Result r = results.get(i);
            System.out.printf("| %d | %s | %s | %s |%n", i + 1, r.name(), r.status().label,
                    r.details().replace("|", "\\|"));
        }
        Map<Status, Long> totals = results.stream()
                .collect(Collectors.groupingBy(Result::status, () -> new java.util.EnumMap<>(Status.class),
                        Collectors.counting()));
        System.out.println();
        System.out.println("Total: " + totals.entrySet().stream()
                .map(e -> e.getKey().label + " " + e.getValue()).collect(Collectors.joining(", ")));
    }

    private void deleteStateDirs() {
        for (Path dir : stateDirs) {
            try (Stream<Path> paths = Files.walk(dir)) {
                paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
    }

    static String describe(Throwable e) {
        Throwable t = e;
        while ((t instanceof ExecutionException || t instanceof CompletionException) && t.getCause() != null) {
            t = t.getCause();
        }
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        while (t != null && depth < 3) {
            if (depth > 0) {
                sb.append(" ← ");
            }
            sb.append(t.getClass().getSimpleName());
            if (t.getMessage() != null) {
                sb.append(": ").append(t.getMessage().replace('\n', ' '));
            }
            t = t.getCause() == t ? null : t.getCause();
            depth++;
        }
        return sb.toString();
    }

    private static Outcome ok(String details) {
        return new Outcome(Status.OK, details);
    }

    private static Outcome warn(String details) {
        return new Outcome(Status.WARN, details);
    }

    private static Outcome fail(String details) {
        return new Outcome(Status.FAIL, details);
    }

    private static Outcome skip(String details) {
        return new Outcome(Status.SKIP, details);
    }
}
