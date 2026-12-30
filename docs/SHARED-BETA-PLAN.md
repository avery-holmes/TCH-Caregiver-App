# PostgreSQL and shared iPhone beta checkpoint

Delivery update 2026-12-30: [the prototype delivery roadmap](PROTOTYPE-DELIVERY-ROADMAP.md) now controls sequencing. Deliver the offline fictional build first; this dated PostgreSQL plan is background for Milestone B. Main includes #41; the old draft/main hashes below describe the earlier checkpoint. Avery is now at TCH-009F, and advanced credential orchestration is deferred from prototype delivery.

Date: 2026-11-29. This plan supersedes the earlier H2/owner-only release direction. Synthetic data only; no infrastructure creation, deployment, build submission, tester invitations or real-data approval is authorized by this document.

## Starting state and dependencies

- Main: `45dd291`.
- Draft #17: `codex/issue-4-demo-onboarding`, `1d0e997`, targets main.
- Draft #20: `codex/issue-16-signin-child-onboarding`, `3cc00de`, targets #17's branch.
- Draft #22: `codex/issue-21-feeding-ui`, `9f27955`, targets #20's branch.
- This branch: `codex/postgresql-shared-beta`, based on #22. None of these drafts is merged automatically.
- Original checkout: `C:/Users/Avery/Documents/TCH-Caregiver-App`, still on #20's branch with uncommitted `app.json`, `package.json`, `package-lock.json` SDK 58 changes. This work uses the committed SDK 57 baseline and preserves those edits.
- Existing backend: `server/`, Spring Boot 3.5.16, Java 21, Maven, JdbcTemplate, cookie/CSRF sessions. One owned child per account; photo bytes in database. No feeding endpoint.
- Existing feeding UI is fictional, memory-only practice. Issue #18 includes event work that remains blocked on Avery's feeding implementation.

## File and feature ownership

| Owner | Files / responsibilities |
| --- | --- |
| Avery, Java learning chat | `server/src/main/java/care/tch/beta/FeedingRepository.java`, `FeedingService.java`, `FeedingController.java`, `FeedingRequest.java`; response records chosen in the learning chat; existing `FeedingServiceTest.java`; `server/src/main/resources/db/migration/V3__create_feeding_event.sql` after contract agreement. Updated 2026-12-13: his temporary `/api/feedings/validate` endpoint remains his implementation |
| Codex | `server/pom.xml`; application profiles; V1 core and V2 membership/invitation migrations; PostgreSQL test support; existing account/profile/photo persistence compatibility; care-circle authorization and invitation infrastructure; broader automated testing/CI. New feeding integration/API/database test classes follow review of Avery's committed feature; do not edit/duplicate his implementation or existing local unit tests |
| Codex | Authenticated shared-child selection and invitation/member UI; explicit permission/failure states; frontend tests; provisional feeding contract documentation, without an endpoint adapter until agreement |
| Codex, proposal only | Container files, AWS architecture/IaC proposal and cost model; TestFlight-compatible EAS configuration and physical-device test checklist |
| Explicit user approval | Any paid resources, public endpoints/deployment, EAS builds/submission/distribution, real-data release |

No previous 1–120-minute exercise becomes a clinical validation rule. No independent backend is created. Supporting code changes occur only in this isolated branch.

## Migration sequence

1. Replace the H2 runtime dependency with PostgreSQL JDBC and Flyway's PostgreSQL support. Require database URL/user/password through environment variables. Disable legacy SQL initialization and Flyway clean/baseline-on-migrate.
2. V1 creates `caregiver_account` and `child_profile` with UUID keys, timezone-aware timestamps, and `BYTEA` photos. It does not import or open the old H2 database.
3. V2 creates care-circle memberships and hashed, expiring, recipient-account-bound invitations. Backfill OWNER memberships for profiles already present in PostgreSQL V1. Preserve the original one-owned-child limit; shared-child selection is access navigation, not a broad multi-child feature.
4. V3 is reserved for Avery. Do not create an empty placeholder migration, feeding table, Java record, or endpoint.
5. Future infrastructure/session migrations must use separately coordinated versions after V3; do not claim scalable persistent sessions before implementing and testing them.

## Permission policy

OWNER manages membership/invitations and edits profile/photos. CONTRIBUTOR reads profile/photos and is eligible to add future care events. VIEWER reads only. All roles and child scope are enforced on the server. Last-owner removal/demotion is blocked. Revocation immediately affects subsequent requests, including existing signed-in sessions.

Initial invitations target an already registered account by its normalized email and immutable account ID. Tokens are random, hashed at rest, single-use, expire, and are accepted through an authenticated POST. Manual token delivery is for synthetic testing only; it does not prove email ownership or legal guardianship. Verified email/identity and recovery remain release gates before real information.

## AWS architecture and budget assumptions

Propose us-east-1, subject to region/version/capacity verification at approval time. HTTPS ingress terminates at the Express Mode managed ALB; Fargate tasks use a dedicated task security group; private RDS accepts PostgreSQL only from that group and a reviewed migration task. ECR stores immutable scanned images. Secrets Manager supplies task database credentials. Encrypt storage/backups and retain bounded CloudWatch logs without payload/token logging. Use separate execution, application and infrastructure IAM roles.

Planning allowance, not a quote: **USD 110–180/month** for one small always-on synthetic environment, 730 hours, one 1-vCPU/2-GiB Fargate task, a small single-AZ RDS instance and 20-GiB storage, low traffic, ALB, one NAT gateway/egress path, IPv4, logs, secrets and ECR. Single-AZ is not high availability. Additional tasks/AZs, NAT gateways/endpoints, transfer, backups, CPU credits and observability can increase cost. No free-tier or credits assumed. An itemized estimate and configuration review must precede approval.

Express Mode creates ALB/scaling/network resources: review the generated configuration and subnet/ingress behavior rather than assuming it is private. Subsequent documentation review confirmed that private Express subnets create an internal ALB; the concrete initial proposal in `AWS-SHARED-BETA.md` uses public Express tasks with restricted ALB-only ingress and private RDS, avoiding NAT and lowering the planning allowance to 80–150/month. The paragraph above records the initial conservative checkpoint, not a cost approval. Do not use App Runner. No AWS credentials, resource creation, or deployment are needed for this preparation.

Sources checked on the checkpoint date: [Express Mode resources](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/express-service-work.html), [CloudFormation ExpressGatewayService](https://docs.aws.amazon.com/AWSCloudFormation/latest/TemplateReference/aws-resource-ecs-expressgatewayservice.html), [Fargate](https://aws.amazon.com/fargate/pricing/), [ALB](https://aws.amazon.com/elasticloadbalancing/pricing/), [RDS PostgreSQL](https://aws.amazon.com/rds/postgresql/pricing/), [VPC](https://aws.amazon.com/vpc/pricing/).

## Ordered path to TestFlight

1. PostgreSQL/Flyway foundation, isolated PostgreSQL integration tests and migration/backfill tests.
2. Issue #18 membership/invitation foundation and authorization/revocation tests.
3. Shared-child navigation and explicit loading/retry/permission states; no automatic offline upload.
4. Agree feeding IDs, child scope, author identity, timestamp/timezone/DST, quantities, idempotency and error contract with Avery. He implements/tests the Java feature; then review frontend integration.
5. Review infrastructure/IaC, exact costs, account region, domain/TLS, backup/restore, secrets/IAM and session strategy. Obtain explicit deployment approval.
6. Approve and deploy a synthetic HTTPS environment, then run multi-session and migration/restore smoke tests.
7. Prepare Apple Developer membership/App Store Connect app, EAS project and signing. Approve build execution. Physically test iPhone login/restore/background/restart/expiry/logout, network interruption, photo access and two independent caregiver sessions. Browser/Jest/bundle checks do not prove native cookie persistence.
8. Approve TestFlight submission and any external tester invitations after required Apple beta review. Michelle and Jake use separate accounts; initial testing remains fictional until documented real-data approval.

Apple references: [enrollment](https://developer.apple.com/programs/enroll/), [TestFlight](https://developer.apple.com/testflight/). Expo: [iOS production builds](https://docs.expo.dev/build/setup/), [submission](https://docs.expo.dev/submit/ios/).

## Immediate safe work and known prerequisites

Safe now: isolated branch, PostgreSQL dependencies/profiles/migrations, container-based test support and local Compose configuration, membership/invitation implementation/tests, frontend navigation and build/configuration documentation. No Docker/PostgreSQL executable was found on this Windows machine at assessment time. Compilation/unit/frontend checks can run locally; PostgreSQL integration tests require an actual isolated PostgreSQL runtime and must not silently skip or fall back to H2. CI can provide that environment.

Physical iPhone validation, an agreed feeding API, paid-resource approval, Apple/EAS credentials and a real-data gate remain distinct dependencies. They must be reported honestly rather than represented as completed by preparation files.
