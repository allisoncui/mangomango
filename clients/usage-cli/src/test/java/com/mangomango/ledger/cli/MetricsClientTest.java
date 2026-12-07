// Generated using Claude Code.

package com.mangomango.ledger.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MetricsClientTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-10-19T18:00:00Z"), ZoneOffset.UTC);

  private static final String SUMMARY_JSON =
      """
      {
        "totals": {
          "requestCount": 3, "inputTokens": 3000, "outputTokens": 600,
          "cachedInputTokens": 500, "totalTokens": 3600, "totalCost": 0.045000,
          "errorRate": 0.3333333333333333, "averageLatencyMs": 812.5, "p95LatencyMs": 1900
        },
        "costBreakdown": [
          {"provider": "openai", "modelId": "gpt-4o",
           "requestCount": 2, "totalTokens": 2400, "totalCost": 0.040000}
        ],
        "timeSeries": [{"bucketStart": "2026-10-01T00:00:00Z", "requestCount": 3}],
        "fieldAddedLater": "ignored"
      }
      """;

  private static final String BUDGETS_JSON =
      """
      [
        {"status": "ok", "ruleId": "6f1c2a8e-0000-4000-8000-000000000001", "scope": "PROJECT",
         "scopeValue": "chatbot", "period": "MONTHLY", "limitAmount": 50.00,
         "thresholds": [50, 80, 100], "callbackUrl": null, "currentSpend": 42.10,
         "percentConsumed": 84.2, "crossedThresholds": [50, 80]}
      ]
      """;

  private static final String SAVINGS_JSON =
      """
      {
        "start": "2026-10-01T00:00:00Z", "end": "2026-11-01T00:00:00Z", "projectTag": null,
        "requestCount": 3, "actualCost": 0.045, "largestRequestTokens": 1200,
        "highestCapabilityTierUsed": 2,
        "alternatives": [
          {"provider": "google", "modelId": "gemini-2.0-flash", "projectedCost": 0.005,
           "savings": 0.040, "savingsPercent": 88.9, "averageLatencyMs": null,
           "currentlyUsed": false, "requestsPricedAtCurrentRate": 0}
        ],
        "excluded": [],
        "unknownModelsUsed": ["acme/in-house-1"]
      }
      """;

  private StubLedger ledger;
  private MetricsClient client;

  @BeforeEach
  void startLedger() throws IOException {
    ledger = new StubLedger();
    client = new MetricsClient();
  }

  @AfterEach
  void stopLedger() {
    ledger.stop();
  }

  private CliOptions options(String... args) {
    String[] withBaseUrl = new String[args.length + 2];
    System.arraycopy(args, 0, withBaseUrl, 0, args.length);
    withBaseUrl[args.length] = "--base-url";
    withBaseUrl[args.length + 1] = ledger.baseUrl();
    return CliOptions.parse(withBaseUrl, CLOCK);
  }

  @Test
  void callsTheMetricsOperationWithTheClientHeaderAndMonth() {
    ledger.respondWith(200, SUMMARY_JSON);

    client.fetch(options("--client-id", "acme", "--month", "2026-10", "--project", "chatbot"));

    assertThat(ledger.lastPath()).isEqualTo(MetricsClient.PATH);
    assertThat(ledger.lastClientId()).isEqualTo("acme");
    assertThat(ledger.lastQuery())
        .contains("start=2026-10-01T00%3A00%3A00Z")
        .contains("end=2026-11-01T00%3A00%3A00Z")
        .contains("project=chatbot");
  }

  @Test
  void leavesOutTheProjectFilterWhenNotAskedFor() {
    ledger.respondWith(200, SUMMARY_JSON);

    client.fetch(options("--client-id", "acme"));

    assertThat(ledger.lastQuery()).doesNotContain("project=");
  }

  @Test
  void sendsTheInstanceFilterWhenAskedFor() {
    ledger.respondWith(200, SUMMARY_JSON);

    client.fetch(options("--client-id", "acme", "--instance", "laptop-7#3120"));

    assertThat(ledger.lastQuery()).contains("instance=laptop-7%233120");
  }

  @Test
  void leavesOutTheInstanceFilterWhenNotAskedFor() {
    ledger.respondWith(200, SUMMARY_JSON);

    client.fetch(options("--client-id", "acme"));

    assertThat(ledger.lastQuery()).doesNotContain("instance=");
  }

  @Test
  void parsesTheResponseAndIgnoresFieldsItDoesNotPrint() {
    ledger.respondWith(200, SUMMARY_JSON);

    UsageSummaryDto summary = client.fetch(options("--client-id", "acme"));

    assertThat(summary.totals().requestCount()).isEqualTo(3);
    assertThat(summary.totals().totalTokens()).isEqualTo(3600);
    assertThat(summary.totals().totalCost()).isEqualByComparingTo("0.045");
    assertThat(summary.totals().p95LatencyMs()).isEqualTo(1900L);
    assertThat(summary.costBreakdown()).hasSize(1);
    assertThat(summary.costBreakdown().get(0).modelId()).isEqualTo("gpt-4o");
  }

  @Test
  void treatsMissingBreakdownAsEmpty() {
    ledger.respondWith(200, "{}");

    assertThat(client.fetch(options("--client-id", "acme")).costBreakdown()).isEmpty();
  }

  @Test
  void surfacesTheServicesErrorMessage() {
    ledger.respondWith(400, "{\"error\":\"bad\",\"message\":\"end must be after start\"}");

    assertThatThrownBy(() -> client.fetch(options("--client-id", "acme")))
        .isInstanceOf(CliException.class)
        .hasMessageContaining("HTTP 400")
        .hasMessageContaining("end must be after start");
  }

  @Test
  void fallsBackToTheRawBodyWhenAnErrorIsNotJson() {
    ledger.respondWith(503, "upstream unavailable");

    assertThatThrownBy(() -> client.fetch(options("--client-id", "acme")))
        .isInstanceOf(CliException.class)
        .hasMessageContaining("HTTP 503")
        .hasMessageContaining("upstream unavailable");
  }

  @Test
  void reportsSuccessBodyItCannotRead() {
    ledger.respondWith(200, "this is not json");

    assertThatThrownBy(() -> client.fetch(options("--client-id", "acme")))
        .isInstanceOf(CliException.class)
        .hasMessageContaining("Could not read the response");
  }

  @Test
  void reportsServiceItCannotReach() throws IOException {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0)) {
      closedPort = socket.getLocalPort();
    }

    assertThatThrownBy(
            () ->
                client.fetch(
                    CliOptions.parse(
                        new String[] {
                          "--client-id", "acme", "--base-url", "http://127.0.0.1:" + closedPort
                        },
                        CLOCK)))
        .isInstanceOf(CliException.class)
        .hasMessageContaining("Could not reach the ledger service");
  }

  @Test
  void rejectsBaseUrlWithoutHost() {
    assertThatThrownBy(
            () ->
                client.fetch(
                    CliOptions.parse(
                        new String[] {"--client-id", "acme", "--base-url", "localhost:8080"},
                        CLOCK)))
        .isInstanceOf(CliException.class)
        .hasMessageContaining("--base-url must be an absolute http(s) URL");
  }

  @Test
  void fetchesBudgetsWithTheClientHeader() {
    ledger.respondWith(200, BUDGETS_JSON);

    List<BudgetDto> rules = client.fetchBudgets(options("--client-id", "acme"));

    assertThat(ledger.lastMethod()).isEqualTo("GET");
    assertThat(ledger.lastPath()).isEqualTo(MetricsClient.BUDGETS_PATH);
    assertThat(ledger.lastClientId()).isEqualTo("acme");
    assertThat(rules).hasSize(1);
    assertThat(rules.get(0).label()).isEqualTo("project:chatbot");
    assertThat(rules.get(0).currentSpend()).isEqualByComparingTo("42.10");
    assertThat(rules.get(0).crossedThresholds()).containsExactly(50, 80);
  }

  @Test
  void readsAnEmptyBudgetList() {
    ledger.respondWith(200, "[]");

    assertThat(client.fetchBudgets(options("--client-id", "acme"))).isEmpty();
  }

  @Test
  void postsTheMonthAndProjectToTheSavingsAnalysis() {
    ledger.respondWith(200, SAVINGS_JSON);

    SavingsDto analysis =
        client.fetchSavings(
            options("--client-id", "acme", "--month", "2026-10", "--project", "chatbot"));

    assertThat(ledger.lastMethod()).isEqualTo("POST");
    assertThat(ledger.lastPath()).isEqualTo(MetricsClient.SAVINGS_PATH);
    assertThat(ledger.lastClientId()).isEqualTo("acme");
    assertThat(ledger.lastBody())
        .contains("\"start\":\"2026-10-01T00:00:00Z\"")
        .contains("\"end\":\"2026-11-01T00:00:00Z\"")
        .contains("\"projectTag\":\"chatbot\"");
    assertThat(analysis.requestCount()).isEqualTo(3);
    assertThat(analysis.alternatives()).hasSize(1);
    assertThat(analysis.alternatives().get(0).savings()).isEqualByComparingTo("0.040");
    assertThat(analysis.unknownModelsUsed()).containsExactly("acme/in-house-1");
  }

  @Test
  void leavesOutTheProjectTagAndInstanceFromSavingsWhenNotApplicable() {
    ledger.respondWith(200, SAVINGS_JSON);

    client.fetchSavings(options("--client-id", "acme", "--instance", "laptop-7"));

    assertThat(ledger.lastBody()).doesNotContain("projectTag").doesNotContain("laptop-7");
  }

  @Test
  void surfacesBudgetAndSavingsErrorsLikeMetricsErrors() {
    ledger.respondWith(404, "{\"message\":\"No such endpoint\"}");

    assertThatThrownBy(() -> client.fetchBudgets(options("--client-id", "acme")))
        .isInstanceOf(CliException.class)
        .hasMessageContaining("HTTP 404")
        .hasMessageContaining("No such endpoint");
    assertThatThrownBy(() -> client.fetchSavings(options("--client-id", "acme")))
        .isInstanceOf(CliException.class)
        .hasMessageContaining("HTTP 404");
  }
}
