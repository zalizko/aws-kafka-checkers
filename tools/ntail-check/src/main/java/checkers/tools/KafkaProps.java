package checkers.tools;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

final class KafkaProps {

    static final String DEFAULT_FILE = "kafka-client.properties";

    private KafkaProps() {
    }

    static Properties load(String file) throws IOException {
        Path path = Path.of(file);
        if (!Files.exists(path)) {
            throw new IOException("Kafka properties file not found: " + path.toAbsolutePath());
        }
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        if (props.getProperty("bootstrap.servers") == null) {
            throw new IOException("No bootstrap.servers in " + path);
        }
        return props;
    }

    static Properties copy(Properties base) {
        Properties props = new Properties();
        props.putAll(base);
        return props;
    }
}
