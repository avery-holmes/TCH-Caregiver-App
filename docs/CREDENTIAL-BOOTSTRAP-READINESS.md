# Credential bootstrap and hosted readiness/TLS preparation

Checkpoint 2026-12-23. This prepares an operator workflow and tests its independent pieces. It does not enable hosted startup, connect to AWS/RDS, fetch secrets/certificates, provision resources, modify an existing database, deploy, or change Avery's feeding Java work/V3.

Follow-up 2026-12-29: [activation/HTTPS preparation](CREDENTIAL-ACTIVATION-HTTPS.md) adds a generated-credential transaction rehearsal and a real public regional CA bundle with pinned provenance, offline validation and read-only image packaging. The original checkpoint below describes draft #32; claims that the CA is not packaged are historical. Hosted credentials/startup/deployment remain blocked. The current learning checkpoint is SELECT/FROM/WHERE in [the Java handoff](JAVA-REFRESHER-HANDOFF.md).

## What is implemented

- `infra/postgres/bind-login-slots.proposal.sql` creates six fresh, disabled login slots in a marked disposable probe database. It grants only their intended group membership and never reads/applies a password or enables LOGIN. It is outside Flyway/application startup and refuses normal/existing targets.
- Credential preparation tests use generated ephemeral passwords only inside Testcontainers to check activation, migration ownership, A/B rotation, grant separation and atomic failure. That helper is test-only, not an operational secret loader.
- An explicitly enabled `GET /internal/ready` returns only HTTP 200 `{"status":"ready"}` or 503 `{"status":"not-ready"}`. It checks application readiness plus read-only access through both existing pools. The route is absent/private by default.
- A separate disposable PostgreSQL TLS server proves pgJDBC `verify-full` succeeds with approved test trust/matching hostname and rejects wrong trust or hostname. It does not contact or certify RDS.
- Gated AWS proposals now separate application/session secret references and verified database URLs; the health path matches the implemented readiness contract. All creation/readiness gates remain blocked.

## Credential identities and phases

| Slots | Permission group | Intended use |
| --- | --- | --- |
| `tch_app_login_a`, `_b` | `tch_runtime` | Application DML only; inherited grants, no SET ROLE/admin delegation |
| `tch_session_login_a`, `_b` | `tch_session_runtime` | Session schema DML only; no care schema or SET ROLE/admin delegation |
| `tch_migration_login_a`, `_b` | `tch_migrator` | CONNECT, then explicit SET ROLE to stable NOLOGIN `tch_schema_owner` |

Fresh slots are NOLOGIN, NOINHERIT, non-superuser, without role/database creation, replication or RLS bypass. Explicit PostgreSQL 17 membership INHERIT options provide the required group permissions; only migration slots receive SET access. The owner remains stable across credential rotation. No future-table/feeding grants are inferred.

1. **Foundation, in a future approved target:** inventory account/database/roles, TLS and logs; create restricted groups/schemas; run the reviewed migrations through the owner identity; apply explicit feature grants. Existing disposable SQL is a tested reference, not a command to copy into RDS after removing guards. Avery owns feeding V3; no migration version is allocated here.
2. **Disabled bindings:** create fresh A/B slots atomically. Refuse name collisions rather than reconciling unknown identities. The tests inject a mid-loop permission failure and verify no partially created slots survive. Re-running existing bindings fails safely.
3. **Secret application, not implemented here:** a controlled bootstrap task must fetch designated secret versions over approved TLS, validate identity/target, safely apply the matching database password and LOGIN activation, then verify a fresh connection and least privilege before promoting the secret version. No shell arguments, source, SQL/bind-parameter logs, traces or error reports may contain real passwords. Secret fetching, safe quoting/log controls, idempotency/version tracking and rollback require their own reviewed implementation. A generated Secrets Manager value alone does not create/update a database login.
4. **Rollout and verification:** runtime tasks receive only app/session secrets; migration/bootstrap/master credentials are never injected into them. Verify both pool identities, schema access, status probe and authenticated synthetic flows. ECS startup injection does not hot-reload rotated credentials. Replace/drain tasks and pools deliberately; do not treat an updated secret as a completed rotation.
5. **Retire the old slot after successful replacement:** disabling LOGIN stops new connections but leaves existing SQL connections alive. The real PostgreSQL rotation test demonstrates this boundary. Review draining/termination and in-flight request policy in an approved maintenance procedure; no live sessions are terminated by this change.

The proposal creates a runtime secret seeded with `tch_app_login_a` and a separately encrypted/retained session secret seeded with `tch_session_login_a`. The application stack requires distinct secret ARNs and injects four username/password selectors only. Migration/bootstrap credentials remain separate operational inputs, not new app-task permissions. IAM must scope execution-role secret/KMS access to those exact approved resources. The additional retained secret also needs explicit cost/lifecycle review before provisioning; existing dated estimates are not refreshed quotes.

## Readiness contract and boundaries

Set `tch.readiness.enabled=true` only with the explicit shared-session runtime profile/flags and reviewed local prerequisites. Policy validation rejects readiness in memory mode. Authentication permits **GET only** on `/internal/ready` when enabled; other methods and all existing care/session mutation protections remain. The default flag is false, and default mode exposes no readiness controller.

The probe returns ready only when Spring reports ACCEPTING_TRAFFIC and both pool queries can read the existing account/session table shapes using `WHERE false`. It never reads care rows or exposes a database URL, schema version, username, identifier, exception, password, token or dependency detail. REFUSING_TRAFFIC or a query failure yields generic 503. Tests prove refusal/recovery and revoked session SELECT permission without creating health-check sessions. Use health-check clients without cookies; a stale/malformed authenticated session is a separate request path, not a readiness credential.

Probe statements have a one-second query timeout; local shared-mode pool acquisition is bounded at 1.5 seconds. This is not a whole-network deadline guarantee. Review actual ALB timeout/interval/thresholds, failure/load behavior and monitoring before hosting. Readiness is separate from liveness: a transient database problem should remove a target from traffic, not automatically justify destructive restart/recovery. This does not certify feeding API availability, RDS recovery, native-cookie behavior, or a real-data release.

`AvailabilityChangeEvent` supports traffic refusal during startup/shutdown; an already-authorized request may still complete. Real outage, failover, saturation, rolling-deployment and shutdown behavior remain explicit operational checks. Error metrics/alerts must be sanitized; this status-only endpoint is not a diagnostic dump.

## Database TLS and CA preparation

Both proposed app/session URLs use the same reviewed RDS hostname/database and `sslmode=verify-full`, explicit `/app/rds-ca.pem`, separate current schemas, and bounded connection/socket timeout settings. Static tests reject weakened verification, unreviewed paths/selectors and secret aliasing. They do not attest to actual certificates, routes, IAM or live configuration.

The pgJDBC conformance fixture starts a different disposable PostgreSQL 17 instance with a generated short-lived certificate/private key. Normal certificate/hostname verification remains active. An approved test root plus matching `localhost` establishes an encrypted connection confirmed by `pg_stat_ssl`; a different root fails; connecting to the same listener as `127.0.0.1` fails its DNS-only identity check. No trust-all socket factory, global trust change, real CA download or developer database is used. This fixture tests client identity verification, not RDS-specific parameter enforcement or managed rotation.

Before a hosted build, select the exact RDS CA/region from approved AWS documentation, download through verified HTTPS in a reviewed build process, record provenance/checksum and validity/rotation metadata, and install the vetted bundle read-only in the image. Verify the endpoint's DNS identity and chain, require TLS server-side, test new trust before CA rotation and define expiry alerts/recovery. Do not invent a checksum, trust arbitrary downloads, switch to `require`/`verify-ca`, use nonvalidating SSL factories, or place credentials in the JDBC URL. The CA bundle is deliberately **not** fabricated or installed by this PR; the current image is not RDS-ready.

## Hosted release remains blocked

The application still rejects hosted/mixed profiles and remote DB URLs. Express proposals include future shared-session/readiness settings behind NOT_APPROVED/BLOCKED gates; those settings cannot make the current local-only policy hosted-ready. No `aws` profile, proxy trust, hosted certificate, paid resource or deployment is activated.

Remaining work includes the reviewed hosted policy and proxy/header stripping/trusted ingress, RDS CA build/rotation, controlled secret activation and migration jobs, scope-limited IAM/KMS, readiness/outage monitoring, RDS restore/session invalidation, browser/native HTTPS cookie/origin validation, device distribution and security/privacy review. Do not add `local` to hosted profiles to bypass gates; that combination is rejected. No PR is merged automatically.

## Validation and Java learning alignment

Normal Maven verify includes the credential slot tests and runtime-policy units. The extended `session-preparation` profile adds readiness and real PostgreSQL TLS proofs to existing HTTP/HTTPS/session tests; CI reports counts separately. Docker is required for actual database/server tests. Local codec/policy compilation/units do not establish PostgreSQL execution.

Avery's current hands-on track remains the feeding controller, constructor injection, HTTP/REST and eventual persistence. The readiness controller is a read-only example of an injected collaborator and a ResponseEntity status/body; it is not a replacement lesson or feeding implementation. Ask the Java learning chat to assess his actual current code before moving ahead. See [JAVA-REFRESHER-HANDOFF.md](JAVA-REFRESHER-HANDOFF.md) and the agreed feeding contract. No learner tests are counted until integrated and executed.

Sources checked 2026-12-23: [PostgreSQL 17 TLS](https://www.postgresql.org/docs/17/ssl-tcp.html), [pgJDBC identity verification](https://jdbc.postgresql.org/documentation/ssl/), [RDS TLS and CA selection](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/UsingWithRDS.SSL.html), [Spring application availability](https://docs.spring.io/spring-boot/3.5/reference/features/spring-application.html). No cloud account calls or provisioning were needed.
