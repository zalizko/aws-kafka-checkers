package checkers.rules;

public enum Color {
    WHITE, BLACK;

    public Color opponent() {
        return this == WHITE ? BLACK : WHITE;
    }

    int forward() {
        return this == WHITE ? 1 : -1;
    }

    int promotionRank() {
        return this == WHITE ? 7 : 0;
    }
}
