# Version-pinned credential activation and recovery preparation

Checkpoint 2026-12-29. Builds on draft #34. This is an executable **disposable protocol rehearsal**, not an operational rotation service. It adds no AWS SDK/client, credential command, Spring bean, application migration or hosted startup. Only synthetic metadata and the existing generated Testcontainers credentials are used. Avery's feeding worktree/classes/tests/V3 remain untouched.

Follow-up: [coordinator ownership/evidence preparation](COORDINATOR-OWNERSHIP-EVIDENCE.md) adds an optional disposable claim/guard extension, ownership-aware journal writes, bracketed evidence collection and a new-connection probe. The baseline protocol below remains a reference; this follow-up still does not implement an external-action executor or AWS adapter.

## Implemented artifacts

- `CredentialRecoveryPlan`: test-source-only immutable intent, observations, bounded recovery decisions and proposed request metadata. A pending read always includes explicit SecretId/VersionId. A promotion request includes AWSCURRENT, the pinned pending MoveToVersionId and the expected-current RemoveFromVersionId. The planner performs no side effects and accepts only generated probe database names, fixed app/session slots and synthetic account-zero secret identifiers. UUID version IDs are a rehearsal subset of AWS's version-ID format.
- `credential-recovery-journal.proposal.sql`: marked-disposable-only operations schema outside Flyway and application startup. Records operation/target/secret/slot, expected and pending version IDs, phase and revision. No password, verifier, arbitrary JSON payload, photo, token or health record is stored. A trigger prevents rebinding intent, skipping phases or resetting revisions. Initial inserts must be PLANNED/revision 0. Unique constraints keep one unresolved operation per secret and DB/slot, including REVIEW_REQUIRED operations.
- `DisposableActivationJournal`: fixed-fixture JDBC adapter with idempotent same-intent registration, exact-intent reads and compare-and-set phase/revision updates. Recreating the adapter reads the committed checkpoint rather than resetting it. SQL failures have generic diagnostics; no caller-supplied URL or real secret identifier is accepted.
- Tests: 18 pure planner cases and nine PostgreSQL cases cover version/target/label drift, request pins, stale evidence, restart checkpoints, immutable intent, phase constraints, competing workers, runtime denial and simulated lost acknowledgments. The existing runtime-archive guard excludes the new helpers/resources.

The journal lives only in a database created by `DatabaseRoleFixture`, owned by its disposable bootstrap identity. Runtime app/session logins cannot read it. The schema/trigger is a tested reference, not an approved operational schema, audit trail or migration version. No V3 is allocated. Journal metadata is nonsecret but remains access-controlled operational information.

## Recovery rules

| Durable phase | Required current observation | Permitted next decision |
| --- | --- | --- |
| PLANNED | Approved binding, pinned returned version, expected current/pending labels, confirmed not applied | Apply that same pinned version after first recording APPLYING |
| APPLYING | Fresh connection verifies the pinned credential and labels still match | Record VERIFIED; do not set a new password |
| APPLYING | Definitive evidence of rollback/non-application and matching labels | Retry the same pinned version; retain the APPLYING checkpoint with a new revision before acting |
| APPLYING | Timeout, unavailable DB, failed login without definitive explanation, drift or unknown result | Hold for review; no blind password retry or promotion |
| VERIFIED | Fresh pinned-credential proof and unchanged labels | Prepare guarded promotion after first recording PROMOTING |
| PROMOTING | Expected current and pending labels still match, fresh pinned login succeeds | Retry only the same guarded promotion after claiming a new revision |
| PROMOTING | Pinned version is already current; pending is absent or still that same version; fresh login succeeds | Record PROMOTED without another promotion call |
| PROMOTED | Same current version and fresh verified credential | Done; no retirement or session termination is implied |
| REVIEW_REQUIRED / any drift | Any observation | No automated recovery action |

Observations older than 30 seconds or dated in the future are rejected by the planner. This is a conservative engineering rehearsal limit, not an AWS guarantee. A future adapter must measure the age of the **oldest** underlying version/label/DB proof, gather new evidence on recovery and never refresh a timestamp on cached evidence. The typed evidence value is an input contract, not independent attestation: only an approved adapter may produce it. NOLOGIN, a failed connection or a missing journal row alone must never be classified as confirmed non-application.

Write-ahead phases and row revisions protect journal ordering. The concurrent test releases two workers against the same checkpoint and verifies one compare-and-set winner and one stale loser. A losing update must stop its action and re-read/re-evaluate; it is not permission to proceed using the previous decision. This does not prove worker leases, distributed fencing of external actions, cluster-wide role locking, cross-database serialization or protection against a separate administrator. Do not turn this metadata planner into an executor without those controls.

## What the lost-response test actually proves

The test commits APPLYING, then performs a real generated-password/LOGIN transaction in disposable PostgreSQL and deliberately leaves the journal at APPLYING. A new journal adapter reads that durable checkpoint. A fresh connection using the same generated credential permits RECORD_VERIFIED; no password is regenerated or reapplied during reconciliation.

An in-memory fixture associates that one credential with a synthetic immutable version reference. The generated credential remains in the fixture during recreated journal adapters; this is not a full process-crash, persisted secret store or AWS durability test. A modeled label observation then represents successful promotion with a lost response. With PROMOTING durably recorded and a fresh login, the planner returns RECORD_PROMOTED and no promotion request. Actual AWS promotion, eventual consistency, IAM/KMS, network failures and CloudTrail behavior are **not** exercised.

Neither a journal row nor a label alone proves a credential works. The database and secret service are separate systems; no cross-system atomic transaction is claimed. If database commit or journal commit is uncertain, inspect/re-read and verify the pinned version before deciding. Missing/inconsistent journal state requires review. No code deletes the previous credential, disables a live slot, terminates SQL sessions or falls back to a master account.

## Remaining operational boundary

1. Design an approved operational journal owner/schema, access controls, timestamps/retention/audit and recovery backup; this prototype's bootstrap identity is not a proposed app privilege.
2. Implement explicit-version AWS metadata/value adapters with exact target/ARN checks, least-privilege IAM/KMS, redaction and secret-memory handling. No default/latest fetch is permitted. Real endpoints/credentials remain outside this change.
3. Add a fenced coordinator and coherent evidence collection, handling journal outages, lost acknowledgments, worker replacement, label cleanup and stale expected-current failures. Exercise fault injection against approved synthetic services before any real activation.
4. Review initial bootstrap separately: this rehearsal requires two distinct existing version IDs and covers alternating-version recovery, not an absent-current secret or automatic slot reuse. Migration credentials remain separate.
5. Complete hosted ingress/throttle/TLS/device checks, then explicitly approve any provisioning/deployment. Pool/task replacement, drain and old-slot retirement remain separate reviewed operations. All infrastructure/runtime gates stay blocked.

## Validation and Java learning

Normal Maven verify includes the planner and journal tests. Without Docker, `./mvnw -B -ntp -Dtest=CredentialRecoveryPlanTest,RuntimeSessionPolicyTest,PhotoAndThrottleTest test` compiles sources and runs 38 local unit cases; it does not run the nine PostgreSQL journal cases. CI executes the real database suites, extended session tests, frontend and public-trust/image checks. Report the actual commit/run rather than inferring passing execution from source.

Avery's next hands-on ticket remains **TCH-005 SELECT/FROM/WHERE**. The journal's explicit-column SELECT and parameterized WHERE clause are optional read-only examples; compare-and-set, triggers and secret recovery are later context, not assignments that replace his SQL progression or feeding repository work. See [Java handoff](JAVA-REFRESHER-HANDOFF.md) and [activation/HTTPS boundary](CREDENTIAL-ACTIVATION-HTTPS.md).

References checked 2026-12-29: [GetSecretValue explicit-version semantics](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_GetSecretValue.html), [guarded AWSCURRENT stage movement](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_UpdateSecretVersionStage.html), [PostgreSQL locking](https://www.postgresql.org/docs/17/explicit-locking.html). These references inform proposed contracts; no AWS account calls are made.
