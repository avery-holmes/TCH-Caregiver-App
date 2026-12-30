# Prototype distribution: iPhone, Android and web

Updated 2026-12-30. Follow the [delivery roadmap](PROTOTYPE-DELIVERY-ROADMAP.md) and [tester runbook](PROTOTYPE-TESTER-RUNBOOK.md). They supersede the earlier ad-hoc-only / connected-TestFlight-only sequence.

## Milestone A first

The offline fictional walkthrough can be distributed without AWS or the feeding backend. `preview` prepares an Android APK/iOS registered-device ad hoc build. `demo-testflight` prepares the offline iPhone TestFlight build. Both resolve to offline-demo mode and omit account entry points; local history stays on each device.

The existing `testflight` profile is reserved for Milestone B's connected beta. It still requires an approved HTTPS API origin. A valid URL is configuration shape, not deployment approval. Normal local development retains the account/offline choice.

| Prerequisite | Current evidence |
| --- | --- |
| Device priority | iPhone first; Android and web preparation retained; exact tester models/OS versions pending |
| Apple membership | Enrollment reported in progress; active membership not verified |
| Expo account | Earlier sign-in/namespace ownership reported; selected owner/project and remote state need verification |
| EAS project | No project ID configured; no project created/linked here |
| Identifiers | Existing `com.averyholmes.tch.demo`, build 1; availability/registration not verified remotely |
| Demo configuration | Offline internal/store profiles and preflight prepared; no approved cloud build |
| Artifact/device evidence | No signed APK/IPA, installation, upgrade or physical-device signoff |
| Dependency release review | Critical cross-spawn tooling finding patched compatibly; remaining advisories tracked in the validation record |

Run `npm run check:demo-delivery` for local preparation checks. It neither builds nor uploads source. A JavaScript export does not establish native compilation/signing. Account, source-upload/build cost, signing, submission and tester invitations require the relevant explicit approvals.

## Platform routes

Android can use a privately shared signed APK without a Play Store release. Review download access and install only the approved artifact. iPhone TestFlight requires active Apple membership, a matching App Store Connect record, signing, upload/beta metadata and review for the first external build. Ad hoc iOS requires registered tester devices and a matching provisioning profile; it is an alternative distribution route, not an enrollment bypass.

Expo Go/browser review may assist development if compatible; neither is delivery of the planned standalone prototype. Web remains a demo/development target, with no public hosting authorized. Tablet support needs actual layout/device checks rather than an all-device claim.

The [runbook](PROTOTYPE-TESTER-RUNBOOK.md) contains owner steps, future commands, physical-device cases and fictional-only tester notes. No message, invite, remote project, signing credential or paid build was created by this work.
