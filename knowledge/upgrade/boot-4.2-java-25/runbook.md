---
title: Runbook - upgrade to Spring Boot 4.2 and Java 25
date: 2026-11-26
status: proposed
source: repository analysis and web research of 2026-11-26 (sources in section 11)
---

# Runbook: upgrade ticket-service to Spring Boot 4.2 and Java 25

Step-by-step instructions for the agent that performs the upgrade. Read the whole runbook before the first step. Execute one phase at a time, and stop at the end of each phase with a report (section 9).

## 1. Goal and scope

**Goal:** every module builds, tests and runs on the newest GA stack: Java 25, Spring Boot 4.2, newest plugins and libraries, newest Docker images, with unchanged external behavior.

**In scope**

- Root, `app/*`, `lib/*` and `docs` POMs, the Maven Wrapper, plugins, Checkstyle configuration.
- Code changes the upgrade forces: renamed starters, Jackson 3, test annotations, generated HTTP clients, Hibernate 7 and Spring Framework 7 changes.
- Regression tests that prove the behavior did not change (Phase 0).
- `tools/` (MySQL and RabbitMQ images, compose file, RabbitMQ config, SQL init scripts where the new MySQL needs it).
- GitHub Actions workflow, README, AsciiDoc documentation, `knowledge/environment/local-toolchain.md`.

**Out of scope (do not fix, even when you see them)**

- Functional defects found in the 2026-11-26 review, for example: error codes lost between services, missing partner authentication, missing compensation after a failed payment, tokens in logs, negative payment amounts, stale seed dates. The regression tests **characterize the current behavior, including these defects**, so that the upgrade does not change them silently. Mark such a test with a comment `// characterizes current behavior, known defect: <short name>`.
- New features, new Dockerfiles for the applications, a new architecture.
- Refactoring that the upgrade does not force.

## 2. Decisions to confirm before Phase 0

Ask the user for every decision that is still open. Do not start Phase 0 with an open decision.

| ID | Question | Recommendation | Why |
|---|---|---|---|
| D-1 | MySQL image: the newest LTS line `9.7` (`9.7.4-oracle`) or the newest innovation release `26.10` (`26.10-oracle`)? | `9.7.4-oracle` | 9.7 is supported until 2031; an innovation release is replaced within about three months. Same reasoning as Java 25 LTS instead of Java 27. |
| D-2 | Generated HTTP clients: keep `resttemplate` or switch to `restclient`? | `restclient` with `useSpringBoot4=true` and `useJackson3=true` | `RestTemplate` is `@Deprecated` in Spring Framework 7.1 (Boot 4.2). `restclient` is the supported successor; only the three thin wrapper classes (`CoreApiClient`, `PartnerClient`, `TicketApiClient`) and their configuration change. |
| D-3 | Add `app/main-api` to the reactor (`app/pom.xml`)? | Yes, in Phase 0 | Otherwise the public API module is neither upgraded nor tested. Verified on 2026-11-26: with the module entry the old stack builds green (14 modules, 123 tests). |
| D-4 | Jackson: move to Jackson 3, or keep Jackson 2 through the deprecated `spring-boot-jackson2` module? | Jackson 3 | Jackson 2 auto-detection is disabled in Spring Framework 7.1 and removed in 7.2; the bridge only postpones the work. |
| D-5 | Spring Boot line: upgrade straight to the newest (4.2.0) or stop at 4.1.x? | 4.2.0 | The user asked for the newest. 4.2.0 is three days old on 2026-11-26; if a blocker shows up, fall back to 4.1.x and report it. |

## 3. Preconditions

| ID | Precondition | How to check | If it fails |
|---|---|---|---|
| P-1 | Maven can download new artifacts **without** the machine's trust-store settings (`MAVEN_ARGS`, `MAVEN_OPTS`). | `bash .claude/skills/ticket-build/scripts/build.sh --online check` resolves the plugins without a PKIX error. | **Stop.** The user resolves it; never add trust-store settings yourself. |
| P-2 | JDK 25 exists. | `"C:/java/openjdk-25.0.2/bin/java" -version` prints 25. Temurin 25 is fine as well. | Ask the user for a JDK 25 path. |
| P-3 | JDK 17 exists for Phases 0 to 3. | `C:/java/temurin-17.0.11` | Ask the user. |
| P-4 | Docker runs (Testcontainers in Phase 0 and later). | `docker info` | Ask the user to start Docker. |
| P-5 | Clean working tree on `vibe-upgrade`, local Git identity set. | `git status`, `git config --local user.email` | Stop and report. |

Then create the work branch from `vibe-upgrade` and a rollback tag:

```bash
git switch -c upgrade/boot-4.2-java-25
git tag -a pre-boot4-upgrade -m "State before the Spring Boot 4.2 / Java 25 upgrade"
```

## 4. Target versions (researched 2026-11-26)

Re-check each version with the `web-research` skill (`versions.py maven <group:artifact>`) at the start of the phase that introduces it; take a newer GA release if one exists, never a milestone or RC.

| Component | Now | Target | Notes |
|---|---|---|---|
| Java | 17 | **25** (LTS) | Boot 4.2 supports Java 17 to 27. |
| Spring Boot | 3.2.2 | **4.2.0**, via 3.5.16 | Spring Framework 7.1, Jakarta EE 11, Hibernate 7.x, Spring AMQP 4.2.0, JUnit Jupiter 6.1.3, Mockito 5.24.0 (all Boot-managed). |
| Maven | machine Maven 3.6.3, no wrapper | **Maven Wrapper 3.3.4 with Maven 3.10.2** | Maven 4 is RC only. |
| maven-compiler-plugin | parent default | 3.16.0 | `maven.compiler.release=25` |
| maven-surefire / failsafe | 2.22.2 | 3.6.1 | |
| maven-enforcer-plugin | 3.4.0 | 3.7.0 | |
| maven-jar-plugin | 3.2.2 | 3.5.1 | |
| maven-release-plugin | 2.5.3 | 3.3.1 | |
| maven-checkstyle-plugin + Checkstyle | 3.2.0 + plugin default | 3.6.0 + `com.puppycrawl.tools:checkstyle` 14.4.0 | Checkstyle 14 needs Java 21+ at build time; config migration needed. |
| JaCoCo | 0.8.10 | 0.8.16 | Java 25 support since 0.8.14. |
| pitest-maven + pitest-junit5-plugin | 1.15.0 + 1.2.1 | 1.30.2 + 1.2.3 | Java 25 and JUnit 6 support not confirmed; verify by a run (Phase 4). |
| Lombok | 1.18.30 | 1.18.48 | Java 25 support since 1.18.40. |
| openapi-generator-maven-plugin | 7.3.0 | 7.27.0 | Options `useSpringBoot4`, `useJackson3`; `useSpringBoot3` is gone. |
| jackson-databind-nullable | 0.2.6 | 0.2.13 | Targets Jackson 2; check with Jackson 3 (Phase 3). |
| springdoc-openapi-starter-webmvc-ui | 2.2.0 | 2.8.17 on Boot 3.5, **3.2.1** on Boot 4.2 | 3.x is for Boot 4. |
| asciidoctor-maven-plugin | 2.2.1 | 3.2.0 | Java 25 / JRuby not confirmed; verify with the `docs` step. |
| commons-lang3 / collections4 / validator | 3.14.0 / 4.4 / 1.8.0 | 3.22.0 / 4.6.0 / 1.11.0 | Prefer the Boot-managed version where Boot manages it. |
| mysql-connector-j | 8.3.0 | Boot-managed (26.10.0 is the newest) | Remove the explicit version. |
| Testcontainers | not used | Boot-managed (2.0.5 is the newest) | Modules `testcontainers-mysql`, `testcontainers-rabbitmq`. |
| MySQL image | `mysql:8.0.35-oracle` | `mysql:9.7.4-oracle` (D-1) | |
| RabbitMQ image | `rabbitmq:3.12.10-management-alpine` | `rabbitmq:4.4.1-management-alpine` | |
| Java runtime image (CI, future) | - | `eclipse-temurin:25-jre-noble` / `25-jre-alpine` | No application Dockerfile exists; none is added (out of scope). |
| GitHub Actions | checkout@v2, setup-java@v2 `adopt` 17 | `actions/checkout@v7`, `actions/setup-java@v6` with `distribution: temurin`, `java-version: '25'`, `cache: maven` | |

## 5. Working rules

- **Builds:** only through the `ticket-build` skill (`.claude/skills/ticket-build/SKILL.md`): the build runs in a cheaper subagent, every step starts with `clean`, and the machine's `MAVEN_ARGS` / `MAVEN_OPTS` never reach Maven. Use `--online` while new artifacts are needed, `--java-home C:/java/temurin-17.0.11` in Phases 0 to 3 and `--java-home C:/java/openjdk-25.0.2` from Phase 4. The only direct Maven call allowed is the wrapper creation in Phase 1, with the same sanitised environment.
- **Open facts:** use the `web-research` skill for every version, option name or migration detail this runbook marks "verify". Never guess an option name.
- **Commits:** one commit per step group as listed in each phase, message from the `commit-message` skill (English Conventional Commits, no co-author trailer), repository-local Git identity. Never push; the user pushes.
- **Tests:** follow the knowledge base's Java test rules (Mockito style, AssertJ or JUnit assertions as the module already uses, no `-DargLine`). Use the `review-changes-and-fix-tests` skill when a phase changes or adds tests. New integration tests are `*IT` (failsafe); unit tests are `*Test` (surefire).
- **Gates stay as they are:** never lower the JaCoCo (97%) or Pitest (97%) thresholds, never skip or `@Disabled` a test, never suppress a Checkstyle rule to get green. If a gate fails for a reason the upgrade did not cause, report it.
- **Behavior:** a failing regression test after an upgrade step means behavior changed. Restore the old behavior with configuration first (for example a Jackson or Hibernate setting), code second; never adapt the test to the new behavior without the user's decision.
- **Spec-first rule:** the upgrade changes no specified behavior; it is recorded as an ADR in Phase 7.

## 6. Phases

### Phase 0 - Safety net on the current stack (Java 17, Boot 3.2.2)

Goal: tests that fail if the upgrade changes observable behavior. They must be green **before** any version changes.

0.1 **Reactor (D-3):** add `<module>main-api</module>` to `app/pom.xml`. Build `all`. Commit `build: add main-api to the reactor`.

0.2 **R-1 HTTP contract tests** per service, with `@WebMvcTest` and `MockMvc` (services mocked with Mockito). For each endpoint assert status code, header names, and the exact JSON body (field names, `null` handling, number and date formats, `success` / `errorCode` fields):

| Service | Endpoints and cases |
|---|---|
| partner | `GET /getEvents`; `GET /getEvent/{id}` found and not found (today a 500: characterize); `POST /reserve/event/{eventId}/seat/{seatId}` success, 90001, 90002, 90010 (check which advice answers: `@Priority` ordering) |
| core-api | `POST /token/validate/{userId}` success and failure; `POST /pay` success, a `PaymentException` (status and body), missing token |
| ticket-api | `GET /partner/event/all`, `GET /partner/event/{id}`, `POST /reserve/event/@{eventId}/seat/@{seatCode}` success (with `startTime` as `ZonedDateTime`) and a `ReservationException`; invalid user (401) |
| main-api | `GET /events/all`, `GET /events/{id}/details`, `POST /reservation`; token failure (400) and an unexpected exception |

Store the expected JSON bodies as test resources (`src/test/resources/contract/<service>/<case>.json`) and compare with a strict JSON comparison (JSONAssert from `spring-boot-starter-test`). These files are the contract the later phases must keep.

0.3 **R-2 Journal message format:** a unit test that serializes a fixed `Journal` (fixed `ZonedDateTime`) with the mapper built exactly as `JournalConfiguration` builds it, and compares with a stored JSON; a second test that `QueueListener` reads that stored JSON back. This pins the Jackson date format across Jackson 3.

0.4 **R-3 Generated client compatibility:** for each wrapper (`CoreApiClient`, `PartnerClient`, `TicketApiClient`), a test against WireMock (or `MockRestServiceServer` while the clients use `RestTemplate`) that serves the R-1 JSON files and asserts the mapped DTO fields, including dates, enums and `null` values. Keep the test independent of the HTTP library (WireMock is), so it survives D-2.

0.5 **R-4 Persistence ITs** with Testcontainers MySQL. The Testcontainers version that Boot 3.2.2 manages may be too old for the local Docker Engine 29 (it raised the minimum Docker API version); if the containers do not start, import the newest Testcontainers 1.x BOM in Phase 0 (verify the first compatible version) and move to the Boot-managed 2.x in Phase 3. Start with today's image `mysql:8.0.35-oracle`, schema and seed from `tools/database/*.sql`, `spring.jpa.hibernate.ddl-auto=validate`: one IT per module with JPA (partner, core-api, ticket-api, journal-api) that calls every repository method and every custom query once, saves and reloads one entity with `ZonedDateTime` and (journal) `@Lob` content, and asserts the round trip. Use fixed dates, never "now".

0.6 **R-5 Application context ITs:** replace the empty-context ITs (`@SpringBootTest(classes = <X>IT.class)`) with real ones: `@SpringBootTest(classes = <App>Application.class)` plus Testcontainers MySQL and RabbitMQ (`@ServiceConnection`); assert that the context starts and that the expected beans exist (controllers, generated API clients, journal service). Keep the partner `EventQueryControllerIT` but make it run (remove `@Disabled` only if it passes unchanged; otherwise report).

0.7 **R-6 Journal round trip IT:** RabbitMQ container loaded with `tools/rabbit_mq/definitions.json`; send through `ExternalJournalService`, consume with the journal-api listener, assert the `JOURNAL` row.

0.8 Build `all` and `it` on Java 17; run Pitest once (`build.sh unit -- org.pitest:pitest-maven:mutationCoverage`) to record the baseline score. Commit `test: add regression safety net before the spring boot 4 upgrade` (split by service if large). Tag `regression-baseline`.

Exit: `all` green, R-1 to R-6 green, baseline numbers (test count, coverage, mutation score) written in the phase report.

### Phase 1 - Build tooling (Java 17, Boot 3.2.2)

1.1 **Maven Wrapper:** from the repository root, with the sanitised environment:
```bash
env -u MAVEN_ARGS -u MAVEN_OPTS MAVEN_SKIP_RC=true mvn -N wrapper:wrapper -Dmaven=3.10.2
```
Commit `mvnw`, `mvnw.cmd` and `.mvn/wrapper/maven-wrapper.properties`. `build.sh` uses `./mvnw` automatically from now on. Keep `.mvn/maven.config` unchanged.

1.2 **Plugins** to the versions of section 4, except Checkstyle 14 (needs Java 21, Phase 4): surefire, failsafe, enforcer, jar, release, compiler (explicit 3.16.0), JaCoCo 0.8.16, Pitest 1.30.2 with pitest-junit5-plugin 1.2.3, asciidoctor 3.2.0, Lombok 1.18.48 (dependency and `annotationProcessorPaths`).

1.3 **Remove hand-pinned versions that the Boot BOM manages:** `spring-tx 6.1.3` (three client POMs), `spring-boot-starter-amqp 3.1.2` (journal), `jackson-datatype-jsr310 2.16.1`, `junit-platform-launcher 1.10.2`, `mysql-connector-j 8.3.0`, `${spring.boot.version}` and `${spring-amqp.version}` on starters (the parent manages them). Remove the now unused properties. The Enforcer `dependencyConvergence` rule must stay and pass.

Build `all`, compare with the Phase 0 baseline. Commit `build: update maven wrapper, plugins and managed versions`.

### Phase 2 - Spring Boot 3.5.16 (Java 17)

The intermediate step shows the deprecations that Boot 4 removes.

2.1 Parent to 3.5.16; springdoc to 2.8.17; openapi-generator to 7.27.0 with the Boot 3 options it still supports (verify the option names for Boot 3 in 7.27 with `web-research`; if the Boot 3 mode is gone, keep 7.3.0 until Phase 3).
2.2 Build with `-- -Dmaven.compiler.showDeprecation=true -Dmaven.compiler.showWarnings=true` once and fix every deprecation warning in our code (not in generated code): `@MockBean` / `@SpyBean` to `@MockitoBean` / `@MockitoSpyBean`, and anything else reported.
2.3 Add `spring-boot-properties-migrator` (runtime scope) to each application temporarily; start each application context through the R-5 ITs and fix every reported property. Remove the migrator in the same commit.

Build `all` and `it`. Commit `build: upgrade to spring boot 3.5`.

### Phase 3 - Spring Boot 4.2.0 (Java 17)

Read the official Boot 4.0 migration guide and the 4.1 and 4.2 release notes (section 11) before editing; check every item below against them with `web-research` where marked "verify".

3.1 **Parent and starters:** parent 4.2.0. `spring-boot-starter-web` to `spring-boot-starter-webmvc`. AMQP: in 4.2 `spring-boot-starter-amqp` means generic AMQP 1.0; the RabbitMQ (AMQP 0.9.1) users need `spring-boot-starter-rabbitmq` (verify the artifactId). Test starters per technology (`spring-boot-starter-webmvc-test`, `spring-boot-starter-data-jpa-test`, the RabbitMQ test starter; verify the names) next to `spring-boot-starter-test`. springdoc 3.2.1.

3.2 **Jackson 3 (D-4):** in `ExternalJournalService`, the three `JournalConfiguration` classes, `JournalConsumerApplication` and `QueueListener`: `com.fasterxml.jackson.databind` to `tools.jackson.databind`; build the mapper with `JsonMapper.builder()` instead of `new ObjectMapper()...findAndRegisterModules()`; `java.time` support is built into Jackson 3 (verify), the date-as-timestamp switch moved (verify the Jackson 3 name); Jackson 3 exceptions are unchecked (`JacksonException`), so adjust the `catch` blocks without widening them. `jackson-annotations` keeps the `com.fasterxml.jackson.annotation` package. R-2 must stay green unchanged.

3.3 **Generated clients (D-2):** openapi-generator 7.27.0 with `useSpringBoot4=true`, `useJackson3=true`, `useJakartaEe=true`, `library=restclient` (or `resttemplate` if D-2 says so). Remove `useSpringBoot3`. Check whether the generated code still needs `jackson-databind-nullable` with Jackson 3 (verify; option `openApiNullable=false` if it is not needed). Adapt the wrapper classes and their `@Configuration` (base path, timeout) to the generated `ApiClient`; keep the bean names and the public methods of the wrappers. R-3 must stay green unchanged.

3.4 **Tests:** `TestRestTemplate` is no longer provided by `@SpringBootTest` and is deprecated in 4.2: move the affected IT to `MockMvc` or `RestTestClient` (`@AutoConfigureRestTestClient`). `@AutoConfigureWebTestClient` in the partner IT: replace it (verify its availability). JUnit 6 and Mockito 5.24 come from the BOM.

3.5 **Persistence (Hibernate 7):** run R-4. If `ZonedDateTime`, `@Lob` or enum mapping changed, restore the old storage with configuration (for example `spring.jpa.properties.hibernate.timezone.default_storage`; verify the property) and record why in the commit body. `PhysicalNamingStrategyStandardImpl` must still map the upper-case names.

3.6 **Web layer:** run R-1. If the exception-handler order changed (the advices use `jakarta.annotation.Priority`), restore it with `@Order` and the same numbers. Keep `ResponseEntityExceptionHandler` overrides compiling with the Framework 7 signatures.

3.7 **AMQP:** run R-6. Retry customizers changed in Boot 4; this project uses none, check that nothing is configured.

Build `all` and `it`. Commit per area if the diff is large (`build:` for POMs, `refactor:` for forced code changes, `test:` for test migrations).

### Phase 4 - Java 25

4.1 `repo.java.version` to 25 and `maven.compiler.release` = 25 (replace `maven.compiler.source` / `target`). Build with `--java-home C:/java/openjdk-25.0.2`.
4.2 Lombok through `annotationProcessorPaths`; if annotation processing is skipped on JDK 25, add `-proc:full` to the compiler arguments (verify).
4.3 Checkstyle: plugin 3.6.0 with the `com.puppycrawl.tools:checkstyle:14.4.0` plugin dependency. Run `check`; fix every "unable to instantiate" or "unknown property" error in `checkstyle.xml` by replacing the removed module or property (for example `JavadocStyle` was removed in 13.9.0). Keep the rule set's intent; never delete a rule to get green.
4.4 Run `all`, `it`, `docs` (asciidoctor on Java 25) and Pitest. Compare coverage and mutation score with the Phase 0 baseline; report any drop.

Commit `build: move to java 25`.

### Phase 5 - Infrastructure images

5.1 `tools/database/Dockerfile`: `FROM mysql:9.7.4-oracle` (D-1); replace the deprecated `MAINTAINER` with a `LABEL` without employer names. `init.sql`: `SET NAMES utf8mb4`. Check the scripts against MySQL 9.x (for example removed `mysql_native_password`, reserved words; verify).
5.2 `tools/docker-compose.yml`: remove the obsolete top-level `version`; `rabbitmq:4.4.1-management-alpine`; replace `deploy.restart_policy` with `restart: on-failure`.
5.3 `tools/rabbit_mq/rabbit.conf`: `management.load_definitions` is deprecated, use the core `load_definitions` key. Check `definitions.json` against RabbitMQ 4.x (classic mirrored queues were removed in 4.0; the project has none; verify the user and topic permissions still load).
5.4 Testcontainers images in the ITs: the same tags as the compose file, defined once (one constant class in the test sources of each module, or a test property).
5.5 **Manual smoke test** on Java 25: `docker compose up` in `tools/`, start the five applications, run the main flows of `tools/ticket_service_requests.postman_collection_v2_1.json` (event list, event details, a reservation attempt), check that a `JOURNAL` row appears. Note the outcome per flow in the phase report; the stale seed data makes a successful purchase impossible (known defect), the error codes must be the same as before the upgrade.

Commit `build: update mysql and rabbitmq images`.

### Phase 6 - CI

`.github/workflows/master.yml`: `actions/checkout@v7`, `actions/setup-java@v6` with `distribution: temurin`, `java-version: '25'`, `cache: maven`; every job calls `./mvnw -B`; the integration-test job needs Docker (GitHub-hosted Ubuntu runners have it). Commit `ci: build on java 25 with the maven wrapper`. The workflow can only be verified after the user pushes; say so in the report.

### Phase 7 - Documentation and decision record

7.1 README: Java 25, Maven Wrapper commands, the `ticket-build` skill, Docker requirement of the ITs.
7.2 `docs/documentation/ticket_service_documentation.adoc`: technology versions.
7.3 `knowledge/environment/local-toolchain.md`: JDK 25 path, Maven Wrapper, Docker; remove statements that no longer hold.
7.4 ADR in `specs/adr/` (template in `specs/adr/README.md`): "Upgrade to Spring Boot 4.2 and Java 25", one-way door, with the decisions D-1 to D-5, the rollback path (tag `pre-boot4-upgrade`) and the residual risks.
7.5 Lessons learned of the upgrade in `knowledge/lessons/` (problems met, settings that restored old behavior).

Commit `docs: document the spring boot 4.2 and java 25 upgrade`.

## 7. Stop conditions

Stop, report and wait for the user when:

- a download fails (PKIX, missing artifact): environment problem, P-1;
- a regression test (R-1 to R-6) fails and configuration cannot restore the old behavior;
- a gate (JaCoCo, Pitest, Checkstyle, Enforcer) fails and the only way to green is lowering or removing it;
- a decision of section 2 turns out wrong (for example `restclient` cannot keep the wrapper API);
- a tool in section 4 does not support Java 25 or Boot 4.2 and no newer GA release exists.

## 8. Rollback

Each phase is a separate set of commits on `upgrade/boot-4.2-java-25`; `vibe-upgrade` is untouched until the user merges. Roll back one phase with `git revert` of its commits, or the whole upgrade by deleting the branch; the tag `pre-boot4-upgrade` marks the start. Docker images: the old tags stay in the Git history of `tools/`.

## 9. Phase report (to the user, in Hungarian)

- Phase and steps done, commits (hash, subject).
- Build result per `ticket-build` step: tests executed, failures, skipped; coverage and mutation score compared with the Phase 0 baseline.
- Behavior differences found by R-1 to R-6 and how they were restored.
- Open items, decisions needed, anything not verified (for example CI before a push).

## 10. Definition of done

- [ ] `ticket-build all` and `it` green on Java 25, Pitest at or above 97%, no lowered gate.
- [ ] R-1 to R-6 green, contract JSON files unchanged since Phase 0 (or changed only with a user decision).
- [ ] No version pinned by hand where the Boot BOM manages it; Enforcer convergence passes.
- [ ] `./mvnw` present; no `useSpringBoot3`, no `com.fasterxml.jackson.databind` import in our code, no `@MockBean`.
- [ ] Compose stack on the new images starts and the smoke test matches the pre-upgrade error codes.
- [ ] CI workflow updated (verified after push).
- [ ] README, AsciiDoc, toolchain note, ADR and lessons updated.

## 11. Sources (checked 2026-11-26)

- Spring Boot versions and support: endoflife.date `spring-boot` (4.2.0 released 2026-11-20); Maven Central metadata via `versions.py`.
- Spring Boot 4.0 migration guide: https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide
- Spring Boot 4.1 release notes: https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.1-Release-Notes
- Spring Boot 4.2 release notes: https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.2-Release-Notes
- Spring Boot system requirements (Java 17 to 27, Maven 3.6.3+): https://docs.spring.io/spring-boot/system-requirements.html
- Spring Framework 7.0 release notes: https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-7.0-Release-Notes
- Hibernate ORM 7.0 migration guide: https://docs.hibernate.org/orm/7.0/migration-guide/
- springdoc-openapi releases (3.x for Boot 4): https://github.com/springdoc/springdoc-openapi/releases
- openapi-generator java generator options: https://github.com/openapitools/openapi-generator/blob/master/docs/generators/java.md
- Lombok changelog (JDK 25 in 1.18.40): https://projectlombok.org/changelog
- JaCoCo changes (Java 25 in 0.8.14): https://www.jacoco.org/jacoco/trunk/doc/changes.html
- Checkstyle release notes and Java requirement: https://checkstyle.org/release-notes.html, https://checkstyle.org/index.html
- pitest-junit5-plugin: https://github.com/pitest/pitest-junit5-plugin
- Maven download and wrapper: https://maven.apache.org/download.cgi, https://maven.apache.org/wrapper/
- maven-compiler-plugin: https://maven.apache.org/plugins/maven-compiler-plugin/
- Docker images: https://hub.docker.com/_/mysql, https://hub.docker.com/_/rabbitmq, https://hub.docker.com/_/eclipse-temurin
- RabbitMQ definitions import and quorum queues: https://www.rabbitmq.com/docs/management#load-definitions, https://www.rabbitmq.com/docs/quorum-queues
- GitHub Actions: https://github.com/actions/checkout, https://github.com/actions/setup-java
- Compose file `version`: https://docs.docker.com/reference/compose-file/version-and-name/
