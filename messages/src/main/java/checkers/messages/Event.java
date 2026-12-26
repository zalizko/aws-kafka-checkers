package checkers.messages;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import static checkers.messages.Fields.require;
import static checkers.messages.Fields.requireText;

@JsonTypeInfo(use = JsonTypeInfo.Id.SIMPLE_NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(Event.GameCreated.class),
        @JsonSubTypes.Type(Event.PlayerJoined.class),
        @JsonSubTypes.Type(Event.MoveMade.class),
        @JsonSubTypes.Type(Event.GameFinished.class),
        @JsonSubTypes.Type(Event.CommandRejected.class),
        @JsonSubTypes.Type(Event.DrawOffered.class),
        @JsonSubTypes.Type(Event.DrawDeclined.class),
})
public sealed interface Event {

    String gameId();

    String commandId();

    record GameCreated(String gameId, String commandId, String playerId, String playerName) implements Event {
        public GameCreated {
            requireText(gameId, "gameId");
            requireText(commandId, "commandId");
            requireText(playerId, "playerId");
            requireText(playerName, "playerName");
        }
    }

    record PlayerJoined(String gameId, String commandId, String playerId, String playerName) implements Event {
        public PlayerJoined {
            requireText(gameId, "gameId");
            requireText(commandId, "commandId");
            requireText(playerId, "playerId");
            requireText(playerName, "playerName");
        }
    }

    record MoveMade(String gameId, String commandId, String playerId, String move, int moveNumber) implements Event {
        public MoveMade {
            requireText(gameId, "gameId");
            requireText(commandId, "commandId");
            requireText(playerId, "playerId");
            requireText(move, "move");
        }
    }

    record GameFinished(String gameId, String commandId, Side winner, FinishReason reason) implements Event {
        public GameFinished {
            requireText(gameId, "gameId");
            requireText(commandId, "commandId");
            require(reason, "reason");
        }
    }

    record CommandRejected(String gameId, String commandId, String playerId, RejectionReason reason, String message)
            implements Event {
        public CommandRejected {
            requireText(gameId, "gameId");
            requireText(commandId, "commandId");
            requireText(playerId, "playerId");
            require(reason, "reason");
        }
    }

    record DrawOffered(String gameId, String commandId, String playerId) implements Event {
        public DrawOffered {
            requireText(gameId, "gameId");
            requireText(commandId, "commandId");
            requireText(playerId, "playerId");
        }
    }

    record DrawDeclined(String gameId, String commandId, String playerId) implements Event {
        public DrawDeclined {
            requireText(gameId, "gameId");
            requireText(commandId, "commandId");
            requireText(playerId, "playerId");
        }
    }
}
