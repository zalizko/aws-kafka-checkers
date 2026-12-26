package checkers.rules;

public record Square(int file, int rank) {

    public Square {
        if (!onBoard(file, rank)) {
            throw new IllegalArgumentException("Square off the board: file " + file + ", rank " + rank);
        }
    }

    public static Square parse(String name) {
        if (name == null || name.length() != 2) {
            throw new IllegalArgumentException("Not a square: " + name);
        }
        int file = Character.toLowerCase(name.charAt(0)) - 'a';
        int rank = name.charAt(1) - '1';
        if (!onBoard(file, rank)) {
            throw new IllegalArgumentException("Not a square: " + name);
        }
        return new Square(file, rank);
    }

    public boolean isDark() {
        return (file + rank) % 2 == 0;
    }

    Square step(int fileDelta, int rankDelta) {
        int nextFile = file + fileDelta;
        int nextRank = rank + rankDelta;
        return onBoard(nextFile, nextRank) ? new Square(nextFile, nextRank) : null;
    }

    int index() {
        return rank * 8 + file;
    }

    @Override
    public String toString() {
        return "" + (char) ('a' + file) + (char) ('1' + rank);
    }

    private static boolean onBoard(int file, int rank) {
        return file >= 0 && file < 8 && rank >= 0 && rank < 8;
    }
}
