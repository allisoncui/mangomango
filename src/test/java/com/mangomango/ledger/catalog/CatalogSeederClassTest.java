// Generated using Claude Code.

package com.mangomango.ledger.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mangomango.ledger.common.LedgerProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Class test for {@link CatalogSeeder}: {@code run} and its private {@code seed} helper, with the
 * repository replaced by a mock. CatalogSeederIntegrationTest repeats the startup case against a
 * real database.
 */
class CatalogSeederClassTest {

  private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");

  private ModelPriceRepository repository;
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

  @BeforeEach
  void setUp() {
    repository = mock(ModelPriceRepository.class);
  }

  private CatalogSeeder seeder(boolean enabled) {
    return new CatalogSeeder(repository, new LedgerProperties(Set.of("admin"), enabled, 30),
        clock);
  }

  @Test
  void emptyCatalogIsSeededWithVersionOneOfEachSampleModel() {
    when(repository.count()).thenReturn(0L, 8L);

    seeder(true).run(null);

    ArgumentCaptor<ModelPrice> saved = ArgumentCaptor.forClass(ModelPrice.class);
    verify(repository, times(8)).save(saved.capture());
    List<ModelPrice> prices = saved.getAllValues();
    assertThat(prices).extracting(p -> p.key().toString()).containsExactly(
        "openai/gpt-4o", "openai/gpt-4o-mini", "anthropic/claude-sonnet-4",
        "anthropic/claude-haiku-3.5", "google/gemini-2.0-flash", "google/gemini-2.5-pro",
        "anthropic/claude-sonnet-4-6", "anthropic/claude-haiku-4-5");
    assertThat(prices).allSatisfy(p -> {
      assertThat(p.getVersion()).isEqualTo(1);
      assertThat(p.getEffectiveFrom()).isEqualTo(Instant.parse("2025-01-01T00:00:00Z"));
      assertThat(p.getCreatedAt()).isEqualTo(NOW);
      assertThat(p.getCachedInputPricePerMillion()).isNotNull();
    });
    assertThat(prices.get(0).getInputPricePerMillion()).isEqualByComparingTo("2.50");
    assertThat(prices).extracting(ModelPrice::getRetiredAt).containsExactly(
        null, null, Instant.parse("2026-06-15T00:00:00Z"), Instant.parse("2026-02-19T00:00:00Z"),
        Instant.parse("2026-06-01T00:00:00Z"), null, null, null);
  }

  @Test
  void catalogWithEntriesIsLeftAlone() {
    when(repository.count()).thenReturn(1L);

    seeder(true).run(null);

    verify(repository, never()).save(any());
  }

  @Test
  void disabledSeedingNeverTouchesTheRepository() {
    seeder(false).run(null);

    verify(repository, never()).count();
    verify(repository, never()).save(any());
  }
}
