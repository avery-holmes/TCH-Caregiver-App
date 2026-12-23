# TCH feeding API contract — agreed semantics and integration boundary

Updated 2026-12-13. Avery has established the product semantics below. Transport/schema details in this document are documented nonclinical engineering conventions for the future persistent API; the Java implementation and V3 remain his work. No endpoint or frontend Save action is connected by this preparation.

## Ownership and compatibility

Avery owns FeedingController, FeedingService, FeedingRepository, FeedingRequest, response records, existing JUnit tests and V3 in `feature/feeding-java`. Codex does not modify, stage, commit, copy or rebase that worktree. Codex owns isolated adapters, broader API/database/security tests, CI and operational preparation. Integrate after Avery safely commits/pushes his feature through a reviewed PR; never merge automatically.

The current fictional UI/offline CareEvent model remain unchanged. Its legacy `ProvisionalFeedingRequest` uses numbers for memory-only practice. **Do not use that object as a persistent payload.** New pure adapters read original form text, preserve exact decimals and make no network/storage calls. No clinical calculations, feeding-completion classification, automatic offline upload or real patient data.

## 1. Learning endpoint: validation only

**POST `/api/feedings/validate`**

- Well-formed requests return **HTTP 200 with JSON `true` or `false`**.
- Malformed JSON / incompatible request shape returns **400**. Invalid numeric text and missing required values are validation failures, not successful persistence.
- Retain existing authentication and CSRF: 401 for no authenticated session; 403 for an unverifiable mutation. Do not make this route globally public for the lesson.
- This endpoint never inserts a record or returns a persisted ID/creation time/revision. It must never back a production Save Feeding action.
- Its current Java `doseMl` means **programmed pump dose**. The learning exercise's positive programmed-dose/rate checks remain its own validation behavior; they do not redefine all persistent volume rules.

| Frontend meaning | Learning JSON field | Rule |
| --- | --- | --- |
| `programmedVolumeMl` | `doseMl` | Programmed amount only. Never take delivered volume as a fallback. |
| Explicit `pumpRateMlPerHour` text | `rateMlPerHour` | No guessed rate or missing-to-zero conversion. |
| `caregiverNotes` | `notes` | Optional text, normalized to empty string when omitted. |
| `deliveredVolumeMl` | **No learning field** | Not interchangeable with dose and not silently transmitted as programmed volume. |

`toValidationOnlyBody` is an unused pure field mapper. It can preserve invalid numeric text so the lesson's boolean validator can reject it. It has no HTTP client. There is no UI wiring to it.

Illustrative fictional request, never sent by these adapters:

```json
{"doseMl":"120","rateMlPerHour":"60","notes":"Fictional validation exercise only"}
```

## 2. Future persistent API: separate quantities

**POST `/api/children/{childId}/feedings`** → **201** and the server-confirmed record.

**GET `/api/children/{childId}/feedings`** → **200** and a page of authorized records.

| Request-body field | Wire representation | Agreed meaning / engineering convention |
| --- | --- | --- |
| `deliveredVolumeMl` | Required decimal string | Amount actually delivered. Zero may be recorded; zero never implies completion or another clinical outcome. |
| `programmedVolumeMl` | Decimal string or null | Programmed pump amount, independent of delivered volume. Omitted becomes null. Preserve the current UI's nonnegative representation without interpreting pump safety/eligibility. |
| `pumpRateMlPerHour` | Decimal string or null | Optional. A supplied rate must be positive. Missing stays null; never replace it with zero. |
| `caregiverNotes` | String | Optional input defaults to empty string; at most 2000 UTF-16 code units (Java String.length / JS length). Trim outside whitespace, preserve internal text/newlines, reject overflow without truncation. |
| `occurredAt` | ISO-8601 UTC instant with milliseconds | Resolved occurrence time, distinct from server receipt time. |
| `timeZone` | IANA zone string | Retain the intended zone for local-day presentation; no automatic device/child-zone substitution. |

The persistent JSON preserves React Native terminology. It does **not** use `doseMl`, `rateMlPerHour` or `notes` as aliases; those names belong to the separate learning request. No quantity is calculated from another and no duration is inferred.

Decimal engineering format: ASCII digits with optional dot/fraction; trim outside whitespace; no signs, exponent notation, grouping, commas, NaN or Infinity. Keep original decimal digits and scale when preparing a request. Maximum encoded quantity length is 128 characters, a representation/payload bound rather than a clinical threshold. Do not round or convert through JavaScript Number. Java parses decimal strings with BigDecimal; database representation/precision is implemented in Avery's reviewed V3. Nonnegative volume representation retains existing UI behavior; no clinical maximum or completed/partial/missed classification is introduced.

Notes/decimal limits are defined for integration and enforced by the unused adapter. Backend conformance is verified once Avery's code is available; these files do not assume his current lesson already implements every persistent boundary.

Example future body (fictional shape, not an acknowledged save):

```json
{
  "occurredAt":"2026-01-15T14:30:00.000Z",
  "timeZone":"America/New_York",
  "deliveredVolumeMl":"90.10",
  "programmedVolumeMl":"120",
  "pumpRateMlPerHour":"60",
  "caregiverNotes":"Fictional example only"
}
```

## 3. Identity and authorization

Child scope is the UUID route parameter. The body never accepts author/owner IDs, roles, a client record ID or a completion flag.

The server checks current membership on every read/create and on idempotent replay. OWNER/CONTRIBUTOR may create; VIEWER is read-only. Derive author from the authenticated session, never submitted JSON. Non-members receive 404 to avoid child existence disclosure; an authenticated viewer attempting creation receives 403. Revoked membership fails subsequent requests in an existing authenticated session.

Use current `care_circle_membership`, not original `child_profile.owner_id`, for authorization. Serialize creation with membership revocation using the child scope/transactional equivalent. `CareCircleAccess.lockAndRequireOwner` is owner-only profile/sharing infrastructure, not the contributor feeding policy. Avery implements feeding-specific enforcement in his feature.

## 4. Occurrence time and DST

Use a resolved instant plus IANA zone, with millisecond precision as an engineering convention. Server `createdAt` is server-generated UTC receipt time; it does not replace occurrence time. Do not add past/future clinical restrictions.

The adapter requires an explicit UTC/offset instant and checks that it matches the form's local date/minute in the selected zone. It rejects unzoned timestamps, invalid dates, unknown `-00:00` offset, timezone mismatches and nonexistent spring-forward times. Repeated fall-back local times require an explicitly chosen offset/instant; the adapter accepts either valid choice and never picks one silently. This does not add a timezone picker or resolver to the current UI.

## 5. Idempotency and transactions

- Require a UUID **Idempotency-Key** header per intentional create. Generate it once when the future submission is prepared; retain the same immutable body/key for retry after timeout. A deliberate edit/new event gets a new key.
- Server scope: authenticated actor + child + key, protected by a unique constraint and one transaction for key reservation, record insertion and stored acknowledgement. No reservation remains after rollback.
- Recheck membership before replay. Same key + semantically identical canonical request returns the original **201** record (same ID, author, createdAt and revision); no duplicate insert.
- Same key + different payload returns **409 IDEMPOTENCY_CONFLICT**, without an unrelated record/body. In-progress duplicate handling must be bounded and return a retryable outcome or the same acknowledgement; no indefinite lock.
- Compare decimal values canonically with BigDecimal (strip insignificant zeroes for fingerprints), normalized notes, UTC occurrence instant and zone. Preserve programmed versus delivered distinction in the fingerprint.
- Initial beta: retain the key/response for the record's lifetime; no automatic expiry/pruning that could allow a late duplicate. Deletion/retention and future edit semantics require their own reviewed lifecycle policy.
- Missing/invalid key: 400. A 200 boolean from the validator is never a creation acknowledgement.
- The future browser transport must include Idempotency-Key in the explicit CORS allowed-header policy during reviewed integration; creation transport remains disconnected and CORS is unchanged.

The pure `prepareFeedingSubmission` freezes body/context and accepts a caller-supplied key. It does not generate keys, submit requests or implement a durable retry queue. No password/session token goes to AsyncStorage.

## 6. Server record, history and errors

Creation/read record fields: server UUID `id`, authorized `childId`, the body fields above, `recordedBy: { caregiverId, displayName }`, server `createdAt`, positive integer `revision` (initially 1). All quantities remain decimal strings/null in responses. No clinical completion status is inferred or exposed by the adapter.

`decodeFeedingCreation` accepts only a 201 record, verifies child/session-author context and submitted values (allowing equivalent decimal scale), and rejects boolean or mismatched acknowledgements. `decodeFeedingHistory` verifies the child for every record, distinct IDs and a valid page envelope, while preserving different server authors.

GET envelope: `{ items: FeedingRecord[], nextCursor: string | null }`. Default limit 50, maximum 100; cursor opaque and at most 512 characters. Order by occurrence descending then stable server ID descending; use keyset pagination for the beta's append-only records. No guessed cursor or incomplete read presented as an empty history. No feeding update/delete route is introduced.

Planned safe error envelope: `{ code, message, fieldErrors?: [{ field, code }] }`; never echo request notes, credentials, tokens or SQL. 400 invalid shape/representation/key; 401 expired/missing session; 403 forbidden/CSRF; 404 unavailable child; 409 idempotency conflict; 429 throttled; 503 temporary service unavailable. Error-code/field mapping can be refined when reviewing the actual Java controller without renaming product quantities or weakening authentication.

## Current implementation / next integration step

Implemented here: wire types, pure text-to-payload/response adapters and unit tests under `src/features/feedings/api/`. BetaApi.feedingHistory(childId, cursor, limit) prepares authenticated, uncached reads with the existing session client. It defaults to 50 records and accepts an opaque cursor. A failed page must stay distinguishable from an empty page. Tests use mocked responses only. No screen calls this method. The fictional UI, offline data and Java implementation are unchanged.

Avery continues the validation/controller/DI/persistence lessons and commits/pushes when ready. Review his actual API against this contract, integrate through a draft PR, then verify history reads and add creation transport and API/database tests. Persistent creation/history, V3, permissions and idempotency remain backend work until implemented and tested. Keep fixtures fictional and never post legacy practice IDs/records or offline history.

Hosting still requires the independent startup/session/TLS/backup/privacy gates. No AWS provisioning, EAS distribution, real patient data or automatic merge is authorized by this contract.
