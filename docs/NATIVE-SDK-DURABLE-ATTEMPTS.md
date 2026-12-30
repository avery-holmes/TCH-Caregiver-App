# Native SDK transport and durable recovery attempts

Follow-up: [hosted identity proposal and uncertain recovery review](HOSTED-IDENTITY-UNCERTAIN-RECOVERY.md) adds a disabled dedicated-role proposal, durable review quarantine and database-session interruption tests. It does not enable a hosted credential source, settle unknown actions or grant retry.

Checkpoint 2026-12-29. This remains test-only preparation using generated local TLS certificates, fictional signing credentials and disposable PostgreSQL. It adds no live AWS client, operational schema, dispatcher, feeding endpoint or deployment.

## Native transport and identity policy

`NativeSdkMetadataFixture` uses SDK 2.61.8 and the Apache 5 engine over HTTPS. Only literal `https://127.0.0.1:<port>/` is constructible, without user info/query/fragment. The wire request and native route must match; only DescribeSecret/ListSecretVersionIds targets are allowed. The adapter checks the full synthetic account-zero ARN. The client is private and exposes only the metadata port.

The fixture explicitly selects us-east-1, fictional static signing material, standard defaults and one attempt. There is no credential-chain/profile/STS/container discovery. Proxy environment/system settings are disabled. Standard trust managers use temporary fixture certificates; hostname checks stay enabled. No JVM-wide trust/hostname settings change. A fictional signing header checks serialization, not AWS authentication.

The native pool has one connection, 200 ms acquisition and 500 ms connect/socket limits. Request API-call/attempt timeouts use the remaining context; pagination shares one budget. Fixed-length bodies over 64 KiB are rejected and a bounded stream caps chunked bodies too. Nonidentity encoding is rejected. Socket timeouts bound inactivity; API deadlines and the outer provider budget are still needed. Abort/cancellation does not guarantee immediate socket/OS termination.

Tests caught Apache's default cookie replay. The fixed route planner now explicitly uses IGNORE cookie policy while preserving request timeouts. Twelve real HTTPS cases cover pagination, fictional identity headers, no cookie replay, TLS trust/hostname rejection, stalled headers/body, redirects, throttling without retry, size limits and endpoint refusal. They do not prove live IAM or cloud network behavior.

Apache 5 is now an explicit pinned test dependency. It was already transitive in SDK 2.61.8; the preceding guide's statement that all default engines were excluded was too broad. Both SDK modules/helpers remain outside the runtime archive. The earlier in-process fixture itself opened no sockets.

A future hosted reader needs a reviewed immutable inventory of account, region, exact ARN, regional HTTPS endpoint and workload role. Select an explicit short-lived workload credential source without developer/profile fallback; bound acquisition/refresh separately. Grant only DescribeSecret/ListSecretVersionIds for the approved secret with required region/endpoint restrictions. GetSecretValue, KMS decrypt and mutation permissions do not belong in this reader. Principal inventory, actual policies, remote trust, credential refresh, native cancellation/concurrency and permission-denial evidence remain gates. This increment provides no hosted factory.

## Durable attempts

`infra/postgres/recovery-attempts.proposal.sql` extends only a fresh marked generated ownership fixture, outside Flyway. Avery's V3 remains untouched. Tables contain attempt/operation IDs, owner/generation, phase/revision, database timestamps and receipt completion. No credential bodies, arbitrary endpoints or exception payloads are stored.

The fixture implements these requirements:

- Persist correlation before any future dispatch; no external call runs in a metadata transaction.
- Check current DB-timed claim and checkpoint, locking claim before operation; PostgreSQL stamps times.
- Allocate one attempt per operation/phase. A revision bump, lost acknowledgement or replacement owner cannot allocate a second apply.
- Keep both tables append-only with one receipt. UNKNOWN/NOT_SENT cannot become ACKNOWLEDGED; an unsettled apply receipt blocks promotion allocation even after a fixture phase bump.
- Deny application/session/migrator access. Session settings/triggers are not authentication against the trusted fixture database owner.
- Preserve rows across reconstructed stores/new connections, roll back attempt and receipt together, and commit only one concurrent preparation.

`DisposableRecoveryAttempts` performs metadata operations only. Eleven PostgreSQL cases cover reconstruction, uncertainty/immutability, takeover, promotion blocking, three restricted roles, rollback and contention. Receipts remain caller reports, not authenticated proof or dispatch permission. Reconciliation/coordinator checks separately require fresh proof and current ownership/revision before advancing a checkpoint.

There is deliberately no retry/settlement API. Production still needs authenticated receipt ingestion, detection of abandoned calls, reviewed settlement, retention/backup/restore, operator permissions and crash/restart tests. Database leases cannot fence an external mutation after expiry. Matching reads cannot prove an unknown call has stopped; do not manufacture acknowledgement to unblock it.

## Validation and integration

Without Docker: `./mvnw -B -ntp -Dtest=NativeSdkMetadataFixtureTest,AwsReadOnlyMetadataAdapterTest,RecoveryReconciliationContractTest test` runs 37 cases. Normal Maven verify also runs the PostgreSQL attempts. Extended session/HTTPS and archive/container checks remain separate; report actual CI results rather than counting compilation as database execution.

The approved integration brings the existing account/child/care-circle preview, PostgreSQL V1/V2, fictional feeding UI/adapters and security/session preparation into main. Baseline main `45dd291` was 22 commits behind this increment's parent. Separate PRs #29/#30 and Avery's Java-learning branch are excluded. The merge claims no beta release, closes no issue and triggers only CI; hosted/cloud gates stay blocked and there is no deployment workflow.

The refresher remains **Lesson 7 / TCH-005 SELECT/FROM/WHERE** until Avery reports progress. Attempt lookups are optional examples of explicit columns/combined filters. TLS, SDK internals and journal triggers remain supporting work, not a replacement feeding lesson. See [Java handoff](JAVA-REFRESHER-HANDOFF.md) and [reconciliation contracts](READ-ONLY-PROVIDER-RECOVERY-CONTRACTS.md).

References checked 2026-12-29: [SDK Apache transport](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/http-configuration-apache.html), [credential chain](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html), [SDK deadlines](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/timeouts.html), [PostgreSQL locking](https://www.postgresql.org/docs/17/explicit-locking.html). Pinned interfaces were checked locally. No AWS account was accessed.
