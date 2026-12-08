# mangomango
Advanced SWE Fall 2026

A provider-neutral ledger for AI model usage. Client programs report each AI call (provider, model,
token counts, latency, status); the service prices it with the catalog price in effect at the
request's timestamp, stores it, enforces budgets across providers, and serves metrics, model
recommendations and cost-savings analyses computed from its own stored data. It never calls AI
providers itself.

## Build, run and test

Requires Java 21 or newer (CI uses 21) and Maven. All build, run and test configuration is in the repository:
[`pom.xml`](pom.xml), [`src/main/resources/application.yml`](src/main/resources/application.yml),
[`docker-compose.yml`](docker-compose.yml) and [`.github/workflows/ci.yml`](.github/workflows/ci.yml).

```bash
mvn verify                      # Checkstyle, unit + API tests, JaCoCo report, PMD, SpotBugs
mvn test                        # unit + API tests only
mvn test -Dtest=UsageServiceTest   # one test class
mvn spring-boot:run             # starts on :8080 with in-memory H2 and a sample catalog
```

To use PostgreSQL instead of H2:

```bash
docker compose up -d
mvn spring-boot:run -Dspring-boot.run.profiles=postgres
```

For a private Cloud Run deployment backed by Cloud SQL, see the
[Cloud Run deployment guide](docs/cloud-run.md).

### Cloud deployment status

The service is deployed privately on **Google Cloud Run** backed by Cloud SQL for PostgreSQL:

- **Project ID:** `mangomango-516720`
- **Region:** `us-east1`
- **Service name:** `mangomango-ledger`
- **Service URL:** `https://mangomango-ledger-421064442050.us-east1.run.app` (regional alias `https://mangomango-ledger-4ragrkp4tq-ue.a.run.app`)
- **Access:** Private (`Require authentication` via Cloud Run IAM; `allUsers` and `allAuthenticatedUsers` are disabled). Both `roles/run.invoker` (to call the URL) and `roles/run.viewer` (so `gcloud run services proxy` can read `run.services.get`) are granted on the service to the team and mentor. No secrets or database credentials are stored in the repository.

To grant access to another Google account, a service administrator grants both `roles/run.invoker`
and `roles/run.viewer`:

```bash
gcloud run services add-iam-policy-binding mangomango-ledger \
  --project mangomango-516720 --region us-east1 \
  --member="user:GOOGLE_ACCOUNT_EMAIL" --role=roles/run.invoker
gcloud run services add-iam-policy-binding mangomango-ledger \
  --project mangomango-516720 --region us-east1 \
  --member="user:GOOGLE_ACCOUNT_EMAIL" --role=roles/run.viewer
```

#### Connect to the deployed service (macOS, Linux, or PowerShell)

In Terminal 1, sign in with an authorized Google account (`gcloud auth login`) and start the
authenticated local proxy:

```bash
gcloud run services proxy mangomango-ledger \
  --project mangomango-516720 --region us-east1 --port 8080
```

In Terminal 2, build and run the usage CLI against the local proxy (which attaches your Google ID
token automatically):

```bash
(cd clients/usage-cli && mvn -B verify)
java -jar clients/usage-cli/target/usage-cli.jar \
  --client-id demo --base-url http://localhost:8080
```

Or call the HTTPS URL directly with a bearer identity token:

```bash
TOKEN=$(gcloud auth print-identity-token)
curl -H "Authorization: Bearer $TOKEN" \
  https://mangomango-ledger-421064442050.us-east1.run.app/api/v1/catalog
```

Because Cloud Run scales to zero (`min=0`, `max=1`), the first request after idle can take ~12
seconds while Spring Boot and Cloud SQL initialize; send one warm-up request before running
`usage-cli` (which has a 20-second timeout). Cloud Run IAM controls who can invoke the service;
`X-Client-Id` labels usage and is not authentication.

#### Quick start for the mentor

Prerequisites: the [Google Cloud CLI](https://cloud.google.com/sdk/docs/install), Java 21 and
Maven. Your Google account already has access.

1. Sign in, then start the proxy and leave it running (Terminal 1). The first run asks to install
   the `cloud-run-proxy` component; if it then reports `cloud-run-proxy binary not installed`, run
   the same command again.

   ```bash
   gcloud auth login
   gcloud run services proxy mangomango-ledger --project mangomango-516720 --region us-east1 --port 8080
   ```

2. In Terminal 2, warm up the service (the first request can take ~12 seconds) and log one call:

   ```bash
   curl -s http://localhost:8080/api/v1/catalog | head -c 200
   curl -s -X POST http://localhost:8080/api/v1/usage -H "Content-Type: application/json" \
     -H "X-Client-Id: mentor-demo" \
     -d '{"provider":"openai","modelId":"gpt-4o","inputTokens":1000,"outputTokens":200,"requestTimestamp":"2026-12-07T15:00:00Z","latencyMs":850,"status":"SUCCESS","idempotencyKey":"mentor-demo-1"}'
   ```

3. Build and run the client; the report shows totals, cost by model, budgets and savings:

   ```bash
   (cd clients/usage-cli && mvn -q clean package -DskipTests)
   java -jar clients/usage-cli/target/usage-cli.jar --client-id mentor-demo --base-url http://localhost:8080
   ```

For a fuller walkthrough of every operation, follow [`docs/e2e-checklist.md`](docs/e2e-checklist.md).

### Testing

The whole suite runs push-button through **Maven Surefire** (3.5.4, inherited from the
`spring-boot-starter-parent` in [`pom.xml`](pom.xml)): `mvn test` runs all 445 unit, API, class and
integration tests in one command, and `mvn test -Dtest=<ClassName>` runs a single class.

| What | Tool | Where |
|---|---|---|
| Test runner | Maven Surefire, via `mvn test` | Configured by the Spring Boot parent in [`pom.xml`](pom.xml); results in `target/surefire-reports/` |
| Unit tests | JUnit 5 (5.12.2), AssertJ | `src/test/java/com/mangomango/ledger/<package>/*Test.java`; related cases are grouped into `@Nested` classes (e.g. `UsageServiceTest.Validation`, `.NewReport`, `.Replay`, `.BudgetFlags`) that share `@BeforeEach` setup |
| Mocking | Mockito (`@Mock`, Spring `@MockitoBean`) | Repositories, `CatalogService`, `BudgetService` and the webhook sender are mocked; clocks are fixed with `Clock.fixed` |
| API tests | REST Assured against the running app on a random port with H2 | [`LedgerApiTest.java`](src/test/java/com/mangomango/ledger/LedgerApiTest.java) |
| Class tests | JUnit 5, in-memory fake repositories, a settable test clock | `src/test/java/com/mangomango/ledger/<package>/*ClassTest.java`; one per class with several non-trivial methods. See [`docs/TESTING.md`](docs/TESTING.md) |
| Internal integration tests | `@SpringBootTest` with real services, repositories, transactions and events on H2 | [`integration/internal/`](src/test/java/com/mangomango/ledger/integration/internal); each class documents what it integrates. See [`docs/TESTING.md`](docs/TESTING.md) |
| External integration tests | Real PostgreSQL (`io.zonky.test:embedded-postgres`, no Docker), a real local HTTP server, the real config files | [`integration/external/`](src/test/java/com/mangomango/ledger/integration/external) and [`LedgerApiPostgresTest`](src/test/java/com/mangomango/ledger/LedgerApiPostgresTest.java), which reruns the whole API suite on PostgreSQL. See [`docs/TESTING.md`](docs/TESTING.md) |
| Coverage | JaCoCo | Report at `target/site/jacoco/index.html` after `mvn verify`; committed copy in [`reports/jacoco/`](reports/jacoco/index.html) |

All test dependencies and plugins are configured in [`pom.xml`](pom.xml). The CLI client has its
own tests; see [`clients/usage-cli`](clients/usage-cli).

The valid and invalid equivalence partitions and boundaries for every unit and endpoint, and the
tests that target each one, are listed in [`docs/PARTITIONS.md`](docs/PARTITIONS.md).

For a manual end-to-end check of the HTTP service and usage CLI together, see the
[service/client E2E checklist](docs/e2e-checklist.md).

### Style checking and static analysis

- **Checkstyle** with the **Google Java Style** ruleset (`google_checks.xml`, bundled with
  Checkstyle), configured in [`pom.xml`](pom.xml). It checks main and test code, and any warning
  fails the build.
- **PMD** 7.30.0 with its default Maven ruleset, run during `mvn verify`.
- **SpotBugs** 4.10.5 bug finder with the **FindSecBugs** 1.14.0 security plugin, all default
  detectors at the strictest settings (`effort=Max`, `threshold=Low`), run on the service during
  `mvn verify`; any finding fails the build. Disabled checks and their reasons are in
  [`spotbugs-exclude.xml`](spotbugs-exclude.xml). Before/after reports (59 bugs found, 0 after
  fixes) and what was fixed: [`reports/static-analysis/`](reports/static-analysis/README.md).
- All three run in CI on every pull request.

### Reports

Generated from the second-iteration code with `mvn clean verify checkstyle:checkstyle`
(445 tests, 0 failures, 0 skipped):

- **Checkstyle** (Google Java Style, main + test code): **0 violations**.
  Report: [`reports/checkstyle-result.xml`](reports/checkstyle-result.xml).
- **PMD** (default Maven ruleset): **0 violations**. Report: [`reports/pmd-result.xml`](reports/pmd-result.xml).
- **SpotBugs + FindSecBugs**: **0 bugs**. Report: [`reports/spotbugs-result.xml`](reports/spotbugs-result.xml);
  before/after reports in [`reports/static-analysis/`](reports/static-analysis/README.md).
- **Branch coverage (JaCoCo): 95.2%** (277 of 291 branches); 961 of 964 lines (99.7%).
  Report: [`reports/jacoco/index.html`](reports/jacoco/index.html) (also `jacoco.csv` / `jacoco.xml`).
  The first iteration's release (`t2-iteration-1`) had 86.1% (217 of 252).

#### CI reports

Each saved run in [`reports/ci/`](reports/ci) has the run summary (`summary.txt`, `run.json`),
the full job log (`log.txt`) and the artifacts CI uploaded (JaCoCo for the service and the CLI,
SpotBugs):

- [`reports/ci/t2-iteration-1/`](reports/ci/t2-iteration-1): the run for the first iteration's tagged release.
- [`reports/ci/main-c7fb92b/`](reports/ci/main-c7fb92b): the run on `main` after PR #22.
- [`reports/ci/t4-iteration-2/`](reports/ci/t4-iteration-2): the run for the second iteration's
  tagged release (commit `1c06757`; the tag adds only this report).

To save the run for a tagged release, after CI finishes on the tagged commit:

```bash
scripts/save-ci-report.sh --tag <tag>
```

## API

The full specification (field types and ranges, every status code, side effects, call order and
test cases) is in [`SPEC.md`](SPEC.md). This section is a quick reference.

Every request identifies the calling program with an `X-Client-Id` header. Client IDs listed in
`ledger.admin-clients` (default: `admin`) may write to the catalog. Timestamps are ISO-8601 UTC;
money is US dollars.

| # | Operation | Endpoint |
|---|-----------|----------|
| 1 | Log Token Usage | `POST /api/v1/usage` |
| 2 | Usage Metrics & Aggregations | `GET /api/v1/usage/metrics` |
| 3 | Routing Recommendation | `POST /api/v1/recommendations` |
| 4 | Budget & Alert Rules | `POST/GET /api/v1/budgets`, `GET/PUT/DELETE /api/v1/budgets/{ruleId}` |
| 5 | Model Catalog & Pricing | `POST/GET /api/v1/catalog`, `GET /api/v1/catalog/{provider}/{model}[/history]` |
| 6 | Cost Savings Analysis | `POST /api/v1/savings/analysis` |

### 1. Log Token Usage

```bash
curl -X POST localhost:8080/api/v1/usage -H 'X-Client-Id: demo' -H 'Content-Type: application/json' -d '{
  "provider": "openai", "modelId": "gpt-4o",
  "inputTokens": 10000, "outputTokens": 2000, "cachedInputTokens": 4000,
  "idempotencyKey": "req-1", "requestTimestamp": "2026-10-15T12:00:00Z",
  "latencyMs": 850, "status": "SUCCESS", "projectTag": "support-bot"}'
```

`inputTokens` includes `cachedInputTokens`. Returns `201` with `recordId`, `cost`,
`pricingVersion`, the status of every applicable budget (`remaining`, `percentUsed`,
`crossedThresholds`, `newlyCrossedThresholds`), `budgetThresholdBreached` and `alertTriggered`.
Re-sending the same `idempotencyKey` for the same call returns `200` with the original record and
`replayed: true`; reusing it for a different call (different model, token counts or timestamp)
returns `409`. Keys are scoped per client. An unknown model, invalid payload, blank `X-Client-Id`,
`cachedInputTokens` greater than `inputTokens`, or a timestamp more than 5 minutes in the future
returns `400`.

An optional `X-Client-Instance` header (at most 100 characters) names which running copy of the
client sent the report, so several instances of one client can be told apart — see
[Multiple client instances](#multiple-client-instances). A longer value returns `400`.

### 2. Usage Metrics

```
GET /api/v1/usage/metrics?start=2026-10-01T00:00:00Z&end=2026-11-01T00:00:00Z
    &granularity=DAILY&groupBy=MODEL&provider=openai&project=support-bot&instance=laptop-7%233120
```

`granularity`: `HOURLY` | `DAILY` (default) | `MONTHLY`. `groupBy`: `PROVIDER` | `MODEL` |
`PROJECT` | `INSTANCE`. Optional filters: `provider`, `model`, `project`, `instance` — a blank
value means "no filter" rather than "match blank". Returns totals, cost per provider/model, a time
series (empty buckets included), and per-group request count, error rate, average and p95 latency.
Grouping by `INSTANCE` reports calls with no instance under the key `(no instance)`.

### 3. Routing Recommendation

```json
{ "estimatedPromptTokens": 3000, "expectedOutputTokens": 500, "minContextWindow": 32000,
  "taskComplexity": "MEDIUM", "maxLatencyMs": 2000, "optimizeFor": "LOWEST_COST" }
```

Models are filtered by context window (at least prompt + output tokens), capability tier
(`taskComplexity` LOW/MEDIUM/HIGH maps to tier 1/3/4, or pass `minCapabilityTier`) and the
client's recorded average latency over the last 30 days. Survivors are scored on cost, latency,
capability and reliability (1 − error rate). Models with no recorded history get a neutral
0.5 for latency and reliability. When any of the client's budgets is past an alert threshold,
cost weight increases. Returns the recommended model, a fallback from a different provider, the
weights, every option's score breakdown, and excluded models with reasons.

### 4. Budget Rules

```json
{ "scope": "PROJECT", "scopeValue": "support-bot", "period": "MONTHLY",
  "limitAmount": 50.00, "thresholds": [50, 80, 100], "callbackUrl": "https://example.com/hook" }
```

`scope`: `CLIENT` (no `scopeValue`) | `PROJECT` | `PROVIDER`. `period`: `DAILY` | `WEEKLY` |
`MONTHLY` (UTC calendar periods). Responses include `currentSpend`, `percentConsumed` and
`crossedThresholds`. When a logged call crosses a threshold for the first time in a period, the
service POSTs a JSON alert to `callbackUrl` after the record is committed.

### 5. Model Catalog

```json
{ "provider": "openai", "modelId": "gpt-4o", "inputPricePerMillion": 2.50,
  "outputPricePerMillion": 10.00, "cachedInputPricePerMillion": 1.25,
  "contextWindow": 128000, "capabilityTier": 4, "effectiveDate": "2026-11-01T00:00:00Z" }
```

Each write adds a new version and never overwrites earlier prices. Admin clients only (`403`
otherwise); any client can read. The seeded sample catalog uses illustrative prices.

To retire a model, add a version with an optional `retiredAt` time. From then on the model is left
out of `GET /api/v1/catalog`, recommendations and savings analyses, but it stays in the catalog:
`GET /api/v1/catalog/{provider}/{modelId}` and its history still return it, and usage reported
against it is still priced. A retired model named explicitly in a savings request is listed in
`excluded` with reason `retired`. The seed marks the sample models their providers have already
retired (`claude-sonnet-4`, `claude-haiku-3.5`, `gemini-2.0-flash`) this way, and also seeds their
current replacements `claude-sonnet-4-6` and `claude-haiku-4-5`.

### 6. Cost Savings

```json
{ "start": "2026-10-01T00:00:00Z", "end": "2026-11-01T00:00:00Z", "projectTag": "support-bot",
  "alternatives": [ { "provider": "google", "modelId": "gemini-2.5-pro" } ] }
```

Omit `alternatives` to compare every catalog model. Re-prices the recorded token volumes under
each alternative using the price in effect at each call's timestamp. Excludes alternatives whose
context window is below the largest recorded call or whose tier is below the highest tier used.
Returns actual cost, projected cost, savings ($ and %), recorded average latency, and exclusions.
Calls on models missing from the catalog are left out of the analysis and listed in
`unknownModelsUsed`.

### Status codes

| Code | Meaning |
|---|---|
| `200` | Success (reads, updates, idempotent replay) |
| `201` | Created (new usage record, budget rule or catalog version) |
| `204` | Budget rule deleted |
| `400` | `validation_error` (invalid field or business rule) or `malformed_request` (bad JSON, missing header or parameter, wrong type) |
| `403` | Non-admin client writing to the catalog |
| `404` | Model or budget rule not found for this client |
| `409` | Idempotency key reused for a different call, or concurrent duplicate reports |

Errors return `{"error": ..., "message": ..., "details": [...]}`. Per-endpoint codes are in
[`SPEC.md`](SPEC.md) section 5.

### Call order

1. A model must be in the catalog, with a price in effect at the call's timestamp, before usage for
   it can be logged.
2. Usage must be logged before metrics, savings or recommendation history reflect it.
3. A budget rule must exist before a usage report can trigger its alert. Alerts are evaluated only
   when usage is logged, not when a rule is created or updated.
4. Changing a catalog price never re-prices calls already logged.

## Usage scenarios

Start the service with `mvn spring-boot:run` (sample catalog loaded), then:

```bash
NOW=$(date -u +%Y-%m-%dT%H:%M:%SZ)
MONTH=$(date -u +%Y-%m-01T00:00:00Z)
END=$(date -u -v+1d +%Y-%m-%dT00:00:00Z)   # Linux: date -u -d tomorrow +%Y-%m-%dT00:00:00Z
api() { curl -s -H 'X-Client-Id: demo' -H 'Content-Type: application/json' "$@"; }
```

### Scenario 1: track spending against a budget

1. Create a $1 monthly budget with alerts at 50%, 80% and 100%:
   ```bash
   api -X POST localhost:8080/api/v1/budgets \
     -d '{"scope":"CLIENT","period":"MONTHLY","limitAmount":1.00,"thresholds":[50,80,100]}'
   ```
   `201`, `currentSpend: 0`.
2. Report a call (100k input and 20k output tokens on gpt-4o):
   ```bash
   api -X POST localhost:8080/api/v1/usage -d '{"provider":"openai","modelId":"gpt-4o",
     "inputTokens":100000,"outputTokens":20000,"idempotencyKey":"req-1",
     "requestTimestamp":"'$NOW'","latencyMs":850,"status":"SUCCESS","projectTag":"bot"}'
   ```
   `201`, `cost: 0.45`, budget at 45%, `alertTriggered: false`.
3. Report a second call with `"idempotencyKey":"req-2"` and the same body: `201`, budget at 90%,
   `newlyCrossedThresholds: [50, 80]`, `alertTriggered: true`.
4. Check the month's spending:
   ```bash
   api "localhost:8080/api/v1/usage/metrics?start=$MONTH&end=$END&groupBy=MODEL"
   ```
   `requestCount: 2`, `totalCost: 0.90`.

### Scenario 2: choose a cheaper model

1. Ask for the cheapest model for a medium-complexity task:
   ```bash
   api -X POST localhost:8080/api/v1/recommendations \
     -d '{"estimatedPromptTokens":3000,"taskComplexity":"MEDIUM","optimizeFor":"LOWEST_COST"}'
   ```
   Returns the recommended model, a fallback from another provider, and the tier-2 models excluded
   with reasons. After Scenario 1 the budget is past 50%, so `budgetPressure` is `true`.
2. See what this month's usage would have cost on other models:
   ```bash
   api -X POST localhost:8080/api/v1/savings/analysis -d '{"start":"'$MONTH'","end":"'$END'"}'
   ```

### Scenario 3: update a price (admin)

1. Add a new gpt-4o price effective now:
   ```bash
   curl -s -X POST localhost:8080/api/v1/catalog -H 'X-Client-Id: admin' -H 'Content-Type: application/json' \
     -d '{"provider":"openai","modelId":"gpt-4o","inputPricePerMillion":2.00,"outputPricePerMillion":8.00,
          "contextWindow":128000,"capabilityTier":4}'
   ```
   `201` with `stored.version: 2`.
2. `GET /api/v1/catalog/openai/gpt-4o/history` lists versions 1 and 2. Calls logged earlier keep
   their original cost; new calls are priced at version 2.

## Bad usage examples

Each of these is rejected or behaves differently than a careless client might expect.

| Attempt | Result | Why |
|---|---|---|
| Log usage for `"modelId":"gpt-5"` (not in the catalog) | `400` "not in the catalog" | Every call must be priced from the catalog; add the model first (call order 1). |
| Re-send `req-1` with different `inputTokens` | `409` | Silently replaying the original would drop the new call from the ledger. |
| Report a call with `requestTimestamp` an hour from now | `400` | Timestamps more than 5 minutes ahead are treated as client clock errors. |
| Report `cachedInputTokens: 500` with `inputTokens: 100` | `400` | Cached tokens are a part of input tokens and cannot exceed them. |
| Send `X-Client-Id: "  "`, or omit the header | `400` | Usage must belong to an identifiable client. |
| `POST /api/v1/catalog` as client `demo` | `403` | Only clients in `ledger.admin-clients` can change prices. |
| Create a `CLIENT` budget with `"scopeValue":"bot"`, or a `PROJECT` budget without one | `400` | `scopeValue` must be absent for client-wide rules and present for project and provider rules. |
| Create a budget with `"callbackUrl":"ftp://example.com"` | `400` | Webhooks are sent only to absolute `http(s)` URLs. |
| `GET /api/v1/budgets/{ruleId}` with another client's ID | `404` | Rules are private to the client that created them. |
| Metrics with `start` after `end` | `400` | The range would be empty. |
| Metrics with `end=$NOW` right after logging a call at `$NOW` | `200`, call missing | `end` is exclusive (`start <= t < end`); query up to a later time. |

## Client applications

Separate programs that use the service over HTTP. Each is built on its own.

| Client | Directory | What it does |
|---|---|---|
| Usage reporter (CLI) | [`clients/usage-cli`](clients/usage-cli) | Read-only. Prints a month of recorded tokens, cost and cost per model (operation 2), the client's budget rules and spending (operation 4), and cheaper models for the same calls (operation 6). |
| Cost-controlled agent | *omitted (see below)* | Calls operation 3 before each LLM call and operation 1 after, and downgrades or falls back when a budget is breached. |

```bash
cd clients/usage-cli && mvn verify
java -jar target/usage-cli.jar --client-id acme --month 2026-10 --project chatbot
```

### Scope notes vs. T1 proposal

- **Single standalone client (`usage-cli`) instead of a live-LLM agent (`T1` Part 3):** All six proposed service operations (`T1` Part 2) are implemented, and [`clients/usage-cli`](clients/usage-cli) was expanded to consume three of them (`GET /api/v1/usage/metrics`, `GET /api/v1/budgets`, and `POST /api/v1/savings/analysis`) over HTTP with zero service coupling. We intentionally omitted the second customer-support chatbot client so the repository's demo client remains deterministic and runnable without external LLM provider API keys or paid provider billing credentials, matching the ledger's own design of never calling AI providers. The service endpoints an agent would drive—Operation 3 recommendations with budget-pressure weighting, Operation 1 usage logging with threshold-breach flags, and Operation 4 budget alerts—are implemented and verified in the service API and integration test suites.
- **Automated REST Assured + E2E checklist instead of Postman (`T1` Part 4):** Rather than maintaining a separate static Postman export, network API verification runs automatically in CI via [`LedgerApiTest`](src/test/java/com/mangomango/ledger/LedgerApiTest.java) and [`LedgerApiPostgresTest`](src/test/java/com/mangomango/ledger/LedgerApiPostgresTest.java), paired with the repeatable HTTP/CLI smoke script in [`docs/e2e-checklist.md`](docs/e2e-checklist.md).

### Multiple client instances

The service is a stateless HTTP API over a shared database, so any number of client instances on
any number of machines can call it at the same time; nothing in it assumes one caller, one machine
or one process. Two headers tell callers apart, and they answer different questions:

| Header | Required | Identifies | Scopes data? |
|---|---|---|---|
| `X-Client-Id` | yes | **Which client program** the usage belongs to | Yes — every read, budget and idempotency key is scoped to it |
| `X-Client-Instance` | no | **Which running copy** of that program sent this request | No — attribution only |

So three teammates running the usage CLI on three laptops under `--client-id acme` all read one
client's ledger, which is the point: it is one account. When they instead *report* usage, each
instance sets `X-Client-Instance` to a value that is stable for its process — hostname plus PID,
say, or a UUID kept in a dotfile — and the service stores it on every record it creates. That makes
per-instance questions answerable after the fact:

```bash
# Everything the client recorded, from every instance
GET /api/v1/usage/metrics?start=...&end=...

# Only what one instance reported
GET /api/v1/usage/metrics?start=...&end=...&instance=laptop-7%233120

# One row per instance, with unattributed calls under "(no instance)"
GET /api/v1/usage/metrics?start=...&end=...&groupBy=INSTANCE
```

The usage CLI exposes this as `--instance <name>`. It is a *filter*, not an identity: omitting it
reports every instance of the client, which is the useful default for a reporting tool.

Three consequences worth being explicit about, because they are deliberate:

- **Idempotency is per client, not per instance.** `(clientId, idempotencyKey)` stays unique, so if
  two instances re-send the same key for the same call, the second gets the replay rather than
  creating a duplicate — and the record keeps the instance that reported it first. Instances must
  therefore generate keys that do not collide by accident (a UUID per call is enough); a key
  deliberately derived from the call's contents is also safe, since an identical call is exactly
  what a replay should return.
- **Budgets are per client, not per instance.** Several instances of one client draw down that
  client's shared limit, which is what a team-wide spending cap should do. An instance that needs
  its own cap should report under its own `clientId`, or use a `PROJECT`-scoped rule.
- **The header is optional and unauthenticated.** An instance that sends nothing is recorded with a
  null instance and still works. As with `X-Client-Id`, the value is trusted rather than verified,
  so instance attribution is a reporting aid and not a security boundary — any caller can claim any
  instance name. [`SPEC.md`](SPEC.md) §7 records that decision and why authentication is out of
  scope.

## Project layout

```
src/main/java/com/mangomango/ledger/
  catalog/         Op 5 + CostCalculator (shared pricing model)
  usage/           Op 1
  metrics/         Op 2 + UsageStats (shared aggregation, p95)
  recommendation/  Op 3
  budget/          Op 4 + threshold alerts and webhooks
  savings/         Op 6
  common/          config, errors, client header
clients/usage-cli/ terminal usage reporter (its own Maven project)
docs/              Cloud Run guide, E2E checklist, test docs, equivalence partitions
reports/           Checkstyle, PMD, SpotBugs, JaCoCo and saved CI reports
scripts/           save-ci-report.sh (saves a CI run into reports/ci/)
```

## Third-party code

This repository contains no third-party source code; all code was written for this project.
External libraries (e.g. Spring Boot, JUnit) are fetched by Maven at build time from the
dependencies declared in `pom.xml` and `clients/usage-cli/pom.xml`.

## Project management

Tasks and who completed them are tracked on our Trello board:
[mangomango](https://trello.com/invite/b/6adf900fd5c26d6acf0f3a22/ATTIe58929af2d5cdc0ac71d65c4c829023aA05699F5/mangomango),
with columns Backlog, In Progress, In Review and Done. Each card is assigned to its owner and links
to the pull request that completed it. Our mentor and instructor have been invited to the board.

## AI usage

Claude Code, GitHub Copilot and Gemini (Antigravity) assisted with code generation, troubleshooting,
Cloud Run/Cloud SQL deployment operations and documentation.

### How AI-generated code is marked

All 129 Java, XML, YAML and shell files — main code, test code and build
configuration alike — carry a `Generated using Claude Code.` header comment at the top of the file:

- `//` on line 1 of all 122 Java sources and tests;
- `#` on line 1 of the three YAML files (`application.yml`, `docker-compose.yml`,
  `.github/workflows/ci.yml`);
- `<!-- -->` on line 2 of `pom.xml`, `clients/usage-cli/pom.xml` and `spotbugs-exclude.xml`,
  directly below the XML declaration, which must come first;
- `#` on line 2 of [`scripts/save-ci-report.sh`](scripts/save-ci-report.sh), below the shebang.

The one unmarked configuration file is `.gitignore`: six lines of standard Java/IDE ignore
patterns.

The Markdown documentation (this README, [`SPEC.md`](SPEC.md) and
[`clients/usage-cli/README.md`](clients/usage-cli/README.md)) was also drafted with AI help, as the
prompts table below records, but carries no inline header. The contents of [`reports/`](reports) are
Checkstyle, JaCoCo and SpotBugs tool output rather than written code, except
[`reports/static-analysis/README.md`](reports/static-analysis/README.md), which was drafted with AI
help and carries the header comment.

GitHub Copilot co-authored the nanosecond-timestamp fix (#14), the E2E checklist (#15), the
iteration 1 reports and the Cloud Run setup (#18, #20); those commits carry a Copilot
`Co-authored-by` trailer. New files from that work (`Dockerfile`, `.dockerignore`,
[`docs/cloud-run.md`](docs/cloud-run.md)) carry a `Generated using GitHub Copilot.` header comment.

### Token usage

On average across the 2 iterations, each person used approximately 76.9 million tokens with Claude Code (Claude Opus 5.5),
including 73.4 million cached input tokens and 397,923 output tokens, with an estimated total of
384 million tokens across the five-person team.

Copilot does not report token usage per user, and Gemini (Antigravity) browser/Cloud Shell session token usage was not exported, so no token total is reported for those tools.

### Prompts

For brevity, our use cases are summarized in the table below. While not every prompt and response
is documented here, these examples illustrate the types of assistance we received from the AI tool
throughout the development process, as well as the files affected by the changes.

| Task | Prompt | Summary of Response | File(s) Affected |
|---|---|---|---|
| Set up general Spring Boot project structure | "Set up a Spring Boot/Maven starter for a provider-neutral AI usage ledger that never calls providers itself. For the Log Token Usage demo, create application, controller, DTO, entity, repository and service skeletons, plus catalog/pricing and budget-rule skeletons, leaving room for metrics, recommendations and savings analysis. Use PostgreSQL for storage and H2 for tests. Structure and configuration only; business logic will come later." | Establishes a Spring Boot/Maven starter structure for the AI usage ledger and its initial usage-logging demo. | `pom.xml`; `LedgerApplication.java`; `usage/` (`UsageController`, `LogUsageRequest`/`LogUsageResponse`, `UsageEvent`, `UsageEventRepository`, `UsageService`); skeletons in `catalog/` and `budget/`; `src/main/resources/application.yml` |
| Set up persistent database code and model setup | "Connect the ledger to PostgreSQL with credentials from environment variables, keeping H2 as the default for local runs and tests. Define entities and repositories for usage records, budget rules and versioned catalog prices. Make client ID + idempotency key unique, keep price history by effective date instead of overwriting, and use decimals for money. Don't assume a particular cloud host." | Configures PostgreSQL and H2 profiles and establishes persistence for usage, budgets, and pricing history. | `application.yml` (H2 default, `postgres` profile); `docker-compose.yml`; `pom.xml`; `UsageEvent`/`UsageEventRepository`, `BudgetRule`/`BudgetRuleRepository`, `BudgetAlert`/`BudgetAlertRepository`, `ModelPrice`/`ModelPriceRepository`; `common/Money.java` |
| Set up parameter validation and unit testing for model layer | "Add validation to this class based on our proposal and write JUnit 5/AssertJ tests covering valid, missing, invalid and boundary values. Keep checks that need the database, like whether a model exists in the catalog, in the service layer and test them with Mockito. Point out validation rules the proposal leaves unspecified instead of inventing them." | Adds class-appropriate validation and unit tests for usage, pricing, or budget models/DTOs, distinguishing local validation from service checks. | `LogUsageRequest.java` + `UsageServiceTest.java`; `CatalogEntryRequest.java` + `CatalogServiceTest.java`, `CostCalculatorTest.java`; `BudgetRuleRequest.java` + `BudgetServiceTest.java`, `BudgetPeriodTest.java`; `LedgerApiTest.java`, as applicable |
| PR description | "Write a PR description for these changes: [diff]. Explain the problem, the resulting behavior, affected API operations and any persistence or configuration changes. List only tests actually run, note remaining limitations, and don't claim anything unverified." | Produces a PR description grounded in the supplied changes and actual validation results. | GitHub PR description (no repository files) |
| Merge commit descriptions | "Write the extended description for merging PR #[n]: a few short bullets on what changed." | Writes a short bulleted merge description based on the PR's diff. | Merge commit messages (no repository files) |
| Fixing Checkstyle errors / updating Checkstyle configuration | "Fix these Checkstyle errors: [files and output]. We follow Google Java Style, enforced through Maven and GitHub Actions. Preserve behavior, and don't relax checks just to make the build pass. Run the Maven check and report the result." | Corrects style violations while maintaining the proposed Google Java Style and build enforcement. | Affected Java files; `pom.xml` (`maven-checkstyle-plugin` with `google_checks.xml`) and `.github/workflows/ci.yml` only if necessary |
| Updating README | "Update the project layout section of README.md to match the actual directory tree and briefly explain each part's role. Don't list proposed components as if they already exist." | Updates the documented directory structure to reflect the actual repository. | `README.md` |
| Add client README setup guide | "Write a setup and testing guide for the client we've actually built, based on its real code: prerequisites, starting the service and client, supported commands, how to verify output and common errors. Make clear that the client, not the ledger, calls AI providers. Include curl examples and use placeholders instead of real credentials." | Produces a setup and testing guide for the implemented demo client, consistent with its actual API usage. | `clients/usage-cli/README.md` |
| Static analysis with SpotBugs | "Add SpotBugs with the FindSecBugs plugin to the service build at the strictest default settings and save the first report. Fix the real bugs it finds without changing API behavior; exclude only false positives, with a written reason for each. Re-run and save the after report, add tests for the fixes, and run it in CI." | Adds SpotBugs + FindSecBugs to `mvn verify`; makes record collections defensive copies; strips CR/LF from webhook failure logs; excludes Spring-injection and endpoint-marker findings with reasons; saves before (59) / after (0) reports. | `pom.xml`; `spotbugs-exclude.xml`; `.github/workflows/ci.yml`; ten record classes; `HttpWebhookNotifier.java`; `HttpWebhookNotifierTest.java`; `RecordCopiesTest.java`; `reports/static-analysis/` |
| Class and integration tests | "Add class tests for each main class, plus integration tests against a real database, using embedded PostgreSQL so no Docker is needed. Run them in CI and document each in docs/TESTING.md. Record bugs found instead of fixing them." | Adds class tests, internal integration tests and embedded-PostgreSQL integration tests with shared test support, and writes `TESTING.md`. Finds the timestamp-precision bug fixed in #14. | `*ClassTest.java`; `integration/`; `support/`; `pom.xml`; `docs/TESTING.md` |
| Equivalence partitions and boundary tests | "For every service unit and API endpoint, list the valid and invalid equivalence partitions and the boundaries at, below and above each limit, and map each to the tests that target it, marking untested partitions as gaps. Then add unit and API tests for the gaps, grouped with the existing fixtures, and record any bugs they find without fixing service code." | Writes the partition catalog; adds boundary unit tests and `@Nested` parameterized API tests; finds that a 256-character client ID returns `409` instead of `400` (test disabled until #17 fixed it, then enabled). | `docs/PARTITIONS.md`; `README.md`; `LedgerApiTest.java`; `UsageServiceTest`, `BudgetServiceTest`, `BudgetPeriodTest`, `CatalogServiceTest`, `CostCalculatorTest`, `RecommendationServiceTest`, `SavingsServiceTest`, `MoneyTest` |
| Client instance identity | "Let one client ID report from several running copies of a program. Add an optional `X-Client-Instance` header that is stored with each usage record, a metrics filter and a `groupBy=INSTANCE` option, and an `--instance` flag in the CLI. Keep existing calls without the header working unchanged, and add API tests for simultaneous instances." | Records the reporting instance with each call; metrics can filter and group by instance; the CLI gains `--instance`. | `ClientHeader.java`; `UsageController`, `UsageEvent`, `UsageService`; `MetricsController`, `MetricsQuery`, `MetricsService`, `GroupBy`; `clients/usage-cli/`; `LedgerApiTest`, `ClientHeaderTest`, `MetricsServiceTest`, `UsageServiceTest`; `docs/e2e-checklist.md` |
| Reject over-long client IDs (F1) | "A 256-character `X-Client-Id` returns `409` instead of `400`. Validate the header length in one place and return a `400` validation error, with tests at 255 and 256 characters." | Adds the 255-character limit to `ClientHeader` and uses it in the usage and budget controllers. | `ClientHeader.java`; `BudgetController`, `BudgetRule`, `UsageEvent`; `ClientHeaderTest`, `LedgerApiTest` |
| Client ID check on every endpoint | "Apply the same client ID rule (trimmed, not blank, at most 255 characters) to the metrics, recommendation, savings and catalog controllers using the existing ClientHeader helper, and add API tests for 255, 256 and blank IDs on each. Don't change any other behaviour." | Rejects invalid client IDs with `400` on every endpoint, not just usage and budgets. | `MetricsController`, `RecommendationController`, `SavingsController`, `CatalogController`; `ClientHeaderEndpointsApiTest.java` |
| Extend usage-cli to more endpoints | "Extend the usage-cli report to also call the budgets and savings analysis endpoints for the same client and month. Keep the command the same, add Budgets and Savings sections, and if one of the new calls fails, still print the rest of the report. Add tests with the stub server and update the client README and E2E checklist." | Adds Budgets and Savings opportunities sections; the CLI now uses three operations and still prints the report when one section fails. | `clients/usage-cli/` (`MetricsClient`, `ReportFormatter`, `UsageReportCli`, `BudgetDto`, `SavingsDto`, tests); `README.md`; `docs/e2e-checklist.md` |
| Replace retired catalog model | "`gemini-1.5-pro` in the sample catalog has been retired. Replace it with a current Gemini Pro model at its published prices and update the seeder tests." | Swaps in `gemini-2.5-pro` with its current prices and context window. | `CatalogSeeder.java`; seeder tests |
| Cloud Run deployment (GitHub Copilot) | "Prepare this Spring Boot service for a private Cloud Run deployment backed by Cloud SQL PostgreSQL: a Dockerfile, a step-by-step deployment guide with secrets in Secret Manager, and instructions for the team and mentor to call the private service through the gcloud proxy. Don't commit any credentials." | Adds the Dockerfile and deployment guide, then the live service URL and the IAM roles (`run.invoker`, `run.viewer`) needed to use it. | `Dockerfile`; `.dockerignore`; `docs/cloud-run.md`; `README.md`; `clients/usage-cli/README.md`; `docs/e2e-checklist.md` |
| Cloud Run rollout and catalog reseed (Google Cloud Platform / Gemini) | "Check Google Cloud Console (`mangomango-516720`) to verify Cloud SQL (`ledger-db`) and Cloud Run (`mangomango-ledger` in `us-east1`), update `mangomango-ledger` to the latest Artifact Registry image (`ac57d17090c9059cc7bc9bbef4f10c62bb909a8d`), delete stale rows from `model_price` in `ledger-db`, force a reseed revision, and verify `/api/v1/catalog` via `gcloud run services proxy` without exposing secrets." | Inspects `ledger-db` and `mangomango-ledger` in Cloud Console and Cloud Shell; updates Cloud Run from `2dd762138f30f59c49040679044076e1b22711cf` to `ac57d17090c9059cc7bc9bbef4f10c62bb909a8d` (`mangomango-ledger-00003-vpg`); deletes the 6 stale `model_price` rows via `cloud-sql-proxy` + `psql`; forces a reseed revision (`mangomango-ledger-00004-tf6` via `CATALOG_RESEED`); verifies `/api/v1/catalog` returns `gemini-2.5-pro` via `gcloud run services proxy`. | No repository files (live Cloud Run service `mangomango-ledger` and Cloud SQL `ledger-db`) |
| Iteration 2 and CI reports | "Regenerate the Checkstyle, PMD, SpotBugs and JaCoCo reports for the current code, and write a script that saves a GitHub Actions run (summary, log and artifacts) into reports/ci/. Update the README reports section to match." | Refreshes all reports and adds `save-ci-report.sh` with two saved CI runs. | `reports/`; `scripts/save-ci-report.sh`; `README.md` |
