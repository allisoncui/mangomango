// Generated using Claude Code.

package com.mangomango.ledger.integration.external;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangomango.ledger.budget.BudgetAlert;
import com.mangomango.ledger.budget.BudgetAlertRepository;
import com.mangomango.ledger.budget.BudgetPeriod;
import com.mangomango.ledger.budget.BudgetRule;
import com.mangomango.ledger.budget.BudgetRuleRepository;
import com.mangomango.ledger.budget.BudgetScope;
import com.mangomango.ledger.catalog.ModelKey;
import com.mangomango.ledger.catalog.ModelPrice;
import com.mangomango.ledger.catalog.ModelPriceRepository;
import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageEvent;
import com.mangomango.ledger.usage.UsageEventRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * External integration with the database: every custom repository query, unique constraint,
 * column type and mapping the service relies on, run against a real database engine. Rows are
 * written, flushed and the persistence context cleared before reading, so every assertion reads
 * what the database actually returned rather than a cached object.
 *
 * <p>Abstract so the same tests run twice: {@link H2RepositoryIntegrationTest} on H2, which the
 * unit, API and internal integration tests use, and {@link PostgresRepositoryIntegrationTest} on
 * PostgreSQL, the production database. Each test runs in a transaction that is rolled back.
 */
@DataJpaTest
abstract class RepositoryContractTest {

  static final Instant OCT_1 = Instant.parse("2026-10-01T00:00:00Z");
  static final Instant OCT_15 = Instant.parse("2026-10-15T12:00:00Z");
  static final Instant NOV_1 = Instant.parse("2026-11-01T00:00:00Z");

  @Autowired TestEntityManager entityManager;
  @Autowired ModelPriceRepository prices;
  @Autowired UsageEventRepository usage;
  @Autowired BudgetRuleRepository rules;
  @Autowired BudgetAlertRepository alerts;

  /** Writes pending changes and empties the persistence context. */
  void flushAndClear() {
    entityManager.flush();
    entityManager.clear();
  }

  static ModelPrice price(String provider, String model, int version, Instant effective) {
    return new ModelPrice(provider, model, version, new BigDecimal("1.00"),
        new BigDecimal("2.00"), null, 1_000, 3, effective, OCT_1);
  }

  static UsageEvent event(String clientId, String provider, String model, Instant at,
      String cost, String project) {
    return new UsageEvent(clientId, null, UUID.randomUUID().toString(), provider, model, 100, 10, 0,
        new BigDecimal(cost), 1, at, 200, RequestStatus.SUCCESS, project, at);
  }

  static UsageEvent event(String clientId, Instant at, String cost) {
    return event(clientId, "openai", "gpt-4o", at, cost, null);
  }

  // --- Catalog ---------------------------------------------------------------------------

  @Test
  void priceInEffectIsTheLatestEffectiveDateThenTheHighestVersion() {
    Instant jan2026 = Instant.parse("2026-01-01T00:00:00Z");
    prices.save(price("openai", "gpt-4o", 1, Instant.parse("2025-01-01T00:00:00Z")));
    prices.save(price("openai", "gpt-4o", 2, jan2026));
    prices.save(price("openai", "gpt-4o", 3, jan2026));
    prices.save(price("openai", "gpt-4o", 4, Instant.parse("2027-01-01T00:00:00Z")));
    flushAndClear();

    assertThat(prices.findInEffectAt("openai", "gpt-4o", Instant.parse("2024-06-01T00:00:00Z")))
        .isEmpty();
    assertThat(prices.findInEffectAt("openai", "gpt-4o", Instant.parse("2025-06-01T00:00:00Z")))
        .get().extracting(ModelPrice::getVersion).isEqualTo(1);
    assertThat(prices.findInEffectAt("openai", "gpt-4o", jan2026))
        .as("effective date is inclusive; ties go to the higher version")
        .get().extracting(ModelPrice::getVersion).isEqualTo(3);
    assertThat(prices.findInEffectAt("openai", "gpt-4o", jan2026.minusNanos(1000)))
        .get().extracting(ModelPrice::getVersion).isEqualTo(1);
    assertThat(prices.findInEffectAt("openai", "gpt-4o", Instant.parse("2027-06-01T00:00:00Z")))
        .get().extracting(ModelPrice::getVersion).isEqualTo(4);
  }

  @Test
  void modelKeysAreDistinctAndVersionLookupsAreOrdered() {
    prices.save(price("openai", "gpt-4o", 2, NOV_1));
    prices.save(price("openai", "gpt-4o", 1, OCT_1));
    prices.save(price("google", "gemini", 1, OCT_1));
    flushAndClear();

    assertThat(prices.findAllModelKeys()).containsExactlyInAnyOrder(
        new ModelKey("openai", "gpt-4o"), new ModelKey("google", "gemini"));
    assertThat(prices.findByProviderAndModelIdOrderByVersionAsc("openai", "gpt-4o"))
        .extracting(ModelPrice::getVersion).containsExactly(1, 2);
    assertThat(prices.findTopByProviderAndModelIdOrderByVersionDesc("openai", "gpt-4o"))
        .get().extracting(ModelPrice::getVersion).isEqualTo(2);
    assertThat(prices.existsByProviderAndModelId("openai", "gpt-4o")).isTrue();
    assertThat(prices.existsByProviderAndModelId("openai", "gpt-9")).isFalse();
  }

  @Test
  void pricesKeepEveryColumnIncludingAnUnsetCachedPrice() {
    ModelPrice saved = prices.save(new ModelPrice("openai", "gpt-4o", 1, new BigDecimal("2.5"),
        new BigDecimal("10"), null, 128_000, 4, OCT_1, OCT_15));
    flushAndClear();

    ModelPrice read = prices.findById(saved.getId()).orElseThrow();
    assertThat(read.getId()).isNotNull();
    assertThat(read.getInputPricePerMillion()).isEqualByComparingTo("2.50");
    assertThat(read.getCachedInputPricePerMillion()).isNull();
    assertThat(read.getContextWindow()).isEqualTo(128_000);
    assertThat(read.getCapabilityTier()).isEqualTo(4);
    assertThat(read.getEffectiveFrom()).isEqualTo(OCT_1);
  }

  @Test
  void eachModelVersionCanBeStoredOnlyOnce() {
    prices.saveAndFlush(price("openai", "gpt-4o", 1, OCT_1));

    assertThatThrownBy(() -> prices.saveAndFlush(price("openai", "gpt-4o", 1, NOV_1)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  // --- Usage -----------------------------------------------------------------------------

  @Test
  void rangeQueryIsHalfOpenSortedByTimeAndLimitedToOneClient() {
    usage.save(event("acme", NOV_1, "1"));
    usage.save(event("acme", OCT_15, "1"));
    usage.save(event("acme", OCT_1, "1"));
    usage.save(event("acme", NOV_1.minus(1, ChronoUnit.MICROS), "1"));
    usage.save(event("globex", OCT_15, "1"));
    flushAndClear();

    assertThat(usage.findInRange("acme", OCT_1, NOV_1))
        .extracting(UsageEvent::getRequestTimestamp)
        .containsExactly(OCT_1, OCT_15, NOV_1.minus(1, ChronoUnit.MICROS));
  }

  @Test
  void spendSumsAreZeroWithoutRowsAndCountOnlyTheirScope() {
    assertThat(usage.sumCost("acme", OCT_1, NOV_1)).isEqualByComparingTo("0");

    usage.save(event("acme", "openai", "gpt-4o", OCT_15, "1.25", "bot"));
    usage.save(event("acme", "anthropic", "claude", OCT_15, "2.50", "bot"));
    usage.save(event("acme", "openai", "gpt-4o", OCT_15, "4.00", null));
    usage.save(event("acme", "openai", "gpt-4o", NOV_1, "100", "bot"));
    usage.save(event("globex", "openai", "gpt-4o", OCT_15, "100", "bot"));
    flushAndClear();

    assertThat(usage.sumCost("acme", OCT_1, NOV_1)).isEqualByComparingTo("7.75");
    assertThat(usage.sumCostForProject("acme", "bot", OCT_1, NOV_1)).isEqualByComparingTo("3.75");
    assertThat(usage.sumCostForProvider("acme", "openai", OCT_1, NOV_1))
        .isEqualByComparingTo("5.25");
    assertThat(usage.sumCostForProject("acme", "nothing", OCT_1, NOV_1))
        .isEqualByComparingTo("0");
  }

  @Test
  void modelRangeQueryMatchesBothProviderAndModel() {
    usage.save(event("acme", "openai", "gpt-4o", OCT_15, "1", null));
    usage.save(event("acme", "openai", "gpt-4o-mini", OCT_15, "1", null));
    usage.save(event("acme", "azure", "gpt-4o", OCT_15, "1", null));
    flushAndClear();

    assertThat(usage.findForModelInRange("acme", "openai", "gpt-4o", OCT_1, NOV_1)).hasSize(1);
  }

  @Test
  void idempotencyKeyIsUniquePerClientButMayRepeatAcrossClients() {
    UsageEvent acme = new UsageEvent("acme", null, "req-1", "openai", "gpt-4o", 1, 1, 0,
        BigDecimal.ONE, 1, OCT_15, 1, RequestStatus.SUCCESS, null, OCT_15);
    usage.saveAndFlush(acme);
    usage.saveAndFlush(new UsageEvent("globex", null, "req-1", "openai", "gpt-4o", 1, 1, 0,
        BigDecimal.ONE, 1, OCT_15, 1, RequestStatus.SUCCESS, null, OCT_15));
    entityManager.clear();

    assertThat(usage.findByClientIdAndIdempotencyKey("acme", "req-1")).get()
        .extracting(UsageEvent::getId).isEqualTo(acme.getId());
    assertThatThrownBy(() -> usage.saveAndFlush(new UsageEvent("acme", null, "req-1", "openai",
        "gpt-4o", 9, 9, 0, BigDecimal.ONE, 1, OCT_15, 1, RequestStatus.SUCCESS, null, OCT_15)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void moneyIsStoredAndSummedToSixDecimalPlaces() {
    usage.save(event("acme", OCT_15, "0.000001"));
    usage.save(event("acme", OCT_15, "0.000001"));
    UsageEvent large = usage.save(event("acme", OCT_15, "1234567890123.123456"));
    flushAndClear();

    assertThat(usage.findById(large.getId()).orElseThrow().getCost())
        .isEqualByComparingTo("1234567890123.123456");
    assertThat(usage.sumCost("acme", OCT_1, NOV_1))
        .isEqualByComparingTo("1234567890123.123458");
  }

  /**
   * Documents a database behavior the service has to live with: timestamps are stored to the
   * microsecond, so nanoseconds a client sends are lost on the way in.
   */
  @Test
  void timestampsKeepMicrosecondsButDropNanoseconds() {
    Instant withNanos = Instant.parse("2026-10-15T12:00:00.123456789Z");
    UsageEvent saved = usage.save(event("acme", withNanos, "1"));
    flushAndClear();

    assertThat(usage.findById(saved.getId()).orElseThrow().getRequestTimestamp())
        .isEqualTo(Instant.parse("2026-10-15T12:00:00.123457Z"));
  }

  // --- Budgets ---------------------------------------------------------------------------

  @Test
  void ruleThresholdsKeepTheirOrderAndAreReplacedOnUpdate() {
    BudgetRule rule = new BudgetRule("acme", OCT_1);
    rule.update(BudgetScope.PROJECT, "bot", BudgetPeriod.WEEKLY, new BigDecimal("12.5"),
        List.of(100, 50, 80), "https://example.com/hook", OCT_1);
    rules.save(rule);
    flushAndClear();

    BudgetRule read = rules.findById(rule.getId()).orElseThrow();
    assertThat(read.getThresholds()).containsExactly(100, 50, 80);
    assertThat(read.getScope()).isEqualTo(BudgetScope.PROJECT);
    assertThat(read.getPeriod()).isEqualTo(BudgetPeriod.WEEKLY);
    assertThat(read.getLimitAmount()).isEqualByComparingTo("12.5");

    read.update(BudgetScope.CLIENT, null, BudgetPeriod.MONTHLY, BigDecimal.TEN, List.of(90),
        null, OCT_15);
    flushAndClear();

    assertThat(rules.findById(rule.getId()).orElseThrow().getThresholds()).containsExactly(90);
  }

  private static BudgetRule rule(String clientId, Instant createdAt) {
    BudgetRule rule = new BudgetRule(clientId, createdAt);
    rule.update(BudgetScope.CLIENT, null, BudgetPeriod.MONTHLY, BigDecimal.TEN, List.of(50),
        null, createdAt);
    return rule;
  }

  @Test
  void ruleWithoutRequiredSettingsIsRejectedByTheDatabase() {
    assertThatThrownBy(() -> rules.saveAndFlush(new BudgetRule("acme", OCT_1)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void rulesAreFoundOnlyForTheirOwnerOldestFirst() {
    BudgetRule newer = rules.save(rule("acme", OCT_15));
    BudgetRule older = rules.save(rule("acme", OCT_1));
    rules.save(rule("globex", OCT_1));
    flushAndClear();

    assertThat(rules.findByClientIdOrderByCreatedAtAsc("acme")).extracting(BudgetRule::getId)
        .containsExactly(older.getId(), newer.getId());
    assertThat(rules.findByIdAndClientId(older.getId(), "acme")).isPresent();
    assertThat(rules.findByIdAndClientId(older.getId(), "globex")).isEmpty();
  }

  @Test
  void alertsAreFoundByRuleAndPeriodAndDeletedWithTheirRule() {
    UUID rule = UUID.randomUUID();
    UUID otherRule = UUID.randomUUID();
    alerts.save(new BudgetAlert(rule, OCT_1, 50, OCT_15));
    alerts.save(new BudgetAlert(rule, OCT_1, 80, OCT_15));
    alerts.save(new BudgetAlert(rule, NOV_1, 50, NOV_1));
    alerts.save(new BudgetAlert(otherRule, OCT_1, 50, OCT_15));
    flushAndClear();

    assertThat(alerts.findByRuleIdAndPeriodStart(rule, OCT_1))
        .extracting(BudgetAlert::getThresholdPercent).containsExactlyInAnyOrder(50, 80);

    alerts.deleteByRuleId(rule);
    flushAndClear();

    assertThat(alerts.findAll()).extracting(BudgetAlert::getThresholdPercent).containsExactly(50);
    assertThat(alerts.findByRuleIdAndPeriodStart(otherRule, OCT_1)).hasSize(1);
  }

  @Test
  void eachThresholdCanFireOnlyOncePerRuleAndPeriod() {
    UUID rule = UUID.randomUUID();
    alerts.saveAndFlush(new BudgetAlert(rule, OCT_1, 50, OCT_15));

    assertThatThrownBy(() -> alerts.saveAndFlush(new BudgetAlert(rule, OCT_1, 50, OCT_15)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }
}
