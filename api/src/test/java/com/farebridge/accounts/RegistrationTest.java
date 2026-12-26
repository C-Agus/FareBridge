package com.farebridge.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farebridge.ApiTest;
import com.farebridge.TestBrowser;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

/** ACC-01: rider registration, and how passwords are stored (NFR-01). */
class RegistrationTest extends ApiTest {

    private static final String REFUSED = "{\"code\":\"ACCOUNT_NOT_CREATED\",\"message\":\"We can't create an account "
            + "with these details. If you already have one, sign in\"}";

    /** ACC-01, criterion 3. */
    @Test
    void createsARiderWhoIsSignedIn() {
        TestBrowser browser = newBrowser();

        HttpResponse<String> response = browser.register(" Ana Díaz ", " Ana@Example.com ", TestBrowser.PASSWORD);

        String ana = "{\"name\":\"Ana Díaz\",\"email\":\"ana@example.com\",\"role\":\"RIDER\"}";
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.body()).isEqualTo(ana);
        assertThat(browser.get("/api/session").body()).isEqualTo(ana);
    }

    /** ACC-01, criterion 1: nothing about the existing account, and nobody is signed in. */
    @ParameterizedTest
    @ValueSource(strings = {"ana@example.com", "ANA@example.COM", " ana@example.com"})
    void refusesAnEmailThatIsRegistered(String email) {
        newBrowser().register("Ana", "ana@example.com", TestBrowser.PASSWORD);
        TestBrowser other = newBrowser();

        HttpResponse<String> response = other.register("Bo", email, "another long password");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.body()).isEqualTo(REFUSED);
        assertThat(other.cookies).doesNotContainKey(TestBrowser.SESSION);
        assertThat(rowsIn("users")).isOne();
        assertThat(newBrowser().signIn("ana@example.com", TestBrowser.PASSWORD).statusCode()).isEqualTo(200);
    }

    /** ACC-01, criterion 1: at the same moment, when neither can see the other yet. */
    @Test
    void twoRegistrationsAtOnceCreateOneAccount() throws Exception {
        Callable<Integer> register =
                () -> newBrowser().register("Ana", "ana@example.com", TestBrowser.PASSWORD).statusCode();
        try (var threads = Executors.newFixedThreadPool(8)) {
            List<Integer> statuses = threads.invokeAll(List.of(
                            register, register, register, register, register, register, register, register))
                    .stream()
                    .map(Future::resultNow)
                    .toList();

            assertThat(statuses).containsOnlyOnce(201).containsOnly(201, 409);
        }
        assertThat(rowsIn("users")).isOne();
    }

    /** ACC-01, criterion 2: 11 characters. The emoji is one of them, though Java counts it as two. */
    @ParameterizedTest
    @ValueSource(strings = {"", "elevenchars", "tencharact🚌"})
    void refusesAShortPassword(String password) {
        assertRefused("Ana", "ana@example.com", password, "The password must have at least 12 characters");
    }

    /** ACC-01, criterion 2: exactly 12 is enough, and so is a password of 128. */
    @Test
    void acceptsPasswordsAtTheLimits() {
        assertThat(newBrowser().register("A", "a@example.com", "twelve chars").statusCode()).isEqualTo(201);
        assertThat(newBrowser().register("B", "b@example.com", "x".repeat(128)).statusCode()).isEqualTo(201);
        assertRefused("C", "c@example.com", "x".repeat(129), "The password can't be longer than 128 characters");
    }

    /** ACC-01: half of an emoji can't be hashed. */
    @Test
    void refusesABrokenCharacterInThePassword() {
        assertRefused(
                "A", "a@example.com", "twelve chars\\ud800", "The password contains a character that isn't valid");
    }

    /** ACC-01: every problem at once, and nothing is saved. */
    @Test
    void refusesMissingDetails() {
        String problems = "An account needs a name; An account needs an email address; "
                + "The password must have at least 12 characters";
        HttpResponse<String> response = newBrowser().send("POST", "/api/accounts", "{}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body())
                .isEqualTo("{\"code\":\"VALIDATION_FAILED\",\"message\":\"" + problems + "\"}");
        assertThat(rowsIn("users")).isZero();
    }

    /** ACC-01. PostgreSQL would fail on the NUL character. */
    @ParameterizedTest
    @CsvSource({
        "' ',     a@example.com,        An account needs a name",
        "A\\u0000, a@example.com,       An account's name can't contain a NUL character",
        "A,       a,                    The email address must look like name@example.com",
        "A,       a@b@c,                The email address must look like name@example.com",
        "A,       a\\u0000@example.com, The email address must look like name@example.com",
        "A,       a\\u2003b@example.com, The email address must look like name@example.com",
        "A,       a\\ud800@example.com, The email address must look like name@example.com"
    })
    void refusesBadDetails(String name, String email, String problem) {
        assertRefused(name, email, TestBrowser.PASSWORD, problem);
    }

    /** ACC-01. */
    @Test
    void refusesDetailsThatAreTooLong() {
        assertRefused(
                "x".repeat(201), "a@example.com", TestBrowser.PASSWORD, "The name can't be longer than 200 characters");
        assertRefused(
                "A", "x".repeat(243) + "@example.com", TestBrowser.PASSWORD,
                "The email address can't be longer than 254 characters");
        assertThat(newBrowser()
                        .register("x".repeat(200), "x".repeat(242) + "@example.com", TestBrowser.PASSWORD)
                        .statusCode())
                .isEqualTo(201);
    }

    /** ACC-03: a rider can't choose a role. */
    @Test
    void ignoresARoleInTheRequest() {
        HttpResponse<String> response = newBrowser().send("POST", "/api/accounts", """
                {"name": "Ana", "email": "ana@example.com", "password": "%s", "role": "PLATFORM_ADMIN"}"""
                .formatted(TestBrowser.PASSWORD));

        assertThat(parse(response).get("role").asString()).isEqualTo("RIDER");
        assertThat(jdbc.sql("SELECT role FROM users").query(String.class).list()).containsExactly("RIDER");
    }

    /** NFR-01, criterion 1: in no column, and the same password gives two different hashes. */
    @Test
    void storesOnlyASaltedHashOfThePassword() {
        newBrowser().register("Ana", "ana@example.com", TestBrowser.PASSWORD);
        newBrowser().register("Bo", "bo@example.com", TestBrowser.PASSWORD);

        List<String> rows = jdbc.sql("SELECT users::text FROM users").query(String.class).list();
        List<String> hashes = jdbc.sql("SELECT password_hash FROM users").query(String.class).list();

        assertThat(rows).hasSize(2).noneMatch(row -> row.contains(TestBrowser.PASSWORD));
        assertThat(hashes).doesNotHaveDuplicates().allMatch(hash -> hash.startsWith("$argon2id$v=19$m=19456,t=2,p=1$"));
    }

    /** NFR-01, ACC-01, ACC-03: the database refuses bad rows even if Java doesn't. */
    @ParameterizedTest
    @CsvSource({
        "' ', a@example.com,  $argon2id$v=19$m=1$s$h, RIDER,  users_name_not_blank",
        "A,   a,              $argon2id$v=19$m=1$s$h, RIDER,  users_email_shape",
        "A,   A@example.com,  $argon2id$v=19$m=1$s$h, RIDER,  users_email_lower_case",
        "A,   a@example.com,  correct horse battery,  RIDER,  users_password_is_hashed",
        "A,   a@example.com,  $argon2id$v=19$m=1$s$h, DRIVER, users_role_known",
        "A,   taken@a.example, $argon2id$v=19$m=1$s$h, RIDER, users_email_key"
    })
    void theDatabaseRefusesBadRows(String name, String email, String hash, String role, String constraint) {
        insert("Taken", "taken@a.example", "$argon2id$v=19$m=1$s$h", "RIDER");

        assertThatThrownBy(() -> insert(name, email, hash, role))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"" + constraint + "\"");
    }

    /** NFR-01: PostgreSQL would add the refused row to the error, and the error goes to the log. */
    @Test
    void aRefusedRowIsNotInTheError() {
        assertThatThrownBy(() -> insert("A", "a@example.com", "correct horse battery", "RIDER"))
                .hasMessageContaining("users_password_is_hashed")
                .hasMessageNotContaining("correct horse battery");
    }

    /** ACC-01: the lengths, which don't fit in the table above. */
    @Test
    void theDatabaseRefusesLongText() {
        assertThatThrownBy(() -> insert("x".repeat(201), "a@example.com", "$argon2id$v=19$m=1$s$h", "RIDER"))
                .hasMessageContaining("\"users_name_length\"");
        assertThatThrownBy(() -> insert("A", "x".repeat(243) + "@example.com", "$argon2id$v=19$m=1$s$h", "RIDER"))
                .hasMessageContaining("\"users_email_length\"");
    }

    private void insert(String name, String email, String hash, String role) {
        jdbc.sql("INSERT INTO users (name, email, password_hash, role) VALUES (?, ?, ?, ?)")
                .params(name, email, hash, role)
                .update();
    }

    private void assertRefused(String name, String email, String password, String problem) {
        int before = rowsIn("users");
        TestBrowser browser = newBrowser();

        HttpResponse<String> response = browser.register(name, email, password);

        assertThat(response.body()).isEqualTo("{\"code\":\"VALIDATION_FAILED\",\"message\":\"" + problem + "\"}");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(rowsIn("users")).isEqualTo(before);
        assertThat(browser.cookies).doesNotContainKey(TestBrowser.SESSION);
    }
}
