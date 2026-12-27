package com.farebridge.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.farebridge.ApiTest;
import com.farebridge.TestBrowser;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

/** ACC-02: sign in and sign out. With debug logging on, which writes the most about each request (NFR-01). */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"logging.level.org.springframework=debug", "logging.level.com.farebridge=debug"})
class SessionTest extends ApiTest {

    private static final String EMAIL = "ana@example.com";
    private static final String ANA = "{\"name\":\"Ana\",\"email\":\"ana@example.com\",\"role\":\"RIDER\"}";

    @BeforeEach
    void register() {
        newBrowser().register("Ana", EMAIL, TestBrowser.PASSWORD);
    }

    /** ACC-02, criterion 1. The address in any capitals. */
    @ParameterizedTest
    @ValueSource(strings = {EMAIL, " ANA@Example.com "})
    void signsInWithTheRole(String email) {
        TestBrowser browser = newBrowser();

        HttpResponse<String> response = browser.signIn(email, TestBrowser.PASSWORD);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(ANA);
        assertThat(browser.get("/api/session").body()).isEqualTo(ANA);
    }

    /** ACC-02, criterion 1: scripts can't read the session cookie, and other websites' forms don't send it. */
    @Test
    void protectsTheSessionCookie() {
        HttpResponse<String> response = newBrowser().signIn(EMAIL, TestBrowser.PASSWORD);

        assertThat(response.headers().allValues("Set-Cookie"))
                .filteredOn(cookie -> cookie.startsWith(TestBrowser.SESSION + "="))
                .singleElement()
                .asString()
                .contains("HttpOnly")
                .contains("SameSite=Lax");
    }

    /** ACC-02, criterion 2: the same reply, whichever of the two is wrong. */
    @ParameterizedTest
    @CsvSource({
        "ana@example.com,       wrong password here",
        "ana@example.com,       Correct horse battery",
        "ana@example.com,       ''",
        "bo@example.com,        correct horse battery",
        "not an address,        correct horse battery",
        "'',                    correct horse battery",
        "a\\u0000@example.com,  correct horse battery",
        "ana@example.com,       correct horse battery\\ud800"
    })
    void refusesWrongCredentials(String email, String password) {
        TestBrowser browser = newBrowser();

        HttpResponse<String> response = browser.signIn(email, password);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body())
                .isEqualTo("{\"code\":\"WRONG_CREDENTIALS\",\"message\":\"Email or password is incorrect\"}");
        assertThat(browser.cookies).doesNotContainKey(TestBrowser.SESSION);
    }

    /** ACC-02: normalizing this text would take minutes, for anyone who sends it, without an account. */
    @ParameterizedTest
    @ValueSource(strings = {EMAIL, "bo@example.com"})
    void refusesAVeryLongPasswordQuickly(String email) {
        String password = "a" + "\\u0301\\u0316".repeat(80_000);

        HttpResponse<String> response =
                assertTimeoutPreemptively(Duration.ofSeconds(3), () -> newBrowser().signIn(email, password));

        assertThat(response.statusCode()).isEqualTo(401);
    }

    /** ACC-02 and NFR-09: a cookie that isn't a session ID. The first two decode to a NUL and to plain text. */
    @ParameterizedTest
    @ValueSource(strings = {"AA==", "aGVsbG8=", "%%%", "x"})
    void ignoresAMalformedSessionCookie(String cookie) {
        TestBrowser browser = newBrowser();
        browser.cookies.put(TestBrowser.SESSION, cookie);

        assertThat(browser.get("/api/stops?name=ma").statusCode()).isEqualTo(200);
        assertNotSignedIn(browser.get("/api/session"));
        assertThat(browser.signIn(EMAIL, TestBrowser.PASSWORD).statusCode()).isEqualTo(200);
    }

    /** NFR-09: the standard error, also when the sessions themselves can't be read. */
    @Test
    void reportsThatSessionsCannotBeRead() {
        TestBrowser browser = newBrowser();
        browser.signIn(EMAIL, TestBrowser.PASSWORD);
        jdbc.sql("ALTER TABLE spring_session RENAME TO gone").update();
        try {
            HttpResponse<String> response = browser.get("/api/session");

            assertThat(response.statusCode()).isEqualTo(500);
            assertThat(response.body()).isEqualTo("{\"code\":\"INTERNAL_SERVER_ERROR\",\"message\":"
                    + "\"Something went wrong on our side. Please try again later\"}");
        } finally {
            jdbc.sql("ALTER TABLE gone RENAME TO spring_session").update();
        }
    }

    /** ACC-02: a public endpoint doesn't ask who is signed in, so it works without the accounts. */
    @Test
    void aPublicEndpointDoesNotLoadTheAccount() {
        TestBrowser browser = newBrowser();
        browser.signIn(EMAIL, TestBrowser.PASSWORD);
        jdbc.sql("ALTER TABLE users RENAME TO gone").update();
        try {
            assertThat(browser.get("/api/stops?name=ma").statusCode()).isEqualTo(200);
            assertThat(browser.get("/api/session").statusCode()).isEqualTo(500);
        } finally {
            jdbc.sql("ALTER TABLE gone RENAME TO users").update();
        }
    }

    /** ACC-02. */
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"email\": \"ana@example.com\"}", "{\"password\": \"correct horse battery\"}"})
    void refusesMissingCredentials(String body) {
        HttpResponse<String> response = newBrowser().send("POST", "/api/session", body);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(parse(response).get("message").asString())
                .isEqualTo("Signing in needs an email address and a password");
    }

    /** ACC-02, criterion 3: even for someone who copied the cookie. */
    @Test
    void signingOutEndsTheSession() {
        TestBrowser browser = newBrowser();
        browser.signIn(EMAIL, TestBrowser.PASSWORD);
        String copied = browser.cookies.get(TestBrowser.SESSION);

        assertThat(browser.signOut().statusCode()).isEqualTo(204);

        assertThat(browser.cookies).doesNotContainKey(TestBrowser.SESSION);
        browser.cookies.put(TestBrowser.SESSION, copied);
        assertExpired(browser.get("/api/session"));
        assertThat(rowsIn("spring_session")).isOne(); // The one from registering, in another browser.
    }

    /** ACC-02: a session ID that an attacker planted before the sign-in doesn't become the signed-in one. */
    @Test
    void signingInAlwaysStartsANewSession() {
        TestBrowser attacker = newBrowser();
        attacker.register("Eve", "eve@example.com", TestBrowser.PASSWORD);
        String planted = attacker.cookies.get(TestBrowser.SESSION);
        TestBrowser victim = newBrowser();
        victim.cookies.put(TestBrowser.SESSION, planted);

        victim.signIn(EMAIL, TestBrowser.PASSWORD);

        assertThat(victim.cookies.get(TestBrowser.SESSION)).isNotNull().isNotEqualTo(planted);
        assertThat(victim.get("/api/session").body()).isEqualTo(ANA);
        assertExpired(attacker.get("/api/session"));
    }

    /** ACC-02: a session ends with its account. */
    @Test
    void aDeletedAccountIsSignedOut() {
        TestBrowser browser = newBrowser();
        browser.signIn(EMAIL, TestBrowser.PASSWORD);

        jdbc.sql("DELETE FROM users").update();

        assertExpired(browser.get("/api/session"));
    }

    /** ACC-02: é typed as one character on one device and as e with an accent on another. */
    @Test
    void thePasswordIsTheSameOnEveryDevice() {
        newBrowser().register("Bo", "bo@example.com", "caf\u00e9 caf\u00e9 caf\u00e9");

        assertThat(newBrowser()
                        .signIn("bo@example.com", "cafe\u0301 cafe\u0301 cafe\u0301")
                        .statusCode())
                .isEqualTo(200);
    }

    /** NFR-01, criterion 2, and the same for registering and for signing in with the right password. */
    @Test
    void thePasswordIsNeverLogged(CapturedOutput output) {
        TestBrowser browser = newBrowser();
        browser.signIn(EMAIL, "hunter2-wrong");
        browser.signIn("bo@example.com", "hunter2-unknown");
        browser.register("Ana", EMAIL, "hunter2-registered-before");
        browser.register("", "", "hunter2-invalid");
        browser.send("POST", "/api/session", "{\"email\": \"ana@example.com\", \"password\": \"hunter2-cut off");
        browser.send("POST", "/api/session", "{\"email\": [], \"password\": \"hunter2-wrong-type\"}");
        browser.send("POST", "/api/session", "{\"password\": [\"hunter2-in-a-list\"]}");
        HttpResponse<String> unquoted =
                browser.send("POST", "/api/session", "{\"email\": \"ana@example.com\", \"password\": hunter2}");
        assertThat(unquoted.statusCode()).isEqualTo(400);
        assertThat(unquoted.body()).doesNotContain("hunter2");
        assertThat(browser.register("Cy", "cy@example.com", "hunter2-is-right").statusCode()).isEqualTo(201);
        assertThat(browser.signIn("cy@example.com", "hunter2-is-right").statusCode()).isEqualTo(200);

        // The requests are in the log, so the check below means something.
        assertThat(output).contains("SignIn[email=ana@example.com]").contains("Registration[email=ana@example.com]");
        assertThat(output).doesNotContain("hunter2");
    }

    private static void assertExpired(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).contains("\"SESSION_EXPIRED\"");
    }

    private static void assertNotSignedIn(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).isEqualTo("{\"code\":\"NOT_SIGNED_IN\",\"message\":\"Sign in to continue\"}");
    }
}
