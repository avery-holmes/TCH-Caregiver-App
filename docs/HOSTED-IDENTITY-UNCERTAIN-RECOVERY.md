# Hosted identity proposal and uncertain recovery review

Checkpoint 2026-12-30, based on merged main `b6ab74a`. This increment contains an offline IAM proposal and disposable recovery tests. No hosted identity, service, deployment, paid resource or patient data is activated. The application and Avery's feeding Java worktree/classes/tests/V3 are unchanged.

## Dedicated metadata-reader identity

`infra/aws/metadata-reader.proposal.json` proposes one ECS task role, separate from application, execution and activation roles. Its inline policy grants only DescribeSecret/ListSecretVersionIds for one exact TCH secret resource, including the ARN suffix, in the stack's account/region. Requests must use the reviewed VPC endpoint and us-east-1. There is no GetSecretValue, KMS decrypt, mutation, user/access-key creation, managed policy attachment, service or network provisioning in this template.

Trust is limited to ECS tasks with SourceAccount and account/region-scoped SourceArn conditions. The ECS SourceArn suffix remains a wildcard; this does not isolate a particular task definition. Deployment/operator PassRole restrictions, task assignment and resource/endpoint policies need separate review. The proposal is not a permissions boundary against changes or additional policies outside the template, nor proof of actual effective IAM permissions. MaxSessionDuration is a role setting, not a verified ECS credential-expiry guarantee.

Creation requires all five conditions: explicit deployment approval, identity review, us-east-1, a configured exact secret and a configured endpoint. Defaults are blocked/unconfigured. No actual account, role, endpoint or secret inventory has been supplied. The inspector checks all 32 gate combinations and rejects unreviewed resources/macros, broadened trust/actions/targets, missing endpoint restrictions and enabled defaults. Fifteen Node cases cover these changes and verify `--release-check` always exits blocked. CI adds offline schema validation for this third template.

Run `node --test infra/aws/verify-metadata-identity.test.mjs` and `node infra/aws/verify-metadata-identity.mjs`. A successful static report always has deploymentReady=false. No AWS command or credential provider is involved. The existing runtime still rejects hosted profiles.

The live reader still needs explicit short-lived workload credential acquisition/refresh with bounded waits and no developer/profile fallback, reviewed principal and secret inventory, native endpoint/TLS policy, real permission-denial evidence and approved deployment. The native loopback fixture continues using fictional credentials; this proposal does not replace them or wire a cloud client into the app.

## Uncertain action review

`recovery-review.proposal.sql` extends only the fresh generated `tch_role_probe_*` fixture, outside Flyway. It adds an append-only review record linked to the original attempt, storing current reviewer identity/generation, source revision, database time and diagnostic receipt state. The state is derived from durable rows rather than a submitted label.

`DisposableRecoveryReview.park` locks/rechecks the current DB claim and checkpoint. One transaction inserts the review and moves the operation to REVIEW_REQUIRED with one revision increment. The original attempt and receipt remain unchanged. An identical repeat by the current reviewer returns the same record; concurrent parking cannot double-advance the journal. Old owners, stale snapshots and application/session/migrator logins cannot perform this operation. The existing unresolved-operation indexes continue blocking slot/secret reuse.

MISSING, UNKNOWN and NOT_SENT do not prove that an action was never applied. ACKNOWLEDGED without reviewed settlement/fresh proof does not prove completed recovery either. Parking is a conservative quarantine, not an assertion of external success/failure or a clinical outcome. It grants no retry, no new attempt and no promotion, and contains no dispatcher. Read-only proof alone cannot establish that an unknown external request has stopped.

There is no implemented settlement/unpark endpoint. Real operator identity/permissions, authenticated late receipts, retention/backup/restore and evidence that an external action cannot arrive later remain required. The trusted fixture DB owner can alter its own schema; custom settings and triggers are not authentication against that owner. Late outcome ingestion needs its own reviewed append-only evidence path, not rewriting UNKNOWN into an acknowledgement.

## Test evidence and limits

Twelve PostgreSQL cases cover:

- Terminating a specific generated fixture database session before or after commit. Uncommitted attempt/receipt rows roll back; committed UNKNOWN rows survive and a replacement owner can park the operation without rewriting them.
- All four diagnostic receipt states, append-only review metadata and blocked automatic takeover after quarantine.
- Stale revision rejection, three restricted identities, rollback of review and checkpoint together, and two concurrent parking calls.

The session-termination tests obtain the PID from their own fixture connection and wait for that backend to terminate. They do not stop PostgreSQL, its container, a JVM, a developer session or any hosted system. This demonstrates database client-session interruption, not full server/power-loss recovery or an external provider crash. An absent row after rollback is not converted into CONFIRMED_NOT_APPLIED evidence, and no external action is executed in these tests.

Normal `./mvnw -B -ntp verify` runs these database tests with Docker. Without Docker, `./mvnw -B -ntp -Dtest=NativeSdkMetadataFixtureTest,RecoveryReconciliationContractTest test` runs 27 regressions and compiles normal sources; the extended codec subset/package/archive checks are separate. Compilation is not counted as PostgreSQL execution. `node --test infra/aws/verify-proposals.test.mjs infra/aws/verify-metadata-identity.test.mjs infra/aws/verify-trust.test.mjs` runs 54 offline cases. Report actual CI results for the final commit.

Next independent boundary: approved hosted identity inventory/credential-source integration and authenticated late-outcome evidence/settlement requirements. Feeding integration waits for Avery's safely committed/pushed feature. The current Java refresher remains **Lesson 7 / TCH-005 SELECT/FROM/WHERE**. The review lookup provides optional combined-filter reading; IAM, SQL triggers and distributed recovery are supporting context rather than new learner assignments.

References checked 2026-12-30: [ECS task identity](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/task-iam-roles.html), [Secrets Manager identity policies](https://docs.aws.amazon.com/secretsmanager/latest/userguide/auth-and-access_iam-policies.html), [PostgreSQL locking](https://www.postgresql.org/docs/17/explicit-locking.html), [backend termination semantics](https://www.postgresql.org/docs/17/functions-admin.html). These inform offline preparation; no cloud account is accessed.
