package com.farebridge;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Behaves like the web client in a browser: keeps cookies, and repeats the XSRF-TOKEN cookie in a header. Its cookies
 * can be read and changed, which a real browser wouldn't allow.
 */
public final class TestBrowser {

    public static final String PASSWORD = "correct horse battery";
    public static final String SESSION = "SESSION";
    public static final String TOKEN = "XSRF-TOKEN";

    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    public final Map<String, String> cookies = new TreeMap<>();

    private final String origin;
    private final String[] headersOfProxy;

    /** @param headersOfProxy what the proxy of the host adds to each request: name, value, name, value */
    TestBrowser(String origin, String... headersOfProxy) {
        this.origin = origin;
        this.headersOfProxy = headersOfProxy;
    }

    public HttpResponse<String> get(String path) {
        return send("GET", path, null);
    }

    public HttpResponse<String> register(String name, String email, String password) {
        return send("POST", "/api/accounts", """
                {"name": "%s", "email": "%s", "password": "%s"}""".formatted(name, email, password));
    }

    public HttpResponse<String> signIn(String email, String password) {
        return send("POST", "/api/session", """
                {"email": "%s", "password": "%s"}""".formatted(email, password));
    }

    public HttpResponse<String> signOut() {
        return send("DELETE", "/api/session", null);
    }

    /** With the token, as the web client does. The body is JSON, or null. Headers are name, value, name, value. */
    public HttpResponse<String> send(String method, String path, String json, String... headers) {
        if (!cookies.containsKey(TOKEN)) {
            exchange("GET", "/api/health", null, null); // Any reply brings the cookie.
        }
        return exchange(method, path, json, cookies.get(TOKEN), headers);
    }

    /** What another website can cause: the browser adds the cookies, but the site can't read them for the header. */
    public HttpResponse<String> sendForged(String method, String path, String json, String guessedToken) {
        return exchange(method, path, json, guessedToken);
    }

    private HttpResponse<String> exchange(String method, String path, String json, String token, String... headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(origin + path))
                .method(method, json == null ? BodyPublishers.noBody() : BodyPublishers.ofString(json));
        if (json != null) {
            request.header("Content-Type", "application/json");
        }
        if (token != null) {
            request.header("X-XSRF-TOKEN", token);
        }
        if (!cookies.isEmpty()) {
            request.header("Cookie", cookies.entrySet().stream()
                    .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                    .collect(Collectors.joining("; ")));
        }
        if (headersOfProxy.length > 0) {
            request.headers(headersOfProxy);
        }
        if (headers.length > 0) {
            request.headers(headers);
        }
        try {
            HttpResponse<String> response = CLIENT.send(request.build(), BodyHandlers.ofString());
            response.headers().allValues("Set-Cookie").forEach(this::keep);
            return response;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void keep(String setCookie) {
        String[] pair = setCookie.split(";", 2)[0].split("=", 2);
        if (pair[1].isEmpty() || setCookie.contains("Max-Age=0")) {
            cookies.remove(pair[0]);
        } else {
            cookies.put(pair[0], pair[1]);
        }
    }
}
