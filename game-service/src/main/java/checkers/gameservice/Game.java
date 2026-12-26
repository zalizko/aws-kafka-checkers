package checkers.gameservice;

import checkers.messages.FinishReason;
import checkers.messages.GameState;
import checkers.messages.GameState.Player;
import checkers.messages.GameStatus;
import checkers.messages.Side;
import checkers.rules.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

record Game(String gameId, Player white, Player black, GameStatus status, Position position, int moveNumber,
            String lastMove, Color winner, FinishReason finishReason, Long turnDeadline, Color drawOfferedBy,
            DrawCounters drawCounters) {

    static Game created(String gameId, Player white) {
        Position start = Position.initial();
        return new Game(gameId, white, null, GameStatus.WAITING_FOR_OPPONENT, start, 0, null, null, null, null, null,
                DrawCounters.start(start));
    }

    Game joined(Player black, long deadline) {
        return new Game(gameId, white, black, GameStatus.IN_PROGRESS, position, moveNumber, lastMove, winner,
                finishReason, deadline, drawOfferedBy, drawCounters);
    }

    Game moved(Move move, Position next, String notation, long deadline) {
        Color openOffer = drawOfferedBy == position.turn() ? drawOfferedBy : null;
        return new Game(gameId, white, black, status, next, moveNumber + 1, notation, winner, finishReason, deadline,
                openOffer, drawCounters.after(position, move, next));
    }

    Game withDrawOffer(Color side) {
        return new Game(gameId, white, black, status, position, moveNumber, lastMove, winner, finishReason,
                turnDeadline, side, drawCounters);
    }

    Game finished(Color winner, FinishReason reason) {
        return new Game(gameId, white, black, GameStatus.FINISHED, position, moveNumber, lastMove, winner, reason,
                null, null, drawCounters);
    }

    Color colorOf(String playerId) {
        if (white.playerId().equals(playerId)) {
            return Color.WHITE;
        }
        return black != null && black.playerId().equals(playerId) ? Color.BLACK : null;
    }

    GameState toState() {
        Map<String, String> board = new LinkedHashMap<>();
        position.board().pieces().forEach((square, piece) -> board.put(square.toString(), piece.name()));
        List<String> legalMoves = status == GameStatus.IN_PROGRESS
                ? position.legalMoves().stream().map(Move::toString).toList()
                : List.of();
        return new GameState(gameId, status, white, black, board, side(position.turn()), legalMoves, moveNumber,
                lastMove, side(winner), finishReason, turnDeadline, side(drawOfferedBy),
                new GameState.DrawCounters(drawCounters.positions(), drawCounters.kingMoves(),
                        drawCounters.threeKingsMoves()));
    }

    static Game fromState(GameState state) {
        Board board = Board.empty();
        for (Map.Entry<String, String> entry : state.board().entrySet()) {
            board = board.with(Square.parse(entry.getKey()), Piece.valueOf(entry.getValue()));
        }
        Position position = new Position(board, color(state.turn()));
        GameState.DrawCounters counters = state.drawCounters();
        DrawCounters drawCounters = counters == null
                ? DrawCounters.start(position)
                : new DrawCounters(counters.positions(), counters.kingMoves(), counters.threeKingsMoves());
        return new Game(state.gameId(), state.white(), state.black(), state.status(), position, state.moveNumber(),
                state.lastMove(), color(state.winner()), state.finishReason(), state.turnDeadline(),
                color(state.drawOfferedBy()), drawCounters);
    }

    private static Side side(Color color) {
        return color == null ? null : Side.valueOf(color.name());
    }

    private static Color color(Side side) {
        return side == null ? null : Color.valueOf(side.name());
    }
}
