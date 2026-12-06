// Generated using Claude Code.

package com.mangomango.ledger.integration.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangomango.ledger.savings.SavingsRequest;
import com.mangomango.ledger.savings.SavingsResponse;
import com.mangomango.ledger.savings.SavingsService;
import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Internal integration: cost-savings analysis over stored usage and the versioned catalog.
 *
 * <p>Integrates {@code SavingsService} with {@code UsageEventRepository} (the client's calls in
 * the range), {@code CatalogService} (each alternative's price at each call's timestamp, and its
 * current version) and {@code CostCalculator}. The usage is written through the real
 * {@code UsageService} and the prices through the real {@code CatalogService}. Reuses the
 * scenarios of {@code SavingsServiceTest}, with its mocks replaced by the real beans.
 *
 * <p>Each reported call is 1M input tokens and no output on {@code openai/used} at $2.00/M.
 */
class SavingsIntegrationTest extends InternalIntegrationTestBase {

  private static final Instant SEPTEMBER_CALL = Instant.parse("2026-09-15T12:00:00Z");
  private static final Instant OCTOBER_CALL = Instant.parse("2026-10-10T12:00:00Z");
  private static final Instant OCTOBER_FIRST = Instant.parse("2026-10-01T00:00:00Z");
  private static final Instant RANGE_START = Instant.parse("2026-09-01T00:00:00Z");
  private static final Instant RANGE_END = Instant.parse("2026-11-01T00:00:00Z");

  @Autowired SavingsService savingsService;

  @BeforeEach
  void addModelsAndUsage() {
    addPrice("openai", "used", "2.00", "8.00", 2_000_000, 3, LONG_AGO);
    addPrice("google", "flash", "0.10", "0.40", 2_000_000, 3, LONG_AGO);
    addPrice("google", "flash", "0.20", "0.80", 2_000_000, 3, OCTOBER_FIRST);
    addPrice("anthropic", "newcomer", "1.00", "4.00", 2_000_000, 3, OCTOBER_FIRST);
    addPrice("openai", "small", "0.05", "0.20", 2_000_000, 1, LONG_AGO);
    addPrice("google", "narrow", "0.05", "0.20", 1_000, 4, LONG_AGO);
    log("acme", "openai", "used", 1_000_000, 0, SEPTEMBER_CALL);
    log("acme", "openai", "used", 1_000_000, 0, OCTOBER_CALL);
  }

  private SavingsResponse analyze(String project, String... alternatives) {
    List<SavingsRequest.ModelRef> refs = alternatives.length == 0 ? null
        : List.of(alternatives).stream().map(a -> a.split("/"))
            .map(p -> new SavingsRequest.ModelRef(p[0], p[1])).toList();
    return savingsService.analyze("acme",
        new SavingsRequest(RANGE_START, RANGE_END, project, refs));
  }

  private static SavingsResponse.Alternative alternative(SavingsResponse response,
      String model) {
    return response.alternatives().stream()
        .filter(a -> a.modelId().equals(model)).findFirst().orElseThrow();
  }

  @Test
  void callsAreRepricedAtTheAlternativesPriceInEffectWhenEachWasMade() {
    SavingsResponse response = analyze(null, "google/flash");

    SavingsResponse.Alternative flash = alternative(response, "flash");
    assertThat(response.actualCost()).isEqualByComparingTo("4.00");
    assertThat(flash.projectedCost()).as("$0.10 in September plus $0.20 in October")
        .isEqualByComparingTo("0.30");
    assertThat(flash.savings()).isEqualByComparingTo("3.70");
    assertThat(flash.savingsPercent()).isEqualByComparingTo("92.50");
    assertThat(flash.requestsPricedAtCurrentRate()).isZero();
    assertThat(flash.currentlyUsed()).isFalse();
  }

  @Test
  void callsMadeBeforeAlternativeHadPriceUseItsCurrentPrice() {
    SavingsResponse.Alternative newcomer = alternative(analyze(null, "anthropic/newcomer"),
        "newcomer");

    assertThat(newcomer.projectedCost()).isEqualByComparingTo("2.00");
    assertThat(newcomer.requestsPricedAtCurrentRate()).isEqualTo(1);
  }

  @Test
  void withoutAlternativesEveryActiveModelIsComparedExceptTooWeakOrTooSmallOnes() {
    SavingsResponse response = analyze(null);

    assertThat(response.excluded()).extracting(SavingsResponse.Excluded::modelId)
        .containsExactlyInAnyOrder("small", "narrow");
    assertThat(response.alternatives()).extracting(SavingsResponse.Alternative::modelId)
        .containsExactly("flash", "newcomer", "used");
    SavingsResponse.Alternative used = alternative(response, "used");
    assertThat(used.currentlyUsed()).isTrue();
    assertThat(used.projectedCost()).isEqualByComparingTo(response.actualCost());
    assertThat(used.averageLatencyMs()).isEqualTo(500.0);
    assertThat(response.highestCapabilityTierUsed()).isEqualTo(3);
    assertThat(response.largestRequestTokens()).isEqualTo(1_000_000);
  }

  @Test
  void storedCallsOnModelsMissingFromTheCatalogAreLeftOutAndListed() {
    usageRepository.save(new UsageEvent("acme", null, UUID.randomUUID().toString(), "legacy",
        "old-model", 5_000_000, 0, 0, new BigDecimal("50.00"), 1, OCTOBER_CALL, 100,
        RequestStatus.SUCCESS, null, NOW));

    SavingsResponse response = analyze(null, "google/flash");

    assertThat(response.unknownModelsUsed()).containsExactly("legacy/old-model");
    assertThat(response.requestCount()).isEqualTo(2);
    assertThat(response.actualCost()).isEqualByComparingTo("4.00");
    assertThat(response.largestRequestTokens()).isEqualTo(1_000_000);
  }

  @Test
  void onlyTheCallersCallsInTheRequestedProjectAreAnalyzed() {
    log("acme", "openai", "used", 1_000_000, 0, OCTOBER_CALL, 500, RequestStatus.SUCCESS, "bot");
    log("globex", "openai", "used", 1_000_000, 0, OCTOBER_CALL, 500, RequestStatus.SUCCESS,
        "bot");

    SavingsResponse bot = analyze(" bot ", "google/flash");

    assertThat(bot.projectTag()).isEqualTo("bot");
    assertThat(bot.requestCount()).isEqualTo(1);
    assertThat(bot.actualCost()).isEqualByComparingTo("2.00");
  }
}
