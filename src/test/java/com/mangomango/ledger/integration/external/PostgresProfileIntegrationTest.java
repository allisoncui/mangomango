// Generated using Claude Code.

package com.mangomango.ledger.integration.external;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangomango.ledger.catalog.ModelPriceRepository;
import com.mangomango.ledger.metrics.Granularity;
import com.mangomango.ledger.metrics.MetricsQuery;
import com.mangomango.ledger.metrics.MetricsService;
import com.mangomango.ledger.support.PostgresTestDatabase;
import com.mangomango.ledger.usage.LogUsageRequest;
import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * External integration with the database at startup: the whole application booted with the
 * {@code postgres} profile, as it runs in production, against a real, empty PostgreSQL database.
 *
 * <p>Checks how the service uses the database before any request arrives: the profile's
 * {@code DB_URL}, {@code DB_USER} and {@code DB_PASSWORD} settings in {@code application.yml}
 * reach the PostgreSQL driver, Hibernate ({@code ddl-auto: update}) creates every table, and
 * {@code CatalogSeeder} fills the empty catalog. A report then makes the full trip through the
 * services into PostgreSQL and back.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("postgres")
class PostgresProfileIntegrationTest {

  private static String databaseUrl;

  @Autowired DataSource dataSource;
  @Autowired JdbcTemplate jdbc;
  @Autowired ModelPriceRepository priceRepository;
  @Autowired UsageService usageService;
  @Autowired MetricsService metricsService;

  @DynamicPropertySource
  static void usePostgres(DynamicPropertyRegistry registry) {
    databaseUrl = PostgresTestDatabase.newDatabase("profile");
    registry.add("DB_URL", () -> databaseUrl);
    registry.add("DB_USER", () -> PostgresTestDatabase.USER);
    registry.add("DB_PASSWORD", () -> PostgresTestDatabase.PASSWORD);
  }

  @Test
  void profileSettingsConnectThePostgresDriverToTheConfiguredDatabase() throws SQLException {
    try (Connection connection = dataSource.getConnection()) {
      assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
      assertThat(connection.getMetaData().getURL()).isEqualTo(databaseUrl);
    }
  }

  @Test
  void hibernateCreatesEveryTableTheEntitiesNeed() {
    List<String> tables = jdbc.queryForList(
        "select table_name from information_schema.tables where table_schema = 'public'",
        String.class);

    assertThat(tables).contains("usage_event", "model_price", "budget_rule",
        "budget_rule_threshold", "budget_alert");
  }

  @Test
  void sampleCatalogIsSeededIntoTheEmptyDatabase() {
    assertThat(priceRepository.count()).isEqualTo(8);
  }

  @Test
  void reportIsStoredInPostgresAndReadBackByMetrics() {
    Instant at = Instant.now().minus(1, ChronoUnit.MINUTES);
    usageService.log("acme", null, new LogUsageRequest("openai", "gpt-4o", 100_000L, 20_000L, null,
        "pg-round-trip", at, 700L, RequestStatus.SUCCESS, "bot"));

    var summary = metricsService.summarize("acme", new MetricsQuery(at.minusSeconds(60),
        at.plusSeconds(60), null, null, "bot", null, Granularity.HOURLY, null));

    assertThat(summary.totals().requestCount()).isEqualTo(1);
    assertThat(summary.totals().totalCost()).isEqualByComparingTo("0.45");
    assertThat(jdbc.queryForObject("select count(*) from usage_event", Integer.class))
        .isEqualTo(1);
  }
}
