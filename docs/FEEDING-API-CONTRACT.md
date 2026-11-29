# Feeding API coordination draft — Avery owns implementation

Status: **not agreed and not connected**. This document updates the integration boundary for the PostgreSQL/shared-caregiver milestone. It does not authorize implementing Java feeding files, V3, feeding tests or automatic clinical calculations. The earlier fictional UI request/response types remain provisional; no existing offline CareEvent data is migrated or uploaded.

## Reserved work

Avery implements `FeedingRepository.java`, `FeedingService.java`, `FeedingController.java`, all feeding request/response Java records, `V3__create_feeding_event.sql`, and feeding-specific Java tests through his learning chat. Names/structure of request/response records are his choice. No placeholder feeding table or migration is created here. His previous 1–120-minute exercise is not a clinical rule.

## Shared infrastructure available for review

The existing service uses UUID account/child IDs and PostgreSQL/Flyway. `care_circle_membership(child_id, caregiver_id, role, joined_at)` is the authority for child access. Original `child_profile.owner_id` preserves the one-created-child constraint and must not be used as the only event access check. `CareCircleAccess.requireMember(caregiverId, childId)` returns OWNER/CONTRIBUTOR/VIEWER or hides a non-member child with 404.

Future event authorization must check membership at each request, derive the author UUID from the authenticated Spring principal, permit only OWNER/CONTRIBUTOR event creation, deny VIEWER writes, and coordinate mutation locking with membership revocation. `CareCircleAccess.lockAndRequireOwner` is specifically for owner-only profile/sharing mutations; **do not use it as the contributor feeding policy**. Feedings must not trust client-supplied author IDs, roles or display names. Recheck removed memberships even when an old session is still authenticated.

## Decisions to agree before coding the integration

| Topic | Proposed direction | Still needs agreement |
| --- | --- | --- |
| Child scope | UUID child ID in route; membership checked server-side | Exact route and Java method signatures |
| Candidate routes | POST and GET `/api/children/{childId}/feedings` | No route exists yet; pagination, retrieval ordering, single-record access |
| Author | Server derives account UUID/display label; read-only response field | Current versus historical display name; author deletion lifecycle |
| Occurrence | Unambiguous ISO-8601 timestamp/offset plus IANA timezone; separate server receipt time | Offset/UTC versus current provisional local-time draft; DST ambiguity/nonexistent-time handling; child versus device zone |
| Delivered quantity | Explicit `deliveredVolumeMl` | Requiredness, decimal precision, JSON number versus decimal string, reviewed domain constraints |
| Pump setting | Nullable `pumpRateMlPerHour`; separate from delivered volume | Applicability and precision; no automatic duration/dose calculation |
| Programmed quantity | Nullable `programmedVolumeMl` | Meaning/requiredness; no assumed delivered/programmed relationship |
| Notes | Optional caregiver-entered text | Length, editing and retention; plain text only |
| Identity/version | Server UUID event ID, server-created timestamp, revision | Exact response record and conflict semantics |
| Retry | Request idempotency key generated once per intentional submission | Header/body location, scope (actor + child + key), unique SQL constraint, same-key/different-payload conflict, retention and transaction behavior |
| Errors | Stable safe codes for invalid input, expired session, forbidden, unavailable child, duplicate conflict, temporary failure | Exact JSON shape; current generic BetaApiError messages are not a final feeding error contract |

Do not implement clinical ranges, feeding categories, schedules, conversions or duration in either track without an agreed product requirement. Java should validate the agreed data representation independently of UI checks.

## Proposed request/response examples: shape only, no persisted record

Request fields under discussion: `occurredAt` (representation unresolved), `timeZone`, `deliveredVolumeMl`, nullable `pumpRateMlPerHour` and `programmedVolumeMl`, `caregiverNotes`, plus agreed idempotency mechanism. Actual child ID comes from authorized navigation, never the literal `fictional-practice-child` used by the current practice panel.

Response fields under discussion: server `id`, `childId`, occurrence/timezone/quantity/note fields, server-derived `recordedBy`, `createdAt`, and `revision`. A client must not synthesize these as proof of persistence. Only a successful server acknowledgement may label an entry saved.

## Java-learning handoff and next integration step

1. Review V1/V2 and the role policy; keep V3 reserved. Do not edit a migration after it is applied. No later version is claimed by this PR, so V3 can be added in normal order.
2. Agree this table with the Java tutor and Avery before selecting SQL types/constraints or method signatures. This draft proposes fields, not Java solutions.
3. Avery implements feeding persistence/service/controller/records/V3 and tests. PostgreSQL integration tests can use the shared disposable Postgres test support when ready.
4. After his feature is ready, review the actual API against the agreed contract; add a separate frontend adapter and tests. Keep fictional fixtures for component tests, without posting fixtures or old offline data.
5. Demonstrate two separately signed-in caregivers seeing acknowledged entries with correct author attribution, safe retry and removed/viewer authorization. Only then can shared feeding history be called implemented.

Current state: account/profile sharing APIs are implemented on this branch; feeding entry/history remains clearly fictional and in memory. No feeding HTTP call, acknowledged server record or SQL table is fabricated.
