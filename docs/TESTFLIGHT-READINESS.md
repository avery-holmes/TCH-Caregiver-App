# TestFlight readiness: offline demo and shared beta

Updated 2026-12-30. Milestone A is an offline fictional demo; Milestone B is separate caregiver accounts and shared persistent feedings. Both can use TestFlight, but only B needs the hosted API. See the [delivery roadmap](PROTOTYPE-DELIVERY-ROADMAP.md) and [tester runbook](PROTOTYPE-TESTER-RUNBOOK.md). No distributed build, hosted service or physical-device validation is claimed.

## Milestone A gate

Use `demo-testflight`, not the connected `testflight` profile. The app opens the local fictional walkthrough without account API calls. Before approved distribution: active Apple membership, intended Expo owner/EAS project and bundle registration, signing, dependency release review, a signed owner QA build, native permission/persistence/accessibility checks, App Store Connect metadata/compliance and explicit upload/invitation approval. Enrollment is reported in progress. No backend or feeding Java implementation is required for A.

## Prepared configuration

`preview` and `demo-testflight` are offline; `testflight` is the connected-beta store profile. `config/delivery.cjs` validates profile/target/mode and rejects missing, HTTP, loopback or credential/path/query-bearing origins for connected beta. This does not approve an arbitrary HTTPS endpoint. Supply `EXPO_PUBLIC_BETA_API_URL` only for the reviewed connected environment. Public Expo variables are bundled; never put credentials there.

No bundle identifier was changed, no EAS project ID was fabricated, and no Apple/EAS credentials were read, created or stored. `server/`, `.tools/`, `.env*` and key/certificate files remain excluded from EAS uploads.

## Account and submission prerequisites

1. Confirm Apple Developer Program membership. The earlier checkpoint said Expo account only; current membership has not been verified. Apple's published fee is USD 99/year, with regional variations/eligible waivers. Enrollment, agreements and payment belong to Avery.
2. Confirm whether `com.averyholmes.tch.demo` is the intended registered bundle ID; create the matching App Store Connect app record and review name, privacy/support information and export-compliance answers. Do not guess compliance answers or accept agreements automatically.
3. Link the intended EAS project/account and configure signing through the approved EAS/Apple flow. Keep signing material outside GitHub.
4. Approve cloud build execution separately. Build preparation does not authorize paid builds, submission or tester invitations.
5. After the physical-device gates below pass, approve EAS Submit/App Store Connect upload. The first build for external testers requires Apple beta review. Michelle and Jake should be external testers unless they independently need App Store Connect team roles; do not grant console privileges just to distribute a beta.

Commands for later approved use, **not executed by this preparation**:

```sh
eas build --platform ios --profile testflight
eas submit --platform ios --id <reviewed-build-id>
```

## Milestone B native validation — physical iPhone evidence required

Record device/iOS/build/API version, date, tester alias and outcome for each case. Do not put passwords, tokens, real child information or private photos in evidence.

| Case | Required behavior |
| --- | --- |
| HTTPS/API configuration | Phone reaches approved hosted service; TLS validates; no localhost fallback or ATS exception |
| Independent accounts | Two devices sign into different fictional accounts; no shared passwords |
| Cold start / foreground / background | Session restoration is tested after each transition; any expiry leads clearly to sign-in without showing another account's data |
| Force-quit / device restart | Verify actual iOS HTTP cookie persistence; current browser behavior is not proof. If persistence is insufficient, agree a reviewed maintained native session design before shipping |
| Server restart / rolling replacement | Use the existing tested JDBC session foundation under the reviewed hosted profile. Default memory sessions are not the chosen hosted policy; actual hosted/native continuity remains unverified |
| Logout / expiry | Private views, photos, drafts and invitation tokens clear; expired requests cannot perform mutations |
| Invite acceptance | Only the targeted account can accept; expiry/replay/revocation fail; retrying a failed list refresh does not replay acceptance |
| Permissions | Viewer/contributor read profile/photo but cannot modify them; owner changes apply to subsequent requests in existing sessions |
| Photo | Native image picker permission/recovery, upload, read, invalid-file failure and removal are tested |
| Connectivity | Airplane mode, timeout, interrupted sign-in/save and reconnect show actionable errors; no success before server acknowledgement |
| Feeding | Practice remains explicitly fictional. Shared persisted feeding tests wait for Avery's approved Java API and integration |

The existing implementation uses Spring cookie/CSRF sessions and credentialed fetch. No token/password is added to AsyncStorage, no custom token system is substituted, and no native persistence claim is made by Jest or Expo export.

## Approval checkpoints

AWS recurring-cost/resource plan → deployment/public endpoint → EAS build → submission/external invitations → real-data release. Each requires the relevant explicit approval. This work performs none of those actions.

Sources checked 2026-11-29: [Apple membership](https://developer.apple.com/programs/enroll/), [TestFlight](https://developer.apple.com/testflight/), [external testers](https://developer.apple.com/help/app-store-connect/test-a-beta-version/invite-external-testers), [EAS profiles](https://docs.expo.dev/build/eas-json/), [iOS submission](https://docs.expo.dev/submit/ios/), [Expo authentication](https://docs.expo.dev/develop/authentication/).
