# Local runtime sessions and HTTPS preparation

Checkpoint 2026-12-23. Shared-session wiring is now part of the Java artifact and **off by default**. Local HTTP/memory sessions remain the normal mode. This change does not start/restart an app, modify a developer database, create credentials/schemas, enable a hosted profile, provision AWS, deploy, or touch Avery's feeding work.

Further preparation: [credential bootstrap/readiness/TLS](CREDENTIAL-BOOTSTRAP-READINESS.md) adds disabled login-slot references, a separately enabled status probe and real pgJDBC TLS conformance tests. These do not enable a hosted environment.

## Modes and activation

| Mode | Profiles/settings | Behavior |
| --- | --- | --- |
| Existing local default | `local`; `tch.sessions.enabled=false` | Existing servlet memory sessions and local Flyway behavior |
| Local shared sessions | `local,shared-session`; enabled and schema-reviewed both true | Credential-free JDBC sessions, restricted separate pools, explicit filter registration and cleanup |
| Direct loopback HTTPS | Add `https-local` last; supply a local PKCS12 keystore/password | TLS 1.2/1.3, Secure/HttpOnly/Strict JSESSIONID cookies and normal certificate validation |
| Hosted or mixed hosted profiles | `aws`, `prod`, or combining them with `local` | Startup rejected; no hosted policy exists in this increment |

The `shared-session` profile and enable flag must agree. Selecting only one stops startup rather than silently falling back to memory. `schema-reviewed=true` is an operator assertion about completed preparation, not deployment approval and not a substitute for actual checks. Defaults are false/false. The Spring Session library is Boot-managed 3.5.7, now a related runtime dependency; Boot's automatic session-store configuration is explicitly excluded so dependency presence cannot switch the default session store.

`RuntimeSessionPolicy` runs before datasource/server bean creation. It allows only known local/test profile combinations, rejects forwarded-header trust and hosted mixtures, and requires literal loopback binding for shared/TLS modes. Shared database URLs must name loopback PostgreSQL endpoints without embedded user/password/options or unreviewed query keys. Multi-host/remote RDS URLs are rejected in this local increment. Runtime Flyway, SQL initialization and session-schema initialization must all be off. TLS requires Secure cookies and reviewed protocols; HTTP-only cookie protections remain intact.

The previous local-only guard moved out of `SecurityConfig` into this earlier policy hook; authentication, password encoding, authorization, CSRF, CORS and route definitions are unchanged. This also closes the old possibility of admitting a hosted profile merely by mixing it with `local`.

## Runtime wiring

`SharedSessionConfiguration` is conditional on the explicit Spring profile and flag. It wires the existing primary application Hikari datasource/transaction manager and a separate bounded session pool (maximum 3, minimum idle 0, bounded connection/validation waits). The application pool retains its existing maximum of 5. Read-only startup checks reject elevated/owner-capable connections, require the existing account projection and session-table shape/DML privileges, and fail on a missing schema. They do not create/grant/migrate anything.

The configuration uses the promoted versioned `SessionAttributeCodec`: only actor UUID/CSRF token is stored; lookups select account ID/email/display name with an empty password hash, preserving the existing Caregiver type. Generic caregiver authority is derived server-side and child membership stays live in the database. No arbitrary class/JDK decoder fallback. Corrupt/missing/unavailable identity data fails closed with sanitized conversion errors. Hosted failure-response/telemetry and codec rollout/recovery still need review.

The session filter is explicitly registered before Spring Security. Cookie name/path remain JSESSIONID and `/`, with HttpOnly and Strict SameSite; Secure follows the validated direct-TLS setting. The existing idle setting is honored (default 30 minutes). Expired sessions cannot authenticate, and a scheduled cleanup job runs at most once per minute by default using session DML only. Multiple local nodes share PostgreSQL; no memory fallback is used on JDBC failure. Existing separate repository tests exercise expiration/deletion, while runtime tests check scheduled-task registration without time-based sleeps.

## Database prerequisites

Use a separately prepared **synthetic** loopback database and reviewed application/session LOGIN credentials, bound to the NOLOGIN permission groups described in [SESSION-AND-DATABASE-ROLES.md](SESSION-AND-DATABASE-ROLES.md). Migrate account/profile/membership/invitation schema with the owner/migration connection, install the dependency's PostgreSQL session schema in `tch_sessions`, and apply explicit grants before runtime starts. Reserve Avery's feeding V3; no numbered session/application migration is introduced here.

The disposable bootstrap SQL intentionally refuses normal databases. Do not remove its guards or use a developer administrator in the runtime to force startup. A hosted bootstrap/migration/credential activation task remains separate work. This PR never reads existing local credentials or opens/imports old H2 data.

Required process configuration when prerequisites have been completed:

- Existing `TCH_DATABASE_URL`, `TCH_DATABASE_USERNAME`, `TCH_DATABASE_PASSWORD`: restricted application identity.
- `TCH_SESSION_DATABASE_URL`, `TCH_SESSION_DATABASE_USERNAME`, `TCH_SESSION_DATABASE_PASSWORD`: separate restricted session identity, same reviewed synthetic database.
- For HTTPS only: `TCH_LOCAL_TLS_KEYSTORE` (file resource) and `TCH_LOCAL_TLS_PASSWORD`.

Passwords belong in process environment/secret tooling, not shell arguments, public Expo settings, source, URLs or GitHub. An injected secret does not create a database login or hot-reload an existing pool; rotation and graceful replacement must be reviewed separately.

## Local HTTPS rehearsal

This section is a manual reproduction guide **after** the synthetic database/role/schema prerequisites. It does not authorize provisioning, production certificates, system trust installation or changing an existing database.

From the repository root with JDK 21, create an ignored local-only certificate. `keytool` prompts for a password; do not put it in arguments:

```powershell
keytool -genkeypair -alias tch-local -keyalg RSA -keysize 2048 -validity 7 -dname 'CN=localhost' -ext 'SAN=DNS:localhost,IP:127.0.0.1' -storetype PKCS12 -keystore .tools/https-local.p12
```

Do not commit the keystore or use it for real users/devices. Set `TCH_LOCAL_TLS_KEYSTORE=file:./.tools/https-local.p12` and obtain `TCH_LOCAL_TLS_PASSWORD` through a local secret prompt/manager, then (after building and configuring both restricted DB identities) run:

```powershell
java -jar server/target/tch-beta-service-0.1.0-SNAPSHOT.jar --spring.profiles.active=local,shared-session,https-local --tch.sessions.enabled=true --tch.sessions.schema-reviewed=true
```

Default HTTPS address is `https://127.0.0.1:8443`. A self-signed certificate is not trusted by browsers/system clients automatically. Use an explicitly scoped development trust setup; do not disable verification, use `curl -k`, install a root globally, or bypass warnings to claim a pass. Phone/browser trust and web/API origin/SameSite behavior are not established by the automated Java client tests. Existing exact-origin CORS remains unchanged.

Forwarded/X-Forwarded headers are ignored. This is direct TLS, not a trusted load-balancer configuration. HTTPS tests verify that spoofed forwarded headers do not make plain HTTP secure; actual ALB proxy trust, trusted CIDRs/header stripping, listener/TLS policy and generated security groups remain review gates. No public network endpoint or proxy path is created.

The existing HTTP Expo preview is not switched to this TLS API. Changing only its API URL does not prove browser cookie compatibility: scheme/site/origin behavior needs a reviewed HTTPS frontend/proxy or native-client test plan. Do not weaken SameSite or CSRF to bypass that integration step.

## Executed checks and limits

CI runs normal Maven verify plus the separate `session-preparation` test profile. The two-node HTTP tests now start **BetaApplication**, exercising runtime wiring instead of a duplicate test configuration. They cover register/login/rotation, context replacement, CSRF/logout/replay, child/profile writes, real invitation acceptance, VIEWER denial and member removal under restricted logins. Negative starts prove missing session schema is not created automatically and administrative runtime credentials are rejected. Default-mode HTTP tests assert no JDBC SessionRepository bean exists.

HTTPS tests create a short-lived certificate/private keystore only in JUnit's temporary directory using JDK keytool. A client trust store contains exactly that generated certificate; default hostname/certificate validation remains active, and an untrusted client fails its handshake. Two TLS nodes exercise Secure/HttpOnly/Strict cookies, HSTS, cross-node login and logout. No OS/JVM global trust, external CA, cloud endpoint, real account or production secret is used. These tests are actual local TLS, not an AWS/RDS failover or iPhone result.

With Java 21 and Docker, from `server/`: `./mvnw -B -ntp verify` then `./mvnw -B -ntp -Psession-preparation test` (use `bash ./mvnw` on Linux/macOS). Without Docker, run `-Dtest=RuntimeSessionPolicyTest,PhotoAndThrottleTest test` and `-Psession-preparation -Dtest=SessionAttributeCodecPreparationTest test`; those run units/compile, not PostgreSQL/HTTP/TLS integration. The archive check now requires dormant runtime code/library and default-off settings while excluding test/bootstrap scaffolding.

## Remaining before a hosted family beta

Review hosted startup policy, certificate-verified RDS connectivity/CA rotation, credential bootstrap/rotation, separate migration execution, readiness/health behavior, proxy trust and browser/native cookie/origin behavior, distributed abuse controls, sanitized monitoring, recovery/session invalidation and security/privacy. Cloud expenditure, deployment, physical-device builds/distribution and real-data use remain explicit approval gates. CloudFormation gates stay NOT_APPROVED/BLOCKED; this local wiring does not satisfy them.

Sources checked 2026-12-23: [Spring Session 3.5 JDBC](https://docs.spring.io/spring-session/reference/3.5/configuration/jdbc.html), [Spring Boot 3.5 web-server TLS and proxy configuration](https://docs.spring.io/spring-boot/3.5/how-to/webserver.html). For the hands-on Java sequence, see [JAVA-REFRESHER-HANDOFF.md](JAVA-REFRESHER-HANDOFF.md); feeding ownership/contract are unchanged.
