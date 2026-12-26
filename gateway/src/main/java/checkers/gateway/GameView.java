package checkers.gateway;

import checkers.messages.FinishReason;
import checkers.messages.GameState;
import checkers.messages.GameStatus;
import checkers.messages.Side;

import java.util.List;
import java.util.Map;

record GameView(
        String gameId,
        GameStatus status,
        Side you,
        String whiteName,
        String blackName,
        Map<String, String> board,
        Side turn,
        List<String> legalMoves,
        int moveNumber,
        String lastMove,
        Side winner,
        FinishReason finishReason,
        Long turnMillisLeft,
        Side drawOfferedBy) {

    static GameView of(GameState state, Side you) {
        Long left = state.turnDeadline() == null ? null
                : Math.max(0, state.turnDeadline() - System.currentTimeMillis());
        return new GameView(state.gameId(), state.status(), you, state.white().name(),
                state.black() == null ? null : state.black().name(), state.board(), state.turn(), state.legalMoves(),
                state.moveNumber(), state.lastMove(), state.winner(), state.finishReason(), left,
                state.drawOfferedBy());
    }
}
