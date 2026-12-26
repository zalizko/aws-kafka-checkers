package checkers.messages;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static checkers.messages.Fields.require;
import static checkers.messages.Fields.requireText;

public record GameState(
        String gameId,
        GameStatus status,
        Player white,
        Player black,
        Map<String, String> board,
        Side turn,
        List<String> legalMoves,
        int moveNumber,
        String lastMove,
        Side winner,
        FinishReason finishReason,
        Long turnDeadline,
        Side drawOfferedBy,
        DrawCounters drawCounters) {

    public GameState {
        requireText(gameId, "gameId");
        require(status, "status");
        require(white, "white");
        require(turn, "turn");
        board = Collections.unmodifiableMap(new TreeMap<>(require(board, "board")));
        legalMoves = legalMoves == null ? List.of() : List.copyOf(legalMoves);
    }

    public record DrawCounters(List<String> positions, int kingMoves, int threeKingsMoves) {
        public DrawCounters {
            positions = positions == null ? List.of() : List.copyOf(positions);
        }
    }

    public record Player(String playerId, String name) {
        public Player {
            requireText(playerId, "playerId");
            requireText(name, "name");
        }
    }
}
