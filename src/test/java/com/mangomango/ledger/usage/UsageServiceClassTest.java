// Generated using Claude Code.

package com.mangomango.ledger.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mangomango.ledger.budget.BudgetScope;
import com.mangomango.ledger.budget.BudgetService;
import com.mangomango.ledger.budget.BudgetStatus;
import com.mangomango.ledger.catalog.CatalogService;
import com.mangomango.ledger.catalog.ModelPrice;
import com.mangomango.ledger.common.ConflictException;
import com.mangomango.ledger.common.ValidationException;
import com.mangomango.ledger.support.MutableClock;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Class test for {@link UsageService}. {@code log} is called repeatedly on one service whose
 * repository is an in-memory fake, so each report sees what earlier reports stored: a new report,
 * its replay, a conflicting reuse of the key, and the same key from another client. Catalog and
 * budget collaborators are mocks; UsagePricingIntegrationTest and UsageBudgetIntegrationTest
 * repeat these sequences with the real ones.
 */
class UsageServiceClassTest {

  private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");

  private final Map<String, UsageEvent> stored = new HashMap<>();
  private MutableClock clock;
  private CatalogService catalogService;
  private BudgetService budgetService;
  private UsageService service;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(NOW);
    UsageEventRepository repository = mock(UsageEventRepository.class);
    when(repository.findByClientIdAndIdempotencyKey(any(), any())).thenAnswer(inv ->
        Optional.ofNullable(stored.get(inv.getArgument(0) + "|" + inv.getArgument(1))));
    when(repository.save(any(UsageEvent.class))).thenAnswer(inv -> {
      UsageEvent e = inv.getArgument(0);
      stored.put(e.getClientId() + "|" + e.getIdempotencyKey(), e);
      return e;
    });
    catalogService = mock(CatalogService.class);
    when(catalogService.requirePriceAt(any(), any())).thenReturn(new ModelPrice("openai",
        "gpt-4o", 2, new BigDecimal("2.50"), new BigDecimal("10.00"), new BigDecimal("1.25"),
        128_000, 4, Instant.parse("2025-01-01T00:00:00Z"), NOW));
    budgetService = mock(BudgetService.class);
    when(budgetService.evaluateAfterUsage(any())).thenReturn(List.of());
    when(budgetService.statusesFor(any())).thenReturn(List.of());
    service = new UsageService(repository, catalogService, budgetService, clock);
  }

  private static LogUsageRequest request(String key, long input, long cached, Instant at,
      long latencyMs) {
    return new LogUsageRequest("OpenAI", "GPT-4o", input, 2_000L, cached, key, at, latencyMs,
        RequestStatus.SUCCESS, "bot");
  }

  private static BudgetStatus status(List<Integer> crossed, List<Integer> newlyCrossed) {
    return new BudgetStatus(UUID.randomUUID(), BudgetScope.CLIENT, null, NOW, NOW, BigDecimal.TEN,
        BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, crossed, newlyCrossed);
  }

  @Test
  void reportReplayConflictAndAnotherClientsReportShareOneStore() {
    LogUsageResponse first = service.log("acme", null, request("req-1", 10_000, 4_000, NOW, 850));

    assertThat(first.replayed()).isFalse();
    assertThat(first.cost()).isEqualByComparingTo("0.04");
    assertThat(first.pricingVersion()).isEqualTo(2);

    LogUsageResponse replay = service.log("acme", null, request("req-1", 10_000, 4_000, NOW, 999));

    assertThat(replay.replayed()).isTrue();
    assertThat(replay.recordId()).isEqualTo(first.recordId());
    assertThat(replay.cost()).isEqualByComparingTo(first.cost());

    assertThatThrownBy(() -> service.log("acme", null, request("req-1", 10_001, 4_000, NOW, 850)))
        .isInstanceOf(ConflictException.class);

    LogUsageResponse otherClient =
        service.log("globex", null, request("req-1", 10_000, 4_000, NOW, 850));

    assertThat(otherClient.replayed()).isFalse();
    assertThat(otherClient.recordId()).isNotEqualTo(first.recordId());
    assertThat(stored).hasSize(2);
    verify(budgetService, times(2)).evaluateAfterUsage(any());
    verify(budgetService, times(1)).statusesFor(any());
  }

  @Test
  void rejectedReportStoresNothingSoTheSameKeyCanBeRetriedCorrectly() {
    assertThatThrownBy(() -> service.log("acme", null, request("req-1", 100, 101, NOW, 850)))
        .isInstanceOf(ValidationException.class);

    assertThat(stored).isEmpty();
    verify(catalogService, never()).requirePriceAt(any(), any());

    LogUsageResponse retry = service.log("acme", null, request("req-1", 100, 100, NOW, 850));

    assertThat(retry.replayed()).isFalse();
    assertThat(stored).hasSize(1);
  }

  @Test
  void timestampTooFarAheadIsAcceptedOnceTheServerClockCatchesUp() {
    Instant tenMinutesAhead = NOW.plus(Duration.ofMinutes(10));

    assertThatThrownBy(
            () -> service.log("acme", null, request("req-1", 100, 0, tenMinutesAhead, 1)))
        .isInstanceOf(ValidationException.class);

    clock.advance(Duration.ofMinutes(5));

    assertThat(service.log("acme", null, request("req-1", 100, 0, tenMinutesAhead, 1)).replayed())
        .isFalse();
  }

  @Test
  void budgetResultsDecideTheResponseFlagsForNewReportsAndReplays() {
    when(budgetService.evaluateAfterUsage(any()))
        .thenReturn(List.of(status(List.of(50), List.of(50))));
    when(budgetService.statusesFor(any())).thenReturn(List.of(status(List.of(50), List.of())));

    LogUsageResponse first = service.log("acme", null, request("req-1", 100, 0, NOW, 1));
    LogUsageResponse replay = service.log("acme", null, request("req-1", 100, 0, NOW, 1));

    assertThat(first.alertTriggered()).isTrue();
    assertThat(first.budgetThresholdBreached()).isTrue();
    assertThat(replay.alertTriggered()).isFalse();
    assertThat(replay.budgetThresholdBreached()).isTrue();
  }
}
