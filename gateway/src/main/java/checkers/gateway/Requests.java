package checkers.gateway;

final class Requests {

    private Requests() {
    }

    record CreateGame(String playerName) {
    }

    record JoinGame(String playerName) {
    }

    record MakeMove(String move) {
    }
}
