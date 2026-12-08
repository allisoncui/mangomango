// Generated using Claude Code.

package com.mangomango.ledger.integration.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangomango.ledger.catalog.CatalogSeeder;
import com.mangomango.ledger.catalog.CatalogService;
import com.mangomango.ledger.catalog.ModelKey;
import com.mangomango.ledger.catalog.ModelPrice;
import com.mangomango.ledger.catalog.ModelPriceRepository;
import com.mangomango.ledger.usage.LogUsageRequest;
import com.mangomango.ledger.usage.LogUsageResponse;
import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Internal integration: the sample catalog loaded at startup.
 *
 * <p>Integrates {@code CatalogSeeder} (a Spring Boot {@code ApplicationRunner}) with
 * {@code LedgerProperties} ({@code ledger.seed-catalog}), {@code ModelPriceRepository},
 * {@code CatalogService} and {@code UsageService}: the seeder runs when the context starts, and
 * the services can use what it stored. Reuses the cases of CatalogSeederClassTest, with the
 * mocked repository replaced by a real database. Runs on its own empty in-memory database,
 * because seeding only happens when the catalog is empty.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = {
      "ledger.seed-catalog=true",
      "spring.datasource.url=jdbc:h2:mem:seeder-integration;DB_CLOSE_DELAY=-1"
    })
class CatalogSeederIntegrationTest {

  @Autowired CatalogSeeder seeder;
  @Autowired CatalogService catalogService;
  @Autowired ModelPriceRepository priceRepository;
  @Autowired UsageService usageService;

  @Test
  void emptyCatalogIsSeededWhenTheApplicationStarts() {
    // The three retired sample models are stored but are not current.
    assertThat(catalogService.activeModels()).extracting(p -> p.key().toString())
        .containsExactly("anthropic/claude-haiku-4-5", "anthropic/claude-sonnet-4-6",
            "google/gemini-2.5-pro", "openai/gpt-4o", "openai/gpt-4o-mini");
    assertThat(catalogService.activeModel(ModelKey.of("anthropic", "claude-sonnet-4"))
        .getRetiredAt()).isEqualTo(Instant.parse("2026-06-15T00:00:00Z"));
    ModelPrice gpt = catalogService.activeModel(ModelKey.of("openai", "gpt-4o"));
    assertThat(gpt.getInputPricePerMillion()).isEqualByComparingTo("2.50");
    assertThat(gpt.getVersion()).isEqualTo(1);
  }

  @Test
  void runningTheSeederAgainAddsNothing() {
    seeder.run(null);

    assertThat(priceRepository.count()).isEqualTo(8);
  }

  @Test
  void seededPricesCanPriceReportedUsage() {
    LogUsageResponse response = usageService.log("acme", null, new LogUsageRequest("openai",
        "gpt-4o", 100_000L, 20_000L, null, "seed-check",
        Instant.now().minus(1, ChronoUnit.MINUTES), 500L, RequestStatus.SUCCESS, null));

    assertThat(response.cost()).isEqualByComparingTo("0.45");
  }
}
