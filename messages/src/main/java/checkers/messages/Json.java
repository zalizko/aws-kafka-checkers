package checkers.messages;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

public final class Json {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .changeDefaultPropertyInclusion(inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
            .build();

    private Json() {
    }

    public static byte[] write(Command command) {
        return MAPPER.writerFor(Command.class).writeValueAsBytes(command);
    }

    public static byte[] write(Event event) {
        return MAPPER.writerFor(Event.class).writeValueAsBytes(event);
    }

    public static byte[] write(GameState state) {
        return MAPPER.writeValueAsBytes(state);
    }

    public static Command readCommand(byte[] json) {
        return read(json, Command.class);
    }

    public static Event readEvent(byte[] json) {
        return read(json, Event.class);
    }

    public static GameState readState(byte[] json) {
        return read(json, GameState.class);
    }

    private static <T> T read(byte[] json, Class<T> type) {
        if (json == null) {
            throw new InvalidMessageException("Empty " + type.getSimpleName(), null);
        }
        try {
            return MAPPER.readValue(json, type);
        } catch (JacksonException e) {
            throw new InvalidMessageException("Invalid " + type.getSimpleName() + ": " + e.getOriginalMessage(), e);
        }
    }
}
