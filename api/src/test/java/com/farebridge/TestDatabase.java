package com.farebridge;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/**
 * A new, empty PostgreSQL database for a test, dropped when closed.
 *
 * <p>The server is the one from {@code docker compose up -d --wait db} unless TEST_DB_SERVER, DB_USER and
 * DB_PASSWORD say otherwise. Tests never touch the development database on that server.
 */
public final class TestDatabase implements AutoCloseable {

    public static final String USER = env("DB_USER", "farebridge");
    public static final String PASSWORD = env("DB_PASSWORD", "farebridge");
    private static final String SERVER = env("TEST_DB_SERVER", "jdbc:postgresql://localhost:5432/");

    private final String name = "test_" + UUID.randomUUID().toString().replace("-", "");

    public TestDatabase() {
        onServer("CREATE DATABASE " + name);
    }

    public String url() {
        return SERVER + name;
    }

    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url(), USER, PASSWORD);
    }

    @Override
    public void close() {
        onServer("DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
    }

    private static void onServer(String sql) {
        try (Connection c = DriverManager.getConnection(SERVER + "postgres", USER, PASSWORD);
                Statement s = c.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "Tests need PostgreSQL at " + SERVER + " (start it with: docker compose up -d --wait db)", e);
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
