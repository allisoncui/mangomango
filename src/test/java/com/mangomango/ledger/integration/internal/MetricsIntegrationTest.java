// Generated using Claude Code.

package com.mangomango.ledger.integration.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangomango.ledger.metrics.Granularity;
import com.mangomango.ledger.metrics.GroupBy;
import com.mangomango.ledger.metrics.MetricsQuery;
import com.mangomango.ledger.metrics.MetricsService;
import com.mangomango.ledger.metrics.UsageSummary;
import com.mangomango.ledger.usage.RequestStatus;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Internal integration: usage metrics computed from stored usage.
 *
 * <p>Integrates {@code MetricsService} with {@code UsageEventRepository.findInRange} (the
 * database decides which rows fall in {@code [start, end)}), {@code UsageStats},
 * {@code Granularity} and {@code GroupBy}. The rows are written through the real
 * {@code UsageService}, so names are already normalized and costs already priced. Reuses the
 * scenarios of {@code MetricsServiceTest}, with its mocked repository replaced by the real one.
 */
class MetricsIntegrationTest extends InternalIntegrationTestBase {

  private static final Instant OCTOBER_FIRST = Instant.parse("2026-10-01T00:00:00Z");

  @Autowired MetricsService metricsService;

  @BeforeEach
  void addModels() {
    addPrice("openai", "gpt-4o", "2.50", "10.00", 128_000, 4, LONG_AGO);
    addPrice("anthropic", "claude-sonnet-4", "3.00", "15.00", 200_000, 4, LONG_AGO);
  }

  private UsageSummary summarize(String clientId, Instant start, Instant end, String provider,
      String model, String project, Granularity granularity, GroupBy groupBy) {
    return metricsService.summarize(clientId,
        new MetricsQuery(start, end, provider, model, project, null, granularity, groupBy));
  }

  @Test
  void rangeIncludesItsStartAndExcludesItsEnd() {
    log("acme", "openai", "gpt-4o", 1_000, 100, OCTOBER_FIRST);
    log("acme", "openai", "gpt-4o", 1_000, 100, NOW.minusSeconds(1));
    log("acme", "openai", "gpt-4o", 1_000, 100, NOW);

    UsageSummary summary =
        summarize("acme", OCTOBER_FIRST, NOW, null, null, null, Granularity.DAILY, null);

    assertThat(summary.totals().requestCount()).isEqualTo(2);
  }

  @Test
  void filtersMatchNormalizedStoredNamesAndOtherClientsAreNeverCounted() {
    log("acme", "OpenAI", "GPT-4o", 1_000, 100, NOW.minusSeconds(60), 500, RequestStatus.SUCCESS,
        " bot ");
    log("acme", "anthropic", "claude-sonnet-4", 1_000, 100, NOW.minusSeconds(60));
    log("globex", "openai", "gpt-4o", 1_000, 100, NOW.minusSeconds(60));

    assertThat(summarize("acme", OCTOBER_FIRST, NOW, null, null, null, Granularity.DAILY, null)
        .totals().requestCount()).isEqualTo(2);
    assertThat(summarize("acme", OCTOBER_FIRST, NOW, " OpenAI ", null, null, Granularity.DAILY,
        null).totals().requestCount()).isEqualTo(1);
    assertThat(summarize("acme", OCTOBER_FIRST, NOW, null, "GPT-4o", null, Granularity.DAILY,
        null).totals().requestCount()).isEqualTo(1);
    assertThat(summarize("acme", OCTOBER_FIRST, NOW, null, null, "bot", Granularity.DAILY,
        null).totals().requestCount()).isEqualTo(1);
  }

  @Test
  void timeSeriesGroupsAndBreakdownAreBuiltFromTheStoredRows() {
    Instant thirteenth = Instant.parse("2026-10-13T09:00:00Z");
    log("acme", "openai", "gpt-4o", 1_000_000, 0, thirteenth, 400, RequestStatus.SUCCESS, null);
    log("acme", "openai", "gpt-4o", 1_000_000, 0, thirteenth, 600, RequestStatus.ERROR, null);
    log("acme", "anthropic", "claude-sonnet-4", 1_000_000, 0, NOW.minusSeconds(60));

    UsageSummary summary = summarize("acme", Instant.parse("2026-10-13T00:00:00Z"),
        Instant.parse("2026-10-16T00:00:00Z"), null, null, null, Granularity.DAILY,
        GroupBy.PROVIDER);

    assertThat(summary.timeSeries()).extracting(UsageSummary.TimePoint::requestCount)
        .containsExactly(2L, 0L, 1L);
    assertThat(summary.groups()).extracting(UsageSummary.Group::key)
        .containsExactly("anthropic", "openai");
    assertThat(summary.groups().get(1).stats().errorRate()).isEqualTo(0.5);
    assertThat(summary.groups().get(1).stats().averageLatencyMs()).isEqualTo(500.0);
    assertThat(summary.costBreakdown()).extracting(UsageSummary.ModelCost::modelId)
        .containsExactly("gpt-4o", "claude-sonnet-4");
    assertThat(summary.totals().totalCost()).isEqualByComparingTo("8.00");
  }
}
