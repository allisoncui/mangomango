# usage-cli — terminal usage reporter

Client application 1 of the proposal: a read-only consumer of the ledger service's reports.

For one UTC calendar month it combines three of the service's operations into one plain-text
report:

| Section | Operation | Call |
|---|---|---|
| Totals, cost by model | 2 — usage metrics | `GET /api/v1/usage/metrics` |
| Budgets | 4 — budget rules | `GET /api/v1/budgets` |
| Savings opportunities | 6 — savings analysis | `POST /api/v1/savings/analysis` |

It changes nothing on the service (the savings analysis is a POST only because it takes a request
body) and talks to it over HTTP only — no shared code, classes or database.

Only the metrics call is essential: if it fails, the CLI exits `1`. If the budgets or savings call
fails, that section prints `unavailable: <reason>` and the rest of the report still prints. The
savings section is skipped when the month has no usage.

## Build

Requires Java 21 or newer and Maven. From this directory:

```bash
mvn verify          # Checkstyle, 47 unit tests, JaCoCo report, PMD
```

This produces a self-contained `target/usage-cli.jar`.

## Run

Start the ledger service first (`mvn spring-boot:run` in the repository root), then:

```bash
java -jar target/usage-cli.jar --client-id acme
java -jar target/usage-cli.jar --client-id acme --month 2026-10 --project chatbot
java -jar target/usage-cli.jar --client-id acme --base-url https://ledger.example.com
java -jar target/usage-cli.jar --client-id acme --instance laptop-7#3120
java -jar target/usage-cli.jar --help
```

### Connect to the deployed Cloud Run service

The live deployment (`https://mangomango-ledger-421064442050.us-east1.run.app`) requires Cloud Run
IAM authentication (`roles/run.invoker` and `roles/run.viewer` for `gcloud run services proxy`),
and `usage-cli` does not send `Authorization` headers itself. Start the authenticated `gcloud`
proxy in one terminal, then run the CLI against `http://localhost:8080` in another:

```bash
# Terminal 1
gcloud run services proxy mangomango-ledger \
  --project mangomango-516720 --region us-east1 --port 8080

# Terminal 2 (warm up once first if scaled to zero; the CLI has a 20s timeout)
java -jar target/usage-cli.jar --client-id demo --base-url http://localhost:8080
```

| Option | Meaning |
|---|---|
| `--client-id <id>` | **required** — client whose usage is reported, sent as `X-Client-Id` |
| `--month <YYYY-MM>` | month to report, UTC (default: the current month) |
| `--project <tag>` | only count calls tagged with this project (metrics and savings) |
| `--instance <name>` | only count calls reported by this client instance (default: every instance); metrics only, since the savings analysis has no instance filter |
| `--base-url <url>` | service root (default: `http://localhost:8080`) |
| `-h`, `--help` | show the help text |

Exits `0` on success and `1` on any error, with the reason on stderr.

## Example output

```
AI model usage - 2026-10
  client   acme
  project  chatbot
  period   2026-10-01T00:00:00Z .. 2026-11-01T00:00:00Z (UTC)

Totals
  requests       5
  input tokens   83,200 (6,000 cached)
  output tokens  15,300
  total tokens   98,500
  total cost     $0.2672
  error rate     20.00%
  avg latency    2172.0 ms
  p95 latency    4800 ms

Cost by model
  MODEL                          REQUESTS       TOKENS         COST
  anthropic/claude-sonnet-4             2       28,000      $0.1416
  openai/gpt-4o                         2       35,300      $0.1205
  google/gemini-2.0-flash               1       35,200      $0.0051

Budgets (current period of each rule)
  RULE                         PERIOD          SPENT        LIMIT    USED
  client                       MONTHLY       $0.2672     $50.0000    0.5%
  project:chatbot              DAILY         $0.2672      $0.2500  106.9%  ! crossed 80%, 100%

Savings opportunities (same calls, re-priced on other catalog models)
  requests     5
  actual cost  $0.2672
  MODEL                          WOULD COST        SAVES  SAVES %
  google/gemini-2.0-flash           $0.0143      $0.2529    94.7%
  openai/gpt-4o-mini                $0.0217      $0.2455    91.9%
```

Budget spending is for each rule's *current* period (today, this week or this month), not the
month being reported, because that is what the budget operation returns. The savings section lists
at most three cheaper models; models that would cost the same or more are left out.

## Layout

```
src/main/java/com/mangomango/ledger/cli/
  UsageReportCli.java    main, help, exit codes
  CliOptions.java        argument parsing, validation, help text
  MonthRange.java        YYYY-MM -> the UTC [start, end) range the service expects
  MetricsClient.java     the three HTTP calls, and service/transport error reporting
  UsageSummaryDto.java   the part of the metrics response this client prints
  BudgetDto.java         the part of each budget rule this client prints
  SavingsDto.java        the part of the savings analysis this client prints
  ReportFormatter.java   plain-text rendering
  CliException.java      errors shown to the user as a message, not a stack trace
```

About 750 lines of main code. Tests use JUnit 5 and AssertJ; `MetricsClient` is tested against a stub
HTTP server (`com.sun.net.httpserver`), so the suite needs no running service.

## Notes

- Deliberately minimal: one month, one project filter, totals, cost per model, budgets and savings. The
  service's other metrics parameters (`granularity`, `groupBy`, provider/model filters) and the
  time series it returns are not exposed — the response fields this client does not print are
  ignored, so adding them later is additive.
- `maven-pmd-plugin` 3.26.0 bundles PMD 7.7.0, which cannot read the class files of JDKs newer
  than 21 and crashes analysing this client's `java.net.http` usage. The POM therefore pins the
  PMD engine to 7.28.0. CI runs Java 21, where either version works.
- The Spring Boot parent is used for dependency management only; this client has no Spring
  runtime. Its POM overrides the parent's `maven-shade-plugin` configuration, which is set up for
  repackaging Spring applications.
