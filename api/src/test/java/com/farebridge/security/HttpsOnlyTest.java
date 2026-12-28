package com.farebridge.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.ApiTest;
import com.farebridge.TestBrowser;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** NFR-13, with the setting off, as it is by default. The web client's server is tested in tools/smoke_test.py. */
class HttpsOnlyTest extends ApiTest {

    /** NFR-13, criterion 2: also a public endpoint, and an address that doesn't exist. */
    @ParameterizedTest
    @ValueSource(strings = {"/api/health", "/api/stops?name=ho", "/api/session", "/api/nothing"})
    void refusesPlainHttp(String path) {
        HttpResponse<String> response = sendOverHttp("GET", path);

        assertRefused(response);
        // Refused before anything else, which would have set the cookie for NFR-12.
        assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
    }

    /** NFR-13, criterion 2. */
    @Test
    void doesNotProcessWhatIsSentOverPlainHttp() {
        TestBrowser browser = newBrowser();
        browser.get("/api/health"); // For the token, which would otherwise be a reason to refuse it.
        TestBrowser overHttp = newBrowserOverHttp();
        overHttp.cookies.putAll(browser.cookies);

        assertRefused(overHttp.register("Sam", "sam@example.com", TestBrowser.PASSWORD));

        assertThat(jdbc.sql("SELECT count(*) FROM users").query(Long.class).single()).isZero();
    }

    /** NFR-13, criterion 2: every hop has to be HTTPS. */
    @ParameterizedTest
    @ValueSource(strings = {"http", "http, https", "https, http", ""})
    void refusesWhatAProxyReceivedOverPlainHttp(String protocol) {
        assertRefused(sendOverHttp("GET", "/api/health", "X-Forwarded-Proto", protocol));
    }

    /** NFR-13, criterion 3: also for the token of NFR-12, and when the browser is told to forget the session. */
    @Test
    void theBrowserOnlySendsCookiesOverHttps() {
        TestBrowser browser = newBrowser();
        HttpResponse<String> registered = browser.register("Sam", "sam@example.com", TestBrowser.PASSWORD);
        HttpResponse<String> signedOut = browser.signOut();
        HttpResponse<String> signedIn = browser.signIn("sam@example.com", TestBrowser.PASSWORD);

        assertThat(registered.statusCode()).isEqualTo(201);
        assertThat(signedOut.statusCode()).isEqualTo(204);
        assertThat(signedIn.statusCode()).isEqualTo(200);
        assertThat(List.of(registered, signedOut, signedIn)).allSatisfy(response ->
                assertThat(response.headers().allValues("Set-Cookie"))
                        .anySatisfy(cookie -> assertThat(cookie).startsWith("SESSION="))
                        .allSatisfy(cookie -> assertThat(cookie).contains("; Secure")));
    }

    /** NFR-13, criterion 3: the browser doesn't even try plain HTTP for a year. Not for other hosts under the domain. */
    @Test
    void tellsTheBrowserToUseHttpsFromNowOn() {
        assertThat(get("/api/health").headers().firstValue("Strict-Transport-Security")).hasValue("max-age=31536000");
    }

    private void assertRefused(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(parse(response).path("code").asString()).isEqualTo("HTTPS_REQUIRED");
    }
}
