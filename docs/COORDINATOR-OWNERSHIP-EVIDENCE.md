# Coordinator ownership and fresh-evidence preparation

Checkpoint 2026-12-29. Stacked on draft #35. This extends the disposable recovery rehearsal with database-timed ownership and read-only evidence collection. All code remains in test sources; there is no SDK, executable credential command, application feature/migration, cloud call or hosted activation. Avery's feeding Java files/tests and V3 remain untouched.

Follow-up: [provider deadlines/metadata contracts](PROVIDER-DEADLINES-METADATA.md) wires bounded provider waits and cancellation into collection, adds typed read-only metadata projections and tests cancellation/recovery. References below to unimplemented provider deadlines describe native/end-to-end transport deadlines; the new wait boundary does not certify SDK/socket abort behavior.

## Implemented behavior

| Component | Prepared behavior | Proof boundary |
| --- | --- | --- |
| `coordinator-ownership.proposal.sql` | Guarded optional extension in the generated recovery schema. Claim rows hold operation ID, worker UUID, generation and expiry. A trigger requires a live matching worker/generation before a journal update. | Installed only by the new tests, outside Flyway/startup. Previous baseline journal tests do not install this extension and retain their earlier compare-and-set-only boundary. |
| `DisposableActivationCoordinator` | One live claim per operation, 30-second DB-timed leases, explicit renewal/release and increasing generation on takeover. Checks ownership around read-only collection and decision preparation. Locks/rechecks the claim inside a transaction for phase writes. | Controls cooperating workers and journal updates, not external cloud effects or a malicious database owner. No password application/promotion executor exists. |
| `CredentialEvidenceCollector` | Reads labels, explicitly pinned version metadata, fresh DB proof, then labels again. Rejects mismatches before probing, unavailable/failed proof, observed label drift and stale/future component timestamps. Keeps the oldest timestamp. | Provider contracts are trusted inputs. Labels/version metadata are modeled in tests; no Secrets Manager call or atomic distributed snapshot is claimed. |
| `DisposableCredentialProbe` | Opens a new connection for the pinned generated credential on every call. Read-only fixed queries check database/login, required/forbidden schema usage, restricted role flags, no owner SET access and exact runtime group membership options. | Fixed Testcontainers fixture only. Does not prove hosted TLS, every table/DML grant, every data path, a live RDS target or native-device readiness. No password/URL parameter is accepted. |
| Tests | Nine collector units plus eight PostgreSQL ownership/probe cases: competing claims, takeover, stale-token rejection, direct SQL guard, renewal/release, evidence reuse, ownership loss during/after collection, permission drift and runtime denial. | Actual database execution needs Docker/CI. Lease expiry is injected into a generated claim row; evidence aging uses a test clock. No fixed sleeps or developer DBs. |

## Ownership protocol and limits

Register immutable intent first, then claim it with a generated worker identity. An occupied live claim cannot be silently renewed by another claim call. Explicit renewal succeeds only for the current unexpired worker/generation. Expired or released claims can be acquired with a new generation, including when the same worker UUID is reused. Old generations cannot renew, release or checkpoint a replacement's operation.

Lease checks use PostgreSQL `clock_timestamp()`, not JVM time or a transaction-start timestamp. Read-only collection deliberately holds no claim lock across provider calls: if a worker pauses and loses ownership, its returned evidence is discarded. Checkpoint writes lock the claim, set worker/generation context transaction-locally, update the journal through the existing revision check, and recheck ownership before commit. Legacy unclaimed updates are rejected when the extension is installed. The generation prevents stale cooperating workers from advancing the journal after takeover.

The worker/generation settings are **not an authentication system**. The disposable bootstrap owner can inspect/modify claim rows and set transaction settings; the tests even do so for expiry/stale-context fault injection. Operational privileges, narrowly scoped APIs, auditing, retention and schema ownership still need design. Runtime application/session users have no access to the schema or claims. No operation deletes a previous credential or terminates SQL sessions.

This does not fence an AWS request already in flight. A lease can expire after a decision is returned; returned metadata is not permission to execute later. The implemented coordinator can record only already-verified recovery outcomes through its evidence-aware method. A low-level fixture checkpoint helper prepares journal phases but executes no external apply/promote action. A future action adapter must enforce ownership at dispatch, reconcile uncertain results, preserve version guards and prevent a suspended worker from causing unsafe effects after replacement. SQL claim ordering is not a cross-system atomic transaction, distributed scheduler or production lease service.

## Evidence collection rules

1. Read labels for the immutable target binding; reject a different target before requesting proof.
2. Request version metadata with the exact SecretId/VersionId from intent. Verify returned binding/version before opening a database connection. Do not use a default/latest version.
3. Obtain fresh positive DB proof from the pinned credential. Failure, unavailability, unsafe permissions or missing proof yields no observation. This collector never creates CONFIRMED_NOT_APPLIED evidence from NOLOGIN or a failed connection.
4. Re-read labels and reject any observed current/pending change. Matching bracket reads detect observed drift; they do not exclude an intervening change-and-return (ABA), guarantee linearizable reads or prove an administrator made no changes.
5. Validate **every** component timestamp against the collection clock, including future dates and the 30-second age limit. Set the combined observation time to the oldest underlying measurement, never the assembly time. Capture probe start time before opening the connection; do not repurpose a secret's CreatedDate as fetch freshness.
6. Check ownership and journal revision again after collection. Before recording a verified outcome, recheck claim/revision and evidence age in the journal transaction. Evidence collected by a previous owner must be recollected by the replacement, even while its age remains acceptable.

The JDBC proof uses a two-second statement timeout; ownership/journal statements and transactions have five-second limits. These are not end-to-end network deadlines. Future SDK/connect/socket budgets, bounded retries, cancellation, clock-skew monitoring and caller lifecycle rules remain required. No evidence or claim is cached in a runtime session; no secret contents are stored in the journal or diagnostics. Exceptions return empty proof/generic rejection and interrupted collection restores the thread's interrupt flag.

## Validation and remaining work

Normal Maven verify includes both new test classes. Without Docker, run `./mvnw -B -ntp -Dtest=CredentialEvidenceCollectorTest,CredentialRecoveryPlanTest,RuntimeSessionPolicyTest,PhotoAndThrottleTest test` for 47 pure/unit cases and full source compilation. Extended profile compilation/codec checks do not count as PostgreSQL execution. CI runs actual database/HTTP/TLS, frontend, infrastructure, archive and image checks; report its commit/run separately.

Next independent preparation: bounded provider deadlines/cancellation and reviewed metadata/value adapter contracts, followed by action dispatch/reconciliation design. Operational IAM/KMS, real secret adapters, journal deployment/backup, initial bootstrap, retirement, hosted ingress/throttle/TLS and physical-device/security review remain gates. No cloud gate or local-only runtime restriction is changed by this increment.

Avery's next hands-on ticket remains **TCH-005 SELECT/FROM/WHERE**. The claim queries provide optional examples of explicit columns and combined filters. Leases, triggers and secret orchestration remain Codex-owned context, not new assigned Java lessons or supplied feeding persistence code. See [Java handoff](JAVA-REFRESHER-HANDOFF.md) and [version-pinned recovery](VERSION-PINNED-CREDENTIAL-RECOVERY.md).

References checked 2026-12-29: [PostgreSQL wall-clock functions](https://www.postgresql.org/docs/17/functions-datetime.html), [row locking](https://www.postgresql.org/docs/17/explicit-locking.html), [Secrets Manager explicit version reads](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_GetSecretValue.html). References inform the preparation contracts; no AWS account is accessed.
