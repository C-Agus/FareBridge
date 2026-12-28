package com.farebridge.payment;

import com.farebridge.money.Money;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approves or declines as the test card says. It remembers each charge in a table of its own, as a real provider would in
 * its own system, so that a payment can be finished after the API was restarted. It refuses to run inside a transaction,
 * because a rollback would make it forget a charge, which a real provider never does.
 */
@Component
class MockPaymentProvider implements PaymentProvider {

    private final JdbcClient jdbc;

    MockPaymentProvider(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param charged null if the key was closed */
    private record Charge(Money charged) {}

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public ChargeResult charge(UUID key, Money amount, PaymentMethod method) {
        if (find(key).isEmpty() && method == PaymentMethod.TEST_CARD_DECLINED) {
            return ChargeResult.DECLINED;
        }
        save(key, "CHARGED", amount);
        Money charged = find(key).orElseThrow().charged();
        if (charged != null && !charged.equals(amount)) {
            throw new IllegalStateException("The key " + key + " was already used to charge another amount");
        }
        return charged != null ? ChargeResult.APPROVED : ChargeResult.CLOSED;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public boolean close(UUID key) {
        save(key, "CLOSED", null);
        return find(key).orElseThrow().charged() != null;
    }

    /** The first one to save a key decides, so a charge and a close at the same moment can't both succeed. */
    private void save(UUID key, String status, Money amount) {
        jdbc.sql("""
                        INSERT INTO mock_provider_charges (charge_key, status, amount_cents, currency)
                        VALUES (:key, :status, :cents, :currency)
                        ON CONFLICT ON CONSTRAINT mock_provider_charges_pkey DO NOTHING""")
                .param("key", key)
                .param("status", status)
                .param("cents", amount == null ? null : amount.cents())
                .param("currency", (amount == null ? Money.USD : amount.currency()).getCurrencyCode())
                .update();
    }

    private Optional<Charge> find(UUID key) {
        return jdbc.sql("SELECT status, amount_cents, currency FROM mock_provider_charges WHERE charge_key = :key")
                .param("key", key)
                .query((row, n) -> new Charge(
                        row.getString("status").equals("CHARGED")
                                ? new Money(row.getLong("amount_cents"), Currency.getInstance(row.getString("currency")))
                                : null))
                .optional();
    }
}
