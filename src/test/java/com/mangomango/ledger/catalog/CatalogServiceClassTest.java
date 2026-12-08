// Generated using Claude Code.

package com.mangomango.ledger.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mangomango.ledger.common.ForbiddenException;
import com.mangomango.ledger.common.LedgerProperties;
import com.mangomango.ledger.common.NotFoundException;
import com.mangomango.ledger.common.ValidationException;
import com.mangomango.ledger.support.MutableClock;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Class test for {@link CatalogService}. Versions are written with {@code addVersion} and read
 * back with every lookup method while the clock moves, on one service whose repository is an
 * in-memory fake that answers queries the way the real queries do. The real queries are checked
 * against H2 and PostgreSQL in the repository integration tests.
 */
class CatalogServiceClassTest {

  private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");
  private static final Instant PAST = Instant.parse("2025-01-01T00:00:00Z");
  private static final Instant NEXT_MONTH = Instant.parse("2026-11-01T00:00:00Z");
  private static final Instant RETIRED = Instant.parse("2026-06-15T00:00:00Z");
  private static final ModelKey GPT = ModelKey.of("openai", "gpt-4o");

  private final List<ModelPrice> rows = new ArrayList<>();
  private final AtomicLong nextId = new AtomicLong(1);
  private MutableClock clock;
  private CatalogService service;

  @BeforeEach
  void setUp() {
    clock = new MutableClock(NOW);
    service = new CatalogService(fakeRepository(),
        new LedgerProperties(Set.of("admin"), false, 30), clock);
  }

  private ModelPriceRepository fakeRepository() {
    ModelPriceRepository repository = mock(ModelPriceRepository.class);
    when(repository.save(any(ModelPrice.class))).thenAnswer(inv -> {
      ModelPrice p = inv.getArgument(0);
      ReflectionTestUtils.setField(p, "id", nextId.getAndIncrement());
      rows.add(p);
      return p;
    });
    when(repository.findTopByProviderAndModelIdOrderByVersionDesc(any(), any())).thenAnswer(inv ->
        versions(inv.getArgument(0), inv.getArgument(1)).stream()
            .max(Comparator.comparingInt(ModelPrice::getVersion)));
    when(repository.findByProviderAndModelIdOrderByVersionAsc(any(), any())).thenAnswer(inv ->
        versions(inv.getArgument(0), inv.getArgument(1)));
    when(repository.existsByProviderAndModelId(any(), any())).thenAnswer(inv ->
        !versions(inv.getArgument(0), inv.getArgument(1)).isEmpty());
    when(repository.findInEffectAt(any(), any(), any())).thenAnswer(inv -> {
      Instant at = inv.getArgument(2);
      return versions(inv.getArgument(0), inv.getArgument(1)).stream()
          .filter(p -> !p.getEffectiveFrom().isAfter(at))
          .max(Comparator.comparing(ModelPrice::getEffectiveFrom)
              .thenComparingInt(ModelPrice::getVersion));
    });
    when(repository.findAllModelKeys()).thenAnswer(inv ->
        rows.stream().map(ModelPrice::key).distinct().toList());
    return repository;
  }

  private List<ModelPrice> versions(String provider, String modelId) {
    return rows.stream()
        .filter(p -> p.getProvider().equals(provider) && p.getModelId().equals(modelId))
        .sorted(Comparator.comparingInt(ModelPrice::getVersion))
        .toList();
  }

  private CatalogWriteResponse add(String clientId, String provider, String model, String input,
      Instant effective) {
    return service.addVersion(clientId, new CatalogEntryRequest(provider, model,
        new BigDecimal(input), BigDecimal.TEN, null, 128_000, 4, effective));
  }

  @Test
  void futureVersionIsStoredButBecomesActiveOnlyWhenItsDateArrives() {
    add("admin", "OpenAI", "GPT-4o", "2.50", PAST);
    CatalogWriteResponse future = add("admin", "openai", "gpt-4o", "2.00", NEXT_MONTH);

    assertThat(future.stored().version()).isEqualTo(2);
    assertThat(future.active().version()).isEqualTo(1);
    assertThat(service.activeModel(GPT).getVersion()).isEqualTo(1);
    assertThat(service.currentOrLatest(GPT)).get().extracting(ModelPrice::getVersion)
        .isEqualTo(1);
    assertThat(service.history(GPT)).extracting(ModelPrice::getVersion).containsExactly(1, 2);

    clock.set(NEXT_MONTH);

    assertThat(service.activeModel(GPT).getVersion()).isEqualTo(2);
    assertThat(service.requirePriceAt(GPT, NOW).getVersion()).isEqualTo(1);
    assertThat(service.requirePriceAt(GPT, NEXT_MONTH).getVersion()).isEqualTo(2);
  }

  @Test
  void versionWithoutAnEffectiveDateTakesEffectNow() {
    CatalogWriteResponse written = add("admin", "openai", "gpt-4o", "2.50", null);

    assertThat(written.stored().effectiveDate()).isEqualTo(NOW);
    assertThat(written.active().entryId()).isEqualTo(written.stored().entryId());
  }

  @Test
  void modelWithOnlyFuturePriceIsKnownButNotActive() {
    add("admin", "openai", "gpt-4o", "2.50", PAST);
    add("admin", "google", "gemini-next", "1.00", NEXT_MONTH);
    ModelKey gemini = ModelKey.of("google", "gemini-next");

    assertThat(service.activeModels()).extracting(ModelPrice::key).containsExactly(GPT);
    assertThatThrownBy(() -> service.activeModel(gemini)).isInstanceOf(NotFoundException.class);
    assertThat(service.currentOrLatest(gemini)).get().extracting(ModelPrice::getVersion)
        .isEqualTo(1);
    assertThatThrownBy(() -> service.requirePriceAt(gemini, NOW))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("No price for google/gemini-next is in effect");
  }

  @Test
  void unknownModelIsReportedDifferentlyFromOneWithoutPriceYet() {
    add("admin", "openai", "gpt-4o", "2.50", NEXT_MONTH);
    ModelKey unknown = ModelKey.of("openai", "gpt-9");

    assertThatThrownBy(() -> service.requirePriceAt(unknown, NOW))
        .hasMessageContaining("is not in the catalog");
    assertThatThrownBy(() -> service.requirePriceAt(GPT, NOW))
        .hasMessageContaining("is in effect at");
    assertThatThrownBy(() -> service.history(unknown)).isInstanceOf(NotFoundException.class);
    assertThat(service.priceAt(unknown, NOW)).isEmpty();
  }

  @Test
  void rejectedWritesStoreNothing() {
    assertThatThrownBy(() -> add("demo", "openai", "gpt-4o", "2.50", PAST))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> add("admin", "  ", "gpt-4o", "2.50", PAST))
        .isInstanceOf(ValidationException.class);

    assertThat(rows).isEmpty();
    assertThat(service.activeModels()).isEmpty();
  }

  @Test
  void retiredModelIsLeftOutOfActiveModelsButStillPricesUsage() {
    add("admin", "openai", "gpt-4o", "2.50", PAST);
    CatalogWriteResponse written = service.addVersion("admin", new CatalogEntryRequest(
        "anthropic", "claude-sonnet-4", new BigDecimal("3.00"), BigDecimal.TEN, null, 200_000, 4,
        PAST, RETIRED));

    assertThat(written.stored().retiredAt()).isEqualTo(RETIRED);
    assertThat(service.activeModels()).extracting(ModelPrice::key).containsExactly(GPT);
    ModelKey claude = ModelKey.of("anthropic", "claude-sonnet-4");
    assertThat(service.priceAt(claude, NOW)).get().extracting(ModelPrice::getVersion)
        .isEqualTo(1);
    assertThat(service.activeModel(claude).getRetiredAt()).isEqualTo(RETIRED);
  }

  @Test
  void modelRetiringLaterStaysActiveUntilItsRetirementDateArrives() {
    service.addVersion("admin", new CatalogEntryRequest("openai", "gpt-4o",
        new BigDecimal("2.50"), BigDecimal.TEN, null, 128_000, 4, PAST, NEXT_MONTH));

    assertThat(service.activeModels()).extracting(ModelPrice::key).containsExactly(GPT);

    // Retired from the retirement instant itself, not only after it.
    clock.set(NEXT_MONTH);

    assertThat(service.activeModels()).isEmpty();
    assertThat(service.isRetiredNow(service.activeModel(GPT))).isTrue();
  }

  @Test
  void activeModelsAreSortedByProviderThenModel() {
    add("admin", "openai", "gpt-4o-mini", "0.15", PAST);
    add("admin", "anthropic", "claude-sonnet-4", "3.00", PAST);
    add("admin", "openai", "gpt-4o", "2.50", PAST);

    assertThat(service.activeModels()).extracting(p -> p.key().toString())
        .containsExactly("anthropic/claude-sonnet-4", "openai/gpt-4o", "openai/gpt-4o-mini");
  }
}
