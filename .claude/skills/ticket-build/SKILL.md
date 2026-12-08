---
name: ticket-build
description: "Steps: check, compile, unit, it, docs, release, all"
---

# ticket-build

All Maven work in this repository goes through `scripts/build.sh`, and the build always runs in a cheaper subagent. The main conversation sees only the subagent's short report, never the Maven output.

## How to run it (main conversation)

1. **Command:** choose the steps from the user's request:
   ```bash
   bash .claude/skills/ticket-build/scripts/build.sh [--online] [--java-home DIR] [--maven-repo DIR] <step>... [-- <extra Maven args>]
   ```
2. **Release:** confirm the release with the user here, before delegating.
3. **Delegate:** call the Agent tool with `subagent_type: general-purpose`, `model: haiku`, a description such as `ticket-build all`, and this prompt:
   ```
   Read .claude/skills/ticket-build/references/runner.md and follow it.
   Command: <the command from step 1>
   ```
   Wait for its report. Do not run the build yourself, and do not open the log.
4. **Report:** relay the subagent's report to the user, briefly, in their language. Add your own assessment only where the conversation's context is needed. For more detail on one failure, ask the same subagent with SendMessage.

## Steps

Each step is one `mvn -B -ntp -o clean <goals>` run; several steps run in the given order and stop at the first failure.

- `check`: `validate` (Enforcer, Checkstyle)
- `compile`: `test-compile` (OpenAPI client generation, main and test code)
- `unit`: `test` (unit tests, JaCoCo)
- `it`: `verify -Dskip.unit.test=true` (integration tests only)
- `docs`: `-pl docs generate-resources` (AsciiDoc HTML)
- `release`: `release:prepare release:perform`, local only: no push, no deploy
- `all`: `verify`, from check to docs; never releases

Pitest has no step of its own: add it as an extra goal to `all` or `it` (`all -- org.pitest:pitest-maven:mutationCoverage`), never to `unit`; in the `test` phase the reactor modules' `target/classes` are scanned as test roots and the green-suite precondition fails.

Options:

- `--online`: allow downloads (the default is offline, `-o`); on Windows it sets `MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT` for this run only
- `--java-home DIR`: build with this JDK instead of `JAVA_HOME`
- `--maven-repo DIR`: local Maven repository (default: `TS_MAVEN_REPO`, then the Maven default `~/.m2/repository`); the machine's values are in `knowledge/environment/local-toolchain.md`

Logs: `.build-logs/<timestamp>-<step>.log` (Git-ignored).

On Windows with a non-ASCII user home, the script points the JDK's unix-domain sockets to an ASCII directory (`JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:/temp/jdk-uds`, override with `TS_UDS_TMPDIR`); otherwise every test that opens a socket (WireMock, Testcontainers, a web server) fails with "Unable to establish loopback connection".

## Rules

- **No machine Maven options:** the machine's `MAVEN_ARGS` and `MAVEN_OPTS` carry `javax.net.ssl.trustStore*` settings that must not reach the build. The script removes both and skips `~/.mavenrc`; `.mvn/maven.config` (project settings) still applies. With `--online` the script sets its own `MAVEN_OPTS` (the Windows certificate store, no trust-store file or password) for that run only; the user's environment does not change. Never pass `javax.net.ssl.*` or `-s`/`-gs` as extra arguments.
- **Release only on an explicit user request.** The script never pushes; pushing the release commits and tag is the user's decision.
- **Environment failures stop the work.** On a PKIX error or a missing artifact, report it; do not work around it with any other trust-store setting or repository.
- **No green-washing:** never skip tests, lower thresholds or disable Checkstyle or the Enforcer to get a passing build.
