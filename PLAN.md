# Kolya — AI Email Assistant (Outlook/Gmail, Java 8)

## Goal

Kolya polls an Outlook mailbox (Outlook client configured against a Gmail account) for
unread mail, runs an LLM tool-calling loop per email, and replies to the sender. This
document is written and committed **before any production code**, per the assignment's
TDD process requirement.

## Environment facts established before coding

- Java and Maven were not installed on the build machine; both were installed via
  Homebrew (`openjdk@8`, `maven`) before writing any code. `JAVA_HOME` must be pinned to
  the `openjdk@8` keg for every build/test/run, because Maven itself pulls in a newer
  OpenJDK as a transitive Homebrew dependency. See README for the exact commands.
- JACOB 1.20 is **not** published under the official `net.sf.jacob-project` Maven group
  (that group tops out at `1.14.3` on Maven Central). Version `1.20` is only available via
  a third-party republish, `io.github.osobolev:jacob:1.20`, which mirrors the upstream
  `freemansoft/jacob-project` release — confirmed to be the last JACOB release built
  against Java 8 before `1.21` moved the project's baseline to Java 17. This is why the
  assignment pins Java 8 together with JACOB 1.20: they are the same generation.
- All other dependency coordinates (see below) were checked against the Maven Central
  search API (`search.maven.org/solrsearch/select`) before being added to `pom.xml`.

## Stack

Java 8, Maven, `maven-shade-plugin` (fat jar), OkHttp (LLM HTTP calls), Jackson
(`jackson-databind` + `jackson-dataformat-yaml`, one mapper family for YAML config and
every JSON store), JACOB 1.20 (Outlook/COM automation), JUnit 4, slf4j-api + logback
(logging).

## Architecture

```
Kolya.main -> EmailProcessor.pollOnce()
                -> MailChannel.fetchUnread()          (OutlookMailChannel | MockMailChannel)
                -> per email: SeenStore.contains(id)?  -- skip if already processed
                -> AgentLoop.run(messages)             -- tool-calling loop against LlmClient
                -> MailChannel.reply(msg, text)
                -> SeenStore.markSeen(id) + AuditLogger.log(...)
```

Five seams, one production implementation and one test double each:
`MailChannel`, `LlmClient`, `Tool` (registry of several), `SeenStore`, `AuditLogger`.

### Package layout

```
com.kolya.config   AppConfig, ConfigLoader (YAML), SecretResolver (env-var name -> value)
com.kolya.mail     Msg, MailChannel, MockMailChannel, OutlookMailChannel (JACOB)
com.kolya.llm      ChatMessage, ToolSpec, ChatResult, LlmClient, LlmException,
                   OkHttpLlmClient (OpenAI-compatible chat/completions), MockLlmClient (test)
com.kolya.tools    Tool, ToolResult, ToolExecutionException, ToolRegistry,
                   CurrentDateTimeTool, AddReminderTool, FindItemsTool
com.kolya.agent    AgentLoop, AgentResult (REPLY|SKIP), EmailProcessor, Kolya (main)
com.kolya.store    SeenStore (idempotency), ReminderStore (JSON, atomic write)
com.kolya.audit    AuditLogger (append-only JSONL), HashChainSigner (HMAC-SHA256 chain)
com.kolya.logging  LogSanitizer (mask/hash helpers — never log raw PII)
com.kolya.web      DashboardServer — small local HTML+CSS status page (see below)
```

### The `Tool` interface — designed to be extended live in minutes

```java
public interface Tool {
    String name();
    String description();
    JsonNode parametersSchema();
    ToolResult execute(JsonNode arguments) throws ToolExecutionException;
}
```

Adding a new tool is exactly two steps: implement `Tool`, then register one instance
with `ToolRegistry`. Nothing else in the codebase changes — `AgentLoop` only ever calls
`ToolRegistry.toToolSpecs()` and `ToolRegistry.find(name)`.

## Mandatory requirements and how they're met

- **Idempotency.** `SeenStore` is a flat append-only file (`seen.txt`) keyed by
  `EntryID`/`Message-ID`, loaded into memory on construction so it survives process
  restarts. Content (subject/body) is never part of the key.
- **Graceful failure.** `AgentLoop` never lets an exception escape: LLM timeouts/errors,
  unparseable `tool_calls`, unknown tool names, and tool exceptions are all converted
  into either a continued loop step or a well-typed `SKIP` result, always with a
  structured WARN log and never a raw stack trace at WARN/INFO level.
- **Secrets.** Config only ever stores the *name* of an environment variable
  (`llm.apiKeyEnv`, `audit.hmacKeyEnv`); `SecretResolver` resolves the value at the point
  of use. No secret is ever written to a file this project commits.
- **PII-safe logs.** Structured `event=key value=...` log lines only; no raw email body,
  subject, or address is ever logged.
- **Audit.** Append-only JSONL (`audit.jsonl`), each record HMAC-chained to the previous
  one (`HashChainSigner`), so any tampering or reordering is detectable via
  `verifyChain()`. Records store a hash of tool arguments/results, never the plaintext.

## TDD process

Every behavior above is built test-first: a failing test is committed, then the minimal
production code to pass it, in that order, as separate commits. `OutlookMailChannel` is
the one exception — it depends on live Outlook/COM and cannot run in `mvn test` on this
machine, so it is compiled (and deliberately excluded from the *test* classpath via
Surefire's `classpathDependencyExcludes`, since JACOB's static initializer calls
`System.exit()` on non-Windows JVMs) but not covered by an automated test.

## Explicit scope decisions

- **In scope, beyond the original spec:** a minimal local HTML+CSS dashboard
  (`com.kolya.web.DashboardServer`), added at the user's request. Built on the JDK's own
  `com.sun.net.httpserver.HttpServer` — no new Maven dependency — binds to `127.0.0.1`
  only, is off by default (`web.enabled: false`), and only ever serves already
  PII-scrubbed data (reminders, audit event names/hashes, poll status).
- **Out of scope:** Telegram, Confluence, calendar integration, DPAPI/cookies, RAG, any
  datastore beyond flat JSON/JSONL files, multi-user support, OAuth/SSO. Single instance,
  single mailbox.

## Verification plan

- `mvn test` green on this machine (no Outlook, no Windows) after every TDD step.
- `mvn package` produces a runnable fat jar; `java -jar target/kolya-*.jar` with
  `mail.channel: mock` runs a full poll/reply/idempotency cycle end to end.
- Manual: tamper one line of `audit.jsonl` and confirm `verifyChain()` flips to false.
- Manual: run the jar twice against the same `store.path` with the same seeded "unread"
  email and confirm zero duplicate replies/tool calls/audit entries on the second run.
