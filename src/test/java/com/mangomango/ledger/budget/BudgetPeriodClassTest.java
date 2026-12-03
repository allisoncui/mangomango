// Generated using Claude Code.

package com.mangomango.ledger.budget;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Class test for {@link BudgetPeriod}: checks that its two units, {@code start} and {@code end},
 * agree with each other for every period. {@code BudgetPeriodTest} checks each value on its own.
 */
class BudgetPeriodClassTest {

  /** Mid-period, month and year ends, a leap day, a Monday and a Sunday. */
  private static final List<Instant> SAMPLES = List.of(
      Instant.parse("2026-10-15T12:00:00Z"),
      Instant.parse("2026-02-28T23:59:59Z"),
      Instant.parse("2028-02-29T00:00:00Z"),
      Instant.parse("2026-12-31T23:59:59.999Z"),
      Instant.parse("2026-11-30T00:00:00Z"),
      Instant.parse("2027-01-03T10:00:00Z"));

  @ParameterizedTest
  @EnumSource(BudgetPeriod.class)
  void everyInstantLiesInsideItsPeriodAndPeriodsTileWithoutGaps(BudgetPeriod period) {
    for (Instant at : SAMPLES) {
      Instant start = period.start(at);
      Instant end = period.end(at);

      assertThat(start).isBeforeOrEqualTo(at);
      assertThat(end).isAfter(at);
      // The start belongs to the same period; the end is the first instant of the next one.
      assertThat(period.end(start)).isEqualTo(end);
      assertThat(period.start(end)).isEqualTo(end);
      assertThat(period.start(end.minusNanos(1))).isEqualTo(start);
    }
  }

  @Test
  void weekCrossingYearBoundaryRunsMondayToMonday() {
    Instant newYearsDay = Instant.parse("2027-01-01T08:00:00Z");

    assertThat(BudgetPeriod.WEEKLY.start(newYearsDay))
        .isEqualTo(Instant.parse("2026-12-28T00:00:00Z"));
    assertThat(BudgetPeriod.WEEKLY.end(newYearsDay))
        .isEqualTo(Instant.parse("2027-01-04T00:00:00Z"));
  }

  @Test
  void monthLengthFollowsTheCalendar() {
    Instant leapFebruary = Instant.parse("2028-02-15T00:00:00Z");
    Instant february = Instant.parse("2026-02-15T00:00:00Z");

    assertThat(Duration.between(BudgetPeriod.MONTHLY.start(leapFebruary),
        BudgetPeriod.MONTHLY.end(leapFebruary))).isEqualTo(Duration.ofDays(29));
    assertThat(Duration.between(BudgetPeriod.MONTHLY.start(february),
        BudgetPeriod.MONTHLY.end(february))).isEqualTo(Duration.ofDays(28));
  }
}
