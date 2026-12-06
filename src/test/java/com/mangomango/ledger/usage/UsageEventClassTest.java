// Generated using Claude Code.

package com.mangomango.ledger.usage;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Class test for {@link UsageEvent}: the constructor and getters together with the derived
 * {@code totalTokens} and {@code isError}, which metrics, budgets and savings all rely on.
 */
class UsageEventClassTest {

  private static final Instant AT = Instant.parse("2026-10-15T12:00:00Z");
  private static final Instant RECORDED = AT.plusSeconds(1);

  private static UsageEvent event(RequestStatus status) {
    return new UsageEvent("acme", null, "key-1", "openai", "gpt-4o", 10_000, 2_000, 4_000,
        new BigDecimal("0.040000"), 2, AT, 850, status, "bot", RECORDED);
  }

  @Test
  void constructorStoresEveryFieldAndAssignsAnId() {
    UsageEvent e = event(RequestStatus.SUCCESS);

    assertThat(e.getId()).isNotNull();
    assertThat(e.getClientId()).isEqualTo("acme");
    assertThat(e.getIdempotencyKey()).isEqualTo("key-1");
    assertThat(e.getProvider()).isEqualTo("openai");
    assertThat(e.getModelId()).isEqualTo("gpt-4o");
    assertThat(e.getInputTokens()).isEqualTo(10_000);
    assertThat(e.getOutputTokens()).isEqualTo(2_000);
    assertThat(e.getCachedInputTokens()).isEqualTo(4_000);
    assertThat(e.getCost()).isEqualByComparingTo("0.04");
    assertThat(e.getPricingVersion()).isEqualTo(2);
    assertThat(e.getRequestTimestamp()).isEqualTo(AT);
    assertThat(e.getLatencyMs()).isEqualTo(850);
    assertThat(e.getStatus()).isEqualTo(RequestStatus.SUCCESS);
    assertThat(e.getProjectTag()).isEqualTo("bot");
    assertThat(e.getRecordedAt()).isEqualTo(RECORDED);
  }

  @Test
  void totalTokensCountsInputOnceBecauseCachedTokensArePartOfInput() {
    assertThat(event(RequestStatus.SUCCESS).totalTokens()).isEqualTo(12_000);
  }

  @Test
  void isErrorFollowsStatus() {
    assertThat(event(RequestStatus.SUCCESS).isError()).isFalse();
    assertThat(event(RequestStatus.ERROR).isError()).isTrue();
  }

  @Test
  void everyEventGetsItsOwnId() {
    assertThat(event(RequestStatus.SUCCESS).getId())
        .isNotEqualTo(event(RequestStatus.SUCCESS).getId());
  }
}
