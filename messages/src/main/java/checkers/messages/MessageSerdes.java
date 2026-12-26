package checkers.messages;

import com.amazonaws.services.schemaregistry.deserializers.GlueSchemaRegistryKafkaDeserializer;
import com.amazonaws.services.schemaregistry.serializers.GlueSchemaRegistryKafkaSerializer;
import com.amazonaws.services.schemaregistry.utils.AWSSchemaRegistryConstants;
import com.amazonaws.services.schemaregistry.utils.AvroRecordType;
import org.apache.avro.generic.GenericRecord;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;
import software.amazon.awssdk.services.glue.model.Compatibility;
import software.amazon.awssdk.services.glue.model.DataFormat;

import java.util.Map;
import java.util.function.Function;

public final class MessageSerdes implements AutoCloseable {

    public enum Format { JSON, AVRO }

    static final byte GLUE_HEADER = 3;

    private final Format format;
    private final Map<String, Object> glueConfig;
    private GlueSchemaRegistryKafkaSerializer glueSerializer;
    private GlueSchemaRegistryKafkaDeserializer glueDeserializer;

    private MessageSerdes(Format format, Map<String, Object> glueConfig) {
        this.format = format;
        this.glueConfig = glueConfig;
    }

    public static MessageSerdes json() {
        return new MessageSerdes(Format.JSON, Map.of());
    }

    public static MessageSerdes avro(String region, String registry) {
        return new MessageSerdes(Format.AVRO, Map.of(
                AWSSchemaRegistryConstants.AWS_REGION, region,
                AWSSchemaRegistryConstants.REGISTRY_NAME, registry,
                AWSSchemaRegistryConstants.DATA_FORMAT, DataFormat.AVRO.name(),
                AWSSchemaRegistryConstants.AVRO_RECORD_TYPE, AvroRecordType.GENERIC_RECORD.getName(),
                AWSSchemaRegistryConstants.SCHEMA_AUTO_REGISTRATION_SETTING, true,
                AWSSchemaRegistryConstants.COMPATIBILITY_SETTING, Compatibility.BACKWARD));
    }

    public static MessageSerdes of(Format format, String region, String registry) {
        return format == Format.AVRO ? avro(region, registry) : json();
    }

    public Format format() {
        return format;
    }

    public Serializer<Command> commandSerializer() {
        return serializer(Json::write, AvroMessages::toRecord);
    }

    public Deserializer<Command> commandDeserializer() {
        return deserializer(Json::readCommand, AvroMessages::toCommand);
    }

    public Serializer<Event> eventSerializer() {
        return serializer(Json::write, AvroMessages::toRecord);
    }

    public Deserializer<Event> eventDeserializer() {
        return deserializer(Json::readEvent, AvroMessages::toEvent);
    }

    public Serializer<GameState> stateSerializer() {
        return serializer(Json::write, AvroMessages::toRecord);
    }

    public Deserializer<GameState> stateDeserializer() {
        return deserializer(Json::readState, AvroMessages::toState);
    }

    private <T> Serializer<T> serializer(Function<T, byte[]> json, Function<T, GenericRecord> avro) {
        return (topic, value) -> {
            if (value == null) {
                return null;
            }
            return format == Format.AVRO ? glueSerializer().serialize(topic, avro.apply(value)) : json.apply(value);
        };
    }

    private <T> Deserializer<T> deserializer(Function<byte[], T> json, Function<GenericRecord, T> avro) {
        return (topic, data) -> {
            if (data == null || data.length == 0 || data[0] != GLUE_HEADER) {
                return json.apply(data);
            }
            if (format != Format.AVRO) {
                throw new InvalidMessageException("Avro record in " + topic + ", but the JSON format is configured", null);
            }
            return avro.apply((GenericRecord) glueDeserializer().deserialize(topic, data));
        };
    }

    private synchronized GlueSchemaRegistryKafkaSerializer glueSerializer() {
        if (glueSerializer == null) {
            glueSerializer = new GlueSchemaRegistryKafkaSerializer(glueConfig);
        }
        return glueSerializer;
    }

    private synchronized GlueSchemaRegistryKafkaDeserializer glueDeserializer() {
        if (glueDeserializer == null) {
            glueDeserializer = new GlueSchemaRegistryKafkaDeserializer(glueConfig);
        }
        return glueDeserializer;
    }

    @Override
    public synchronized void close() {
        if (glueSerializer != null) {
            glueSerializer.close();
        }
        if (glueDeserializer != null) {
            glueDeserializer.close();
        }
    }
}
