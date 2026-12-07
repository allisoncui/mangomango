// Generated using Claude Code.

package com.mangomango.ledger.cli;

import java.io.PrintStream;
import java.time.Clock;

/**
 * Client application 1: a terminal usage reporter.
 *
 * <p>Fetches one month of recorded usage for a client from the ledger service and prints a
 * plain-text report built from three operations: usage metrics, the client's budget rules, and a
 * savings analysis of the same month. Read-only: nothing is written back.
 *
 * <p>Only the metrics call is essential. If budgets or savings fail, that section says why and
 * the rest of the report still prints.
 */
public final class UsageReportCli {

  private final PrintStream out;
  private final PrintStream err;
  private final MetricsClient client;
  private final Clock clock;

  /**
   * Creates the application.
   *
   * @param out stream the report is written to
   * @param err stream errors are written to
   * @param client source of usage metrics, budgets and savings
   * @param clock source of the current time, used when {@code --month} is omitted
   */
  public UsageReportCli(PrintStream out, PrintStream err, MetricsClient client, Clock clock) {
    this.out = out;
    this.err = err;
    this.client = client;
    this.clock = clock;
  }

  /**
   * Runs the reporter.
   *
   * @param args raw command-line arguments
   * @return 0 when the report was printed, 1 on any error
   */
  public int run(String[] args) {
    if (CliOptions.wantsHelp(args)) {
      out.println(CliOptions.usageText());
      return 0;
    }
    try {
      CliOptions options = CliOptions.parse(args, clock);
      UsageSummaryDto summary = client.fetch(options);
      ReportFormatter report = new ReportFormatter(out);
      report.print(options, summary);
      printBudgets(report, options);
      if (summary.totals() != null && summary.totals().requestCount() > 0) {
        printSavings(report, options);
      }
      return 0;
    } catch (CliException e) {
      err.println("error: " + e.getMessage());
      return 1;
    }
  }

  private void printBudgets(ReportFormatter report, CliOptions options) {
    try {
      report.printBudgets(client.fetchBudgets(options));
    } catch (CliException e) {
      report.printUnavailable("Budgets", e.getMessage());
    }
  }

  private void printSavings(ReportFormatter report, CliOptions options) {
    try {
      report.printSavings(options, client.fetchSavings(options));
    } catch (CliException e) {
      report.printUnavailable("Savings opportunities", e.getMessage());
    }
  }

  /**
   * Command-line entry point.
   *
   * @param args raw command-line arguments
   */
  public static void main(String[] args) {
    UsageReportCli cli =
        new UsageReportCli(System.out, System.err, new MetricsClient(), Clock.systemUTC());
    System.exit(cli.run(args));
  }
}
