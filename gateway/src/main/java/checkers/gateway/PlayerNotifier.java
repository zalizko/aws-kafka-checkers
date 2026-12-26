package checkers.gateway;

import checkers.messages.GameState;
import checkers.messages.Side;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Component
class PlayerNotifier {

    static final String GAMES = "/queue/games";
    static final String ERRORS = "/queue/errors";

    private final SimpMessagingTemplate messaging;

    PlayerNotifier(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    void sendGame(GameState state) {
        messaging.convertAndSendToUser(state.white().playerId(), GAMES, GameView.of(state, Side.WHITE));
        if (state.black() != null) {
            messaging.convertAndSendToUser(state.black().playerId(), GAMES, GameView.of(state, Side.BLACK));
        }
    }

    void sendError(String playerId, ErrorView error) {
        messaging.convertAndSendToUser(playerId, ERRORS, error);
    }
}
