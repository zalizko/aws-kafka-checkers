package checkers.messages;

public final class InvalidMessageException extends RuntimeException {

    InvalidMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
