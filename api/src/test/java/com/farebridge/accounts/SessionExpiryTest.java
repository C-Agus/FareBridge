package com.farebridge.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.ApiTest;
import com.farebridge.TestBrowser;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * NFR-11: sessions expire. Time passes by moving the times of the stored session back. The limits are written out here
 * and not taken from {@link Role}, so that changing one there makes a test fail.
 */
class SessionExpiryTest extends ApiTest {

    /** Criterion 1: the limit without use. PT1M is a minute, before and after it. */
    @ParameterizedTest
    @CsvSource({"RIDER, P7D", "OPERATOR_STAFF, PT30M", "PLATFORM_ADMIN, PT30M"})
    void endsWithoutUse(Role role, Duration limit) {
        TestBrowser browser = signedIn(role);
        assertSignedIn(browser);

        passUnused(limit.minusMinutes(1));
        assertSignedIn(browser); // Which is a use, so the time starts again.
        passUnused(limit.minusMinutes(1));
        assertSignedIn(browser);
        passUnused(limit.plusMinutes(1));

        assertExpired(browser);
    }

    /** Criteria 1 and 2: the limit from signing in, though the session was used just now. */
    @ParameterizedTest
    @CsvSource({"RIDER, P30D", "OPERATOR_STAFF, PT12H", "PLATFORM_ADMIN, PT12H"})
    void endsAtItsMaximumAge(Role role, Duration limit) {
        TestBrowser browser = signedIn(role);
        assertSignedIn(browser);

        passInUse(limit.minusMinutes(1));
        assertSignedIn(browser);
        passInUse(Duration.ofMinutes(2));

        assertExpired(browser);
    }

    /** NFR-11: signing in again is all it takes. */
    @Test
    void signingInAgainStartsTheTimesAgain() {
        TestBrowser browser = signedIn(Role.RIDER);
        passInUse(Duration.ofDays(31));
        assertExpired(browser);

        browser.signIn("rider@example.com", TestBrowser.PASSWORD);

        assertSignedIn(browser);
    }

    /** NFR-11: or a rider's 7 days without use would also count for the admin that the rider became. */
    @Test
    void endsWhenTheRoleChanges() {
        TestBrowser browser = signedIn(Role.RIDER);
        jdbc.sql("UPDATE users SET role = 'PLATFORM_ADMIN'").update();

        assertExpired(browser);
    }

    /** Criterion 1: the limit counts from signing in, without any request in between. */
    @ParameterizedTest
    @CsvSource({"RIDER, P7D", "OPERATOR_STAFF, PT30M", "PLATFORM_ADMIN, PT30M"})
    void theLimitCountsFromSigningIn(Role role, Duration limit) {
        TestBrowser browser = signedIn(role);
        passUnused(limit.minusMinutes(1));
        assertSignedIn(browser);

        TestBrowser other = newBrowser();
        other.signIn(role.name().toLowerCase(Locale.ROOT) + "@example.com", TestBrowser.PASSWORD);
        passUnused(limit.plusMinutes(1));
        assertExpired(other);
    }

    /** NFR-11: the browser keeps the cookie longer than any session, so the server decides. */
    @Test
    void theCookieOutlivesTheSession() {
        HttpResponse<String> response = newBrowser().register("Ana", "ana@example.com", TestBrowser.PASSWORD);

        assertThat(response.headers().allValues("Set-Cookie"))
                .filteredOn(cookie -> cookie.startsWith(TestBrowser.SESSION + "="))
                .singleElement()
                .asString()
                .contains("Max-Age=" + Duration.ofDays(60).toSeconds() + ";");
    }

    private void assertSignedIn(TestBrowser browser) {
        assertThat(browser.get("/api/session").statusCode()).isEqualTo(200);
    }

    /** Criterion 1: protected endpoints refuse, twice in a row, and public ones still work. */
    private void assertExpired(TestBrowser browser) {
        assertThat(browser.get("/api/stops?name=ma").statusCode()).isEqualTo(200);
        for (int i = 0; i < 2; i++) {
            HttpResponse<String> response = browser.get("/api/session");
            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(response.body())
                    .isEqualTo("{\"code\":\"SESSION_EXPIRED\",\"message\":\"Your session has expired. "
                            + "Sign in again to continue\"}");
        }
    }

    /** As if nobody had used the session for this long. */
    private void passUnused(Duration time) {
        move("last_access_time = last_access_time - :ms, expiry_time = expiry_time - :ms", time);
    }

    /** As if the session was this much older, and was used all the time. */
    private void passInUse(Duration time) {
        move("creation_time = creation_time - :ms", time);
    }

    private void move(String times, Duration by) {
        jdbc.sql("UPDATE spring_session SET " + times).param("ms", by.toMillis()).update();
    }
}
