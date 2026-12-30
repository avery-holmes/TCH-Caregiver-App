# Read-only provider translation and recovery contracts

Follow-up: [native SDK HTTPS and durable attempt preparation](NATIVE-SDK-DURABLE-ATTEMPTS.md) exercises the native engine on loopback and persists metadata in a disposable fixture. Correction to the dependency description below: SDK 2.61.8 brought Apache 5 transitively; the follow-up makes it explicit/test-scoped. The earlier in-process fixture itself opened no sockets.

Checkpoint 2026-12-29, stacked on draft #38. This is offline preparation in test sources. The application, authentication, frontend and Avery's feeding worktree/classes/tests/V3 are unchanged. No AWS account, secret value, cloud action, deployment or paid resource is accessed.

## SDK adapter implemented

`AwsReadOnlyMetadataAdapter` implements the existing metadata transport using AWS SDK v2 DescribeSecret and ListSecretVersionIds models. It accepts an injected client and the existing synthetic account-zero Binding. It exposes only these metadata operations, checks the full approved ARN before and after each request, preserves IncludeDeprecated/MaxResults/opaque cursors, and sets native API-call/attempt timeouts from the remaining call context. Cancellation is checked before and after invocation. The existing pager still owns three-page/200-version limits, completeness and freshness; no SDK paginator is used.

The projection retains only ARN, deletion state, stages, version IDs and cursor. CreatedDate/LastChangedDate/LastAccessedDate are resource metadata, not evidence freshness; measurements start locally before each call. Missing fields, mismatched ARN, deletion and incomplete pins fail through the collection rules. SDK failures become generic cause-free diagnostics; wrapped interruption retains the interrupt flag. No value API, password, promotion or retry operation is exposed.

The injected client's transport, signing, endpoint, identity and retry policy remain its responsibility. This checkpoint supplies **only** `OfflineSecretsManagerFixture`: a real SDK client whose replacement SdkHttpClient returns synthetic HTTP responses entirely in-process. There are no sockets or DNS lookups. Static fictional signing material, explicit us-east-1, standard defaults and a literal 127.0.0.1:9 override avoid profile/metadata credential discovery. The replacement engine checks that placeholder destination and permits only the two metadata targets. Default HTTP engines are excluded. The fixture sets one SDK attempt, so throttling cannot cause a hidden retry.

SDK **2.61.8** is pinned and test-scoped. The archive guard rejects its service/core jars and new helpers from the runtime archive. Tests cover native request serialization, signing with fictional material, model parsing, extra provider metadata, pagination, timeout configuration and one throttled attempt. They do **not** validate signatures against AWS, IAM/KMS, live consistency, remote TLS, native network cancellation or SDK HTTP-engine byte/parser limits. The prior loopback harness remains a separate projection protocol; its 64 KiB limits do not automatically apply to a future SDK engine.

## Pure recovery contract

`RecoveryReconciliationContract` correlates an attempt ID with the complete immutable intent, owner worker/generation, in-flight journal phase/revision and preparation time. Attempts describe APPLYING or PROMOTING only. Reads stay pinned; a proposed AWSCURRENT move retains both MoveToVersionId and RemoveFromVersionId. These objects hold metadata, not credentials or permission to dispatch.

| Receipt and current evidence | Proposed resolution |
| --- | --- |
| No receipt, UNKNOWN or NOT_SENT | Collect fresh evidence; no confirmed non-application, retry or completion inference |
| ACKNOWLEDGED without fresh evidence | Collect fresh evidence; acknowledgement alone proves neither login nor labels |
| ACKNOWLEDGED plus matching post-receipt proof in APPLYING | Propose RECORD_VERIFIED |
| ACKNOWLEDGED plus matching post-receipt proof and promoted labels in PROMOTING | Propose RECORD_PROMOTED |
| Attempt/intent/owner/revision mismatch, pre-receipt proof, invalid times or conflicting evidence | REVIEW |

Attempt/receipt times must fit the rehearsal's 30-second window and not be future-dated; receipt cannot predate preparation. Evidence must begin at or after receipt and pass the existing pinned-login/label planner. UNKNOWN stays unresolved even if a read looks correct: the original action may still be running. NOT_SENT is only a transport report and says nothing about earlier work. A real uncertain operation needs a reviewed settlement/fencing procedure or operator review. Repeated collection is not an implemented recovery loop and must not synthesize an acknowledgement.

The contract never writes the journal, executes actions, grants retries or claims exactly-once external effects. Its output is advisory; caller-constructed metadata is not authenticated proof. A future dispatcher must check ownership/revision at dispatch, durably correlate attempts/receipts, handle abandoned calls and establish safe settlement before retries. Database leases cannot fence external calls after expiry. The separate coordinator still rechecks current ownership/revision/evidence age transactionally before recording an observed outcome. No operational attempt schema or planner behavior changes here.

## Coverage and execution

Ten SDK adapter cases cover offline serialization/models, provider failures, oversized pages, timeout settings, rejected target and sanitized interruption. Fifteen reconciliation cases cover successful apply/promotion observations, uncertain/not-sent outcomes, causality, age, owner/revision correlation and guarded parameters.

Without Docker: `./mvnw -B -ntp -Dtest=AwsReadOnlyMetadataAdapterTest,RecoveryReconciliationContractTest,CredentialPaginationTest,CredentialMetadataAdapterTest,CredentialRecoveryPlanTest test` runs 61 cases. Extended codec checks and package/archive checks are separate. CI runs all normal PostgreSQL/API tests and the extended session/HTTPS profile; report actual commit/run results rather than counting compilation as database execution.

One additional PostgreSQL composition case combines SDK serialization with the in-process engine, an acknowledged generated fixture credential commit and independent fresh SQL proof. Reconciliation makes no write. The owned coordinator records VERIFIED once for that revision; a repeat cannot advance it again. The acknowledgement refers only to the known disposable transaction, not a cloud mutation. No feeding tables or learner tests participate.

## Remaining boundary and Java alignment

Next independent preparation is a reviewed native SDK transport/endpoint/identity policy and durable attempt/receipt settlement requirements. A live factory, account inventory/permissions, remote TLS, native HTTP limits/deadlines, secret values, operational journal/worker identity, bootstrap/retirement and backup/restore remain unimplemented or gated. Hosted restrictions stay in force; physical iPhone distribution and real-data security/privacy approval remain separate.

The refresher remains **Lesson 7 / TCH-005 SELECT/FROM/WHERE** until Avery reports progress. Constructor injection, parameters and return values are optional earlier-lesson connections. SDK/transport/recovery internals remain Codex-owned context, not new learner assignments. See [Java handoff](JAVA-REFRESHER-HANDOFF.md), [pagination](PAGINATION-TRANSPORT-CONFORMANCE.md) and [ownership/evidence](COORDINATOR-OWNERSHIP-EVIDENCE.md).

Sources checked 2026-12-29: [DescribeSecret fields](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_DescribeSecret.html), [version-list parameters/metadata](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_ListSecretVersionIds.html), [guarded stage parameters](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_UpdateSecretVersionStage.html), [SDK HTTP engine](https://docs.aws.amazon.com/java/api/latest/software/amazon/awssdk/http/SdkHttpClient.html), [SDK retries](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/retry-strategy.html), [SDK timeout limitations](https://docs.aws.amazon.com/java/api/latest/software/amazon/awssdk/core/RequestOverrideConfiguration.html). Maven resolved the exact test dependency; no AWS service was contacted.
