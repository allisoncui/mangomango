// Generated using Claude Code.

package com.mangomango.ledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangomango.ledger.budget.BudgetPeriod;
import com.mangomango.ledger.budget.BudgetRuleRequest;
import com.mangomango.ledger.budget.BudgetScope;
import com.mangomango.ledger.recommendation.RecommendationResponse;
import com.mangomango.ledger.savings.SavingsRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Records copy their collections on construction (the SpotBugs EI_EXPOSE_REP fixes), so changing
 * the caller's list afterwards, or the list the record returns, cannot change the record.
 */
class RecordCopiesTest {

  @Nested
  class ResponseRecords {

    @Test
    void laterChangesToTheSourceListAreNotSeen() {
      List<String> details = new ArrayList<>(List.of("a"));
      ErrorResponse response = new ErrorResponse("bad_request", "msg", details);

      details.add("b");

      assertThat(response.details()).containsExactly("a");
    }

    @Test
    void returnedListIsUnmodifiable() {
      ErrorResponse response = new ErrorResponse("bad_request", "msg", List.of("a"));

      assertThatThrownBy(() -> response.details().add("b"))
          .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void mapsKeepInsertionOrderAndAreUnmodifiable() {
      Map<String, Double> weights = new LinkedHashMap<>();
      weights.put("quality", 0.5);
      weights.put("cost", 0.3);
      weights.put("latency", 0.2);

      RecommendationResponse response =
          new RecommendationResponse(null, null, false, weights, List.of(), List.of());
      weights.put("reliability", 0.0);

      assertThat(response.weights().keySet()).containsExactly("quality", "cost", "latency");
      assertThatThrownBy(() -> response.weights().put("x", 1.0))
          .isInstanceOf(UnsupportedOperationException.class);
    }
  }

  @Nested
  class RequestRecords {

    @Test
    void nullListStaysNullSoValidationCanReportIt() {
      BudgetRuleRequest request = new BudgetRuleRequest(
          BudgetScope.CLIENT, null, BudgetPeriod.MONTHLY, BigDecimal.TEN, null, null);

      assertThat(request.thresholds()).isNull();
    }

    @Test
    void nullElementsAreKeptSoValidationCanReportThem() {
      BudgetRuleRequest request = new BudgetRuleRequest(BudgetScope.CLIENT, null,
          BudgetPeriod.MONTHLY, BigDecimal.TEN, Arrays.asList(50, null), null);

      assertThat(request.thresholds()).containsExactly(50, null);
    }

    @Test
    void absentAlternativesStayNull() {
      Instant now = Instant.parse("2026-10-01T00:00:00Z");

      assertThat(new SavingsRequest(now, now, null, null).alternatives()).isNull();
    }
  }
}
