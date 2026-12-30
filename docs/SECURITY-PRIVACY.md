# Security and privacy boundary

Updated 2026-12-27. TCH remains a synthetic-data development/portfolio application. Implemented local security controls do not establish a production identity service, hosted beta readiness or HIPAA compliance. No real child, caregiver or patient information is authorized by these changes. There is no live EHR/FHIR connection.

## Current implementation and evidence

| Area | Implemented in the independent development stack | Boundary |
| --- | --- | --- |
| Offline demo | Fictional care events stored locally with AsyncStorage | Separate from authenticated account preview; no migration or shared feeding persistence |
| Account preview | Spring Security sessions, password hashing, CSRF and an exact configured browser origin | Local/test runtime only; not production identity assurance or device validation |
| Child access | PostgreSQL profiles, photos, caregiver memberships/invitations and server-side role enforcement | Synthetic fixtures; real-data permissions/consent and retention remain unreviewed |
| Shared sessions | Explicitly enabled JDBC sessions with separate database permissions, credential-free serialized identity and live membership checks | Default remains servlet memory sessions; hosted/mixed profiles are rejected |
| Transport | Temporary loopback HTTPS/PostgreSQL verification tests; pinned public RDS regional roots packaged read-only | No hosted certificate, approved live DB identity, ingress/proxy trust or deployment |
| Operational preparation | Disabled login slots, status-only readiness, gated infrastructure proposals and CI | No operational secret activation, paid resources, production audit trail or actual cloud recovery evidence |

The independent foundation is merged through #41 (`84df3fd`). The current [delivery roadmap](PROTOTYPE-DELIVERY-ROADMAP.md) separates offline demo, hosted fictional beta and real-data gates. An older checkout or local server may not contain the current code; use actual branch/commit and CI evidence. Code merges are not deployment or device signoff.

## Browser and session regression boundary

`SharedSessionSecurityPreparationTest` exercises the existing application over loopback HTTP with disposable PostgreSQL. It checks exact-origin preflights (including scheme/port/lookalike/opaque-origin rejection), disallowed methods/headers, credentialed writes with missing or another session's CSRF token, and a positive authorized write. Database assertions distinguish rejected requests from accidental persistence.

The expiry scenario adjusts only a synthetic session's stored timestamps, with scheduled cleanup delayed. It replays its old cookie/token on two live application instances, checks rejection and isolation from a different active caregiver, then verifies reauthentication requires a fresh CSRF token. This models sequential requests after idle expiration; it does not prove cancellation of an already-running request, an absolute maximum login lifetime or a concurrent expiry/logout race.

Java's HTTP client supplies explicit Origin headers and cookie jars; it does not implement a browser's CORS/SameSite enforcement. These are server-side regression tests, not physical-browser/native-device signoff. CORS is a browser-origin control, not a substitute for authentication, child membership or CSRF. The private readiness route's separate GET-only/default-off contract is documented in [credential/readiness preparation](CREDENTIAL-BOOTSTRAP-READINESS.md).

## Repository hygiene

Exclude personal images/data, local environment files, generated Expo state, dependencies, signing material, credentials and service-account files. Tests use disposable generated credentials and visibly fictional fixtures. Never log production request bodies, photos, passwords, tokens or SQL values; actual hosted log/trace redaction and access policies need review.

## Gates before shared beta or real information

1. Review and explicitly approve the stacked changes; integrate Avery's committed feeding feature against the [agreed contract](FEEDING-API-CONTRACT.md). The validation endpoint is not a save endpoint.
2. Complete hosted startup, trusted ingress/header handling, HTTPS origins/cookies, RDS CA packaging, controlled migration/secret activation and least-privilege IAM/KMS review. All infrastructure gates remain blocked.
3. Exercise synthetic multi-caregiver flows on actual browsers/iPhones/Android devices, including login, idle expiry, logout, membership revocation, profile/photo access and network failure. See [distribution readiness](TESTFLIGHT-READINESS.md).
4. Review security-sensitive audit history, monitoring/redaction, account recovery, abuse controls, invitation delivery, consent, photo handling, retention/deletion and environment separation.
5. Approve costs and perform actual isolated cloud backup/restore, credential rotation and incident recovery checks before any hosted release. Disposable PostgreSQL tests do not establish RDS recovery objectives.
6. Complete appropriate security/privacy and regulatory review before real health information. Functionality, passing tests and encryption alone do not establish compliance.

Implementation sequence and evidence: [testing strategy](TESTING-STRATEGY.md), [operational readiness](OPERATIONAL-READINESS.md). Learner ownership/current SQL checkpoint: [Java handoff](JAVA-REFRESHER-HANDOFF.md).

Follow-up 2026-12-29: [activation/HTTPS preparation](CREDENTIAL-ACTIVATION-HTTPS.md) describes the disposable-only activation rehearsal and public trust packaging, plus remaining operational secret/version/recovery and ingress/throttle blockers. No real credentials or hosted profile are activated.

Reference behavior checked 2026-12-27: [Spring Security 6.5 CORS](https://docs.spring.io/spring-security/reference/6.5/servlet/integrations/cors.html), [CSRF](https://docs.spring.io/spring-security/reference/6.5/servlet/exploits/csrf.html), [Spring Session 3.5 expiry API](https://docs.spring.io/spring-session/reference/3.5/api.html). Passing results must be taken from the PR's actual CI run, not inferred from test source.
