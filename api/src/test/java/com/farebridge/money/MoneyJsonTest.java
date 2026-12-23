package com.farebridge.money;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * NFR-03, criterion 2, for the money type alone, with the API's own JSON configuration. No endpoint returns
 * money yet: PLN-03 must test a real response.
 */
@JsonTest
class MoneyJsonTest {

    @Autowired
    JsonMapper json;

    /** The exact text, so that 150.0 or "150" would fail. The last amount is too big for a double to hold. */
    @ParameterizedTest
    @CsvSource({"150", "0", "-150", "9007199254740993"})
    void moneyIsIntegerCentsWithACurrencyCode(long cents) {
        assertThat(json.writeValueAsString(Money.usd(cents)))
                .isEqualTo("{\"cents\":" + cents + ",\"currency\":\"USD\"}");
    }

    /** Money inside a larger response, parsed as a client would. */
    @Test
    void moneyKeepsItsFormInsideAnotherObject() {
        record Response(Money fare) {}

        JsonNode fare = json.readTree(json.writeValueAsString(new Response(Money.usd(175)))).get("fare");

        assertThat(fare.get("cents").isIntegralNumber()).isTrue();
        assertThat(fare.get("cents").longValue()).isEqualTo(175);
        assertThat(fare.get("currency").stringValue()).isEqualTo("USD");
    }
}
