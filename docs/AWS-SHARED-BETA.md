# AWS shared-beta proposal — approval required

Prepared 2026-11-29. No AWS CLI credentials were requested, resources created, images pushed, stacks validated in an account, or endpoints deployed. This is a reproducible design/IaC proposal for review, not a hosted application or a security certification. The original local service and learning checkout are preserved.

Updated preparation 2026-12-13: `infra/aws/data-image.proposal.json` now provides a separately gated RDS/ECR proposal, alongside the Express service proposal. Both receive offline schema and safety checks in CI. Network/IAM/KMS, role bootstrap, registry scanning and hosted runtime requirements remain unimplemented or unverified; see [operational readiness](OPERATIONAL-READINESS.md). Costs below retain their original date and are not refreshed or approved.

## Architecture

```mermaid
flowchart LR
    Phone[Two TestFlight iPhones] -->|HTTPS| ALB[Express Mode managed ALB]
    ALB -->|restricted task port| App[Existing Spring Boot on Fargate]
    App -->|TLS verify-full / 5432| DB[(Private RDS PostgreSQL)]
    ECR[ECR immutable image] --> App
    Secrets[Secrets Manager] -->|task startup injection| App
    App --> Logs[CloudWatch bounded logs / alarms]
```

Target us-east-1, subject to verifying ECS Express Mode, chosen RDS version/class, AZ capacity and account quotas before approval. App Runner is excluded. Keep synthetic and future real-data environments in separate accounts/stacks/secrets.

### Reproducible stack sequence proposed

1. **Network stack:** dedicated VPC, two public Express application/ingress subnets with Internet Gateway and two isolated database subnets across two AZs. AWS documents that Express public subnets create an internet-facing ALB and public task IPs; private subnets create an internal ALB that personal iPhones cannot reach. Initial proposal therefore uses public task interfaces with **no direct public app-port ingress**, only the managed ALB security-group path, and private RDS. Database subnets have no internet default route. Enable DNS and review bounded VPC flow logs. If private task interfaces are required later, review a documented supported ingress design separately; do not assume Express's single subnet setting separates public ALB from private tasks.
2. **Data/image stack:** ECR immutable tags, reviewed registry-level scanning and untagged-image lifecycle; encrypted RDS PostgreSQL gp3, non-public, 20-GiB initial storage and bounded autoscaling, deletion protection, seven-day automated backups/PITR, retained manual/final snapshots and an actual restore drill. Choose Single-AZ only for an explicitly synthetic low-availability environment. Use current supported PostgreSQL 17 minor compatible with Flyway/local tests; verify RDS availability rather than assuming local image version exists in RDS.
3. **Credentials/bootstrap:** RDS-managed master credential in Secrets Manager, accessible only to reviewed bootstrap/migration administration. Create separate schema-migration and runtime database roles. Runtime gets only required data access, not database/superuser/DDL privileges. Run Flyway as a controlled migration task before runtime rollout; disable runtime migration after that production workflow is implemented. A migration failure stops deployment. No H2 import.
4. **Application stack:** ECR image digest, execution role, minimal application role, Express infrastructure role, explicit public Express subnets and restricted task SG, reviewed managed ALB/TLS configuration, and CloudWatch log group/alarms. The concrete Express service proposal is `infra/aws/express-service.proposal.json`; it takes reviewed networking/IAM/database-secret outputs as parameters. It deliberately cannot create a service with its default approval/runtime-readiness values. The proposed one-task autoscaling limit avoids the default twenty-task cap; canary replacement can still overlap tasks and requires session validation.
5. **Post-deployment evidence:** confirm actual generated ALB/task routes and SGs, database TLS identity validation, no public database route, session behavior across replacement/scaling, no sensitive logs, backup recovery and the synthetic two-account smoke test. No tester distribution until the separate device/build approval gate.

Each stack requires explicit approval and a reviewed CloudFormation change set before execution. These steps do not authorize creation. The data/image template is an offline-validated proposal; network/IAM/KMS remain design specifications requiring reviewed external outputs. Neither data nor Express template is a one-command production stack.

## Network and IAM rules

- Internet ingress: approved HTTPS 443 at ALB only. Disable/redirect HTTP after the managed listener/certificate behavior is verified. TLS minimum policy/domain/ACM validation and origin policy are review decisions.
- Task ingress: application port 8090 from the ALB SG only; no CIDR-wide app-port rule despite public task interfaces. Explicit reviewed Express subnets and task SG supplied; inspect every generated/attached SG because a supplied SG can add another ingress path. Public task IPs do not authorize direct access.
- Database ingress: TCP 5432 from application and controlled migration task SGs only, never `0.0.0.0/0`, a developer IP or public ALB SG. DB subnet group spans isolated subnets; `PubliclyAccessible=false`; require TLS with `rds.force_ssl`.
- PostgreSQL URL: `sslmode=verify-full` with a reviewed RDS CA bundle in the image, correct DNS hostname and rotation plan. Encryption without server certificate verification is insufficient.
- Execution role: image pull, designated log stream and `secretsmanager:GetSecretValue` for the runtime secret only; `kms:Decrypt` limited to its key/context when needed. Do not provide master credentials to app tasks.
- Application role: empty until an actual AWS SDK permission is required. Injected secrets do not justify a wildcard task role.
- Express infrastructure role: ECS trust plus the documented `AmazonECSInfrastructureRoleforExpressGatewayServices` policy, with the generated resource scope reviewed. Execution/task roles trust `ecs-tasks.amazonaws.com`. Deployment role `iam:PassRole` limited to those roles/services; no account-admin key in GitHub.
- Future CI deployment: short-lived GitHub OIDC with repository/ref/environment conditions and environment approval. Current CI only tests/builds locally on the runner; it deploys nothing.

## Monitoring, backup and lifecycle

CloudWatch application logs with bounded retention (initial proposal 14 days), task CPU/memory/restarts, ALB unhealthy targets/5xx/latency, and RDS free storage/connections/CPU alarms. Configure explicit billing budgets and alerts before creation. Do not log bodies, photos, passwords, session cookies, CSRF or invitation tokens, emails or care notes. Review request/access logs separately for identifiers/query strings. No secrets in CloudFormation outputs or Expo public variables.

RDS encryption at rest and encrypted backups; review KMS ownership/access/retention/deletion. Define seven-day PITR as an initial synthetic assumption, then prove restore into a separate private database. Record downtime, RPO/RTO, rollback versus roll-forward, snapshot retention costs and a deletion/export policy. Data deletion does not automatically remove backups; define retention before real use.

## Cost assumptions — estimate, not a quote

730 hours/month, Linux x86, one 1-vCPU/2-GiB Fargate task, low request rate, one small Single-AZ RDS instance, 20-GiB gp3, two ALB public IPv4 addresses plus one task IPv4, small ECR/log/secret usage, no credits/free tier/commitment discounts. Public Express tasks avoid a NAT gateway in this initial proposal. Re-price in AWS Pricing Calculator and review generated resources before approval.

| Item | Monthly USD planning allowance | Basis / variability |
| --- | ---: | --- |
| Fargate task | ~36 | 730 × (0.04048 vCPU-hour + 2 × 0.004445 GiB-hour), from AWS's us-east-1 example rates |
| ALB | 17–25 | ~16.43 base at 0.0225/hour plus LCU traffic |
| RDS compute + 20-GiB storage | 20–40 | Allowance only; exact engine/class/Single-AZ price not quoted/validated for this account |
| NAT gateway | 0 in initial proposal | Optional later private-task design adds ~33/gateway at a 0.045/hour planning assumption, plus processing/cross-AZ/IP costs |
| Public IPv4 | ~11 | Three addresses at 0.005/hour assumption; actual managed count may differ |
| Logs/alarms/ECR/secrets/backups/transfer | 5–25+ | Usage, retention, snapshot excess, API requests, CPU credits and network transfer vary |
| **Initial public-task budget range** | **80–150** | Not an upper cap; scaling, Multi-AZ, networking and traffic can exceed it |

The first checkpoint's conservative 110–180 allowance included a NAT gateway. Documentation review established the Express subnet/ALB coupling; the concrete initial proposal excludes NAT and keeps RDS private. A second task adds compute/IP cost; any later NAT adds hourly/processing/IP cost; Multi-AZ changes RDS cost. PrivateLink endpoints have hourly/data charges, so they are not automatically cheaper. Domain registration, Apple membership (published USD 99/year), EAS plan/build charges, tax/support and real-data security work are outside this estimate. A stopped app does not stop ALB/RDS/storage charges.

## Known runtime blockers before deployment approval

- Current `SecurityConfig` startup guard rejects hosted profiles; no hosted profile is enabled by this change. Secure cookies and CSRF must remain enabled, with reviewed proxy headers/origin configuration.
- Current sessions are process-memory. Express Mode auto-scaling/rolling replacement cannot be called ready without shared-session implementation/testing or an explicitly reviewed constrained single-task synthetic policy. Do not assume sticky sessions solve restart/durability.
- No public health/readiness endpoint or hosted readiness policy has been implemented. The template's proposed readiness path must be implemented and reviewed before its runtime-readiness parameter can be enabled.
- RDS CA bundle, runtime secret bootstrap/rotation and least-privilege DB grants are not deployed. The container source is prepared; no hosted image or ECR repository exists.
- Feeding routes/schema/Java records are Avery's work; V3 is reserved. No fictional UI record is posted to a server.
- Verified identity/email/recovery, audit/lifecycle, privacy review and real-data release approval remain open.

## Sources

Checked 2026-11-29: [Express resources/defaults](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/express-service-work.html), [CloudFormation resource](https://docs.aws.amazon.com/AWSCloudFormation/latest/TemplateReference/aws-resource-ecs-expressgatewayservice.html), [container/secrets properties](https://docs.aws.amazon.com/AWSCloudFormation/latest/TemplateReference/aws-properties-ecs-expressgatewayservice-expressgatewaycontainer.html), [Express infrastructure policy](https://docs.aws.amazon.com/aws-managed-policy/latest/reference/AmazonECSInfrastructureRoleforExpressGatewayServices.html), [RDS TLS](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/UsingWithRDS.SSL.html), [Fargate pricing](https://aws.amazon.com/fargate/pricing/), [ALB pricing](https://aws.amazon.com/elasticloadbalancing/pricing/), [RDS pricing](https://aws.amazon.com/rds/postgresql/pricing/), [VPC pricing](https://aws.amazon.com/vpc/pricing/).
