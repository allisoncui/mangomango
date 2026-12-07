# Manual service/client E2E checklist

This smoke test verifies the running ledger API and the separately built usage CLI together. It
uses the default in-memory H2 database and the illustrative sample catalog; it does not call an AI
provider or require credentials.

## Prerequisites

- Java 21 or newer and Maven
- PowerShell (the commands below use `Invoke-WebRequest`)

## Run the check

1. In terminal 1, from the repository root, start the service:

   ```powershell
   mvn spring-boot:run
   ```

   Wait for Spring Boot to report that the application has started. The default profile uses
   in-memory H2 and seeds `openai/gpt-4o`.

2. In terminal 2, from the repository root, set a client, project, UTC month, request timestamp and
   unique idempotency key:

   ```powershell
   $clientId = 'e2e-demo'
   $project = 'e2e-checklist'
   $month = [DateTime]::UtcNow.ToString('yyyy-MM')
   $timestamp = [DateTime]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'")
   $idempotencyKey = 'e2e-' + [guid]::NewGuid().ToString()
   $headers = @{ 'X-Client-Id' = $clientId }
   $body = @{
     provider = 'openai'
     modelId = 'gpt-4o'
     inputTokens = 10000
     cachedInputTokens = 4000
     outputTokens = 2000
     idempotencyKey = $idempotencyKey
     requestTimestamp = $timestamp
     latencyMs = 850
     status = 'SUCCESS'
     projectTag = $project
   } | ConvertTo-Json
   ```

3. Submit the usage report and confirm it is created:

   ```powershell
   $created = Invoke-WebRequest -Method Post `
     -Uri 'http://localhost:8080/api/v1/usage' `
     -Headers $headers -ContentType 'application/json' -Body $body -UseBasicParsing
   $createdData = $created.Content | ConvertFrom-Json
   $created.StatusCode
   $createdData
   ```

   Expect HTTP `201`, `replayed: false`, `pricingVersion: 1` and a cost equivalent to `$0.04`. The cost
   uses the seeded illustrative rates: 6,000 uncached input tokens, 4,000 cached input tokens and
   2,000 output tokens.

4. Repeat the exact request with the same body and confirm idempotent replay:

   ```powershell
   $replay = Invoke-WebRequest -Method Post `
     -Uri 'http://localhost:8080/api/v1/usage' `
     -Headers $headers -ContentType 'application/json' -Body $body -UseBasicParsing
   $replayData = $replay.Content | ConvertFrom-Json
   $replay.StatusCode
   $replayData
   if ($replay.StatusCode -ne 200 -or -not $replayData.replayed `
       -or $replayData.recordId -ne $createdData.recordId) {
     throw 'The retry did not replay the original usage record.'
   }
   ```

   Expect HTTP `200`, `replayed: true` and the same `recordId` as the first response.

5. Build and run the usage CLI against the same service and filter:

   ```powershell
   Push-Location .\clients\usage-cli
   try {
     mvn -B verify
     if ($LASTEXITCODE -ne 0) { throw 'The usage CLI build or tests failed.' }
     java -jar .\target\usage-cli.jar --client-id $clientId --month $month --project $project
     if ($LASTEXITCODE -ne 0) { throw 'The usage CLI request failed.' }
   } finally {
     Pop-Location
   }
   ```

   Expect one request, `10,000` input tokens (`4,000` cached), `2,000` output tokens, `12,000`
   total tokens, `$0.0400` total cost, and `openai/gpt-4o` in the cost-by-model section. The retry
   must not increase the request count.

   After cost by model, expect a `Budgets` section (`no budget rules set for this client` unless
   you created one) and a `Savings opportunities` section with `requests     1` and
   `actual cost  $0.0400`. Neither section may say `unavailable`.

6. **Two simultaneous instances of one client.** Still under the same `$clientId`, report one
   call from each of two instances, then a third with no instance header. Use a fresh
   `idempotencyKey` for each and the same `$month`:

   ```powershell
   # Instance A
   Invoke-WebRequest -Uri "http://localhost:8080/api/v1/usage" -Method POST `
     -Headers @{ "X-Client-Id" = $clientId; "X-Client-Instance" = "laptop-A#101" } `
     -ContentType "application/json" -Body $bodyA
   # Instance B
   Invoke-WebRequest -Uri "http://localhost:8080/api/v1/usage" -Method POST `
     -Headers @{ "X-Client-Id" = $clientId; "X-Client-Instance" = "laptop-B#202" } `
     -ContentType "application/json" -Body $bodyB
   # No instance header
   Invoke-WebRequest -Uri "http://localhost:8080/api/v1/usage" -Method POST `
     -Headers @{ "X-Client-Id" = $clientId } `
     -ContentType "application/json" -Body $bodyC
   ```

   Then check each view. Expected outcomes:

   | Command | Expect |
   |---|---|
   | `--client-id $clientId --month $month` | all three calls counted, `instance (all)` in the header |
   | `--client-id $clientId --month $month --instance laptop-A#101` | only instance A's call, `instance laptop-A#101` in the header |
   | `--client-id $clientId --month $month --instance never-ran` | zero requests, no error |
   | `GET /api/v1/usage/metrics?...&groupBy=INSTANCE` | three groups: `laptop-A#101`, `laptop-B#202`, `(no instance)` |

   To run this from two real machines against the private Cloud Run deployment
   (`https://mangomango-ledger-421064442050.us-east1.run.app`), start the authenticated proxy on
   each machine because `usage-cli` does not send `Authorization` headers directly:

   ```bash
   gcloud run services proxy mangomango-ledger --project mangomango-516720 --region us-east1 --port 8080
   ```

   Keep both `Invoke-WebRequest` and `usage-cli --base-url http://localhost:8080` pointed at the
   local proxy, and run the two reports at the same time; the totals must match the single-machine
   run above.

7. **Instance name length.** Repeat step 6's first request with a 101-character instance name.
   Expect `400` and a message naming `X-Client-Instance`. A 100-character name must be accepted.

8. Stop the service in terminal 1 with `Ctrl+C`. H2 data is in memory and is discarded when the
   service stops.

## Troubleshooting

- If the CLI reports that it cannot reach the service, check that terminal 1 is still running and
  that the API is listening on port `8080`.
- If the report has no usage, use the same `$clientId`, `$project` and `$month` in both requests
  and the CLI command. The request timestamp and month are generated in UTC.
- If usage creation returns `400` for an unknown model, confirm the service is using its default
  profile with `ledger.seed-catalog: true`; use `openai/gpt-4o` for this check.
- With the optional PostgreSQL profile, data persists between runs. Use a fresh idempotency key
  and do not expect an empty database.
