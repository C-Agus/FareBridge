package com.farebridge.money;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.TestDatabase;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * NFR-03, criterion 1: checks every table of the real schema, after all migrations, against the money
 * convention in CLAUDE.md. A money column is a bigint named {@code ..._cents}, in a table with a required
 * text column named {@code currency} that has a CHECK.
 *
 * <p>A name can't reveal a money column that ignores the convention, so any floating-point, numeric or money
 * column must also be listed here as not being money. Review still has to catch amounts that hide in other
 * types, such as {@code price integer}, text or JSON, and what the CHECK on the currency says.
 */
class MoneyColumnsTest {

    /** Columns that may hold fractions because they aren't money. Never add an amount of money. */
    private static final String NOT_MONEY = "'stops.latitude', 'stops.longitude'";

    /** One row per problem. Array types are named like their element type, with an underscore in front. */
    private static final String PROBLEMS = """
            WITH columns AS (
                SELECT c.table_schema, c.table_name, c.column_name, c.is_nullable,
                       c.table_name || '.' || c.column_name AS name, ltrim(c.udt_name, '_') AS type, c.data_type
                FROM information_schema.columns c
                JOIN information_schema.tables t USING (table_schema, table_name)
                WHERE t.table_type = 'BASE TABLE' AND c.table_schema NOT IN ('pg_catalog', 'information_schema')
            )
            SELECT name || ' can hold fractions' FROM columns
            WHERE type IN ('float4', 'float8', 'numeric', 'money') AND name NOT IN (%s)
            UNION ALL
            SELECT name || ' must say which amount it is' FROM columns WHERE column_name = 'cents'
            UNION ALL
            SELECT name || ' is not a bigint' FROM columns
            WHERE column_name ~ '(^|_)cents$' AND data_type <> 'bigint'
            UNION ALL
            SELECT name || ' has no required currency' FROM columns amount
            WHERE column_name ~ '(^|_)cents$' AND NOT EXISTS (
                SELECT FROM columns c
                WHERE c.table_schema = amount.table_schema AND c.table_name = amount.table_name
                  AND c.column_name = 'currency' AND c.data_type = 'text' AND c.is_nullable = 'NO')
            UNION ALL
            SELECT name || ' has a currency without a CHECK' FROM columns amount
            WHERE column_name ~ '(^|_)cents$' AND NOT EXISTS (
                SELECT FROM pg_constraint k
                JOIN pg_attribute a ON a.attrelid = k.conrelid AND a.attnum = ANY (k.conkey)
                WHERE k.contype = 'c' AND a.attname = 'currency'
                  AND k.conrelid = format('%%I.%%I', amount.table_schema, amount.table_name)::regclass)
            """.formatted(NOT_MONEY);

    private static final TestDatabase DATABASE = new TestDatabase();

    @BeforeAll
    static void applyMigrations() {
        Flyway.configure()
                .dataSource(DATABASE.url(), TestDatabase.USER, TestDatabase.PASSWORD)
                .load()
                .migrate();
    }

    @AfterAll
    static void dropDatabase() {
        DATABASE.close();
    }

    @Test
    void everyMoneyColumnIsIntegerCentsWithACurrency() throws SQLException {
        try (Connection connection = DATABASE.connect()) {
            assertThat(query(connection, """
                            SELECT table_name || '.' || column_name FROM information_schema.columns
                            WHERE table_schema = 'public' AND column_name LIKE '%\\_cents'"""))
                    .contains("operator_fares.amount_cents", "booking_legs.fare_cents", "payments.amount_cents");
            assertThat(query(connection, PROBLEMS)).isEmpty();
        }
    }

    /** Shows that the check above would catch a mistake in a future migration. Each table is rolled back. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "\"fee_cents double precision, currency text NOT NULL\", bad.fee_cents can hold fractions",
        "\"fee_cents numeric(10, 2), currency text NOT NULL\",   bad.fee_cents can hold fractions",
        "\"fee_cents integer, currency text NOT NULL\",          bad.fee_cents is not a bigint",
        "\"fee_cents bigint[], currency text NOT NULL\",         bad.fee_cents is not a bigint",
        "\"fee_cents bigint\",                                   bad.fee_cents has no required currency",
        "\"fee_cents bigint, currency text\",                    bad.fee_cents has no required currency",
        "\"fee_cents bigint, currency text NOT NULL\",           bad.fee_cents has a currency without a CHECK",
        "\"cents bigint, currency text NOT NULL\",               bad.cents must say which amount it is",
        "\"cents integer\",                                      bad.cents is not a bigint",
        "\"fee real, currency text NOT NULL\",                   bad.fee can hold fractions",
        "\"fee money, currency text NOT NULL\",                  bad.fee can hold fractions",
        "\"fees numeric[], currency text NOT NULL\",             bad.fees can hold fractions"
    })
    void aBadMoneyColumnIsReported(String columns, String problem) throws SQLException {
        try (Connection connection = DATABASE.connect();
                Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("CREATE TABLE bad (" + columns + ")");

            assertThat(query(connection, PROBLEMS)).contains(problem);

            connection.rollback();
        }
    }

    private static List<String> query(Connection connection, String sql) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            while (result.next()) {
                rows.add(result.getString(1));
            }
        }
        return rows;
    }
}
