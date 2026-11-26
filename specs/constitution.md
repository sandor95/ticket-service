---
title: Tickr Constitution
status: proposed
version: 0.4
---

# Tickr Constitution

## 1. Authority

This document holds the non-negotiable principles and constraints of Tickr. Plans, tasks and code MUST comply with it. Changing it requires an explicit decision of the product owner, recorded in §8.

Precedence: cornerstones (§2) > other explicit product-owner decisions > the rest of this constitution > applicable shared knowledge-base rules (§6) > industry practice.

## 2. Cornerstones

Set by the product owner. They are not subject to trade-off, exception or "temporary" deviation.

| ID | Cornerstone | Status |
|---|---|---|
| F-01 | **No employer tooling.** Tickr MUST NOT reference, use, wire in or depend on any tool, library, parent, starter, image, registry, repository mirror, template or convention of the author's employer, nor of any other organisation's internal platform. This covers code, build files, build settings, configuration, container files, specifications, knowledge notes and commit messages. Only public open-source components and self-written code are allowed. | `decided` |
| F-02 | **Self-contained sources.** Tickr produces only its own sources, inside the project directory. | `decided` |
| F-03 | **Own knowledge store.** Project-specific knowledge lives in `knowledge/`, separated from the code and from the specifications. | `decided` |
| F-04 | **Shared knowledge base: generic only.** The engineering knowledge base on the development machine MAY be read and written. Anything written there MUST be general and project-independent: no Tickr name, domain, data model, decision or path. | `decided` |

Verification of F-01: every dependency, plugin and image resolves from a public repository without credentials, through the project's own build settings (ADR-0006); a clean checkout builds on a machine with no access to any organisation's internal network.

## 3. Product constraints

| ID | Constraint | Status |
|---|---|---|
| C-01 | Tickr is a web application with a browser UI and a back end. | `decided` |
| C-02 | The back end is built with Java and Spring Boot. | `decided` |
| C-03 | The whole system starts locally with one `docker compose up`, including the database. | `decided` |
| C-04 | Only open-source dependencies with licences that allow private use. | `proposed` |

## 4. Technical baseline

| ID | Constraint | Status | Detail |
|---|---|---|---|
| T-01 | Java: the latest LTS release. | `decided` | Today Java 25. Moving to the next LTS is a planned baseline upgrade (ADR-0002). |
| T-02 | Frameworks and libraries: the latest generally available (GA) release line. | `decided` | No milestone, RC or snapshot. A library that does not yet support T-01/T-02 blocks its own adoption, not the baseline. Exact versions are verified and pinned in the plan (ADR-0002). |
| T-03 | Java build tool: Maven, through the Maven Wrapper. | `decided` | The wrapper pins the Maven version; the machine's Maven is not used (ADR-0002, ADR-0006). |
| T-04 | Clean code, measurable (P-10). | `decided` | |
| T-05 | Clean architecture, enforced by tests (P-05). | `decided` | ADR-0003 |
| T-06 | Checkstyle is mandatory and fails the build on any violation. | `decided` | ADR-0004 |
| T-07 | Architecture decisions are recorded as ADRs. | `decided` | ADR-0001, [adr/README.md](adr/README.md) |
| T-08 | Flowcharts and other diagrams are drawn with draw.io, stored in the repository and referenced from the documents that use them. | `decided` | ADR-0005, [diagrams/README.md](diagrams/README.md) |

## 5. Principles

### P-01 Spec is the source of truth

Behavior is defined in `specs/`. The order of change is spec → plan → tasks → code. An acceptance scenario that is not automated is not done.

### P-02 Simplicity first

One deployable back end (modular monolith; Maven modules allowed for architectural boundaries, ADR-0003) and one front end. No message broker, cache cluster, service mesh or second service without a concrete, written requirement that the simpler design cannot meet. (KB: DECISION-003, MAVEN-MODULE-001)

### P-03 Contract first

The REST API is defined in OpenAPI before it is implemented. The OpenAPI document is the single contract between front end and back end; server interfaces and the front-end client are generated from it. Paths are versioned (`/api/v1/...`). (KB: BAS-API-001, RES-OPENAPI-001, path versioning and breaking-change rules of RES-OPENAPI-002)

### P-04 Schema by migration

The database schema changes only through versioned, ordered, reviewed migration scripts. The application never creates or alters the schema from entity mappings. Destructive changes need an explicit decision and a recovery plan. (KB: BAS-RUNTIME-002, RES-SQL-001)

### P-05 Clean architecture

- **Dependency rule:** dependencies point inward: adapters → application (use cases, ports) → domain. (KB: ARCH-DEP-001)
- **Pure domain:** the domain has no dependency on Spring, JPA, Jackson, the web layer or generated code.
- **Use cases:** each user-facing operation is one use case behind an inbound port; inbound adapters are thin and call one use case. Application services own transactions. (KB: ARCH-LAYER-001…004)
- **Packages:** by capability, each with `domain`, `application` and `adapter` sub-packages. No `util`, `common`, `helper` or `impl` packages. (KB: ARCH-PACKAGE-001)
- **Separate models:** transport, persistence and domain models are mapped explicitly. (KB: BAS-COMMON-004)
- **Enforcement:** the rules above are executable architecture tests that run in every build (ADR-0003).

### P-06 Tested by default

Every acceptance scenario has an automated test. Handwritten back-end code targets 100% line and branch coverage. A build that runs zero tests is not a passing build. (KB: java_test digest, TEST-COVERAGE, BAS-COMMON-005)

### P-07 Private by design

Collection data is sensitive: value plus storage location is a theft risk. No secrets in the repository, dummy credentials only in local compose files, no sensitive data in logs or URLs. (KB: RES-CONFIG-004, RES-DOCKER-001, BAS-RUNTIME-001)

### P-08 Operable

Health, info and Prometheus endpoints on a separate management port; graceful shutdown; readiness and liveness probes; structured logs with a request correlation id. (KB: BAS-RUNTIME-001, RES-CONFIG-005)

### P-09 Reproducible

A clean checkout builds and starts without manual steps and without credentials (F-01). The build uses the project's own Maven settings, never the machine's user settings (ADR-0006). Generated sources are never committed. Image, plugin and dependency versions are pinned. (KB: BAS-COMMON-005, RES-DOCKER-001, MAVEN-ENFORCER-001)

### P-10 Clean code, measurable

"Clean code" means the shared KB's Java code rules (java_code digest), enforced in this order:

1. **Checkstyle** for every rule it can express: method length (review above 30, fail above 50 logical lines), at most 4 parameters, nesting depth at most 3, no star imports, naming conventions, no empty catch blocks (ADR-0004).
2. **Architecture tests** for structure (P-05).
3. **Review** for what no tool can check: naming in domain terms, one abstraction level per method, explicit nullability, error classification, nested ternaries, methods between 30 and 50 lines.

A rule that a tool can check MUST NOT be left to review.

### P-11 Decisions and diagrams are part of the product

- A one-way-door decision (schema, public API, data migration, vendor, framework, module structure) MUST have an ADR before implementation. A two-way-door decision MAY have one. (KB: DECISION-004)
- An ADR is never edited after acceptance except for its status; a changed decision gets a new ADR that supersedes the old one.
- Each plan contains at least a component view and, for every non-trivial use case, a flowchart or sequence diagram (ADR-0005).
- A diagram that no longer matches the code is a defect of the slice that changed the code.

## 6. Knowledge-base applicability

The shared knowledge base mixes general engineering rules with rules that presuppose an enterprise platform. Only the general rules apply; the others conflict with F-01 and are replaced. **Status of this section: `decided`** (product owner, 2026-11-26); the concrete substitutes are settled in the referenced ADRs and plans.

### 6.1 Applies as written

| KB rules | Scope |
|---|---|
| agent behavior digest: COMM-*, DECISION-*, SCOPE-*, DIAG-* | how agents work on Tickr |
| java_code digest: naming, size, null handling, errors, logging levels, JAVA-TIME-001/002, JAVA-CONFIG-001 | all Java code |
| ARCH-DEP-001, ARCH-PACKAGE-001 (with Tickr's own root package), ARCH-LAYER-*, ARCH-INTERFACE-*, ARCH-PATTERN-*, ARCH-TX-001 | back-end structure |
| BAS-API-001, RES-OPENAPI-001; path versioning and breaking changes of RES-OPENAPI-002 | REST contract |
| BAS-RUNTIME-001 (except the platform logging setup), BAS-RUNTIME-002, BAS-CONFIG-001, BAS-COMMON-001/003/004/005 | runtime and build |
| maven_guideline.md: MAVEN-STRUCTURE-*, MAVEN-PARENT-002/003, MAVEN-VERSION-*, MAVEN-DEPENDENCY-001/002/003, MAVEN-PLUGIN-*, MAVEN-GENERATION-001/002/003, MAVEN-COMPILER-*, MAVEN-TEST-*, MAVEN-COVERAGE-001, MAVEN-PACKAGE-*, MAVEN-REPOSITORY-001, MAVEN-PROFILE-001, MAVEN-MODULE-001, MAVEN-ENFORCER-001, MAVEN-VERIFY-001 | Maven build |
| RES-CONFIG-001…005, RES-SQL-001, RES-DOCKER-001 (except the image), RES-HYGIENE-001 | resources |
| java_test digest: style, Mockito, data, coverage, parameterized tests | tests |
| agent/git_conventions.md | Git |

### 6.2 Not applied: presupposes an enterprise platform

| KB rule | Reason | Open-source substitute |
|---|---|---|
| Java baseline version table | versions derive from an enterprise dependency set; parent and runtime-image rows name internal artifacts | T-01/T-02: latest LTS Java and latest GA lines from public releases, pinned in the plan |
| MAVEN-PARENT-001 | requires an enterprise parent | `spring-boot-starter-parent` of the latest GA Spring Boot line (ADR-0002) |
| maven_guideline.md §6 rules selecting organisation-internal dependency coordinates | organisation-internal artifacts | not applicable; public coordinates only |
| MAVEN-REPOSITORY-002 | describes a workstation that reaches an organisation repository over VPN | project-local Maven settings resolving from Maven Central only; agents may resolve online through them (ADR-0006) |
| MAVEN-GENERATION-004/005 | SOAP and Avro are not used | — |
| RES-DOCKER-001 image clause | names an internal image | a public, pinned JRE image for T-01, decided in the plan |
| JAVA-LOG-002 | presupposes a platform logging starter and context class | Log4j2 JSON layout configured in the project; a servlet filter puts a request correlation id in the MDC |
| ARCH-CLIENT-001/002; client part of RES-OPENAPI-002 | presuppose a platform HTTP client starter; Tickr has no downstream service | decided in a plan only if a downstream call is introduced |
| Server-generation options of RES-OPENAPI-002 | pinned to the Spring Boot 3 line | generator options matching the chosen Spring Boot line, verified in the plan |
| SEC-REST-001 | presupposes a platform security starter and a directory service | decided with open questions Q-01/Q-02; SEC-REST-002 is the closest general rule |
| RES-SQL-002 | presupposes a DBA-run release process on a specific commercial database | a migration tool applied at application startup (for example Flyway), decided in the plan with an ADR |
| TEST-IT-001 | presupposes the platform's integration-test setup and database | integration tests against the same database engine as production; mechanism decided in the plan |
| ARCH-MSG-*, ARCH-SCHED-001 | messaging and multi-instance scheduling are not used | — |
| `database/oracle.md` | specific to a database not chosen | loaded only if that database is chosen |

### 6.3 Not relevant

Kafka, JMS, Avro, SOAP and container-platform JVM sizing (`messaging/`, RES-SOAP-001, RES-AVRO-001, `runtime/`) do not apply unless a later decision introduces them.

## 7. Definition of Done (per slice)

- [ ] Every acceptance scenario of the slice passes as an automated test.
- [ ] `./mvnw verify` passes with zero Checkstyle violations and all architecture tests green.
- [ ] OpenAPI contract, migrations and code agree; no generated source is committed.
- [ ] `docker compose up` starts the system from a clean checkout, without credentials or internal network access (F-01).
- [ ] Coverage target of P-06 met, or the gap is reported.
- [ ] Every one-way-door decision of the slice has an accepted ADR.
- [ ] The slice's diagrams exist, match the code, and their exported images are current.
- [ ] No secret, personal data or real collection data in the repository.
- [ ] The slice's spec, plan and tasks reflect what was built; new project knowledge is in `knowledge/`.

## 8. Amendment log

| Date | Version | Change | Decided by |
|---|---|---|---|
| 2026-11-26 | 0.1 | Initial draft | — (`proposed`) |
| 2026-11-26 | 0.2 | Cornerstones F-01…F-04 added; enterprise artifact names removed; KB applicability rewritten in generic terms | F-01…F-04: product owner |
| 2026-11-26 | 0.3 | Technical baseline T-01…T-08; principles P-05, P-10, P-11; Maven rules classified; isolated build settings | T-01…T-08: product owner; their details and the rest `proposed` |
| 2026-11-26 | 0.4 | §6 knowledge-base applicability accepted; multi-module back end allowed | product owner |
