// Generated using Claude Code.

package com.mangomango.ledger.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Class test for {@link ModelPrice}: the constructor, getters, {@code key()} and the
 * cached-price fallback, checked together on one pricing version.
 */
class ModelPriceClassTest {

  private static final Instant EFFECTIVE = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant CREATED = Instant.parse("2025-12-01T00:00:00Z");

  private static ModelPrice price(BigDecimal cached) {
    return new ModelPrice("openai", "gpt-4o", 3, new BigDecimal("2.50"), new BigDecimal("10.00"),
        cached, 128_000, 4, EFFECTIVE, CREATED);
  }

  @Test
  void constructorStoresEveryFieldAndIdIsAssignedOnlyByTheDatabase() {
    ModelPrice p = price(new BigDecimal("1.25"));

    assertThat(p.getId()).isNull();
    assertThat(p.getProvider()).isEqualTo("openai");
    assertThat(p.getModelId()).isEqualTo("gpt-4o");
    assertThat(p.getVersion()).isEqualTo(3);
    assertThat(p.getInputPricePerMillion()).isEqualByComparingTo("2.50");
    assertThat(p.getOutputPricePerMillion()).isEqualByComparingTo("10.00");
    assertThat(p.getCachedInputPricePerMillion()).isEqualByComparingTo("1.25");
    assertThat(p.getContextWindow()).isEqualTo(128_000);
    assertThat(p.getCapabilityTier()).isEqualTo(4);
    assertThat(p.getEffectiveFrom()).isEqualTo(EFFECTIVE);
    assertThat(p.getCreatedAt()).isEqualTo(CREATED);
  }

  @Test
  void keyMatchesTheKeyClientsLookUpWith() {
    assertThat(price(null).key()).isEqualTo(ModelKey.of(" OpenAI ", "GPT-4o"));
  }

  @Test
  void cachedPriceIsUsedWhenSetAndFallsBackToInputPriceWhenNot() {
    assertThat(price(new BigDecimal("1.25")).effectiveCachedInputPricePerMillion())
        .isEqualByComparingTo("1.25");

    ModelPrice withoutCachedPrice = price(null);

    assertThat(withoutCachedPrice.getCachedInputPricePerMillion()).isNull();
    assertThat(withoutCachedPrice.effectiveCachedInputPricePerMillion())
        .isEqualByComparingTo(withoutCachedPrice.getInputPricePerMillion());
  }

  @Test
  void zeroCachedPriceIsKeptRatherThanTreatedAsUnset() {
    assertThat(price(BigDecimal.ZERO).effectiveCachedInputPricePerMillion())
        .isEqualByComparingTo("0");
  }
}
