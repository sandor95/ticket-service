---
name: ticket-build
description: Build ticket-service through its own build script, with the project's Maven configuration only. Steps can be combined, from module checks, compile, unit and integration tests and docs to a local release; "all" runs everything from clean to docs except the release. Use it for every Maven run in this repository ("buildeld", "fordítsd le", "futtasd a teszteket", "integrációs tesztek", "generálj doksit", "release", "build", "run the tests"). Use it instead of the knowledge base's run-maven-tests skill here, because that script keeps MAVEN_ARGS and MAVEN_OPTS.
---

# ticket-build

All Maven work in this repository goes through `scripts/build.sh`. Never call `mvn` or `./mvnw` directly.

## Why the script is mandatory

- **Project settings only:** `.mvn/maven.config` forces `.mvn/settings.xml` (Maven Central only, project-local repository). The script checks that this line is in place.
- **No machine trust-store or Maven options:** the developer machine sets `javax.net.ssl.trustStore` and `javax.net.ssl.trustStorePassword` through `MAVEN_ARGS` and `MAVEN_OPTS`. They must never reach this build. The script removes both variables, skips `~/.mavenrc` (`MAVEN_SKIP_RC`), and stops if `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS`, `_JAVA_OPTIONS` or `.mvn/jvm.config` carry `javax.net.ssl.*`. Extra arguments with `-s`, `-gs` or `javax.net.ssl.*` are rejected.
- **Right JDK:** the JDK's major version must equal `<repo.java.version>` in the root `pom.xml` (currently 17). Pass `--java-home` or set `TS_JAVA_HOME`.
- **Windows non-ASCII user home:** the script points JDK unix-domain sockets to an ASCII directory through `JAVA_TOOL_OPTIONS`, so the Spring context still starts in tests.

## Steps

```bash
bash .claude/skills/ticket-build/scripts/build.sh [options] <step>... [-- <extra Maven args>]
```

| Step | What runs |
|---|---|
| `check` | every `pom.xml` on disk is in the reactor and every `<module>` exists, then `validate` (Enforcer, Checkstyle) |
| `compile` | `test-compile`: OpenAPI client generation, main and test compilation |
| `unit` | `test`: surefire `*Test`, JaCoCo report and check |
| `it` | `verify -Dskip.unit.test=true`: failsafe `*IT` only |
| `docs` | `-pl docs generate-resources`: AsciiDoc HTML in `docs/target/docs` |
| `release` | `release:prepare release:perform`, local only (`pushChanges=false`, `localCheckout=true`, `goals=install`) |
| `all` | module check, then `clean verify` in one run: check, compile, unit and integration tests, docs. Never releases. |

| Option | Effect |
|---|---|
| `--clean` | `clean` before the first Maven step |
| `--offline` | `-o` |
| `--java-home DIR` | JDK to use |
| `--release-version V`, `--dev-version V` | release versions |
| `--release-dry-run` | `release` runs only `release:prepare -DdryRun=true` |
| `--dry-run` | prints the commands, runs nothing |
| `--verbose` | full Maven output instead of the summary |

Examples:

```bash
bash .claude/skills/ticket-build/scripts/build.sh --java-home "$TS_JAVA_HOME" all
bash .claude/skills/ticket-build/scripts/build.sh check compile unit
bash .claude/skills/ticket-build/scripts/build.sh unit -- -pl app/core-api -am -Dtest='PaymentServiceImplTest' -Dsurefire.failIfNoSpecifiedTests=false
```

Run `all` and the test steps in the background; they take minutes.

## Rules for the agent

- **Release only on an explicit user request,** and only after `--release-dry-run` shows the expected versions. The script refuses a dirty working tree, a detached HEAD, a missing repository-local Git identity, and a root `pom.xml` without `<scm>`. It never pushes; pushing the release commits and tag is the user's decision.
- **Environment failures stop the work.** On `ENVIRONMENT: ... PKIX` or a missing artifact, report it to the user. Do not add trust-store properties, a different trust-store type, or another repository to make it pass.
- **Read the summary, not the raw log.** The script prints the reactor result, the test totals, the first errors and the log path (`target/build-logs/`). Open only the part of the log you need, with `grep`.
- **No green-washing:** never skip tests, lower thresholds or disable Checkstyle or the Enforcer to get a passing build; report the failure and its cause.
- Propose POM or plugin fixes; apply them only when the user asks.

## Report (in the user's language)

Steps run, OK or FAILED per step, test totals (executed, failures, errors, skipped), each failure group with its cause (code, pre-existing, or environment), and what was not run.
