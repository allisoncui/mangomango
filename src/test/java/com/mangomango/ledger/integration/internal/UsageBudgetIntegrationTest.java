// Generated using Claude Code.

package com.mangomango.ledger.integration.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangomango.ledger.budget.BudgetAlertEvent;
import com.mangomango.ledger.budget.BudgetPeriod;
import com.mangomango.ledger.budget.BudgetRuleRequest;
import com.mangomango.ledger.budget.BudgetScope;
import com.mangomango.ledger.budget.BudgetStatus;
import com.mangomango.ledger.usage.LogUsageRequest;
import com.mangomango.ledger.usage.LogUsageResponse;
import com.mangomango.ledger.usage.RequestStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * Internal integration: usage reports driving budget rules and alerts.
 *
 * <p>Integrates {@code UsageService} with {@code BudgetService}, which sums spend through
 * {@code UsageEventRepository}'s aggregate queries, records fired thresholds in
 * {@code BudgetAlertRepository} and publishes {@code BudgetAlertEvent}s through Spring's
 * {@code ApplicationEventPublisher}. The classes share data: spend comes from the usage rows the
 * usage service just stored, and alert history from rows the budget service stored earlier.
 * Reuses the sequences of BudgetServiceClassTest, with its in-memory fakes replaced by the real
 * repositories and the real usage service. Every report here costs $0.45 (100k input tokens at
 * $2.50/M plus 20k output at $10/M).
 */
@RecordApplicationEvents
class UsageBudgetIntegrationTest extends InternalIntegrationTestBase {

  private static final String HOOK = "http://127.0.0.1:9/hook";

  @Autowired ApplicationEvents events;

  @BeforeEach
  void addModels() {
    addPrice("openai", "gpt-4o", "2.50", "10.00", 128_000, 4, LONG_AGO);
    addPrice("anthropic", "claude-sonnet-4", "2.50", "10.00", 200_000, 4, LONG_AGO);
  }

  private LogUsageResponse report(String clientId, String provider, String model,
      String project, Instant at) {
    return log(clientId, provider, model, 100_000, 20_000, at, 500, RequestStatus.SUCCESS,
        project);
  }

  private LogUsageResponse report(String clientId) {
    return report(clientId, "openai", "gpt-4o", null, NOW);
  }

  private long alertEvents() {
    return events.stream(BudgetAlertEvent.class).count();
  }

  @Test
  void eachThresholdFiresOnceAsReportsAccumulate() {
    addBudget("acme", BudgetScope.CLIENT, null, "1.00", List.of(50, 80, 100), HOOK);

    LogUsageResponse first = report("acme");
    LogUsageResponse second = report("acme");
    LogUsageResponse third = report("acme");
    LogUsageResponse fourth = report("acme");

    assertThat(first.alertTriggered()).isFalse();
    assertThat(first.budgets().get(0).percentUsed()).isEqualByComparingTo("45");
    assertThat(second.budgets().get(0).newlyCrossedThresholds()).containsExactly(50, 80);
    assertThat(third.budgets().get(0).newlyCrossedThresholds()).containsExactly(100);
    assertThat(fourth.alertTriggered()).isFalse();
    assertThat(fourth.budgetThresholdBreached()).isTrue();
    assertThat(fourth.budgets().get(0).spent()).isEqualByComparingTo("1.80");
    assertThat(alertRepository.count()).isEqualTo(3);
    assertThat(alertEvents()).isEqualTo(3);
  }

  @Test
  void newMonthCountsOnlyItsOwnSpendAndFiresAgain() {
    addBudget("acme", BudgetScope.CLIENT, null, "0.50", List.of(50), HOOK);
    assertThat(report("acme").budgets().get(0).newlyCrossedThresholds()).containsExactly(50);

    clock.set(Instant.parse("2026-11-02T12:00:00Z"));
    LogUsageResponse backdated = report("acme", "openai", "gpt-4o", null, NOW);
    LogUsageResponse november = report("acme", "openai", "gpt-4o", null, clock.instant());

    assertThat(backdated.budgets().get(0).spent()).as("an October call is not November spend")
        .isEqualByComparingTo("0");
    assertThat(november.budgets().get(0).periodStart())
        .isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));
    assertThat(november.budgets().get(0).newlyCrossedThresholds()).containsExactly(50);
    assertThat(alertRepository.count()).isEqualTo(2);
  }

  @Test
  void projectAndProviderRulesCountOnlyMatchingReports() {
    UUID projectRule = addBudget("acme", BudgetScope.PROJECT, "bot", "10", List.of(50), null)
        .ruleId();
    UUID providerRule = addBudget("acme", BudgetScope.PROVIDER, "Anthropic", "10", List.of(50),
        null).ruleId();

    LogUsageResponse botOnOpenai = report("acme", "openai", "gpt-4o", "bot", NOW);
    LogUsageResponse untaggedOnAnthropic =
        report("acme", "anthropic", "claude-sonnet-4", null, NOW);

    assertThat(botOnOpenai.budgets()).extracting(BudgetStatus::ruleId)
        .containsExactly(projectRule);
    assertThat(untaggedOnAnthropic.budgets()).extracting(BudgetStatus::ruleId)
        .containsExactly(providerRule);
    assertThat(budgetService.get("acme", projectRule).currentSpend())
        .isEqualByComparingTo("0.45");
    assertThat(budgetService.get("acme", providerRule).currentSpend())
        .isEqualByComparingTo("0.45");
  }

  @Test
  void replaysAndRuleChangesNeverFireButNewThresholdFiresOnNextReport() {
    UUID rule = addBudget("acme", BudgetScope.CLIENT, null, "0.50", List.of(50), HOOK).ruleId();
    LogUsageRequest crossing = new LogUsageRequest("openai", "gpt-4o", 100_000L, 20_000L, null,
        "req-1", NOW, 500L, RequestStatus.SUCCESS, null);
    usageService.log("acme", null, crossing);

    LogUsageResponse replay = usageService.log("acme", null, crossing);
    budgetService.update("acme", rule, new BudgetRuleRequest(BudgetScope.CLIENT, null,
        BudgetPeriod.MONTHLY, new BigDecimal("0.50"),
        List.of(50, 150), HOOK));

    assertThat(replay.alertTriggered()).isFalse();
    assertThat(alertEvents()).isEqualTo(1);
    assertThat(report("acme").budgets().get(0).newlyCrossedThresholds()).containsExactly(150);
    assertThat(alertEvents()).isEqualTo(2);
  }

  @Test
  void deletingRuleDeletesItsAlertHistory() {
    UUID rule = addBudget("acme", BudgetScope.CLIENT, null, "0.50", List.of(50), null).ruleId();
    report("acme");
    assertThat(alertRepository.count()).isEqualTo(1);

    budgetService.delete("acme", rule);

    assertThat(alertRepository.count()).isZero();
    assertThat(ruleRepository.count()).isZero();
  }

  @Test
  void oneClientsReportsNeverCountTowardAnotherClientsBudget() {
    UUID acmeRule = addBudget("acme", BudgetScope.CLIENT, null, "1.00", List.of(50), HOOK)
        .ruleId();

    LogUsageResponse globex = report("globex");

    assertThat(globex.budgets()).isEmpty();
    assertThat(budgetService.get("acme", acmeRule).currentSpend()).isEqualByComparingTo("0");
    assertThat(alertEvents()).isZero();
  }
}
