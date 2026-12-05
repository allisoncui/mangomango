// Generated using Claude Code.

package com.mangomango.ledger.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mangomango.ledger.budget.BudgetService;
import com.mangomango.ledger.catalog.CatalogService;
import com.mangomango.ledger.catalog.CostCalculator;
import com.mangomango.ledger.catalog.ModelPrice;
import com.mangomango.ledger.common.LedgerProperties;
import com.mangomango.ledger.usage.UsageEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Class test for {@link RecommendationService}: checks that its three units agree.
 * {@code weights} produces the weights, {@code score} ranks candidates with them, and
 * {@code recommend} must return exactly that ranking, those weights and a fallback chosen from
 * it. {@code RecommendationServiceTest} checks individual recommendations;
 * RecommendationIntegrationTest uses the real catalog, budgets and history.
 */
class RecommendationServiceClassTest {

  private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");
  private static final List<String> COMPONENTS =
      List.of("cost", "latency", "capability", "reliability");

  private CatalogService catalogService;
  private RecommendationService service;

  @BeforeEach
  void setUp() {
    catalogService = mock(CatalogService.class);
    BudgetService budgetService = mock(BudgetService.class);
    when(budgetService.statusesForClient(any())).thenReturn(List.of());
    UsageEventRepository usageRepository = mock(UsageEventRepository.class);
    when(usageRepository.findInRange(any(), any(), any())).thenReturn(List.of());
    service = new RecommendationService(catalogService, budgetService, usageRepository,
        new LedgerProperties(Set.of(), false, 30), Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static ModelPrice price(String provider, String model, String input, int tier) {
    return new ModelPrice(provider, model, 1, new BigDecimal(input), new BigDecimal("4.00"),
        null, 128_000, tier, Instant.parse("2025-01-01T00:00:00Z"), NOW);
  }

  private static RecommendationService.Candidate candidate(ModelPrice price) {
    return new RecommendationService.Candidate(price, CostCalculator.cost(price, 3_000, 0, 500),
        null);
  }

  private static double sum(Map<String, Double> weights) {
    return weights.values().stream().mapToDouble(Double::doubleValue).sum();
  }

  @ParameterizedTest
  @EnumSource(Optimization.class)
  void weightsSumToOneFavorTheGoalAndShiftTowardCostUnderBudgetPressure(Optimization goal) {
    Map<String, Double> normal = RecommendationService.weights(goal, false);
    Map<String, Double> pressured = RecommendationService.weights(goal, true);
    String favored = switch (goal) {
      case LOWEST_COST -> "cost";
      case LOWEST_LATENCY -> "latency";
      case HIGHEST_CAPABILITY -> "capability";
    };

    assertThat(normal).containsOnlyKeys(COMPONENTS);
    assertThat(sum(normal)).isCloseTo(1.0, within(0.001));
    assertThat(sum(pressured)).isCloseTo(1.0, within(0.001));
    assertThat(normal.get(favored)).isEqualTo(Collections.max(normal.values()));
    assertThat(pressured.get("cost")).isGreaterThan(normal.get("cost"));
    for (String other : COMPONENTS.subList(1, COMPONENTS.size())) {
      assertThat(pressured.get(other)).isLessThan(normal.get(other));
    }
  }

  @Test
  void eachScoreIsTheWeightedSumOfItsBreakdownAndOptionsAreRankedBestFirst() {
    Map<String, Double> weights = RecommendationService.weights(Optimization.LOWEST_COST, false);

    List<RecommendationResponse.Option> ranked = RecommendationService.score(List.of(
        candidate(price("openai", "big", "2.50", 4)),
        candidate(price("google", "small", "0.10", 2)),
        candidate(price("anthropic", "mid", "0.80", 3))), weights);

    assertThat(ranked).extracting(RecommendationResponse.Option::modelId)
        .containsExactly("small", "mid", "big");
    for (RecommendationResponse.Option option : ranked) {
      double expected = COMPONENTS.stream()
          .mapToDouble(c -> weights.get(c) * option.scoreBreakdown().get(c)).sum();
      assertThat(option.score()).isCloseTo(expected, within(0.001));
    }
  }

  @Test
  void equalScoresAreBrokenByLowerCost() {
    Map<String, Double> capabilityOnly =
        Map.of("cost", 0.0, "latency", 0.0, "capability", 1.0, "reliability", 0.0);

    List<RecommendationResponse.Option> ranked = RecommendationService.score(List.of(
        candidate(price("openai", "pricey", "3.00", 3)),
        candidate(price("google", "cheap", "0.30", 3))), capabilityOnly);

    assertThat(ranked.get(0).score()).isEqualTo(ranked.get(1).score());
    assertThat(ranked).extracting(RecommendationResponse.Option::modelId)
        .containsExactly("cheap", "pricey");
  }

  @Test
  void recommendReturnsTheScoredRankingItsWeightsAndFallbackFromAnotherProvider() {
    List<ModelPrice> catalog = List.of(
        price("openai", "cheapest", "0.10", 3),
        price("openai", "second", "0.20", 3),
        price("anthropic", "third", "0.90", 3));
    when(catalogService.activeModels()).thenReturn(catalog);

    RecommendationResponse response =
        service.recommend("acme", new RecommendationRequest(3_000L, null, null, null, null,
            null, null));

    Map<String, Double> weights = RecommendationService.weights(Optimization.LOWEST_COST, false);
    List<RecommendationResponse.Option> expected = RecommendationService.score(
        catalog.stream().map(RecommendationServiceClassTest::candidate).toList(), weights);
    assertThat(response.weights()).isEqualTo(weights);
    assertThat(response.rankedOptions()).isEqualTo(expected);
    assertThat(response.recommended()).isEqualTo(expected.get(0));
    assertThat(response.fallback().modelId()).isEqualTo("third");
  }

  @Test
  void fallbackIsNullWhenOneProviderRemainsAndEverythingIsNullWhenAllAreExcluded() {
    when(catalogService.activeModels()).thenReturn(List.of(
        price("openai", "a", "0.10", 3), price("openai", "b", "0.20", 3)));

    RecommendationResponse oneProvider = service.recommend("acme",
        new RecommendationRequest(3_000L, null, null, null, null, null, null));
    RecommendationResponse noneQualify = service.recommend("acme",
        new RecommendationRequest(3_000L, null, null, null, 5, null, null));

    assertThat(oneProvider.recommended().modelId()).isEqualTo("a");
    assertThat(oneProvider.fallback()).isNull();
    assertThat(noneQualify.recommended()).isNull();
    assertThat(noneQualify.fallback()).isNull();
    assertThat(noneQualify.rankedOptions()).isEmpty();
    assertThat(noneQualify.excluded()).hasSize(2);
  }
}
