// Generated using Claude Code.

package com.mangomango.ledger.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Class test for {@link Granularity}: {@code bucketStart} and {@code next} must agree, because
 * {@code MetricsService} builds the time series by calling {@code bucketStart} once and then
 * {@code next} repeatedly, and assigns each event to a bucket with {@code bucketStart}.
 */
class GranularityClassTest {

  private static final List<Instant> SAMPLES = List.of(
      Instant.parse("2026-10-15T12:34:56.789Z"),
      Instant.parse("2026-01-31T23:59:59Z"),
      Instant.parse("2028-02-29T00:00:00Z"),
      Instant.parse("2026-12-31T23:00:00Z"));

  @ParameterizedTest
  @EnumSource(Granularity.class)
  void bucketStartIsStableAndNextBeginsTheFollowingBucket(Granularity granularity) {
    for (Instant at : SAMPLES) {
      Instant start = granularity.bucketStart(at);
      Instant next = granularity.next(start);

      assertThat(start).isBeforeOrEqualTo(at);
      assertThat(next).isAfter(at);
      assertThat(granularity.bucketStart(start)).isEqualTo(start);
      assertThat(granularity.bucketStart(next)).isEqualTo(next);
      assertThat(granularity.bucketStart(next.minusNanos(1))).isEqualTo(start);
    }
  }

  @Test
  void walkingMonthlyBucketsVisitsEachCalendarMonthOnce() {
    List<Instant> buckets = new ArrayList<>();
    Instant b = Granularity.MONTHLY.bucketStart(Instant.parse("2026-11-20T00:00:00Z"));
    while (b.isBefore(Instant.parse("2027-03-01T00:00:00Z"))) {
      buckets.add(b);
      b = Granularity.MONTHLY.next(b);
    }

    assertThat(buckets).containsExactly(
        Instant.parse("2026-11-01T00:00:00Z"),
        Instant.parse("2026-12-01T00:00:00Z"),
        Instant.parse("2027-01-01T00:00:00Z"),
        Instant.parse("2027-02-01T00:00:00Z"));
  }

  @Test
  void hourlyAndDailyBucketsTruncateInUtc() {
    Instant at = Instant.parse("2026-10-15T23:45:00Z");

    assertThat(Granularity.HOURLY.bucketStart(at)).isEqualTo(Instant.parse("2026-10-15T23:00:00Z"));
    assertThat(Granularity.DAILY.bucketStart(at)).isEqualTo(Instant.parse("2026-10-15T00:00:00Z"));
    assertThat(Granularity.DAILY.next(Granularity.DAILY.bucketStart(at)))
        .isEqualTo(Instant.parse("2026-10-16T00:00:00Z"));
  }
}
