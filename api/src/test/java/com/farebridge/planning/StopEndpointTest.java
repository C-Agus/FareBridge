package com.farebridge.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.ApiTest;
import com.farebridge.network.NewStop;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** PLN-02 (API half): GET /api/stops. */
class StopEndpointTest extends ApiTest {

    /** PLN-02, criterion 1: two characters are enough, in any case, anywhere in the name. */
    @ParameterizedTest
    @ValueSource(strings = {"ma", "MA", "Main", "aIn s", " ma "})
    void findsStopsByAnyPartOfTheNameIgnoringCase(String typed) {
        stop("Main Street");
        stop("Clinic");

        assertThat(namesFor(typed)).containsExactly("Main Street");
    }

    /** PLN-02, criterion 1. */
    @Test
    void suggestsAtMostTenStops() {
        for (int i = 1; i <= 11; i++) {
            stop("Stop " + i);
        }

        assertThat(namesFor("stop")).hasSize(10);
    }

    /** PLN-02: names that start with the text come first, even past the limit of ten, then alphabetically. */
    @Test
    void namesThatStartWithTheTextComeFirst() {
        for (int i = 0; i < 10; i++) {
            stop("A Park " + i);
        }
        stop("parkside");
        stop("Park Lane");

        assertThat(namesFor("park")).hasSize(10).startsWith("Park Lane", "parkside", "A Park 0", "A Park 1");
    }

    /** PLN-02, criterion 2 (API half): no match is a normal, empty answer. */
    @Test
    void anEmptyListIfNothingMatches() {
        stop("Clinic");

        HttpResponse<String> response = get("/api/stops?name=zz");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"stops\":[]}");
    }

    /** PLN-02, criterion 3 (API half): the ID, name, description and time zone of each stop, and nothing else. */
    @Test
    void stopsWithTheSameNameHaveTheirDescriptions() {
        stops.save(new NewStop("Main St", "Northbound side", 30, -84, CENTRAL));
        stops.save(new NewStop("Main St", null, 30, -84, EASTERN));

        assertThat(get("/api/stops?name=main").body()).isEqualTo("""
                {"stops":[{"id":2,"name":"Main St","description":null,"timeZone":"America/New_York"},\
                {"id":1,"name":"Main St","description":"Northbound side","timeZone":"America/Chicago"}]}""");
    }

    /** PLN-02: characters that mean something in SQL are ordinary text. */
    @ParameterizedTest
    @ValueSource(strings = {"%%", "__", "' OR 1=1 --", "\\\\"})
    void specialCharactersAreOrdinaryText(String typed) {
        stop("Main Street");

        assertThat(namesFor(typed)).isEmpty();
    }

    /** PLN-02 and NFR-09: spaces around the text don't count as characters. */
    @ParameterizedTest
    @ValueSource(strings = {"", "m", " m "})
    void needsAtLeastTwoCharacters(String typed) {
        HttpResponse<String> response = search(typed);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).isEqualTo("""
                {"code":"BAD_REQUEST","message":"Type at least 2 characters of the stop's name"}""");
    }

    private List<String> namesFor(String typed) {
        HttpResponse<String> response = search(typed);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return parse(response).get("stops").valueStream().map(stop -> stop.get("name").stringValue()).toList();
    }

    private HttpResponse<String> search(String typed) {
        return get("/api/stops?name=" + URLEncoder.encode(typed, StandardCharsets.UTF_8));
    }
}
