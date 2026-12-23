# Shared sessions and database-role preparation

Prepared 2026-12-14. Tested preparation for a synthetic beta, not an enabled hosted application. The default runtime retains process-memory sessions, authentication/CSRF/CORS and the hosted startup guard. No learner feeding source/tests, V3, existing migration, UI behavior or data changes. No AWS resources, deployment, secret retrieval or real information are involved.

Updated 2026-12-23: the codec and configuration tested at the 2026-12-20 checkpoint are promoted into explicit, default-off local runtime wiring. Tests now start BetaApplication and add direct loopback TLS. See [runtime sessions/HTTPS](RUNTIME-SESSIONS-HTTPS.md) for activation, startup checks and hosted gates; [Java refresher handoff](JAVA-REFRESHER-HANDOFF.md) preserves Avery's feature lessons.

## Direction and isolation

Local shared sessions use PostgreSQL with a separate schema/connection identity. Hosted policy, DB/proxy TLS, rollout/recovery and physical-device testing remain separate requirements.

The existing Boot 3.5.16 build manages Spring Session JDBC **3.5.7**, now a related runtime dependency. Automatic store switching is excluded; the shared-session profile, enabled flag and reviewed schema are all required. Hosted profiles remain blocked. Build-helper **3.6.1** is still limited to the extended `session-preparation` Maven test profile with separate class/report directories. CI requires dormant runtime wiring/default-off settings and rejects test/bootstrap scaffolding.

## Proposed identities

| Identity | Authority | Boundary |
| --- | --- | --- |
| Separate bootstrap administrator | Fresh role/ownership/ACL provisioning and reviewed credential binding | Never supplied to app tasks |
| `tch_schema_owner` NOLOGIN | Stable schema/object/history owner; CREATE within the dedicated database | No superuser, cluster role/database creation, replication or RLS bypass |
| `tch_migrator` NOLOGIN group | CONNECT and explicit SET ROLE to schema owner | Does not inherit ownership automatically; never supplied to app tasks |
| `tch_runtime` NOLOGIN group | CONNECT/public USAGE; explicit existing care-table permissions | No DDL, TEMP, TRUNCATE, history/session access or owner membership |
| `tch_session_runtime` NOLOGIN group | CONNECT/session USAGE; explicit session-table DML | No care data, DDL or application-role membership |
| Separate rotatable LOGIN identities | Inherit one approved group each | No elevated cluster privileges or cross-group membership |

The proposal's generated runtime secret now names **`tch_app_login_a`**, a proposed login, rather than the NOLOGIN group. Generating it still creates neither a login nor grants. Separate session/migration credentials and their scoped injection remain future work; the Express template does not configure a second pool today.

Application grants match existing SQL: accounts SELECT/INSERT; profiles SELECT/INSERT/UPDATE; memberships SELECT/INSERT/UPDATE/DELETE; invitations SELECT/INSERT/UPDATE. No blanket ALL TABLES/SEQUENCES, future-table or feeding grants. Current UUID tables need no sequence grants. Feature additions require reviewed explicit ACLs. These service permissions do **not** enforce child authorization; existing server membership checks remain essential.

## Executable references

`infra/postgres/bootstrap-roles.proposal.sql` requires a marked fresh database named `tch_role_probe_<32 hex digits>`, no existing TCH roles/public objects/session schema, and a caller-owned transaction. It creates NOLOGIN roles and schema/ACL scaffolding, never credentials, LOGIN activation, care/session tables or a migration. Existing roles cause failure, not reconciliation. Markers/name checks prevent accidents; they are not authorization. The script intentionally refuses ordinary local/hosted databases. Do not remove guards to run it there.

The reference revokes PUBLIC database CONNECT/TEMPORARY and public-schema access, grants owner CREATE for schema transfer, and explicitly gives bootstrap/migrator SET ROLE access. PostgreSQL 17 CREATEROLE alone does not confer that access. Tests use a separate non-superuser CREATEROLE identity that owns each fresh database; container superuser credentials only create/dispose isolated databases and test identities. Actual RDS administration, IAM/KMS and TLS remain unverified.

`infra/postgres/grant-runtime-v2.proposal.sql` requires that marked target and explicit schema owner. It grants only the four existing tables after migrations. Tests explicitly stop Flyway at V2, preserving Avery's future migration ownership. Neither script is an application migration or automatically executed initializer.

The fixture executes each complete PostgreSQL script atomically with rollback on error, preserving dollar-quoted blocks. Real restricted logins verify ownership, allowed writes/rollback, denied DDL/TEMP/history/escalation, cross-schema isolation and no automatic access to future tables/functions. Default function EXECUTE is revoked globally for the owner: schema-local revokes cannot undo global PUBLIC grants.

Before hosting, implement a reviewed exact-account/database/secret bootstrap task. Run controlled Flyway with the migration login and explicit SET ROLE, then explicit feature grants; failure stops rollout. Disable runtime Flyway/schema initialization in the future hosted configuration. Local behavior is unchanged. Coordinate future migration locations/versions after Avery commits V3; none is allocated here. A separate session schema/history/location is proposed to avoid the feeding stream, but no second initializer exists yet.

## Shared-session proof and limits

The opt-in proof imports the dependency's PostgreSQL schema only into a disposable session schema, then operates with session-table DML permissions. No schema copy or numbered migration is saved. It checks:

- A new repository restores a minimal synthetic security context and CSRF attribute; principal indexing works.
- Session-ID changes invalidate the old lookup across repositories.
- Deletion removes attributes; an existing stale attribute update cannot recreate the session.
- Expired sessions cannot restore before cleanup; explicit cleanup removes expired rows/attributes and retains active sessions.
- Independent attribute changes from stale snapshots survive successive saves. This is not an arbitrary race/same-attribute conflict guarantee.

Those original six tests remain repository checks. `SharedSessionHttpPreparationTest` now runs BetaApplication with real runtime wiring and restricted identities. It covers register/login/rotation, cross-node reads/replacement, CSRF/logout/replay, invitations, VIEWER denial and live member removal. Negative starts cover missing schema and administrative credentials. HTTPS tests add scoped certificate trust, Secure cookies/HSTS and ignored spoofed forwarded headers. Authentication/CSRF/CORS/routes are unchanged; the startup guard moved to an earlier stricter gate. Default memory mode is covered separately.

Tests inspect attribute bytes and UUID indexing. Local replacement/TLS do not establish RDS failover, arbitrary race safety, hosted proxy behavior or iPhone persistence. Scheduled cleanup registration is checked without timing sleeps. Already-authorized requests may complete after logout/revocation. Codec units reject failed account lookups; real outage/recovery HTTP behavior remains a gate, with no memory fallback permitted.

### Required security integration

`AccountStore.Caregiver` includes `passwordHash`, implements Serializable and is the authenticated principal. Default JDBC attributes use JDK serialization. **Do not enable that combination unchanged.** Use a versioned, allowlisted credential-free identity representation and reconstruct/check the expected principal server-side while preserving controller contracts. Never persist password hashes, credentials, care notes/photos, request bodies or child-role snapshots in sessions. Review deserialization/class-version compatibility. The fixture's default serialization of synthetic UUID/security objects is not approved production serialization. Authentication/controllers are unchanged here.

The promoted runtime `SessionAttributeCodec` accepts only authenticated Caregiver contexts and the existing CSRF shape. Version 1 JSON contains actor UUID or CSRF token; unknown/extra/duplicate fields, trailing JSON, unsupported versions and invalid/oversized payloads are rejected. There is no polymorphic/JDK decoder. Errors omit source values/causes so credential-bearing `toString()` output cannot leak through diagnostics.

Runtime restoration queries only account ID/email/display name through the restricted application connection, builds the existing Caregiver type with an empty hash, derives its generic authority and indexes by UUID. Invalid results/lookups are rejected; child roles are never cached. Avery's controller principal contract is preserved. Code is packaged but disabled by default; hosted error handling, telemetry, codec rollout and security review remain gates.

Preserve the existing 30-minute idle policy initially. Explicitly retain `JSESSIONID`, its path, HttpOnly, Secure and reviewed SameSite behavior: Spring Session's default cookie name can differ while existing logout deletes JSESSIONID. Test actual cookie/filter integration, login/logout CSRF rotation, browser origin/site topology and trusted forwarded HTTPS. Do not weaken CSRF/CORS or store credentials in AsyncStorage.

Before enabling runtime sessions, test two complete app instances with restricted credentials: login A/read B, replacement/restart, session fixation, unauthenticated/missing-CSRF requests, logout/revocation, live member removal, outages/recovery, and physical iPhone retention/cold starts. Recheck child membership on every protected operation. The feeding validation endpoint remains disconnected from Save Feeding.

## Rotation and recovery preparation

Plan separate LOGIN slots (for example application `_a`/`_b`) bound to the same group. Generate/fetch secrets only in a controlled task over verified TLS, without passwords in source, arguments, SQL logs, outputs or Expo variables. Verify replacement connection/ACLs, update secret/task references, drain old pools/tasks, then revoke old LOGIN/terminate remaining connections in an approved window. ECS startup injection does not hot-reload credentials; secret changes do not rotate a database password. Rotation/cancellation/rollback and session/migration secret separation are not implemented yet.

Sessions contain authentication/CSRF secrets even with a minimal principal. Restrict access and bound expiry/cleanup; monitor errors, lag, connections and storage without logging identifiers/bytes. RDS snapshots can restore valid sessions: the approved recovery procedure must invalidate restored sessions before ingress reopens. Logical care backups should exclude session contents; role/grant/credential recovery also needs explicit bootstrap. No restoration or credential revocation occurs here.

Hosted startup/readiness/CA/proxy configuration, approved costs/network/IAM/KMS, actual RDS recovery/monitoring, device distribution and privacy/security review remain gates. Both template gates and the readiness report remain blocked. See `OPERATIONAL-READINESS.md`.

## Validation commands

From `server/`, Java 21 and Docker:

```powershell
.\mvnw.cmd -B -ntp verify
.\mvnw.cmd -B -ntp -Psession-preparation test
```

Linux/macOS: use `bash ./mvnw` with the same arguments. Normal tests include role preparation and runtime-policy units. The Maven profile runs repository/codec/runtime HTTP/TLS proofs and writes `target/session-preparation-reports`; it is distinct from the runtime Spring profile. Testcontainers accepts no developer/hosted URL. See `RUNTIME-SESSIONS-HTTPS.md` before local activation.

Without Docker, `-Psession-preparation -Dtest=SessionAttributeCodecPreparationTest test` runs the codec unit tests and compiles the whole profile; `-Psession-preparation -DskipTests test-compile` only compiles. The existing `-Dtest=PhotoAndThrottleTest test` runs two other non-database unit tests. None verifies PostgreSQL/HTTP session behavior. CI runs normal and preparation suites separately with separate count summaries/seven-day synthetic reports.

Sources checked 2026-12-14: [Spring Session 3.5 JDBC and serialization](https://docs.spring.io/spring-session/reference/3.5/configuration/jdbc.html), [PostgreSQL 17 role membership](https://www.postgresql.org/docs/17/role-membership.html), [GRANT](https://www.postgresql.org/docs/17/sql-grant.html), [default privileges](https://www.postgresql.org/docs/17/sql-alterdefaultprivileges.html), [build-helper test sources](https://www.mojohaus.org/build-helper-maven-plugin/add-test-source-mojo.html). Existing Boot-managed versions are used, with no framework upgrades.
