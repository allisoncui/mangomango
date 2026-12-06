// Generated using Claude Code.

package com.mangomango.ledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Partitions of the two client-identifying headers, including their length boundaries. */
class ClientHeaderTest {

  @Nested
  class RequiredClientId {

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
  }

  @Nested
  class OptionalInstance {

    @Test
    void absentHeaderIsNotAnInstance() {
      assertThat(ClientHeader.optionalInstance(null)).isNull();
    }

    @Test
    void blankHeaderIsTreatedAsAbsent() {
      assertThat(ClientHeader.optionalInstance("   ")).isNull();
    }

    @Test
    void trimsSurroundingWhitespace() {
      assertThat(ClientHeader.optionalInstance(" laptop-7#3120 ")).isEqualTo("laptop-7#3120");
    }

    @Test
    void acceptsNameAtTheLengthLimit() {
      String atLimit = "i".repeat(ClientHeader.MAX_INSTANCE_LENGTH);
      assertThat(ClientHeader.optionalInstance(atLimit)).isEqualTo(atLimit);
    }

    @Test
    void acceptsNameBelowTheLengthLimit() {
      String belowLimit = "i".repeat(ClientHeader.MAX_INSTANCE_LENGTH - 1);
      assertThat(ClientHeader.optionalInstance(belowLimit)).isEqualTo(belowLimit);
    }

    @Test
    void rejectsNameAboveTheLengthLimit() {
      String aboveLimit = "i".repeat(ClientHeader.MAX_INSTANCE_LENGTH + 1);
      assertThatThrownBy(() -> ClientHeader.optionalInstance(aboveLimit))
          .isInstanceOf(ValidationException.class)
          .hasMessageContaining(ClientHeader.INSTANCE_NAME);
    }

    @Test
    void lengthLimitAppliesAfterTrimming() {
      String atLimitPadded = "  " + "i".repeat(ClientHeader.MAX_INSTANCE_LENGTH) + "  ";
      assertThat(ClientHeader.optionalInstance(atLimitPadded))
          .hasSize(ClientHeader.MAX_INSTANCE_LENGTH);
    }
  }
}
