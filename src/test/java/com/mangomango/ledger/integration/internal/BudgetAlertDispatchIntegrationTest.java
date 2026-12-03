// Generated using Claude Code.

package com.mangomango.ledger.integration.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.mangomango.ledger.budget.BudgetAlertEvent;
import com.mangomango.ledger.budget.BudgetScope;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Internal integration: getting a budget alert from the service that detects it to the webhook
 * sender.
 *
 * <p>Integrates {@code UsageService} and {@code BudgetService} (which publish a
 * {@code BudgetAlertEvent}) with {@code BudgetAlertDispatcher}, a
 * {@code @TransactionalEventListener} that runs {@code @Async} on Spring's task executor, and the
 * {@code WebhookNotifier} it calls. The dispatcher and the transaction and async infrastructure
 * are real; only the notifier is a mock, so this checks <em>when</em> and <em>whether</em> it is
 * called: on another thread, only after the usage record commits, never after a rollback.
 * WebhookDeliveryIntegrationTest replaces the mock with the real HTTP notifier.
 */
class BudgetAlertDispatchIntegrationTest extends InternalIntegrationTestBase {

  private static final String HOOK = "http://127.0.0.1:9/hook";

  @Autowired PlatformTransactionManager transactionManager;

  @BeforeEach
  void addModel() {
    addPrice("openai", "gpt-4o", "2.50", "10.00", 128_000, 4, LONG_AGO);
  }

  /** Logs a $0.45 call, which crosses 50% of a $0.50 budget. */
  private void crossFiftyPercent() {
    log("acme", "openai", "gpt-4o", 100_000, 20_000, NOW);
  }

  @Test
  void alertIsDeliveredOnAnotherThreadWithTheRuleAndSpendingFigures() {
    final UUID rule =
        addBudget("acme", BudgetScope.CLIENT, null, "0.50", List.of(50), HOOK).ruleId();
    AtomicReference<String> deliveryThread = new AtomicReference<>();
    doAnswer(inv -> {
      deliveryThread.set(Thread.currentThread().getName());
      return null;
    }).when(webhookNotifier).send(any());

    crossFiftyPercent();

    ArgumentCaptor<BudgetAlertEvent> sent = ArgumentCaptor.forClass(BudgetAlertEvent.class);
    verify(webhookNotifier, timeout(5_000)).send(sent.capture());
    BudgetAlertEvent alert = sent.getValue();
    assertThat(alert.clientId()).isEqualTo("acme");
    assertThat(alert.ruleId()).isEqualTo(rule);
    assertThat(alert.thresholdPercent()).isEqualTo(50);
    assertThat(alert.percentUsed()).isEqualByComparingTo("90");
    assertThat(alert.spent()).isEqualByComparingTo("0.45");
    assertThat(alert.limit()).isEqualByComparingTo("0.50");
    assertThat(alert.periodStart()).isEqualTo(Instant.parse("2026-10-01T00:00:00Z"));
    assertThat(alert.callbackUrl()).isEqualTo(HOOK);
    await().atMost(Duration.ofSeconds(5)).until(() -> deliveryThread.get() != null);
    assertThat(deliveryThread.get()).isNotEqualTo(Thread.currentThread().getName());
  }

  @Test
  void nothingIsSentWhileTheTransactionIsOpenOrAfterItRollsBack() {
    addBudget("acme", BudgetScope.CLIENT, null, "0.50", List.of(50), HOOK);

    new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
      crossFiftyPercent();
      verify(webhookNotifier, after(300).never()).send(any());
      status.setRollbackOnly();
    });

    verify(webhookNotifier, after(500).never()).send(any());
    assertThat(usageRepository.count()).isZero();
    assertThat(alertRepository.count()).as("the alert record rolled back too").isZero();
  }

  @Test
  void ruleWithoutCallbackUrlRecordsTheAlertButSendsNothing() {
    addBudget("acme", BudgetScope.CLIENT, null, "0.50", List.of(50), null);

    crossFiftyPercent();

    verify(webhookNotifier, after(500).never()).send(any());
    assertThat(alertRepository.count()).isEqualTo(1);
  }
}
