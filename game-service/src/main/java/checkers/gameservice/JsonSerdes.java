package checkers.gameservice;

import checkers.messages.GameState;
import checkers.messages.Json;
import org.apache.kafka.common.serialization.Serde;
import org.apache.kafka.common.serialization.Serdes;

final class JsonSerdes {

    static final Serde<GameState> STATE = Serdes.serdeFrom(
            (topic, state) -> state == null ? null : Json.write(state),
            (topic, data) -> data == null ? null : Json.readState(data));

    private JsonSerdes() {
    }
}
