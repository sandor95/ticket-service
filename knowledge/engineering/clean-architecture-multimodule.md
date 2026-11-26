---
title: Clean architecture with a multi-module Maven back end
date: 2026-11-26
status: proposed
source: Tickr ADR-0003 (proposed), reusable pattern
---

# Clean architecture with a multi-module Maven back end

## 1. Module layout (one deployable)

| Module | Contains | May depend on |
|---|---|---|
| `<app>-domain` | entities, value objects, domain services, domain exceptions | JDK only |
| `<app>-application` | use cases, inbound ports, outbound ports | domain; minimal transaction-annotation dependency |
| `<app>-adapter-web` | OpenAPI contract, generated server interfaces, controllers, web mappers | application, domain, web framework |
| `<app>-adapter-persistence` | persistence entities, repositories, outbound port implementations, migrations | application, domain, persistence framework |
| `<app>-bootstrap` | main class, wiring, executable artifact, architecture and integration tests | all |

Root: `pom` aggregator with the public framework parent; versions and plugins managed only there.

## 2. Three enforcement layers

1. **Compiler:** module dependencies make inward-only direction a compile error; adapters cannot see each other.
2. **Maven Enforcer `bannedDependencies`:** domain bans framework, persistence and serialisation libraries; application bans everything but the allowed transaction annotation; stops transitive leaks.
3. **ArchUnit (in bootstrap):** capability boundaries (reach other capabilities only through inbound ports), banned package names (`util`, `common`, `helper`, `impl`), controller calls one use case and no repository, no package cycles.

Inside every module, packages are capability first: `<root>.<capability>.domain`, `<root>.<capability>.application.port.in`, `<root>.<capability>.adapter.in.web`, …

## 3. Trade-offs

| Option | Pros | Cons |
|---|---|---|
| Multi-module + Enforcer + ArchUnit | compile-time layer rule; framework leaks fail the build | more POMs; coverage aggregation (`jacoco:report-aggregate` in bootstrap); `-am` for targeted builds |
| Single module + ArchUnit | simplest build | violations found only when tests run |
| Module per capability and layer | strongest isolation | module explosion |

## 4. Consequences

- Domain without persistence annotations → explicit persistence ↔ domain mapping in the persistence adapter.
- Checkstyle configured once at the root for all modules.
- Satisfies "modules only for real boundaries": the dependency rule is a real dependency boundary.
