// Generated using Claude Code.

package com.mangomango.ledger.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * Class test for {@link Money}: {@code tokenCost}, {@code round} and {@code percent} are used in
 * the same sequence the pricing and budget code uses them (price tokens, add, round, compare with
 * a limit), checking scale and rounding at each step.
 */
class MoneyClassTest {

  @Test
  void tokenCostIsPerMillionAtMoneyScale() {
    BigDecimal cost = Money.tokenCost(1_000_000, new BigDecimal("2.50"));

    assertThat(cost).isEqualTo(new BigDecimal("2.500000"));
    assertThat(cost.scale()).isEqualTo(Money.SCALE);
  }

  @Test
  void tokenCostRoundsHalfUpAtTheSixthDecimal() {
    // 1 token at $0.50/M is $0.0000005: exactly half, rounds up. At $0.40/M it rounds down.
    assertThat(Money.tokenCost(1, new BigDecimal("0.50"))).isEqualTo(new BigDecimal("0.000001"));
    assertThat(Money.tokenCost(1, new BigDecimal("0.40"))).isEqualTo(new BigDecimal("0.000000"));
    assertThat(Money.tokenCost(0, new BigDecimal("99"))).isEqualTo(new BigDecimal("0.000000"));
  }

  @Test
  void roundSetsMoneyScaleWhetherTheAmountHasMoreOrFewerDecimals() {
    assertThat(Money.round(new BigDecimal("1.2345675"))).isEqualTo(new BigDecimal("1.234568"));
    assertThat(Money.round(new BigDecimal("2"))).isEqualTo(new BigDecimal("2.000000"));
  }

  @Test
  void percentHasTwoDecimalsAndIsZeroForZeroWhole() {
    assertThat(Money.percent(new BigDecimal("5"), BigDecimal.TEN))
        .isEqualTo(new BigDecimal("50.00"));
    assertThat(Money.percent(BigDecimal.ONE, new BigDecimal("3")))
        .isEqualTo(new BigDecimal("33.33"));
    assertThat(Money.percent(new BigDecimal("2"), new BigDecimal("3")))
        .isEqualTo(new BigDecimal("66.67"));
    assertThat(Money.percent(BigDecimal.ONE, BigDecimal.ZERO))
        .isEqualTo(new BigDecimal("0.00"));
  }

  @Test
  void pricedCallsComparedWithLimitGiveTheBudgetPercentage() {
    // 100k input at $2.50/M plus 20k output at $10/M = $0.45, against a $1.00 limit.
    BigDecimal spent = Money.round(Money.tokenCost(100_000, new BigDecimal("2.50"))
        .add(Money.tokenCost(20_000, new BigDecimal("10.00"))));

    assertThat(spent).isEqualTo(new BigDecimal("0.450000"));
    assertThat(Money.percent(spent, new BigDecimal("1.00"))).isEqualTo(new BigDecimal("45.00"));
  }
}
