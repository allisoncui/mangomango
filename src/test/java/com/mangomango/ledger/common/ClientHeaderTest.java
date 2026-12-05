// Generated using Claude Code.

package com.mangomango.ledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Partitions of the X-Client-Id header, including its length boundary (finding F1). */
class ClientHeaderTest {

  @Test
  void trimsSurroundingWhitespace() {
    assertThat(ClientHeader.require("  demo  ")).isEqualTo("demo");
  }

  @Test
  void rejectsNullHeader() {
    assertThatThrownBy(() -> ClientHeader.require(null))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining(ClientHeader.NAME);
  }

  @Test
  void rejectsBlankHeader() {
    assertThatThrownBy(() -> ClientHeader.require("   "))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining(ClientHeader.NAME);
  }

  @Test
  void acceptsIdBelowTheLengthLimit() {
    String belowLimit = "c".repeat(ClientHeader.MAX_LENGTH - 1);
    assertThat(ClientHeader.require(belowLimit)).isEqualTo(belowLimit);
  }

  @Test
  void acceptsIdAtTheLengthLimit() {
    String atLimit = "c".repeat(ClientHeader.MAX_LENGTH);
    assertThat(ClientHeader.require(atLimit)).isEqualTo(atLimit);
  }

  @Test
  void rejectsIdAboveTheLengthLimit() {
    String aboveLimit = "c".repeat(ClientHeader.MAX_LENGTH + 1);
    assertThatThrownBy(() -> ClientHeader.require(aboveLimit))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining(ClientHeader.NAME);
  }

  @Test
  void lengthLimitAppliesAfterTrimming() {
    // Padding must not push an otherwise valid ID over the limit.
    String atLimitPadded = "  " + "c".repeat(ClientHeader.MAX_LENGTH) + "  ";
    assertThat(ClientHeader.require(atLimitPadded)).hasSize(ClientHeader.MAX_LENGTH);
  }
}
