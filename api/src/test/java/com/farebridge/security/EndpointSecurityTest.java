package com.farebridge.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.ApiTest;
import com.farebridge.TestBrowser;
import com.farebridge.accounts.Role;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

/** NFR-02, NFR-12 and ACC-03, on every endpoint that the API has, plus a few that exist only here. */
@Import(EndpointSecurityTest.NewEndpoints.class)
class EndpointSecurityTest extends ApiTest {

    /** The only endpoints that work without signing in. Adding one here needs a change to NFR-02 in the backlog. */
    private static final Set<String> PUBLIC =
            Set.of("GET /api/health", "GET /api/stops", "GET /api/itineraries", "POST /api/accounts", "POST /api/session");

    private static final Set<RequestMethod> READS = Set.of(RequestMethod.GET, RequestMethod.HEAD, RequestMethod.OPTIONS);

    @Autowired
    private List<RequestMappingInfoHandlerMapping> mappings;

    /** Stands for what a developer adds without thinking of security, and for the areas that S4 fills. */
    @RestController
    @TestConfiguration
    static class NewEndpoints {

        private final AtomicInteger changes = new AtomicInteger();

        @GetMapping({"/api/new", "/api/new/{id}", "/api/operator/new", "/api/admin/new"})
        String read() {
            return "done";
        }

        @PostMapping({"/api/new", "/api/operator/new", "/api/admin/new"})
        int change() {
            return changes.incrementAndGet();
        }
    }

    @Autowired
    private NewEndpoints newEndpoints;

    /** The list below must be complete, or the other tests prove nothing. */
    @Test
    void findsEveryEndpoint() {
        assertThat(endpoints())
                .containsAll(PUBLIC)
                .contains("GET /api/session", "DELETE /api/session", "GET /api/new", "GET /api/new/1", "POST /api/new");
    }

    /** NFR-02, criterion 1, and ACC-03, criterion 2. The token is valid, so only the session is missing. */
    @Test
    void everyEndpointNeedsASessionUnlessItIsOnTheList() {
        for (String endpoint : endpoints()) {
            HttpResponse<String> response = call(newBrowser(), endpoint);

            if (PUBLIC.contains(endpoint)) {
                assertThat(response.body()).as(endpoint).doesNotContain("NOT_SIGNED_IN");
            } else {
                assertThat(response.statusCode()).as(endpoint).isEqualTo(401);
                assertThat(response.body())
                        .as(endpoint)
                        .isEqualTo("{\"code\":\"NOT_SIGNED_IN\",\"message\":\"Sign in to continue\"}");
            }
        }
        assertThat(newEndpoints.changes).hasValue(0);
    }

    /** NFR-12, criteria 1 and 2. The browser sends the session, but the other website can't read the token. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "00000000-0000-0000-0000-000000000000"})
    void everyEndpointThatChangesDataRefusesAForgedRequest(String guessedToken) {
        TestBrowser admin = signedIn(Role.PLATFORM_ADMIN); // May call the most, apart from the operator area.
        TestBrowser staff = signedIn(Role.OPERATOR_STAFF);
        List<String> changing = endpoints().stream().filter(EndpointSecurityTest::changesData).toList();
        assertThat(changing).contains("POST /api/accounts", "POST /api/session", "DELETE /api/session", "POST /api/new");

        for (String endpoint : changing) {
            TestBrowser victim = endpoint.contains("/api/operator/") ? staff : admin;
            String[] parts = endpoint.split(" ");
            // Valid for registering and for signing in, so that only the token is wrong.
            HttpResponse<String> response = victim.sendForged(parts[0], parts[1], """
                    {"name": "Eve", "email": "eve@example.com", "password": "%s"}""".formatted(TestBrowser.PASSWORD),
                    guessedToken);

            assertThat(response.statusCode()).as(endpoint).isEqualTo(403);
            assertThat(parse(response).get("code").asString()).as(endpoint).isEqualTo("UNVERIFIED_REQUEST");
        }

        assertThat(newEndpoints.changes).hasValue(0);
        assertThat(rowsIn("users")).isEqualTo(2);
        assertThat(admin.get("/api/session").statusCode()).as("still signed in").isEqualTo(200);
    }

    /** NFR-12: the same request with the token works, so the token is what the test above is about. */
    @Test
    void theWebClientsOwnRequestsAreAccepted() {
        int before = newEndpoints.changes.get();

        assertThat(call(signedIn(Role.RIDER), "POST /api/new").statusCode()).isEqualTo(200);

        assertThat(newEndpoints.changes.getAndSet(before)).isEqualTo(before + 1);
    }

    /** ACC-03, criterion 1, for each role in each area. */
    @ParameterizedTest
    @CsvSource({
        "RIDER,          403, 403",
        "OPERATOR_STAFF, 200, 403",
        "PLATFORM_ADMIN, 403, 200"
    })
    void eachRoleHasItsOwnArea(Role role, int operatorArea, int adminArea) {
        int before = newEndpoints.changes.get();
        TestBrowser browser = signedIn(role);

        for (String method : List.of("GET", "POST")) {
            assertArea(call(browser, method + " /api/operator/new"), operatorArea);
            assertArea(call(browser, method + " /api/admin/new"), adminArea);
            assertThat(call(browser, method + " /api/new").statusCode()).isEqualTo(200);
        }
        newEndpoints.changes.set(before);
    }

    /** ACC-03: the role is read for each request, so losing it counts at once. */
    @Test
    void aChangedRoleCountsAtOnce() {
        TestBrowser browser = signedIn(Role.PLATFORM_ADMIN);
        assertThat(browser.get("/api/admin/new").statusCode()).isEqualTo(200);

        jdbc.sql("UPDATE users SET role = 'RIDER'").update();

        assertThat(browser.get("/api/admin/new").statusCode()).isEqualTo(403);
    }

    private static void assertArea(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        if (status == 403) {
            assertThat(response.body())
                    .isEqualTo("{\"code\":\"FORBIDDEN\",\"message\":\"Your account can't do this\"}");
        }
    }

    private static HttpResponse<String> call(TestBrowser browser, String endpoint) {
        String[] parts = endpoint.split(" ");
        return browser.send(parts[0], parts[1], null);
    }

    private static boolean changesData(String endpoint) {
        return !READS.contains(RequestMethod.valueOf(endpoint.split(" ")[0]));
    }

    /** Each as "METHOD /path", from Spring's own tables, with 1 in place of a variable such as {id}. */
    private Set<String> endpoints() {
        Set<String> endpoints = new TreeSet<>();
        for (RequestMappingInfoHandlerMapping mapping : mappings) {
            for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
                Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                for (String path : info.getPatternValues()) {
                    String address = path.replaceAll("\\{[^}]*}|\\*+", "1");
                    // An endpoint without a method accepts all of them, so it can change data too.
                    for (RequestMethod method : methods.isEmpty() ? Set.of(RequestMethod.GET, RequestMethod.POST) : methods) {
                        endpoints.add(method + " " + address);
                    }
                }
            }
        }
        return endpoints;
    }
}
