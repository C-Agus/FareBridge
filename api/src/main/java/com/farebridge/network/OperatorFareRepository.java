package com.farebridge.network;

import com.farebridge.money.Money;
import com.farebridge.validation.ValidationException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores each operator's fares and finds the one in force on a date (NET-05). */
@Repository
public class OperatorFareRepository {

    private final JdbcClient jdbc;
    private final OperatorRepository operators;

    OperatorFareRepository(JdbcClient jdbc, OperatorRepository operators) {
        this.jdbc = jdbc;
        this.operators = operators;
    }

    /** Saves a new fare. It never replaces one: a second fare for the same date is rejected. */
    public void save(OperatorFare fare) {
        validate(fare);
        // The database decides whether the date is taken, so two saves at the same moment can't both succeed.
        int saved = jdbc.sql("""
                        INSERT INTO operator_fares (operator_id, effective_from, amount_cents, currency)
                        VALUES (:operatorId, :effectiveFrom, :cents, :currency)
                        ON CONFLICT ON CONSTRAINT operator_fares_pkey DO NOTHING""")
                .param("operatorId", fare.operatorId())
                .param("effectiveFrom", fare.effectiveFrom())
                .param("cents", fare.amount().cents())
                .param("currency", fare.amount().currency().getCurrencyCode())
                .update();
        if (saved == 0) {
            throw new ValidationException(List.of("Operator " + fare.operatorId()
                    + " already has a fare that takes effect on " + fare.effectiveFrom()));
        }
    }

    /**
     * The fare in force on the date: the latest one that has taken effect by then. Empty if the operator has
     * no fare yet on that date, or doesn't exist. Empty never means free: a free ride is a fare of zero.
     */
    public Optional<OperatorFare> findInForce(long operatorId, LocalDate date) {
        // In SQL a missing date would match nothing, which would look like "no fare yet".
        Objects.requireNonNull(date, "date");
        return jdbc.sql("""
                        SELECT operator_id, effective_from, amount_cents, currency
                        FROM operator_fares
                        WHERE operator_id = :operatorId AND effective_from <= :date
                        ORDER BY effective_from DESC
                        LIMIT 1""")
                .param("operatorId", operatorId)
                .param("date", date)
                .query(OperatorFareRepository::toFare)
                .optional();
    }

    private static OperatorFare toFare(ResultSet row, int rowNumber) throws SQLException {
        return new OperatorFare(
                row.getLong("operator_id"),
                row.getObject("effective_from", LocalDate.class),
                new Money(row.getLong("amount_cents"), Currency.getInstance(row.getString("currency"))));
    }

    private void validate(OperatorFare fare) {
        List<String> problems = new ArrayList<>();
        if (operators.findById(fare.operatorId()).isEmpty()) {
            problems.add("Operator " + fare.operatorId() + " doesn't exist");
        }
        if (fare.effectiveFrom() == null) {
            problems.add("A fare needs the date it takes effect");
        }
        if (fare.amount() == null) {
            problems.add("A fare needs an amount");
        } else {
            if (fare.amount().cents() < 0) {
                problems.add("A fare can't be negative, but was " + fare.amount().cents() + " cents");
            }
            if (!fare.amount().currency().equals(Money.USD)) {
                problems.add("A fare must be in USD, but was in " + fare.amount().currency());
            }
        }
        ValidationException.throwIfAny(problems);
    }
}
