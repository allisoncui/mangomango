// Generated using Claude Code.

package com.mangomango.ledger.integration.external;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mangomango.ledger.budget.BudgetAlertEvent;
import com.mangomango.ledger.budget.BudgetAlertRepository;
import com.mangomango.ledger.budget.BudgetPeriod;
import com.mangomango.ledger.budget.BudgetRuleRepository;
import com.mangomango.ledger.budget.BudgetRuleRequest;
import com.mangomango.ledger.budget.BudgetScope;
import com.mangomango.ledger.budget.BudgetService;
import com.mangomango.ledger.budget.WebhookNotifier;
import com.mangomango.ledger.catalog.CatalogEntryRequest;
import com.mangomango.ledger.catalog.CatalogService;
import com.mangomango.ledger.catalog.ModelPriceRepository;
import com.mangomango.ledger.support.MutableClock;
import com.mangomango.ledger.support.TestClockConfig;
import com.mangomango.ledger.usage.LogUsageRequest;
import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageEventRepository;
import com.mangomango.ledger.usage.UsageService;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * External integration with clients' webhook receivers: budget alerts sent over real HTTP to a
 * real server listening on a local port.
 *
 * <p>The whole chain is real: {@code UsageService} to {@code BudgetService} to
 * {@code BudgetAlertDispatcher} to {@code HttpWebhookNotifier}, using the {@code RestClient} that
 * {@code AppConfig} builds from Spring Boot's builder (and so the application's JSON settings and
 * 3-second timeouts). Checks what a receiver actually gets and how the service copes with
 * receivers that fail or hang. Reuses the scenario of BudgetAlertDispatchIntegrationTest with its
 * mocked notifier replaced by the real one, and extends {@code HttpWebhookNotifierTest}, which
 * builds the notifier outside Spring.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = {
      "ledger.seed-catalog=false",
      "spring.datasource.url=jdbc:h2:mem:webhook-integration;DB_CLOSE_DELAY=-1"
    })
@Import(TestClockConfig.class)
class WebhookDeliveryIntegrationTest {

  @Autowired MutableClock clock;
  @Autowired CatalogService catalogService;
  @Autowired BudgetService budgetService;
  @Autowired UsageService usageService;
  @Autowired WebhookNotifier notifier;
  @Autowired ObjectMapper objectMapper;
  @Autowired UsageEventRepository usageRepository;
  @Autowired BudgetAlertRepository alertRepository;
  @Autowired BudgetRuleRepository ruleRepository;
  @Autowired ModelPriceRepository priceRepository;

  private HttpServer server;
  private ExecutorService serverThreads;
  private final AtomicInteger responseStatus = new AtomicInteger(204);
  private final AtomicReference<Duration> responseDelay = new AtomicReference<>(Duration.ZERO);
  private final AtomicReference<ReceivedRequest> received = new AtomicReference<>();

  /** What the receiver saw. */
  private record ReceivedRequest(String method, String contentType, String contentLength,
      String body) {}

  @BeforeEach
  void startReceiverAndResetData() throws IOException {
    serverThreads = Executors.newCachedThreadPool();
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setExecutor(serverThreads);
    server.createContext("/hook", exchange -> {
      received.set(new ReceivedRequest(exchange.getRequestMethod(),
          exchange.getRequestHeaders().getFirst("Content-Type"),
          exchange.getRequestHeaders().getFirst("Content-Length"),
          new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
      try {
        Thread.sleep(responseDelay.get().toMillis());
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
      exchange.sendResponseHeaders(responseStatus.get(), -1);
      exchange.close();
    });
    server.start();

    clock.set(TestClockConfig.START);
    alertRepository.deleteAll();
    ruleRepository.deleteAll();
    usageRepository.deleteAll();
    priceRepository.deleteAll();
    catalogService.addVersion("admin", new CatalogEntryRequest("openai", "gpt-4o",
        new BigDecimal("2.50"), new BigDecimal("10.00"), null, 128_000, 4,
        Instant.parse("2025-01-01T00:00:00Z")));
  }

  @AfterEach
  void stopReceiver() throws InterruptedException {
    server.stop(0);
    serverThreads.shutdownNow();
    serverThreads.awaitTermination(5, TimeUnit.SECONDS);
  }

  private String hookUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
  }

  /** Creates a $0.50 budget alerting at 50% and logs a $0.45 call that crosses it. */
  private UUID crossThresholdWithCallback() {
    UUID rule = budgetService.create("acme", new BudgetRuleRequest(BudgetScope.CLIENT, null,
        BudgetPeriod.MONTHLY, new BigDecimal("0.50"), List.of(50), hookUrl())).ruleId();
    usageService.log("acme", null, new LogUsageRequest("openai", "gpt-4o", 100_000L, 20_000L, null,
        UUID.randomUUID().toString(), TestClockConfig.START, 500L, RequestStatus.SUCCESS, null));
    return rule;
  }

  @Test
  void receiverGetsJsonPostWithTheAlertAndIsoTimestamps() throws IOException {
    UUID rule = crossThresholdWithCallback();

    await().atMost(Duration.ofSeconds(10)).until(() -> received.get() != null);
    ReceivedRequest request = received.get();
    assertThat(request.method()).isEqualTo("POST");
    assertThat(request.contentType()).startsWith("application/json");
    assertThat(request.contentLength()).as("sent with a length, not chunked").isNotNull();
    JsonNode body = objectMapper.readTree(request.body());
    assertThat(body.get("clientId").asText()).isEqualTo("acme");
    assertThat(body.get("ruleId").asText()).isEqualTo(rule.toString());
    assertThat(body.get("thresholdPercent").asInt()).isEqualTo(50);
    assertThat(body.get("spent").decimalValue()).isEqualByComparingTo("0.45");
    assertThat(body.get("limit").decimalValue()).isEqualByComparingTo("0.50");
    assertThat(body.get("periodStart").isTextual())
        .as("application.yml turns off numeric timestamps").isTrue();
    assertThat(body.get("periodStart").asText()).isEqualTo("2026-10-01T00:00:00Z");
    assertThat(body.get("callbackUrl").asText()).isEqualTo(hookUrl());
  }

  @Test
  void failingReceiverNeitherBreaksTheReportNorUndoesWhatWasStored() {
    responseStatus.set(500);

    crossThresholdWithCallback();

    await().atMost(Duration.ofSeconds(10)).until(() -> received.get() != null);
    assertThat(usageRepository.count()).isEqualTo(1);
    assertThat(alertRepository.count()).isEqualTo(1);
  }

  @Test
  void hangingReceiverIsAbandonedAfterTheReadTimeout() {
    responseDelay.set(Duration.ofSeconds(8));
    BudgetAlertEvent alert = new BudgetAlertEvent("acme", UUID.randomUUID(), 50,
        new BigDecimal("90"), new BigDecimal("0.45"), new BigDecimal("0.50"),
        Instant.parse("2026-10-01T00:00:00Z"), hookUrl());

    long started = System.nanoTime();
    assertThatCode(() -> notifier.send(alert)).doesNotThrowAnyException();
    Duration took = Duration.ofNanos(System.nanoTime() - started);

    assertThat(received.get()).isNotNull();
    assertThat(took).isBetween(Duration.ofMillis(2_500), Duration.ofMillis(6_000));
  }
}
