# Security self-review

Performed after the feature set was complete, before calling the project
done. Checks and results below; no code changes were required as a result
of this pass (all checks passed clean), so this file stands as the
evidence rather than a diff.

## Secrets

- `git grep -niE 'sk-[a-zA-Z0-9]|api[_-]?key\s*=|password\s*=|secret\s*='`
  across the repo (excluding this file/README) found exactly one hit: a
  literal `"sk-test"` placeholder in `OkHttpLlmClientTest.java`, used only
  as an inert constructor argument to exercise request-building logic --
  not a real credential.
- `Kolya.main` resolves the LLM API key exclusively via
  `SecretResolver.requireEnv(config.getLlm().getApiKeyEnv())`, which fails
  hard (naming the missing environment variable, never able to leak a
  value) if unset. There is no hardcoded fallback for this key anywhere in
  the codebase -- confirmed by grepping every `apiKey` reference.
- The audit HMAC key intentionally *does* have a fallback
  (`SecretResolver.resolveWithInsecureFallback`, logging
  `event=secret_fallback_used` and continuing with a fixed default). This
  is a deliberate, documented exception: the audit chain is a hardening
  feature, not an external credential, so a missing key degrades signing
  strength rather than blocking Kolya from starting.
- `apiKey` is used exactly once, to build the `Authorization: Bearer ...`
  header in `OkHttpLlmClient` -- grepped every `log.*` call site in the
  codebase and confirmed none references `apiKey`.
- `.gitignore` excludes `data/` (reminders/seen-store/audit log),
  `target/`, and `dependency-reduced-pom.xml`; `git ls-files` confirms
  nothing matching `data/`, `*.log`, `seen.txt`, or `audit.jsonl` is
  tracked.

## PII in logs

Every `log.*` call site in `src/main/java` (23 call sites across
`AgentLoop`, `EmailProcessor`, `Kolya`, `AuditLogger`, `SecretResolver`,
`OutlookMailChannel`, `DashboardServer`) was read individually. All of them
log structured `event=key value=...` pairs built from: event names, tool
names, entry IDs (opaque mailbox identifiers, not PII), HTTP status/port
numbers, and `Throwable.getMessage()` -- never a raw exception object
(which would attach a full stack trace via logback's default exception
formatting), never `Msg.getBody()`/`getSubject()`/`getFrom()`, and never a
raw tool-call-arguments string. `Msg`'s body/subject/from fields are used
in exactly one place outside `Msg.java` itself --
`EmailProcessor.buildInitialMessages`, where they're sent to the LLM as the
user message, which is the necessary and intended data flow, not a log
line.

## Audit log

`AuditLogger.log(event, entryId, tool, detailsForHashing)` only ever
persists `sha256:<hex>` of `detailsForHashing`, never the plaintext --
covered by `AuditLoggerTest.neverStoresRawPiiOnlyHashes()` and
`AuditWiringTest.agentLoopAuditsToolCallsAndNeverStoresRawArguments()`,
both of which assert the raw string passed in does not appear anywhere in
the on-disk file.

## Dashboard

`DashboardServer` binds `HttpServer` to `InetSocketAddress("127.0.0.1",
port)` explicitly (never `0.0.0.0` or the no-arg/wildcard constructor), is
off by default (`web.enabled: false`), and its one endpoint that reads the
audit log (`/api/audit`) projects only `ts`/`event`/`tool`/`detailsHash` out
of each `AuditRecord` -- the same hash-only fields already verified above,
never raw tool arguments or email content. Covered by
`DashboardServerTest.auditEndpointNeverExposesRawEmailContent()`.

## Prompt-injection / tool-execution surface

An email body is untrusted input passed to the LLM as a user message. The
LLM's only means of taking action is the three registered tools
(`current_datetime`, `add_reminder`, `find_items`), each confined to local
JSON file reads/writes -- no shell execution, no arbitrary file path
accepted from tool arguments, no SQL, no network call driven by tool
arguments. `AgentLoop` also refuses to let a malformed or unknown tool call
propagate (see `AgentLoopTest.malformedToolCallsProduceErrorMessagesAndLoopContinues`),
so even an adversarial email body crafted to induce the LLM into emitting
unexpected `tool_calls` can only ever result in a benign
`{"error": "unknown_tool"}`-style response fed back to the LLM, not an
actual out-of-bounds action.

## Dependency note (accepted tradeoff, not a finding to fix)

`logback-classic` is pinned to the `1.3.x` branch, the last one compatible
with a pure Java 8 baseline (`1.4.x`+ requires JDK 11 and `jakarta.*`).
`1.3.x` no longer receives new upstream CVE patches. This is a direct,
unavoidable consequence of the assignment's Java 8 requirement rather than
something fixable within this project's scope -- documented here and in
the README rather than left implicit.
