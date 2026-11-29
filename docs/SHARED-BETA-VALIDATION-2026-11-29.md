# PostgreSQL and shared-caregiver validation checkpoint

Branch: `codex/postgresql-shared-beta`. [Draft PR #23](https://github.com/avery-holmes/TCH-Caregiver-App/pull/23), stacked on draft #22 → #20 → #17. Nothing merged/deployed/distributed. This records synthetic development evidence, not approval for real patient information.

## Implemented

- Existing `server/` Spring Boot service now targets PostgreSQL through environment-provided credentials and Flyway. H2 runtime/schema auto-initialization removed from this branch; old H2 files in the original checkout were not imported or deleted.
- V1: UUID account/profile tables, TIMESTAMPTZ, BYTEA photos. V2: memberships/invitations and PostgreSQL owner backfill. V3 and all feeding Java implementation/tests remain Avery's assignment.
- Separate accounts, OWNER/CONTRIBUTOR/VIEWER access, owner-only profile/photo changes and sharing administration, immediate subsequent-request revocation, last-owner protection and serialized mutations.
- Random recipient-account-bound invitation tokens hashed at rest, 24-hour expiry, single use, replacement/revocation, no raw token listing or URL token transport. Manual token handoff is synthetic testing only, not email verification.
- Shared-child selection, membership/role/invitation controls, explicit errors/retry/loading, permission-aware profile/photo controls, and cleanup of late invitation responses after leaving.
- Local Compose configuration plus an optional Windows portable PostgreSQL helper. The helper was exercised both for fresh initialization and reconnection without reinitializing data.
- Non-root container preparation and CI build verification. Review-only AWS architecture/cost/Express CloudFormation proposal and gated TestFlight profile/configuration. No credentials/signing files/binaries/database files committed.

## Executed checks

| Check | Actual result |
| --- | --- |
| `npm run typecheck` | Passed |
| `npm test -- --ci --runInBand` | **163 tests, 19 suites passed** after the final account-switch regression addition |
| Local Java `./mvnw.cmd -B -ntp -Dtest=PhotoAndThrottleTest test` with Java 21 | 2 unit tests passed; all Java/test sources compiled; not PostgreSQL integration execution |
| GitHub Actions PostgreSQL `bash ./mvnw -B -ntp verify` | **25 Java tests passed, none skipped**: 15 existing API tests, 7 sharing tests, 1 migration/backfill test, 2 unit tests |
| CI `docker build --tag tch-shared-beta-ci ./server` | Passed; no image push/deploy |
| Local `./mvnw.cmd -B -ntp -DskipTests package` | Passed for browser runtime; this command skips tests and is not counted as test evidence |
| Expo export, all platforms | Web/Android/iOS bundles exported with `--no-bytecode` to ignored `dist/shared-beta-preview`; not installed/release builds |
| EAS/CloudFormation JSON parsing | Passed locally; app-config guard tests passed; no AWS account-side schema/change-set validation or EAS build/submission |
| Git diff validation | `git diff --check` passed; final staged/committed check performed before publication |

The passing infrastructure/backend CI run before the final frontend/helper checkpoint is [run 19](https://github.com/avery-holmes/TCH-Caregiver-App/actions/runs/46314058316) at `fd15f3b`. The PR shows checks for the latest published commit. No backend implementation changed after that run; final frontend/helper changes receive their own CI run.

The first container build failed because the Temurin builder did not include unzip; Maven Wrapper selected a tar archive but correctly rejected its mismatch against the pinned zip SHA-256. Installing unzip in the build stage preserved checksum verification and fixed the build. No checksum/verification bypass was used. The new shared-care test suite has a scoped 60-second timeout for cold React Native platform-module transforms on Windows; the final full suite passed. The pre-existing SafeAreaView deprecation warning remains.

## Actual local PostgreSQL/browser walkthrough

The official EDB PostgreSQL 17.12 Windows archive was downloaded into ignored tooling and verified against its published SHA-256 before execution. Runtime/data are isolated in this worktree; no system PostgreSQL service/PATH or original checkout was modified. A local-only random password is protected with Windows DPAPI in an ignored file and supplied to the app through environment variables. It is never committed or printed.

- PostgreSQL: loopback 5433; database `tch_synthetic`.
- Existing service, new branch build: loopback 8091; Flyway applied V1 then V2 to the empty PostgreSQL database.
- Isolated app: `http://127.0.0.1:8084/`; API `http://127.0.0.1:8091`; matching explicit CORS origin. Original 8083/8090 processes were left alone. The distinct hostname separates cookies from the older localhost preview.
- Browser registered two fictional accounts with different passphrases, signed in as the owner, saved a fictional child, issued a VIEWER invitation for the already-registered recipient, hid its token, signed out, signed into that recipient account, accepted the invitation, and displayed the shared child/care circle without profile/photo editing controls.
- Refreshing and reopening account preview restored the viewer session and authorized PostgreSQL child. This is browser session evidence only, not iPhone persistence evidence.
- A screenshot with only fictional labels and no token/credential was saved outside the repository for the completion report.

Database/authorization CI also tests wrong-recipient acceptance, replay, expiry, replacement/revocation, concurrent acceptance, removed-member access in an existing session, cross-circle operations, forbidden profile/photo changes, and last-owner protection. No feeding HTTP endpoint or feeding persistence was exercised or invented.

## Preservation and ownership audit

The original checkout remains on `codex/issue-16-signin-child-onboarding`. Its three pre-existing SDK 58 edits (`app.json`, `package.json`, `package-lock.json`) remain separate from this committed SDK 57-based branch. No application dependency upgrade was included.

Twenty of the 21 previously fingerprinted original source/configuration files still match exactly, including the three Expo files. One additional original-checkout edit appeared during this work: a leading space before the package declaration in `server/src/main/java/care/tch/beta/ChildProfiles.java` (observed modified 2026-11-29 21:20:59 UTC). It was left intact, not reverted or included in this branch. The substantive PostgreSQL membership changes to this class exist only in the isolated branch. No source mutation command targeted the original checkout.

No Java feeding repository/service/controller/request/response record/test or V3 migration was created. No separate Java backend or old H2 export/import was created. No draft PR was merged, issue closed, paid resource created, public endpoint deployed, EAS build submitted or tester invited.

## Remaining release gates

1. Review the PostgreSQL/shared-role schema and [feeding contract draft](FEEDING-API-CONTRACT.md) with Avery's Java tutor. Agree IDs, child/author scope, timestamps/DST, quantities, idempotency and errors. Avery implements feeding Java/V3/tests; frontend integration follows his actual API.
2. Review [AWS preparation](AWS-SHARED-BETA.md), exact account/region/service availability and costs. Current estimate is 80–150 USD/month for the specified small synthetic public-task/private-RDS design, not a quote/cap. Network/data/IAM stacks remain a proposal; Express's public/private subnet behavior is explicitly documented.
3. Resolve hosted startup/readiness, proxy/TLS/CA/secret bootstrap, least-privilege database roles, shared-session/canary behavior, backup restore, identity/recovery/audit/lifecycle and privacy review. The existing startup guard still rejects hosted profiles.
4. Obtain explicit paid-resource/deployment approval before provisioning or endpoints.
5. Confirm Apple Developer/App Store Connect/EAS/signing setup, approve build execution, run the [physical iPhone validation matrix](TESTFLIGHT-READINESS.md), then separately approve submission/invitations. No native-device behavior is claimed by current checks.
6. Keep all beta information fictional until the documented real-data security/privacy release gate is approved.
