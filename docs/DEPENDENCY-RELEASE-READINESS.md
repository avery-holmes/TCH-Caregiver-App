# Dependency and native configuration readiness

Updated 2027-01-01, after merged #42 (`36296f2`). Source and test evidence only. No application build/export, native project generation, signing, source upload, distribution or deployment was run in this increment. Avery's feeding Java files/tests/V3 and learning worktree remain untouched.

## Supported upgrade

The SDK 57 router still required CommonJS query-string 7.1.3 and decode-uri-component 0.2.2. Follow Expo's supported SDK 57 → 58 upgrade rather than substituting an incompatible decoder: Expo 58.1.5, Router 58.1.2, React Native 0.88.2, React/DOM 19.3.0, matching Expo/native packages, Jest 30.5.2 and jest-expo 58.0.18. Neither vulnerable URI package remains in the lockfile. YAML instances resolve to patched 3.16.0/4.4.0. No forced audit fix, legacy peer bypass, npm override, SDK downgrade or beta SDK is used.

The old installed tree caused a peer-resolution conflict. A clean installation from the matched manifest succeeded; the generated lockfile is necessarily larger than a patch-only diff. The ignored old installation backup was removed. Component tests retain their assertions and explicitly depend on matching react-test-renderer 19.3.0; replacing this deprecated renderer is follow-up maintenance. Jest discovery is scoped to frontend src/scripts; infrastructure tests remain in their separate CI job, and generated caches are excluded.

## Dated audit evidence

| Snapshot / command | Result | Interpretation |
| --- | --- | --- |
| #42 full audit, 2026-12-30 | 11 flags: 0 critical, 8 high, 3 moderate | Historical registry result |
| Fresh SDK 57 full audit, 2027-01-01 | 22 flags: 0 critical, 9 high, 13 moderate | Newly published advisories changed the baseline |
| Upgraded full audit, npm audit --json | 25 flags: 0 critical, 5 high, 20 moderate | Roots: parse5, glob, minimatch; consumer flags are not independent defects |
| Upgraded production tree, npm run audit:runtime | **0 high/critical**, 3 moderate; command passes | Root: minimatch through Expo fingerprinting; not every installed production dependency ships in a binary |

The five high flags propagate from parse5 7.3.0 through jsdom 26.1.0, its types and Jest's DOM environment/jest-expo. They are absent from the production audit. Current Jest 30.5.2 still requests jsdom ^26.1.0; the fixed parser major is outside that consumer's range. Do not force an ESM/parser major into it. Tests use synthetic, repository-owned inputs; do not introduce untrusted HTML fixtures. Track a supported upstream Jest/jsdom remedy. This is a test-tool exposure assessment, not a clean full audit or a general waiver.

Moderate glob/minimatch findings affect test/build tools, including fingerprint's minimatch 10.2.6. Use trusted, reviewed repository patterns and the locked toolchain; do not expose these utilities as request handlers. Keep .easignore exclusions and inspect the actual proposed upload archive before an approved build. Broad overrides or audit's suggested Expo downgrade are not validated remedies. Refresh both scopes at release; new findings or changes in exposure require reassessment.

CI rejects high/critical **production dependency** findings and checks Expo alignment. It does not claim all dependencies are clean. Remaining full-scope findings remain tracked; artifact inspection, owner QA and explicit build/distribution approvals are still required.

## Native configuration preparation

The resolved iOS template initially allowed arbitrary network loads. Reviewed delivery targets now register config/withReleaseTransport.cjs: iOS ATS allows no arbitrary loads or localhost exceptions; Android disables cleartext and rejects unreviewed network-security overrides. Untargeted local development retains its HTTP/Metro behavior. Authentication, CSRF, server TLS and APIs are unchanged.

npm run check:release-transport runs safe Expo introspection in memory for preview, demo-testflight and connected testflight. It verifies transport, disabled camera/microphone declarations, static web output and delivery modes. Connected configuration uses only https://api.example.test and makes no service request. All three passed locally. These are resolved source configurations, not merged binary manifests or native builds.

## Executed checks and remaining gates

- TypeScript and **236 tests / 25 suites** passed. Existing assertions were retained; nine new cases cover source/resolved permissions, static web delivery and transport policy.
- Online Expo alignment passed; pinned expo-doctor@1.21.9 passed **20/20** checks. Doctor was a diagnostic invocation, not a new app dependency.
- Demo preparation, production audit gate and all three resolved configuration profiles passed. Git whitespace validation passed before commit.
- Initial local discovery hit the temporary dependency backup while it was moving. The backup was removed, discovery was scoped, and the full suite rerun successfully. Interrupted/failed attempts are not counted as passes.
- No SDK 58 export/browser/native build was run. #42's SDK 57 export/browser evidence does **not** validate this upgrade.

Before distribution: verify the SDK 58 EAS image/tool versions (Expo currently documents Xcode 27.1 via sdk-58), signed release startup, navigation/pager, date picker/local-day behavior, retained storage/upgrade, keyboard/large text/safe areas, optional photo picker, final permissions and HTTPS behavior on actual devices. SDK 58 changes navigation internals, iOS lifecycle/layout and Android release shrinking; unit tests do not establish these outcomes. Confirm phone OS support against the pinned SDK before promising compatibility. Apple/Expo/signing and explicit build approval remain pending.

Learning stays at **TCH-009F**. This work adds no Java/SQL assignments or feeding persistence solutions. See the [delivery roadmap](PROTOTYPE-DELIVERY-ROADMAP.md) for milestones and owner actions.

Sources: [Expo upgrade](https://expo.dev/blog/how-to-upgrade-to-sdk-58), [release notes](https://expo.dev/changelog/sdk-58), [plugin introspection](https://docs.expo.dev/config-plugins/development-and-debugging/), [URI advisory](https://github.com/advisories/GHSA-qr28-fpjm-wq7f), [parser advisory](https://github.com/advisories/GHSA-wp8c-jm64-5g84), [matcher advisory](https://github.com/advisories/GHSA-g3hv-75wg-m249). Audit results are dated, not a security certification.
