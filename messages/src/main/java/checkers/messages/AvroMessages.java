package checkers.messages;

import checkers.messages.Command.AcceptDraw;
import checkers.messages.Command.CreateGame;
import checkers.messages.Command.DeclineDraw;
import checkers.messages.Command.JoinGame;
import checkers.messages.Command.MakeMove;
import checkers.messages.Command.OfferDraw;
import checkers.messages.Command.Resign;
import checkers.messages.Event.CommandRejected;
import checkers.messages.Event.DrawDeclined;
import checkers.messages.Event.DrawOffered;
import checkers.messages.Event.GameCreated;
import checkers.messages.Event.GameFinished;
import checkers.messages.Event.MoveMade;
import checkers.messages.Event.PlayerJoined;
import checkers.messages.GameState.DrawCounters;
import checkers.messages.GameState.Player;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class AvroMessages {

    public static final Schema COMMAND = load("game-commands.avsc");
    public static final Schema EVENT = load("game-events.avsc");
    public static final Schema STATE = load("game-state.avsc");

    private AvroMessages() {
    }

    public static GenericRecord toRecord(Command command) {
        GenericRecord inner = newBranch(COMMAND, "command", command.getClass().getSimpleName());
        inner.put("commandId", command.commandId());
        inner.put("gameId", command.gameId());
        inner.put("playerId", command.playerId());
        switch (command) {
            case CreateGame c -> inner.put("playerName", c.playerName());
            case JoinGame c -> inner.put("playerName", c.playerName());
            case MakeMove c -> inner.put("move", c.move());
            case Resign c -> {
            }
            case OfferDraw c -> {
            }
            case AcceptDraw c -> {
            }
            case DeclineDraw c -> {
            }
        }
        GenericRecord record = new GenericData.Record(COMMAND);
        record.put("command", inner);
        return record;
    }

    public static Command toCommand(GenericRecord record) {
        try {
            GenericRecord c = (GenericRecord) record.get("command");
            return switch (c.getSchema().getName()) {
                case "CreateGame" -> new CreateGame(text(c, "commandId"), text(c, "gameId"), text(c, "playerId"),
                        text(c, "playerName"));
                case "JoinGame" -> new JoinGame(text(c, "commandId"), text(c, "gameId"), text(c, "playerId"),
                        text(c, "playerName"));
                case "MakeMove" -> new MakeMove(text(c, "commandId"), text(c, "gameId"), text(c, "playerId"),
                        text(c, "move"));
                case "Resign" -> new Resign(text(c, "commandId"), text(c, "gameId"), text(c, "playerId"));
                case "OfferDraw" -> new OfferDraw(text(c, "commandId"), text(c, "gameId"), text(c, "playerId"));
                case "AcceptDraw" -> new AcceptDraw(text(c, "commandId"), text(c, "gameId"), text(c, "playerId"));
                case "DeclineDraw" -> new DeclineDraw(text(c, "commandId"), text(c, "gameId"), text(c, "playerId"));
                default -> throw new InvalidMessageException("Unknown command " + c.getSchema().getName(), null);
            };
        } catch (RuntimeException e) {
            throw invalid("Command", e);
        }
    }

    public static GenericRecord toRecord(Event event) {
        GenericRecord inner = newBranch(EVENT, "event", event.getClass().getSimpleName());
        inner.put("gameId", event.gameId());
        inner.put("commandId", event.commandId());
        switch (event) {
            case GameCreated e -> {
                inner.put("playerId", e.playerId());
                inner.put("playerName", e.playerName());
            }
            case PlayerJoined e -> {
                inner.put("playerId", e.playerId());
                inner.put("playerName", e.playerName());
            }
            case MoveMade e -> {
                inner.put("playerId", e.playerId());
                inner.put("move", e.move());
                inner.put("moveNumber", e.moveNumber());
            }
            case GameFinished e -> {
                inner.put("winner", symbol(inner, "winner", e.winner()));
                inner.put("reason", symbol(inner, "reason", e.reason()));
            }
            case CommandRejected e -> {
                inner.put("playerId", e.playerId());
                inner.put("reason", symbol(inner, "reason", e.reason()));
                inner.put("message", e.message());
            }
            case DrawOffered e -> inner.put("playerId", e.playerId());
            case DrawDeclined e -> inner.put("playerId", e.playerId());
        }
        GenericRecord record = new GenericData.Record(EVENT);
        record.put("event", inner);
        return record;
    }

    public static Event toEvent(GenericRecord record) {
        try {
            GenericRecord e = (GenericRecord) record.get("event");
            return switch (e.getSchema().getName()) {
                case "GameCreated" -> new GameCreated(text(e, "gameId"), text(e, "commandId"), text(e, "playerId"),
                        text(e, "playerName"));
                case "PlayerJoined" -> new PlayerJoined(text(e, "gameId"), text(e, "commandId"), text(e, "playerId"),
                        text(e, "playerName"));
                case "MoveMade" -> new MoveMade(text(e, "gameId"), text(e, "commandId"), text(e, "playerId"),
                        text(e, "move"), (Integer) e.get("moveNumber"));
                case "GameFinished" -> new GameFinished(text(e, "gameId"), text(e, "commandId"),
                        enumOf(Side.class, e, "winner"), enumOf(FinishReason.class, e, "reason"));
                case "CommandRejected" -> new CommandRejected(text(e, "gameId"), text(e, "commandId"),
                        text(e, "playerId"), enumOf(RejectionReason.class, e, "reason"), text(e, "message"));
                case "DrawOffered" -> new DrawOffered(text(e, "gameId"), text(e, "commandId"), text(e, "playerId"));
                case "DrawDeclined" -> new DrawDeclined(text(e, "gameId"), text(e, "commandId"), text(e, "playerId"));
                default -> throw new InvalidMessageException("Unknown event " + e.getSchema().getName(), null);
            };
        } catch (RuntimeException e) {
            throw invalid("Event", e);
        }
    }

    public static GenericRecord toRecord(GameState state) {
        GenericRecord record = new GenericData.Record(STATE);
        record.put("gameId", state.gameId());
        record.put("status", symbol(record, "status", state.status()));
        record.put("white", player(state.white()));
        record.put("black", state.black() == null ? null : player(state.black()));
        record.put("board", new HashMap<>(state.board()));
        record.put("turn", symbol(record, "turn", state.turn()));
        record.put("legalMoves", state.legalMoves());
        record.put("moveNumber", state.moveNumber());
        record.put("lastMove", state.lastMove());
        record.put("winner", symbol(record, "winner", state.winner()));
        record.put("finishReason", symbol(record, "finishReason", state.finishReason()));
        record.put("turnDeadline", state.turnDeadline());
        record.put("drawOfferedBy", symbol(record, "drawOfferedBy", state.drawOfferedBy()));
        DrawCounters counters = state.drawCounters();
        if (counters != null) {
            GenericRecord draw = newBranch(STATE, "drawCounters", "DrawCounters");
            draw.put("positions", counters.positions());
            draw.put("kingMoves", counters.kingMoves());
            draw.put("threeKingsMoves", counters.threeKingsMoves());
            record.put("drawCounters", draw);
        }
        return record;
    }

    public static GameState toState(GenericRecord record) {
        try {
            Map<String, String> board = new HashMap<>();
            ((Map<?, ?>) record.get("board")).forEach((square, piece) -> board.put(square.toString(), piece.toString()));
            List<String> legalMoves = ((List<?>) record.get("legalMoves")).stream().map(Object::toString).toList();
            GenericRecord draw = optional(record, "drawCounters");
            DrawCounters counters = draw == null ? null : new DrawCounters(
                    ((List<?>) draw.get("positions")).stream().map(Object::toString).toList(),
                    (Integer) draw.get("kingMoves"), (Integer) draw.get("threeKingsMoves"));
            return new GameState(text(record, "gameId"), enumOf(GameStatus.class, record, "status"),
                    playerOf((GenericRecord) record.get("white")), playerOf(optional(record, "black")), board,
                    enumOf(Side.class, record, "turn"), legalMoves, (Integer) record.get("moveNumber"),
                    text(record, "lastMove"), enumOf(Side.class, record, "winner"),
                    enumOf(FinishReason.class, record, "finishReason"), millis(optional(record, "turnDeadline")),
                    enumOf(Side.class, record, "drawOfferedBy"), counters);
        } catch (RuntimeException e) {
            throw invalid("GameState", e);
        }
    }

    private static GenericRecord player(Player player) {
        GenericRecord record = new GenericData.Record(STATE.getField("white").schema());
        record.put("playerId", player.playerId());
        record.put("name", player.name());
        return record;
    }

    private static Player playerOf(GenericRecord record) {
        return record == null ? null : new Player(text(record, "playerId"), text(record, "name"));
    }

    private static Schema unionBranch(Schema schema, String field, String name) {
        return schema.getField(field).schema().getTypes().stream()
                .filter(type -> type.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No schema for " + name));
    }

    private static GenericRecord newBranch(Schema schema, String field, String name) {
        return new GenericData.Record(unionBranch(schema, field, name));
    }

    private static GenericData.EnumSymbol symbol(GenericRecord record, String field, Enum<?> value) {
        if (value == null) {
            return null;
        }
        Schema schema = record.getSchema().getField(field).schema();
        Schema enumSchema = schema.isUnion()
                ? schema.getTypes().stream().filter(type -> type.getType() == Schema.Type.ENUM).findFirst().orElseThrow()
                : schema;
        return new GenericData.EnumSymbol(enumSchema, value.name());
    }

    private static Long millis(Object value) {
        return value instanceof Instant instant ? Long.valueOf(instant.toEpochMilli()) : (Long) value;
    }

    private static <T> T optional(GenericRecord record, String field) {
        @SuppressWarnings("unchecked")
        T value = record.hasField(field) ? (T) record.get(field) : null;
        return value;
    }

    private static String text(GenericRecord record, String field) {
        Object value = optional(record, field);
        return value == null ? null : value.toString();
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, GenericRecord record, String field) {
        String value = text(record, field);
        return value == null ? null : Enum.valueOf(type, value);
    }

    private static InvalidMessageException invalid(String type, RuntimeException e) {
        return e instanceof InvalidMessageException invalid ? invalid
                : new InvalidMessageException("Invalid Avro " + type + ": " + e.getMessage(), e);
    }

    private static Schema load(String file) {
        try (InputStream in = AvroMessages.class.getResourceAsStream("/avro/" + file)) {
            if (in == null) {
                throw new IllegalStateException("Missing schema " + file);
            }
            return new Schema.Parser().parse(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
