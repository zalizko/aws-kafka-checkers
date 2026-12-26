package checkers.gameservice;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties("checkers.metrics")
record MetricsSettings(boolean cloudwatch, @DefaultValue("1m") Duration interval) {
}
