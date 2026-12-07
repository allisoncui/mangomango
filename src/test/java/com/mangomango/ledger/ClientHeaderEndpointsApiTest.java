// Generated using Claude Code.

package com.mangomango.ledger;

import static io.restassured.RestAssured.given;

import com.mangomango.ledger.budget.WebhookNotifier;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Checks that the metrics, recommendation, savings and catalog-write endpoints apply rule R0.1 to
 * {@code X-Client-Id} like the usage and budget endpoints: trimmed, not blank, at most 255
 * characters. Uses the same application context as {@link LedgerApiTest}.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "ledger.seed-catalog=false")
class ClientHeaderEndpointsApiTest {

  private static final String AT_LIMIT = "c".repeat(255);
  private static final String OVER_LIMIT = "c".repeat(256);

  private static final Map<String, Object> RECOMMENDATION =
      Map.of("estimatedPromptTokens", 3000, "taskComplexity", "MEDIUM");
  private static final String METRICS =
      "/api/v1/usage/metrics?start=2026-10-01T00:00:00Z&end=2026-11-01T00:00:00Z";
  private static final Map<String, Object> SAVINGS =
      Map.of("start", "2026-10-01T00:00:00Z", "end", "2026-11-01T00:00:00Z");

  @LocalServerPort private int port;

  @MockitoBean private WebhookNotifier webhookNotifier;

  @BeforeEach
  void setUp() {
    RestAssured.port = port;
  }

  private static RequestSpecification as(String clientId) {
    return given().header("X-Client-Id", clientId).contentType(ContentType.JSON);
  }

  private static Map<String, Object> catalogEntry() {
    return Map.of("provider", "openai", "modelId", "hdr-" + UUID.randomUUID(),
        "inputPricePerMillion", 1, "outputPricePerMillion", 1, "contextWindow", 10_000,
        "capabilityTier", 3, "effectiveDate", "2025-01-01T00:00:00Z");
  }

  @Test
  void metricsAcceptIdAtLimitAndRejectIdOverLimit() {
    as(AT_LIMIT).get(METRICS).then().statusCode(200);
    as(OVER_LIMIT).get(METRICS).then().statusCode(400);
  }

  @Test
  void recommendationsAcceptIdAtLimitAndRejectIdOverLimit() {
    as(AT_LIMIT).body(RECOMMENDATION).post("/api/v1/recommendations").then().statusCode(200);
    as(OVER_LIMIT).body(RECOMMENDATION).post("/api/v1/recommendations").then().statusCode(400);
  }

  @Test
  void savingsAcceptIdAtLimitAndRejectIdOverLimit() {
    as(AT_LIMIT).body(SAVINGS).post("/api/v1/savings/analysis").then().statusCode(200);
    as(OVER_LIMIT).body(SAVINGS).post("/api/v1/savings/analysis").then().statusCode(400);
  }

  @Test
  void catalogWriteRejectsIdOverLimitInsteadOfForbidding() {
    as(OVER_LIMIT).body(catalogEntry()).post("/api/v1/catalog").then().statusCode(400);
  }

  @Test
  void blankIdIsRejectedOnEveryEndpoint() {
    as("   ").get(METRICS).then().statusCode(400);
    as("   ").body(RECOMMENDATION).post("/api/v1/recommendations").then().statusCode(400);
    as("   ").body(SAVINGS).post("/api/v1/savings/analysis").then().statusCode(400);
    as("   ").body(catalogEntry()).post("/api/v1/catalog").then().statusCode(400);
  }
}
