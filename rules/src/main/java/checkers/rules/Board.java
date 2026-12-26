package checkers.rules;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class Board {

    private final Piece[] squares;

    private Board(Piece[] squares) {
        this.squares = squares;
    }

    public static Board empty() {
        return new Board(new Piece[64]);
    }

    public static Board initial() {
        Piece[] squares = new Piece[64];
        for (int rank = 0; rank < 8; rank++) {
            for (int file = 0; file < 8; file++) {
                Square square = new Square(file, rank);
                if (square.isDark() && rank <= 2) {
                    squares[square.index()] = Piece.WHITE_MAN;
                } else if (square.isDark() && rank >= 5) {
                    squares[square.index()] = Piece.BLACK_MAN;
                }
            }
        }
        return new Board(squares);
    }

    public Optional<Piece> pieceAt(Square square) {
        return Optional.ofNullable(get(square));
    }

    public Board with(Square square, Piece piece) {
        Objects.requireNonNull(piece, "piece");
        if (!square.isDark()) {
            throw new IllegalArgumentException("Pieces stand on dark squares only, not on " + square);
        }
        Piece[] copy = squares.clone();
        copy[square.index()] = piece;
        return new Board(copy);
    }

    public Board without(Square square) {
        Piece[] copy = squares.clone();
        copy[square.index()] = null;
        return new Board(copy);
    }

    public Map<Square, Piece> pieces() {
        Map<Square, Piece> pieces = new LinkedHashMap<>();
        for (int i = 0; i < squares.length; i++) {
            if (squares[i] != null) {
                pieces.put(new Square(i % 8, i / 8), squares[i]);
            }
        }
        return Collections.unmodifiableMap(pieces);
    }

    Piece get(Square square) {
        return squares[square.index()];
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Board board && Arrays.equals(squares, board.squares);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(squares);
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        for (int rank = 7; rank >= 0; rank--) {
            text.append(rank + 1);
            for (int file = 0; file < 8; file++) {
                Piece piece = squares[rank * 8 + file];
                text.append(' ').append(piece == null ? '.' : piece.symbol());
            }
            text.append('\n');
        }
        return text.append("  a b c d e f g h").toString();
    }
}
