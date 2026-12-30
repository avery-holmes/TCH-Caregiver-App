# Minimum hosting checklist for Milestone B

Updated 2026-12-30. Milestone A runs offline and needs none of this infrastructure. This is actionable preparation, not permission to deploy or create resources. The app currently rejects hosted profiles; existing templates must not be deployed unchanged simply because schema checks pass.

## Constrained design

One API service/task initially → private PostgreSQL → existing JDBC shared sessions. Public traffic enters through reviewed HTTPS ingress; task ingress is limited to the load balancer, and database ingress to app/migration identities. Keep application and session database logins separate and schema changes outside runtime. TestFlight uses the approved API origin. API reads/manual refresh provide initial device synchronization; no push/offline write queue is needed.

Reuse the tested JDBC session work to survive restarts/rolling replacement rather than introducing a new authentication system or relying on single-task memory sessions during overlapping deployment. Keep the task count bounded; no distributed credential coordinator, custom rotation engine or metadata-reader role is necessary to serve this beta.

## Ordered deployment preparation and review

| Step | Concrete deliverable / acceptance | Current state |
| --- | --- | --- |
| 1. Inventory and budget | Actual AWS account, region, owner, service/domain, network IDs, database/version, image digest, secrets and billing/cleanup owner; current cost estimate including ALB/Fargate/RDS/logs/secrets/backups and limits | Account inventory/current quote pending; no spend approved |
| 2. Hosted runtime contract | Explicit synthetic-only hosted profile; secure cookies, reviewed HTTPS origin, bounded pools/timeouts, controlled startup and status-only readiness. Reject unknown/unreviewed configuration | `RuntimeSessionPolicy` still permits local/test only; must implement/test before deployment approval |
| 3. Ingress and proxy trust | Exact trusted proxy/network contract; ALB-only task ingress; HTTPS validation and redirects/HSTS as reviewed; reject forged forwarded headers from untrusted callers | Current forward-header strategy is none; do not enable broad forwarding or relax TLS to make it work |
| 4. Database/bootstrap | Private encrypted PostgreSQL; least-privilege app/session logins and separate migration identity. Review initial role/password binding and session DDL; verify grants with actual synthetic environment | Disposable scripts are rehearsal-only and refuse hosted targets; a controlled hosted bootstrap procedure remains required |
| 5. Migration ownership | Approved V1/V2 plus Avery's reviewed V3; separately coordinated session schema. Backup before changes; Flyway clean/baseline disabled; runtime cannot migrate | V3 is Avery's; do not create or renumber it. No migration run authorized |
| 6. Standard secrets | Inject reviewed secrets at task startup; no secrets/public variables in the app bundle or logs; restricted execution/task roles; safe initial activation and manual rotate/redeploy/rollback instructions | Existing gated templates are preparation, not live credentials; advanced automatic recovery is deferred |
| 7. Controlled access and abuse | Closed synthetic tester/account policy, existing CSRF/password hashing/roles, exact CORS if web used, registration/login throttling, revocable invitations. No public open-enrollment beta without review | Local controls tested; hosted client-IP/proxy behavior and account policy need validation |
| 8. Operations | Bounded logs without notes/photos/passwords/tokens, basic error/health alerts and budget alerts; encrypted backups, named retention/reset policy and a tested synthetic restore/rollback procedure | Local restore/security tests exist; hosted evidence pending |
| 9. Approve a concrete change | Review rendered/gated templates, image digest, startup variables, identities, migration plan, cost, cleanup and rollback. All CI green; explicit deployment/resource authorization | Not authorized by this checklist |
| 10. Approved synthetic smoke | Actual HTTPS/CA validation, restricted SQL grants, readiness, sign-in/logout/expiry, restart/rolling sessions, two-account invitation/permissions, photo handling and negative requests | Requires an approved environment; never substitute loopback evidence |
| 11. Feeding integration/device gate | Reviewed API, server-confirmed writes, author/child isolation, idempotent retry handling, cross-device read/refresh, network failures and real iPhone cookies | Waits for Avery's feature and physical devices |

The existing `infra/aws/data-image.proposal.json` and `express-service.proposal.json` provide the gated starting point. Their `RuntimeReadiness=BLOCKED` and deployment defaults stay off. The metadata-reader proposal and credential/coordinator rehearsal SQL are not additional prerequisites for A/B. No cloud command is executed by the preparation checks.

## Release request packet

Before asking Avery to approve deployment, attach: PR/commit and passing CI; exact account/region/resources and current quote; image digest/configuration; runtime/DB role grants; secrets source without values; session/bootstrap/migration plan; network/proxy/TLS evidence; monitoring/backup/restore checklist; rollback/cleanup commands scoped to the approved environment; named operator. Do all source/config/test work first so approval is for a concrete packet.

Initial credentials/bootstrap and a manual recovery procedure remain necessary security work. Automated A/B activation, fresh cloud metadata collection, lease generations, multi-coordinator fencing and uncertain-action settlement are deferred research unless a selected architecture genuinely needs them. Do not repurpose disposable helpers as a production command.

## Web and native boundary

Native cookie/CSRF behavior must be tested on physical iPhones. Browser CORS tests and Java cookie jars are not proof. If connected web delivery is added, prefer a reviewed same-origin web/API arrangement or demonstrate the actual Strict SameSite cookie behavior; do not widen CORS or disable Secure/CSRF. Web remains a demo/development target until that hosted path is reviewed.

Sources: [existing AWS plan](AWS-SHARED-BETA.md), [runtime session preparation](RUNTIME-SESSIONS-HTTPS.md), [security boundary](SECURITY-PRIVACY.md). Refresh AWS prices/service constraints for the actual account at the deployment-review step; old estimates are not approval or a current quote.
