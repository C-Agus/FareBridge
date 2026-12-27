package com.farebridge;

import com.farebridge.accounts.Role;
import com.farebridge.network.NetworkTest;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the whole API, and sends it real HTTP requests. They look as if they came over HTTPS through the proxy of a
 * host, because the API refuses anything else (NFR-13).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class ApiTest extends NetworkTest {

    /** What such a proxy adds. */
    static final String[] OVER_HTTPS = {"X-Forwarded-Proto", "https"};

    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper json;

    /** The path includes the query, already URL-encoded. */
    protected HttpResponse<String> get(String path) {
        return send("GET", path);
    }

    /** Headers are given as name, value, name, value. */
    protected HttpResponse<String> send(String method, String path, String... headers) {
        return exchange(method, path, Stream.concat(Stream.of(OVER_HTTPS), Stream.of(headers)).toArray(String[]::new));
    }

    protected HttpResponse<String> sendOverHttp(String method, String path, String... headers) {
        return exchange(method, path, headers);
    }

    private HttpResponse<String> exchange(String method, String path, String... headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (headers.length > 0) {
            request.headers(headers);
        }
        try {
            return CLIENT.send(request.build(), BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Sends the path exactly as given, which {@link #get} refuses to do if it isn't a valid address. */
    protected String getRaw(String path) {
        try (Socket socket = new Socket("localhost", port)) {
            String request = "GET " + path + " HTTP/1.1\r\nHost: localhost\r\nX-Forwarded-Proto: https\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A browser that nobody has used yet. */
    protected TestBrowser newBrowser() {
        return new TestBrowser("http://localhost:" + port, OVER_HTTPS);
    }

    protected TestBrowser newBrowserOverHttp() {
        return new TestBrowser("http://localhost:" + port);
    }

    /** A browser in which a new user with this role is signed in. */
    protected TestBrowser signedIn(Role role) {
        TestBrowser browser = newBrowser();
        String email = role.name().toLowerCase(Locale.ROOT) + "@example.com";
        HttpResponse<String> response = browser.register("Sam", email, TestBrowser.PASSWORD);
        if (response.statusCode() != 201) {
            throw new IllegalStateException("Could not register: " + response.body());
        }
        jdbc.sql("UPDATE users SET role = :role WHERE email = :email")
                .param("role", role.name())
                .param("email", email)
                .update();
        browser.signIn(email, TestBrowser.PASSWORD); // The session from registering was a rider's.
        return browser;
    }

    protected JsonNode parse(HttpResponse<String> response) {
        return json.readTree(response.body());
    }
}
