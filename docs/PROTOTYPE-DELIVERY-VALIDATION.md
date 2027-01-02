# Prototype alignment validation

Historical SDK 57 checkpoint. The [2027-01-01 dependency/readiness follow-up](DEPENDENCY-RELEASE-READINESS.md) supersedes its current-version/audit status. These older exports/browser checks are not SDK 58 validation.

Date: 2026-12-30. Branch: `codex/prototype-delivery-alignment`, based on merged #41 (`84df3fd`). Source changes and checks only; no signed binary, cloud build/upload, deployment, tester invitation or real-data activation.

## Executed locally

| Check | Result / limit |
| --- | --- |
| `npm run typecheck` | Passed after fixing a test fixture path; no TypeScript errors |
| `npm test -- --ci --runInBand` | **227 tests / 24 suites passed** after onboarding and compatible dependency updates |
| `npm run check:demo-delivery` | Passed; explicitly reports installableBuildCreated=false, cloudActionsPerformed=false, EAS project ID not configured |
| Offline Expo export, iOS/Android/web | Passed with demo-testflight/offline-demo, EXPO_OFFLINE=1 and bytecode disabled; final output `dist/prototype-demo-verified` (ignored) |
| Browser visual/flow check | Rendered the first offline export locally on loopback 8085, at default desktop and 390×844 phone viewport; verified fictional labels, form scrolling/primary action, editable blank-value placeholders, setup → dashboard and retained fictional aliases/seeded history after reload/navigation |
| Browser console | No error/warning entries returned during the checked flow; this is not native runtime evidence |
| Local preview server | Temporary loopback-only server stopped after review; existing user localhost server was not modified |
| Git diff check | Passed before commit; generated exports excluded from Git |

The first browser access attempt used a restricted local server and timed out; the loopback-only review server then worked. The browser review used the source-identical first export; final dependency-updated bundles were subsequently compiled again. No screenshot or test contains real family/health information. The temporary 390×844 override was reset. These are browser layout checks, not physical iPhone, keyboard, VoiceOver, signing or installation results.

Expo export used `--no-bytecode` only for compilation/debug evidence. A real release build must use its normal native/bytecode configuration and inspect the resulting artifact. Existing SafeAreaView deprecation and color-environment warnings remain non-failing tooling warnings; they do not establish device correctness.

## Reviewed frontend work

#29's optional positive rate and notes-length feedback and #30's authenticated paginated history preparation were integrated into this branch. Current tests cover them. No screen calls feedingHistory, no persistent POST transport or feeding backend is invented, and `/api/feedings/validate` is never treated as a save. Programmed and delivered volumes remain separate. See [integration checklist](FEEDING-INTEGRATION-CHECKLIST.md).

The offline AppEntry test proves that the account API client is not constructed for this mode. Development/connected-beta retain their existing account/demo choice. Build tests reject mismatched targets/modes, unknown remote profiles and unsafe/missing connected origins; absent/invalid runtime delivery metadata falls back offline.

## Dependency review — release gate remains

Read-only npm audit initially reported **17 package flags: 1 critical, 10 high, 6 moderate**. Compatible updates within existing declared ranges changed cross-spawn, node-forge, semver, terser, ua-parser-js and ws instances. The critical Windows build-tool finding was addressed by cross-spawn 7.0.6 → 7.1.2. No Expo/React Native/React major upgrade, direct dependency addition, forced audit fix or override was used. The lockfile diff is limited to selected package versions/integrities and compatible metadata.

The final audit reported **11 package flags: 0 critical, 8 high, 3 moderate**. Flags are not eleven independent exploitable app bugs; npm propagates root findings to consumers. Remaining families include:

| Family | Relevant path / triage | Required follow-up |
| --- | --- | --- |
| decode-uri-component / query-string | Expo Router runtime URL parsing; malformed-input denial-of-service advisories | Supported upstream remedy/compatible SDK plan and app/deep-link regression review before family release; do not force an incompatible ESM override |
| parse5 / jsdom consumers | Jest/DOM test tooling; not the native UI runtime | Supported test-toolchain remediation; never present audit's cross-major suggestions as a validated fix |
| minimatch / Expo fingerprint consumers | Build/development tooling | Compatible upstream patch or reviewed toolchain migration; use trusted inputs/tooling meanwhile |

This merge is not acceptance of remaining advisory risk or permission to distribute. Complete remediation or an explicit, documented constrained-fictional release decision with actual exposure evidence before a family build/sharing approval. Do not blindly downgrade Expo or upgrade SDK 58 in another worktree. Current direct versions remain SDK 57 / RN 0.86.3 / React 19.2.3.

Sources: [cross-spawn critical advisory](https://github.com/advisories/GHSA-ghv9-86vm-4v8m), [additional cross-spawn patch](https://github.com/advisories/GHSA-w3gc-668g-rf8f), [router decoding advisory](https://github.com/advisories/GHSA-vcc3-ghjq-m6fr). Advisory counts are a dated registry result, not a permanent security certification.

## CI and unexecuted gates

The PR must run the existing Java/PostgreSQL, extended session/HTTPS, frontend and infrastructure/archive/container jobs, including the new local delivery preflight. Refer to its actual run/commit for results; no local Docker execution is claimed. Baseline #41 main evidence was 240 Java and 36 extended tests. Avery's feeding tests are not part of those counts.

Still unexecuted: Apple/EAS project/signing registration, native IPA/APK compilation, artifact/permission inspection, installation/upgrade, physical-device accessibility/cookie behavior, TestFlight processing/review/submission, tester invitations, hosted API and persistent feeding integration. These remain [roadmap](PROTOTYPE-DELIVERY-ROADMAP.md) gates.
