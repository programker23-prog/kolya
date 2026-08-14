# Kolya

Kolya is an AI email assistant: it polls an Outlook mailbox (Outlook client
configured against a Gmail account) for unread mail, runs an LLM tool-calling
loop per email, and replies to the sender. See [PLAN.md](PLAN.md) for the
architecture and process this was built with (written before any code).

## Prerequisites

Java 8 and Maven are **not assumed to be pre-installed**. On this machine
neither was present, and the path that actually worked was:

```bash
# Homebrew wasn't installed either -- install it first if you don't have it:
/bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"

brew install openjdk@8 maven
```

`maven` pulls in a *plain* `openjdk` (latest) as its own dependency, and
`openjdk@8` is keg-only, so **`JAVA_HOME` must be pinned explicitly** for
every Maven/`java` invocation below, or Maven will silently run on the wrong
JDK:

```bash
export JAVA_HOME="/usr/local/opt/openjdk@8/libexec/openjdk.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
java -version   # expect 1.8.0_...
mvn -version    # expect "Java version: 1.8..."
```

(If `brew install openjdk@8` prints a `sudo ln -sfn ...` suggestion to
symlink it system-wide, you can ignore it -- the `JAVA_HOME` export above is
enough and avoids touching system Java.)

## Build / run / test

```bash
mvn test       # unit tests only, no Outlook/Windows required
mvn package    # produces target/kolya-<version>.jar (fat jar) and unpacks
               # the JACOB native DLLs into target/natives (Windows-only,
               # used only when mail.channel: outlook)
```

Run it (mock mail channel -- no Outlook needed). `config.yaml` isn't
committed (it's gitignored so nothing environment-specific ends up tracked);
copy the provided example first:

```bash
cp config.example.yaml config.yaml     # only needed once
export OPENAI_API_KEY="sk-..."         # required even with mail.channel: mock,
                                        # since the LLM client is constructed eagerly
java -jar target/kolya-<version>.jar config.yaml
```

`MockMailChannel` starts empty, so with no unread mail seeded it will simply
poll and find nothing every `pollSeconds` -- useful for confirming the
process starts, wires up, and shuts down cleanly. To actually see it
process an email, use the dashboard's "Send test email" panel (`config.yaml`
has `web.enabled: true` by default) -- see "Testing on macOS" below.

## Config

```yaml
llm:
  endpoint: "https://api.openai.com/v1/chat/completions"  # OpenAI-compatible
  model: "gpt-4o-mini"
  apiKeyEnv: "OPENAI_API_KEY"      # name of the env var holding the key -- never the key itself
  timeoutMs: 15000
agent:
  maxSteps: 6                      # tool-loop step budget before giving up gracefully
store:
  path: "./data"                   # holds reminders.json, seen.txt, audit.jsonl
mail:
  channel: "mock"                  # "mock" | "outlook"
  pollSeconds: 30
  profile: "Outlook"
  folder: "Inbox"
audit:
  hmacKeyEnv: "KOLYA_AUDIT_HMAC_KEY"   # optional; falls back to an insecure
                                       # default with a WARN if unset (see
                                       # Security below)
web:
  enabled: false                   # opt-in local status dashboard, see below
  port: 8765
```

No secret ever lives in this file or in code -- only environment variable
*names*. `SecretResolver.requireEnv` fails hard (naming the missing
variable) if `llm.apiKeyEnv` isn't set; `SecretResolver.resolveWithInsecureFallback`
is deliberately more forgiving for `audit.hmacKeyEnv` (a hardening feature,
not an external credential), logging a WARN and continuing with a fixed
fallback key rather than refusing to start.

## Testing on macOS (no Windows, no real Outlook)

JACOB is a Java-COM bridge, and COM automation only exists on Windows --
Outlook for Mac has no COM object model at all, so `OutlookMailChannel`
cannot run on a MacBook regardless of any code change here (this is a
platform limitation, not a bug). Two ways to actually exercise the agent on
a Mac, from least to most interactive:

1. **`mvn test`** -- the full suite (53 tests) already drives the tool-loop,
   idempotency, golden examples, and audit log end to end through
   `MockLlmClient`/`MockMailChannel`. This is the fastest way to confirm
   the agent logic itself works.
2. **The dashboard's "Send test email" panel** -- run the jar with
   `mail.channel: mock` and `web.enabled: true`, open
   `http://127.0.0.1:<web.port>/`, type a subject/body in the "Send test
   email" panel, and hit **Send & poll**. That calls `POST
   /api/seed-email` (adds an unread `Msg` to the running `MockMailChannel`),
   then `POST /api/poll` (drives one real `EmailProcessor.pollOnce()` --
   including a real call to whatever `llm.endpoint`/`OPENAI_API_KEY` is
   configured, not a mock), then refreshes. The agent's actual reply shows
   up in the "Agent replies" panel; recent audit events and any reminders
   it created show up in their own panels too. With a real `OPENAI_API_KEY`
   this is a genuine, interactive, end-to-end test of the exact same
   `AgentLoop`/`EmailProcessor` code that would run against real Outlook --
   the only difference is where the email comes from.

`/api/seed-email` and `/api/replies` both return `400`/empty when no
`MockMailChannel` is wired (i.e. when running with `mail.channel: outlook`),
so this stays a testing-only affordance and never masquerades as talking to
a real mailbox.

## Running against real Outlook (`mail.channel: outlook`)

This path is **not exercised by `mvn test`** -- JACOB's static initializer
calls `System.exit()` on non-Windows JVMs, so it's excluded from the test
classpath entirely (see `maven-surefire-plugin`'s `classpathDependencyExcludes`
in `pom.xml`) and can only be verified by hand, on Windows, with Outlook
running and configured against the target mailbox:

1. `mvn package` on the Windows machine (or copy the jar + `target/natives/`
   from wherever it was built -- the DLLs are platform-specific, not
   architecture-portable, so build/unpack on the same OS you'll run on).
2. Set `mail.channel: outlook` and `mail.folder` in `config.yaml`.
3. Make sure `natives/` (containing `jacob-1.20-x64.dll` or `-x86.dll`) sits
   next to the jar, or pass its path if you've changed the default in
   `Kolya.buildMailChannel`.
4. `java -jar kolya-<version>.jar config.yaml` with Outlook already running
   and signed in.
5. Send yourself a test email and watch it get marked seen, replied to, and
   logged -- `SeenStoreTest.survivesRestart_loadsFromDisk()` in the test
   suite is the direct proof that restarting the process won't cause a
   second reply to the same email.

## Local status dashboard (optional, beyond the original assignment scope)

Set `web.enabled: true` to start a small dashboard at
`http://127.0.0.1:<web.port>/` -- reminders, recent audit events (event
names and hashes only, never raw email content), a "Poll now" button, and
(when running with `mail.channel: mock`) a "Send test email" panel plus an
"Agent replies" panel -- see "Testing on macOS" above for the interactive
workflow this enables. Built on the JDK's own `com.sun.net.httpserver.HttpServer` (no new
dependency), binds to loopback only, and is off by default so it never
affects the graded core path. See `com.kolya.web.DashboardServer` and
`PLAN.md` section 8 for the design rationale.

## Extending: adding a tool live (e.g. `delete_reminder`)

The `Tool` interface is deliberately small:

```java
public interface Tool {
    String name();
    String description();
    JsonNode parametersSchema();
    ToolResult execute(JsonNode arguments) throws ToolExecutionException;
}
```

Adding one is two steps: write a class implementing it (see
`AddReminderTool`/`FindItemsTool` for the pattern -- take the store you need
in the constructor, validate arguments, return `ToolResult.success(json)` or
throw `ToolExecutionException`), then register one instance in
`Kolya.buildWiring`:

```java
registry.register(new DeleteReminderTool(reminderStore));
```

Nothing else changes -- `AgentLoop` only ever calls
`ToolRegistry.toToolSpecs()` and `ToolRegistry.find(name)`, so the new tool
is immediately available to the LLM. `ReminderStore` doesn't have a
`remove(id)` method yet on purpose, since this exercise is meant to be done
live.

## Security

- **Secrets**: only ever read from `System.getenv(nameFromConfig)`; nothing
  secret is committed (`.gitignore` excludes `data/`, `target/`).
- **PII in logs**: every log line is a structured `event=key value=...` line
  (see `AgentLoop`, `EmailProcessor`, `OutlookMailChannel`); raw email
  body/subject/address is never passed to a logger, and exceptions are
  logged via `.getMessage()` only, never the exception object (which would
  attach a full stack trace) -- full traces would only ever appear at DEBUG,
  which `logback.xml` doesn't enable.
- **Audit log**: `data/audit.jsonl` is append-only and HMAC hash-chained
  (`AuditLogger`/`HashChainSigner`) -- each record's HMAC covers the previous
  record's HMAC plus its own fields, so `verifyChain()` detects any tampered
  or reordered line. Tool arguments/results are hashed (`sha256:...`) before
  storage, never stored as plaintext.
- **Prompt-injection surface**: an email body is untrusted input handed to
  the LLM as a user message. The only actions the LLM can take are the
  three registered tools, all confined to local JSON file operations --
  there's no shell execution, no arbitrary file path, no SQL, so even a
  maximally adversarial email body cannot do more than call
  `add_reminder`/`find_items`/`current_datetime` with attacker-chosen but
  inert string arguments.
- **Dependency note**: `logback-classic` is pinned to the `1.3.x` branch
  (the last one requiring only JDK 8; `1.4.x`+ needs JDK 11 and switched to
  `jakarta.*`) and `1.3.x` no longer receives new CVE patches upstream --
  an accepted tradeoff of the assignment's Java-8 constraint, not something
  a JDK-8-target project can currently avoid.

## Tests

`mvn test` is green with no Outlook/Windows present (53 tests as of this
writing). Coverage includes: every tool, the tool-loop against a scripted
mock LLM client (happy path, malformed `tool_calls`, the `maxSteps` guard,
and LLM failure -- all without a crash), `MailChannel` against a mock,
config loading, idempotent seen-store survival across a simulated process
restart, the hash-chained audit log (including a hand-tampered-line
detection test), the four golden-example scenarios from the assignment, and
the dashboard's HTTP endpoints. `OutlookMailChannel` is compiled but
intentionally excluded from the test classpath (see above) and verified
manually instead.

One test worth reading closely if you only read one:
`SeenStoreTest.survivesRestart_loadsFromDisk()` -- it's the most direct proof
of the assignment's mandatory idempotency requirement.

## How I worked with AI

This project was built with Claude Code, driven from a single detailed
upfront specification (the assignment prompt) rather than many small ad hoc
asks. The full session transcript is at
`~/.claude/projects/-Users-proussevgeniy-Documents-GitHub/c1fb447a-a7cc-45c3-96b1-fbf2666bdd98.jsonl`
on the machine this was built on (Claude Code stores one such file per
session under `~/.claude/projects/<encoded-cwd>/`; if you want it inside
this repo, copy it into e.g. `docs/claude-sessions/` -- **read it first and
scrub anything sensitive**, since raw transcripts can contain whatever was
typed or pasted during the session, and this one includes a locally-scoped
`OPENAI_API_KEY` placeholder value used only for a smoke test, never a real
key).

**Process actually followed:**

1. **Plan before code.** Before writing anything, I had Claude research the
   real Maven coordinates for every dependency (see "What was verified"
   below) and produce a full implementation plan -- package layout, the
   exact TDD commit sequence, data shapes for the seen-store/audit
   log/config -- which became the basis for `PLAN.md`, committed first.
2. **Strict TDD, one behavior at a time.** For nearly every unit of
   behavior, a failing test was written and run first (confirmed to fail to
   *compile*, in most cases, since the production classes didn't exist yet),
   committed as its own `test: RED - ...` commit, then the minimal
   production code was added and committed separately as `feat: GREEN -
   ...`, with `mvn test` output pasted into the commit message as evidence.
3. **One deliberate deviation, disclosed rather than hidden**: `AgentLoop`'s
   first implementation (commit `1576331`) covered the happy path *and*
   already handled malformed `tool_calls`, the `maxSteps` guard, and LLM
   failures in the same pass, instead of test-by-test. The next commit
   (`f5227fe`) adds tests for those paths and says explicitly in its message
   that it's locking in already-written behavior rather than driving new
   code -- the honest thing to do once the deviation had already happened,
   rather than back-filling a fake RED step.

**What was independently verified rather than taken on faith:**

- JACOB's real Maven coordinates. The official `net.sf.jacob-project` group
  on Maven Central tops out at `1.14.3`; version `1.20` (the one this
  assignment specifies, and the last one built for Java 8 before `1.21`
  moved to Java 17) is only available via the third-party republish
  `io.github.osobolev:jacob:1.20`. This was checked directly against the
  Maven Central search API before it went into `pom.xml`.
- Every other dependency version (`okhttp` 4.12.0, `jackson-*` 2.17.2,
  `slf4j-api` 2.0.16, `logback-classic` 1.3.15, `junit` 4.13.2, and the
  Maven plugin versions) was checked to actually exist on Maven Central the
  same way, not assumed from training data.
- The `maven-surefire-plugin` `classpathDependencyExcludes` mechanism, and
  *why* it's necessary (JACOB's static initializer calls `System.exit()` on
  non-Windows JVMs) -- confirmed by reading JACOB's own upstream
  documentation before relying on it.
- Every dependency-version and packaging claim above was checked against
  Maven Central / upstream docs directly, rather than trusted from the
  model's training data.

**What was rejected or changed along the way:**

- `net.sf.jacob-project` as the JACOB dependency -- rejected once its
  Maven Central listing was checked and found to lack `1.20`.
- `logback-classic` `1.4.x`/`1.5.x` -- rejected because they require JDK 11+
  and use `jakarta.*`, incompatible with the assignment's Java 8 baseline;
  settled on the `1.3.x` branch instead (with the CVE-currency tradeoff
  called out explicitly in Security above rather than glossed over).
- SDKMAN as the Java/Maven install method -- the initially-approved plan,
  abandoned mid-execution when it turned out to require Bash 4+ and this
  Mac's system Bash is 3.2; switched to installing Homebrew first, then
  `brew install openjdk@8 maven`, which is reflected in this README's
  Prerequisites section as what actually worked, not what was originally
  planned.
- `maven-shade-plugin` originally including the JACOB DLL "dependencies" --
  the first `mvn package` attempt failed because shade tried to open the
  `.dll` files as zip/jar archives; fixed by excluding them from the shaded
  jar's `artifactSet` and unpacking them separately via
  `maven-dependency-plugin` instead.
