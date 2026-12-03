// Generated using Claude Code.

package com.mangomango.ledger.budget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Class test for {@link BudgetRule}. The constructor, {@code update} and the getters are called
 * as a sequence on one object, checking the state each step leaves behind: identity and creation
 * time never change, every editable field is replaced, and the threshold list cannot be changed
 * from outside the entity.
 */
class BudgetRuleClassTest {

  private static final Instant CREATED = Instant.parse("2026-10-01T00:00:00Z");
  private static final Instant FIRST_EDIT = CREATED.plusSeconds(3600);
  private static final Instant SECOND_EDIT = CREATED.plusSeconds(7200);

  private BudgetRule rule;

  @BeforeEach
  void newRule() {
    rule = new BudgetRule("acme", CREATED);
  }

  @Test
  void newRuleHasIdentityAndTimestampsButNoSettingsUntilUpdated() {
    assertThat(rule.getId()).isNotNull();
    assertThat(rule.getClientId()).isEqualTo("acme");
    assertThat(rule.getCreatedAt()).isEqualTo(CREATED);
    assertThat(rule.getUpdatedAt()).isEqualTo(CREATED);
    assertThat(rule.getScope()).isNull();
    assertThat(rule.getPeriod()).isNull();
    assertThat(rule.getThresholds()).isEmpty();
  }

  @Test
  void updateReplacesEverySettingButKeepsIdentityAndCreationTime() {
    UUID id = rule.getId();

    rule.update(BudgetScope.PROJECT, "bot", BudgetPeriod.WEEKLY, new BigDecimal("25.00"),
        List.of(50, 80), "https://example.com/hook", FIRST_EDIT);

    assertThat(rule.getId()).isEqualTo(id);
    assertThat(rule.getClientId()).isEqualTo("acme");
    assertThat(rule.getScope()).isEqualTo(BudgetScope.PROJECT);
    assertThat(rule.getScopeValue()).isEqualTo("bot");
    assertThat(rule.getPeriod()).isEqualTo(BudgetPeriod.WEEKLY);
    assertThat(rule.getLimitAmount()).isEqualByComparingTo("25.00");
    assertThat(rule.getThresholds()).containsExactly(50, 80);
    assertThat(rule.getCallbackUrl()).isEqualTo("https://example.com/hook");
    assertThat(rule.getCreatedAt()).isEqualTo(CREATED);
    assertThat(rule.getUpdatedAt()).isEqualTo(FIRST_EDIT);
  }

  @Test
  void secondUpdateReplacesThresholdsAndClearsOptionalFields() {
    rule.update(BudgetScope.PROJECT, "bot", BudgetPeriod.WEEKLY, BigDecimal.ONE,
        List.of(50, 80), "https://example.com/hook", FIRST_EDIT);

    rule.update(BudgetScope.CLIENT, null, BudgetPeriod.MONTHLY, BigDecimal.TEN,
        List.of(100), null, SECOND_EDIT);

    assertThat(rule.getThresholds()).containsExactly(100);
    assertThat(rule.getScope()).isEqualTo(BudgetScope.CLIENT);
    assertThat(rule.getScopeValue()).isNull();
    assertThat(rule.getCallbackUrl()).isNull();
    assertThat(rule.getUpdatedAt()).isEqualTo(SECOND_EDIT);
  }

  @Test
  void thresholdsCannotBeChangedThroughTheCallersListOrTheGetter() {
    List<Integer> source = new ArrayList<>(List.of(50));
    rule.update(BudgetScope.CLIENT, null, BudgetPeriod.DAILY, BigDecimal.ONE, source, null,
        FIRST_EDIT);

    source.add(90);

    assertThat(rule.getThresholds()).containsExactly(50);
    assertThatThrownBy(() -> rule.getThresholds().add(1))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void everyRuleGetsItsOwnId() {
    assertThat(new BudgetRule("acme", CREATED).getId()).isNotEqualTo(rule.getId());
  }
}
