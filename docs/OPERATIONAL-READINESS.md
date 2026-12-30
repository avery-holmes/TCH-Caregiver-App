# Synthetic beta: operational preparation

Priority update 2026-12-30: follow [the delivery roadmap](PROTOTYPE-DELIVERY-ROADMAP.md) and [minimum hosting checklist](MINIMUM-SYNTHETIC-HOSTING.md). Milestone A is offline and needs no AWS. Milestone B reuses the tested auth/PostgreSQL/session foundation with constrained hosting; speculative metadata-reader/credential coordination work is deferred. All existing tests/gates remain; no real-data or deployment permission is implied.

Identity/recovery update 2026-12-30: [dedicated metadata-reader identity and uncertain review](HOSTED-IDENTITY-UNCERTAIN-RECOVERY.md) provides a disabled IAM proposal and disposable quarantine/session-interruption tests. Live workload credentials, authenticated late receipts, settlement, hosted validation and deployment remain gates. Merging the preparation files does not approve cloud use or provision a role.

Read-only provider/recovery update 2026-12-29: [offline SDK translation and receipt/fresh-proof contracts](READ-ONLY-PROVIDER-RECOVERY-CONTRACTS.md) are tested in isolation. A pinned test-only SDK uses a replacement HTTP engine with no sockets. No live client, operational attempt schema, secret-value handler, dispatcher or retry loop is installed. Native hosted transport/identity policy and uncertain-action settlement remain gates.

Updated 2026-12-13. These are offline proposals and tests, **not deployment approval**. No AWS credentials, account validation, provisioning, image push, paid resources, or patient data are involved. Static checks cannot verify actual network isolation, permissions, service quotas, recovery, or hosted application behavior.

Additional preparation 2026-12-14: [shared sessions and database roles](SESSION-AND-DATABASE-ROLES.md) defines restricted identities, disposable-only bootstrap SQL, permission tests and an isolated session repository proof. No hosted session/bootstrap is enabled. The runtime secret seed names proposed login `tch_app_login_a`; its NOLOGIN group is `tch_runtime`.

## Prepared artifacts

Credential/readiness extension: [CREDENTIAL-BOOTSTRAP-READINESS.md](CREDENTIAL-BOOTSTRAP-READINESS.md) documents disabled login bindings, actual rotation/TLS tests, opt-in status-only readiness and separate proposed app/session secrets. Hosted startup, credential application, CA bundle/proxy policy and deployment approval remain blocked.

Follow-up 2026-12-29: [activation/HTTPS preparation](CREDENTIAL-ACTIVATION-HTTPS.md) adds a disposable-only password/LOGIN transaction rehearsal and pinned public regional roots with offline/image verification. It prepares the previously missing CA file, not an approved RDS endpoint or hosted runtime. The linked document supersedes earlier missing-bundle statements and records operational secret/version recovery, proxy/throttle and device gates still outstanding.

[Version-pinned recovery preparation](VERSION-PINNED-CREDENTIAL-RECOVERY.md) now tests metadata pinning, a disposable checkpoint journal and recovery decisions after lost responses. It does not satisfy the operational journal, IAM/secret adapters, fenced coordinator or recovery release gates.

[Coordinator ownership/evidence preparation](COORDINATOR-OWNERSHIP-EVIDENCE.md) adds disposable DB-timed claims and fresh read-only evidence checks. It controls journal writes only; remote action fencing, bounded provider IO, operational privileges and deployment remain separate work.

[Provider deadline/metadata preparation](PROVIDER-DEADLINES-METADATA.md) adds finite provider wait/capacity and cancellation boundaries plus read-only metadata contracts. Native HTTP/SDK deadlines, live transport, bounded pagination and credential action dispatch remain unimplemented; this is not hosted readiness.

[Pagination/local transport conformance](PAGINATION-TRANSPORT-CONFORMANCE.md) now prepares bounded metadata pagination and tests native JDK HTTP waiting/cancellation against a local projection server. This supersedes the missing-pagination statement above; signed AWS transport, hosted TLS and external actions remain unimplemented.

Updated 2026-12-23: [runtime sessions/HTTPS](RUNTIME-SESSIONS-HTTPS.md) promotes credential-free sessions into default-off local wiring. Direct loopback TLS is tested; hosted/mixed profiles and remote DB URLs remain rejected. This does not satisfy AWS gates or authorize provisioning/deployment.

| Artifact | Prepared behavior | Still required |
| --- | --- | --- |
| `infra/aws/data-image.proposal.json` | Private, encrypted PostgreSQL 17 proposal; forced TLS; seven-day backups; deletion protection/final snapshots; generated runtime secret; immutable encrypted ECR repository | Reviewed VPC/subnets, app/migration SGs and KMS key; exact supported minor/class/costs; role bootstrap; registry scanning; actual RDS recovery |
| `infra/aws/express-service.proposal.json` | Digest-only image, runtime secret selectors, hostname-verified database TLS URL, bounded task count | Existing runtime rejects hosted profiles; CA bundle, proxy/cookies, readiness, IAM, shared sessions and network review |
| `infra/aws/verify-proposals.mjs` | Repository-specific gate truth-table and database/secret/image guardrails; safe counts/status messages | Complements schema lint; not a general CloudFormation security analyzer or authorization to deploy |
| CI infrastructure job | Node guardrail regression tests and pinned `cfn-lint` schema validation, without AWS credentials | No deploy action; no live cloud smoke tests |

All proposed resources and outputs require **both** explicit approval and reviewed runtime readiness in `us-east-1`. Default parameter values disable resource creation. The readiness checker always reports `deploymentReady: false`: changing template parameters cannot satisfy actual review gates. Conditions protect creation; they do not replace IAM, approvals, change-set review or careful management of an existing stack. Never update a deployed stack to disabled conditions casually: CloudFormation may remove its resources, subject to retention/snapshot policies.

The data proposal imports network and KMS resources rather than assuming subnet IDs prove isolation. Supply two isolated DB subnets across AZs with reviewed route tables, a dedicated VPC and app/migration security groups. Database ingress accepts only those two groups on TCP 5432. Its explicit narrow egress avoids a default allow-all rule; stateful response traffic does not need a separate outbound rule. Review any engine/extension outbound requirement separately. App tasks must accept ingress only from the managed ALB SG, despite Express public task interfaces. No public database or developer-IP rule is proposed.

The proposal creates an RDS-managed administrative secret and a separately generated runtime-login secret. **Generating a secret does not create a PostgreSQL role or grants.** A reviewed bootstrap/migration task must create separate migration/runtime roles, grant only required access, synchronize credentials and define rotation/recovery. The runtime task must never receive master credentials or DDL privileges. Avoid printing secret values, embedding them in SQL/scripts, or exposing them through outputs/CI. Outputs contain only the DB hostname, runtime secret ARN and repository URI.

ECR tagged releases are immutable and retained; lifecycle expiry applies only to untagged images after 14 days. Registry-level scanning must be reviewed before any image push. This proposal deliberately does not claim scanning is configured through the deprecated per-repository scanning property. Retained repositories, secrets, snapshots, logs and automated backups still incur charges after other resources stop; deletion protection and retention are recovery controls, not a cost cap. Review an approved teardown/retention plan separately.

## Run locally without AWS

From the repository root, Node 24:

```powershell
node --test infra/aws/verify-proposals.test.mjs
node infra/aws/verify-proposals.mjs
```

The first command tests representative unsafe mutations; the second prints a JSON report. Static safety failures exit 1; static success exits 0 while reporting blocked deployment. `node infra/aws/verify-proposals.mjs --release-check` deliberately exits **2** when static checks pass because actual release gates remain unverified. Do not use normal static success as a deployment gate.

For schema validation, Python 3.12+ in an ignored, isolated environment (no application dependencies change):

```powershell
python -m venv .tools/cfnlint-venv
& ./.tools/cfnlint-venv/Scripts/python.exe -m pip install -r infra/aws/requirements-ci.txt
& ./.tools/cfnlint-venv/Scripts/cfn-lint.exe --regions us-east-1 --template infra/aws/express-service.proposal.json infra/aws/data-image.proposal.json
```

Installing tooling requires public package access; linting the checked-in templates uses local schemas, not an AWS account. CI creates an equivalent temporary environment on Linux. `cfn-lint` is pinned as development validation tooling, not added to npm, Java or the application image. Do not run `aws cloudformation deploy`, create a change set, push images or enable either gate as part of these checks.

## Release gates and evidence needed

1. **Explicit authorization and cost review:** current regional engine/class availability, quotas, calculated costs, budget/alerts and named approval before any paid resources or deployment. Existing November cost estimates are dated planning notes, not refreshed quotes.
2. **Reviewed account/network/IAM/KMS:** isolated database routes, every generated ALB/task SG, TLS listener/certificate, least-privilege secret/key access, GitHub OIDC scope and registry scanning. Offline schema success proves none of these actual account properties.
3. **Database bootstrap and migration:** one controlled Flyway task using a migration role; runtime role restricted to required data; rotation/recovery tested; failed migration stops rollout. Preserve Avery's V3 ownership. No H2/real-data import. Current app startup migrations must be replaced by the reviewed workflow before hosting.
4. **Hosted application:** implement/review hosted startup configuration, secure proxy/cookie/origin handling, RDS CA bundle, and a minimal readiness policy that does not reveal internals. Current process-memory sessions do not survive replacement; a shared-session strategy needs implementation and tests, including CSRF and revocation. A single-task bound still permits deployment overlap and does not solve session loss.
5. **Recovery and operations:** approved encrypted RDS snapshot/PITR restore drill into a separate private target; verify permissions, TLS, restored schema/data and recovery objectives. CI's disposable `pg_dump`/`pg_restore` test is useful but is not RDS recovery evidence. Review logs/redaction, alarms, credential rotation and synthetic rollback/roll-forward procedure.
6. **Devices and release/privacy:** physical-device authenticated multi-caregiver tests, Apple/EAS distribution requirements and security/privacy review before real information. Frontend feeding records remain fictional and disconnected; backend feeding integration awaits Avery's committed feature and review. See `TESTFLIGHT-READINESS.md` and `FEEDING-API-CONTRACT.md`.

## Proposed review sequence

Keep draft PRs stacked: PostgreSQL foundation #23 → hardening #24 → agreed feeding adapters #25 → operational readiness. Review/merge only when Avery explicitly authorizes. First review the existing test evidence and contract; then the network/IAM/bootstrap/session designs, without provisioning. Add hosted runtime/session changes in a separate reviewed PR when the design is settled. Connect feeding only to a real persistent endpoint with membership/idempotency tests; the learning validation endpoint never backs Save Feeding.

Sources checked 2026-12-13: [CloudFormation RDS instance](https://docs.aws.amazon.com/AWSCloudFormation/latest/TemplateReference/aws-resource-rds-dbinstance.html), [ECR repository and scanning deprecation](https://docs.aws.amazon.com/AWSCloudFormation/latest/TemplateReference/aws-resource-ecr-repository.html), [cfn-lint offline validation](https://github.com/aws-cloudformation/cfn-lint). See `AWS-SHARED-BETA.md` for the earlier reviewed architecture and dated cost assumptions.
