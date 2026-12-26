package checkers.gateway;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
class PlayerController {

    @PostMapping("/api/players")
    Map<String, String> newPlayer() {
        return Map.of("playerId", UUID.randomUUID().toString());
    }
}
