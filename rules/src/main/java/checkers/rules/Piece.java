package checkers.rules;

public enum Piece {
    WHITE_MAN(Color.WHITE, false, 'w'),
    WHITE_KING(Color.WHITE, true, 'W'),
    BLACK_MAN(Color.BLACK, false, 'b'),
    BLACK_KING(Color.BLACK, true, 'B');

    private final Color color;
    private final boolean isKing;
    private final char symbol;

    Piece(Color color, boolean isKing, char symbol) {
        this.color = color;
        this.isKing = isKing;
        this.symbol = symbol;
    }

    public static Piece man(Color color) {
        return color == Color.WHITE ? WHITE_MAN : BLACK_MAN;
    }

    public static Piece king(Color color) {
        return color == Color.WHITE ? WHITE_KING : BLACK_KING;
    }

    public Color color() {
        return color;
    }

    public boolean isKing() {
        return isKing;
    }

    public Piece promoted() {
        return king(color);
    }

    char symbol() {
        return symbol;
    }
}
