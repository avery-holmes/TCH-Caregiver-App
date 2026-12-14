# Feeding API coordination draft — Avery owns implementation

Status: **proposed, not agreed and not connected**, updated 2026-12-13. This document coordinates the existing React Native preview with Avery's Java-learning work. It does not implement or change his feeding Java classes, endpoint or V3, and adds no clinical calculations. The fictional UI request/response types remain provisional; no offline CareEvent data is migrated or uploaded.

## Reserved work

Avery implements `FeedingRepository.java`, `FeedingService.java`, `FeedingController.java`, `FeedingRequest.java`, future response records and `V3__create_feeding_event.sql`. His existing `FeedingServiceTest.java` remains untouched in his worktree. Codex owns broader test infrastructure, new API/integration/authorization/database tests and CI on a separate branch; feeding integration tests follow review of his committed feature. No substitute feeding class, endpoint or placeholder table is created. The prior 1–120-minute exercise is not a clinical rule.

## Current validation-only milestone

Avery is implementing **`/api/feedings/validate`** on `feature/feeding-java`. This endpoint is not present in the Codex branch. Treat it as validation only: no database insert, event ID, creation timestamp, revision, shared history entry or "saved" success message. Recommend POST with a JSON body for this temporary validation operation; the actual HTTP method, response and invalid-input status remain for review of Avery's committed controller.

His current request fields are `String doseMl`, `String rateMlPerHour`, `String notes`. The current learning service checks required dose/rate and parses BigDecimal, rejecting zero/negative values. That is the current exercise behavior, not an agreed persistent-product/clinical rule. This document does not alter it.

The existing application's Spring Security chain authenticates API requests and protects mutations with CSRF. Once the controller is ready, test against that policy; do not disable global authentication/CSRF to make a learning request succeed. A validation-only route has no child scope and must not be mistaken for permission to create an event for a child.

## Proposed field mapping — preserve React Native terminology

| Existing React Native field | Existing Java field | Proposed mapping / decision |
| --- | --- | --- |
| `deliveredVolumeMl` — amount actually delivered | `doseMl` | **Conditional only:** map these only if Avery confirms `doseMl` means actual delivered volume. If it means a pump's programmed amount, this mapping is incorrect and must not be implemented. |
| `pumpRateMlPerHour` | `rateMlPerHour` | Same proposed units, mL/hour. Resolve optionality before connecting: current UI can omit rate, while the learning validator requires it. |
| `caregiverNotes` | `notes` | Straight field-name mapping is proposed. Preserve plain-text meaning; agree optional/null/empty and length policy. No author identity is inferred from notes. |
| `programmedVolumeMl` | No distinct field agreed | Keep independent of delivered volume. Do not substitute it for delivered volume, derive delivered volume from it, or quietly discard it in a persisted record. If `doseMl` means programmed volume, the eventual Java contract needs a separate delivered-quantity field chosen by Avery. |
| `occurredAtLocal`, `timeZone`, `childId` | No current validation-request fields | The temporary validator is not a complete event contract. Final event persistence must agree unambiguous time, authorized child scope and server-derived author. |

### Recommendations requiring agreement

1. **Terminology:** keep existing frontend labels and models. Prefer an explicit adapter at the HTTP boundary after semantic agreement rather than renaming frontend fields or Avery's record automatically. Confirm `doseMl` meaning first; the two volume fields are never aliases by default.
2. **Optional rates:** preserve the UI's ability to represent "no recorded pump rate." For the future event contract, recommend a nullable/optional rate and representation validation when supplied, with any domain limits agreed separately. For the current required-rate validator, use only explicit-rate fictional examples after its contract is reviewed; do not send zero, blank, a guessed rate or a default to satisfy it.
3. **Zero:** retain the distinction between an entered zero and an absent value. Do not silently turn zero into null or copy the exercise's positive-only check into the frontend. Avery must decide whether the product records zero delivered volume (for example as a distinct recording outcome) or rejects it under an explicit product requirement. Until then, the current UI and learning validator remain intentionally unconnected.
4. **Decimal representation:** recommend decimal strings on the wire if retaining the Java String/BigDecimal boundary. A future adapter should use reviewed normalized draft text, avoiding a JavaScript Number round trip that could lose decimal precision. Do not convert `programmedVolumeMl` to another quantity, calculate duration or impose rounding/maximums without agreement. Decide whitespace, exponent notation, decimal scale and response serialization explicitly; current Java BigDecimal parsing and the UI's decimal syntax do not accept exactly the same inputs.
5. **Notes and validation responses:** recommend empty string for omitted notes to match the existing UI, subject to Avery's agreement. A validation result should mean only "input accepted/rejected," using a stable status/body agreed with his controller; it must not look like a persisted feeding response. Malformed JSON, missing fields and invalid numeric input should be distinguished from authentication/authorization and temporary server failures.

Illustrative request shape for a future reviewed **validation-only** call (fictional values, not posted by this branch):

```json
{
  "doseMl": "120",
  "rateMlPerHour": "60",
  "notes": "Fictional validation exercise only; no care was delivered."
}
```

This example proposes the existing Java field names and string types only. It does not establish whether `doseMl` is delivered or programmed, nor represent a saved child-care event.

## Shared infrastructure available for review

The existing service uses UUID account/child IDs and PostgreSQL/Flyway. `care_circle_membership(child_id, caregiver_id, role, joined_at)` is the authority for child access. Original `child_profile.owner_id` preserves the one-created-child constraint and must not be used as the only event access check. `CareCircleAccess.requireMember(caregiverId, childId)` returns OWNER/CONTRIBUTOR/VIEWER or hides a non-member child with 404.

Future event authorization must check membership at each request, derive the author UUID from the authenticated Spring principal, permit only OWNER/CONTRIBUTOR event creation, deny VIEWER writes, and coordinate mutation locking with membership revocation. `CareCircleAccess.lockAndRequireOwner` is specifically for owner-only profile/sharing mutations; **do not use it as the contributor feeding policy**. Feedings must not trust client-supplied author IDs, roles or display names. Recheck removed memberships even when an old session is still authenticated.

## Decisions to agree before coding the integration

| Topic | Proposed direction | Still needs agreement |
| --- | --- | --- |
| Child scope | UUID child ID in route; membership checked server-side | Exact route and Java method signatures |
| Candidate persistent routes | POST and GET `/api/children/{childId}/feedings` | Not implemented here; distinct from the temporary `/api/feedings/validate` lesson; pagination, ordering and single-record access remain undecided |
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
3. Avery commits/pushes his feature when ready, without Codex staging/resetting/rewriting his worktree. Review his controller/service/repository/records/V3; Codex adds separate integration/API/database tests against the reviewed contract. Preserve his existing unit-test work. PostgreSQL tests use disposable test support, never his local database.
4. After his feature is ready, review the actual API against the agreed contract; add a separate frontend adapter and tests. Keep fictional fixtures for component tests, without posting fixtures or old offline data.
5. Demonstrate two separately signed-in caregivers seeing acknowledged entries with correct author attribution, safe retry and removed/viewer authorization. Only then can shared feeding history be called implemented.

Current state: account/profile sharing APIs are implemented on this branch; feeding entry/history remains clearly fictional and in memory. No feeding HTTP call, acknowledged server record or SQL table is fabricated.
