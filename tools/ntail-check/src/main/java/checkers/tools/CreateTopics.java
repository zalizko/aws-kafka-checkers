package checkers.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;

public final class CreateTopics {

    static final int PARTITIONS = 3;

    record TopicSpec(String name, Map<String, String> configs) {
        String cleanupPolicy() {
            return configs.getOrDefault(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE);
        }
    }

    static final List<TopicSpec> TOPICS = List.of(
            new TopicSpec("game-commands", Map.of()),
            new TopicSpec("game-events", Map.of()),
            new TopicSpec("game-state", Map.of(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_COMPACT)),
            new TopicSpec("game-commands-dlq", Map.of()));

    private CreateTopics() {
    }

    public static void main(String[] args) throws Exception {
        String file = args.length > 0 ? args[0] : KafkaProps.DEFAULT_FILE;
        Properties props = KafkaProps.copy(KafkaProps.load(file));
        props.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, "60000");

        System.out.println("Cluster: " + props.getProperty("bootstrap.servers"));
        try (Admin admin = Admin.create(props)) {
            Set<String> existing = admin.listTopics().names().get(60, TimeUnit.SECONDS);

            List<NewTopic> toCreate = new ArrayList<>();
            for (TopicSpec spec : TOPICS) {
                if (existing.contains(spec.name())) {
                    verify(admin, spec);
                } else {
                    toCreate.add(new NewTopic(spec.name(), Optional.of(PARTITIONS), Optional.empty())
                            .configs(spec.configs()));
                }
            }

            if (!toCreate.isEmpty()) {
                admin.createTopics(toCreate).all().get(60, TimeUnit.SECONDS);
                for (NewTopic topic : toCreate) {
                    System.out.printf("  created  %-20s partitions: %d, cleanup.policy: %s%n", topic.name(),
                            PARTITIONS, topic.configs().getOrDefault(TopicConfig.CLEANUP_POLICY_CONFIG, "delete"));
                }
            }
        }
    }

    private static void verify(Admin admin, TopicSpec spec) throws Exception {
        TopicDescription description = admin.describeTopics(List.of(spec.name()))
                .allTopicNames().get(60, TimeUnit.SECONDS).get(spec.name());
        ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, spec.name());
        Config config = admin.describeConfigs(List.of(resource)).all().get(60, TimeUnit.SECONDS).get(resource);
        ConfigEntry cleanup = config.get(TopicConfig.CLEANUP_POLICY_CONFIG);
        String cleanupPolicy = cleanup == null ? "?" : cleanup.value();
        int partitions = description.partitions().size();

        List<String> problems = new ArrayList<>();
        if (partitions != PARTITIONS) {
            problems.add("expected partitions: " + PARTITIONS);
        }
        if (!spec.cleanupPolicy().equals(cleanupPolicy)) {
            problems.add("expected cleanup.policy: " + spec.cleanupPolicy());
        }
        System.out.printf("  exists   %-20s partitions: %d, cleanup.policy: %s%s%n", spec.name(), partitions,
                cleanupPolicy, problems.isEmpty() ? "" : "  WARNING: " + String.join(", ", problems));
    }
}
