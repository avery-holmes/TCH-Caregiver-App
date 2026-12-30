# PostgreSQL account and shared-caregiver foundation

The [hosted identity/uncertain-review guide](../docs/HOSTED-IDENTITY-UNCERTAIN-RECOVERY.md) adds only an offline metadata-role proposal and disposable review records. Normal Maven verify includes twelve session-interruption, ownership and quarantine cases. No live credential loader, feeding implementation, action dispatcher or recovery retry is installed.

The [native SDK/durable-attempt guide](../docs/NATIVE-SDK-DURABLE-ATTEMPTS.md) covers test-only HTTPS conformance, explicit fictional identity and append-only metadata in disposable PostgreSQL. Neither the native client nor proposal SQL enters the runtime archive. No hosted reader, dispatcher or automatic recovery retry is activated.

Existing Spring Boot 3.5.16 / Java 21 / JdbcTemplate service, port 8090. Synthetic information only. No feeding controller/service/repository/DTO or feeding table is implemented here; Avery owns that Java assignment and migration V3.

## Prerequisites

Java 21 and Docker Engine with Compose (for example Docker Desktop with Linux containers). Maven Wrapper downloads and verifies its pinned Maven distribution. Maven Central and Docker Hub are needed for first-time dependencies/images. PostgreSQL 17.12 is pinned for Compose and integration tests; review patches deliberately against the [PostgreSQL version policy](https://www.postgresql.org/support/versioning/).

Docker/PostgreSQL was not installed on the development computer at the initial checkpoint. Install/configure a supported runtime before expecting database commands to work. No H2 fallback is provided.

### Windows alternative without Docker for local development

The isolated worktree has a verified PostgreSQL 17.12 portable runtime under `.tools/postgres-runtime/pgsql`. The [official EDB archive page](https://www.enterprisedb.com/download-postgresql-binaries) links `postgresql-17.12-2-windows-x64-binaries.zip`; its published SHA-256 is `520c8c6f19abb3b31fa83ec5e486e2f769eedd7593d94e60a7cda8a5bfb4df91`. Binaries/data are ignored and not committed. On another Windows checkout, download that official archive, verify this checksum before execution, and extract its `pgsql/bin`, `pgsql/lib` and `pgsql/share` directories under `.tools/postgres-runtime/` (the full archive is also compatible but larger).

From the repository root, with Java 21 configured:

```powershell
.\scripts\run-local-postgres.ps1
.\scripts\run-server.ps1
```

The first helper initializes a separate synthetic PostgreSQL database on loopback port 5433. It generates a local-only password protected by Windows DPAPI in ignored `.tools/postgres-local-password.xml`, and sets TCH_DATABASE_* for the current PowerShell process. It never changes system services/PATH or opens/deletes the old H2 files. Run it again in any new server terminal to configure that process's environment. Stop only this instance with `.\scripts\run-local-postgres.ps1 -Task stop`; data remains intact. Local `tch_local` is a development administrator, not the proposed hosted runtime role. Do not use both Compose and the portable instance on port 5433 simultaneously.

The portable runtime is for development/browser checks. Automated Java integration tests still use isolated Testcontainers PostgreSQL and require Docker (or run in CI); they never truncate this portable database.

To run alongside the untouched original service/preview, use this worktree's portable helper, then set `$env:SERVER_PORT='8091'` and `$env:TCH_ALLOWED_ORIGIN='http://127.0.0.1:8084'` before starting the server. In the app terminal set `$env:EXPO_PUBLIC_BETA_API_URL='http://127.0.0.1:8091'` and run `npm run web -- --port 8084 --host localhost`. Open `http://127.0.0.1:8084/`. This distinct loopback hostname also separates browser cookies from the original localhost preview. These are local synthetic addresses, not phone endpoints.

## Start locally on Windows

From the repository root in PowerShell:

```powershell
$env:TCH_DATABASE_URL = 'jdbc:postgresql://localhost:5433/tch_synthetic'
$env:TCH_DATABASE_USERNAME = 'tch_local'
$taskPassword = Read-Host 'Local synthetic PostgreSQL password' -AsSecureString
$env:TCH_DATABASE_PASSWORD = [System.Net.NetworkCredential]::new('', $taskPassword).Password
docker compose -f server/compose.yaml up -d --wait
.\scripts\run-server.ps1
```

Keep the password in your local environment/secret manager; do not paste it into chat, logs or GitHub. A fresh Compose volume initializes `tch_synthetic` with user `tch_local`. Changing the environment password does not rotate an existing volume's database password. The app and Compose must use matching credentials. The database port is loopback-only 5433; the service binds loopback-only 8090. Neither is a phone/public endpoint.

In another terminal:

```powershell
npm ci
npm run web -- --port 8083
```

Open `http://localhost:8083/`, choose **Caregiver account preview**, and use fictional accounts. The explicit browser origin is localhost, not 127.0.0.1. The API defaults to `http://localhost:8090`; `EXPO_PUBLIC_BETA_API_URL` is public client configuration, never a place for secrets.

On macOS/Linux, from the repository root:

```sh
export TCH_DATABASE_URL='jdbc:postgresql://localhost:5433/tch_synthetic'
export TCH_DATABASE_USERNAME='tch_local'
read -r -s -p 'Local synthetic PostgreSQL password: ' TCH_DATABASE_PASSWORD
export TCH_DATABASE_PASSWORD
docker compose -f server/compose.yaml up -d --wait
cd server
bash ./mvnw -B -ntp spring-boot:run
```

Stop the database without deleting its volume:

```powershell
docker compose -f server/compose.yaml stop
```

Do not delete a volume or the old `server/.data/` directory as a routine start/stop step.

## Migrations and old H2 data

Flyway is the only schema initializer. V1 creates accounts/profiles with UUIDs, TIMESTAMPTZ and BYTEA photos. V2 creates memberships/invitations and backfills owners for profiles already in a PostgreSQL V1 database. V3 belongs to Avery's feeding implementation and does not exist in this change.

Fresh PostgreSQL starts empty. **Old synthetic H2 files are preserved, never opened/imported/migrated automatically.** They remain ignored under `server/.data/` in the original checkout. Their accounts will not appear in PostgreSQL. Any later export/import requires a separate explicit plan.

Flyway clean and automatic baselining are disabled. Do not edit an applied migration to change a deployed schema; coordinate a new migration version. Do not use H2 compatibility mode, schema auto-create or a developer/hosted database as the test database.

PostgreSQL JDBC accepts OffsetDateTime for TIMESTAMPTZ writes; account/profile timestamps use UTC offsets explicitly. Photo storage uses BYTEA rather than PostgreSQL large-object OIDs.

## Run tests

With Docker running, from the repository root:

```powershell
.\scripts\run-server.ps1 -Task test
```

Or from `server/` with Java 21 configured:

```powershell
.\mvnw.cmd -B -ntp verify
```

On macOS/Linux use `bash ./mvnw -B -ntp verify`. Testcontainers starts a disposable PostgreSQL instance on an allocated port; no TCH_DATABASE_* settings or Compose database are used for integration tests. Missing Docker is a test failure, not a silent skip. The JVM's container is cleaned up by Testcontainers; tests truncate only this disposable database. CI runs these same PostgreSQL tests.

To run only photo sanitization/throttle unit tests when Docker is unavailable (this does **not** verify persistence or sharing):

```powershell
.\mvnw.cmd -B -ntp '-Dtest=PhotoAndThrottleTest' test
```

Tests cover existing authentication/CSRF/private access, PostgreSQL migration/backfill/photo/timestamp compatibility, shared roles, expired/replayed/wrong-recipient/replaced/revoked tokens, access revocation in an existing session, concurrent token acceptance, and last-owner protection. No feeding tests are supplied on Avery's behalf.

The [automated testing strategy](../docs/TESTING-STRATEGY.md) describes the independent Codex testing track: parameterized sharing authorization, database-observed races, partial-write rollback, real HTTP cookie/CSRF lifecycle and a synthetic pg_dump/pg_restore drill. V1→V2 tests explicitly target V2; a separate test-only V900 probe proves that future migrations can be discovered without being applied. No feeding implementation or V3 is supplied. New feeding API/database tests will follow review of Avery's committed feature.

## Sharing and authorization

Each account signs in independently. One child forms one care circle. Membership is checked server-side for profile, photo and sharing requests:

| Role | Read profile/photo/members | Edit profile/photo | Invite/revoke/change roles | Future event contribution |
| --- | --- | --- | --- | --- |
| OWNER | Yes | Yes | Yes | Eligible; feeding API not implemented |
| CONTRIBUTOR | Yes | No | No | Eligible; feeding API not implemented |
| VIEWER | Yes | No | No | No |

The one-originally-owned-child limit remains. An account may navigate children shared with it. Original `owner_id` is creation metadata; active membership grants access. Mutations lock the child row to serialize membership changes and prevent removing/demoting the last owner. The server derives the actor from the Spring principal; it never trusts client-supplied author/owner roles.

Owners invite an **already registered account** as CONTRIBUTOR or VIEWER. A 256-bit random token is returned once, hashed with SHA-256 at rest, expires in 24 hours and is accepted once by that recipient's immutable account ID. A replacement invitation revokes older pending tokens. Removing/demoting an owner invalidates their pending issued tokens. Tokens are not put in URL query strings, lists or logs. For synthetic local testing, deliver tokens manually only after confirming the intended test account; no email service is implemented.

Recipient account binding does **not** prove email ownership. Verified identity/email, recovery, audit/lifecycle, durable/shared sessions, abuse controls and a privacy/security review remain release gates before real information. Profile/photo reads reflect permissions on subsequent server requests; previously displayed bytes cannot be retroactively recalled from a device.

## Sessions and hosting boundary

The [credential/readiness guide](../docs/CREDENTIAL-BOOTSTRAP-READINESS.md) describes the next prepared pieces: disabled credential-slot bindings, rotation/rollback tests, explicitly enabled `/internal/ready`, and real pgJDBC certificate/hostname checks. Normal mode retains authenticated private routes and readiness stays off. No bootstrap/secret activation runs against a developer or hosted database.

The [activation/HTTPS follow-up](../docs/CREDENTIAL-ACTIVATION-HTTPS.md) adds a test-only atomic password/LOGIN rehearsal and pins the public us-east-1 RDS roots at `/app/rds-ca.pem` in the image, with offline integrity/validity and read-only packaging checks. There is no operational secret loader, hosted profile, live RDS verification or deployment. Verify public trust from the repository root with `node --test infra/aws/verify-trust.test.mjs` and `node infra/aws/verify-trust.mjs`; builds do not download new trust automatically.

The [version-pinned recovery guide](../docs/VERSION-PINNED-CREDENTIAL-RECOVERY.md) describes test-only request metadata, a durable disposable journal and retry/review decisions. Normal Maven verify includes the planner/PostgreSQL cases. No recovery command, cloud client, operational schema or feeding migration is installed in the application.

The [coordinator/evidence follow-up](../docs/COORDINATOR-OWNERSHIP-EVIDENCE.md) prepares DB-timed ownership claims and read-only fresh-login evidence in the same isolated test harness. It does not activate a hosted coordinator or execute secret changes. Normal Maven verify runs the new unit/database tests; the runtime archive excludes these helpers.

The [provider deadline/metadata guide](../docs/PROVIDER-DEADLINES-METADATA.md) adds bounded collection waits, cancellation and typed read-only metadata contracts. It uses no AWS SDK/account and requests no secret values. These remain test-only preparation; cancellation is cooperative and no external credential action is executed.

The [pagination/local transport guide](../docs/PAGINATION-TRANSPORT-CONFORMANCE.md) adds three-page/200-version limits and a literal-loopback-only HTTP conformance harness. Normal Maven tests exercise native header/body waiting and cancellation, plus a PostgreSQL composition case. The harness supports only that local projection protocol; all helpers remain outside the app archive.

The [read-only provider/recovery guide](../docs/READ-ONLY-PROVIDER-RECOVERY-CONTRACTS.md) adds real AWS SDK request/model translation using a replacement HTTP engine entirely in-process, plus pure receipt/fresh-proof reconciliation contracts. SDK 2.61.8 is pinned and test-scoped; neither its client nor dependencies enter the runtime archive. No cloud service, secret value, action dispatcher or automatic retry is activated.

The [runtime session/HTTPS guide](../docs/RUNTIME-SESSIONS-HTTPS.md) describes explicitly enabled local JDBC sessions, restricted pools and direct loopback TLS. Default mode remains memory sessions. The extended test profile (`./mvnw -B -ntp -Psession-preparation test` with Java 21/Docker) exercises the actual application; normal tests check default mode/startup policy. Hosted policy, DB/proxy TLS, credentials, recovery and device/security review remain gates. Avery's [Java refresher handoff](../docs/JAVA-REFRESHER-HANDOFF.md) preserves his feeding ownership and lessons.

BCrypt, cookie session-ID rotation, HttpOnly cookies, CSRF and the explicit-origin CORS policy remain. No credential/token is stored in AsyncStorage. Base configuration requires secure cookies; loopback HTTP `local`/`test` testing disables Secure only for that local environment. Sessions are currently process-memory sessions, expire after 30 minutes and are lost on restart. Account/profile data persists in PostgreSQL.

The existing startup guard still rejects hosted profiles. This is deliberate: there is no approved hosted endpoint. Before Express Mode deployment, choose/test a shared session store or a constrained single-task synthetic policy, configure proxy-aware HTTPS correctly, private RDS with certificate-verified TLS and least-privilege database users, migration execution, readiness checks, log redaction, backups/restore and network restrictions. See [the milestone plan](../docs/SHARED-BETA-PLAN.md) and [AWS preparation](../docs/AWS-SHARED-BETA.md).

Physical phones cannot reach this loopback API. Browser/Jest/bundle checks do not validate iOS cookies, cold-start login persistence or photo picking. TestFlight needs an approved HTTPS environment, Apple/EAS setup and physical-device validation first.
