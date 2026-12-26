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
import org.apache.avro.generic.GenericDatumReader;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AvroMessagesTest {

    static final GameState WAITING = new GameState("K7F2QX", GameStatus.WAITING_FOR_OPPONENT, new Player("p1", "Alice"),
            null, Map.of("c3", "WHITE_MAN", "f6", "BLACK_MAN"), Side.WHITE, List.of(), 0, null, null, null,
            null, null, null);
    static final GameState PLAYING = new GameState("K7F2QX", GameStatus.IN_PROGRESS, new Player("p1", "Alice"),
            new Player("p2", "Bob"), Map.of("a1", "WHITE_KING", "h2", "BLACK_KING"), Side.BLACK, List.of("h2-g3"), 30,
            "b2-a1", null, null, 1_798_000_000_000L, Side.WHITE,
            new DrawCounters(List.of("W W.......", "B W......."), 4, 0));
    static final GameState FINISHED = new GameState("K7F2QX", GameStatus.FINISHED, new Player("p1", "Alice"),
            new Player("p2", "Bob"), Map.of("d4", "WHITE_KING"), Side.BLACK, List.of("d4-e5", "d4:f6"), 41,
            "c3:e5", Side.WHITE, FinishReason.NO_MOVES, null, null, null);
    static final GameState DRAWN = new GameState("K7F2QX", GameStatus.FINISHED, new Player("p1", "Alice"),
            new Player("p2", "Bob"), Map.of("d4", "WHITE_KING", "h8", "BLACK_KING"), Side.WHITE, List.of(), 60,
            "g7-h8", null, FinishReason.KING_MOVES, null, null, new DrawCounters(List.of(), 30, 0));

    @Test
    void commandsSurviveAvroBinary() throws IOException {
        for (Command command : List.of(
                new CreateGame("c1", "K7F2QX", "p1", "Alice"),
                new JoinGame("c2", "K7F2QX", "p2", "Bob"),
                new MakeMove("c3", "K7F2QX", "p1", "c3:e5:g3"),
                new Resign("c4", "K7F2QX", "p2"),
                new OfferDraw("c5", "K7F2QX", "p1"),
                new AcceptDraw("c6", "K7F2QX", "p2"),
                new DeclineDraw("c7", "K7F2QX", "p2"))) {
            assertEquals(command, AvroMessages.toCommand(roundTrip(AvroMessages.toRecord(command), AvroMessages.COMMAND)));
        }
    }

    @Test
    void eventsSurviveAvroBinary() throws IOException {
        for (Event event : List.of(
                new GameCreated("K7F2QX", "c1", "p1", "Alice"),
                new PlayerJoined("K7F2QX", "c2", "p2", "Bob"),
                new MoveMade("K7F2QX", "c3", "p1", "c3-d4", 1),
                new GameFinished("K7F2QX", "c4", Side.BLACK, FinishReason.RESIGNATION),
                new CommandRejected("K7F2QX", "c5", "p2", RejectionReason.NOT_YOUR_TURN, "Not your turn"),
                new CommandRejected("K7F2QX", "c6", "p2", RejectionReason.GAME_FULL, null),
                new GameFinished("K7F2QX", "c7", null, FinishReason.AGREEMENT),
                new GameFinished("K7F2QX", "timeout-12", Side.WHITE, FinishReason.TIMEOUT),
                new DrawOffered("K7F2QX", "c8", "p1"),
                new DrawDeclined("K7F2QX", "c9", "p2"))) {
            assertEquals(event, AvroMessages.toEvent(roundTrip(AvroMessages.toRecord(event), AvroMessages.EVENT)));
        }
    }

    @Test
    void statesSurviveAvroBinary() throws IOException {
        for (GameState state : List.of(WAITING, PLAYING, FINISHED, DRAWN)) {
            assertEquals(state, AvroMessages.toState(roundTrip(AvroMessages.toRecord(state), AvroMessages.STATE)));
        }
    }

    @Test
    void avroDeserializersStillReadJsonAndNeedNoRegistryForIt() {
        try (MessageSerdes avro = MessageSerdes.avro("eu-north-1", "unused")) {
            assertEquals(FINISHED, avro.stateDeserializer().deserialize(Topics.STATE, Json.write(FINISHED)));
        }
    }

    @Test
    void jsonDeserializersRefuseAvroRecords() {
        byte[] glueRecord = {MessageSerdes.GLUE_HEADER, 0, 1, 2, 3};
        try (MessageSerdes json = MessageSerdes.json()) {
            assertThrows(InvalidMessageException.class, () -> json.eventDeserializer().deserialize(Topics.EVENTS, glueRecord));
        }
    }

    static GenericRecord roundTrip(GenericRecord record, Schema schema) throws IOException {
        return decode(encode(record), schema, schema);
    }

    static byte[] encode(GenericRecord record) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
        new GenericDatumWriter<GenericRecord>(record.getSchema()).write(record, encoder);
        encoder.flush();
        return out.toByteArray();
    }

    static GenericRecord decode(byte[] data, Schema writer, Schema reader) throws IOException {
        return new GenericDatumReader<GenericRecord>(writer, reader).read(null, DecoderFactory.get().binaryDecoder(data, null));
    }
}
