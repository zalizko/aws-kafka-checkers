package checkers.infra;

import software.amazon.awscdk.App;
import software.amazon.awscdk.Environment;
import software.amazon.awscdk.StackProps;

import java.nio.file.Files;
import java.nio.file.Path;

public final class InfraApp {

    static final String REGION = "eu-north-1";

    private InfraApp() {
    }

    public static void main(String[] args) {
        App app = new App();
        CheckersStack.Settings settings = new CheckersStack.Settings(
                required(app, "serverAmi"),
                required(app, "githubRepo"),
                required(app, "alertEmail"),
                frontendDist(app));
        new CheckersStack(app, "CheckersStack", StackProps.builder()
                .env(Environment.builder().region(REGION).build())
                .description("Checkers on Kafka: game server, frontend and CI/CD")
                .build(), settings);
        app.synth();
    }

    private static String required(App app, String key) {
        Object value = app.getNode().tryGetContext(key);
        if (value == null || value.toString().isBlank()) {
            throw new IllegalArgumentException("Missing CDK context value '" + key + "': pass -c " + key + "=...");
        }
        return value.toString();
    }

    private static String frontendDist(App app) {
        Object value = app.getNode().tryGetContext("frontendDist");
        Path dist = Path.of(value == null ? "../frontend/dist" : value.toString());
        if (!Files.isRegularFile(dist.resolve("index.html"))) {
            throw new IllegalStateException("No frontend build in " + dist.toAbsolutePath().normalize()
                    + ": run ./gradlew :frontend:assemble first");
        }
        return dist.toString();
    }
}
