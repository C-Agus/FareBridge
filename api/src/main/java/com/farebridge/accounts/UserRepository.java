package com.farebridge.accounts;

import com.farebridge.validation.EmailRule;
import com.farebridge.validation.NameRule;
import com.farebridge.validation.ValidationException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores accounts (ACC-01), and checks their passwords (ACC-02). */
@Repository
public class UserRepository {

    /** The database has the same limits, in users_name_length and users_email_length. */
    private static final int LONGEST_NAME = 200;

    private static final int LONGEST_EMAIL = 254;

    private final JdbcClient jdbc;
    private final Passwords passwords;

    UserRepository(JdbcClient jdbc, Passwords passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    /** Saves the account. Empty if the email address already has one. */
    public Optional<User> save(NewUser user) {
        validate(user);
        // The database decides whether the address is taken, so two saves at the same moment can't both succeed.
        return jdbc.sql("""
                        INSERT INTO users (name, email, password_hash, role)
                        VALUES (:name, :email, :hash, :role)
                        ON CONFLICT ON CONSTRAINT users_email_key DO NOTHING
                        RETURNING id, name, email, role""")
                .param("name", user.name().strip())
                .param("email", normalize(user.email()))
                .param("hash", passwords.hash(user.password()))
                .param("role", user.role().name())
                .query(UserRepository::toUser)
                .optional();
    }

    public Optional<User> findById(long id) {
        return jdbc.sql("SELECT id, name, email, role FROM users WHERE id = :id")
                .param("id", id)
                .query(UserRepository::toUser)
                .optional();
    }

    /** The account with this email address and password. Empty if either is wrong, without saying which. */
    public Optional<User> findByCredentials(String email, String password) {
        Optional<Credentials> found = findCredentials(normalize(email));
        if (found.isEmpty()) {
            passwords.matchesNothing(password);
            return Optional.empty();
        }
        return found.filter(credentials -> passwords.matches(password, credentials.passwordHash()))
                .map(Credentials::user);
    }

    private record Credentials(User user, String passwordHash) {}

    private Optional<Credentials> findCredentials(String email) {
        if (!EmailRule.looksLikeAnEmail(email)) {
            return Optional.empty(); // No account can have it, and PostgreSQL would fail on a NUL character.
        }
        return jdbc.sql("SELECT id, name, email, role, password_hash FROM users WHERE email = :email")
                .param("email", email)
                .query((row, n) -> new Credentials(toUser(row, n), row.getString("password_hash")))
                .optional();
    }

    private static User toUser(ResultSet row, int rowNumber) throws SQLException {
        return new User(
                row.getLong("id"), row.getString("name"), row.getString("email"), Role.valueOf(row.getString("role")));
    }

    /** People don't type an address the same way each time. */
    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private void validate(NewUser user) {
        List<String> problems = new ArrayList<>();
        NameRule.check("An account", user.name(), problems);
        if (isTooLong(user.name(), LONGEST_NAME)) {
            problems.add("The name can't be longer than " + LONGEST_NAME + " characters");
        }
        if (user.email() == null || user.email().isBlank()) {
            problems.add("An account needs an email address");
        } else if (!EmailRule.looksLikeAnEmail(normalize(user.email()))) {
            problems.add("The email address must look like name@example.com");
        } else if (isTooLong(normalize(user.email()), LONGEST_EMAIL)) {
            problems.add("The email address can't be longer than " + LONGEST_EMAIL + " characters");
        }
        passwords.check(user.password(), problems);
        ValidationException.throwIfAny(problems);
    }

    /** Counts characters as PostgreSQL does, so an emoji is one. */
    private static boolean isTooLong(String text, int limit) {
        return text != null && text.codePointCount(0, text.length()) > limit;
    }
}
