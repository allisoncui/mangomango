// Generated using Claude Code.

package com.mangomango.ledger.integration.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangomango.ledger.common.ConflictException;
import com.mangomango.ledger.common.ValidationException;
import com.mangomango.ledger.usage.LogUsageRequest;
import com.mangomango.ledger.usage.LogUsageResponse;
import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageEvent;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Internal integration: logging usage, pricing it from the catalog, and storing it.
 *
 * <p>Integrates {@code UsageService} with {@code CatalogService} (price lookup by request time),
 * {@code CostCalculator}, {@code ModelPriceRepository} and {@code UsageEventRepository}, all
 * real. The data is shared: prices written through the catalog service decide what the usage
 * service stores. Reuses the scenarios of {@code UsageServiceTest} and UsageServiceClassTest,
 * with their mocked catalog and in-memory repository replaced by the real beans.
 */
class UsagePricingIntegrationTest extends InternalIntegrationTestBase {

  private static final Instant SEPTEMBER = Instant.parse("2026-09-15T12:00:00Z");
  private static final Instant OCTOBER = Instant.parse("2026-10-10T12:00:00Z");
  private static final Instant OCTOBER_FIRST = Instant.parse("2026-10-01T00:00:00Z");

  @Test
  void eachCallIsPricedAndStoredWithTheVersionInEffectAtItsTimestamp() {
    addPrice("openai", "gpt-4o", "2.50", "10.00", 128_000, 4, LONG_AGO);
    addPrice("openai", "gpt-4o", "2.00", "8.00", 128_000, 4, OCTOBER_FIRST);

    LogUsageResponse september = log("acme", "openai", "gpt-4o", 1_000_000, 100_000, SEPTEMBER);
    LogUsageResponse october = log("acme", " OpenAI ", "GPT-4o", 1_000_000, 100_000, OCTOBER);

    assertThat(september.pricingVersion()).isEqualTo(1);
    assertThat(september.cost()).isEqualByComparingTo("3.50");
    assertThat(october.pricingVersion()).isEqualTo(2);
    assertThat(october.cost()).isEqualByComparingTo("2.80");
    UsageEvent stored = usageRepository.findById(october.recordId()).orElseThrow();
    assertThat(stored.getProvider()).isEqualTo("openai");
    assertThat(stored.getModelId()).isEqualTo("gpt-4o");
    assertThat(stored.getCost()).isEqualByComparingTo("2.80");
    assertThat(stored.getPricingVersion()).isEqualTo(2);
  }

  @Test
  void futurePriceIsIgnoredUntilTheClockReachesIt() {
    addPrice("openai", "gpt-4o", "2.50", "10.00", 128_000, 4, LONG_AGO);
    addPrice("openai", "gpt-4o", "2.00", "8.00", 128_000, 4, NOW.plus(Duration.ofDays(1)));

    assertThat(log("acme", "openai", "gpt-4o", 1_000, 0, NOW).pricingVersion()).isEqualTo(1);

    clock.advance(Duration.ofDays(2));

    assertThat(log("acme", "openai", "gpt-4o", 1_000, 0, clock.instant()).pricingVersion())
        .isEqualTo(2);
  }

  @Test
  void addingPriceLaterNeverRepricesCallsAlreadyStored() {
    addPrice("openai", "gpt-4o", "2.50", "10.00", 128_000, 4, LONG_AGO);
    LogUsageResponse before = log("acme", "openai", "gpt-4o", 1_000_000, 0, NOW);

    addPrice("openai", "gpt-4o", "1.00", "4.00", 128_000, 4, LONG_AGO.plus(Duration.ofDays(1)));
    LogUsageResponse after = log("acme", "openai", "gpt-4o", 1_000_000, 0, NOW);

    assertThat(usageRepository.findById(before.recordId()).orElseThrow().getCost())
        .isEqualByComparingTo("2.50");
    assertThat(after.cost()).isEqualByComparingTo("1.00");
    assertThat(after.pricingVersion()).isEqualTo(2);
  }

  @Test
  void callsTheCatalogCannotPriceAreRejectedAndNothingIsStored() {
    addPrice("openai", "gpt-4o", "2.50", "10.00", 128_000, 4, NOW.plus(Duration.ofDays(30)));

    assertThatThrownBy(() -> log("acme", "openai", "gpt-9", 1_000, 0, NOW))
        .isInstanceOf(ValidationException.class).hasMessageContaining("not in the catalog");
    assertThatThrownBy(() -> log("acme", "openai", "gpt-4o", 1_000, 0, NOW))
        .isInstanceOf(ValidationException.class).hasMessageContaining("is in effect at");
    assertThat(usageRepository.count()).isZero();
  }

  @Test
  void replayIsAnsweredFromTheStoredRecordAndConflictingReuseStoresNothing() {
    addPrice("openai", "gpt-4o", "2.50", "10.00", 128_000, 4, LONG_AGO);
    LogUsageRequest report = new LogUsageRequest("openai", "gpt-4o", 10_000L, 2_000L, 4_000L,
        "req-1", NOW, 850L, RequestStatus.SUCCESS, "bot");

    LogUsageResponse first = usageService.log("acme", null, report);
    LogUsageResponse replay = usageService.log("acme", null, report);

    assertThat(replay.replayed()).isTrue();
    assertThat(replay.recordId()).isEqualTo(first.recordId());
    assertThat(replay.cost()).isEqualByComparingTo(first.cost());
    assertThatThrownBy(() -> usageService.log("acme", null, new LogUsageRequest("openai", "gpt-4o",
        99L, 2_000L, 0L, "req-1", NOW, 850L, RequestStatus.SUCCESS, "bot")))
        .isInstanceOf(ConflictException.class);
    assertThat(usageRepository.count()).isEqualTo(1);
  }
}
