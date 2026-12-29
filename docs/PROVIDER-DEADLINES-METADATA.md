# Provider deadlines, cancellation and metadata contracts

Checkpoint 2026-12-29, stacked on draft #36. This extends the test-only coordinator rehearsal with bounded provider waiting and read-only metadata mapping. No SDK, network endpoint, secret-value reader, credential mutation, production journal or hosted profile is added. Feeding Java files/tests/V3 and application/frontend/authentication behavior remain unchanged.

Follow-up: [bounded pagination/local transport conformance](PAGINATION-TRANSPORT-CONFORMANCE.md) now permits a complete result within three pages/200 unique versions and exercises a literal-loopback-only HTTP projection harness. Earlier statements below that every pagination token fails closed describe the prior checkpoint. The new harness is not a remote AWS client and does not change the remaining hosted/SDK gates.

## Implemented boundary

| Piece | Behavior | Limit |
| --- | --- | --- |
| `BoundedCredentialProviders` | Shared fixed executor: two daemon workers and two queued tasks. Per-collection monotonic budget defaults to six seconds total, capped at two seconds per call; queue waiting consumes the same limits. No retry loop or replacement pool per request. | Bounds accepted work and caller provider waits, not arbitrary provider code or all coordinator/JDBC/OS scheduling time. |
| Cancellation/lifecycle | Explicit cancellation, timeout, caller interruption, provider failure or saturation stops later collection stages. Futures are cancelled with interruption requested, queued tasks removed, and late results discarded. Runner close cancels outstanding waits without blocking on termination. | Java interruption cannot force an uncooperative provider to stop. It may occupy its fixed slot until it exits; no Thread.stop, unlimited replacement threads or success-after-timeout claim. |
| Coordinator wiring | Existing collection entry point now uses the shared boundary. An explicit provider/budget overload carries native call context and supports cancellation while collecting. Cancelled/expired collections yield no observation or journal advancement. | Journal claim/revision and evidence-age checks still apply. Cancellation does not retire a login, roll back an external effect or revoke a completed observation after return. |
| `CredentialMetadataAdapter` | Typed read-only DescribeSecret/ListSecretVersionIds projection, exact full-ARN checks, explicit pinned-version membership, stage uniqueness and complete-page requirements. Proof provider stays separate. | Uses fake transport metadata and generated DB proof in tests. No live IAM/KMS, service consistency, HTTP parser or SDK behavior is certified. |

All helpers are in test sources and excluded from the runtime archive. The default/local-only application, shared-session flags, cloud gates and read-only CI permissions are preserved.

## Deadline and cancellation contract

Budgets use `System.nanoTime()` elapsed time rather than wall-clock timestamps. Starting a new provider call cannot reset the total budget. Every dispatched call receives a context exposing remaining duration and cancellation checks; native adapters must configure their own connection/read/API timeouts within that remainder and avoid retries that restart it. Existing legacy Sources receive a wait boundary through an adapter, but do not gain native socket cancellation automatically. The deterministic monotonic ticker overload exists only for unit tests.

Only one call may be active per budget. Use one budget for one collection; do not reuse it to restart a timed-out operation. Explicit cancellation cancels its active future, waking the waiter and preventing further stages. Caller interruption is preserved. A failure returns generic diagnostics without provider causes, request bodies or tokens. The collector never translates a timeout, cancellation or failed login into confirmed non-application.

When a task ignores interruption, its cancelled result cannot become evidence. It continues consuming its fixed worker slot; queued requests can exhaust their remaining budget without executing, and excess submissions fail closed. Idle workers expire, but a stuck active worker is not replaced with an unbounded new pool. The shared executor belongs to the rehearsal JVM, not an individual collection. Owned executors can be closed without waiting forever. Tests explicitly release their controlled uncooperative provider before asserting termination; they do not claim hard termination of arbitrary code.

The six-second budget covers provider waiting and elapsed collection work, but ownership/journal queries keep their separate five-second statement/transaction bounds. Scheduling and blocking native IO can exceed a nominal timeout. This is not an absolute end-to-end service deadline. A future live adapter needs native timeout/abort conformance and lifecycle ownership; leases still do not fence AWS actions already in flight. Provider implementations are trusted read-only code, not isolated/untrusted plugins.

## Metadata adapter contract

| Operation | Request projection | Accepted response / result |
| --- | --- | --- |
| DescribeSecret | Full approved SecretId ARN | Same ARN, no deletion date, bounded version/stage map, exactly one AWSCURRENT and at most one AWSPENDING. Supplies bracketed label observations. |
| ListSecretVersionIds | Same full ARN, IncludeDeprecated=true, MaxResults=100, no starting token | Same ARN, complete response with no NextToken, unique version IDs, exact pinned version present. Supplies version-membership metadata. |
| Fresh proof | Original immutable intent and per-call context | Separate pinned generated credential opens a new read-only DB connection through the existing fixture probe; metadata alone is insufficient. |

AWS documents that DescribeSecret can list staged versions that contain no secret value, while ListSecretVersionIds lists versions containing values. The adapter therefore does not infer usable-version presence from DescribeSecret alone. Listing a value-containing version still does not read/decrypt its value or verify its username, database or host. The binding comes from approved inventory, and actual credential/target verification remains a separate provider responsibility. No GetSecretValue, PutSecretValue, UpdateSecretVersionStage or secret JSON field is available on this transport interface.

Response records copy collections and omit secret contents. Rehearsal caps are 100 versions, 20 unique stage labels per version, 256 characters per label and 32–64 characters per version ID. The mapper preserves opaque IDs when checking version membership; current/pending IDs must fit the existing rehearsal's canonical UUID intent model. These are explicit rehearsal constraints, not claims that every valid AWS identifier is supported. A production adapter must generalize the intent model deliberately rather than silently normalize IDs.

Any NextToken is rejected, even if the pinned ID appears on that page. No partial list is treated as complete, no pagination loop or fallback to latest is introduced, and no next token is logged. A future bounded paginator must have an aggregate deadline and page/result caps before it can replace this fail-closed contract.

Transport projections include local measurement time, not secret CreatedDate. The mapper rejects stale/future transport times and retains the earlier of provider-call start and measurement time; the collector retains the oldest of all components. A native adapter must not re-stamp cached data as newly fetched. Bracket reads still detect observed drift only, not an atomic distributed snapshot or an intervening change-and-return.

## Tests and integration boundary

Six deadline/cancellation units cover aggregate-budget exhaustion, cooperative timeout, explicit cancellation with an interruption-ignoring provider, bounded capacity, caller interruption, runner close and sanitized errors. Ten metadata cases cover exact mapping plus wrong ARN, deletion, ambiguous/missing current labels, staged-without-value version, incomplete pagination, duplicates and stale/future metadata. Two PostgreSQL cases combine modeled metadata with real generated-credential proof and verify cancellation leaves APPLYING/revision unchanged before a fresh successful collection.

Without Docker, `./mvnw -B -ntp -Dtest=BoundedCredentialProvidersTest,CredentialMetadataAdapterTest,CredentialEvidenceCollectorTest,CredentialRecoveryPlanTest,RuntimeSessionPolicyTest,PhotoAndThrottleTest test` runs 63 unit cases and compiles all normal test sources. Extended compilation/codec checks remain distinct from actual database execution. Normal CI runs the new PostgreSQL cases plus the full existing suites, image/archive and trust checks. Report actual commit/run results separately.

Next preparation: bounded pagination/native read-only transport conformance and action-dispatch/reconciliation contracts. Real secret-value handling, operational IAM/journal ownership, initial bootstrap, retirement, hosted ingress/throttle/TLS and physical-device/security review remain gates. Nothing is merged, provisioned or deployed automatically.

Avery's current hands-on ticket remains **TCH-005 SELECT/FROM/WHERE**. Provider interfaces are optional examples of parameters and injected collaborators; concurrency, SDK orchestration and frontend work remain outside the current assigned lesson. See [Java handoff](JAVA-REFRESHER-HANDOFF.md) and [ownership/evidence boundaries](COORDINATOR-OWNERSHIP-EVIDENCE.md).

Sources checked 2026-12-29: [Future cancellation/time-bounded waits](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/concurrent/Future.html), [bounded thread pools](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/concurrent/ThreadPoolExecutor.html), [DescribeSecret](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_DescribeSecret.html), [ListSecretVersionIds](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_ListSecretVersionIds.html). No AWS account call is used.
