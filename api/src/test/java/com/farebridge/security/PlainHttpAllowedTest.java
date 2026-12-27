package com.farebridge.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.ApiTest;
import com.farebridge.TestBrowser;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** NFR-13, criterion 4: with the setting that docker-compose.yml uses. */
@TestPropertySource(properties = "ALLOW_HTTP=true")
class PlainHttpAllowedTest extends ApiTest {

    @Test
    void signingInWorksOverPlainHttp() {
        TestBrowser browser = newBrowserOverHttp();
        browser.register("Sam", "sam@example.com", TestBrowser.PASSWORD);
        browser.signOut();
        HttpResponse<String> response = browser.signIn("sam@example.com", TestBrowser.PASSWORD);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(browser.get("/api/session").statusCode()).isEqualTo(200);
        // Otherwise the browser wouldn't send the cookies back.
        assertThat(response.headers().allValues("Set-Cookie"))
                .isNotEmpty()
                .allSatisfy(cookie -> assertThat(cookie).doesNotContain("Secure"));
        assertThat(response.headers().firstValue("Strict-Transport-Security")).isEmpty();
    }

    /** NFR-13, criterion 3: allowing plain HTTP doesn't make HTTPS weaker. */
    @Test
    void cookiesFromHttpsStayOnHttps() {
        HttpResponse<String> response = newBrowser().register("Sam", "sam@example.com", TestBrowser.PASSWORD);

        assertThat(response.headers().allValues("Set-Cookie"))
                .isNotEmpty()
                .allSatisfy(cookie -> assertThat(cookie).contains("; Secure"));
    }
}
