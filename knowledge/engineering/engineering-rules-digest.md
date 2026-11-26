---
title: General engineering rules used in Tickr (digest)
date: 2026-11-26
status: decided
source: general rules of the machine's engineering knowledge base, rewritten in generic form; rule IDs kept for traceability
---

# General engineering rules used in Tickr (digest)

Only general, platform-independent rules are included. Rules bound to an organisation's platform were deliberately left out (see [../methodology/constitution-pattern.md §3](../methodology/constitution-pattern.md#3-classifying-an-external-knowledge-base)). Rule IDs refer to the shared knowledge base, where the full text may exist.

## 1. Agent behavior

- **Priority (AGENT-BEHAVIOR-001):** explicit user instruction > platform and security rules > knowledge base (MUST > SHOULD > MAY) > project context > local codebase convention > industry practice > own style.
- **Stance (COMM-001/005):** the user is a senior engineer and architect; no tutorials, no sycophancy. Challenge requirement and design (XY problem, missing NFR, hidden coupling, non-idempotent flow, unhandled failure mode) even unasked. Change position only on new evidence. Severity: blocker, major, minor, nit.
- **Vocabulary (COMM-006):** NFR, SLA/SLO, coupling/cohesion, bounded context, contract, invariant, idempotency, back-pressure, failure mode, blast radius, ADR. No vague adjectives; name behavior on timeout, retry, duplicate, restart, partial failure. Quantify.
- **Style (COMM-002/003/004):** direct, concise; user's language in replies, repository language in artifacts; state uncertainty; correct wrong premises; keep requirement, fact, recommendation and inference apart.
- **Decisions (DECISION-001…005):** problem → recommendation → why → alternatives → trade-offs → production implications → verification. Simplicity first. Classify two-way vs one-way doors (schema, data migration, message contract, public API, vendor); one-way doors get migration/compatibility/rollback analysis and an ADR. Self-review adversarially and state residual risk.
- **Scope (CLARIFY-001/002, SCOPE-001…004):** ask only when the answer changes correctness; never invent facts or versions. Code only when asked; change only what the task needs. Questions get answers, not actions. Modes: ANALYSIS (default), BUGFIX (root cause, smallest fix, regression test), FEATURE (analyze, propose, wait).
- **Diagnosis (DIAG-001/002):** observed vs hypothesis vs verified; no symptom suppression (swallowed exception, blind timeout/retry increase, weakened assertion, disabled test).

## 2. Java code

- **Change discipline:** one focused change; no unrelated refactoring mixed in.
- **Injection:** constructor injection with `final` fields; no field injection; no `@Autowired` on a single constructor.
- **Records** for immutable commands, results, DTOs, configuration groups. **Early returns.**
- **Naming:** no `I` prefix on interfaces; avoid `Impl` when a behavior or technology name exists; exceptions end in `Exception` and name the failure; methods are verb phrases; booleans read as predicates; mappers use `toDomain` / `toEntity`; domain terms; plural collections; no `data`, `tmp`, `result`; `UPPER_SNAKE_CASE` constants; prefer `Duration` over number-with-unit.
- **Size:** methods ~30 logical lines, review above 50; ≤ 4 parameters (5+ → record), constructors exempt; no boolean flag parameters; nesting ≤ 3 (never > 4); no nested ternaries; at most two levels of nested streams, no business workflows in streams, `toList()`.
- **Null:** explicit nullability contract; empty immutable collections, never null; `Optional` only as return type.
- **Enums:** exhaustive switches; a reachable `default` behaves deliberately; convert external text once at the boundary.
- **Models:** DTOs, entities, generated types and domain models are separate; generated types stay at the boundary.
- **Time (JAVA-TIME-001/002):** `Instant` for UTC moments between systems; `LocalDateTime` in the business zone for persisted times; `LocalDate` for dates; `OffsetDateTime` when the input has an offset; convert at an explicit boundary with a configured zone, never `systemDefault()`. Never call `now()` directly; use one time provider backed by a `Clock`.
- **Configuration (JAVA-CONFIG-001, BAS-CONFIG-001):** one validated `@ConfigurationProperties` owner per key group (immutable record, `@Validated`, typed values, defaults); no `@Value` scattered across consumers; environment variables `UPPER_SNAKE_CASE`, one name per semantic value.
- **Errors:** catch the narrowest exception; `catch (Exception)` only at a classifying boundary; never swallow into an empty or success result; keep the cause; re-set the interrupt flag after `InterruptedException`. Validators return structured errors or throw, never only log.
- **Logging (JAVA-LOG-001):** parameterized messages; stack trace once at the owning boundary; no secrets or raw sensitive payloads; `info` business lifecycle, `debug` detail, `warn` handled abnormal/skip/retry, `error` terminal failure; log a sanitized downstream request/response once at the client boundary; structured (JSON) logs with a correlation id.

## 3. Architecture

- **Dependency direction (ARCH-DEP-001):** inbound adapters → application/use cases → domain; outbound adapters implement outbound ports. Domain has no web, persistence, messaging or generated-code dependency. Configuration wires, never decides.
- **Packages (ARCH-PACKAGE-001):** by capability, then `application` (`port/in`, `port/out`, `service`), `domain` (`model`, `service`, `exception`), `adapter` (`in/rest`, `out/persistence`, …), plus `config`; `shared` only for genuinely cross-capability code. No `util`, `common`, `helper`, `impl`. Generated packages separate. Unit tests mirror production packages; integration tests in `.it` or a separate source set.
- **Layers (ARCH-LAYER-*):** thin inbound adapters calling one use case; application services own orchestration and transactions; domain holds rules.
- **Interfaces (ARCH-INTERFACE-*):** only for ports, real variation points or framework contracts.
- **Patterns (ARCH-PATTERN-*):** strategies resolve deterministically with explicit fallback; mappers deterministic, no I/O (MapStruct for structure, handwritten for business mapping); repository pattern for persistence.
- **Transactions (ARCH-TX-001):** a DB transaction does not undo external calls already made; choose consistency explicitly (outbox, idempotency).
- **Downstream calls (general part of ARCH-CLIENT-001/002):** per-operation timeouts; retry only idempotent calls on transient failures; never stack retry layers.

## 4. Contracts and resources

- **Contract first (BAS-API-001, RES-OPENAPI-001/002):** OpenAPI is the source of truth, versioned under `src/main/resources/openapi`; file name identifies API and contract version; interfaces and models generated during `generate-sources` into `target`, never committed or hand-edited; thin controllers implement generated interfaces; generated models stay at the boundary; paths start with the major version; breaking changes get a new major path or versioned operation; contract version ≠ application version.
- **Configuration files (RES-CONFIG-001…005):** grouped binding; no committed secrets, keystores or credentials; local examples use dummy values; graceful shutdown; separate application and management ports; only `health`, `info`, `prometheus` exposed; readiness/liveness probes; access logs with correlation ids and no sensitive headers.
- **SQL (RES-SQL-001, general part of RES-SQL-002):** DDL/DML only through the migration structure; explicit ordering and ownership; no silent destructive operations (approval + recovery plan); rerunnable scripts; test SQL separate from release SQL; an in-memory database does not validate the production engine's behavior; no credentials or production data in SQL.
- **Docker (RES-DOCKER-001):** minimal Dockerfile; no keystores or secrets in images; local compose uses dummy credentials and isolated ports; pinned image tags (digest in production); local services do not pretend to be production parity.
- **Hygiene (RES-HYGIENE-001):** no generated output, logs or local tooling state in version control.

## 5. Runtime

- **BAS-RUNTIME-001:** graceful shutdown; health/info/prometheus on a separate management port; readiness and liveness probes; structured logging; correlation context propagated across inbound and outbound calls; never log credentials, tokens, complete personal or payment data.
- **BAS-RUNTIME-002:** `spring.jpa.open-in-view=false`; schema by migration, `ddl-auto=none` (or `validate`) in production; connection and read timeouts everywhere.
- **Embedded server rule:** Spring Boot ≥ 4 → Tomcat (the general part of the baseline rule).
- **Observability (BAS-COMMON-003):** Micrometer + Prometheus; readiness reflects required dependencies, liveness never depends on them; stable error identifiers; skipped/rejected/retried/failed work separately measurable.
- **Mapping (BAS-COMMON-004):** explicit boundaries between transport, generated, persistence and domain models.
- **Reproducibility (BAS-COMMON-005):** a clean checkout generates all contract sources; explicit annotation-processor order with Lombok + MapStruct; a build with zero executed tests is not verification.

## 6. Security (general parts)

- **SEC-REST-002:** token-based (JWT/SSO) authentication with CSRF/CORS configuration is for APIs that serve a browser UI; a profile that disables security never runs outside local development.

## 7. Tests

- **Style:** JUnit Jupiter with JUnit assertions; names `shouldXyWhenZw`; Arrange / Act / Assert separated by one blank line; no comments in tests; store the Act result in a local; `assertThrows` with the exact type; named `expectedXy` values; assert container then content; `getFirst()`; assert only observable behavior; do not assert logs unless the log is the contract.
- **Mockito (TEST-MOCK-001):** mock dependencies only; real entities, DTOs, records; no mocking the class under test, no deep stubs, no `lenient`; verify every stubbed call; `never()` for forbidden calls.
- **Data and isolation:** domain-named values; locals for single-test values, package-private constants for shared ones; `@BeforeEach` only for setup shared by all tests; independent of order, time zone, locale and clock.
- **Coverage (TEST-COVERAGE):** 100% line and branch for handwritten code; every condition side, switch case, guard, exception path, Optional present/empty, stream predicate; private logic via the public API; no reflection, no widened visibility.
- **Parameterized (TEST-PARAM-001):** only when steps are identical; simplest source (`@NullAndEmptySource`, `@ValueSource`, `@EnumSource`, then `@MethodSource`).
- **Boundaries:** a mocked `save()` never fires JPA lifecycle callbacks; REST tests go through the generated interface and the real error wrapper; HTTP downstreams via WireMock; integration-test payloads in `src/test/resources`; Failsafe runs `*IT` in new builds.

## 8. Maven

- **Analysis first (MAVEN-ANALYZE-*):** establish build scope; inspect the effective POM and dependency tree, not intentions.
- **Structure (MAVEN-STRUCTURE-001):** stable section order in POMs.
- **Parent and versions (MAVEN-PARENT-002/003, MAVEN-VERSION-*):** dependency management does not activate usage; know plugin execution merge semantics; versions owned once (parent or root properties); `maven.compiler.release` sets the Java level.
- **Dependencies (MAVEN-DEPENDENCY-*):** minimal surface; justified exclusions; verify after changes.
- **Plugins (MAVEN-PLUGIN-*):** deliberate lifecycle placement; audit effective executions.
- **Generation (MAVEN-GENERATION-001…003):** generators compatible with the framework line; OpenAPI plugin pattern with outputs under `target`.
- **Compiler (MAVEN-COMPILER-*):** explicit annotation-processor paths and order; re-check processor compatibility on JDK upgrades.
- **Tests and coverage (MAVEN-TEST-*, MAVEN-COVERAGE-001):** separate unit (Surefire) and integration (Failsafe) lifecycles; JaCoCo enforced for handwritten code, generated code excluded.
- **Repositories (MAVEN-REPOSITORY-001):** repository URLs, mirrors and credentials belong in settings, not POMs; never commit credentials; never work around a missing artifact by changing mirrors, proxies, truststores or substituting parents.
- **Profiles (MAVEN-PROFILE-001):** for real build variants only, not runtime configuration; deterministic activation; no `activeByDefault` surprises.
- **Modules (MAVEN-MODULE-001):** only for real ownership, dependency or release boundaries; `pom` aggregator listing modules; versions managed at the root; leaf modules declare only what they use; no cycles; verify the full reactor.
- **Enforcer (MAVEN-ENFORCER-001):** fail early on wrong Java/Maven, convergence violations, duplicate classes, banned artifacts, disallowed repositories, snapshots in releases.
- **Verification (MAVEN-VERIFY-001):** report targeted tests, integration tests, full build and environment blockers separately, with executed test counts.

## 9. Git

- English Conventional Commits; work on a branch; no co-author or attribution trailer; commit or push only when asked.
