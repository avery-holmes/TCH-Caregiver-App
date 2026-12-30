# TCH automated testing responsibilities and strategy

The [hosted identity/recovery-review increment](HOSTED-IDENTITY-UNCERTAIN-RECOVERY.md) adds fifteen offline identity-policy cases and twelve normal PostgreSQL cases. Tests distinguish terminated client sessions from full server crashes and keep UNKNOWN evidence immutable. CI validates all three CloudFormation proposals offline. The runtime archive excludes the review helper/test and all operations SQL; Avery's feeding work remains separate.

The [native transport/durable-attempt increment](NATIVE-SDK-DURABLE-ATTEMPTS.md) adds twelve loopback HTTPS and eleven disposable PostgreSQL cases to normal Maven verify. Tests cover native cookies/TLS/redirects/limits/deadlines and database ownership, uncertainty, immutability, rollback and contention. No learner feeding implementation or tests are included.

The [read-only provider/recovery follow-up](READ-ONLY-PROVIDER-RECOVERY-CONTRACTS.md) adds ten offline SDK-model cases, fifteen pure reconciliation cases and one PostgreSQL composition case to normal Maven verify. The SDK is pinned and test-scoped; its replacement HTTP engine opens no sockets. The archive checker rejects new helpers and SDK service/core jars. Extended session/HTTPS tests remain a separate profile; learner feeding tests/V3 are unchanged.

Updated 2026-12-13. Synthetic test data only. This document and the current feeding contract supersede earlier handoffs that assigned every feeding-specific test to the Java-learning track.

## Responsibilities

Avery owns the feeding controller, service, repository, request/response Java records, validation-only `/api/feedings/validate` lesson and future V3 feeding migration. His existing `FeedingServiceTest.java` and working/staged edits in `feature/feeding-java` remain untouched. Codex owns shared test infrastructure, broader JUnit/API/security/database tests, CI, frontend adapters/tests and deployment preparation. New feeding integration tests wait for review of Avery's safely committed/pushed API; no shadow implementation or invented endpoint is allowed.

Codex changes stay on separate branches/PRs. Current hardening branch `codex/postgres-test-hardening` is based on `codex/postgresql-shared-beta` at `5068c17` (draft #23). No automatic merge, rebase of the learner worktree, data import, paid resource creation, endpoint deployment or distribution.

## Test layers

| Layer | Scope | Keep it focused |
| --- | --- | --- |
| Pure JUnit | Domain/representation logic and small helpers | Representative valid, invalid and boundary cases; preserve Avery's learning unit tests |
| Spring MockMvc + real PostgreSQL | Existing API, principal/CSRF checks, role enforcement, persistence and transactions | Public operations plus committed database invariants; do not mock JdbcTemplate to claim persistence |
| PostgreSQL migration | V1 → V2 preservation/backfill, types, timestamps and bytes | Explicit target V2; never assumes later application migrations are absent globally |
| Synthetic backup/restore | pg_dump/pg_restore into a second disposable database; profile, photo, timestamps, owner access and Flyway metadata | No developer/RDS database; not an RDS snapshot/PITR, encryption or production RPO/RTO claim |
| Concurrency | Duplicate acceptance, last-owner changes, acceptance versus revocation/issuer demotion | Observe actual database lock waiters before releasing requests; bounded futures and worker cleanup |
| Real loopback HTTP | Embedded server with independent cookie jars, session rotation/restoration and CSRF logout | Complements MockMvc; does not establish native-device persistence or multi-task session durability |
| React Native/Jest | Existing form/history, permissions, loading/retry, account switching and adapters | No assumed feeding server persistence; frontend remains unchanged during contract review |
| CI/container | Java 21/Maven/PostgreSQL, TypeScript/Jest, prepared Docker build | No registry push/deployment; retain diagnostic results even when a test fails |
| Infrastructure preparation | Offline CloudFormation schema lint, gate truth tables and unsafe-proposal regression tests | No account credentials or provisioning; static success never means deployment-ready |
| Database-role preparation | Fresh guarded targets, non-superuser bootstrap, restricted logins, migrations, DML and denied privileges | No existing-role reconciliation, future-table grants or hosted activation |
| Runtime sessions/HTTPS | Repository/codec checks, startup-policy units, actual BetaApplication HTTP sharing/replacement and local TLS tests | Default memory mode remains; no hosted proxy/device/RDS claim; temporary scoped certificate trust only |
| Browser/session security | Exact-origin preflights, rejected methods/headers, session-bound CSRF writes and expired-cookie replay across nodes, with no-write assertions | Real HTTP clients exercise the server, not browser CORS/SameSite implementation; no in-flight expiry/cancellation guarantee |
| Credentials/readiness/DB TLS | Disabled slot bindings, real non-admin activation/rotation and partial-grant rollback, status-only refusal/permission-loss probe, pgJDBC trust/hostname rejection | Generated disposable credentials/certificates only; secret loading, RDS activation/failover and hosted policy remain unimplemented |
| Activation/public trust preparation | Generated SCRAM password and LOGIN commit/rollback; inactive-slot/membership checks; offline public CA pins/validity and read-only image digest | Rehearsal stays in test sources; no operational secret fetch, version promotion, hosted startup or live endpoint verification |
| Version-pinned recovery | Immutable synthetic intent, explicit-version request metadata, durable disposable journal, ordered compare-and-set, competing workers and lost-response reconciliation | AWS labels are modeled; no operational journal, fenced executor, secret fetching, real promotion, retirement or full process-crash claim |
| Coordinator ownership/evidence | DB-timed claims/generations and checkpoint trigger, bracketed pinned metadata/read-only fresh login, oldest evidence time, claim/permission drift | Test-only optional extension; no AWS-side fencing, provider network deadline, action execution or operational ownership schema |
| Provider boundaries/metadata | Shared finite worker/queue capacity, monotonic per-call/aggregate budgets, cancellation/late-result rejection, typed read-only complete metadata projections | Caller wait bounds, not hard provider termination/native HTTP deadlines; no SDK or credential mutations |
| Pagination/local transport conformance | Finite page/record/token limits under one context, native loopback HTTP header/body deadlines, cancellation, strict bounded projection parsing and real PostgreSQL composition | Unsigned literal-loopback fixture only; no cloud signing, live service/TLS or hard socket-close claim |

Use parameterized tests for meaningful policy dimensions (contributor/viewer roles, mutation kinds, owner removal/demotion). Give each case a readable name and independent fixture. Avoid combinatorial input explosions, duplicate tests of the same branch, mocks that mirror implementation, percentage-only coverage gates, and API assertions against an endpoint not yet implemented.

## PostgreSQL isolation and concurrency

`PostgresIntegrationTest` starts one disposable PostgreSQL 17.12 container for the test JVM. It does not accept a developer/hosted database URL. Docker is required; absence is a failure, never an H2 fallback or silent skip. Spring contexts share that test container; JUnit method/class parallelism is explicitly disabled because fixtures truncate its synthetic data. Individual race tests create their own bounded workers.

PostgreSQL lock/statement timeouts bound failed requests. `PostgresRace` holds the child row, launches operations and observes `pg_blocking_pids` (including queued indirect waiters) before releasing the gate. It checks outcomes consistent with whichever transaction commits first; it does not assume a particular winner or use arbitrary sleeps to claim overlap. Duplicate acceptance uses two signed-in sessions for the same recipient, avoiding shared mock-CSRF state.

Rollback tests inject temporary constraints only into disposable PostgreSQL, remove them in finally blocks, and assert that earlier writes rolled back. Cases cover failed owner-membership insertion, conflicting invitation acceptance, failed replacement-token insertion, and failure after an issuer's membership is changed/removed. Tests prove original tokens/roles remain usable/unchanged where the transaction fails. These are not production constraints or migrations.

`PostgresBackupRestoreTest` creates an isolated V1/V2 schema with fictional data, dumps it using PostgreSQL's own tools and restores it into another empty database in that same disposable container. It verifies identity/profile bytes, timezone-preserving timestamps, owner membership and Flyway history, then removes its generated schema/database. The archive never leaves the test container. An actual approved RDS encrypted backup/PITR/restore drill remains necessary before hosting real information.

The migration regression fixture `src/test/resources/db/future-probe/V900__future_migration_probe.sql` is unrelated to feeding and outside the application's default Flyway location. Only the bounded migration test opts into it. V3 remains Avery's; the test preserves its original assertions for the V1/V2 schema even when future migrations are discoverable.

## Commands and reporting

With Java 21 and Docker, from `server/`:

```powershell
.\mvnw.cmd -B -ntp verify
```

On macOS/Linux: `bash ./mvnw -B -ntp verify`. Use the existing root `scripts/run-server.ps1 -Task test` helper where Java 21 is configured. Without Docker, a compile/non-database check is possible but must be labeled accurately:

```powershell
.\mvnw.cmd -B -ntp '-Dtest=PhotoAndThrottleTest' test
```

This compiles test sources and runs two existing unit tests; it does not execute PostgreSQL integration tests. From the app root, run `npm run typecheck` and `npm test -- --ci --runInBand` for frontend regressions.

CI runs full Maven verify against disposable PostgreSQL, TypeScript/Jest and the prepared container build. Workflow/job time bounds and cancellation of obsolete runs keep failures bounded. A counts-only Java summary appears in the job summary; synthetic Surefire XML reports are retained seven days, including on test failures. Do not add real credentials, user data, request bodies or private fixtures to tests/reports. CI only has repository read permission and does not deploy.

For each PR, report the exact commit/check run, executed commands, test/suite counts, skips/failures, environment limits, source boundaries and remaining gates. Keep local compilation/unit results distinct from CI PostgreSQL execution. Never add Avery's reported 12 local tests to the shared count until his actual feature is integrated and run.

Run `node --test infra/aws/verify-proposals.test.mjs` and `node infra/aws/verify-proposals.mjs` for offline infrastructure guardrails. CI also runs pinned `cfn-lint` against both checked-in proposals; see `OPERATIONAL-READINESS.md` for isolated installation and the intentionally blocked release-check mode.

Normal Maven tests include `DatabaseRolePreparationTest`. Run `bash ./mvnw -B -ntp -Psession-preparation test` from `server/` for the separate repository/codec/two-node HTTP proof. CI reports it separately; see `SESSION-AND-DATABASE-ROLES.md` for ownership, security and integration limits. No learner feeding test is included in these counts. The [Java refresher handoff](JAVA-REFRESHER-HANDOFF.md) keeps Avery's feature lessons aligned with this surrounding work.

`SharedSessionSecurityPreparationTest` is included explicitly in that profile. Run just its nine cases with `bash ./mvnw -B -ntp -Psession-preparation -Dtest=SharedSessionSecurityPreparationTest test` when Docker is available. It uses the existing generated database fixture, no environment-supplied database, no fixed sleep and no feeding endpoints. Expiry is injected only into the synthetic session row; a long cleanup interval isolates request-time enforcement. The test checks a fresh login and a surviving independent caregiver as positive controls. Archive validation also excludes this test class from the application artifact. These tests preserve existing runtime/frontend behavior and authentication settings.

## Integration and hosting gates

[Pagination/transport conformance](PAGINATION-TRANSPORT-CONFORMANCE.md) adds eight pagination cases, sixteen native loopback HTTP cases and one PostgreSQL composition case to normal Maven verify. The HTTP tests exercise native waits without relying on an outer executor timeout. The archive check excludes the harness and tests. Future production adapter work must not be inferred from these local projection tests.

[Provider deadline/metadata preparation](PROVIDER-DEADLINES-METADATA.md) adds six deadline units, ten metadata cases and two PostgreSQL cancellation/recovery cases. Existing coordinator collection now uses the shared bounded provider executor. Tests use latches and a monotonic test ticker; controlled uncooperative workers are released in cleanup. Archive checks exclude provider helpers/fixtures from runtime.

[Coordinator ownership/evidence preparation](COORDINATOR-OWNERSHIP-EVIDENCE.md) adds nine collector units and eight PostgreSQL cases to normal Maven verify. Tests install the optional ownership SQL only in their fresh generated journal schema. Existing baseline journal tests keep their prior proof boundary. Archive checks exclude the coordinator/collector/probe helpers and operation SQL from the runtime.

The [version-pinned recovery rehearsal](VERSION-PINNED-CREDENTIAL-RECOVERY.md) adds 18 planner units and nine PostgreSQL journal cases to normal Maven verify. The journal SQL is outside Flyway and refuses unmarked/reused targets. Its tests create only a generated operations schema and use the existing disposable credential helper; all learner feeding files/V3 stay untouched. Runtime logins are denied access, and the archive checker rejects rehearsal helpers/resources.

The [activation/HTTPS follow-up](CREDENTIAL-ACTIVATION-HTTPS.md) adds eight normal JUnit cases and ten Node trust cases. Run `node --test infra/aws/verify-proposals.test.mjs infra/aws/verify-trust.test.mjs` for all proposal/trust regressions. CI builds and launches only a short-lived container shell to confirm non-root read-only public trust and its pinned digest; it does not start a hosted service or contact AWS. New test helpers are excluded from the runtime archive.

1. Continue hardening existing profile/sharing infrastructure independently of feeding implementation.
2. Use the agreed `FEEDING-API-CONTRACT.md`: learning dose is programmed volume; persistent delivered/programmed quantities remain separate; optional positive rate, zero delivered volume without completion inference, decimal strings and validation-only boolean responses are established. Pure adapters remain disconnected from the current UI and endpoints.
3. Avery commits/pushes his implementation, then coordinates a reviewed integration base with PostgreSQL V1/V2. Codex does not manipulate his working tree.
4. Add API/database tests against the agreed feature, including no writes for validation-only requests, child/member isolation for future persisted events, author attribution and idempotency. Implement none of his core feature on his behalf.
5. Resolve hosted session storage/canary behavior, runtime startup/readiness, TLS/CA/proxy/secret bootstrap, least-privilege DB roles, and backup/restore before any approved deployment. Real HTTP tests of the local cookie lifecycle do not solve those deployment requirements.
6. Physical iPhone/EAS/Apple checks, tester distribution and real-data approval remain separate gates. See `AWS-SHARED-BETA.md` and `TESTFLIGHT-READINESS.md`; existing dated cost estimates are not refreshed or approved by this testing change.
