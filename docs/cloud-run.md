<!-- Generated using GitHub Copilot. -->
# Deploy the ledger privately to Cloud Run

This guide prepares a demo deployment using Cloud Run, Cloud SQL for PostgreSQL, Artifact
Registry and Secret Manager. Follow the steps after this configuration PR has been reviewed and
merged and you have checked the expected charges.

## Important security and cost notes

- Keep the service private with Cloud Run IAM. The application treats `X-Client-Id` as identity,
  not authentication; a publicly invokable service would let anonymous callers claim the default
  `admin` client and write catalog prices. Grant `roles/run.invoker` (and `roles/run.viewer` for
  `gcloud run services proxy`) only to intended team members.
- The sample catalog prices are illustrative, not authoritative. This guide enables catalog
  seeding to make a demo usable; do not treat its prices as current provider pricing.
- Cloud SQL can incur charges while Cloud Run scales to zero. Review current regional pricing and
  instance lifecycle costs before creating resources. A budget alert is not a spending cap.
- Never commit database passwords, service-account keys, or other credentials. Use the Cloud Run
  runtime service account and Secret Manager; do not create or download a service-account key.

## Prerequisites

- A Google Cloud project with billing enabled and the Google Cloud CLI installed and authenticated.
- APIs enabled for Cloud Run, Artifact Registry, Cloud Build, Cloud SQL Admin and Secret Manager.
- A Docker repository in Artifact Registry, in the same region as the Cloud Run service.
- A PostgreSQL Cloud SQL instance and a database named `ledger`. Prefer the same region as Cloud
  Run. For this connector configuration, the instance must have a public IP; the connector
  provides encrypted connections and IAM-authorized access to the instance. PostgreSQL still
  authenticates its database user with the password stored in Secret Manager. The `ledger_app`
  user must own the database or have permission to create and update its schema because the
  application currently uses Hibernate schema update.
- A database user and password stored as a Secret Manager secret named `ledger_db_password`.
- A random admin client ID stored as a Secret Manager secret named `ledger-admin-client-id`.
- A user-managed Cloud Run service account with `roles/cloudsql.client` and access to read only the
  `ledger_db_password` and `ledger-admin-client-id` secrets
  (`roles/secretmanager.secretAccessor`).

Use the smallest instance configuration suitable for the demo and check current pricing first.
The [Cloud SQL Java Connector](https://cloud.google.com/sql/docs/postgres/connect-connectors)
requires no service-account key file; it uses Application Default Credentials from the Cloud Run
service identity.

## Build and deploy

Run these commands in PowerShell from the repository root. Replace the example project, region and
resource names with yours. First check current prices, then create the Cloud SQL instance, its
`ledger` database and `ledger_app` user in the Google Cloud console. In Secret Manager, create
`ledger_db_password` with the database password and `ledger-admin-client-id` with a randomly
generated URL-safe value (at least 32 characters, without commas). Share the admin client ID only
with catalog administrators; do not put either secret in the repository or paste values into
commands.

```powershell
$ProjectId = 'YOUR_PROJECT_ID'
$Region = 'us-east1'
$Repository = 'mango-images'
$Service = 'mangomango-ledger'
$InstanceName = 'mango-ledger-db'
$Database = 'ledger'
$DbUser = 'ledger_app'
$ServiceAccount = "mangomango-runtime@${ProjectId}.iam.gserviceaccount.com"
$InstanceConnectionName = "$ProjectId`:$Region`:$InstanceName"
$Image = "$Region-docker.pkg.dev/$ProjectId/$Repository/$Service`:demo"
```

Create the Artifact Registry repository and runtime service account if they do not already exist:

```powershell
gcloud artifacts repositories create $Repository `
  --project $ProjectId --location $Region --repository-format docker
gcloud iam service-accounts create mangomango-runtime --project $ProjectId
```

Grant the runtime service account only the permissions it needs:

```powershell
$RuntimeMember = "serviceAccount:$ServiceAccount"
gcloud projects add-iam-policy-binding $ProjectId `
  --member $RuntimeMember --role roles/cloudsql.client
gcloud secrets add-iam-policy-binding ledger_db_password `
  --project $ProjectId --member $RuntimeMember --role roles/secretmanager.secretAccessor
gcloud secrets add-iam-policy-binding ledger-admin-client-id `
  --project $ProjectId --member $RuntimeMember --role roles/secretmanager.secretAccessor
```

Also ensure that the Cloud Build service account used by your project has
`roles/artifactregistry.writer` on the Artifact Registry repository.

Build and push the container with Cloud Build:

```powershell
gcloud builds submit --project $ProjectId --tag $Image
if ($LASTEXITCODE -ne 0) { throw 'Container build or push failed.' }
```

Deploy with PostgreSQL and the Cloud SQL Java Connector:

```powershell
$DatabaseUrl = "jdbc:postgresql:///${Database}?cloudSqlInstance=${InstanceConnectionName}&socketFactory=com.google.cloud.sql.postgres.SocketFactory&cloudSqlRefreshStrategy=lazy&ipTypes=PUBLIC"
$Environment = "SPRING_PROFILES_ACTIVE=postgres,DB_URL=$DatabaseUrl,DB_USER=$DbUser,LEDGER_SEED_CATALOG=true"

gcloud run deploy $Service `
  --project $ProjectId `
  --region $Region `
  --image $Image `
  --service-account $ServiceAccount `
  --set-env-vars $Environment `
  --set-secrets 'DB_PASSWORD=ledger_db_password:latest,LEDGER_ADMIN_CLIENTS=ledger-admin-client-id:latest' `
  --min 0 `
  --max 1 `
  --memory 512Mi `
  --cpu 1 `
  --no-allow-unauthenticated
if ($LASTEXITCODE -ne 0) { throw 'Cloud Run deployment failed.' }
```

After deploying, grant `roles/run.invoker` and `roles/run.viewer` (needed by
`gcloud run services proxy` for `run.services.get`) on this service only to the team members and
mentor who need to call it. Replace the example email with the mentor's Google account:

```powershell
$MentorInvoker = 'user:MENTOR_EMAIL'
gcloud run services add-iam-policy-binding $Service `
  --project $ProjectId --region $Region --member $MentorInvoker --role roles/run.invoker
gcloud run services add-iam-policy-binding $Service `
  --project $ProjectId --region $Region --member $MentorInvoker --role roles/run.viewer
```

The runtime service account also needs `roles/cloudsql.client` and secret access as described
above. Do not grant broad project roles such as Owner or Editor to the runtime account. The admin
client ID is an additional application-level gate for catalog writes, not a replacement for Cloud
Run IAM; callers still must be trusted because `X-Client-Id` is not a general authentication
mechanism.

## Test through the authenticated local proxy

In a separate PowerShell terminal, proxy the private service to localhost:

```powershell
$ProjectId = 'mangomango-516720'
$Region = 'us-east1'
$Service = 'mangomango-ledger'
gcloud run services proxy $Service --project $ProjectId --region $Region --port 8080
```

The proxy attaches the active `gcloud` account's identity token to requests. With the proxy
running, point the usage CLI or API requests at `http://localhost:8080`; keep the service IAM
private. Stop the proxy with `Ctrl+C` when done.

### macOS and Linux (Bash)

Use the same project ID, region and service name as above:

```bash
PROJECT_ID='mangomango-516720'
REGION='us-east1'
SERVICE='mangomango-ledger'
MENTOR_EMAIL='MENTOR_EMAIL'
gcloud run services add-iam-policy-binding "$SERVICE" \
  --project "$PROJECT_ID" --region "$REGION" \
  --member="user:$MENTOR_EMAIL" --role=roles/run.invoker
gcloud run services add-iam-policy-binding "$SERVICE" \
  --project "$PROJECT_ID" --region "$REGION" \
  --member="user:$MENTOR_EMAIL" --role=roles/run.viewer
gcloud run services proxy "$SERVICE" --project "$PROJECT_ID" --region "$REGION" --port 8080
```

In another terminal, with the usage CLI built (`cd clients/usage-cli && mvn -B verify`):

```bash
java -jar clients/usage-cli/target/usage-cli.jar \
  --client-id demo --base-url http://localhost:8080
```

The CLI has a 20-second HTTP timeout. Before a demo, make a request through the proxy to warm a
scale-to-zero service, then retry if the first request timed out while the instance started. For a
more predictable demo, temporarily set the service's minimum instances to `1`, then return it to
`0` afterwards; a warm instance can incur additional charges.

Once deployed, record the non-secret project ID, region, service name and service URL in the
deployment status section of the repository README. Do not add database credentials or the admin
client ID there.

## Configuration details

- The existing `postgres` Spring profile reads `DB_URL`, `DB_USER` and `DB_PASSWORD`; the deploy
  command supplies these without changing local H2 defaults.
- The JDBC URL uses the PostgreSQL Cloud SQL Socket Factory with lazy certificate refresh, which
  avoids scheduled refresh work on a scale-to-zero service.
- Cloud Run is capped at one instance and scales to zero when idle. Cloud SQL charges are separate
  and depend on the instance and its lifecycle.
- The demo uses Hibernate schema update and sample catalog seeding. Review both before using this
  setup for anything beyond a class demonstration.
