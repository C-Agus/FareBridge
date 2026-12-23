package com.farebridge.network;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Stores transit operators and their modes (NET-01). */
@Repository
public class OperatorRepository {

    /** Only the basic shape: something, an @, something. NUL is excluded because PostgreSQL can't store it. */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s\\x00]+@[^@\\s\\x00]+");

    private final JdbcClient jdbc;

    OperatorRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Saves the operator and its modes together, or nothing. */
    @Transactional
    public Operator save(NewOperator operator) {
        validate(operator);
        // The status is left out, so the database applies its default.
        long id = jdbc.sql("INSERT INTO operators (name, contact_email) VALUES (:name, :email) RETURNING id")
                .param("name", operator.name())
                .param("email", operator.contactEmail())
                .query(Long.class)
                .single();
        for (TransportMode mode : operator.modes()) {
            jdbc.sql("INSERT INTO operator_modes (operator_id, mode) VALUES (:id, :mode)")
                    .param("id", id)
                    .param("mode", mode.name())
                    .update();
        }
        return findById(id).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Optional<Operator> findById(long id) {
        Set<TransportMode> modes = jdbc.sql("SELECT mode FROM operator_modes WHERE operator_id = :id")
                .param("id", id)
                .query((row, n) -> TransportMode.valueOf(row.getString("mode")))
                .set();
        return jdbc.sql("SELECT id, name, contact_email, status FROM operators WHERE id = :id")
                .param("id", id)
                .query((row, n) -> new Operator(
                        row.getLong("id"),
                        row.getString("name"),
                        modes,
                        row.getString("contact_email"),
                        OperatorStatus.valueOf(row.getString("status"))))
                .optional();
    }

    private static void validate(NewOperator operator) {
        List<String> problems = new ArrayList<>();
        NameRule.check("An operator", operator.name(), problems);
        if (operator.modes() == null || operator.modes().isEmpty()) {
            problems.add("An operator needs at least one transport mode");
        } else if (operator.modes().stream().anyMatch(Objects::isNull)) {
            problems.add("An operator's transport modes can't include an empty one");
        }
        if (operator.contactEmail() == null || operator.contactEmail().isBlank()) {
            problems.add("An operator needs a contact email");
        } else if (!EMAIL.matcher(operator.contactEmail()).matches()) {
            problems.add("The contact email must look like info@example.com");
        }
        ValidationException.throwIfAny(problems);
    }
}
