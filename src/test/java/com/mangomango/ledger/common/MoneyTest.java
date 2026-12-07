// Generated using Claude Code.

package com.mangomango.ledger.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Unit tests for the money helpers every cost and percentage goes through. */
class MoneyTest {

  @Test
  void percentOfNegativePartIsNegative() {
    // An alternative that costs $0.50 more than the $2.00 actually spent.
    assertThat(Money.percent(new BigDecimal("-0.50"), new BigDecimal("2.00")))
        .isEqualByComparingTo("-25.00");
  }

  @Test
  void percentOfZeroWholeIsZero() {
    assertThat(Money.percent(BigDecimal.ONE, BigDecimal.ZERO)).isEqualByComparingTo("0.00");
  }

  @Test
  void percentRoundsHalfUpToTwoDecimals() {
    assertThat(Money.percent(BigDecimal.ONE, new BigDecimal("3"))).isEqualByComparingTo("33.33");
    assertThat(Money.percent(new BigDecimal("2"), new BigDecimal("3")))
        .isEqualByComparingTo("66.67");
  }

  @Test
  void tokenCostRoundsHalfUpAtTheSixthDecimal() {
    // One token at $0.50 per million is $0.0000005, exactly half of the smallest unit.
    assertThat(Money.tokenCost(1, new BigDecimal("0.50"))).isEqualByComparingTo("0.000001");
    // At $0.49 per million it is $0.00000049, below half, so it rounds down.
    assertThat(Money.tokenCost(1, new BigDecimal("0.49"))).isEqualByComparingTo("0");
  }
}
