<!-- Generated using Claude Code. -->
# Class and integration tests

This document lists the service's class tests and integration tests: what each one tests, what it
integrates with, and which earlier tests it reuses. Unit and API tests are described in the
[README](../README.md#testing).

Every test class listed here ends in `Test`, so Maven Surefire runs it in `mvn test` and
`mvn verify`, and CI runs it on every pull request and push to `main`
([`.github/workflows/ci.yml`](../.github/workflows/ci.yml)). No extra setup is needed: the
PostgreSQL tests start a real PostgreSQL server from binaries Maven downloads
(`io.zonky.test:embedded-postgres`), so they need no Docker locally or in CI.

```bash
mvn test -Dtest='*ClassTest'                                   # class tests
mvn test -Dtest='com.mangomango.ledger.integration.internal.*Test'  # internal integration
mvn test -Dtest='com.mangomango.ledger.integration.external.*Test,LedgerApiPostgresTest'  # external
```

All files below carry the `Generated using Claude Code.` header (see the README's AI usage section).

## Shared test support

[`src/test/java/com/mangomango/ledger/support/`](../src/test/java/com/mangomango/ledger/support)

| Class | Purpose |
|---|---|
| `MutableClock` | A UTC clock tests can set and move forward, for budget periods, future prices and the recommendation look-back window |
| `TestClockConfig` | Replaces the application's `Clock` bean with a `MutableClock` in Spring tests (`@Primary`) |
| `PostgresTestDatabase` | Starts one real PostgreSQL server per test run and hands each caller its own empty database |

## Class tests

A class test calls several methods of one class in sequence and checks the state each call leaves
for the next. The class's own unit test checks single calls. Tests live next to the class they
test, as `<Class>ClassTest`.

| Test | Class under test | What the sequence covers | Collaborators |
|---|---|---|---|
| [`BudgetServiceClassTest`](../src/test/java/com/mangomango/ledger/budget/BudgetServiceClassTest.java) | `BudgetService` | create, get, list, update, delete; thresholds firing once as spend rises; updates never firing; a new month resetting alerts; status queries not recording alerts; deletion clearing only that rule's alerts; client isolation | In-memory fake repositories (Mockito answers backed by maps) and a `MutableClock` |
| [`UsageServiceClassTest`](../src/test/java/com/mangomango/ledger/usage/UsageServiceClassTest.java) | `UsageService` | new report, replay, conflicting reuse, same key from another client; a rejected report leaving the key free; a future timestamp accepted once the clock catches up; budget results setting the response flags | In-memory fake repository; mocked `CatalogService` and `BudgetService` |
| [`CatalogServiceClassTest`](../src/test/java/com/mangomango/ledger/catalog/CatalogServiceClassTest.java) | `CatalogService` | writing versions and reading them with every lookup method while the clock passes a future version's date; unknown models vs models without a price yet; rejected writes storing nothing; sort order | In-memory fake repository that answers queries the way the real queries do |
| [`RecommendationServiceClassTest`](../src/test/java/com/mangomango/ledger/recommendation/RecommendationServiceClassTest.java) | `RecommendationService` | `weights`, `score` and `recommend` agreeing: weights sum to 1 and shift toward cost under budget pressure, scores are the weighted sum of their breakdown, ties go to the cheaper model, `recommend` returns exactly the scored ranking and picks the fallback from it | Mocked catalog, budget and usage |
| [`CatalogSeederClassTest`](../src/test/java/com/mangomango/ledger/catalog/CatalogSeederClassTest.java) | `CatalogSeeder` | seeding an empty catalog; leaving a non-empty one alone; doing nothing when disabled | Mocked repository |
| [`GlobalExceptionHandlerClassTest`](../src/test/java/com/mangomango/ledger/common/GlobalExceptionHandlerClassTest.java) | `GlobalExceptionHandler` | every handler against the shared error contract (status, code, message, non-null details) | None |
| [`BudgetRuleClassTest`](../src/test/java/com/mangomango/ledger/budget/BudgetRuleClassTest.java) | `BudgetRule` | constructor, repeated `update`, getters; identity and creation time never change; thresholds cannot be changed from outside | None |
| [`ModelPriceClassTest`](../src/test/java/com/mangomango/ledger/catalog/ModelPriceClassTest.java) | `ModelPrice` | constructor, getters, `key()`, cached-price fallback | None |
| [`ModelKeyClassTest`](../src/test/java/com/mangomango/ledger/catalog/ModelKeyClassTest.java) | `ModelKey` | `of`, `normalize`, `equals` and `toString` together, including under a Turkish default locale | None |
| [`UsageEventClassTest`](../src/test/java/com/mangomango/ledger/usage/UsageEventClassTest.java) | `UsageEvent` | constructor, getters, `totalTokens`, `isError` | None |
| [`UsageStatsClassTest`](../src/test/java/com/mangomango/ledger/metrics/UsageStatsClassTest.java) | `UsageStats` | `of` agreeing with `percentile` and with its own totals | None |
| [`MoneyClassTest`](../src/test/java/com/mangomango/ledger/common/MoneyClassTest.java) | `Money` | `tokenCost`, `round` and `percent` in the order pricing and budgets use them | None |
| [`GranularityClassTest`](../src/test/java/com/mangomango/ledger/metrics/GranularityClassTest.java) | `Granularity` | `bucketStart` and `next` agreeing, as the time-series loop requires | None |
| [`BudgetPeriodClassTest`](../src/test/java/com/mangomango/ledger/budget/BudgetPeriodClassTest.java) | `BudgetPeriod` | `start` and `end` agreeing: periods tile without gaps, including weeks across a year end and leap-year months | None |

**Not class-tested, and why:**
- `MetricsService` and `SavingsService` each have one public method; their private helpers only
  run through it. `MetricsServiceTest` and `SavingsServiceTest` test that method thoroughly, and the
  integration tests below cover it with real collaborators.
- `CostCalculator`, `ClientHeader`, `HttpWebhookNotifier`, `BudgetAlertDispatcher`, the
  controllers, and the request/response records have a single non-trivial method or none. They
  are covered by unit, API and integration tests.

## Internal integration tests

These tests run real classes of the service working together inside the real Spring context
(transactions, events, async execution), on an in-memory H2 database. They have no HTTP layer;
`LedgerApiTest` covers HTTP. Only the clock is replaced, plus the outgoing webhook sender where
noted.
[`src/test/java/com/mangomango/ledger/integration/internal/`](../src/test/java/com/mangomango/ledger/integration/internal)

| Test | Classes integrated | How they work together | Reuses |
|---|---|---|---|
| `UsagePricingIntegrationTest` | `UsageService`, `CatalogService`, `CostCalculator`, `ModelPriceRepository`, `UsageEventRepository` | Shared data: prices written through the catalog decide what the usage service stores, by request timestamp | `UsageServiceTest`, `UsageServiceClassTest`, with the mocked catalog and fake repository made real |
| `UsageBudgetIntegrationTest` | `UsageService`, `BudgetService`, `BudgetRuleRepository`, `BudgetAlertRepository`, `UsageEventRepository`, `ApplicationEventPublisher` | Calls and shared data: each report triggers budget evaluation, which sums the usage rows just stored and checks alert history | `BudgetServiceClassTest`, with the in-memory fakes replaced by the real repositories |
| `BudgetAlertDispatchIntegrationTest` | `UsageService`, `BudgetService`, `BudgetAlertDispatcher` (`@TransactionalEventListener`, `@Async`), the transaction manager and task executor | Events: an alert reaches the sender on another thread, only after commit, never after rollback | Webhook sender is a mock here; `WebhookDeliveryIntegrationTest` makes it real |
| `RecommendationIntegrationTest` | `RecommendationService`, `CatalogService`, `BudgetService`, `UsageEventRepository`, `LedgerProperties` | Shared data: history and budget state written through the usage and budget services drive exclusions, scores and budget pressure | `RecommendationServiceTest`, with mocks made real |
| `SavingsIntegrationTest` | `SavingsService`, `CatalogService`, `UsageEventRepository`, `CostCalculator` | Shared data: stored calls re-priced at each alternative's historical catalog version | `SavingsServiceTest`, with mocks made real |
| `MetricsIntegrationTest` | `MetricsService`, `UsageEventRepository`, `UsageStats`, `Granularity`, `GroupBy` | Shared data: the database's range query decides what is aggregated | `MetricsServiceTest`, with the mocked repository made real |
| `CatalogSeederIntegrationTest` | `CatalogSeeder`, `LedgerProperties`, `ModelPriceRepository`, `CatalogService`, `UsageService` | Startup: the seeder runs as the context starts, and the services can price usage from what it stored | `CatalogSeederClassTest`, with the mocked repository made real |

The web layer (controllers, `GlobalExceptionHandler`, bean validation, `ClientHeader`) is
integrated with the services by the API tests in `LedgerApiTest`, which run the whole application
over HTTP.

## External integration tests

These tests check how the service uses resources outside its own code: the database, HTTP
receivers of webhooks, and configuration files.

| Test | External resource | What it checks | Reuses |
|---|---|---|---|
| [`H2RepositoryIntegrationTest`](../src/test/java/com/mangomango/ledger/integration/external/H2RepositoryIntegrationTest.java) and [`PostgresRepositoryIntegrationTest`](../src/test/java/com/mangomango/ledger/integration/external/PostgresRepositoryIntegrationTest.java) | H2 and a real PostgreSQL server | Both run the same 15 cases from [`RepositoryContractTest`](../src/test/java/com/mangomango/ledger/integration/external/RepositoryContractTest.java): every custom query (`findInEffectAt` ordering and ties, half-open ranges, `coalesce` sums, distinct keys), every unique and not-null constraint and the exception type it raises, money scale (`numeric(19,6)`), timestamp precision, and the ordered threshold collection. Running both shows H2 behaves like production for everything the service relies on | One suite, two databases |
| [`LedgerApiPostgresTest`](../src/test/java/com/mangomango/ledger/LedgerApiPostgresTest.java) | Real PostgreSQL via the `postgres` profile | The **entire API test suite**, inherited from `LedgerApiTest`, over HTTP against PostgreSQL configured through `DB_URL`/`DB_USER`/`DB_PASSWORD` as in production | `LedgerApiTest`, all 15 tests, with H2 replaced by PostgreSQL |
| [`PostgresProfileIntegrationTest`](../src/test/java/com/mangomango/ledger/integration/external/PostgresProfileIntegrationTest.java) | Real PostgreSQL at startup | The `postgres` profile reaches the driver, Hibernate creates every table, the seeder fills the catalog, and a report makes the round trip through PostgreSQL | — |
| [`WebhookDeliveryIntegrationTest`](../src/test/java/com/mangomango/ledger/integration/external/WebhookDeliveryIntegrationTest.java) | A real HTTP server on a local port, standing in for a client's webhook receiver | What the receiver gets (POST, JSON, `Content-Length`, ISO-8601 timestamps from `application.yml`'s Jackson settings); a 500 response not undoing the stored report; a hanging receiver abandoned after the 3-second read timeout | `BudgetAlertDispatchIntegrationTest`, with the mocked sender made real; extends `HttpWebhookNotifierTest` |
| [`ConfigurationFileIntegrationTest`](../src/test/java/com/mangomango/ledger/integration/external/ConfigurationFileIntegrationTest.java) | `application.yml` and `docker-compose.yml` | `ledger.*` binds to `LedgerProperties`; the default profile's database and JSON settings; the `postgres` profile reading environment variables; its defaults matching the database `docker-compose.yml` starts | — |

The service calls no third-party APIs. Client programs call AI providers, and the ledger never
does, so its only outgoing network traffic is the webhook delivery tested above.

## Findings

- **Timestamp precision (open bug).** Both H2 and PostgreSQL store timestamps to the microsecond
  (`RepositoryContractTest.timestampsKeepMicrosecondsButDropNanoseconds`). `UsageService` compares
  a retried report's timestamp with the stored one exactly, so a client that sends nanoseconds
  (e.g. `2026-10-15T11:00:00.123456789Z`) and retries the identical report gets `409` instead of
  a replay. Fix: truncate `requestTimestamp` to microseconds before comparing and storing.
