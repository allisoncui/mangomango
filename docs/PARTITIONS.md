<!-- Generated using Claude Code. -->
# Equivalence partitions and boundaries

For every major unit of the service and every API endpoint, this document lists the input
partitions (valid and invalid), the boundary values at, below and above each limit, and the tests
that target each one. Every partition listed has at least one test. Boundary tests that found a
bug are listed under [Findings](#findings).

All tests listed here run in `mvn test` / `mvn verify`, and so in CI on every pull request.

## How to read the tables

- **ID** names a partition: `V` valid, `I` invalid, `B` boundary value. IDs restart in each
  section, so `U2 V3` is partition V3 of unit U2.
- **Tests** are given as `Class#method`, or `Class.Nested#method` for tests in a `@Nested` group.
  For a `@ParameterizedTest`, the row that targets the partition is given in parentheses.
  `API` is short for [`LedgerApiTest`](../src/test/java/com/mangomango/ledger/LedgerApiTest.java).
  The other classes are in `src/test/java/com/mangomango/ledger/<package>/`.
- A unit partition is usually tested in the unit test with test doubles; the same partition at the
  API layer is listed under the endpoint, where the real service, database and HTTP stack are used.

### Test grouping

Each service has one test class with a shared `@BeforeEach` that builds the service with Mockito
doubles for its repositories and collaborators and a fixed `Clock`. Related cases are grouped in
`@Nested` classes with their own setup (for example `UsageServiceTest.Replay` stubs a stored
record that every replay case reuses). `LedgerApiTest` starts the application once on a random
port; each test gets a fresh client ID and model-name suffix so tests share no data and need no
ordering. Its boundary tests are grouped by endpoint in `@Nested` classes (`UsageBoundaries`,
`BudgetBoundaries`, `CatalogBoundaries`, `RecommendationBoundaries`, `RangeBoundaries`,
`ClientIsolation`) that reuse the outer class's server, setup and request helpers, and use
`@ParameterizedTest` rows for the values at, below and above each limit.

---

## Part 1: Units

### U1 `ClientHeader.require(clientId)` and the `X-Client-Id` header

| ID | Partition | Expected | Tests |
|---|---|---|---|
| V1 | Non-blank ID | Returned trimmed | Every `API` test that succeeds, e.g. `API#logUsagePricesAtRequestTimeAndIsIdempotent` |
| I1 | Whitespace-only, e.g. `"   "` | `400` | `API#logUsageRejectsBlankClientAndInconsistentTokenCounts` |
| I2 | Header absent | `400 malformed_request` | `API#logUsageRejectsUnknownModelAndInvalidPayload` (third request), `API#metricsRejectInvalidRangesAndParameters` (last request) |
| B1 | 255 characters (the `client_id` column size) | Accepted | `API.UsageBoundaries#clientIdOf255CharactersIsAccepted` |
| B2 | 256 characters | `400` (was `409` before finding F1 was fixed) | `API.UsageBoundaries#clientIdOver255CharactersIsRejected`; every other endpoint: `ClientHeaderEndpointsApiTest` |

HTTP strips whitespace around header values before the service sees them, so a whitespace-only
header arrives as absent (I2) and a padded `" demo "` arrives as `demo`. We confirmed this on the
running app for every endpoint that takes the header: whitespace-only gets `400` on all of them.

Unit tests for U1 at the method level: `ClientHeaderTest.RequiredClientId` covers null (I2),
blank (I1), trimming (V1), 254 / 255 / 256 characters (B1, B2) and that the limit applies after
trimming. Since #19 the same check runs on every endpoint that takes the header (metrics,
recommendations, savings, catalog writes): `ClientHeaderEndpointsApiTest`.

### U1b `ClientHeader.optionalInstance(clientInstance)` and the `X-Client-Instance` header

| ID | Partition | Expected | Tests |
|---|---|---|---|
| V1 | Header absent | `null` (call recorded without an instance) | `ClientHeaderTest.OptionalInstance#absentHeaderIsNotAnInstance`, `UsageServiceTest.NewReport#storesNoInstanceWhenTheClientDoesNotReportOne` |
| V2 | Blank | Treated as absent | `ClientHeaderTest.OptionalInstance#blankHeaderIsTreatedAsAbsent` |
| V3 | Padded name | Returned trimmed | `ClientHeaderTest.OptionalInstance#trimsSurroundingWhitespace` |
| B1 | 99 / 100 characters | Accepted | `ClientHeaderTest.OptionalInstance#acceptsNameBelowTheLengthLimit`, `#acceptsNameAtTheLengthLimit` |
| B2 | 101 characters | `ValidationException` (400) | `ClientHeaderTest.OptionalInstance#rejectsNameAboveTheLengthLimit`, `API#usageRejectsAnInstanceNameOverTheLengthLimit` |
| B3 | 100 characters plus surrounding spaces | Accepted (limit applies after trimming) | `ClientHeaderTest.OptionalInstance#lengthLimitAppliesAfterTrimming` |

### U2 `UsageService.log(clientId, clientInstance, request)` (Op 1)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| Idempotency key | V1 | New key for this client | Priced and stored, `replayed=false` | `UsageServiceTest.NewReport#pricesWithVersionInEffectAtRequestTimestamp` |
| | V2 | Seen key, identical call | Original returned, nothing stored, no new alert | `UsageServiceTest.Replay#identicalReportReturnsOriginalWithoutSaving` |
| | V3 | Seen key, only latency/status/project differ | Still a replay | `UsageServiceTest.Replay#differentLatencyStatusOrProjectStillReplays` |
| | V3b | Seen key, sent by another instance of the same client | Still a replay; the original instance is kept | `UsageServiceTest.Replay#anotherInstanceOfTheSameClientStillReplaysAndKeepsTheOriginalInstance` |
| `clientInstance` | V3c | Set / null | Stored on the event / stored as null | `UsageServiceTest.NewReport#storesTheReportingClientInstance` / `#storesNoInstanceWhenTheClientDoesNotReportOne` |
| | V4 | Key seen only for another client | New record | `API#logUsageRejectsReusedKeyForDifferentCallButScopesKeysPerClient` |
| | I1 | Seen key, different token counts | `ConflictException` (409) | `UsageServiceTest.Replay#differentTokenCountsConflict` |
| | I2 | Seen key, different model | 409 | `UsageServiceTest.Replay#differentModelConflicts` |
| | I3 | Seen key, timestamp differs by 1 s | 409 | `UsageServiceTest.Replay#differentTimestampConflicts` |
| | V16 | Seen key, timestamp differs only below a microsecond (`.123456789` against stored `.123457`) | Still a replay: timestamps are rounded half-up to microseconds, the database's precision, before comparing, pricing and storing (finding F2) | `UsageServiceTest.Replay#timestampWithNanosecondsReplaysAtDatabasePrecision` |
| `cachedInputTokens` vs `inputTokens` | V5 | Absent | Treated as 0 | `UsageServiceTest.NewReport#missingCachedTokensAreTreatedAsZero` |
| | V6 | Below input (4,000 of 10,000) | Cached price applied | `UsageServiceTest.NewReport#pricesWithVersionInEffectAtRequestTimestamp` |
| | B1 | Equal to input | Accepted, all input at cached price | `UsageServiceTest.Validation#acceptsCachedTokensEqualToInputTokens` |
| | B2 | Input + 1 (1,001 of 1,000) | `ValidationException`, nothing stored | `UsageServiceTest.Validation#rejectsMoreCachedTokensThanInputTokens` |
| `requestTimestamp` vs now + 5 min skew | V7 | In the past | Accepted | `UsageServiceTest.NewReport#*` |
| | B3 | Exactly now + 5 min | Accepted | `UsageServiceTest.Validation#acceptsTimestampWithinAllowedClockSkew` |
| | B4 | Now + 5 min + 1 s | Rejected as future | `UsageServiceTest.Validation#rejectsTimestampBeyondAllowedClockSkew` |
| Model | V8 | In catalog with a price at the timestamp | That version's price used | `UsageServiceTest.NewReport#pricesWithVersionInEffectAtRequestTimestamp`, `API#logUsagePricesAtRequestTimeAndIsIdempotent` (old call gets v1, recent call gets v2) |
| | V9 | Mixed case / padded names | Stored lower-case, trimmed | `UsageServiceTest.NewReport#storesNormalizedModelAndTrimmedProject` |
| | I4 | Not in catalog | Error propagated, nothing stored, no budget check | `UsageServiceTest.Validation#propagatesUnknownModelErrorWithoutSaving` |
| `projectTag` | V10 | Absent | Stored as null | `UsageServiceTest.NewReport#pricesWithVersionInEffectAtRequestTimestamp` |
| | V11 | Padded | Stored trimmed | `UsageServiceTest.NewReport#storesNormalizedModelAndTrimmedProject` |
| | V12 | Whitespace only | Stored as null | `UsageServiceTest.NewReport#blankProjectTagIsStoredAsNull` |
| Budget outcome | V13 | No applicable rule | Both flags false | `UsageServiceTest.BudgetFlags#noApplicableBudgetsRaiseNoFlags` |
| | V14 | Threshold already crossed earlier | Breached, no new alert | `UsageServiceTest.BudgetFlags#previouslyCrossedThresholdIsBreachedWithoutNewAlert` |
| | V15 | Threshold crossed by this call | Breached and alert triggered | `UsageServiceTest.BudgetFlags#newlyCrossedThresholdTriggersAlertAndReportsRemainingBudget` |

### U3 `CostCalculator.cost(price, input, cached, output)` and `Money`

| ID | Partition | Expected | Tests |
|---|---|---|---|
| B1 | All token counts 0 | `0` | `CostCalculatorTest#zeroTokensCostNothing` |
| V1 | No cached tokens | input and output priced per million | `CostCalculatorTest#pricesInputAndOutputPerMillionTokens` |
| V2 | Cached tokens, model has a cached price | Cached portion at cached price | `CostCalculatorTest#cachedTokensUseCachedPrice` |
| V3 | Cached tokens, no cached price | Cached portion at input price | `CostCalculatorTest#cachedTokensFallBackToInputPriceWhenNoCachedPrice` |
| B2 | Every input token cached | Only cached and output price | `CostCalculatorTest#everyInputTokenCachedUsesOnlyTheCachedAndOutputPrices` |
| V4 | `Money.percent` with whole > 0 | `part / whole * 100`, 2 decimals | `BudgetServiceTest#firesEachNewlyCrossedThresholdOnceWithWebhook` (85%) |
| B3 | `Money.percent` with whole = 0 | `0.00`, no division error | `MoneyTest#percentOfZeroWholeIsZero`, `SavingsServiceTest.Scope#noUsageInRangeGivesZeroCostsAndPercent` |
| V5 | `Money.percent` with negative part | Negative percent (alternative costs more) | `MoneyTest#percentOfNegativePartIsNegative` |
| V6 | `Money.percent` with a repeating result | Rounded half-up to 2 decimals | `MoneyTest#percentRoundsHalfUpToTwoDecimals` |
| B4 | `Money.tokenCost` exactly half of $0.000001 / just below | Rounds up / down | `MoneyTest#tokenCostRoundsHalfUpAtTheSixthDecimal` |

### U4 `CatalogService` (Op 5)

| Method / input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| `addVersion` caller | V1 | Admin client | Stored | `CatalogServiceTest#newVersionIncrementsAndNormalizesNames` |
| | I1 | Non-admin | `ForbiddenException` (403), nothing stored | `CatalogServiceTest#nonAdminCannotWrite`, `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` |
| `addVersion` existing versions | V2 | None | Version 1 | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` (history `1, 2`) |
| | V3 | Some | Highest + 1 | `CatalogServiceTest#newVersionIncrementsAndNormalizesNames` |
| `addVersion` names | V4 | Mixed case / padded | Stored lower-case, trimmed | `CatalogServiceTest#newVersionIncrementsAndNormalizesNames` |
| `addVersion` `effectiveDate` | V5 | Absent | Now | `CatalogServiceTest#newVersionIncrementsAndNormalizesNames` |
| | V6 | Past | Becomes active | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` |
| | V7 | Future | Stored but not active yet | `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| `requirePriceAt` | V8 | Price in effect | That version | `API#logUsagePricesAtRequestTimeAndIsIdempotent` |
| | I2 | Model unknown | "not in the catalog" | `CatalogServiceTest#unknownModelIsReportedAsNotInCatalog` |
| | I3 | Model known, no version in effect yet | "No price … in effect" | `CatalogServiceTest#knownModelWithoutEffectivePriceIsReportedDifferently` |
| `activeModel` | V9 / I4 | Active version exists / does not | Version / `NotFoundException` (404) | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` / `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| `history` | V10 / I5 | Model has versions / none | Oldest first / 404 | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` / `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| `activeModels` | V11 | Mix of active and future versions | Only active ones | `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| `currentOrLatest` | V12 | Version in effect | That version; latest not looked up | `CatalogServiceTest#currentOrLatestPrefersTheVersionInEffect` |
| | V13 | Only future versions | Latest version | `CatalogServiceTest#currentOrLatestFallsBackToTheLatestVersionWhenNoneIsInEffectYet` |
| | I6 | Unknown model | Empty | `CatalogServiceTest#currentOrLatestIsEmptyForAnUnknownModel` |
| `addVersion` `retiredAt` | V14 | Absent | Current model, listed by `activeModels` | `CatalogServiceClassTest#activeModelsAreSortedByProviderThenModel` |
| | V15 | Past | Left out of `activeModels`; `priceAt` and `activeModel` still return it | `CatalogServiceClassTest#retiredModelIsLeftOutOfActiveModelsButStillPricesUsage` |
| | B1 | Equal to now | Retired (left out) | `CatalogServiceClassTest#modelRetiringLaterStaysActiveUntilItsRetirementDateArrives` (after `clock.set`) |
| | V16 | Future | Listed until the date arrives | `CatalogServiceClassTest#modelRetiringLaterStaysActiveUntilItsRetirementDateArrives` |

### U5 `BudgetPeriod.start(at)` / `end(at)`

| ID | Partition | Expected | Tests |
|---|---|---|---|
| V1 | `DAILY`, mid-day | UTC midnight to next midnight | `BudgetPeriodTest#dailyPeriodCoversUtcDay` |
| V2 | `WEEKLY`, a Thursday | Monday to next Monday | `BudgetPeriodTest#weeklyPeriodStartsMonday` |
| V3 | `MONTHLY`, mid-month | 1st to 1st of next month | `BudgetPeriodTest#monthlyPeriodCoversCalendarMonth` |
| B1 | `at` exactly on a period start (e.g. Monday 00:00) | That period, not the previous one | `BudgetPeriodTest#instantExactlyAtPeriodStartBelongsToThatPeriod` |
| B2 | `at` one nanosecond before a period start | The previous period | `BudgetPeriodTest#instantJustBeforePeriodStartBelongsToPreviousPeriod` |

### U6 `BudgetService` rule validation (`create` / `update`, Op 4)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| `scope` + `scopeValue` | V1 | `CLIENT`, no value | Accepted | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner` |
| | V2 | `PROJECT` / `PROVIDER` with a value | Accepted | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner` |
| | V3 | `PROVIDER` value in mixed case | Stored lower-case | `BudgetServiceTest#normalizesProviderScopeValueToLowerCase` |
| | V4 | `CLIENT` with whitespace-only value | Treated as absent | `BudgetServiceTest#treatsWhitespaceOnlyScopeValueAsAbsentForClientScope` |
| | I1 | `CLIENT` with a value | `ValidationException` (400) | `BudgetServiceTest#rejectsScopeValueForClientScope`, `API#budgetRulesRejectInvalidScopesThresholdsAndCallbacks` |
| | I2 | `PROJECT` / `PROVIDER` without a value | 400 | `API#budgetRulesRejectInvalidScopesThresholdsAndCallbacks` |
| `callbackUrl` | V5 | Absent | Accepted, no webhooks | `BudgetServiceTest#recordsAlertButSendsNoWebhookWithoutCallbackUrl` |
| | V6 | Absolute `https` URL | Accepted | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | I3 | Non-http scheme (`ftp://`) | 400 | `BudgetServiceTest#rejectsNonHttpCallbackUrl`, `API#budgetRulesRejectInvalidScopesThresholdsAndCallbacks` |
| | I4 | Relative URL / no scheme / no host | 400 | `BudgetServiceTest#rejectsRelativeHostlessOrUnparseableCallbackUrls` (`/hooks/budget`, `example.com/hook`, `http://`) |
| | I5 | Unparseable URL | 400 | `BudgetServiceTest#rejectsRelativeHostlessOrUnparseableCallbackUrls` (`http://exa mple.com`) |
| `thresholds` | V7 | Duplicates / unsorted | Stored de-duplicated, ascending | `BudgetServiceTest#storesThresholdsDeduplicatedInAscendingOrder`, `API.BudgetBoundaries#thresholdsAreStoredDeduplicatedAndSorted` |
| `update` / `get` / `delete` target | V8 | Own rule | Updated / returned / deleted | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner`, `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | I6 | Another client's rule | `NotFoundException` (404) | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner`, `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | I7 | Unknown ID | 404 | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner` |
| `list` | V9 / V10 | Client with rules / with none | Its rules in creation order / `[]` | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner` |

Field-level limits on `limitAmount` and `thresholds` are enforced by Bean Validation and listed
under endpoint E4.

### U7 `BudgetService.evaluateAfterUsage(event)` and `status`

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| Rule scope vs event | V1 | `CLIENT` | Always applies | `BudgetServiceTest#firesEachNewlyCrossedThresholdOnceWithWebhook` |
| | V2 | `PROJECT`, same project | Applies | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | V3 | `PROJECT`, other project | Skipped | `BudgetServiceTest#projectRuleIgnoresEventsFromOtherProjects`, `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | V4 | `PROVIDER`, same provider | Applies, sums only that provider | `BudgetServiceTest#providerRuleSumsOnlyThatProvider` |
| | V5 | `PROVIDER`, other provider | Skipped | `BudgetServiceTest#providerRuleIgnoresEventsFromOtherProviders` |
| Percent used vs thresholds | V6 | Below every threshold (10%) | None crossed | `BudgetServiceTest#providerRuleSumsOnlyThatProvider` |
| | V7 | Between thresholds (85% of 50/80/100) | 50 and 80 crossed | `BudgetServiceTest#firesEachNewlyCrossedThresholdOnceWithWebhook` |
| | B1 | Exactly at a threshold (50.00%) | Crossed (`>=`) | `BudgetServiceTest#spendExactlyAtThresholdCrossesIt` |
| | B2 | Just below a threshold (49.99%) | Not crossed | `BudgetServiceTest#spendJustBelowThresholdDoesNotCrossIt` |
| | V8 | Spend over the limit (120%) | `remaining = 0`, never negative; every threshold crossed | `BudgetServiceTest#spendOverTheLimitLeavesZeroRemaining` |
| Alert history | V9 | Threshold already fired this period | Not fired again | `BudgetServiceTest#firesEachNewlyCrossedThresholdOnceWithWebhook`, `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | V10 | Newly crossed, rule has callback | Alert stored and webhook event published | `BudgetServiceTest#firesEachNewlyCrossedThresholdOnceWithWebhook` |
| | V11 | Newly crossed, no callback | Alert stored, nothing published | `BudgetServiceTest#recordsAlertButSendsNoWebhookWithoutCallbackUrl` |

### U8 `HttpWebhookNotifier`

| Method | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| `send` | V1 | Reachable URL | JSON POST with `Content-Length` | `HttpWebhookNotifierTest#postsJsonWithContentLength` |
| | I1 | Unreachable URL | Logged, never thrown | `HttpWebhookNotifierTest#unreachableUrlDoesNotThrow` |
| `singleLine` | V2 | Text with `\r` / `\n` | Each replaced by `_` | `HttpWebhookNotifierTest#singleLineReplacesCarriageReturnsAndLineFeeds` |
| | V3 / V4 | Plain text / null | Unchanged / null | `HttpWebhookNotifierTest#singleLineKeepsPlainTextAndNull` |

### U9 `MetricsService.summarize(clientId, query)` (Op 2)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| `start` vs `end` | V1 | `start < end` | Summary | `MetricsServiceTest.Filtering#*` |
| | B1 | `start == end` | `ValidationException` (400), repository not queried | `MetricsServiceTest.Validation#rejectsStartEqualToEnd` |
| | I1 | `start > end` | 400 | `MetricsServiceTest.Validation#rejectsStartAfterEnd`, `API#metricsRejectInvalidRangesAndParameters` |
| Bucket count (max 5,000) | B2 | Exactly 5,000 hourly buckets | Accepted, 5,000 points | `MetricsServiceTest.Validation#acceptsRangeAtTheBucketLimit` |
| | B3 | 5,001 buckets | 400 "coarser granularity" | `MetricsServiceTest.Validation#rejectsRangeWithTooManyBuckets` |
| `granularity` | V2 | `HOURLY` | Hour buckets | `MetricsServiceTest.Validation#acceptsRangeAtTheBucketLimit` |
| | V3 | `DAILY`, including empty days | One point per day, zeros for empty ones | `MetricsServiceTest.TimeSeries#dailySeriesIncludesEmptyBuckets` |
| | V4 | `MONTHLY` | One point per calendar month | `MetricsServiceTest.TimeSeries#monthlySeriesHasOneBucketPerCalendarMonth` |
| | V5 | `start` not on a bucket boundary | First bucket aligned to its period start | `MetricsServiceTest.TimeSeries#firstBucketIsAlignedToTheStartOfItsPeriod` |
| `provider` filter | V6 | Absent | No filtering | `MetricsServiceTest.Filtering#noFiltersCountsEveryCallInRange` |
| | V7 | Mixed case / padded | Matched case-insensitively | `MetricsServiceTest.Filtering#providerFilterIsCaseInsensitive` |
| `model` filter | V8 | One model | Only that model | `MetricsServiceTest.Filtering#modelFilterMatchesOneModel` |
| `project` filter | V9 | Exact tag | Only that project | `MetricsServiceTest.Filtering#projectFilterMatchesExactTag` |
| | V10 | Padded tag | Trimmed, then matched | `MetricsServiceTest.Filtering#projectFilterIsTrimmed` |
| | V11 | Empty string | No filtering | `MetricsServiceTest.Filtering#blankProjectFilterMeansNoFilter` |
| `instance` filter | V11a | One instance | Only that instance's calls | `MetricsServiceTest.Filtering#filtersToOneClientInstance` |
| | V11b | Absent | Every instance | `MetricsServiceTest.Filtering#omittedInstanceCoversEveryInstance` |
| | V11c | Blank | No filtering (not "match blank") | `MetricsServiceTest.Filtering#blankInstanceIsNoFilterRatherThanMatchBlank` |
| | V11d | Padded name | Trimmed, then matched | `MetricsServiceTest.Filtering#instanceFilterIsTrimmed` |
| | V11e | Unknown instance | Zero totals | `MetricsServiceTest.Filtering#unknownInstanceMatchesNothing` |
| Filters combined | V12 | Combination matching nothing | Zero totals, null latency | `MetricsServiceTest.Filtering#filtersCombine` |
| `groupBy` | V13 | Absent | `groups = []` | `MetricsServiceTest.GroupingAndBreakdown#noGroupByReturnsNoGroups` |
| | V14 | `PROVIDER` | Sorted by key | `MetricsServiceTest.GroupingAndBreakdown#groupsByProviderSortedByKey` |
| | V15 | `MODEL` | `provider/model` keys | `MetricsServiceTest.GroupingAndBreakdown#groupsByModelUseProviderSlashModelKeys` |
| | V16 | `PROJECT` with untagged calls | `(untagged)` group | `MetricsServiceTest.GroupingAndBreakdown#groupsByProjectPutUntaggedCallsInTheirOwnGroup` |
| | V16a | `INSTANCE` | One group per reporting instance | `MetricsServiceTest.GroupingByInstance#splitsUsageByReportingInstance` |
| | V16b | `INSTANCE` with calls that reported no instance | `(no instance)` group | `MetricsServiceTest.GroupingByInstance#callsWithoutAnInstanceGroupUnderPlaceholder` |
| Cost breakdown | V17 | Different costs | Most expensive first | `MetricsServiceTest.GroupingAndBreakdown#costBreakdownListsEachModelMostExpensiveFirst` |
| | V18 | Equal costs | Ties by provider, then model | `MetricsServiceTest.GroupingAndBreakdown#costBreakdownBreaksTiesByProviderThenModel` |

### U10 `UsageStats.of(events)` / `percentile`

| ID | Partition | Expected | Tests |
|---|---|---|---|
| B1 | No events | Zero counts, null latencies, error rate 0 | `UsageStatsTest#emptyInputHasNoLatency` |
| B2 | One latency value | p95 is that value | `UsageStatsTest#percentileOfSingleValueIsThatValue` |
| V1 | Many events, some errors | Totals, error rate, mean, nearest-rank p95 | `UsageStatsTest#computesTotalsErrorRateAndLatency` |

### U11 `RecommendationService.recommend(clientId, request)` (Op 3)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| Context window vs required (`prompt + output`, or `minContextWindow` if larger) | V1 | Model window larger | Candidate | `RecommendationServiceTest#excludesModelsBelowContextWindowOrTier` (`ok`) |
| | I1 | Model window smaller | Excluded with reason | `RecommendationServiceTest#excludesModelsBelowContextWindowOrTier` (`tiny-ctx`) |
| | B1 | Window exactly equal to required (1,500) / one below (1,499) | Candidate / excluded | `RecommendationServiceTest#keepsModelWhoseContextWindowEqualsTheRequiredTokens` |
| `expectedOutputTokens` | V2 | Absent | 500 assumed | `RecommendationServiceTest#assumesFiveHundredOutputTokensWhenNotGiven` |
| Tier vs `taskComplexity` / `minCapabilityTier` | V3 | `HIGH` (tier 4) | Lower tiers excluded | `RecommendationServiceTest#excludesModelsBelowContextWindowOrTier` |
| | V4 | Explicit `minCapabilityTier` | Lower tiers excluded | `API#recommendationUsesCatalogAndHistory` |
| | V5 | Both given | Higher of the two used | `RecommendationServiceTest#usesTheHigherOfTaskComplexityAndExplicitMinimumTier` |
| `maxLatencyMs` | V6 | Recorded average above tolerance | Excluded with reason | `RecommendationServiceTest#excludesModelsWhoseRecordedLatencyExceedsTolerance` (`slow`) |
| | V7 | No recorded history | Kept | `RecommendationServiceTest#excludesModelsWhoseRecordedLatencyExceedsTolerance` (`fast`) |
| | B2 | Recorded average exactly equal to tolerance | Kept | `RecommendationServiceTest#keepsModelWhoseRecordedLatencyEqualsTheTolerance` |
| `optimizeFor` | V8 | Absent | `LOWEST_COST` weights | `RecommendationServiceTest#excludesModelsBelowContextWindowOrTier` |
| | V9 | `LOWEST_COST` | Cheapest wins | `RecommendationServiceTest#picksCheapestQualifyingModelWithFallbackFromAnotherProvider` |
| | V10 | `HIGHEST_CAPABILITY` | Capability weighted 0.6 | `RecommendationServiceTest#budgetPressureShiftsWeightTowardCost` |
| | V11 | `LOWEST_LATENCY` | Latency weighted 0.6 | `RecommendationServiceTest#lowestLatencyWeightsLatencyMost` |
| Budget state | V12 | No threshold crossed | `budgetPressure=false` | `RecommendationServiceTest#picksCheapestQualifyingModelWithFallbackFromAnotherProvider` |
| | V13 | A threshold crossed | `budgetPressure=true`, cost weight raised, weights still sum to 1 | `RecommendationServiceTest#reportsBudgetPressureWhenThresholdIsCrossed`, `RecommendationServiceTest#budgetPressureShiftsWeightTowardCost` |
| Result | V14 | Another provider qualifies | Fallback from that provider | `RecommendationServiceTest#picksCheapestQualifyingModelWithFallbackFromAnotherProvider` |
| | V15 | Only one provider qualifies | `fallback = null` | `RecommendationServiceTest#excludesModelsBelowContextWindowOrTier` |
| | V16 | Nothing qualifies | `recommended = null`, all excluded | `RecommendationServiceTest#recommendsNothingWhenNoModelQualifies` |

### U12 `SavingsService.analyze(clientId, request)` (Op 6)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| `start` vs `end` | V1 | `start < end` | Analysis | `SavingsServiceTest.Repricing#*` |
| | I1 | `start > end` | `ValidationException` (400), nothing queried | `SavingsServiceTest.Scope#rejectsStartNotBeforeEnd`, `API#savingsRejectInvalidRanges` |
| | B1 | `start == end` | 400 | `SavingsServiceTest.Scope#rejectsStartEqualToEnd` |
| `projectTag` | V2 | Absent | Every call | `SavingsServiceTest.Repricing#*` |
| | V3 | Padded | Trimmed; only that project | `SavingsServiceTest.Scope#projectTagIsTrimmedAndRestrictsTheCallsAnalyzed` |
| `alternatives` | V4 | Absent / empty | Every active catalog model | `SavingsServiceTest.Scope#noAlternativesComparesEveryActiveCatalogModel` |
| | V5 | Listed models | Only those, cheapest first | `SavingsServiceTest.Repricing#reportsActualCostAndSavingsCheapestFirst` |
| | I2 | Model not in catalog | Excluded, "not in the catalog" | `SavingsServiceTest.Exclusions#excludesModelsNotInTheCatalog` |
| Alternative context window vs largest call (500k) | V6 | Larger | Kept | `SavingsServiceTest.Repricing#reportsActualCostAndSavingsCheapestFirst` |
| | B2 | Exactly equal | Kept | `SavingsServiceTest.Exclusions#keepsModelsWhoseContextWindowEqualsTheLargestRequest` |
| | I3 | Smaller | Excluded with reason | `SavingsServiceTest.Exclusions#excludesModelsWhoseContextWindowIsTooSmall` |
| Alternative tier vs highest tier used (3) | B3 | Equal | Kept | `SavingsServiceTest.Repricing#reportsActualCostAndSavingsCheapestFirst` (`cheaper`, tier 3) |
| | I4 | Lower | Excluded with reason | `SavingsServiceTest.Exclusions#excludesModelsBelowTheTierUsed` |
| Used models | V7 | All in catalog | Counted | `SavingsServiceTest.Repricing#*` |
| | V8 | One not in catalog | Its calls left out and listed in `unknownModelsUsed` | `SavingsServiceTest.Scope#callsOnModelsMissingFromTheCatalogAreLeftOut` |
| | B4 | No calls in range | Zero cost, 0% | `SavingsServiceTest.Scope#noUsageInRangeGivesZeroCostsAndPercent` |
| Pricing time | V9 | Alternative had a price at call time | That historic price | `SavingsServiceTest.Repricing#usesTheAlternativesPriceInEffectAtEachCall` |
| | V10 | Alternative did not exist yet | Current price; counted in `requestsPricedAtCurrentRate` | `SavingsServiceTest.Repricing#callsBeforeTheAlternativeExistedArePricedAtItsCurrentRate` |
| | V11 | Calls with cached input | Alternative's cached rate | `SavingsServiceTest.Repricing#repricingChargesCachedInputAtTheAlternativesCachedRate` |
| | V12 | Alternative is the model used | Zero savings, `currentlyUsed`, recorded latency | `SavingsServiceTest.Repricing#currentlyUsedModelShowsZeroSavingsAndRecordedLatency` |

### U13 Record collection copies

| ID | Partition | Expected | Tests |
|---|---|---|---|
| V1 | Caller changes its list after building a response | Response unchanged | `RecordCopiesTest.ResponseRecords#laterChangesToTheSourceListAreNotSeen` |
| V2 | Caller changes the returned list or map | `UnsupportedOperationException` | `RecordCopiesTest.ResponseRecords#returnedListIsUnmodifiable`, `RecordCopiesTest.ResponseRecords#mapsKeepInsertionOrderAndAreUnmodifiable` |
| V3 | Request list null / with null elements | Kept so validation can report them | `RecordCopiesTest.RequestRecords#*` |

---

## Part 2: Endpoints

Every endpoint except the catalog `GET`s requires `X-Client-Id`; its partitions are those of U1.
Malformed JSON, a missing required header or parameter, a wrong type, or an unknown enum value
always gives `400 malformed_request`; a field that breaks a validation rule gives
`400 validation_error` with one entry per field in `details`.

### E1 `POST /api/v1/usage` (Log Token Usage)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| Body | I1 | Missing required fields | `400 validation_error`, `details` lists fields | `API#logUsageRejectsUnknownModelAndInvalidPayload` |
| `provider` + `modelId` | V1 | In catalog, any case | `201` | `API#logUsagePricesAtRequestTimeAndIsIdempotent` (`"OpenAI"`) |
| | I2 | Not in catalog | `400` "not in the catalog" | `API#logUsageRejectsUnknownModelAndInvalidPayload` |
| `inputTokens` (`>= 0`) | B1 | `0` | `201` | `API.UsageBoundaries#numericFields` (`inputTokens = 0`) |
| | B2 | `-1` | `400` | `API.UsageBoundaries#numericFields` (`inputTokens = -1`) |
| `outputTokens` (`>= 0`) | B3 | `0` | `201` | `API.UsageBoundaries#numericFields` (`outputTokens = 0`), `API#logUsagePricesAtRequestTimeAndIsIdempotent` |
| | B4 | `-1` | `400` | `API.UsageBoundaries#numericFields` (`outputTokens = -1`) |
| `cachedInputTokens` | V2 | Absent | `201` | `API#logUsagePricesAtRequestTimeAndIsIdempotent` |
| | B5 | Equal to `inputTokens` | `201` | `API.UsageBoundaries#numericFields` (`cachedInputTokens = 100`) |
| | B6 | `inputTokens + 1` | `400` | `API.UsageBoundaries#numericFields` (`cachedInputTokens = 101`), `API#logUsageRejectsBlankClientAndInconsistentTokenCounts` |
| | B7 | `0` / `-1` | `201` / `400` | `API.UsageBoundaries#numericFields` (`cachedInputTokens = 0`, `= -1`) |
| `idempotencyKey` (1–200 chars) | V3 | New key | `201` | `API#logUsagePricesAtRequestTimeAndIsIdempotent` |
| | V4 | Same key, same call | `200`, `replayed=true`, same `recordId` | `API#logUsagePricesAtRequestTimeAndIsIdempotent` |
| | V9 | Same key, same call, `requestTimestamp` with nanoseconds | `200` replay after the database round trip, not `409` | `API#logUsageReplaysTimestampWithNanosecondsAfterDatabaseRoundTrip` |
| | V5 | Same key, other client | `201` | `API#logUsageRejectsReusedKeyForDifferentCallButScopesKeysPerClient` |
| | I3 | Same key, different call | `409 conflict` naming the key | `API#logUsageRejectsReusedKeyForDifferentCallButScopesKeysPerClient` |
| | B8 | 0 / 1 / 200 characters | `400` / `201` / `201` | `API.UsageBoundaries#stringLengths` (`idempotencyKey` 0, 1, 200) |
| | B9 | 201 characters | `400` | `API.UsageBoundaries#stringLengths` (`idempotencyKey` 201) |
| `requestTimestamp` | V6 | Past | Priced at that time | `API#logUsagePricesAtRequestTimeAndIsIdempotent` |
| | I4 | 1 hour ahead | `400` "future" | `API#logUsageRejectsBlankClientAndInconsistentTokenCounts` |
| `latencyMs` (`>= 0`) | B10 | `0` / `-1` | `201` / `400` | `API.UsageBoundaries#numericFields` (`latencyMs = 0`, `= -1`) |
| `status` | V7 | `SUCCESS` / `ERROR` | `201` | `API#metricsAggregateAndGroupUsage` |
| | I5 | Unknown value | `400 malformed_request` | `API.UsageBoundaries#unknownStatusIsMalformed` |
| `projectTag` (max 100) | V8 | Absent / set | `201` | `API#logUsagePricesAtRequestTimeAndIsIdempotent` / `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | B11 | 100 characters | `201` | `API.UsageBoundaries#stringLengths` (`projectTag` 100) |
| | B12 | 101 characters | `400` | `API.UsageBoundaries#stringLengths` (`projectTag` 101) |
| Header | I6 | Whitespace-only / absent | `400` | `API#logUsageRejectsBlankClientAndInconsistentTokenCounts` / `API#logUsageRejectsUnknownModelAndInvalidPayload` |
| | B13 | 255 / 256 characters | `201` / `400` | See U1 B1, B2 |
| `X-Client-Instance` header | V10 | Absent / set | `201`, call stored without / with the instance | `API#metricsTellApartSimultaneousInstancesOfTheSameClient` |
| | B14 | 101 characters | `400` | `API#usageRejectsAnInstanceNameOverTheLengthLimit` (see U1b) |

### E2 `GET /api/v1/usage/metrics` (Usage Metrics)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| `start`, `end` | V1 | Valid range | `200` with totals, series, groups, breakdown | `API#metricsAggregateAndGroupUsage` |
| | I1 | `start > end` | `400` "start must be before end" | `API#metricsRejectInvalidRangesAndParameters` |
| | B1 | `start == end` | `400` | `API.RangeBoundaries#metricsRejectStartEqualToEnd` |
| | I2 | `start` missing | `400 malformed_request` | `API#metricsRejectInvalidRangesAndParameters` |
| | I3 | Not an ISO-8601 instant | `400 malformed_request` | `API.RangeBoundaries#metricsRejectNonIsoInstants` |
| `end` exclusive | B2 | Call exactly at `end` / `end` 1 ms later | Not counted / counted | `API.RangeBoundaries#metricsEndIsExclusive` |
| `granularity` | V2 | Absent | `DAILY` | `API#metricsAggregateAndGroupUsage` (second query) |
| | V3 | `DAILY` | One point per day | `API#metricsAggregateAndGroupUsage` |
| | I4 | `YEARLY` | `400 malformed_request` | `API#metricsRejectInvalidRangesAndParameters` |
| `groupBy` | V4 | `PROVIDER` | Groups by provider | `API#metricsAggregateAndGroupUsage` |
| | I5 | Unknown value | `400 malformed_request` | `API.RangeBoundaries#metricsRejectUnknownGroupBy` |
| `project` | V5 | Set | Only that project | `API#metricsAggregateAndGroupUsage` |
| Header | I6 | Absent | `400` | `API#metricsRejectInvalidRangesAndParameters` |
| | I7 | Whitespace-only | `400` | `ClientHeaderEndpointsApiTest#blankIdIsRejectedOnEveryEndpoint` |
| | B3 | 255 / 256 characters | `200` / `400` | `ClientHeaderEndpointsApiTest#metricsAcceptIdAtLimitAndRejectIdOverLimit` |
| `instance` | V7 | Absent / one instance | All instances / only that instance | `API#metricsTellApartSimultaneousInstancesOfTheSameClient` |
| `groupBy` | V8 | `INSTANCE` | One row per instance plus `(no instance)` | `API#metricsTellApartSimultaneousInstancesOfTheSameClient` |
| Client isolation | V6 | Another client's calls in range | Not counted | `API.ClientIsolation#metricsCountOnlyTheCallersUsage` |

### E3 `POST /api/v1/recommendations` (Routing Recommendation)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| Body | V1 | Valid | `200` with recommendation, breakdown, weights | `API#recommendationUsesCatalogAndHistory` |
| `estimatedPromptTokens` | I1 | Missing | `400 validation_error` | `API#recommendationRejectsInvalidRequests` |
| | B1 | `0` | `200` | `API.RecommendationBoundaries#numericFields` (`estimatedPromptTokens = 0`) |
| | B2 | `-1` | `400` | `API.RecommendationBoundaries#numericFields` (`estimatedPromptTokens = -1`) |
| `minCapabilityTier` (1–5) | B3 | `0` | `400` | `API.RecommendationBoundaries#numericFields` (`minCapabilityTier = 0`) |
| | B4 | `1` | `200` | `API.RecommendationBoundaries#numericFields` (`minCapabilityTier = 1`) |
| | V2 | `2` | `200` | `API#recommendationUsesCatalogAndHistory` |
| | B5 | `5` | `200` | `API.RecommendationBoundaries#numericFields` (`minCapabilityTier = 5`) |
| | B6 | `6` | `400` | `API.RecommendationBoundaries#numericFields` (`minCapabilityTier = 6`); `9`: `API#recommendationRejectsInvalidRequests` |
| `expectedOutputTokens`, `minContextWindow`, `maxLatencyMs` (`>= 0`) | B7 | `0` / `-1` | `200` / `400` | `API.RecommendationBoundaries#numericFields` (one row per field and value) |
| `optimizeFor` | I2 | Unknown value | `400 malformed_request` | `API#recommendationRejectsInvalidRequests` |
| `taskComplexity` | I3 | Unknown value | `400 malformed_request` | `API.RecommendationBoundaries#unknownTaskComplexityIsMalformed` |
| `X-Client-Id` | I4 | Whitespace-only | `400` | `ClientHeaderEndpointsApiTest#blankIdIsRejectedOnEveryEndpoint` |
| | B8 | 255 / 256 characters | `200` / `400` | `ClientHeaderEndpointsApiTest#recommendationsAcceptIdAtLimitAndRejectIdOverLimit` |

### E4 `/api/v1/budgets` (Budget Rules)

| Endpoint / input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| `POST` valid rule | V1 | `CLIENT` / `PROVIDER` / `PROJECT` | `201`, `status=created` | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner`, `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| `POST` scope rules | I1 | `CLIENT` with `scopeValue`; `PROJECT` without | `400` | `API#budgetRulesRejectInvalidScopesThresholdsAndCallbacks` |
| | I2 | Unknown `scope` (`TEAM`) | `400 malformed_request` | `API#budgetRulesRejectInvalidScopesThresholdsAndCallbacks` |
| `callbackUrl` | I3 | `ftp://` | `400` | `API#budgetRulesRejectInvalidScopesThresholdsAndCallbacks` |
| `limitAmount` (`> 0`) | B1 | `0` | `400` | `API.BudgetBoundaries#limitAmountMustBePositive` (`0`) |
| | B2 | `0.01` | `201` | `API.BudgetBoundaries#limitAmountMustBePositive` (`0.01`) |
| | B3 | `-1` | `400` | `API.BudgetBoundaries#limitAmountMustBePositive` (`-1`) |
| `thresholds` (non-empty, each 1–1000) | I4 | Empty list | `400`, `details` names `thresholds` | `API.BudgetBoundaries#emptyThresholdsAreRejectedOnTheirOwn` |
| | B4 | `0` | `400` | `API.BudgetBoundaries#thresholdRange` (`0`) |
| | B5 | `1` | `201` | `API.BudgetBoundaries#thresholdRange` (`1`) |
| | B6 | `1000` | `201` | `API.BudgetBoundaries#thresholdRange` (`1000`) |
| | B7 | `1001` | `400` | `API.BudgetBoundaries#thresholdRange` (`1001`) |
| `period` | I5 | Unknown value | `400 malformed_request` | `API.BudgetBoundaries#unknownPeriodIsMalformed` |
| `GET` list | V2 | Own rules / another client | `200` own rules / `200 []` | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner` |
| `GET /{id}` | V3 | Own rule | `200` with spend, percent, crossed thresholds | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | I6 | Another client's / deleted rule | `404` | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | I7 | Not a UUID | `400 malformed_request` | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner` |
| `PUT /{id}` | V4 | Own rule | `200`, `status=updated`, fields replaced | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner` |
| | I8 | Another client's / unknown ID | `404` | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner` |
| `DELETE /{id}` | V5 | Own rule | `204`, then `GET` gives `404` | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | I9 | Another client's rule | `404`, rule kept | `API.BudgetBoundaries#anotherClientCannotDeleteTheRule` |
| Alerts through `POST /usage` | V6 | Crossing 50% | `alertTriggered`, one webhook | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | V7 | Further spend, no new threshold | No new alert or webhook | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| | V8 | Spend on another project | Rule not listed | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |

### E5 `/api/v1/catalog` (Model Catalog)

| Endpoint / input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| `POST` caller | V1 | Admin | `201`, next version | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` |
| | I1 | Non-admin | `403` | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` |
| `POST` prices (`>= 0`) | I2 | `inputPricePerMillion = -1` | `400 validation_error` | `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| | B1 | `0` / `-0.01`, input and output price | `201` (free model) / `400` | `API.CatalogBoundaries#numericFields` (one row per field and value) |
| `contextWindow` (`>= 1`) | B2 | `0` | `400` | `API.CatalogBoundaries#numericFields` (`contextWindow = 0`) |
| | B3 | `1` | `201` | `API.CatalogBoundaries#numericFields` (`contextWindow = 1`) |
| `capabilityTier` (1–5) | B4 | `0` | `400` | `API.CatalogBoundaries#numericFields` (`capabilityTier = 0`) |
| | B5 | `1` / `5` | `201` | `API.CatalogBoundaries#numericFields` (`capabilityTier = 1`, `= 5`) |
| | B6 | `6` | `400` | `API.CatalogBoundaries#numericFields` (`capabilityTier = 6`) |
| `effectiveDate` | V2 | Past / future | Active now / stored but not active | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` / `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| `GET` | V3 | — | Active version of each model | `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| `GET /{provider}/{modelId}` | V4 / I3 | Known / unknown | `200` active version / `404` | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` / `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| `GET …/history` | V5 / I4 | Known / unknown | `200` every version, oldest first / `404` | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` / `API#catalogListsActiveVersionsAndRejectsUnknownOrInvalidModels` |
| `retiredAt` | V6 | Past | `201`; left out of `GET`, still returned by `GET /{provider}/{modelId}` and usable for pricing | `API#retiredModelIsPricedButNeverSuggested` |
| `X-Client-Id` on writes | I5 | Whitespace-only | `400` (not `403`) | `ClientHeaderEndpointsApiTest#blankIdIsRejectedOnEveryEndpoint` |
| | B7 | 256 characters | `400` (not `403`) | `ClientHeaderEndpointsApiTest#catalogWriteRejectsIdOverLimitInsteadOfForbidding` |

### E6 `POST /api/v1/savings/analysis` (Cost Savings)

| Input | ID | Partition | Expected | Tests |
|---|---|---|---|---|
| Body | V1 | Valid, with alternatives | `200`: actual cost, alternatives cheapest first, exclusions | `API#savingsRepricesUsageUnderAlternatives` |
| `start`, `end` | I1 | `start > end` | `400` | `API#savingsRejectInvalidRanges` |
| | I2 | `end` missing | `400 validation_error` | `API#savingsRejectInvalidRanges` |
| | B1 | `start == end` | `400` | `API.RangeBoundaries#savingsRejectStartEqualToEnd` |
| `alternatives[]` | I3 | Entry missing `modelId` | `400 validation_error` | `API#savingsRejectInvalidRanges` |
| | V2 | Lower tier / too-small window | Listed in `excluded` | `API#savingsRepricesUsageUnderAlternatives` |
| | V3 | Absent | Every active model compared; retired models left out | `API.RangeBoundaries#savingsWithoutAlternativesComparesEveryActiveModel`, `API#retiredModelIsPricedButNeverSuggested` |
| | V4 | Names a retired model | Listed in `excluded` with reason `retired` | `API#retiredModelIsPricedButNeverSuggested` |
| `X-Client-Id` | I4 | Whitespace-only | `400` | `ClientHeaderEndpointsApiTest#blankIdIsRejectedOnEveryEndpoint` |
| | B2 | 255 / 256 characters | `200` / `400` | `ClientHeaderEndpointsApiTest#savingsAcceptIdAtLimitAndRejectIdOverLimit` |

---

## Multiple clients and persisted data

These API tests check that one client's data is never visible to or changed by another, and that
what one request stores is what later requests read:

| What | Tests |
|---|---|
| Idempotency keys are scoped per client | `API#logUsageRejectsReusedKeyForDifferentCallButScopesKeysPerClient` |
| Budget rules are private: other clients get `404` on read and update, and an empty list | `API#budgetRulesCanBeListedAndUpdatedOnlyByTheirOwner`, `API#budgetThresholdAlertsFireOnceAndRulesAreManageable` |
| Only admin clients write the shared catalog; everyone reads it | `API#catalogKeepsPriceHistoryAndOnlyAdminsWrite` |
| Stored usage drives later budget, metrics and savings results | `API#budgetThresholdAlertsFireOnceAndRulesAreManageable`, `API#metricsAggregateAndGroupUsage`, `API#savingsRepricesUsageUnderAlternatives` |
| Stored price history is used when pricing later reports | `API#logUsagePricesAtRequestTimeAndIsIdempotent` |
| Metrics and savings exclude other clients' usage | `API.ClientIsolation#metricsCountOnlyTheCallersUsage`, `API.ClientIsolation#savingsAnalyzeOnlyTheCallersUsage` |

---

## Findings

Bugs found by the boundary tests above, or by other tests that target a partition listed here.

| ID | Found by | Bug | Status |
|---|---|---|---|
| F1 | `API.UsageBoundaries#clientIdOver255CharactersIsRejected` (U1 B2) | An `X-Client-Id` over 255 characters is stored in a 255-character `client_id` column without a length check. The database rejects the insert and the service answers `409 Concurrent write conflict; retry the request` on `POST /usage` and `POST /budgets`, so the client retries forever instead of getting `400`. | Fixed in #17, which caps the header at 255 characters and returns `400` on every endpoint that takes it (extended to all endpoints in #19). The test is now enabled as the regression test. |
| F2 | The repository contract tests in #12, which run on H2 and PostgreSQL (U2 V16) | Both databases keep only microseconds, so an identical retry whose `requestTimestamp` had nanoseconds no longer matched the stored record and got `409` instead of a replay. | Fixed in #14. Regression tests: U2 V16, E1 V9. |
