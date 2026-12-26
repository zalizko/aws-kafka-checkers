package checkers.gameservice;

import checkers.messages.MessageSerdes;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableConfigurationProperties({KafkaSettings.class, GameSettings.class, MetricsSettings.class})
public class GameServiceApplication {

    @Bean
    MessageSerdes messageSerdes(KafkaSettings kafka) {
        return kafka.serdes();
    }

    public static void main(String[] args) {
        SpringApplication.run(GameServiceApplication.class, args);
    }
}
