# Feeding integration readiness — no backend implementation

Updated 2026-12-30. Avery owns the feeding Java classes, existing tests, V3 and `feature/feeding-java`. This is a contract/test plan, not repository/controller/schema code or an assessment solution. The learning checkpoint is TCH-009F; persistence begins when his tutor/feature are ready.

## Prepared frontend

- Separate programmed/delivered fields, optional positive rate, bounded notes, explicit fictional practice and independent history presentation.
- Decimal-string payload/response adapters, child/author validation, 201-only create acknowledgement and paginated 200 history decoding.
- Reviewed #29 feedback alignment and #30 authenticated/uncached history client. Its mock tests cover opaque cursors, input rejection, 401/403/404/503 and invalid/mismatched pages. No screen invokes the method.
- No Save connection to POST `/api/feedings/validate`, no fixture upload, no copied offline history, no feeding persistence or POST transport pretending to save.

## After Avery safely commits/pushes

Review the actual branch base, DTO names, controller/status/error shapes, V3, grants and passing learner tests. Compare with [the agreed contract](FEEDING-API-CONTRACT.md). Do not rename meanings or treat doseMl as delivered volume. Any mismatch is an integration decision; do not silently change his exercise or invent clinical rules.

Codex then adds **new** integration test classes against the real application, without rewriting Avery's tests. Planned coverage, not tests claimed executed:

| Scenario | Expected evidence |
| --- | --- |
| OWNER / CONTRIBUTOR / VIEWER / unrelated account | Parameterized access checks; OWNER/CONTRIBUTOR create, VIEWER reads only; no writes on rejection |
| Missing session / CSRF / wrong child | Existing security protections preserved; compare requests with otherwise valid context; no cross-child/history disclosure |
| Successful create | 201 server record with session-derived author, exact child and separate decimal quantities; fresh connection can read it |
| Validation and representation | Decimal strings/BigDecimal, null rate, optional notes and zero delivered without completion inference; only agreed bounds |
| Idempotency and rollback | Same key/body returns same acknowledgement, changed body conflicts, rollback leaves no reservation/record, concurrent duplicates bounded |
| History | 200 envelope, stable occurrence/ID order, bounded page size and opaque cursor; no failed page represented as empty |
| Permissions changed during an existing session | Fresh server membership governs subsequent requests/replay |
| Frontend success/failure | No success before confirmed record; drafts retained on failure; retry uses the same immutable body/key; logout/child changes clear stale state |
| Two devices | Independent accounts and author attribution, create on one and explicit refresh on the other, restart/reconnect persistence |

No skipped placeholder backend suites are introduced before endpoints exist. Existing Java CI totals exclude unintegrated learner tests.

## Remaining UI integration decisions

Wire only after the real API is reviewed. Preserve an explicit occurrence instant and IANA zone; the current local date/time strings must not guess DST gaps or repeated times. Select a maintained platform UUID source for idempotency, preserve submission snapshots, and include the agreed Idempotency-Key in reviewed CORS if browser creation is enabled. Add actual persistent history UI loading/empty/error/permission states while keeping fictional practice visibly separate. Manual refresh is sufficient for the first connected beta; no real-time/offline queue is required.

Keep timestamp/clinical meanings and author authority unchanged. This plan prepares surrounding work while Avery implements his feature personally.
