package com.farebridge.payment;

import static com.farebridge.payment.ChargeResult.APPROVED;
import static com.farebridge.payment.ChargeResult.CLOSED;
import static com.farebridge.payment.ChargeResult.DECLINED;
import static com.farebridge.payment.PaymentMethod.TEST_CARD_APPROVED;
import static com.farebridge.payment.PaymentMethod.TEST_CARD_DECLINED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.farebridge.money.Money;
import com.farebridge.network.NetworkTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** BKG-02 and BKG-04: the mock keeps the promises of {@link PaymentProvider}, which checkout relies on. */
class MockPaymentProviderTest extends NetworkTest {

    private static final Money FARE = Money.usd(200);

    @Autowired
    PaymentProvider provider;

    @Autowired
    TransactionTemplate transaction;

    private final UUID key = UUID.randomUUID();

    @Test
    void aRepeatIsNotChargedAgain() {
        assertThat(provider.charge(key, FARE, TEST_CARD_APPROVED)).isEqualTo(APPROVED);
        assertThat(provider.charge(key, FARE, TEST_CARD_APPROVED)).isEqualTo(APPROVED);
        assertThat(provider.charge(key, FARE, TEST_CARD_DECLINED)).as("it was approved before").isEqualTo(APPROVED);

        assertThat(rowsIn("mock_provider_charges")).isEqualTo(1);
        assertThat(provider.close(key)).isTrue();
    }

    @Test
    void aDeclinedKeyCanBeTriedAgain() {
        assertThat(provider.charge(key, FARE, TEST_CARD_DECLINED)).isEqualTo(DECLINED);
        assertThat(provider.charge(key, FARE, TEST_CARD_APPROVED)).isEqualTo(APPROVED);
    }

    @Test
    void aClosedKeyIsNeverCharged() {
        assertThat(provider.close(key)).isFalse();

        assertThat(provider.charge(key, FARE, TEST_CARD_APPROVED)).isEqualTo(CLOSED);
        assertThat(provider.close(key)).isFalse();
    }

    @Test
    void aRepeatWithAnotherAmountIsAnError() {
        provider.charge(key, FARE, TEST_CARD_APPROVED);

        assertThatIllegalStateException().isThrownBy(() -> provider.charge(key, Money.usd(201), TEST_CARD_APPROVED));
    }

    /** Otherwise a rollback would undo the charge in the mock, which hides mistakes that a real provider wouldn't forgive. */
    @Test
    void refusesToRunInsideATransaction() {
        assertThatExceptionOfType(IllegalTransactionStateException.class)
                .isThrownBy(() -> transaction.execute(status -> provider.charge(key, FARE, TEST_CARD_APPROVED)));
    }

    @ParameterizedTest
    @CsvSource({
        "'PENDING', NULL, 'USD', mock_provider_charges_status_known",
        "'CHARGED', NULL, 'USD', mock_provider_charges_amount_if_charged",
        "'CLOSED', 200, 'USD', mock_provider_charges_amount_if_charged",
        "'CHARGED', 200, 'EUR', mock_provider_charges_currency_supported"
    })
    void rejectsBadCharges(String status, String cents, String currency, String constraint) {
        assertRejected(
                "INSERT INTO mock_provider_charges VALUES (gen_random_uuid(), '%s', %s, '%s')"
                        .formatted(status, cents, currency),
                constraint);
    }

    private void assertRejected(String sql, String rejectedBy) {
        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> jdbc.sql(sql).update())
                .withMessageContaining("\"" + rejectedBy + "\"");
    }
}
