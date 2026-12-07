// Generated using Claude Code.

package com.mangomango.ledger.integration.internal;

import com.mangomango.ledger.budget.BudgetAlertRepository;
import com.mangomango.ledger.budget.BudgetPeriod;
import com.mangomango.ledger.budget.BudgetRuleRepository;
import com.mangomango.ledger.budget.BudgetRuleRequest;
import com.mangomango.ledger.budget.BudgetRuleResponse;
import com.mangomango.ledger.budget.BudgetScope;
import com.mangomango.ledger.budget.BudgetService;
import com.mangomango.ledger.budget.WebhookNotifier;
import com.mangomango.ledger.catalog.CatalogEntryRequest;
import com.mangomango.ledger.catalog.CatalogService;
import com.mangomango.ledger.catalog.CatalogWriteResponse;
import com.mangomango.ledger.catalog.ModelPriceRepository;
import com.mangomango.ledger.support.MutableClock;
import com.mangomango.ledger.support.TestClockConfig;
import com.mangomango.ledger.usage.LogUsageRequest;
import com.mangomango.ledger.usage.LogUsageResponse;
import com.mangomango.ledger.usage.RequestStatus;
import com.mangomango.ledger.usage.UsageEventRepository;
import com.mangomango.ledger.usage.UsageService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Shared setup for internal integration tests: the real Spring context (services, repositories,
 * transactions, events) on its own in-memory H2 database, with no HTTP layer. Only two things are
 * replaced: the clock, so time can move, and the outgoing webhook sender, so no test touches the
 * network. BudgetAlertDispatchIntegrationTest checks calls to that sender;
 * WebhookDeliveryIntegrationTest uses the real one.
 *
 * <p>All subclasses share one cached context. Each test starts from an empty database and the
 * clock at {@link TestClockConfig#START}.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = {
      "ledger.seed-catalog=false",
      "spring.datasource.url=jdbc:h2:mem:internal-integration;DB_CLOSE_DELAY=-1"
    })
@Import(TestClockConfig.class)
abstract class InternalIntegrationTestBase {

  static final Instant NOW = TestClockConfig.START;
  static final Instant LONG_AGO = Instant.parse("2025-01-01T00:00:00Z");

  @Autowired MutableClock clock;
  @Autowired CatalogService catalogService;
  @Autowired UsageService usageService;
  @Autowired BudgetService budgetService;
  @Autowired UsageEventRepository usageRepository;
  @Autowired BudgetRuleRepository ruleRepository;
  @Autowired BudgetAlertRepository alertRepository;
  @Autowired ModelPriceRepository priceRepository;

  @MockitoBean WebhookNotifier webhookNotifier;

  @BeforeEach
  void startFromEmptyDatabaseAndFixedTime() {
    clock.set(NOW);
    alertRepository.deleteAll();
    ruleRepository.deleteAll();
    usageRepository.deleteAll();
    priceRepository.deleteAll();
  }

  /** Adds a pricing version through the catalog service, as an administrator would. */
  CatalogWriteResponse addPrice(String provider, String model, String inputPrice,
      String outputPrice, int contextWindow, int tier, Instant effective) {
    return catalogService.addVersion("admin", new CatalogEntryRequest(provider, model,
        new BigDecimal(inputPrice), new BigDecimal(outputPrice), null, contextWindow, tier,
        effective));
  }

  /** Reports one successful, untagged call with a fresh idempotency key. */
  LogUsageResponse log(String clientId, String provider, String model, long input, long output,
      Instant at) {
    return log(clientId, provider, model, input, output, at, 500, RequestStatus.SUCCESS, null);
  }

  /** Reports one call with a fresh idempotency key. */
  LogUsageResponse log(String clientId, String provider, String model, long input, long output,
      Instant at, long latencyMs, RequestStatus status, String project) {
    return usageService.log(clientId, null, new LogUsageRequest(provider, model, input, output,
        null, UUID.randomUUID().toString(), at, latencyMs, status, project));
  }

  /** Creates a monthly budget rule. */
  BudgetRuleResponse addBudget(String clientId, BudgetScope scope, String scopeValue,
      String limit, List<Integer> thresholds, String callbackUrl) {
    return budgetService.create(clientId, new BudgetRuleRequest(scope, scopeValue,
        BudgetPeriod.MONTHLY, new BigDecimal(limit), thresholds, callbackUrl));
  }
}
