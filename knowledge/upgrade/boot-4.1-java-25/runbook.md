---
title: Runbook - upgrade to Spring Boot 4.1 and Java 25
date: 2026-11-26
status: decided
source: repository analysis, web research and product-owner decisions of 2026-11-26 (sources in section 11)
---

# Runbook: upgrade ticket-service to Spring Boot 4.1 and Java 25

Step-by-step instructions for the agent that performs the upgrade. Read the whole runbook before the first step. Execute one phase at a time, and stop at the end of each phase with a report (section 9).

## 1. Goal and scope

**Goal:** every module builds, tests and runs on Java 25 and the newest Spring Boot 4.1.x, with the newest plugins, libraries and Docker images, and with unchanged external behavior.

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

## 2. Decisions (decided by the product owner on 2026-11-26)

| ID | Question | Decision | Consequence |
|---|---|---|---|
| D-1 | MySQL image | **`mysql:9.7.4-oracle`** (LTS line 9.7, supported until 2031) | Phase 5 and the Testcontainers images. |
| D-2 | Generated HTTP clients | **`restclient`**, with `useSpringBoot4=true` and `useJackson3=true` | `RestTemplate` deprecation is documented in Spring Framework 7.0. Only the three thin wrapper classes (`CoreApiClient`, `PartnerClient`, `TicketApiClient`) and their configuration change. |
| D-3 | `app/main-api` in the reactor | **yes**, in Phase 0 | Verified on 2026-11-26 on the old stack: 14 modules, 123 tests, green. |
| D-4 | Jackson | **Jackson 3** | No `spring-boot-jackson2` bridge. |
| D-5 | Spring Boot line | **the newest 4.1.x** (4.1.3 on 2026-11-26), not 4.2 | Re-check the newest 4.1.x patch at the start of Phase 3; never move to 4.2 in this upgrade. |

If one of these decisions turns out to be impossible, stop and report (section 7); do not choose an alternative yourself.

## 3. Preconditions

| ID | Precondition | How to check | If it fails |
|---|---|---|---|
| P-1 | Maven downloads new artifacts without the machine's `MAVEN_ARGS` / `MAVEN_OPTS`. The `ticket-build` script with `--online` sets `MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT` for its own run only (the operating system's certificate store; no trust-store file, no password). | `bash .claude/skills/ticket-build/scripts/build.sh --online check` ends with `== check: OK` and the log has no PKIX error. Verified on 2026-11-26 with JDK 17 and JDK 25. | **Stop.** Never add other trust-store settings. |
| P-2 | JDK 25 exists. | `C:/java/openjdk-25.0.2` (verified 2026-11-26: 25.0.2). | Ask the user. |
| P-3 | JDK 17 exists for Phases 0 to 3. | `C:/java/temurin-17.0.11` | Ask the user. |
| P-4 | Docker runs (Testcontainers from Phase 0). | `docker info` (Docker Engine 29.9.2 on 2026-11-26) | Ask the user to start Docker. |
| P-5 | Clean working tree on `vibe-upgrade`, local Git identity set. | `git status`, `git config --local user.email` | Stop and report. |

Then create the work branch from `vibe-upgrade` and a rollback tag:

```bash
git switch -c upgrade/boot-4.1-java-25
git tag -a pre-boot4-upgrade -m "State before the Spring Boot 4.1 / Java 25 upgrade"
```

## 4. Target versions (researched 2026-11-26)

Re-check each version with the `web-research` skill (`versions.py maven <group:artifact>`) at the start of the phase that introduces it; take a newer GA release if one exists (for Spring Boot: only within 4.1.x), never a milestone or RC.

| Component | Now | Target | Notes |
|---|---|---|---|
| Java | 17 | **25** (LTS) | Boot 4.x supports Java 17 and newer; verify the 4.1 system requirements list Java 25. |
| Spring Boot | 3.2.2 | **4.1.3**, via 3.5.16 | Boot-managed: Spring Framework 7.x, Jakarta EE 11, Hibernate 7.4, Spring AMQP 4.1.0, Mockito 5.23.0, JUnit Jupiter 6.x (verify the exact versions in the 4.1.3 BOM). |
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
| springdoc-openapi-starter-webmvc-ui | 2.2.0 | 2.8.17 on Boot 3.5, **3.1.1** on Boot 4.1 | 3.1.x targets Boot 4.1; 3.2.x targets 4.2 (do not use). |
| asciidoctor-maven-plugin | 2.2.1 | 3.2.0 | Java 25 / JRuby not confirmed; verify with the `docs` step. |
| commons-lang3 / collections4 / validator | 3.14.0 / 4.4 / 1.8.0 | 3.22.0 / 4.6.0 / 1.11.0 | Prefer the Boot-managed version where Boot manages it. |
| mysql-connector-j | 8.3.0 | Boot-managed | Remove the explicit version. |
| Testcontainers | not used | Boot-managed in Phase 3 (2.0.5 is the newest) | Modules `testcontainers-mysql`, `testcontainers-rabbitmq`. |
| MySQL image | `mysql:8.0.35-oracle` | `mysql:9.7.4-oracle` (D-1) | |
| RabbitMQ image | `rabbitmq:3.12.10-management-alpine` | `rabbitmq:4.4.1-management-alpine` | |
| Java runtime image (CI, future) | - | `eclipse-temurin:25-jre-noble` / `25-jre-alpine` | No application Dockerfile exists; none is added (out of scope). |
| GitHub Actions | checkout@v2, setup-java@v2 `adopt` 17 | `actions/checkout@v7`, `actions/setup-java@v6` with `distribution: temurin`, `java-version: '25'`, `cache: maven` | |

## 5. Working rules

- **Builds:** only through the `ticket-build` skill (`.claude/skills/ticket-build/SKILL.md`): the build runs in a cheaper subagent, every step starts with `clean`, and the machine's `MAVEN_ARGS` / `MAVEN_OPTS` never reach Maven. Use `--online` while new artifacts are needed (it sets the Windows certificate store for that run only), `--java-home C:/java/temurin-17.0.11` in Phases 0 to 3 and `--java-home C:/java/openjdk-25.0.2` from Phase 4. The only direct Maven call allowed is the wrapper creation in Phase 1, with the same environment the script builds.
- **Open facts:** use the `web-research` skill for every version, option name or migration detail this runbook marks "verify". Never guess an option name.
- **Commits:** one commit per step group as listed in each phase, message from the `commit-message` skill (English Conventional Commits, no co-author trailer), repository-local Git identity. Never push; the user pushes.
- **Tests:** follow the knowledge base's Java test rules (Mockito style, the assertion library the module already uses, no `-DargLine`). Use the `review-changes-and-fix-tests` skill when a phase changes or adds tests. New integration tests are `*IT` (failsafe); unit tests are `*Test` (surefire).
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

0.4 **R-3 Generated client compatibility:** for each wrapper (`CoreApiClient`, `PartnerClient`, `TicketApiClient`), a test against WireMock that serves the R-1 JSON files and asserts the mapped DTO fields, including dates, enums and `null` values. WireMock is independent of the HTTP library, so the test survives the move to `restclient` (D-2).

0.5 **R-4 Persistence ITs** with Testcontainers MySQL. The Testcontainers version that Boot 3.2.2 manages may be too old for the local Docker Engine 29 (it raised the minimum Docker API version); if the containers do not start, import the newest Testcontainers 1.x BOM in Phase 0 (verify the first compatible version) and move to the Boot-managed 2.x in Phase 3. Start with today's image `mysql:8.0.35-oracle`, schema and seed from `tools/database/*.sql`, `spring.jpa.hibernate.ddl-auto=validate`: one IT per module with JPA (partner, core-api, ticket-api, journal-api) that calls every repository method and every custom query once, saves and reloads one entity with `ZonedDateTime` and (journal) `@Lob` content, and asserts the round trip. Use fixed dates, never "now".

0.6 **R-5 Application context ITs:** replace the empty-context ITs (`@SpringBootTest(classes = <X>IT.class)`) with real ones: `@SpringBootTest(classes = <App>Application.class)` plus Testcontainers MySQL and RabbitMQ (`@ServiceConnection`); assert that the context starts and that the expected beans exist (controllers, generated API clients, journal service). Keep the partner `EventQueryControllerIT` but make it run (remove `@Disabled` only if it passes unchanged; otherwise report).

0.7 **R-6 Journal round trip IT:** RabbitMQ container loaded with `tools/rabbit_mq/definitions.json`; send through `ExternalJournalService`, consume with the journal-api listener, assert the `JOURNAL` row.

0.8 Build `all` and `it` on Java 17; run Pitest once (`build.sh all -- org.pitest:pitest-maven:mutationCoverage`; not with `unit`, see `CLAUDE.md`) to record the baseline score. Commit `test: add regression safety net before the spring boot 4 upgrade` (split by service if large). Tag `regression-baseline`.

Exit: `all` green, R-1 to R-6 green, baseline numbers (test count, coverage, mutation score) written in the phase report.

**Outcome of Phase 0 (2026-11-26), binding for the later phases**

- Baseline on Java 17 / Boot 3.2.2: 159 unit tests and 22 ITs (1 skipped: the partner `EventQueryControllerIT` cannot start without a datasource and stays `@Disabled`); Pitest: core-api 62/64, partner 28/29, every other module 100%.
- Testcontainers is already 2.0.5 (`testcontainers.version` in the root POM): no 1.x release works with Docker Engine 29. Step 3.8 only removes the version override once the Boot BOM manages 2.x.
- The Testcontainers copy API (`withCopyFileToContainer`, `copyFileToContainer`) puts no file into the containers on this host. The IT base classes copy the SQL scripts and the RabbitMQ definitions with base64 through `exec`, then run `init.sql` and `rabbitmqctl import_definitions`. Keep that mechanism; in Phase 5 change only the image tags in the base classes (five places: one per module).
- `ddl-auto=validate` is not usable: the `INT` ID columns do not match the `Long` IDs. The persistence ITs check round trips instead.
- The IT JVM time zone is pinned to `Europe/Budapest`, the same as the database container.
- Known defects pinned by the tests (do not fix during the upgrade): see the `// characterizes current behavior` comments; among them the one-hour shift of the seeded event times, the payment currency stored as an ordinal and unreadable on reload, `PAYMENT.CARD_ID` holding the `BANK_CARD` primary key, and the unhandled payment error when the transaction id is missing.
- Builds with sockets (WireMock, Testcontainers) need the non-ASCII temp-directory guard of `build.sh` on this machine; `List.getFirst()` is not available before Phase 4 (Java 17).

### Phase 1 - Build tooling (Java 17, Boot 3.2.2)

1.1 **Maven Wrapper:** from the repository root, in the environment the build script uses (machine variables removed, Windows certificate store for the download):
```bash
env -u MAVEN_ARGS MAVEN_SKIP_RC=true MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT \
    mvn -N wrapper:wrapper -Dmaven=3.10.2
```
Commit `mvnw`, `mvnw.cmd` and `.mvn/wrapper/maven-wrapper.properties`. `build.sh` uses `./mvnw` automatically from now on. Keep `.mvn/maven.config` unchanged. The wrapper downloads Maven 3.10.2 on first use; if that download fails on TLS, stop and report (P-1).

1.2 **Plugins** to the versions of section 4, except Checkstyle 14 (needs Java 21, Phase 4): surefire, failsafe, enforcer, jar, release, compiler (explicit 3.16.0), JaCoCo 0.8.16, Pitest 1.30.2 with pitest-junit5-plugin 1.2.3, asciidoctor 3.2.0, Lombok 1.18.48 (dependency and `annotationProcessorPaths`).

1.3 **Remove hand-pinned versions that the Boot BOM manages:** `spring-tx 6.1.3` (three client POMs), `spring-boot-starter-amqp 3.1.2` (journal), `jackson-datatype-jsr310 2.16.1`, `junit-platform-launcher 1.10.2`, `mysql-connector-j 8.3.0`, `${spring.boot.version}` and `${spring-amqp.version}` on starters (the parent manages them). Remove the now unused properties. The Enforcer `dependencyConvergence` rule must stay and pass.

Build `all`, compare with the Phase 0 baseline. Commit `build: update maven wrapper, plugins and managed versions`.

### Phase 2 - Spring Boot 3.5.16 (Java 17)

The intermediate step shows the deprecations that Boot 4 removes.

2.1 Parent to 3.5.16; springdoc to 2.8.17; openapi-generator to 7.27.0 with `useSpringBoot4=false` for now (verify that 7.27 still generates Spring 6 code in that mode; if not, keep 7.3.0 until Phase 3).
2.2 Build with `-- -Dmaven.compiler.showDeprecation=true -Dmaven.compiler.showWarnings=true` once and fix every deprecation warning in our code (not in generated code): `@MockBean` / `@SpyBean` to `@MockitoBean` / `@MockitoSpyBean`, and anything else reported.
2.3 Add `spring-boot-properties-migrator` (runtime scope) to each application temporarily; start each application context through the R-5 ITs and fix every reported property. Remove the migrator in the same commit.

Build `all` and `it`. Commit `build: upgrade to spring boot 3.5`.

### Phase 3 - Spring Boot 4.1.x (Java 17)

Read the official Boot 4.0 migration guide and the 4.1 release notes (section 11) before editing; check every item below against them with `web-research` where marked "verify".

3.1 **Parent and starters:** parent to the newest 4.1.x (4.1.3 on 2026-11-26). `spring-boot-starter-web` to `spring-boot-starter-webmvc`. RabbitMQ keeps `spring-boot-starter-amqp` in 4.1 (`spring-boot-starter-rabbitmq` exists only from 4.2.0; checked on Maven Central 2026-11-26). Test starters per technology next to `spring-boot-starter-test`: `spring-boot-starter-webmvc-test`, `spring-boot-starter-data-jpa-test`, `spring-boot-starter-amqp-test` (all exist for 4.1.3). springdoc 3.1.1.

3.2 **Jackson 3 (D-4):** in `ExternalJournalService`, the three `JournalConfiguration` classes, `JournalConsumerApplication` and `QueueListener`: `com.fasterxml.jackson.databind` to `tools.jackson.databind`; build the mapper with `JsonMapper.builder()` instead of `new ObjectMapper()...findAndRegisterModules()`; `java.time` support is built into Jackson 3 (verify), the date-as-timestamp switch moved (verify the Jackson 3 name); Jackson 3 exceptions are unchecked (`JacksonException`), so adjust the `catch` blocks without widening them. `jackson-annotations` keeps the `com.fasterxml.jackson.annotation` package. R-2 must stay green unchanged.

3.3 **Generated clients (D-2):** openapi-generator 7.27.0 with `library=restclient`, `useSpringBoot4=true`, `useJackson3=true`, `useJakartaEe=true`; remove `useSpringBoot3`. Check whether the generated code still needs `jackson-databind-nullable` with Jackson 3 (verify; option `openApiNullable=false` if it is not needed). Adapt the wrapper classes and their `@Configuration` (base path, timeout) to the generated `ApiClient`; keep the bean names and the public methods of the wrappers. R-3 must stay green unchanged.

3.4 **Tests:** since Boot 4.0, `@SpringBootTest` no longer provides `TestRestTemplate`: move the affected IT to `MockMvc`, or add `@AutoConfigureTestRestTemplate` with the test-scope `spring-boot-resttestclient` (verify for 4.1). `@AutoConfigureWebTestClient` in the partner IT: replace it (verify its availability). JUnit and Mockito come from the BOM.

3.5 **Persistence (Hibernate 7.4):** run R-4. If `ZonedDateTime`, `@Lob` or enum mapping changed, restore the old storage with configuration (for example `spring.jpa.properties.hibernate.timezone.default_storage`; verify the property) and record why in the commit body. `PhysicalNamingStrategyStandardImpl` must still map the upper-case names.

3.6 **Web layer:** run R-1. If the exception-handler order changed (the advices use `jakarta.annotation.Priority`), restore it with `@Order` and the same numbers. Keep `ResponseEntityExceptionHandler` overrides compiling with the Framework 7 signatures.

3.7 **AMQP (Spring AMQP 4.1):** run R-6. Retry customizers changed in Boot 4; this project uses none, check that nothing is configured.

3.8 **Testcontainers:** switch to the Boot-managed 2.x modules (`testcontainers-mysql`, `testcontainers-rabbitmq`; verify the artifact names in the 4.1.3 BOM).

Build `all` and `it`. Commit per area if the diff is large (`build:` for POMs, `refactor:` for forced code changes, `test:` for test migrations).

**Outcome of Phase 3 (2026-11-26):** Spring Boot 4.1.3 green (159 unit tests, 23 ITs, 2 skipped), contract files unchanged. The regression tests caught three behavior changes, each restored by configuration:

- Jackson 3 sorts properties alphabetically: the journal producers disable `MapperFeature.SORT_PROPERTIES_ALPHABETICALLY`, so the message bytes stay as before.
- Jackson 3 no longer uses the package-private constructor that Lombok `@Builder` generates: the journal consumer's mapper sets the creator visibility to `ANY`. Without it no journal entry was stored.
- The generated `restclient` clients default to the JDK `HttpClient`, which attempts an HTTP/2 upgrade on plain HTTP and lost the POST body: the client configurations use `SimpleClientHttpRequestFactory` (HTTP/1.1, as `RestTemplate` before).

The `*-api.timeout` settings were removed: they only set the pause between retries of the old `RestTemplate` client, and retries were off, so they never had an effect. Boot 4.1.3 manages Testcontainers 2.0.5 and Lombok 1.18.48; both overrides were removed. `jackson-databind-nullable` is no longer used (`openApiNullable=false`).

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

**Outcome of Phase 5 (2026-11-27):** the MySQL 9.7 `mysql` client no longer runs client commands such as `source` in batch mode (`--commands` defaults to off). `init.sql` therefore creates only the databases and users; the compose file mounts the four schema scripts into `docker-entrypoint-initdb.d` in a fixed order, and the IT base classes run the same files in the same order. Each schema script now starts with `SET NAMES utf8mb4`, which `init.sql` used to provide for the sourced scripts. Smoke test on Java 25 with the compose stack: event list and details 200, invalid token 400 `Wrong credentials [10051]`, reservation of a started event 400 `Error` through main-api and `20011` from ticket-api (known defects), journal rows written by core-api and main-api.

### Phase 6 - CI

`.github/workflows/master.yml`: `actions/checkout@v7`, `actions/setup-java@v6` with `distribution: temurin`, `java-version: '25'`, `cache: maven`; every job calls `./mvnw -B`; the integration-test job keeps `-Pno-docker` (product-owner decision of 2026-11-26: the Testcontainers ITs, tagged `testcontainers`, do not run on GitHub; they run locally through `ticket-build`). Commit `ci: build on java 25 with the maven wrapper`. The workflow can only be verified after the user pushes; say so in the report.

### Phase 7 - Documentation and decision record

7.1 README: Java 25, Maven Wrapper commands, the `ticket-build` skill, Docker requirement of the ITs.
7.2 `docs/documentation/ticket_service_documentation.adoc`: technology versions.
7.3 `knowledge/environment/local-toolchain.md`: JDK 25 path, Maven Wrapper, Docker, the `--online` certificate-store mechanism; remove statements that no longer hold.
7.4 ADR in `specs/adr/` (template in `specs/adr/README.md`): "Upgrade to Spring Boot 4.1 and Java 25", one-way door, with the decisions D-1 to D-5, the rollback path (tag `pre-boot4-upgrade`) and the residual risks.
7.5 Lessons learned of the upgrade in `knowledge/lessons/` (problems met, settings that restored old behavior).

Commit `docs: document the spring boot 4.1 and java 25 upgrade`.

## 7. Stop conditions

Stop, report and wait for the user when:

- a download fails (PKIX, missing artifact): environment problem, P-1;
- a regression test (R-1 to R-6) fails and configuration cannot restore the old behavior;
- a gate (JaCoCo, Pitest, Checkstyle, Enforcer) fails and the only way to green is lowering or removing it;
- a decision of section 2 cannot be carried out (for example `restclient` cannot keep the wrapper API);
- a tool in section 4 does not support Java 25 or Boot 4.1 and no newer GA release exists.

## 8. Rollback

Each phase is a separate set of commits on `upgrade/boot-4.1-java-25`; `vibe-upgrade` is untouched until the user merges. Roll back one phase with `git revert` of its commits, or the whole upgrade by deleting the branch; the tag `pre-boot4-upgrade` marks the start. Docker images: the old tags stay in the Git history of `tools/`.

## 9. Phase report (to the user, in Hungarian)

- Phase and steps done, commits (hash, subject).
- Build result per `ticket-build` step: tests executed, failures, skipped; coverage and mutation score compared with the Phase 0 baseline.
- Behavior differences found by R-1 to R-6 and how they were restored.
- Open items, decisions needed, anything not verified (for example CI before a push).

## 10. Definition of done

- [ ] `ticket-build all` and `it` green on Java 25, Pitest at or above 97%, no lowered gate.
- [ ] Spring Boot on the newest 4.1.x patch.
- [ ] R-1 to R-6 green, contract JSON files unchanged since Phase 0 (or changed only with a user decision).
- [ ] No version pinned by hand where the Boot BOM manages it; Enforcer convergence passes.
- [ ] `./mvnw` present; no `useSpringBoot3`, no `com.fasterxml.jackson.databind` import in our code, no `@MockBean`.
- [ ] Compose stack on the new images starts and the smoke test matches the pre-upgrade error codes.
- [ ] CI workflow updated (verified after push).
- [ ] README, AsciiDoc, toolchain note, ADR and lessons updated.

## 11. Sources (checked 2026-11-26)

- Spring Boot versions and support: endoflife.date `spring-boot` (4.1.3 newest 4.1.x); Maven Central metadata via `versions.py` (starter artifact names for 4.1.3).
- Spring Boot 4.0 migration guide: https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide
- Spring Boot 4.1 release notes: https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.1-Release-Notes
- Spring Boot system requirements: https://docs.spring.io/spring-boot/system-requirements.html
- Spring Framework 7.0 release notes: https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-7.0-Release-Notes
- Hibernate ORM 7.0 migration guide: https://docs.hibernate.org/orm/7.0/migration-guide/
- springdoc-openapi releases (3.1.x for Boot 4.1): https://github.com/springdoc/springdoc-openapi/releases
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
