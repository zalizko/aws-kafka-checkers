package checkers.gameservice;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties("checkers.game")
record GameSettings(@DefaultValue("2m") Duration moveTime) {
}
