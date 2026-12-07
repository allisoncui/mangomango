// Generated using Claude Code.

package com.mangomango.ledger.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/**
 * Class test for {@link UsageStats}: {@code of} must agree with its helper {@code percentile}
 * and with its own totals. {@code UsageStatsTest} checks individual figures.
 */
class UsageStatsClassTest {

  private static UsageEvent event(long latencyMs, RequestStatus status, String cost) {
    return new UsageEvent("acme", null, "k-" + latencyMs + status, "openai", "gpt-4o", 100, 50, 10,
        new BigDecimal(cost), 1, Instant.parse("2026-10-15T12:00:00Z"), latencyMs, status, null,
        Instant.parse("2026-10-15T12:00:01Z"));
  }

  @Test
  void p95FromOfEqualsNearestRankPercentileOfTheSortedLatencies() {
    List<UsageEvent> events = new ArrayList<>();
    // Added in descending order so of() has to sort them.
    LongStream.rangeClosed(1, 20).map(i -> 21 - i)
        .forEach(ms -> events.add(event(ms * 100, RequestStatus.SUCCESS, "0.01")));

    UsageStats stats = UsageStats.of(events);
    long[] sorted = LongStream.rangeClosed(1, 20).map(ms -> ms * 100).toArray();

    assertThat(stats.p95LatencyMs()).isEqualTo(UsageStats.percentile(sorted, 95)).isEqualTo(1900);
  }

  @Test
  void percentileRanksAtTheEdges() {
    long[] sorted = {10, 20, 30, 40};

    assertThat(UsageStats.percentile(sorted, 0)).isEqualTo(10);
    assertThat(UsageStats.percentile(sorted, 25)).isEqualTo(10);
    assertThat(UsageStats.percentile(sorted, 26)).isEqualTo(20);
    assertThat(UsageStats.percentile(sorted, 100)).isEqualTo(40);
    assertThat(UsageStats.percentile(new long[0], 95)).isNull();
  }

  @Test
  void totalsAveragesAndErrorRateAreConsistentWithEachOther() {
    UsageStats stats = UsageStats.of(List.of(
        event(100, RequestStatus.SUCCESS, "0.10"),
        event(300, RequestStatus.ERROR, "0.20"),
        event(200, RequestStatus.SUCCESS, "0.30"),
        event(400, RequestStatus.ERROR, "0.40")));

    assertThat(stats.totalTokens()).isEqualTo(stats.inputTokens() + stats.outputTokens());
    assertThat(stats.averageTokensPerRequest())
        .isEqualTo((double) stats.totalTokens() / stats.requestCount());
    assertThat(stats.totalCost()).isEqualByComparingTo("1.00");
    assertThat(stats.averageCostPerRequest()).isEqualByComparingTo("0.25");
    assertThat(stats.errorRate()).isEqualTo(0.5);
    assertThat(stats.averageLatencyMs()).isEqualTo(250.0);
  }
}
