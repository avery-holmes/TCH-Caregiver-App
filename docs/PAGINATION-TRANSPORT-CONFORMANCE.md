# Bounded pagination and local transport conformance

Follow-up: [read-only SDK translation/recovery contracts](READ-ONLY-PROVIDER-RECOVERY-CONTRACTS.md) now tests real SDK models/serialization entirely in-process and a pure receipt/fresh-proof contract. The no-SDK statement below describes this earlier increment; the follow-up adds a pinned test-only dependency, with no live client or runtime SDK.

Checkpoint 2026-12-29, stacked on draft #37. This extends the test-only metadata rehearsal. No AWS SDK/account request, credential value read, remote endpoint, application route, deployment or paid resource is introduced. Avery's feeding worktree/classes/tests/V3 remain untouched.

## Implemented pagination

`CredentialMetadataAdapter.version` now follows opaque NextToken values while retaining the same per-call context, full approved ARN, IncludeDeprecated=true and MaxResults=100. The existing aggregate collection budget is not reset by another page. Each page must match the ARN, have fresh measurement time, and fit the response contract.

The rehearsal accepts at most **three pages and 200 unique versions total**, with at most 100 versions per page. Tokens must be nonempty, at most 4,096 characters and contain no control characters; they are passed unchanged, never decoded, normalized, logged or moved into a URL. Repeated/cyclic tokens, duplicate version IDs across pages, ARN drift, resource limits and exhausted deadlines reject the entire result. Empty intermediate pages are permitted when they advance to a new token. Success requires a terminal page and the exact pinned version; finding the pin early does not allow ignoring later pages or limits.

The result retains the oldest provider/page measurement, including collection start. This is a conservative completeness check, not an atomic cloud snapshot. Changes during pagination can cause rejection; bracketed label checks still detect only observed drift, not change-and-return. The page/count/token caps are project rehearsal constraints, not claims that all valid AWS responses fit them. No automatic retry or fallback to current/latest is added.

## Local transport harness

`LoopbackMetadataTransport` implements the read-only metadata port using Java 21 HttpClient against an ephemeral **literal 127.0.0.1 HTTP** server. The constructor rejects DNS names, remote hosts, credentials, query strings, fragments and paths other than `/metadata`, before constructing a client. It disables redirects and proxies, accepts one in-flight exchange per fixture transport and sends no authentication or cookie material.

This is an **unsigned local projection protocol**, not an AWS wire client or an approved hosted adapter. POST requests carry X-TCH-Metadata-Operation (`DescribeSecret` or `ListSecretVersionIds`) and a small JSON request projection. Responses project ARN, VersionIdsToStages/Versions and optional deletion/cursor fields. Unknown fields are rejected, including SecretString. A real SDK response requires its own reviewed translation; this harness intentionally does not accept every AWS field or implement signing, TLS, service retries, IAM or KMS.

Transport constraints:

- Outgoing JSON is capped at 8 KiB; response accumulation is capped at 64 KiB, including chunked/no-length bodies. Fixed-length oversize responses are refused before body consumption. These byte caps can reject otherwise valid large metadata and heavily escaped tokens.
- Only HTTP 200 with one application/json content type and no nonidentity/ambiguous content encoding is accepted. Redirects, error statuses, compression, malformed/duplicate/trailing JSON and unsupported projection fields fail with generic diagnostics. There is no application retry loop.
- The JSON parser has bounded depth, string and number lengths; responses are read as data trees with no polymorphic object decoding. Metadata array/map/stage limits remain in force.
- Native request timeout and asynchronous **complete-body** waiting use the remaining context duration. Waiting is sliced into at most 50 ms intervals to observe explicit cancellation without relying on an outer worker interruption. Each slice continues the same HTTP exchange; it is not a request retry.
- Timeout, interruption, close or cancellation requests cancellation of the HTTP future and body subscription. Closing uses HttpClient shutdown without an unbounded wait; tests separately confirm termination after controlled server handlers are released. Cancellation remains a request to the JDK/OS, not a guarantee of immediate socket closure or an undo operation.

The custom bounded body subscriber completes only when the full body arrives. This matters because receipt of headers or an InputStream alone would not bound a stalled response body. Measurements use local request-start time, with no cache or server-provided freshness override. Native timeout/cancellation limits remain subject to scheduling and are not an absolute end-to-end coordinator SLA or fencing for an external mutation.

## Evidence executed by tests

Eight pagination cases cover an empty advancing page/opaque-token roundtrip, oldest time, token cycles, page/record limits after early pin discovery, duplicate IDs, ARN drift, token size and a shared monotonic deadline across pages. Sixteen local HTTP cases cover the full two-page collection, blocked headers, stalled body, explicit cancellation without an outer Future timeout, redirect refusal, invalid responses, bounds and endpoint rejection. Servers bind loopback only and use generated synthetic metadata, latches and bounded cleanup; no fixed sleep is used to claim overlap.

The additional `ProviderBoundaryPreparationTest` composition case uses two real loopback pages plus a fresh generated PostgreSQL credential and ownership-aware journal update. It records VERIFIED only after the pinned proof succeeds. Docker/CI is required for that case; successful local HTTP tests alone do not establish PostgreSQL execution, AWS behavior, hosted TLS or device readiness.

Local command without Docker: `./mvnw -B -ntp -Dtest=CredentialPaginationTest,LoopbackMetadataTransportTest,CredentialMetadataAdapterTest,BoundedCredentialProvidersTest test` runs 40 cases and compiles all normal test sources. CI also runs full PostgreSQL/API tests, extended session/TLS tests, frontend, archive/image and infrastructure checks. Helpers and operation fixtures remain excluded from the runtime archive. Report the actual commit/run and distinguish native loopback results from cloud claims.

## Remaining integration work

Next independent preparation is the read-only live-adapter design/conformance boundary and action-dispatch/reconciliation contracts. Signing/authentication, trusted remote endpoint inventory, native SDK timeout/retry policy, real response translation/opaque intent IDs and authorized synthetic account checks remain unimplemented. Secret values, operational journal/identity deployment, initial bootstrap, retirement, hosted ingress/throttle/TLS, paid costs and physical-device/security approval remain separate gates. Do not point this HTTP harness at AWS or repurpose it into a live credential command.

The Java refresher stays at **TCH-005 SELECT/FROM/WHERE** until Avery reports progress. The bounded loop and helper-method composition are optional connections to earlier Java work; HTTP subscribers, cloud pagination and frontend work are not new assigned lessons. See [Java handoff](JAVA-REFRESHER-HANDOFF.md), [provider boundaries](PROVIDER-DEADLINES-METADATA.md) and [ownership/evidence](COORDINATOR-OWNERSHIP-EVIDENCE.md).

Sources checked 2026-12-29: [ListSecretVersionIds pagination](https://docs.aws.amazon.com/secretsmanager/latest/apireference/API_ListSecretVersionIds.html), [Java HttpClient lifecycle/async requests](https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/java/net/http/HttpClient.html), [body subscriber lifecycle](https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/java/net/http/HttpResponse.BodySubscriber.html), [request timeout configuration](https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/java/net/http/HttpRequest.Builder.html). No cloud account call is made.
