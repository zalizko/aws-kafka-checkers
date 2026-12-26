package checkers.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public record Move(List<Square> path, boolean capture) {

    public Move {
        path = List.copyOf(path);
        if (path.size() < 2) {
            throw new IllegalArgumentException("A move needs at least two squares: " + path);
        }
        if (!capture && path.size() != 2) {
            throw new IllegalArgumentException("A simple move has exactly two squares: " + path);
        }
    }

    public static Move parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("Not a move: null");
        }
        boolean capture = text.indexOf(':') >= 0;
        try {
            List<Square> path = new ArrayList<>();
            for (String square : text.strip().split(capture ? ":" : "-", -1)) {
                path.add(Square.parse(square.strip()));
            }
            return new Move(path, capture);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Not a move: " + text, e);
        }
    }

    public Square from() {
        return path.getFirst();
    }

    public Square to() {
        return path.getLast();
    }

    @Override
    public String toString() {
        return path.stream().map(Square::toString).collect(Collectors.joining(capture ? ":" : "-"));
    }
}
