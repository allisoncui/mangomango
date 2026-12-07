// Generated using Claude Code.

package com.mangomango.ledger.cli;

import java.math.BigDecimal;
import java.util.List;

/**
 * The part of the service's savings-analysis response this client prints. Everything else in
 * the response is ignored.
 *
 * @param requestCount number of recorded calls the analysis re-priced
 * @param actualCost what those calls cost
 * @param alternatives qualifying alternative models, cheapest first
 * @param unknownModelsUsed models used in the range that are not in the service's catalog
 */
public record SavingsDto(
    long requestCount,
    BigDecimal actualCost,
    List<Alternative> alternatives,
    List<String> unknownModelsUsed) {

  /** Replaces absent lists with empty ones so callers never have to null-check. */
  public SavingsDto {
    alternatives = alternatives == null ? List.of() : List.copyOf(alternatives);
    unknownModelsUsed = unknownModelsUsed == null ? List.of() : List.copyOf(unknownModelsUsed);
  }

  /**
   * One alternative model's projected cost for the same token volumes.
   *
   * @param provider provider name
   * @param modelId model identifier
   * @param projectedCost cost under this model
   * @param savings actual minus projected cost; negative means more expensive
   * @param savingsPercent savings as a percentage of the actual cost
   */
  public record Alternative(
      String provider,
      String modelId,
      BigDecimal projectedCost,
      BigDecimal savings,
      BigDecimal savingsPercent) {}
}
