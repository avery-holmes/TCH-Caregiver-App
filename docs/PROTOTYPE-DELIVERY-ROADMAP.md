# Prototype delivery roadmap

Updated 2027-01-01. Delivery alignment merged in #42 (`36296f2`), following #41 (`84df3fd`). This is the current delivery plan; it supersedes infrastructure-first sequencing and old TCH-005 learning checkpoints. No deployment, resource creation, application build, submission, tester invitation or real-data activation is authorized by this document.

## Target and current evidence

Michelle and Jake receive a privately distributed, clearly fictional demo first. iPhone is prioritized; Android APK and web preparation continue. Exact device models/OS versions are pending. Avery's reply indicated Apple enrollment is in progress; active membership has not been verified. Expo account ownership was reported earlier, but no EAS project ID is configured. No signed installable binary or physical-device signoff exists.

| Area | Complete / evidenced | Remaining boundary |
| --- | --- | --- |
| Offline walkthrough | Alias setup, fictional care plan/events, local AsyncStorage, history/calendar, retry handling and responsive dashboard | Native installation, cold-start/upgrade/accessibility checks; no device-to-device sharing |
| Account/profile/sharing | Java/PostgreSQL V1/V2, password hashing, CSRF, profiles/photos, expiring recipient-bound invitations and OWNER/CONTRIBUTOR/VIEWER enforcement | Local/test runtime; hosted access and physical-phone cookie behavior not established |
| Feeding frontend | Fictional entry/history; precise contract adapters; #29 rate/notes feedback and #30 authenticated paginated history client reviewed for inclusion | No screen calls history; no persistent Save connection; no backend feeding code or V3 supplied by Codex |
| Session/security foundation | Local/test JDBC shared sessions, TLS, permissions, rollback, concurrency, archive/container and infrastructure tests | Hosted profile remains rejected; trusted ingress, RDS and actual operational identities not validated |
| Baseline CI | #41 main run: 240 Java, 36 extended session/HTTPS, 194 Jest tests, TypeScript, 54 offline infrastructure/trust tests, three template schemas | Tests are not a signed build, deployment or physical-device evidence |
| Delivery increment | #42 merged with all four CI jobs passing: offline entry/labels, demo/connected profiles, local preflight, aligned onboarding and reviewed frontend preparation | Actual build/distribution remains unperformed |
| Dependency/readiness increment | Supported SDK 58 / RN 0.88 / Jest 30 alignment; vulnerable URI chain removed; resolved delivery HTTPS/permission checks | Full CI required before merge; SDK 58 native build/device evidence still absent |

Current SDK 58 local evidence: **236 Jest tests / 25 suites**, TypeScript, online Expo alignment, pinned Doctor 20/20, demo preflight and resolved transport/permission checks for all three delivery profiles passed. Production audit: **0 high/critical, 3 moderate** build-tool flags. Full audit: 25 flags (5 high test-tool flags, 20 moderate); remaining upstream remedies/exposure are documented in [dependency readiness](DEPENDENCY-RELEASE-READINESS.md). #42's SDK 57 exports/browser checks are historical and do not validate this upgrade. No new application export or build was run.

Evidence: [#41](https://github.com/avery-holmes/TCH-Caregiver-App/pull/41), [baseline main CI](https://github.com/avery-holmes/TCH-Caregiver-App/actions/runs/52685845795), [delivery validation](PROTOTYPE-DELIVERY-VALIDATION.md). Update this roadmap with actual build IDs and device results when they exist; do not mark an estimate completed.

## Milestone A — installable fictional demonstration

**Architecture:** existing device-local demo. No AWS, server account, shared feeding API or database is required. `preview` prepares Android APK/iOS ad hoc; `demo-testflight` prepares an offline iPhone TestFlight build. The separate `testflight` profile remains connected-beta and requires an approved HTTPS origin. Development mode retains account/offline choices.

**Done means:** Michelle and Jake can install an approved signed build, see fictional-data/local-only labels, enter fictional aliases, explore/log care, reopen retained local history, and understand that records do not synchronize. Install/upgrade, permissions, keyboard, large text and accessibility smoke tests pass on actual target phones. A browser or JavaScript export does not satisfy this milestone.

| Next item | Owner | Dependency / approval | Planning effort |
| --- | --- | --- | --- |
| Delivery mode/profile/config tests and onboarding consistency | Codex | Source preparation completed in #42 | Complete; signed artifact/device evidence remains separate |
| Dependency release triage and supported SDK migration | Codex | SDK 58 source/tests complete; CI, upstream tooling findings and actual artifact/device review remain | Allow 0.5–2 days for first native regression QA/fixes after build authorization; vendor fixes have no promised date |
| Verify Apple enrollment, Expo owner/project, bundle ID and signing | Avery with guided help | Personal account/agreements; project/signing changes reviewed | 30–90 min active work after accounts are ready; vendor waiting unknown |
| Approve one signed QA build and upload | Avery authorizes; agent prepares/runs only within approval | Review source, profile, account, allowance/cost, identifiers and artifact access | Allow several hours for first build, queue and possible native fixes |
| Owner physical-device QA | Avery / available test device | Signed artifact; no family invitations yet | 1–3 hours per platform plus fixes |
| Approve private sharing/TestFlight submission and external invitations | Avery | Review metadata/compliance and device results; first external TestFlight build needs Apple review | 30–60 min setup; Apple processing/review has no promised completion date |
| Michelle/Jake walkthrough and feedback | Named testers after approval | Private artifact/group, fictional-only instructions | 20–30 min each |

**Critical path:** remaining dependency/release review + account readiness → approved signed build → owner phone QA → approved upload/private distribution → any Apple beta review → approved invitations → tester installation. Feeding persistence and cloud infrastructure are not on this path. Android can be installed privately from an approved APK without a Play Store release; iPhone TestFlight needs Apple membership/App Store Connect. Ad hoc iOS is an alternative requiring registered devices, not a way around signing/enrollment.

Planning range: roughly 1–3 engineering days after account/build authorization for release review, first signed artifact and QA/fixes, excluding vendor waiting. The SDK migration is source-tested; native regressions remain unknown. The date Michelle/Jake can install cannot be promised until enrollment, signing, build outcome and review are known.

## Milestone B — shared connected beta

**Architecture direction:** one API service/task initially, private managed PostgreSQL, public HTTPS ingress with private task/database access, standard injected runtime credentials, and the already-tested JDBC session store for restart/rolling-deploy continuity. Keep scale bounded to one; reusing tested sessions avoids relying on a memory-only session exception. No custom secret-rotation coordinator or live metadata-reader SDK is required to serve the beta. See [minimum hosting checklist](MINIMUM-SYNTHETIC-HOSTING.md).

Done means two physical devices use separate fictional accounts, create/access a child profile, accept a targeted invitation, enforce roles, and see server-confirmed persistent feeding records after an explicit refresh/reopen. Initial synchronization is API reads/manual refresh; no real-time push system is required. No silent offline upload/retry queue is introduced. TestFlight is the iPhone distribution path.

| Work | Status / owner | Dependency | Planning effort after inputs are ready |
| --- | --- | --- | --- |
| Feeding Java classes, existing tests and V3 | Avery; not implemented here | Current SQL course, then his safely committed/pushed implementation | Avery expects to begin in 1–2 focused sessions; completion is not estimated for him |
| Review actual API/schema against agreed contract | Joint reviewed integration | Avery's saved branch; no copied local files | 0.5–1 day |
| Persistent create/history UI, author/child isolation, errors and idempotent acknowledgement handling | Codex | Reviewed Java API; current adapters/history client are preparation only | 1–3 days |
| Feeding API/database/authorization/rollback/idempotency integration tests | Codex | Actual implementation, not a shadow backend | 1–2 days, overlaps frontend work |
| Hosted startup/proxy/HTTPS/readiness and restricted database bootstrap preparation | Codex | Explicit reviewed environment contract; current hosted startup is blocked | 2–4 days |
| Approve account/region, current AWS cost plan, deployment and migration execution | Avery | Concrete reviewed configuration/checklist, including V3 from his feature | Decision time; no resources created by preparation |
| Synthetic hosted smoke, backup/recovery and native session/photo tests | Codex + Avery/device | Approved environment and integrated API | 1–3 days |
| Connected TestFlight build and tester onboarding | Avery approves; agent prepares | HTTPS origin, native validation, account/signing and submission approvals | Several hours engineering plus build/vendor waiting |

Planning range: approximately 5–10 engineering days **after** Avery's API and hosting/account decisions are ready, with parallel work and native/API compatibility contingency. This excludes his learning time and external approval queues. No live hosted environment or shared feeding feature is claimed complete.

## Milestone C — real caregiver information

Blocked pending explicit authorization and security/privacy/operational review of identity/recovery, guardian/child access and consent, retention/deletion, photo handling, logging/audit, monitoring, incident response, backups/restore, credential rotation and clinical/product meaning. Review actual deployed controls and dependencies, not just static proposals. There is no HIPAA-compliance or clinical-safety claim. Estimate only after that review is scoped; this is not a two-day extension of the fictional beta.

## What blocks which milestone

| Requirement | A: offline fictional | B: hosted fictional | C: real use / scaling |
| --- | --- | --- | --- |
| Clear labels, storage reliability, install/permission/device checks, dependency release review | Required | Required | Required |
| Apple/EAS/signing/private distribution approvals | iPhone required | Required for TestFlight | Required as applicable |
| Avery's persistent feeding API/V3 | Not required | Required | Required |
| Server authentication/CSRF/roles, restricted DB, HTTPS/proxy trust, basic abuse controls | No server exposed | Required | Required and independently reviewed |
| Safe initial credential/bootstrap and manual rotation/rollback procedure | Not required | Required | Required, stronger operations review |
| One service task, JDBC sessions, bounded pools and basic readiness/monitoring | Not required | Selected constrained design | Reassess capacity/availability |
| Automated A/B credential recovery, distributed ownership/fencing, metadata-reader role | Not required | Deferred; ordinary managed credentials/manual runbook suffice | Revisit only for justified operational requirements |
| Autoscaling, multiple coordinators, real-time push sync, offline mutation queue | Not required | Deferred | Product/scale-specific, not automatic requirements |
| Live Epic/MyChart connectivity, clinical rules or public launch | Not required | Not part of this beta | Separate approved scope |

Existing infrastructure tests/proposals stay available and CI remains intact. Further speculative identity/recovery expansion is paused. Deferral does not authorize unsafe passwords, disabled TLS/CSRF, wildcard CORS, public databases or unreviewed real information.

## Learning and independent development

Current learning: **TCH-009F Independent LEFT JOIN Assessment**. Completed CRUD and INNER JOIN assessments, LEFT JOIN/NULL exercises and prior relational topics are recorded in [the learning handoff](JAVA-REFRESHER-HANDOFF.md). Aggregates/GROUP BY, basic transactions and parameterized SQL remain introductory topics. No assessment answers or feeding implementation are supplied.

Codex can finish A, prepare B hosting/distribution and frontend adapters while Avery studies. B feeding integration waits for his reviewed branch. Current learning status is user-reported; his tests/worktree have not been inspected or rerun.

## Frontend PR disposition

- #29: reviewed rate/notes feedback; matches the agreed nonclinical representation rules. Included via merged #42; stacked PR closed, branch retained.
- #30: reviewed authenticated paginated history preparation, included via merged #42; stacked PR closed, branch retained. No screen calls it or a nonexistent endpoint. Creation remains disconnected.
- #10: older monolithic UI/peer-feedback changes; scope reviewed, merge deferred. Targeted readability feedback can be addressed against the current dashboard after device QA.
- #15: broad feature/style extraction of the old app shell; scope reviewed, merge deferred to avoid a large refactor on A's critical path. Not claimed fully reviewed/superseded or silently merged.

## Avery's next personal actions

1. Complete Apple enrollment and confirm active membership; keep credentials out of chat/Git.
2. Confirm Expo owner (`aiholmes` versus team), intended EAS project and availability/ownership of `com.averyholmes.tch.demo`. No project ID is invented here.
3. Confirm Michelle/Jake device models/OS versions and one owner QA device. Keep tester emails/private device identifiers out of public issues.
4. Review the remaining dependency findings and the concrete build/signing request before authorizing a build. Approve submission and invitations separately.
5. Continue TCH-009F and the SQL foundations; safely commit/push the feeding feature when ready for integration.
6. For B, approve a fresh AWS cost/configuration plan and actual deployment separately. For C, authorize real-data use only after the required reviews.

Procedures: [tester/distribution runbook](PROTOTYPE-TESTER-RUNBOOK.md), [minimum hosting checklist](MINIMUM-SYNTHETIC-HOSTING.md), [TestFlight gates](TESTFLIGHT-READINESS.md). This roadmap is the shared status source for both development chats.
