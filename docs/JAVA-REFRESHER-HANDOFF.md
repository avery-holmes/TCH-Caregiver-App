# Java refresher aligned with TCH development

Checkpoint: 2026-12-27, reconciled with the latest available **Continue Java Security Setup** conversation. This document coordinates the hands-on Java chat with independent application work. Conversation progress is reported evidence, not a fresh inspection or execution of the learner worktree.

Infrastructure update 2026-12-23: the tested session codec is promoted into optional runtime wiring, with profile/flag gates, separate database pools, initialization checks and local HTTPS tests. The default app still uses memory sessions. See [runtime sessions/HTTPS](RUNTIME-SESSIONS-HTTPS.md); this is optional context alongside your current SQL lessons.

Infrastructure checkpoint in draft #32: [credential/readiness/TLS preparation](CREDENTIAL-BOOTSTRAP-READINESS.md) adds disabled A/B login bindings, rotation tests, a status-only readiness controller and PostgreSQL certificate/hostname verification. The next independent security increment tests exact-origin/CSRF boundaries and expired-session replay across application instances. Your assigned feeding files and V3 remain yours. Optional read-only comparison: the readiness controller receives a collaborator through its constructor and returns HTTP 200/503 via ResponseEntity, while your validation endpoint returns boolean 200 for well-formed requests. This does not change your feeding API or assign credential/TLS infrastructure as a lesson.

## Your current track and ownership

Hosted identity/review follow-up 2026-12-30: [gated metadata-reader policy and uncertain recovery review](HOSTED-IDENTITY-UNCERTAIN-RECOVERY.md) adds offline IAM checks and disposable session-interruption/quarantine tests. Your hands-on ticket remains TCH-005 SELECT/FROM/WHERE, and your feeding worktree/classes/tests/V3 stay untouched. Main now includes the independent development stack through merged #40; do not reset or merge your learning worktree automatically to follow it.

Native transport/attempt follow-up 2026-12-29: [local SDK HTTPS and durable attempt preparation](NATIVE-SDK-DURABLE-ATTEMPTS.md) tests the native client and disposable metadata tables. TCH-005 SELECT/FROM/WHERE remains your next ticket; attempt lookups are optional SQL reading. Your feeding files/tests/V3 and worktree remain untouched. Approved GitHub integration does not merge your Java-learning branch or advance your lesson.

Read-only provider/recovery follow-up 2026-12-29: [offline SDK translation and reconciliation contracts](READ-ONLY-PROVIDER-RECOVERY-CONTRACTS.md) adds isolated metadata and acknowledgement/fresh-proof tests. Your next hands-on ticket remains TCH-005 SELECT/FROM/WHERE. Injected collaborators and explicit return values are optional connections to earlier Java lessons; no SDK/recovery assignment or feeding code is added to your learning track.

Pagination follow-up 2026-12-29: [bounded pagination/local HTTP conformance](PAGINATION-TRANSPORT-CONFORMANCE.md) adds isolated loop/transport tests. Your current hands-on ticket remains TCH-005 SELECT/FROM/WHERE; no progress or code change is assumed in your worktree. Bounded loops/helper composition are optional connections to earlier Java lessons, not assignments to implement HTTP clients or replace your feeding persistence work.

Provider follow-up 2026-12-29: [deadlines/cancellation and metadata contracts](PROVIDER-DEADLINES-METADATA.md) adds bounded, isolated provider tests. This does not move your learning checkpoint: TCH-005 SELECT/FROM/WHERE remains next until you report progress. Java interfaces and parameters are optional connections to earlier lessons; concurrency/cloud adapters are not new assignments and your feeding persistence work remains yours.

Coordinator follow-up 2026-12-29: [ownership/fresh-evidence preparation](COORDINATOR-OWNERSHIP-EVIDENCE.md) adds isolated claim/permission and read-only probe tests. These are optional examples of SQL filters and injected collaborators; your current ticket remains TCH-005 SELECT/FROM/WHERE. No learner progress or code change is assumed, and no lease/secret infrastructure lesson replaces your feeding persistence work.

Recovery preparation 2026-12-29: [version-pinned credential recovery](VERSION-PINNED-CREDENTIAL-RECOVERY.md) adds isolated intent/checkpoint tests and explicit-column, parameterized SELECT/WHERE examples. This does not move your learning checkpoint, provide feeding persistence code or assign triggers/secret infrastructure as current lessons. TCH-005 remains next until you report further progress.

Infrastructure follow-up 2026-12-29: [credential activation/HTTPS preparation](CREDENTIAL-ACTIVATION-HTTPS.md) rehearses password/LOGIN commit and rollback using generated test credentials, and pins public RDS root certificates in the image. These are independent infrastructure tasks. Your next ticket remains TCH-005 SELECT/FROM/WHERE; no new progress in your worktree has been assumed or inspected. The catalog WHERE filters are an optional connection to current SQL study; secret rotation/TLS internals are not assigned lessons.

The learning conversation reports that you connected the validation controller/service, registered and authenticated a fictional account with CSRF protection, and received `true` from `/api/feedings/validate`. You then covered constructor injection and Mockito setup, followed by SQL data types, constraints, primary/foreign keys, relationships, junction tables and `INSERT INTO`. Your latest exercise introduced `DEFAULT` in multi-row inserts; **Lesson 7 / TCH-005: `SELECT`, `FROM`, `WHERE`** is the next pending assignment. Do not restart the controller lesson or assume all its negative HTTP cases were demonstrated.

Earlier, you reported 12 passing service tests. That historical count has not been re-executed here after your constructor/test changes. No learner tests are included in this branch's CI counts.

The learning chat's inspection of `codex/issue-16-signin-child-onboarding` at `3cc00de` describes an older checkout with H2 and a one-child owner constraint. This independent development stack already contains PostgreSQL V1/V2, multiple child profiles, caregiver memberships/invitations and restricted-session preparation. Treat simplified practice tables (integer IDs, `completed`, duration, medication examples) as teaching examples, not approved application schemas or clinical requirements. No JPA/Hibernate conversion is planned by this handoff; the application uses JdbcTemplate.

You own FeedingController, FeedingService, FeedingRepository, FeedingRequest, your existing tests and future V3 in `feature/feeding-java`. Codex does not write those classes or migrations, copy them into another branch, or manipulate that worktree. Integration follows your safe commit/push and a reviewed PR. No automatic merge or deployment.

## How the two tracks connect

| Your next Java concept | What you practice in your own feature | What Codex is preparing around it |
| --- | --- | --- |
| Methods, arguments and return values | Trace the request object into your validator and the returned boolean back to the caller | Pure frontend adapters preserve separate fields and cannot mistake validation for a save |
| Constructors and dependency injection | Explain how Spring supplies your service to the controller; later how JdbcTemplate reaches a repository | The session test fixture wires separate database dependencies without changing your constructors |
| Configuration beans/profiles, as a later reading exercise | Trace which object a constructor receives; distinguish a class from a managed instance | Runtime configuration now creates separate application/session objects only when profile and flags agree |
| Controllers, POST, JSON and HTTP status | Your validation-only endpoint and the distinction between false/200 and malformed JSON/400 | Existing authentication/CSRF/private routes are exercised across independent servers |
| Tests and exceptions | Keep your service unit tests; explain framework parsing failures versus validation failures | Codex handles broader authorization, PostgreSQL, rollback, migration and CI tests |
| SQL SELECT, FROM and WHERE — current lesson | Complete TCH-005 in the learning chat; name the selected columns and explain the row filter | Session expiry tests use a parameter-bound account filter in a disposable database; production authorization remains a separate server check |
| SQL constraints and relationships — covered | Explain why a foreign key and a composite primary key enforce different rules | Existing PostgreSQL membership/rollback tests enforce those invariants without adding your feeding table |
| Persistence and transactions, when ready | You implement your own repository/controller/schema with reviewed ownership and grants | Restricted role tests prove runtime DML works and schema administration stays separate |
| Authenticated identity and sharing, later | Use server identity and child membership when your persistent feature is ready | Session preparation tests restore a credential-free identity and enforce live membership changes |

You do not need to learn TypeScript, AWS, session serialization internals or the entire infrastructure test harness to complete the current Java lesson. Read those as context only. Codex owns that surrounding work; describe that division honestly in interviews.

## Next hands-on ticket: TCH-005 SQL reads and filtering

Continue the three pending SELECT/WHERE exercises in the learning chat, using its fictional practice records. Explain selected columns, table and conditions before submitting each query. The tutor should teach a concept before testing it and review one ticket at a time. Practice remains separate from application databases; do not apply the tutorial DDL or example clinical flags to TCH migrations.

After SELECT/WHERE, follow the tutor's SQL progression into UPDATE/DELETE and joins before implementing your own repository persistence. Reconcile the agreed API contract and current PostgreSQL schema at that integration boundary. Codex supplies broader security/integration tests after your safely committed feature is available, not the repository implementation you are learning to write.

## Earlier controller verification checklist

The successful authenticated request is reported complete. Keep this checklist for any behaviors not yet verified; it is not the next assignment and must not displace current SQL practice. Work remains in your Java-learning chat and `feature/feeding-java`.

1. Open your controller and identify the class, constructor, injected service field, route annotation, request parameter and return type. Explain each in plain language before editing.
2. Trace one fictional JSON request from HTTP → JSON-to-record binding → controller method → service validation → returned boolean → HTTP response. Identify parameters versus arguments and the caller/callee at each Java method call.
3. Explain why constructing a service manually inside every request differs from constructor injection. Use the existing `SessionController` constructor as a read-only example if needed; do not change authentication.
4. Verify these behaviors in your own feature once it is ready. Do not disable authentication or CSRF to get a test to pass.

| Request/context | Intended result | Concept to explain |
| --- | --- | --- |
| Authenticated, valid CSRF, well-formed accepted values | 200 with JSON `true` | Boolean return value; no persistence |
| Authenticated, valid CSRF, well-formed invalid numeric text | 200 with JSON `false` | Your service's validation result |
| Authenticated, valid CSRF, malformed JSON | 400 | Parsing can fail before the controller executes |
| Unauthenticated protected request, otherwise valid context | 401 | Authentication happens before feature access |
| Mutation without valid CSRF | 403 | CSRF is independent of numeric validation; it can run before authentication |

Use the security-valid request context when comparing true/false/400. A missing CSRF token can mask the response you were trying to learn. Keep service tests separate from HTTP/API tests; Codex will add broader integration coverage after your feature is committed and available for review.

**Done when:** you can explain the flow without reading a solution, demonstrate the intended HTTP results, and confirm that the endpoint never writes a feeding. Update your learning chat with actual commands/results and the commit/branch when safely saved. Your existing 12 tests are not added to shared CI totals until they are integrated and actually executed there.

## Contract reminders for the following persistence lessons

- Your lesson's `doseMl` means programmed pump dose. Future `programmedVolumeMl` and `deliveredVolumeMl` remain separate; never substitute or calculate one from the other.
- The persistent API uses precise decimal strings/BigDecimal, optional positive pump rate (`null` when unknown), optional notes defaulting to empty with a documented 2,000 UTF-16-unit limit. Zero delivered volume conveys no completion or clinical outcome. The current exercise's required positive-rate rules do not redefine the persistent contract.
- Plan POST/GET `/api/children/{childId}/feedings`, create 201 with a server-confirmed record, reads 200, OWNER/CONTRIBUTOR write and VIEWER read-only. The session determines the author; the server checks current membership. Reliable timestamps and idempotency belong in the reviewed integration, not guessed lesson shortcuts.
- Do not connect the Save Feeding action to `/api/feedings/validate`; a boolean is not a saved record.

Full agreed semantics: [feeding contract](FEEDING-API-CONTRACT.md). Operational context: [session/database preparation](SESSION-AND-DATABASE-ROLES.md). The older `FEEDING-UI-HANDOFF.md` describes the original fictional UI checkpoint; its provisional decisions have been superseded by the agreed contract.

## Paste into the Java learning chat

> Continue from Lesson 7 / TCH-005 in Continue Java Security Setup: my three SELECT/FROM/WHERE exercises are pending. I have already tested an authenticated validation request and covered constructors, injection, SQL types/constraints/relationships, junction tables, INSERT and DEFAULT. Teach, demonstrate, let me apply, then review; do not restart the controller lesson or assume unverified negative HTTP cases passed. I own the feeding Java classes/tests and V3 in feature/feeding-java. Codex handles surrounding PostgreSQL, session/security, CI and frontend work in separate draft PRs. My learning chat's older H2 checkout is not the current PostgreSQL application stack; tutorial tables and completed flags are practice, not production requirements. The application uses JdbcTemplate. Keep doseMl as programmed dose, delivered/programmed volumes separate, and the validation-only endpoint disconnected from Save Feeding. Use docs/JAVA-REFRESHER-HANDOFF.md and docs/FEEDING-API-CONTRACT.md when we reach persistence. Do not manipulate or merge my worktree automatically.
