// Generated using Claude Code.

package com.mangomango.ledger.integration.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.mangomango.ledger.budget.BudgetScope;
import com.mangomango.ledger.recommendation.RecommendationRequest;
import com.mangomango.ledger.recommendation.RecommendationResponse;
import com.mangomango.ledger.recommendation.RecommendationService;
import com.mangomango.ledger.recommendation.TaskComplexity;
import com.mangomango.ledger.usage.RequestStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Internal integration: recommendations computed from the catalog, the client's recorded history
 * and its budgets.
 *
 * <p>Integrates {@code RecommendationService} with {@code CatalogService} (the active version of
 * every model), {@code UsageEventRepository} (history within
 * {@code ledger.recommendation-lookback-days}, bound through {@code LedgerProperties}) and
 * {@code BudgetService} (budget pressure). The history and budget state are written through the
 * real {@code UsageService} and {@code BudgetService}, so this checks that what those services
 * store is what the recommendation reads. Reuses the scenarios of
 * {@code RecommendationServiceTest}, with its mocked collaborators replaced by the real beans.
 */
class RecommendationIntegrationTest extends InternalIntegrationTestBase {

  private static final Instant YESTERDAY = NOW.minus(Duration.ofDays(1));

  @Autowired RecommendationService recommendationService;

  @BeforeEach
  void addModels() {
    addPrice("openai", "fast-cheap", "0.15", "0.60", 128_000, 3, LONG_AGO);
    addPrice("anthropic", "steady", "3.00", "15.00", 200_000, 3, LONG_AGO);
    addPrice("google", "large", "1.25", "5.00", 8_000, 4, LONG_AGO);
  }

  private RecommendationResponse recommend(String clientId, long promptTokens, Long maxLatency) {
    return recommendationService.recommend(clientId, new RecommendationRequest(promptTokens,
        null, null, TaskComplexity.LOW, null, maxLatency, null));
  }

  private static RecommendationResponse.Option option(RecommendationResponse response,
      String model) {
    return response.rankedOptions().stream()
        .filter(o -> o.modelId().equals(model)).findFirst().orElseThrow();
  }

  @Test
  void recordedLatencyAndErrorsDecideExclusionAndReliability() {
    for (int i = 0; i < 3; i++) {
      log("acme", "openai", "fast-cheap", 1_000, 100, YESTERDAY, 3_000, RequestStatus.SUCCESS,
          null);
    }
    log("acme", "anthropic", "steady", 1_000, 100, YESTERDAY, 800, RequestStatus.SUCCESS, null);
    log("acme", "anthropic", "steady", 1_000, 100, YESTERDAY, 800, RequestStatus.ERROR, null);

    RecommendationResponse response = recommend("acme", 1_000, 2_000L);

    assertThat(response.excluded()).singleElement().satisfies(e -> {
      assertThat(e.modelId()).isEqualTo("fast-cheap");
      assertThat(e.reason()).contains("recorded average latency 3000 ms > tolerance 2000 ms");
    });
    RecommendationResponse.Option steady = option(response, "steady");
    assertThat(steady.sampleSize()).isEqualTo(2);
    assertThat(steady.errorRate()).isEqualTo(0.5);
    assertThat(steady.expectedLatencyMs()).isEqualTo(800.0);
    assertThat(steady.scoreBreakdown().get("reliability")).isEqualTo(0.5);
    assertThat(option(response, "large").sampleSize()).isZero();
  }

  @Test
  void historyOutsideTheLookBackWindowIsIgnored() {
    log("acme", "openai", "fast-cheap", 1_000, 100, NOW.minus(Duration.ofDays(31)), 3_000,
        RequestStatus.SUCCESS, null);

    RecommendationResponse withOldHistoryOnly = recommend("acme", 1_000, 2_000L);
    log("acme", "openai", "fast-cheap", 1_000, 100, NOW.minus(Duration.ofDays(29)), 1_000,
        RequestStatus.SUCCESS, null);
    RecommendationResponse withRecentHistory = recommend("acme", 1_000, 2_000L);

    assertThat(option(withOldHistoryOnly, "fast-cheap").sampleSize()).isZero();
    assertThat(option(withRecentHistory, "fast-cheap").sampleSize()).isEqualTo(1);
    assertThat(option(withRecentHistory, "fast-cheap").expectedLatencyMs()).isEqualTo(1_000.0);
  }

  @Test
  void spendingPastBudgetThresholdShiftsWeightTowardCostForThatClientOnly() {
    assertThat(recommend("acme", 1_000, null).budgetPressure()).isFalse();

    addBudget("acme", BudgetScope.CLIENT, null, "0.001", List.of(50), null);
    log("acme", "anthropic", "steady", 1_000, 100, NOW);
    RecommendationResponse acme = recommend("acme", 1_000, null);
    RecommendationResponse globex = recommend("globex", 1_000, null);

    assertThat(acme.budgetPressure()).isTrue();
    assertThat(acme.weights().get("cost")).isCloseTo(0.9 / 1.3, within(0.0001));
    assertThat(globex.budgetPressure()).isFalse();
    assertThat(globex.weights().get("cost")).isEqualTo(0.6);
  }

  @Test
  void newCatalogVersionChangesWhichModelsQualify() {
    RecommendationResponse before = recommend("acme", 10_000, null);

    addPrice("google", "large", "1.25", "5.00", 1_000_000, 4, null);
    RecommendationResponse after = recommend("acme", 10_000, null);

    assertThat(before.excluded()).singleElement().satisfies(e -> {
      assertThat(e.modelId()).isEqualTo("large");
      assertThat(e.reason()).isEqualTo("context window 8000 < required 10500");
    });
    assertThat(after.excluded()).isEmpty();
    assertThat(option(after, "large").contextWindow()).isEqualTo(1_000_000);
  }
}
