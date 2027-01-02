# Java/SQL learning handoff

Updated 2026-12-30 from Avery's reported progress. **Current ticket: TCH-009F — Independent LEFT JOIN Assessment.** This supersedes TCH-005 references in older dated infrastructure notes. No learner worktree or test results were independently inspected or changed for this update.

## Completed

Independent development update, 2027-01-01: Expo SDK 58 dependency alignment and delivery transport/configuration checks are agent-owned frontend preparation. The learning checkpoint and feeding ownership below are unchanged. No additional TypeScript lessons or feeding persistence solutions are required by this increment. See [dependency readiness](DEPENDENCY-RELEASE-READINESS.md).

- SQL data types, constraints and table creation; primary/foreign keys and relational design.
- Junction tables and composite primary keys.
- INSERT, SELECT, UPDATE and DELETE; conditional filtering, sorting and limiting.
- Independent CRUD assessment.
- Independent INNER JOIN assessment: all three challenges passed on first attempts.
- LEFT JOIN and NULL filtering exercises.

The independent LEFT JOIN assessment is pending. Remaining introductory topics include aggregates, GROUP BY, basic transactions and parameterized SQL. Do not restart SELECT/WHERE or the controller lesson, provide assessment solutions, or mark TCH-009F passed without Avery's result. The tutor determines the next exercise.

Avery expects to begin feeding persistence within one or two focused sessions. This is his expectation, not an engineering deadline or a reason to skip learning steps. Integration preparation proceeds in parallel.

## Ownership stays unchanged

Avery owns `FeedingController.java`, `FeedingService.java`, `FeedingRepository.java`, `FeedingRequest.java`, existing feeding tests and the V3 feeding migration in the separate `feature/feeding-java` worktree. Codex must not implement, duplicate, stage, reset, rebase, overwrite or merge that worktree. Avery safely commits/pushes before a reviewed integration. No shadow feeding backend, placeholder V3 or submission to the validation-only endpoint is added.

Codex owns React Native UI/adapters, broader integration/security/database tests, CI, delivery configuration and deployment preparation. Describe this division honestly in interviews. Avery does not need to learn TypeScript, AWS or distributed credential orchestration alongside Java.

Historical report: Avery created a validation-only controller/service flow, authenticated with CSRF and received JSON true from POST `/api/feedings/validate`. His earlier 12 service tests have not been rerun here and are not included in main's CI totals. The validator never saves a record; unverified negative HTTP cases are not marked passed.

## Shared application baseline

Main includes merged #41 (`84df3fd`): Java 21/Spring Boot/JdbcTemplate, PostgreSQL V1/V2, account/profile/photo and caregiver membership/invitation infrastructure. The original one-owned-child constraint remains; shared children are accessed through memberships. The learner's older H2 checkout is not this PostgreSQL baseline. Do not automatically update his worktree to match main or apply tutorial DDL to application databases.

The [prototype delivery roadmap](PROTOTYPE-DELIVERY-ROADMAP.md) is the current delivery plan. Milestone A is an installable fictional offline demo and does not depend on feeding persistence. Milestone B adds hosted shared feeding records after Avery's reviewed implementation. Advanced credential recovery/distributed coordination is deferred from that constrained prototype path.

## What connects next

| Learning topic | Avery's work | Independent preparation |
| --- | --- | --- |
| TCH-009F LEFT JOIN assessment | Solve independently; explain missing related rows and NULL filtering | No assessment answers supplied; prototype work continues |
| Aggregates / GROUP BY | Learn through the tutor's fictional exercises | No clinical totals or feeding-outcome rules invented |
| Basic transactions | Understand commit/rollback before persistence | Existing tests cover atomic sharing/profile operations; feeding integration tests wait for his feature |
| Parameterized SQL | Bind values through JdbcTemplate in his repository lesson | Maintain authorization and injection-safe surrounding API tests |
| Feeding persistence | Implement his classes/tests/V3 personally | Review the actual contract; then wire frontend transport and add broader API/database tests |

## Integration checklist, not an implementation solution

1. Finish the assessment and agree the next persistence exercise with the tutor.
2. Avery commits/pushes his feature safely. Review its base and schema/API before integration; do not copy uncommitted files.
3. Compare the implementation with [the feeding contract](FEEDING-API-CONTRACT.md). Existing React Native names and meanings remain authoritative unless explicitly revised together.
4. Learning `doseMl` means programmed dose. Persistent programmed and delivered volumes stay separate. Use decimal strings/BigDecimal; missing rate is null, supplied rate positive. Zero delivered volume implies no completion outcome. Notes default empty, bounded to 2,000 UTF-16 units.
5. Future child-scoped POST returns 201/server record; GET returns 200/paginated records. Session identity supplies author; server checks membership. OWNER/CONTRIBUTOR write, VIEWER reads. Review timestamps, CSRF/CORS, idempotency and rollback against the actual feature.
6. Connect no Save action to `/api/feedings/validate`. Practice and offline history are never uploaded automatically. Adapters and a disconnected history client are preparation, not persisted feeding functionality.

## Paste into the Java learning chat

> Continue from TCH-009F — Independent LEFT JOIN Assessment. I completed SQL types/constraints/table creation, keys/relationships, junction/composite keys, CRUD/filtering/sorting/limits, independent CRUD, and all three independent INNER JOIN challenges on first attempts. LEFT JOIN/NULL exercises are complete; the independent assessment is pending. Remaining introductory topics include aggregates, GROUP BY, basic transactions and parameterized SQL. Do not restart TCH-005 or give assessment answers. I expect to start my own feeding persistence in one or two focused sessions. I own the feeding Java classes/tests/V3 and feature/feeding-java worktree; Codex prepares frontend, delivery, CI and surrounding integration tests. Use this handoff, the delivery roadmap and agreed contract; do not update or merge my worktree automatically.
