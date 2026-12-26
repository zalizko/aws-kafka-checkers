package checkers.messages;

public final class Topics {

    public static final String COMMANDS = "game-commands";
    public static final String EVENTS = "game-events";
    public static final String STATE = "game-state";
    public static final String COMMANDS_DLQ = "game-commands-dlq";

    private Topics() {
    }
}
