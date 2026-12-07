// Generated using Claude Code.

package com.mangomango.ledger.cli;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * The part of one budget rule from the service's budget operation that this client prints.
 * Everything else in the response is ignored.
 *
 * @param scope what spending the rule counts: {@code CLIENT}, {@code PROJECT} or
 *     {@code PROVIDER}
 * @param scopeValue project tag or provider, or null for client-wide rules
 * @param period reset period: {@code DAILY}, {@code WEEKLY} or {@code MONTHLY}
 * @param limitAmount spending limit per period
 * @param currentSpend spending so far in the current period
 * @param percentConsumed current spending as a percentage of the limit
 * @param crossedThresholds alert thresholds, in percent, already crossed this period
 */
public record BudgetDto(
    String scope,
    String scopeValue,
    String period,
    BigDecimal limitAmount,
    BigDecimal currentSpend,
    BigDecimal percentConsumed,
    List<Integer> crossedThresholds) {

  /** Replaces an absent threshold list with an empty one so callers never have to null-check. */
  public BudgetDto {
    crossedThresholds = crossedThresholds == null ? List.of() : List.copyOf(crossedThresholds);
  }

  /** Returns a short label for the rule, such as {@code client} or {@code project:chatbot}. */
  public String label() {
    String name = scope == null ? "?" : scope.toLowerCase(Locale.ROOT);
    return scopeValue == null ? name : name + ":" + scopeValue;
  }
}
