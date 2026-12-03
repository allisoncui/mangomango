<!-- Generated using Claude Code. -->
# Static analysis: SpotBugs before/after

**Tool:** [SpotBugs](https://spotbugs.github.io/) 4.10.5 via `spotbugs-maven-plugin` 4.10.5.0, with the
[FindSecBugs](https://find-sec-bugs.github.io/) 1.14.0 security plugin. **Rules:** every default
SpotBugs detector plus all FindSecBugs detectors, at the strictest settings (`effort=Max`,
`threshold=Low`, so low-confidence findings are reported too). Configured in
[`pom.xml`](../../pom.xml); the only exclusions are in
[`spotbugs-exclude.xml`](../../spotbugs-exclude.xml), each with its reason.

It runs on compiled service code during `mvn verify` (and so in CI), and any finding fails the build.

| Report | Bugs | Files |
|---|---|---|
| Before (first run, no fixes or exclusions) | **59** | [`spotbugs-before.xml`](spotbugs-before.xml), readable: [`spotbugs-before.txt`](spotbugs-before.txt) |
| After (fixes + exclusions) | **0** | [`spotbugs-after.xml`](spotbugs-after.xml), readable: [`spotbugs-after.txt`](spotbugs-after.txt) |

Reproduce with `mvn compile spotbugs:spotbugs` (output in `target/spotbugsXml.xml`) or
`mvn compile spotbugs:gui` to browse. Both reports come from the same SpotBugs version; the
before report was generated from `main` before the fixes, with the exclusion filter removed.

## What was found and what we did

| Finding | Count | Resolution |
|---|---|---|
| `EI_EXPOSE_REP` / `EI_EXPOSE_REP2` on records with `List`/`Map` components (`ErrorResponse`, `BudgetRuleRequest`, `BudgetRuleResponse`, `BudgetStatus`, `UsageSummary`, `RecommendationResponse`, `RecommendationResponse.Option`, `SavingsRequest`, `SavingsResponse`, `LogUsageResponse`) | 36 | **Fixed.** Records stored the caller's mutable collection and returned it as-is, so a value that is logged, cached or reused could change after it was built (e.g. `BudgetRuleResponse` exposed the JPA entity's own thresholds list). Each record now copies its collections in a compact constructor: `List.copyOf` for responses; for request bodies, an unmodifiable copy that keeps `null`s, because Jackson builds them before Bean Validation runs and `List.copyOf` would turn a `400` validation error into a parse failure; for the score maps, an unmodifiable `LinkedHashMap` copy so JSON key order is unchanged. Tests: [`RecordCopiesTest`](../../src/test/java/com/mangomango/ledger/common/RecordCopiesTest.java). |
| `CRLF_INJECTION_LOGS` in `HttpWebhookNotifier.send` | 1 | **Fixed.** The failure log line included the client-supplied `callbackUrl` and an exception message that can echo it, so CR/LF characters could forge extra log lines. Both are passed through `singleLine`, which replaces `\r` and `\n` with `_`. Tests: `HttpWebhookNotifierTest.singleLine*`. |
| `EI_EXPOSE_REP2` on constructor-injected Spring beans (`BudgetController`, `CatalogController`, `BudgetService`, `RecommendationService`, `SavingsService`, `UsageService`, `HttpWebhookNotifier`) | 9 | **Excluded (false positive).** The "externally mutable object" is a Spring singleton (a service, repository or `RestClient`) that the container shares on purpose; copying it would break dependency injection. The filter matches only controllers, services and the notifier, not records. |
| `SPRING_ENDPOINT` (FindSecBugs) on every controller method | 13 | **Excluded (informational).** It marks each `@RestController` method as "an endpoint, review it" and reports no defect. Endpoint inputs are validated and covered by the API tests. |

All 101 unit and API tests pass after the changes, and Checkstyle and PMD remain clean.
