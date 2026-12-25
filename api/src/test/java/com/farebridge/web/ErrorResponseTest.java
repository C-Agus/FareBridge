package com.farebridge.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.ApiTest;
import com.farebridge.accounts.Role;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** NFR-09: every error has the same two fields, and says nothing about the internals. */
@ExtendWith(OutputCaptureExtension.class)
class ErrorResponseTest extends ApiTest {

    /** NFR-09, criterion 1. A real SQL error: the search needs a table that is gone. */
    @ParameterizedTest
    @ValueSource(strings = {"/api/stops?name=main", "/api/itineraries?from=1&to=2&date=2027-01-04&time=09:00"})
    void anUnexpectedFailureSaysNothingAboutItself(String path, CapturedOutput output) {
        jdbc.sql("ALTER TABLE stops RENAME TO gone").update();
        try {
            assertError(
                    get(path),
                    500,
                    "INTERNAL_SERVER_ERROR",
                    "Something went wrong on our side. Please try again later");
        } finally {
            jdbc.sql("ALTER TABLE gone RENAME TO stops").update();
        }
        // The details aren't lost: they are in the log.
        assertThat(output).contains("A request failed unexpectedly").contains("relation \"stops\" does not exist");
    }

    /** NFR-09: bad input to the trip search. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "to=2&date=2027-01-04&time=09:00,             The parameter 'from' is missing",
        "from=&to=2&date=2027-01-04&time=09:00,       The parameter 'from' isn't valid",
        "from=1&date=2027-01-04&time=09:00,           The parameter 'to' is missing",
        "from=1&to=2&time=09:00,                      The parameter 'date' is missing",
        "from=1&to=2&date=2027-01-04,                 The parameter 'time' is missing",
        "from=home&to=2&date=2027-01-04&time=09:00,   The parameter 'from' isn't valid",
        "from=1&to=9999999999999999999&date=2027-01-04&time=09:00, The parameter 'to' isn't valid",
        "from=1&to=2&date=&time=09:00,                The parameter 'date' must be a real date such as 2027-01-04",
        "from=1&to=2&date=01/04/2027&time=09:00,      The parameter 'date' must be a real date such as 2027-01-04",
        "from=1&to=2&date=2027-02-30&time=09:00,      The parameter 'date' must be a real date such as 2027-01-04",
        "from=1&to=2&date=%2B999999999-12-31&time=09:00, The parameter 'date' must be a real date such as 2027-01-04",
        "from=1&to=2&date=2027-01-04&time=9am,        The parameter 'time' must be a time of day from 00:00 to 23:59",
        "from=1&to=2&date=2027-01-04&time=24:00,      The parameter 'time' must be a time of day from 00:00 to 23:59",
        "from=1&to=2&date=2027-01-04&time=09:00:30,   The parameter 'time' must be a time of day from 00:00 to 23:59",
        "from=1&to=2&date=2027-01-04&time=09:00&offset=EST,       The parameter 'offset' must be an offset from UTC such as -05:00",
        "from=1&to=2&date=2027-01-04&time=09:00&offset=%2B25:00,  The parameter 'offset' must be an offset from UTC such as -05:00"
    })
    void badInput(String query, String message) {
        stop("A");
        stop("B");

        assertError(get("/api/itineraries?" + query), 400, "BAD_REQUEST", message);
    }

    /** NFR-09: bad input to the stop search. PostgreSQL would fail on the NUL character. */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "/api/stops,             The parameter 'name' is missing",
        "/api/stops?name=ab%00c, The parameter 'name' isn't valid"
    })
    void badStopName(String path, String message) {
        assertError(get(path), 400, "BAD_REQUEST", message);
    }

    /** NFR-09: the client's mistake, so not reported as an unexpected failure. */
    @Test
    void aRequestThatCannotBeDecoded() {
        assertThat(getRaw("/api/stops?name=%zz"))
                .startsWith("HTTP/1.1 400")
                .contains("{\"code\":\"BAD_REQUEST\",\"message\":\"The request isn't valid\"}");
        assertError(
                signedIn(Role.RIDER).send("POST", "/api/stops", null, "Content-Type", "multipart/form-data"),
                400,
                "BAD_REQUEST",
                "The request isn't valid");
    }

    /** NFR-09: as the origin or the destination. */
    @ParameterizedTest
    @CsvSource({"99, 1", "1, 99"})
    void anUnknownStop(long from, long to) {
        stop("A");

        assertError(
                get("/api/itineraries?from=" + from + "&to=" + to + "&date=2027-01-04&time=09:00"),
                400,
                "UNKNOWN_STOP",
                "Stop 99 doesn't exist");
    }

    /** NFR-09. */
    @Test
    void theSameStopTwice() {
        long a = stop("A");

        assertError(
                get("/api/itineraries?from=" + a + "&to=" + a + "&date=2027-01-04&time=09:00"),
                400,
                "SAME_STOP",
                "The origin and the destination are the same stop");
    }

    /** NFR-09: /error is Spring's own error page, which must not answer in another format. */
    @ParameterizedTest
    @ValueSource(strings = {"/api/nothing", "/api/stops/1", "/api/health/db", "/error"})
    void anUnknownAddress(String path) {
        assertError(signedIn(Role.RIDER).get(path), 404, "NOT_FOUND", "There is nothing at this address");
        // A guest isn't told whether there is something at an address that isn't public (NFR-02).
        assertError(get(path), 401, "NOT_SIGNED_IN", "Sign in to continue");
    }

    /** NFR-09: a browser that opens an address asks for HTML. */
    @Test
    void errorsAreJsonWhateverTheClientAskedFor() {
        assertError(
                signedIn(Role.RIDER).send("GET", "/api/nothing", null, "Accept", "text/html"),
                404,
                "NOT_FOUND",
                "There is nothing at this address");
        assertError(
                send("GET", "/api/nothing", "Accept", "text/html"), 401, "NOT_SIGNED_IN", "Sign in to continue");
        assertError(
                send("GET", "/api/stops?name=m", "Accept", "text/html"),
                400,
                "BAD_REQUEST",
                "Type at least 2 characters of the stop's name");
    }

    /** NFR-09: Tomcat refuses TRACE before Spring sees it. */
    @Test
    void anErrorOutsideSpringKeepsItsStatus() {
        assertError(
                send("TRACE", "/api/stops"),
                405,
                "METHOD_NOT_ALLOWED",
                "This address doesn't support that HTTP method");
    }

    /** NFR-09: refused by Spring before it reaches our code. */
    @Test
    void theWrongMethod() {
        HttpResponse<String> response = signedIn(Role.RIDER).send("POST", "/api/stops?name=main", null);

        assertError(response, 405, "METHOD_NOT_ALLOWED", "This address doesn't support that HTTP method");
        assertThat(response.headers().firstValue("Allow")).contains("GET");
    }

    /** The exact text, so that any extra field would fail. */
    private static void assertError(HttpResponse<String> response, int status, String code, String message) {
        assertThat(response.body()).isEqualTo("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).contains("application/json");
    }
}
