// Generated using Claude Code.

package com.mangomango.ledger.cli;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;

/** Renders a usage summary, budget rules and savings opportunities as plain text. */
public class ReportFormatter {

  private static final String ROW = "  %-28s %10s %12s %12s%n";
  private static final String BUDGET_ROW = "  %-28s %-8s %12s %12s %7s%s%n";
  private static final String SAVINGS_ROW = "  %-28s %12s %12s %8s%n";

  /** The most alternatives listed under savings opportunities. */
  static final int MAX_ALTERNATIVES = 3;

  private final PrintStream out;

  /**
   * Creates a formatter.
   *
   * @param out stream the report is written to
   */
  public ReportFormatter(PrintStream out) {
    this.out = out;
  }

  /**
   * Writes the report.
   *
   * @param options the command line the report answers
   * @param summary the service's response
   */
  public void print(CliOptions options, UsageSummaryDto summary) {
    print("AI model usage - %s%n", options.range().month());
    print("  client   %s%n", options.clientId());
    print("  project  %s%n", options.project() == null ? "(all)" : options.project());
    print("  instance %s%n", options.instance() == null ? "(all)" : options.instance());
    print("  period   %s .. %s (UTC)%n", options.range().start(), options.range().end());

    UsageSummaryDto.Stats totals = summary.totals();
    print("%nTotals%n");
    if (totals == null || totals.requestCount() == 0) {
      print("  no usage recorded for this client in this period%n");
      return;
    }
    print("  requests       %,d%n", totals.requestCount());
    print("  input tokens   %,d (%,d cached)%n", totals.inputTokens(), totals.cachedInputTokens());
    print("  output tokens  %,d%n", totals.outputTokens());
    print("  total tokens   %,d%n", totals.totalTokens());
    print("  total cost     $%s%n", money(totals.totalCost()));
    print("  error rate     %.2f%%%n", totals.errorRate() * 100);
    print("  avg latency    %s ms%n", latency(totals.averageLatencyMs()));
    print("  p95 latency    %s ms%n", totals.p95LatencyMs() == null ? "-" : totals.p95LatencyMs());

    print("%nCost by model%n");
    print(ROW, "MODEL", "REQUESTS", "TOKENS", "COST");
    for (UsageSummaryDto.ModelCost model : summary.costBreakdown()) {
      print(
          ROW,
          model.provider() + "/" + model.modelId(),
          String.format(Locale.US, "%,d", model.requestCount()),
          String.format(Locale.US, "%,d", model.totalTokens()),
          "$" + money(model.totalCost()));
    }
  }

  private void print(String format, Object... args) {
    out.printf(Locale.US, format, args);
  }

  /**
   * Writes the budgets section.
   *
   * @param rules the client's budget rules with their current spending
   */
  public void printBudgets(List<BudgetDto> rules) {
    print("%nBudgets (current period of each rule)%n");
    if (rules.isEmpty()) {
      print("  no budget rules set for this client%n");
      return;
    }
    print(BUDGET_ROW, "RULE", "PERIOD", "SPENT", "LIMIT", "USED", "");
    for (BudgetDto rule : rules) {
      print(
          BUDGET_ROW,
          rule.label(),
          rule.period(),
          "$" + money(rule.currentSpend()),
          "$" + money(rule.limitAmount()),
          percent(rule.percentConsumed()),
          rule.crossedThresholds().isEmpty()
              ? ""
              : "  ! crossed " + percentList(rule.crossedThresholds()));
    }
  }

  /**
   * Writes the savings section: up to {@link #MAX_ALTERNATIVES} cheaper models.
   *
   * @param options the command line the report answers
   * @param analysis the service's savings analysis for the same month and project
   */
  public void printSavings(CliOptions options, SavingsDto analysis) {
    print("%nSavings opportunities (same calls, re-priced on other catalog models)%n");
    if (options.instance() != null) {
      print("  note: covers every instance of the client; --instance is not applied here%n");
    }
    print("  requests     %,d%n", analysis.requestCount());
    print("  actual cost  $%s%n", money(analysis.actualCost()));
    List<SavingsDto.Alternative> cheaper =
        analysis.alternatives().stream()
            .filter(a -> a.savings() != null && a.savings().signum() > 0)
            .limit(MAX_ALTERNATIVES)
            .toList();
    if (cheaper.isEmpty()) {
      print("  no cheaper model in the catalog can handle these calls%n");
    } else {
      print(SAVINGS_ROW, "MODEL", "WOULD COST", "SAVES", "SAVES %");
      for (SavingsDto.Alternative alternative : cheaper) {
        print(
            SAVINGS_ROW,
            alternative.provider() + "/" + alternative.modelId(),
            "$" + money(alternative.projectedCost()),
            "$" + money(alternative.savings()),
            percent(alternative.savingsPercent()));
      }
    }
    if (!analysis.unknownModelsUsed().isEmpty()) {
      print(
          "  note: not in the catalog, so left out: %s%n",
          String.join(", ", analysis.unknownModelsUsed()));
    }
  }

  /**
   * Writes a section the service could not provide, so the rest of the report still prints.
   *
   * @param title section title
   * @param reason why it is missing
   */
  public void printUnavailable(String title, String reason) {
    print("%n%s%n  unavailable: %s%n", title, reason);
  }

  private static String money(BigDecimal amount) {
    return amount == null ? "-" : amount.setScale(4, RoundingMode.HALF_UP).toPlainString();
  }

  private static String percent(BigDecimal value) {
    return value == null ? "-" : value.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%";
  }

  private static String percentList(List<Integer> values) {
    return String.join(", ", values.stream().map(v -> v + "%").toList());
  }

  private static String latency(Double value) {
    return value == null ? "-" : String.format(Locale.US, "%.1f", value);
  }
}
