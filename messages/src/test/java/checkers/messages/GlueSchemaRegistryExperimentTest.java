package checkers.messages;

import com.amazonaws.services.schemaregistry.deserializers.GlueSchemaRegistryKafkaDeserializer;
import com.amazonaws.services.schemaregistry.serializers.GlueSchemaRegistryKafkaSerializer;
import com.amazonaws.services.schemaregistry.utils.AWSSchemaRegistryConstants;
import com.amazonaws.services.schemaregistry.utils.AvroRecordType;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.glue.GlueClient;
import software.amazon.awssdk.services.glue.model.Compatibility;
import software.amazon.awssdk.services.glue.model.DataFormat;
import software.amazon.awssdk.services.glue.model.SchemaId;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@EnabledIfSystemProperty(named = "glue.registry", matches = ".+")
class GlueSchemaRegistryExperimentTest {

    private static final String REGION = "eu-north-1";

    @Test
    void registryAcceptsACompatibleVersionAndRejectsAnIncompatibleOne() {
        String registry = System.getProperty("glue.registry");
        String schemaName = "experiment-" + UUID.randomUUID();
        Map<String, Object> config = Map.of(
                AWSSchemaRegistryConstants.AWS_REGION, REGION,
                AWSSchemaRegistryConstants.REGISTRY_NAME, registry,
                AWSSchemaRegistryConstants.SCHEMA_NAME, schemaName,
                AWSSchemaRegistryConstants.DATA_FORMAT, DataFormat.AVRO.name(),
                AWSSchemaRegistryConstants.AVRO_RECORD_TYPE, AvroRecordType.GENERIC_RECORD.getName(),
                AWSSchemaRegistryConstants.SCHEMA_AUTO_REGISTRATION_SETTING, true,
                AWSSchemaRegistryConstants.COMPATIBILITY_SETTING, Compatibility.BACKWARD);
        try (GlueClient glue = GlueClient.builder().region(Region.of(REGION)).build();
             GlueSchemaRegistryKafkaSerializer serializer = new GlueSchemaRegistryKafkaSerializer(config);
             GlueSchemaRegistryKafkaDeserializer deserializer = new GlueSchemaRegistryKafkaDeserializer(config)) {
            try {
                GenericRecord v1 = AvroMessages.toRecord(AvroMessagesTest.FINISHED);
                byte[] written1 = serializer.serialize(Topics.STATE, v1);
                System.out.println("v1 registered, header: version " + written1[0] + ", schema version id in bytes 2..17");

                Schema v2Schema = withField(v1.getSchema(), new Schema.Field("drawOffer", Schema.createUnion(
                        Schema.create(Schema.Type.NULL), Schema.create(Schema.Type.STRING)), null,
                        Schema.Field.NULL_DEFAULT_VALUE));
                GenericRecord v2 = copy(v1, v2Schema);
                v2.put("drawOffer", "BLACK");
                byte[] written2 = serializer.serialize(Topics.STATE, v2);
                System.out.println("v2 (optional field added) registered");

                assertEquals(AvroMessagesTest.FINISHED, AvroMessages.toState((GenericRecord) deserializer.deserialize(Topics.STATE, written2)));
                assertEquals(AvroMessagesTest.FINISHED, AvroMessages.toState((GenericRecord) deserializer.deserialize(Topics.STATE, written1)));

                Schema v3Schema = withField(v2Schema, new Schema.Field("clockMillis", Schema.create(Schema.Type.LONG)));
                GenericRecord v3 = copy(v2, v3Schema);
                v3.put("clockMillis", 60_000L);
                RuntimeException refused = assertThrows(RuntimeException.class, () -> serializer.serialize(Topics.STATE, v3));
                System.out.println("v3 (required field added) refused: " + refused.getMessage());

                glue.listSchemaVersions(r -> r.schemaId(id(registry, schemaName))).schemas()
                        .forEach(v -> System.out.println("version " + v.versionNumber() + ": " + v.status()));
            } finally {
                glue.deleteSchema(r -> r.schemaId(id(registry, schemaName)));
            }
        }
    }

    private static SchemaId id(String registry, String schemaName) {
        return SchemaId.builder().registryName(registry).schemaName(schemaName).build();
    }

    private static Schema withField(Schema schema, Schema.Field extra) {
        List<Schema.Field> fields = new ArrayList<>();
        schema.getFields().forEach(field -> fields.add(new Schema.Field(field, field.schema())));
        fields.add(extra);
        return Schema.createRecord(schema.getName(), schema.getDoc(), schema.getNamespace(), false, fields);
    }

    private static GenericRecord copy(GenericRecord record, Schema schema) {
        GenericRecord copy = new GenericData.Record(schema);
        record.getSchema().getFields().forEach(field -> copy.put(field.name(), record.get(field.name())));
        return copy;
    }
}
