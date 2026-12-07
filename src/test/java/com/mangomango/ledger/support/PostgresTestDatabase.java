// Generated using Claude Code.

package com.mangomango.ledger.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One real PostgreSQL server per test JVM, started from binaries Maven downloads (no Docker
 * needed). Each caller gets its own empty database on it, so test classes never see each
 * other's rows.
 */
public final class PostgresTestDatabase {

  /** Superuser of the embedded server; it accepts connections without checking the password. */
  public static final String USER = "postgres";

  /** Password sent to the embedded server. */
  public static final String PASSWORD = "postgres";

  private static final AtomicInteger COUNTER = new AtomicInteger();
  private static EmbeddedPostgres server;

  private PostgresTestDatabase() {}

  /**
   * Creates a new empty database and returns its JDBC URL.
   *
   * @param prefix lower-case letters and underscores, used to make the name readable in logs
   */
  public static synchronized String newDatabase(String prefix) {
    EmbeddedPostgres postgres = server();
    String name = prefix + "_" + COUNTER.incrementAndGet();
    try (Connection connection = postgres.getPostgresDatabase().getConnection();
        Statement statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE " + name);
    } catch (SQLException ex) {
      throw new IllegalStateException("Could not create test database " + name, ex);
    }
    return postgres.getJdbcUrl(USER, name);
  }

  private static EmbeddedPostgres server() {
    if (server == null) {
      try {
        server = EmbeddedPostgres.start();
      } catch (IOException ex) {
        throw new UncheckedIOException("Could not start embedded PostgreSQL", ex);
      }
      EmbeddedPostgres started = server;
      Runtime.getRuntime().addShutdownHook(new Thread(() -> {
        try {
          started.close();
        } catch (IOException ex) {
          // The JVM is exiting; nothing useful can be done with a failed shutdown.
        }
      }));
    }
    return server;
  }
}
