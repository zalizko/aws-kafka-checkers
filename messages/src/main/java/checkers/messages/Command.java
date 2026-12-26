package checkers.messages;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import static checkers.messages.Fields.requireText;

@JsonTypeInfo(use = JsonTypeInfo.Id.SIMPLE_NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(Command.CreateGame.class),
        @JsonSubTypes.Type(Command.JoinGame.class),
        @JsonSubTypes.Type(Command.MakeMove.class),
        @JsonSubTypes.Type(Command.Resign.class),
        @JsonSubTypes.Type(Command.OfferDraw.class),
        @JsonSubTypes.Type(Command.AcceptDraw.class),
        @JsonSubTypes.Type(Command.DeclineDraw.class),
})
public sealed interface Command {

    String commandId();

    String gameId();

    String playerId();

    record CreateGame(String commandId, String gameId, String playerId, String playerName) implements Command {
        public CreateGame {
            requireText(commandId, "commandId");
            requireText(gameId, "gameId");
            requireText(playerId, "playerId");
            requireText(playerName, "playerName");
        }
    }

    record JoinGame(String commandId, String gameId, String playerId, String playerName) implements Command {
        public JoinGame {
            requireText(commandId, "commandId");
            requireText(gameId, "gameId");
            requireText(playerId, "playerId");
            requireText(playerName, "playerName");
        }
    }

    record MakeMove(String commandId, String gameId, String playerId, String move) implements Command {
        public MakeMove {
            requireText(commandId, "commandId");
            requireText(gameId, "gameId");
            requireText(playerId, "playerId");
            requireText(move, "move");
        }
    }

    record Resign(String commandId, String gameId, String playerId) implements Command {
        public Resign {
            requireText(commandId, "commandId");
            requireText(gameId, "gameId");
            requireText(playerId, "playerId");
        }
    }

    record OfferDraw(String commandId, String gameId, String playerId) implements Command {
        public OfferDraw {
            requireText(commandId, "commandId");
            requireText(gameId, "gameId");
            requireText(playerId, "playerId");
        }
    }

    record AcceptDraw(String commandId, String gameId, String playerId) implements Command {
        public AcceptDraw {
            requireText(commandId, "commandId");
            requireText(gameId, "gameId");
            requireText(playerId, "playerId");
        }
    }

    record DeclineDraw(String commandId, String gameId, String playerId) implements Command {
        public DeclineDraw {
            requireText(commandId, "commandId");
            requireText(gameId, "gameId");
            requireText(playerId, "playerId");
        }
    }
}
