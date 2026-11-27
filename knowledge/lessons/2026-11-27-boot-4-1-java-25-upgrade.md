---
title: Lessons from the Spring Boot 4.1 / Java 25 upgrade
date: 2026-11-27
status: decided
source: upgrade sessions of 2026-11-26 and 2026-11-27 (runbook knowledge/upgrade/boot-4.1-java-25/runbook.md)
---

# Lessons from the Spring Boot 4.1 / Java 25 upgrade

## 1. The regression net paid for itself

The tests written before any version change (Phase 0) caught six behavior changes that the compiler did not:

| Phase | Change | Found by | Restored by |
|---|---|---|---|
| 3 | Jackson 3 sorts properties alphabetically | journal format unit test | `MapperFeature.SORT_PROPERTIES_ALPHABETICALLY` off in the producers |
| 3 | Jackson 3 ignores the package-private constructor of Lombok `@Builder`; no journal entry was stored | journal listener tests | creator visibility `ANY` in the consumer mapper |
| 3 | `RestClient` defaults to the JDK `HttpClient`, which attempts an HTTP/2 upgrade on plain HTTP and lost the POST body | client tests against WireMock | `SimpleClientHttpRequestFactory` (HTTP/1.1) |
| 5 | The MySQL 9.7 client does not run `source` in batch mode (`--commands` off) | Testcontainers ITs | ordered init scripts instead of `source` |
| 5 | Scripts in separate sessions lost `SET NAMES`; seed data double-encoded | persistence IT | `SET NAMES utf8mb4` in every schema script |
| 0 | Several existing defects (ordinal enum in a VARCHAR column, time shift of seeded events, wrong foreign key value, error codes lost between services) | characterization tests | not fixed; pinned so the upgrade could not change them silently |

Rule kept: restore the old behavior with configuration first, and never adapt a contract file without the product owner.

## 2. Environment traps on this machine

- **Maven trust store:** the machine's `MAVEN_ARGS` / `MAVEN_OPTS` carry a trust store that must not reach the build; the JDK default trust store cannot reach Maven Central. `ticket-build --online` uses the Windows certificate store for its own run.
- **Offline by default:** every new plugin or dependency needs one `--online` run; a forgotten `--online` shows up as "not downloaded before".
- **Non-ASCII user home:** the JDK's unix-domain sockets fail in the temp directory and break every socket test (WireMock, Testcontainers, servers). The build script sets `jdk.net.unixdomain.tmpdir`.
- **Docker Engine 29:** no Testcontainers 1.x release works; 2.0.2 or later is required. The Testcontainers copy API delivered no file into the containers here; copying through `exec` and base64 works.
- **`List.getFirst()`** does not exist before Java 21; tests written while the build is still on Java 17 must avoid it.

## 3. Misleading configuration found on the way

- `*-api.timeout` set `waitTimeMillis` of the old generated `RestTemplate` client: the pause between retries, with retries off. It never was a timeout. Read the generator template before porting a client setting.
- `ddl-auto=validate` cannot be used: the `INT` ID columns do not match the `Long` IDs of the entities.

## 4. Working method

- One phase per session step with a report and a push in between kept every change reviewable; each phase ended with the full `all` build and a comparison with the baseline numbers.
- Builds ran in a cheaper subagent that returned only a summary. Its first interpretations were sometimes wrong (for example "Windows path" for a path inside a container); the cause was confirmed from the log or by an isolated experiment (JShell for Jackson, a throwaway container for MySQL) before any fix.
- Surefire and failsafe 3 count a disabled test class as one skipped test per method; compare executed tests, not raw totals, across plugin versions.
