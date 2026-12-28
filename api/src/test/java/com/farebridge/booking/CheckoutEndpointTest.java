package com.farebridge.booking;

import static com.farebridge.network.TransportMode.BUS;
import static org.assertj.core.api.Assertions.assertThat;

import com.farebridge.ApiTest;
import com.farebridge.TestBrowser;
import com.farebridge.accounts.Role;
import com.farebridge.money.Money;
import com.farebridge.network.NewOperator;
import com.farebridge.network.NewRoute;
import com.farebridge.network.NewScheduledTrip;
import com.farebridge.network.OperatorFare;
import java.net.http.HttpResponse;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** BKG-01, BKG-02, BKG-04 and BKG-05: GET /api/checkout, GET /api/checkout/{id}, POST /api/bookings and GET /api/bookings/{reference}, with the API's own clock. */
class CheckoutEndpointTest extends ApiTest {

    private static final String CHECKOUT_ID = "0b0e2c4e-6f0a-4c39-8f0f-2f6d3a1f7c55";

    /** A Monday, so far away that it won't have left. */
    private static final String RIDE = "1_2099-01-05_1_2";

    private static final String RIDE_THAT_LEFT = "1_2020-01-06_1_2";

    @BeforeEach
    void saveABus() {
        long bus = operators.save(new NewOperator("City Bus", Set.of(BUS), "info@operator.example")).id();
        fares.save(new OperatorFare(bus, LocalDate.of(2020, 1, 1), Money.usd(125)));
        long route = routes.save(new NewRoute(bus, BUS, List.of(stop("Tallahassee"), stop("Pensacola", CENTRAL)))).id();
        trips.save(new NewScheduledTrip(route, EnumSet.allOf(DayOfWeek.class), List.of(540, 720)));
    }

    /** BKG-01, criteria 2 and 3: the whole reply. Each time has its date, and is local to its stop, with its time zone. */
    @Test
    void showsWhatTheRiderBuysAndWhoGetsTheMoney() {
        HttpResponse<String> response = signedIn(Role.RIDER).get("/api/checkout?ride=" + RIDE);

        assertThat(response.statusCode()).isEqualTo(200);
        String fingerprint = parse(response).get("fingerprint").asString();
        assertThat(fingerprint).matches("[0-9a-f]{64}");
        assertThat(response.body()).isEqualTo("""
                {"legs":[{"ride":"1_2099-01-05_1_2",\
                "operator":{"id":1,"name":"City Bus"},"mode":"BUS",\
                "from":{"id":1,"name":"Tallahassee","description":null,"timeZone":"America/New_York"},\
                "to":{"id":2,"name":"Pensacola","description":null,"timeZone":"America/Chicago"},\
                "departure":"2099-01-05T09:00:00-05:00","arrival":"2099-01-05T11:00:00-06:00",\
                "fare":{"cents":125,"currency":"USD"}}],\
                "total":{"cents":125,"currency":"USD"},"commissionBasisPoints":1000,\
                "operatorShares":[{"operator":{"id":1,"name":"City Bus"},"amount":{"cents":112,"currency":"USD"}}],\
                "platformFee":{"cents":13,"currency":"USD"},"fingerprint":"%s"}""".formatted(fingerprint));
    }

    /** BKG-01, criterion 2: each ride is a parameter of its own, in travel order. */
    @Test
    void aTripCanHaveSeveralRides() {
        long route = routes.save(new NewRoute(1, BUS, List.of(2L, 1L))).id();
        trips.save(new NewScheduledTrip(route, EnumSet.allOf(DayOfWeek.class), List.of(700, 880)));

        JsonNode checkout = parse(signedIn(Role.RIDER).get("/api/checkout?ride=" + RIDE + "&ride=2_2099-01-05_1_2"));

        assertThat(checkout.get("legs").get(0).get("ride").asString()).isEqualTo(RIDE);
        assertThat(checkout.get("legs").get(1).get("ride").asString()).isEqualTo("2_2099-01-05_1_2");
        assertThat(checkout.get("total").get("cents").asLong()).isEqualTo(250);
        assertThat(checkout.get("platformFee").get("cents").asLong()).isEqualTo(26);
    }

    /** BKG-01, criterion 4. */
    @Test
    void aTripThatHasLeftIsRefusedWithTheReason() {
        assertError(
                signedIn(Role.RIDER).get("/api/checkout?ride=" + RIDE_THAT_LEFT),
                409,
                "TRIP_DEPARTED",
                "This trip has already left, so it can't be booked. Search for a later one");
    }

    @Test
    void aTripThatDoesNotExistIsRefused() {
        assertError(
                signedIn(Role.RIDER).get("/api/checkout?ride=99_2099-01-05_1_2"),
                409,
                "TRIP_UNAVAILABLE",
                "This trip can't be booked any more. Search again");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "?ride=",
                "?ride=1",
                "?ride=1_2099-02-30_1_2",
                "?ride=" + RIDE + "&ride=" + RIDE + "&ride=" + RIDE + "&ride=" + RIDE
            })
    void anAddressThatNamesNoTripIsABadRequest(String query) {
        HttpResponse<String> response = signedIn(Role.RIDER).get("/api/checkout" + query);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(parse(response).get("code").asString()).isEqualTo("BAD_REQUEST");
    }

    /** BKG-02, criterion 1, and BKG-04, criterion 1: the second answer is the same as the first. */
    @Test
    void payingTwiceForOneCheckoutGivesOneBooking() {
        TestBrowser browser = signedIn(Role.RIDER);
        String payment = payment(browser, "TEST_CARD_APPROVED");

        HttpResponse<String> first = browser.send("POST", "/api/bookings", payment);
        HttpResponse<String> second = browser.send("POST", "/api/bookings", payment);

        assertThat(first.statusCode()).as(first.body()).isEqualTo(201);
        assertThat(parse(first).get("reference").asString()).matches("[2-9A-Z]{8}");
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(rowsIn("bookings WHERE status = 'CONFIRMED'")).isEqualTo(1);
        assertThat(rowsIn("payments")).isEqualTo(1);
    }

    /** BKG-04: a rider who never got the answer can find out what became of the payment. Another rider can't. */
    @Test
    void tellsWhatBecameOfACheckout() {
        TestBrowser browser = signedIn(Role.RIDER);
        String address = "/api/checkout/" + CHECKOUT_ID;
        assertThat(browser.get(address).body()).isEqualTo("{\"status\":\"NONE\",\"reference\":null}");

        String reference = book(browser);
        assertThat(browser.get(address).body())
                .isEqualTo("{\"status\":\"CONFIRMED\",\"reference\":\"" + reference + "\"}");
        assertThat(anotherRider().get(address).body()).isEqualTo("{\"status\":\"NONE\",\"reference\":null}");

        jdbc.sql("UPDATE bookings SET status = 'PENDING'").update();
        assertThat(browser.get(address).body()).isEqualTo("{\"status\":\"PENDING\",\"reference\":null}");
        assertThat(browser.get("/api/checkout/1").statusCode()).isEqualTo(400);
    }

    private TestBrowser anotherRider() {
        jdbc.sql("""
                        INSERT INTO users (name, email, password_hash, role)
                        SELECT 'Kim', 'kim@example.com', password_hash, role FROM users""")
                .update();
        TestBrowser browser = newBrowser();
        browser.signIn("kim@example.com", TestBrowser.PASSWORD);
        return browser;
    }

    /** BKG-05, criteria 1 and 2: the whole reply, as it was sold, but with the names of today (D28). */
    @Test
    void theTicketShowsWhatWasBooked() {
        TestBrowser browser = signedIn(Role.RIDER);
        String reference = book(browser);
        jdbc.sql("UPDATE operator_fares SET amount_cents = 999").update();
        jdbc.sql("UPDATE stops SET time_zone = 'America/Denver', name = name || ' Plaza'").update();

        HttpResponse<String> response = browser.get("/api/bookings/" + reference);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("""
                {"reference":"%s","legs":[{"operator":{"id":1,"name":"City Bus"},"mode":"BUS",\
                "from":{"id":1,"name":"Tallahassee Plaza","description":null,"timeZone":"America/New_York"},\
                "to":{"id":2,"name":"Pensacola Plaza","description":null,"timeZone":"America/Chicago"},\
                "departure":"2099-01-05T09:00:00-05:00","arrival":"2099-01-05T11:00:00-06:00",\
                "fare":{"cents":125,"currency":"USD"}}],"total":{"cents":125,"currency":"USD"}}""".formatted(reference));
    }

    /** BKG-05: nobody else's, and nothing that wasn't paid for. The answer doesn't tell that it exists. */
    @Test
    void thereIsNoTicketForAnotherRiderOrAnUnpaidBooking() {
        TestBrowser browser = signedIn(Role.RIDER);
        String reference = book(browser);

        assertNoTicket(anotherRider(), reference);
        assertNoTicket(browser, "22222222");
        jdbc.sql("UPDATE bookings SET status = 'PENDING'").update();
        assertNoTicket(browser, reference);
    }

    private void assertNoTicket(TestBrowser browser, String reference) {
        assertError(
                browser.get("/api/bookings/" + reference),
                404,
                "TICKET_NOT_FOUND",
                "You have no ticket with this booking reference");
    }

    private String book(TestBrowser browser) {
        HttpResponse<String> response = browser.send("POST", "/api/bookings", payment(browser, "TEST_CARD_APPROVED"));
        return parse(response).get("reference").asString();
    }

    /** BKG-02, criterion 2. */
    @Test
    void aDeclineIsExplainedAndNothingIsBooked() {
        TestBrowser browser = signedIn(Role.RIDER);

        assertError(
                browser.send("POST", "/api/bookings", payment(browser, "TEST_CARD_DECLINED")),
                402,
                "PAYMENT_DECLINED",
                "Your payment was declined, so nothing was booked. Try again, or pay in another way");
        assertThat(rowsIn("bookings")).isZero();
    }

    /** BKG-02: each row leaves out or breaks one part of a payment. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "\"checkoutId\":\"" + CHECKOUT_ID + "\"  | \"checkoutId\":null",
        "\"checkoutId\":\"" + CHECKOUT_ID + "\"  | \"checkoutId\":\"1\"",
        "[\"" + RIDE + "\"]                      | null",
        "[\"" + RIDE + "\"]                      | []",
        "[\"" + RIDE + "\"]                      | [null]",
        "[\"" + RIDE + "\"]                      | [\"1\"]",
        "\"fingerprint\"                         | \"other\"",
        "\"TEST_CARD_APPROVED\"                  | null",
        "\"TEST_CARD_APPROVED\"                  | \"4242424242424242\""
    })
    void anIncompletePaymentIsABadRequest(String part, String replacement) {
        TestBrowser browser = signedIn(Role.RIDER);
        String payment = payment(browser, "TEST_CARD_APPROVED");
        assertThat(payment).contains(part);

        HttpResponse<String> response = browser.send("POST", "/api/bookings", payment.replace(part, replacement));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(rowsIn("bookings")).isZero();
    }

    /** ACC-03: only riders buy trips. */
    @ParameterizedTest
    @EnumSource(value = Role.class, names = "RIDER", mode = EnumSource.Mode.EXCLUDE)
    void otherRolesCannotBook(Role role) {
        TestBrowser browser = signedIn(role);

        assertError(browser.get("/api/checkout?ride=" + RIDE), 403, "FORBIDDEN", "Your account can't do this");
        assertError(browser.send("POST", "/api/bookings", "{}"), 403, "FORBIDDEN", "Your account can't do this");
        assertError(browser.get("/api/checkout/" + CHECKOUT_ID), 403, "FORBIDDEN", "Your account can't do this");
        assertError(browser.get("/api/bookings/K7QF2MXT"), 403, "FORBIDDEN", "Your account can't do this");
    }

    private String payment(TestBrowser browser, String method) {
        JsonNode checkout = parse(browser.get("/api/checkout?ride=" + RIDE));
        return "{\"checkoutId\":\"%s\",\"rides\":[\"%s\"],\"fingerprint\":\"%s\",\"paymentMethod\":\"%s\"}"
                .formatted(CHECKOUT_ID, RIDE, checkout.get("fingerprint").asString(), method);
    }

    private void assertError(HttpResponse<String> response, int status, String code, String message) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(parse(response).get("code").asString()).isEqualTo(code);
        assertThat(parse(response).get("message").asString()).isEqualTo(message);
    }
}
