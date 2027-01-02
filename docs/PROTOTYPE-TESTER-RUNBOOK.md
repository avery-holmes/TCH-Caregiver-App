# Private prototype distribution and tester runbook

Updated 2027-01-01. Use fictional aliases/events/photos only. No build, upload, signing registration, invitation or message to Michelle/Jake has been executed. iPhone is first; Android APK and web preparation remain supported targets. Exact models/OS versions are pending.

## Profiles and what testers get

| Profile | Purpose | Needs hosted API? | Output after an approved build |
| --- | --- | --- | --- |
| `preview` | A: offline fictional demo | No | Android APK; physical iOS ad hoc build for registered devices |
| `demo-testflight` | A: offline fictional iPhone demo | No | Store-signed build eligible for App Store Connect/TestFlight processing |
| `testflight` | B: connected fictional beta | Approved HTTPS origin required | Store-signed connected build; feeding API/device gates must pass first |

Build targets/modes are validated in `config/delivery.cjs`. Offline mode opens the local setup directly, labels it fictional/device-local and constructs no account client. It preserves the existing alias/event storage rather than migrating or uploading it. A normal local development run retains account/offline choices. Public Expo environment variables are not a place for secrets.

## Personal/account prerequisites Avery can complete now

1. Finish Apple Developer enrollment and verify active membership. The latest reply indicates enrollment in progress; it is not verified active. Apple currently lists USD 99/year, with regional/eligibility variations; Avery handles identity, agreements and payment.
2. Choose the owning Expo namespace/project; confirm the existing bundle/application ID `com.averyholmes.tch.demo` is intended and available. No project is linked and no ID is fabricated. Review project creation/linking before changing a remote account.
3. For TestFlight, create/review the matching App Store Connect app record, age rating, contact/support/privacy URLs and beta test information. Supply real owner/contact details privately; do not invent them. Review export-compliance/privacy answers against the actual binary rather than guessing.
4. Review EAS account access, build allowance/cost and signing flow. Keep Apple IDs, passwords, API keys, provisioning profiles and signing credentials outside chat/Git. An account sign-in is owner-operated when required.
5. Decide distribution route: TestFlight external testers for Michelle/Jake, or registered-device ad hoc if explicitly selected. Do not grant App Store Connect console roles merely to install a beta. Android private APK does not require a Play Store release.

The source now targets SDK 58. Expo documents the sdk-58 EAS image as Xcode 27.1; verify the selected image, pinned SDK minimum device OS and Apple's current upload rules in the concrete build request. The earlier Apple upload floor is not a promise that SDK 58 supports iOS 13 devices. No native build has validated this upgrade. Enrollment, build queues and external review have no guaranteed completion date. See [dependency/native readiness](DEPENDENCY-RELEASE-READINESS.md).

## Local preparation — safe to run now

```sh
npm run check:demo-delivery
npm run check:expo
npm run audit:runtime
npm run check:release-transport
npm run typecheck
npm test -- --ci --runInBand
```

Demo/transport preflights report source preparation separately from an installable artifact and perform no cloud actions. Alignment/audit query public package metadata. Release transport introspection checks all three profiles without generating native projects; untargeted local development still supports localhost. Review the full-scope dependency findings and `.easignore`; inspect actual upload exclusions before authorizing a build. A passed production audit is not a clean full audit or signed IPA/APK evidence. SDK 58 has not been exported or built in this increment.

## Future commands — approval required, not executed here

After project/identifier/signing review and explicit build/upload authorization:

```sh
eas build --platform ios --profile demo-testflight
eas build --platform android --profile preview
```

Then inspect the actual artifact/build logs and merged permissions, and test on an owner device. Before submission/private sharing, review build ID, commit, mode, version/build number, cost/allowance, download access and the evidence below. Separately approve submission and invitations:

```sh
eas submit --platform ios --id <reviewed-build-id>
```

These commands may upload source/use build allowance. No `latest` CLI version is installed or cloud build run automatically. Record the tested EAS CLI version at execution. The first external TestFlight build requires Apple beta review. Prepare an email-only private tester group; no public invitation link is needed. Keep automatic tester notifications off until explicitly approved.

## Owner physical-device acceptance

Record device/model/OS, build ID/version, commit, delivery mode, date, test alias, pass/fail and private evidence location. No passwords, tokens, real child data, private photos or tester emails in public issues.

| A: offline scenario | Expected result | iPhone | Android |
| --- | --- | --- | --- |
| Fresh install / first launch | Fictional/local-only notice; no account/API failure screen | Pending | Pending |
| Blank aliases / fictional aliases | Blank uses documented sample aliases; edited aliases persist; duplicate validation stays usable | Pending | Pending |
| Keyboard / large text / screen reader | Fields and Start demo accessible; form scrolls and errors remain visible | Pending | Pending |
| Setup → dashboard | Consistent TCH branding and fictional notice; care plan clearly illustrative | Pending | Pending |
| Log fictional care and revisit history | Expected entry appears once with chosen time/caregiver | Pending | Pending |
| Airplane-mode cold start / force quit / restart | Local flow and saved history work without the server | Pending | Pending |
| Upgrade from earlier test build | Existing aliases/history retained; no data upload or destructive reset | Pending | Pending |
| Native time picker cancel / locale / date change | No unintended change, crash or incorrect local day | Pending | Pending |
| Permissions | No camera/microphone prompt for offline walkthrough; inspect final artifact declarations | Pending | Pending |
| Narrow phone / tablet smoke | No clipped primary actions; verify supported tablet behavior, not an all-device claim | Pending | Pending |

Use disposable fictional installs for reset/failure tests. Do not corrupt retained tester history. Unit tests cover storage failures; actual devices still require normal persistence/upgrade checks. A failure blocks sharing until fixed/retested or explicitly reviewed within the fictional scope.

For B, additionally verify separate accounts, invite target/expiry/replay, live role changes, owner-only profile/photo edits, logout/expiry, native cookie restoration/restart behavior, server-confirmed feeding creation, viewer rejection, two-device refresh, duplicate submission/network failure and original-programmed/delivered field meanings. Use [TestFlight readiness](TESTFLIGHT-READINESS.md) and the actual reviewed Java feature.

## Prepared tester notes — do not send yet

TCH Demo is a fictional walkthrough. Use made-up aliases, values and notes only. It is not for care decisions. In the offline demo, each device has separate local records; signing in/sharing is not available. Please explore setup, logging and history for 20–30 minutes, close/reopen the app, and report confusing wording, clipped buttons or unexpected behavior. Share device/build and reproduction steps through the owner's chosen private feedback channel; include no real health information in screenshots.

Feedback channel, support/privacy URLs, tester contact details and first artifact remain owner-supplied. Invitations and real-data use each need separate authorization.

Sources checked 2026-12-30: [Expo build setup](https://docs.expo.dev/build/setup/), [internal distribution](https://docs.expo.dev/build/internal-distribution/), [iOS submission](https://docs.expo.dev/submit/ios/), [Apple enrollment](https://developer.apple.com/programs/enroll/), [external testers/review](https://developer.apple.com/help/app-store-connect/test-a-beta-version/invite-external-testers), [current upload requirements](https://developer.apple.com/support/upcoming-requirements/).
