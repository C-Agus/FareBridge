package com.farebridge.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farebridge.ApiTest;
import com.farebridge.TestBrowser;
import com.farebridge.web.RequestRefusedException;
import java.net.http.HttpResponse;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/** NFR-10: limit repeated password guesses. Time passes by moving the stored attempts back. */
class SignInLimiterTest extends ApiTest {

    private static final String EMAIL = "ana@example.com";
    private static final String WRONG = "not the password";

    @Autowired
    private SignInLimiter limiter;

    @BeforeEach
    void register() {
        newBrowser().register("Ana", EMAIL, TestBrowser.PASSWORD);
    }

    /** Criterion 1. The address counts as the same one in other capitals. */
    @Test
    void refusesTheRightPasswordAfterTenFailures() {
        fail(5, EMAIL);
        fail(5, " ANA@example.com");

        assertRefused(signIn(EMAIL, TestBrowser.PASSWORD));
        assertRefused(signIn("Ana@Example.com", TestBrowser.PASSWORD));
    }

    /** Criterion 1: all at the same moment, before any of them has failed. */
    @Test
    void checksOnlyTenOfManyGuessesSentAtOnce() throws Exception {
        Callable<Integer> guess = () -> signIn(EMAIL, WRONG).statusCode();
        try (var threads = Executors.newFixedThreadPool(30)) {
            List<Integer> statuses = threads.invokeAll(Collections.nCopies(30, guess)).stream()
                    .map(Future::resultNow)
                    .toList();

            assertThat(Collections.frequency(statuses, 401)).isEqualTo(10);
            assertThat(Collections.frequency(statuses, 429)).isEqualTo(20);
        }
    }

    /** Criterion 1: failures more than 15 minutes apart don't add up. */
    @Test
    void failuresOverALongerTimeAreNotRefused() {
        fail(1, EMAIL);
        minutesPass(16);
        fail(9, EMAIL);

        assertThat(signIn(EMAIL, TestBrowser.PASSWORD).statusCode()).isEqualTo(200);
    }

    /** Criterion 1: an older failure doesn't hide ten newer ones. */
    @Test
    void anOlderFailureDoesNotHideTenNewerOnes() {
        fail(1, EMAIL);
        minutesPass(16);
        fail(10, EMAIL);

        assertRefused(signIn(EMAIL, TestBrowser.PASSWORD));
    }

    /** Criteria 1 and 2: ten failures spread over almost 15 minutes, and then almost 15 minutes of waiting. */
    @Test
    void refusesUntilTheVeryEndOfBothTimes() {
        fail(1, EMAIL);
        minutesPass(14);
        fail(9, EMAIL);
        assertRefused(signIn(EMAIL, TestBrowser.PASSWORD));

        minutesPass(14);

        assertRefused(signIn(EMAIL, TestBrowser.PASSWORD));
    }

    /** Criterion 2. The time counts from the last failure, and refused attempts don't make it longer. */
    @Test
    void acceptsTheRightPasswordAfterFifteenMinutes() {
        fail(1, EMAIL);
        minutesPass(10);
        fail(9, EMAIL);
        minutesPass(14);
        assertRefused(signIn(EMAIL, TestBrowser.PASSWORD));
        assertRefused(signIn(EMAIL, WRONG));

        minutesPass(1);

        assertThat(signIn(EMAIL, WRONG).statusCode()).as("one more failure is allowed").isEqualTo(401);
        assertThat(signIn(EMAIL, TestBrowser.PASSWORD).statusCode()).isEqualTo(200);
    }

    /** Criterion 3: the whole series of replies is the same. */
    @Test
    void anUnknownAddressGetsTheSameReplies() {
        for (int attempt = 1; attempt <= 12; attempt++) {
            HttpResponse<String> known = signIn(EMAIL, WRONG);
            HttpResponse<String> unknown = signIn("nobody@example.com", WRONG);

            assertThat(unknown.statusCode()).isEqualTo(known.statusCode()).isEqualTo(attempt <= 10 ? 401 : 429);
            assertThat(unknown.body()).isEqualTo(known.body());
            assertThat(unknown.headers().map().keySet()).isEqualTo(known.headers().map().keySet());
        }
    }

    /** Criterion 4. */
    @Test
    void aSessionKeepsWorkingWhileItsAddressIsRefused() {
        TestBrowser browser = newBrowser();
        browser.signIn(EMAIL, TestBrowser.PASSWORD);
        fail(10, EMAIL);
        assertRefused(signIn(EMAIL, TestBrowser.PASSWORD));

        assertThat(browser.get("/api/session").statusCode()).isEqualTo(200);
    }

    /** Criterion 1: for the last attempt that is left, when none of them can see the others yet. */
    @Test
    void onlyOneOfManyGetsTheLastAttempt() throws Exception {
        fail(9, EMAIL);
        CyclicBarrier together = new CyclicBarrier(8);
        Callable<Boolean> attempt = () -> {
            together.await();
            try {
                limiter.start(EMAIL);
                return true;
            } catch (RequestRefusedException e) {
                return false;
            }
        };
        try (var threads = Executors.newFixedThreadPool(8)) {
            assertThat(threads.invokeAll(Collections.nCopies(8, attempt)).stream().map(Future::resultNow))
                    .containsOnlyOnce(true);
        }
    }

    /** NFR-10: only for that address. */
    @Test
    void anotherAddressIsNotRefused() {
        newBrowser().register("Bo", "bo@example.com", TestBrowser.PASSWORD);
        fail(10, EMAIL);

        assertThat(signIn("bo@example.com", TestBrowser.PASSWORD).statusCode()).isEqualTo(200);
    }

    /** Criterion 5: after 9 failures and a success, 9 more are allowed, and the 10th is too many again. */
    @Test
    void signingInErasesEarlierFailures() {
        fail(9, EMAIL);
        assertThat(signIn(" ANA@example.com", TestBrowser.PASSWORD).statusCode()).isEqualTo(200);
        fail(9, EMAIL);
        assertThat(signIn(EMAIL, TestBrowser.PASSWORD).statusCode()).isEqualTo(200);

        fail(10, EMAIL);

        assertRefused(signIn(EMAIL, TestBrowser.PASSWORD));
    }

    /** NFR-10: a success only erases what was before it, and only for its own address. */
    @Test
    void aSuccessDoesNotEraseOtherAttempts() {
        long attempt = limiter.start(EMAIL);
        limiter.start(EMAIL);
        limiter.start("bo@example.com");

        limiter.succeeded(EMAIL, attempt);

        assertThat(rowsIn("sign_in_attempts")).isEqualTo(2);
    }

    /** NFR-10: signing in often is no guess. */
    @Test
    void onlyFailuresCount() {
        for (int i = 0; i < 12; i++) {
            assertThat(signIn(EMAIL, TestBrowser.PASSWORD).statusCode()).isEqualTo(200);
        }
        assertThat(rowsIn("sign_in_attempts")).isZero();
    }

    /** NFR-10: whatever was typed as the address isn't stored, and nothing stays longer than it is needed. */
    @Test
    void keepsOnlyRecentHashes() {
        fail(1, "typed my password here");
        assertThat(jdbc.sql("SELECT sign_in_attempts::text FROM sign_in_attempts")
                        .query(String.class)
                        .single())
                .doesNotContain("typed");
        minutesPass(31);

        fail(1, EMAIL);

        assertThat(rowsIn("sign_in_attempts")).isOne();
    }

    /** NFR-10: the database refuses an address that isn't hashed. */
    @ParameterizedTest
    @ValueSource(strings = {"", EMAIL})
    void theDatabaseRefusesAnAddress(String email) {
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO sign_in_attempts (email_hash) VALUES (convert_to(?, 'UTF8'))")
                        .param(email)
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"sign_in_attempts_email_is_hashed\"");
    }

    private HttpResponse<String> signIn(String email, String password) {
        return newBrowser().signIn(email, password);
    }

    private void fail(int times, String email) {
        for (int i = 0; i < times; i++) {
            assertThat(signIn(email, WRONG).statusCode()).isEqualTo(401);
        }
    }

    private void minutesPass(int minutes) {
        jdbc.sql("UPDATE sign_in_attempts SET attempted_at = attempted_at - make_interval(mins => ?)")
                .param(minutes)
                .update();
    }

    private static void assertRefused(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(429);
        assertThat(response.body())
                .isEqualTo("{\"code\":\"TOO_MANY_ATTEMPTS\",\"message\":\"Too many failed attempts to sign in with this "
                        + "email address. Try again in 15 minutes\"}");
    }
}
