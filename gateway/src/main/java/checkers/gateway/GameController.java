package checkers.gateway;

import checkers.messages.Command;
import checkers.messages.GameIds;
import checkers.messages.GameState;
import checkers.messages.Side;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SubscribeMapping;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@Controller
class GameController {

    static final int MAX_NAME_LENGTH = 30;

    private final CommandSender commands;
    private final PlayerNotifier notifier;
    private final GameStore store;

    GameController(CommandSender commands, PlayerNotifier notifier, GameStore store) {
        this.commands = commands;
        this.notifier = notifier;
        this.store = store;
    }

    @SubscribeMapping("/games")
    List<GameView> games(Principal player) {
        return store.gamesOf(player.getName()).stream()
                .map(state -> GameView.of(state, sideOf(state, player.getName())))
                .toList();
    }

    @MessageMapping("/games/create")
    void create(Requests.CreateGame request, Principal player) {
        String name = validName(request.playerName(), null, player);
        if (name != null) {
            commands.send(new Command.CreateGame(newId(), GameIds.random(), player.getName(), name));
        }
    }

    @MessageMapping("/games/{gameId}/join")
    void join(@DestinationVariable String gameId, Requests.JoinGame request, Principal player) {
        if (!GameIds.isValid(gameId)) {
            invalid(player, gameId, "Game ID must be 6 characters such as K7F2QX");
            return;
        }
        String name = validName(request.playerName(), gameId, player);
        if (name != null) {
            commands.send(new Command.JoinGame(newId(), gameId, player.getName(), name));
        }
    }

    @MessageMapping("/games/{gameId}/move")
    void move(@DestinationVariable String gameId, Requests.MakeMove request, Principal player) {
        String move = request.move() == null ? "" : request.move().strip();
        if (!GameIds.isValid(gameId) || move.isEmpty() || move.length() > 64) {
            invalid(player, gameId, "A move looks like c3-d4 or c3:e5:g3");
            return;
        }
        commands.send(new Command.MakeMove(newId(), gameId, player.getName(), move));
    }

    @MessageMapping("/games/{gameId}/resign")
    void resign(@DestinationVariable String gameId, Principal player) {
        if (!GameIds.isValid(gameId)) {
            invalid(player, gameId, "Unknown game ID");
            return;
        }
        commands.send(new Command.Resign(newId(), gameId, player.getName()));
    }

    @MessageMapping("/games/{gameId}/draw/{action}")
    void draw(@DestinationVariable String gameId, @DestinationVariable String action, Principal player) {
        if (!GameIds.isValid(gameId)) {
            invalid(player, gameId, "Unknown game ID");
            return;
        }
        String playerId = player.getName();
        switch (action) {
            case "offer" -> commands.send(new Command.OfferDraw(newId(), gameId, playerId));
            case "accept" -> commands.send(new Command.AcceptDraw(newId(), gameId, playerId));
            case "decline" -> commands.send(new Command.DeclineDraw(newId(), gameId, playerId));
            default -> invalid(player, gameId, "A draw can be offered, accepted or declined");
        }
    }

    private String validName(String name, String gameId, Principal player) {
        String stripped = name == null ? "" : name.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_NAME_LENGTH) {
            invalid(player, gameId, "Name must have 1 to " + MAX_NAME_LENGTH + " characters");
            return null;
        }
        return stripped;
    }

    private void invalid(Principal player, String gameId, String message) {
        notifier.sendError(player.getName(), new ErrorView(gameId, "INVALID_REQUEST", message));
    }

    private static Side sideOf(GameState state, String playerId) {
        return state.white().playerId().equals(playerId) ? Side.WHITE : Side.BLACK;
    }

    private static String newId() {
        return UUID.randomUUID().toString();
    }
}
