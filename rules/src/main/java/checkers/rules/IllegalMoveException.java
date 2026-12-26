package checkers.rules;

public final class IllegalMoveException extends RuntimeException {

    public enum Reason {
        GAME_OVER, NO_PIECE, NOT_YOUR_PIECE, CAPTURE_REQUIRED, CAPTURE_INCOMPLETE, ILLEGAL_MOVE
    }

    private final Reason reason;

    IllegalMoveException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
