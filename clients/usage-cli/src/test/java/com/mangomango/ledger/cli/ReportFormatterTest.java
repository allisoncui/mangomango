// Generated using Claude Code.

package com.mangomango.ledger.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReportFormatterTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-10-19T18:00:00Z"), ZoneOffset.UTC);

  private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
  private final PrintStream stream = new PrintStream(buffer, true, StandardCharsets.UTF_8);

  private String render(UsageSummaryDto summary, String... args) {
    new ReportFormatter(stream).print(CliOptions.parse(args, CLOCK), summary);
    stream.flush();
    return buffer.toString(StandardCharsets.UTF_8);
  }

  private static UsageSummaryDto summary(UsageSummaryDto.Stats totals) {
    return new UsageSummaryDto(
        totals,
        List.of(
            new UsageSummaryDto.ModelCost(
                "openai", "gpt-4o", 2, 2400, new BigDecimal("0.040000"))));
  }

  private static UsageSummaryDto.Stats stats(long requests, Double avgLatency, Long p95) {
    return new UsageSummaryDto.Stats(
        requests, 3000, 600, 500, 3600, new BigDecimal("0.045000"), 0.25, avgLatency, p95);
  }

  @Test
  void printsHeaderTotalsAndCostByModel() {
    String report =
        render(summary(stats(3, 812.5, 1900L)), "--client-id", "acme", "--project", "chatbot",
            "--month", "2026-10");

    assertThat(report)
        .contains("AI model usage - 2026-10")
        .contains("client   acme")
        .contains("project  chatbot")
        .contains("period   2026-10-01T00:00:00Z .. 2026-11-01T00:00:00Z (UTC)")
        .contains("requests       3")
        .contains("input tokens   3,000 (500 cached)")
        .contains("total tokens   3,600")
        .contains("total cost     $0.0450")
        .contains("error rate     25.00%")
        .contains("avg latency    812.5 ms")
        .contains("p95 latency    1900 ms")
        .contains("Cost by model")
        .contains("openai/gpt-4o")
        .contains("$0.0400");
  }

  @Test
  void showsAllProjectsWhenNoProjectFilterWasGiven() {
    assertThat(render(summary(stats(3, 812.5, 1900L)), "--client-id", "acme"))
        .contains("project  (all)");
  }

  @Test
  void saysSoWhenNothingWasRecorded() {
    String report =
        render(new UsageSummaryDto(stats(0, null, null), List.of()), "--client-id", "acme");

    assertThat(report)
        .contains("no usage recorded for this client in this period")
        .doesNotContain("Cost by model");
  }

  @Test
  void rendersMissingLatenciesAsDash() {
    String report = render(summary(stats(3, null, null)), "--client-id", "acme");

    assertThat(report).contains("avg latency    - ms").contains("p95 latency    - ms");
  }

  private String renderBudgets(List<BudgetDto> rules) {
    new ReportFormatter(stream).printBudgets(rules);
    stream.flush();
    return buffer.toString(StandardCharsets.UTF_8);
  }

  private String renderSavings(SavingsDto analysis, String... args) {
    new ReportFormatter(stream).printSavings(CliOptions.parse(args, CLOCK), analysis);
    stream.flush();
    return buffer.toString(StandardCharsets.UTF_8);
  }

  private static SavingsDto.Alternative alternative(String model, String savings) {
    return new SavingsDto.Alternative(
        "google", model, new BigDecimal("0.0050"), new BigDecimal(savings),
        new BigDecimal("88.88"));
  }

  @Test
  void listsBudgetRulesWithSpendingAndCrossedThresholds() {
    String report =
        renderBudgets(
            List.of(
                new BudgetDto("CLIENT", null, "MONTHLY", new BigDecimal("100"),
                    new BigDecimal("12.5"), new BigDecimal("12.5"), List.of()),
                new BudgetDto("PROJECT", "chatbot", "DAILY", new BigDecimal("5"),
                    new BigDecimal("5.25"), new BigDecimal("105"), List.of(80, 100))));

    assertThat(report)
        .contains("Budgets (current period of each rule)")
        .contains("client")
        .contains("$12.5000")
        .contains("$100.0000")
        .contains("12.5%")
        .contains("project:chatbot")
        .contains("105.0%")
        .contains("! crossed 80%, 100%");
  }

  @Test
  void saysSoWhenThereAreNoBudgetRules() {
    assertThat(renderBudgets(List.of())).contains("no budget rules set for this client");
  }

  @Test
  void listsAtMostThreeCheaperModelsAndSkipsMoreExpensiveOnes() {
    SavingsDto analysis =
        new SavingsDto(
            3,
            new BigDecimal("0.045"),
            List.of(
                alternative("m1", "0.040"),
                alternative("m2", "0.030"),
                alternative("same", "0"),
                alternative("pricier", "-0.010"),
                alternative("m3", "0.020"),
                alternative("m4", "0.010")),
            List.of());

    String report = renderSavings(analysis, "--client-id", "acme");

    assertThat(report)
        .contains("requests     3")
        .contains("actual cost  $0.0450")
        .contains("google/m1")
        .contains("$0.0400")
        .contains("88.9%")
        .contains("google/m2")
        .contains("google/m3")
        .doesNotContain("google/m4")
        .doesNotContain("google/same")
        .doesNotContain("google/pricier");
  }

  @Test
  void saysSoWhenNoModelIsCheaperAndNamesUnknownModels() {
    SavingsDto analysis =
        new SavingsDto(
            1, new BigDecimal("0.001"), List.of(alternative("same", "0")),
            List.of("acme/in-house-1"));

    assertThat(renderSavings(analysis, "--client-id", "acme"))
        .contains("no cheaper model in the catalog can handle these calls")
        .contains("not in the catalog, so left out: acme/in-house-1");
  }

  @Test
  void notesThatSavingsIgnoreTheInstanceFilter() {
    SavingsDto analysis = new SavingsDto(1, BigDecimal.ONE, List.of(), List.of());

    assertThat(renderSavings(analysis, "--client-id", "acme", "--instance", "laptop-7"))
        .contains("--instance is not applied here");
  }

  @Test
  void explainsWhySectionIsUnavailable() {
    new ReportFormatter(stream).printUnavailable("Budgets", "HTTP 500: boom");
    stream.flush();

    assertThat(buffer.toString(StandardCharsets.UTF_8))
        .contains("Budgets")
        .contains("unavailable: HTTP 500: boom");
  }
}
