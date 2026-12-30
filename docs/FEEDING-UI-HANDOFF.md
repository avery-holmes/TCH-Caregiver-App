# Feeding UI: provisional Java integration handoff

Historical fictional-UI checkpoint. The product semantics and persistent wire contract below have since been agreed in [FEEDING-API-CONTRACT.md](FEEDING-API-CONTRACT.md); use that document for integration. For Avery's current Java ownership and lesson sequence, use [JAVA-REFRESHER-HANDOFF.md](JAVA-REFRESHER-HANDOFF.md). The original UI implementation described here remains fictional/disconnected.

Date: 2026-11-29. Scope: frontend-only Issue #21, stacked on draft PR #20 at `3cc00de`.

## Ownership and isolation

Avery owns the Java feeding implementation. This change adds no Java class, DTO, controller, service, repository, SQL, authentication change, or backend test. It makes no feeding HTTP call and writes no feeding data to H2 or AsyncStorage. The existing offline `CareEvent` type and care-history storage are unchanged.

The isolated branch starts from the committed Expo SDK 57 baseline of PR #20. The original checkout remains on `codex/issue-16-signin-child-onboarding`; its uncommitted Expo SDK 58 package/configuration changes were not copied, reverted, or committed here. No dependency or configuration upgrade belongs to this PR.

## Implemented UI

After account sign-in and child-profile loading, a small `FeedingPreviewPanel` entry point appears in the existing profile view. Open **Open fictional feeding practice**.

The form includes:
- Feeding date as `YYYY-MM-DD` and 24-hour time as `HH:mm`, with the practice timezone displayed.
- Delivered volume in mL.
- An optional recorded pump-rate field, enabled explicitly, in mL/hour.
- Optional programmed volume in mL, separate from delivered volume.
- Optional caregiver notes.

The practice child, caregiver labels and examples are fictional and separate from the signed-in child's actual records. New entries are memory-only practice entries. Every record carries a visible fictional badge. Closing practice, leaving its profile view, signing out or reloading the page discards the practice state. Reloading child details without leaving the view does not imply server synchronization of feedings.

History supports empty, loading and populated presentations. **Load fictional examples** asynchronously loads local fixtures; it is not a network request. Loading failure/retry and late completion after closing practice are covered by tests. Repeated loads do not duplicate fixtures or overwrite practice entries. **Clear practice history** affects only these disposable in-memory entries.

No duration, dose recommendation, scheduled feeding, volume/rate calculation, category calculation, or delivered-versus-programmed rule is implemented.

## Draft TypeScript contract — not an agreed Java API

Actual provisional types live in `src/features/feedings/feedingContract.ts`. They intentionally do not replace the offline `src/domain/careEvent.ts` model.

| Proposed request field | Proposed representation | Decision still required |
| --- | --- | --- |
| `childId` | string | Body vs route location; actual identifier format and server authorization |
| `occurredAtLocal` | `YYYY-MM-DDTHH:mm` string | Whether the real API instead accepts an offset/UTC instant |
| `timeZone` | IANA zone string | Child vs device zone; DST ambiguity/nonexistent-time handling |
| `deliveredVolumeMl` | number | Decimal precision, allowed ranges and any reviewed business constraints |
| `pumpRateMlPerHour` | number or null | Applicability, optionality, numeric policy |
| `programmedVolumeMl` | number or null | Exact meaning and optionality; no relationship to delivered volume assumed |
| `caregiverNotes` | string | Length, retention and edit policy |

The provisional response adds `id`, `recordedBy: { caregiverId, displayName }`, `createdAt`, and `revision`. These are proposed server-assigned metadata, not implemented endpoints. No response of this type is fabricated as an acknowledged server save.

Current display objects use a distinct `FictionalFeedingRecord` with `previewId`, a fictional-source tag, a fictional caregiver label, and the local draft. Their `childId` is the literal placeholder `fictional-practice-child`, never the actual enrolled child ID. **Do not POST fixtures or this placeholder to the Java service.**

### Validation currently performed

Only representation checks:
- Real calendar date and valid 24-hour time syntax.
- Required delivered-volume numeric input.
- Finite, non-negative decimal notation using a dot; optional values remain null when absent.
- A pump-rate value is required only when its field is enabled.

Zero is not rejected. No maximum, decimal precision/rounding, past/future restriction, clinical threshold, or cross-field calculation is introduced. These choices are provisional data-entry behavior, not clinical validation or backend authorization. The Java API must validate independently once the product contract is agreed.

Avery's existing duration-based `createFeedingEvent()` work remains untouched. This frontend has no duration input and does not infer duration from volume or rate. Decide explicitly how that learning model and duration-category logic relate to the product record before connecting them.

## Small integration boundary when Java is ready

1. Agree the fields/units, timestamp policy, identity location, validation/error shape, and persistence/retry contract.
2. Avery implements and tests the Java feature in the learning track.
3. Replace the memory-only practice behavior with a separate, reviewed authenticated feature adapter; retain fixture mode for tests.
4. Use the selected authorized child context and server-authenticated author, not the practice placeholder or editable caregiver labels.
5. Reflect pending, failed and acknowledged saves honestly. Agree idempotency before automatic retry; agree retrieval ordering and edit/conflict semantics before shared history.
6. Add real API integration tests and physical-device checks. No API route is assumed by this frontend PR.

The current `BetaApi` client and Spring session/CSRF implementation are unchanged. Pointing that client at an unrelated service is not part of this assignment.

## Files

New feature files: `feedingContract.ts`, `feedingDraft.ts`, `fictionalFeedings.ts`, `feedingStyles.ts`, `FeedingField.tsx`, `FeedingForm.tsx`, `FeedingHistory.tsx`, `FeedingPreviewPanel.tsx`, and four colocated test files under `src/features/feedings/`.

The only existing production file changed is `src/features/beta/BetaWorkspace.tsx`: one import and one panel element, keyed by account/child identity so practice state cannot carry across profile owners. A separate `BetaWorkspace.feedings.test.tsx` covers the authenticated entry point and sign-out reset.

No changes to `src/app/index.tsx`, `src/domain/careEvent.ts`, `src/data/api/betaApi.ts`, `server/`, package manifests, lockfile, app configuration, or CI workflow are included.

## Validation

- `npm ci --no-audit --no-fund`: completed against the unchanged committed lockfile.
- `npm run typecheck`: passed.
- `npm test -- --ci --runInBand`: 144 tests across 16 suites passed (35 added tests across five new suites).
- The pre-existing SafeAreaView deprecation warning remains; no unrelated UI refactor was made.
- Expo export for web, Android and iOS: passed using `node node_modules/expo/bin/cli export --platform all --output-dir dist/feeding-ui-preview --no-bytecode --max-workers 2`. These are bundle checks, not physical-device testing or release builds.
- Browser smoke test at `http://localhost:8083/`: signed into an existing fictional account, opened the practice panel, checked the empty state, filled the fictional example, added a memory-only entry, loaded illustrative history, checked required-field feedback, and confirmed close/reopen resets entries.
- Git diff whitespace validation passed. Protected application/authentication/backend/configuration files have no diff in this branch. The original checkout retains its original branch and three pre-existing uncommitted package/configuration files; all 21 protected source-file fingerprints match the pre-work baseline.

No Java implementation or local Java test command was run for this assignment. The already-built account service may be started unchanged solely to reach the authenticated browser preview. Existing repository CI can run its unchanged Java job when the PR is opened.

## Stop point

This is a fictional frontend preview and a provisional contract. Wait for Avery's Java feature and explicit integration agreement before adding HTTP feeding calls, backend code, data migration, or real caregiving records.
