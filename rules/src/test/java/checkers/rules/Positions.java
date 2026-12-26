package checkers.rules;

import java.util.Set;
import java.util.stream.Collectors;

final class Positions {

    private Positions() {
    }

    static Position whiteToMove(String white, String black) {
        return new Position(board(white, black), Color.WHITE);
    }

    static Position blackToMove(String white, String black) {
        return new Position(board(white, black), Color.BLACK);
    }

    static Board board(String white, String black) {
        return place(place(Board.empty(), white, Color.WHITE), black, Color.BLACK);
    }

    static Set<String> moves(Position position) {
        return position.legalMoves().stream().map(Move::toString).collect(Collectors.toSet());
    }

    static Position play(Position position, String... moves) {
        for (String move : moves) {
            position = position.play(Move.parse(move));
        }
        return position;
    }

    static Square sq(String name) {
        return Square.parse(name);
    }

    private static Board place(Board board, String squares, Color color) {
        for (String token : squares.strip().split("\\s+")) {
            if (token.isEmpty()) {
                continue;
            }
            boolean king = token.startsWith("K");
            Square square = Square.parse(king ? token.substring(1) : token);
            board = board.with(square, king ? Piece.king(color) : Piece.man(color));
        }
        return board;
    }
}
