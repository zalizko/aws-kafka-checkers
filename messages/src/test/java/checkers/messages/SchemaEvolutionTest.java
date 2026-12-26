package checkers.messages;

import org.apache.avro.Schema;
import org.apache.avro.SchemaCompatibility;
import org.apache.avro.SchemaCompatibility.SchemaCompatibilityType;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SchemaEvolutionTest {

    private static final Schema V1 = AvroMessages.STATE;

    @Test
    void currentSchemasReadRecordsWrittenWithTheStage10Schemas() throws IOException {
        Map<String, Schema> current = Map.of("game-commands.avsc", AvroMessages.COMMAND,
                "game-events.avsc", AvroMessages.EVENT, "game-state.avsc", AvroMessages.STATE);
        current.forEach((file, schema) ->
                assertEquals(SchemaCompatibilityType.COMPATIBLE, compatibility(schema, stage10(file)), file));

        Schema stage10State = stage10("game-state.avsc");
        GameState saved = new GameState("K7F2QX", GameStatus.IN_PROGRESS, new GameState.Player("p1", "Alice"),
                new GameState.Player("p2", "Bob"), Map.of("c3", "WHITE_MAN"), Side.BLACK, List.of(), 3, "a3-b4",
                null, null, null, null, null);
        GenericRecord written = copy(AvroMessages.toRecord(saved), stage10State);
        assertEquals(saved, AvroMessages.toState(
                AvroMessagesTest.decode(AvroMessagesTest.encode(written), stage10State, AvroMessages.STATE)));
    }

    @Test
    void stage10ReadersCannotReadTheNewEnumSymbols() {
        assertEquals(SchemaCompatibilityType.INCOMPATIBLE,
                compatibility(stage10("game-events.avsc"), AvroMessages.EVENT),
                "BACKWARD compatibility lets new consumers read old data, not the other way round");
    }

    @Test
    void addingAFieldWithADefaultIsCompatibleBothWays() throws IOException {
        Schema v2 = withField(new Schema.Field("drawOffer", Schema.createUnion(
                Schema.create(Schema.Type.NULL), Schema.create(Schema.Type.STRING)), null, Schema.Field.NULL_DEFAULT_VALUE));

        assertEquals(SchemaCompatibilityType.COMPATIBLE, compatibility(v2, V1));
        GenericRecord oldRecordReadAsV2 = AvroMessagesTest.decode(
                AvroMessagesTest.encode(AvroMessages.toRecord(AvroMessagesTest.FINISHED)), V1, v2);
        assertEquals(null, oldRecordReadAsV2.get("drawOffer"));

        GenericRecord newRecord = copy(AvroMessages.toRecord(AvroMessagesTest.FINISHED), v2);
        newRecord.put("drawOffer", "BLACK");
        assertEquals(SchemaCompatibilityType.COMPATIBLE, compatibility(V1, v2));
        assertEquals(AvroMessagesTest.FINISHED,
                AvroMessages.toState(AvroMessagesTest.decode(AvroMessagesTest.encode(newRecord), v2, V1)));
    }

    @Test
    void addingARequiredFieldIsNotBackwardCompatible() {
        Schema v2 = withField(new Schema.Field("clockMillis", Schema.create(Schema.Type.LONG)));
        assertEquals(SchemaCompatibilityType.INCOMPATIBLE, compatibility(v2, V1));
    }

    @Test
    void changingAFieldTypeIsNotBackwardCompatible() {
        List<Schema.Field> fields = new ArrayList<>();
        for (Schema.Field field : V1.getFields()) {
            fields.add(field.name().equals("moveNumber")
                    ? new Schema.Field("moveNumber", Schema.create(Schema.Type.STRING))
                    : new Schema.Field(field, field.schema()));
        }
        Schema v2 = Schema.createRecord(V1.getName(), V1.getDoc(), V1.getNamespace(), false, fields);
        assertEquals(SchemaCompatibilityType.INCOMPATIBLE, compatibility(v2, V1));
    }

    private static SchemaCompatibilityType compatibility(Schema reader, Schema writer) {
        return SchemaCompatibility.checkReaderWriterCompatibility(reader, writer).getType();
    }

    private static Schema withField(Schema.Field extra) {
        List<Schema.Field> fields = new ArrayList<>();
        V1.getFields().forEach(field -> fields.add(new Schema.Field(field, field.schema())));
        fields.add(extra);
        return Schema.createRecord(V1.getName(), V1.getDoc(), V1.getNamespace(), false, fields);
    }

    private static GenericRecord copy(GenericRecord record, Schema schema) {
        GenericRecord copy = new GenericData.Record(schema);
        schema.getFields().stream()
                .filter(field -> record.hasField(field.name()))
                .forEach(field -> copy.put(field.name(), record.get(field.name())));
        return copy;
    }

    private static Schema stage10(String file) {
        try (InputStream in = SchemaEvolutionTest.class.getResourceAsStream("/avro/v1/" + file)) {
            return new Schema.Parser().parse(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
