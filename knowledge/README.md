# ticket-service knowledge store

Project knowledge that is neither documentation of the product nor code: environment facts, lessons learned, runbooks.

## 1. Index

| Note | Content |
|---|---|
| [environment/local-toolchain.md](environment/local-toolchain.md) | JDK, Maven, settings, Docker on the development machine |
| [environment/docker-vm-clock.md](environment/docker-vm-clock.md) | the Docker VM clock steps back by up to 1.27 s; which ITs and system tests it breaks, and how to read such a red run |
| [engineering/maven-isolated-build.md](engineering/maven-isolated-build.md) | project-local Maven settings, wrapper, Enforcer, pitfalls |
| [engineering/mapstruct-mappers.md](engineering/mapstruct-mappers.md) | MapStruct mappers: shared config, no logic in generated code, naming against the gate patterns, test wiring |
| [engineering/trace-id.md](engineering/trace-id.md) | trace id: entry points and scopes, MDC copy for new threads, `@Import` wiring, the infrastructure-role advisor, test pitfalls |
| [engineering/flyway-failed-migration.md](engineering/flyway-failed-migration.md) | a failed Flyway migration on MySQL: why a restart does not retry it, how to recover (a two-statement script as the worked case) |
| [engineering/request-headers.md](engineering/request-headers.md) | reading request headers: the user token only through `UserTokenHeader` (ADR-0013); Spring and Tomcat header matching; MockMvc fidelity |
| [lessons/2026-11-27-boot-4-1-java-25-upgrade.md](lessons/2026-11-27-boot-4-1-java-25-upgrade.md) | behavior changes found by the regression net, environment traps, misleading configuration, working method |
| [upgrade/boot-4.1-java-25/runbook.md](upgrade/boot-4.1-java-25/runbook.md) | step-by-step agent runbook: upgrade to Spring Boot 4.1, Java 25, newest plugins and images, regression safety net |
| [upgrade/boot-4.1-java-25/how-to-run.md](upgrade/boot-4.1-java-25/how-to-run.md) | how to start and steer the upgrade agent: preconditions, session plan, prompts, skills |

## 2. What belongs here

| Belongs here | Belongs elsewhere |
|---|---|
| Environment facts | Decisions → `specs/adr/` |
| Lessons learned, runbooks | Product documentation → `README.md`, `docs/` |
| Engineering patterns learned on this project | Code, build files, configuration → code folders |
| | Open findings → `TODO.md` |
| | Generic rules for all projects → the shared knowledge base, written without any project detail |

## 3. Note format

```markdown
---
title: <short title>
date: YYYY-MM-DD
status: proposed | decided | open | superseded
source: <where the fact comes from>
---
```

- One topic per note; link related notes.
- Mark a replaced note `superseded` and name the replacement; never delete silently.
- No secrets or personal data.
