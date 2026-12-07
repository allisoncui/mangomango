// Generated using Claude Code.

package com.mangomango.ledger.integration.external;

import com.mangomango.ledger.support.PostgresTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * External integration with the database: runs every {@link RepositoryContractTest} case against
 * a real PostgreSQL server, the production database. The server is started from Maven-fetched
 * binaries by {@link PostgresTestDatabase} (no Docker needed), and this class gets its own empty
 * database on it, whose schema Hibernate creates from the entity mappings as in production.
 */
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PostgresRepositoryIntegrationTest extends RepositoryContractTest {

  @DynamicPropertySource
  static void usePostgres(DynamicPropertyRegistry registry) {
    String url = PostgresTestDatabase.newDatabase("repositories");
    registry.add("spring.datasource.url", () -> url);
    registry.add("spring.datasource.username", () -> PostgresTestDatabase.USER);
    registry.add("spring.datasource.password", () -> PostgresTestDatabase.PASSWORD);
  }
}
