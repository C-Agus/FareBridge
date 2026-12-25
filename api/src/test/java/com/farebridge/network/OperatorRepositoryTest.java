package com.farebridge.network;

import static com.farebridge.network.TransportMode.BUS;
import static com.farebridge.network.TransportMode.VAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farebridge.validation.ValidationException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

/** NET-01: store transit operators. */
class OperatorRepositoryTest extends NetworkTest {

    private static final String EMAIL = "info@citybus.example";

    /** NET-01, criterion 1: no name. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "\t\n"})
    void rejectsAnOperatorWithoutAName(String name) {
        assertRejected(new NewOperator(name, Set.of(BUS), EMAIL), "An operator needs a name");
    }

    /** NET-01, criterion 1: no mode. */
    @Test
    void rejectsAnOperatorWithoutAMode() {
        String problem = "An operator needs at least one transport mode";
        assertRejected(new NewOperator("City Bus", Set.of(), EMAIL), problem);
        assertRejected(new NewOperator("City Bus", null, EMAIL), problem);
        assertRejected(
                new NewOperator("City Bus", Collections.singleton(null), EMAIL),
                "An operator's transport modes can't include an empty one");
    }

    /** NET-01: the contact email is required too. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void rejectsAnOperatorWithoutAContactEmail(String email) {
        assertRejected(new NewOperator("City Bus", Set.of(BUS), email), "An operator needs a contact email");
    }

    /** NET-01. */
    @ParameterizedTest
    @ValueSource(strings = {"citybus.example", "@citybus.example", "info@", "in fo@citybus.example", "in\0fo@a"})
    void rejectsAMalformedContactEmail(String email) {
        assertRejected(
                new NewOperator("City Bus", Set.of(BUS), email), "The contact email must look like info@example.com");
    }

    /** NET-01: PostgreSQL can't store NUL, so Java has to catch it to avoid a raw SQL error. */
    @Test
    void rejectsANulCharacterInTheName() {
        assertRejected(
                new NewOperator("City\0Bus", Set.of(BUS), EMAIL), "An operator's name can't contain a NUL character");
    }

    /** NET-01, criterion 1. */
    @Test
    void reportsEveryProblemAtOnce() {
        assertRejected(
                new NewOperator(null, null, null),
                "An operator needs a name",
                "An operator needs at least one transport mode",
                "An operator needs a contact email");
    }

    /** NET-01, criterion 2. */
    @Test
    void aNewOperatorIsActive() {
        Operator saved = operators.save(new NewOperator("City Bus", Set.of(BUS, VAN), EMAIL));

        assertThat(saved)
                .isEqualTo(new Operator(saved.id(), "City Bus", Set.of(BUS, VAN), EMAIL, OperatorStatus.ACTIVE));
        assertThat(operators.findById(saved.id())).contains(saved);
    }

    /** NET-01: the database accepts every mode and status that Java knows. */
    @Test
    void storesEveryModeAndStatus() {
        Set<TransportMode> everyMode = EnumSet.allOf(TransportMode.class);
        long id = operators.save(new NewOperator("City Bus", everyMode, EMAIL)).id();
        assertThat(operators.findById(id).orElseThrow().modes()).isEqualTo(everyMode);

        for (OperatorStatus status : OperatorStatus.values()) {
            jdbc.sql("UPDATE operators SET status = ? WHERE id = ?").params(status.name(), id).update();
            assertThat(operators.findById(id).orElseThrow().status()).isEqualTo(status);
        }
    }

    /** NET-01: an operator and its modes are saved together or not at all. */
    @Test
    void leavesNothingBehindWhenTheDatabaseFailsPartway() {
        jdbc.sql("ALTER TABLE operator_modes ADD CONSTRAINT forced_failure CHECK (mode <> 'VAN')").update();
        try {
            assertThatThrownBy(() -> operators.save(new NewOperator("Van Go", Set.of(VAN), EMAIL)))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("forced_failure");
        } finally {
            jdbc.sql("ALTER TABLE operator_modes DROP CONSTRAINT forced_failure").update();
        }
        assertThat(rowsIn("operators")).isZero();
    }

    /** NET-01. */
    @Test
    void findsNothingForAnUnknownId() {
        assertThat(operators.findById(999)).isEmpty();
    }

    private void assertRejected(NewOperator operator, String... problems) {
        assertThatExceptionOfType(ValidationException.class)
                .isThrownBy(() -> operators.save(operator))
                .satisfies(e -> assertThat(e.problems()).containsExactly(problems));
        assertThat(rowsIn("operators")).isZero();
    }
}
