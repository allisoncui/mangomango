// Generated using Claude Code.

package com.mangomango.ledger.budget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mangomango.ledger.common.NotFoundException;
import com.mangomango.ledger.support.MutableClock;
import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageEvent;
import com.mangomango.ledger.usage.UsageEventRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Class test for {@link BudgetService}. Its public methods are called in sequence on one service
 * whose repositories are in-memory fakes, so state carries from call to call exactly as with a
 * database: rules created, then evaluated, updated, re-evaluated and deleted, with the alert
 * history in between. {@code BudgetServiceTest} checks single calls with stubbed answers;
 * UsageBudgetIntegrationTest repeats these sequences with the real repositories.
 */
class BudgetServiceClassTest {

  private static final Instant OCTOBER = Instant.parse("2026-10-15T12:00:00Z");
  private static final String HOOK = "https://example.com/hook";

  private final Map<UUID, BudgetRule> rules = new LinkedHashMap<>();
  private final List<BudgetAlert> alerts = new ArrayList<>();
  private final List<Object> published = new ArrayList<>();
  /** What the fake usage repository reports as spend, for every scope. */
  private BigDecimal spend = BigDecimal.ZERO;
  private MutableClock clock;
  private BudgetService service;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(OCTOBER);
    service = new BudgetService(fakeRuleRepository(), fakeAlertRepository(),
        fakeUsageRepository(), published::add, clock);
  }

  private BudgetRuleRepository fakeRuleRepository() {
    BudgetRuleRepository repository = mock(BudgetRuleRepository.class);
    when(repository.save(any(BudgetRule.class))).thenAnswer(inv -> {
      BudgetRule rule = inv.getArgument(0);
      rules.put(rule.getId(), rule);
      return rule;
    });
    when(repository.findByIdAndClientId(any(), any())).thenAnswer(inv ->
        Optional.ofNullable(rules.get(inv.<UUID>getArgument(0)))
            .filter(r -> r.getClientId().equals(inv.getArgument(1))));
    when(repository.findByClientIdOrderByCreatedAtAsc(any())).thenAnswer(inv ->
        rules.values().stream().filter(r -> r.getClientId().equals(inv.getArgument(0))).toList());
    doAnswer(inv -> rules.remove(inv.<BudgetRule>getArgument(0).getId()))
        .when(repository).delete(any(BudgetRule.class));
    return repository;
  }

  private BudgetAlertRepository fakeAlertRepository() {
    BudgetAlertRepository repository = mock(BudgetAlertRepository.class);
    when(repository.save(any(BudgetAlert.class))).thenAnswer(inv -> {
      alerts.add(inv.getArgument(0));
      return inv.getArgument(0);
    });
    when(repository.findByRuleIdAndPeriodStart(any(), any())).thenAnswer(inv ->
        alerts.stream()
            .filter(a -> ruleIdOf(a).equals(inv.getArgument(0))
                && periodStartOf(a).equals(inv.getArgument(1)))
            .toList());
    doAnswer(inv -> alerts.removeIf(a -> ruleIdOf(a).equals(inv.getArgument(0))))
        .when(repository).deleteByRuleId(any());
    return repository;
  }

  private UsageEventRepository fakeUsageRepository() {
    UsageEventRepository repository = mock(UsageEventRepository.class);
    when(repository.sumCost(any(), any(), any())).thenAnswer(inv -> spend);
    when(repository.sumCostForProject(any(), any(), any(), any())).thenAnswer(inv -> spend);
    when(repository.sumCostForProvider(any(), any(), any(), any())).thenAnswer(inv -> spend);
    return repository;
  }

  private static UUID ruleIdOf(BudgetAlert alert) {
    return (UUID) ReflectionTestUtils.getField(alert, "ruleId");
  }

  private static Instant periodStartOf(BudgetAlert alert) {
    return (Instant) ReflectionTestUtils.getField(alert, "periodStart");
  }

  private static BudgetRuleRequest request(BudgetScope scope, String scopeValue,
      List<Integer> thresholds, String callbackUrl) {
    return new BudgetRuleRequest(scope, scopeValue, BudgetPeriod.MONTHLY, BigDecimal.TEN,
        thresholds, callbackUrl);
  }

  private static UsageEvent event(String clientId, String provider, String project) {
    return new UsageEvent(clientId, null, UUID.randomUUID().toString(), provider, "model", 1, 1, 0,
        BigDecimal.ONE, 1, OCTOBER, 100, RequestStatus.SUCCESS, project, OCTOBER);
  }

  @Test
  void ruleCanBeCreatedReadListedUpdatedAndDeleted() {
    BudgetRuleResponse created =
        service.create("acme", request(BudgetScope.CLIENT, null, List.of(80, 50, 50), HOOK));
    final UUID id = created.ruleId();

    assertThat(created.status()).isEqualTo("created");
    assertThat(created.thresholds()).containsExactly(50, 80);
    assertThat(created.currentSpend()).isEqualByComparingTo("0");
    assertThat(service.get("acme", id).status()).isEqualTo("ok");
    assertThat(service.list("acme")).extracting(BudgetRuleResponse::ruleId).containsExactly(id);

    clock.advance(Duration.ofHours(1));
    BudgetRuleResponse updated =
        service.update("acme", id, request(BudgetScope.PROVIDER, " OpenAI ", List.of(90), null));

    assertThat(updated.status()).isEqualTo("updated");
    assertThat(updated.scopeValue()).isEqualTo("openai");
    assertThat(updated.callbackUrl()).isNull();
    assertThat(service.get("acme", id).thresholds()).containsExactly(90);
    assertThat(rules.get(id).getCreatedAt()).isEqualTo(OCTOBER);
    assertThat(rules.get(id).getUpdatedAt()).isEqualTo(OCTOBER.plus(Duration.ofHours(1)));

    service.delete("acme", id);

    assertThatThrownBy(() -> service.get("acme", id)).isInstanceOf(NotFoundException.class);
    assertThat(service.list("acme")).isEmpty();
  }

  @Test
  void eachThresholdFiresOnceAsSpendingRises() {
    final UUID id = service.create("acme",
        request(BudgetScope.CLIENT, null, List.of(50, 80, 100), HOOK)).ruleId();
    UsageEvent usage = event("acme", "openai", null);

    spend = new BigDecimal("6");
    assertThat(service.evaluateAfterUsage(usage).get(0).newlyCrossedThresholds())
        .containsExactly(50);
    assertThat(service.evaluateAfterUsage(usage).get(0).newlyCrossedThresholds()).isEmpty();

    spend = new BigDecimal("8.5");
    BudgetStatus status = service.evaluateAfterUsage(usage).get(0);

    assertThat(status.crossedThresholds()).containsExactly(50, 80);
    assertThat(status.newlyCrossedThresholds()).containsExactly(80);
    assertThat(status.remaining()).isEqualByComparingTo("1.5");
    assertThat(alerts).hasSize(2);
    assertThat(published).hasSize(2);
    BudgetAlertEvent second = (BudgetAlertEvent) published.get(1);
    assertThat(second.ruleId()).isEqualTo(id);
    assertThat(second.thresholdPercent()).isEqualTo(80);
    assertThat(second.callbackUrl()).isEqualTo(HOOK);
    assertThat(second.periodStart()).isEqualTo(Instant.parse("2026-10-01T00:00:00Z"));
    assertThat(second.spent()).isEqualByComparingTo("8.5");
  }

  @Test
  void ruleChangesNeverFireAlertsButNewThresholdFiresOnNextUsage() {
    UUID id = service.create("acme", request(BudgetScope.CLIENT, null, List.of(50), HOOK))
        .ruleId();
    UsageEvent usage = event("acme", "openai", null);
    spend = new BigDecimal("6");
    service.evaluateAfterUsage(usage);

    BudgetRuleResponse updated =
        service.update("acme", id, request(BudgetScope.CLIENT, null, List.of(50, 60), HOOK));

    assertThat(updated.crossedThresholds()).containsExactly(50, 60);
    assertThat(published).hasSize(1);
    assertThat(service.evaluateAfterUsage(usage).get(0).newlyCrossedThresholds())
        .containsExactly(60);
    assertThat(published).hasSize(2);
  }

  @Test
  void newPeriodStartsWithNoRecordedAlerts() {
    service.create("acme", request(BudgetScope.CLIENT, null, List.of(50), HOOK));
    UsageEvent usage = event("acme", "openai", null);
    spend = new BigDecimal("6");
    service.evaluateAfterUsage(usage);

    clock.set(Instant.parse("2026-11-02T09:00:00Z"));
    BudgetStatus november = service.evaluateAfterUsage(usage).get(0);

    assertThat(november.periodStart()).isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));
    assertThat(november.newlyCrossedThresholds()).containsExactly(50);
    assertThat(alerts).hasSize(2);
  }

  @Test
  void statusQueriesReportCrossingsWithoutRecordingOrSendingAlerts() {
    service.create("acme", request(BudgetScope.CLIENT, null, List.of(50), HOOK));
    UsageEvent usage = event("acme", "openai", null);
    spend = new BigDecimal("6");

    assertThat(service.statusesFor(usage)).singleElement().satisfies(s -> {
      assertThat(s.crossedThresholds()).containsExactly(50);
      assertThat(s.newlyCrossedThresholds()).isEmpty();
    });
    assertThat(service.statusesForClient("acme")).singleElement()
        .satisfies(s -> assertThat(s.anyThresholdCrossed()).isTrue());
    assertThat(alerts).isEmpty();
    assertThat(published).isEmpty();
    assertThat(service.evaluateAfterUsage(usage).get(0).newlyCrossedThresholds())
        .containsExactly(50);
  }

  @Test
  void deletingRuleRemovesOnlyItsOwnAlertHistory() {
    UUID first = service.create("acme", request(BudgetScope.CLIENT, null, List.of(50), null))
        .ruleId();
    final UUID second = service.create("acme", request(BudgetScope.CLIENT, null, List.of(50), null))
        .ruleId();
    spend = new BigDecimal("6");
    service.evaluateAfterUsage(event("acme", "openai", null));

    service.delete("acme", first);

    assertThat(alerts).extracting(BudgetServiceClassTest::ruleIdOf).containsExactly(second);
    assertThat(published).as("rules without a callback URL send no webhook").isEmpty();
  }

  @Test
  void rulesBelongToTheirClientAndApplyOnlyToMatchingUsage() {
    UUID projectRule = service.create("acme",
        request(BudgetScope.PROJECT, "bot", List.of(50), null)).ruleId();
    service.create("acme", request(BudgetScope.PROVIDER, "anthropic", List.of(50), null));

    assertThatThrownBy(() -> service.get("globex", projectRule))
        .isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> service.delete("globex", projectRule))
        .isInstanceOf(NotFoundException.class);
    assertThat(service.list("globex")).isEmpty();
    assertThat(service.evaluateAfterUsage(event("globex", "openai", "bot"))).isEmpty();
    assertThat(service.evaluateAfterUsage(event("acme", "openai", "bot")))
        .extracting(BudgetStatus::ruleId).containsExactly(projectRule);
  }
}
