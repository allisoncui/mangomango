// Generated using Claude Code.

package com.mangomango.ledger;

import com.mangomango.ledger.support.PostgresTestDatabase;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * External integration with the database, reusing the API test suite: inherits every test in
 * {@link LedgerApiTest} and runs it over HTTP against a real PostgreSQL server instead of the
 * embedded H2 stand-in. The server is configured the way production is, through the
 * {@code postgres} profile in {@code application.yml} and its {@code DB_URL}, {@code DB_USER} and
 * {@code DB_PASSWORD} settings, which point at a fresh database from
 * {@link PostgresTestDatabase}.
 */
@ActiveProfiles("postgres")
class LedgerApiPostgresTest extends LedgerApiTest {

  @DynamicPropertySource
  static void usePostgres(DynamicPropertyRegistry registry) {
    String url = PostgresTestDatabase.newDatabase("ledger_api");
    registry.add("DB_URL", () -> url);
    registry.add("DB_USER", () -> PostgresTestDatabase.USER);
    registry.add("DB_PASSWORD", () -> PostgresTestDatabase.PASSWORD);
  }
}
