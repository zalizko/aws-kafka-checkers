package checkers.gateway;

import checkers.messages.MessageSerdes;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableConfigurationProperties({KafkaSettings.class, GatewaySettings.class, MetricsSettings.class})
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }

    @Bean
    MessageSerdes messageSerdes(KafkaSettings kafka) {
        return kafka.serdes();
    }
}
