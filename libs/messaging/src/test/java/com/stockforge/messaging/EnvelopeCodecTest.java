package com.stockforge.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class EnvelopeCodecTest {

    /** The services configure their mapper like this, so that their REST APIs reject unknown request fields. */
    private static final JsonMapper STRICT_API_MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private final EnvelopeCodec codec = new EnvelopeCodec(STRICT_API_MAPPER);

    record Greeting(String text) {}

    private static String message(String envelopeFields, String payload) {
        return """
                {"eventId": "0192f5c4-0000-7000-8000-000000000001", "eventType": "Greeting", "schemaVersion": 1,
                 "aggregateType": "Test", "aggregateId": "a-1", "occurredAt": "2026-10-13T10:00:00Z",
                 "correlationId": "c-1", "causationId": "c-1", %s "payload": %s}
                """.formatted(envelopeFields, payload);
    }

    /** ADR-012: a producer may add optional fields before its consumers know them. */
    @Test
    void fieldsAddedByANewerProducerAreIgnored() {
        IncomingMessage message = codec.decode(
                "greetings", message("\"addedToEnvelope\": true,", "{\"text\": \"hello\", \"addedToPayload\": 1}"));

        assertThat(message.payloadAs(Greeting.class)).isEqualTo(new Greeting("hello"));
    }

    @Test
    void aMessageThatIsNoEnvelopeIsPoison() {
        assertThatThrownBy(() -> codec.decode("greetings", "{\"not\": \"an envelope\"}"))
                .isInstanceOf(PoisonMessageException.class);
    }

    @Test
    void aPayloadOfTheWrongShapeIsPoison() {
        IncomingMessage message = codec.decode("greetings", message("", "[1, 2]"));

        assertThatThrownBy(() -> message.payloadAs(Greeting.class)).isInstanceOf(PoisonMessageException.class);
    }
}
