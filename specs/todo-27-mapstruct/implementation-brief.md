# T-27 implementation brief for a coding agent

- Date: 2026-12-07
- Source: [TODO.md T-27](../../TODO.md) (minor)
- Branch: `feature/todo-23-27-28-29` (already exists; do not create another one)
- Audience: a coding agent that introduces MapStruct and moves the listed structural mappings to mappers, without Pitest.
- Door: two-way. Mappers are internal; no API, database or message contract changes. A revert of the commits restores the handwritten code.

This brief is both the plan and the work order. When the code disagrees with a statement here (a line number, a field, a type), check it, and stop and ask if the difference changes what you would do.

## 1. Read before you start

1. [CLAUDE.md](../../CLAUDE.md) of the repository: build rules, quality gates, contract-file rule, language rules.
2. [.claude/skills/ticket-build/SKILL.md](../../.claude/skills/ticket-build/SKILL.md): the only way to run Maven.
3. [knowledge/environment/local-toolchain.md](../../knowledge/environment/local-toolchain.md): JDK and local repository.
4. Knowledge base rules (read the rules, not the `projects/` folder of the knowledge base):
   - `C:/tools/agents/java/basics.md`: BAS-COMMON-004 (mapping boundaries; MapStruct for repetitive structural mapping, handwritten code for business mapping, deterministic, no I/O) and BAS-COMMON-005 (explicit processor order with Lombok);
   - `C:/tools/agents/java/maven_guideline.md`: MAVEN-COMPILER-001 and 002 (processor paths, order, `mapstruct-processor` never a compile dependency, one tested set on a JDK change);
   - `C:/tools/agents/java/test_guideline.md`: TEST-SCOPE-001 (100% line and branch for handwritten code; generated code may be excluded).
5. The root `pom.xml` (compiler plugin, JaCoCo and Pitest configuration) and `checkstyle.xml`.

## 2. The change request

Field-by-field copies between objects are written by hand today. Introduce MapStruct and move the **structural** part of the listed mappings (section 4) to mapper interfaces. Business decisions (status, error code, seat state, money normalization, sorting, validation) stay in handwritten code; where a mapping mixes both, the business value is computed by the caller and passed to the mapper as a parameter.

The external behavior does not change:

- no contract file under `src/test/resources/contract/` changes;
- no journal text, log text, HTTP status or error code changes;
- no database or message change.

## 3. Decisions (user, 2026-12-07)

| ID | Decision |
|---|---|
| D27-1 | **MapStruct 1.6.3** (latest stable; `1.7.0.Beta2` is a pre-release and is not used), with **`lombok-mapstruct-binding` 0.2.0** and the Lombok version of the Spring Boot BOM (1.18.48, JDK 25 support since 1.18.40). |
| D27-2 | **Scope:** the purely structural mappings plus the mixed ones whose business part is a value the caller computes and passes as a parameter (or a constant). Everything else stays handwritten (section 4.2). |
| D27-3 | **Generated code and the quality gates:** the generated `*MapperImpl` classes are excluded from JaCoCo and Pitest as an explicit decision. Field-level mappings without logic need no dedicated test, because the compiler checks their completeness (`unmappedTargetPolicy = ERROR`). **Any logic in a mapping must be tested and must reach the required coverage.** So logic may only live in handwritten code that the gates count (section 5.3), never in generated code. The KB allows excluding generated code (MAVEN-COVERAGE-001, TEST-SCOPE-001); this is not a weakening of the gates. |
| D27-4 | **One commit per work package** on `feature/todo-23-27-28-29`, after the package is green. Use the repository-local Git identity (`git config --local user.email` must be set; if it is not, stop and ask), English Conventional Commits, no `Co-Authored-By` or other trailer, no push. |
| D27-5 | **Pitest is not run by the coding agent;** the user runs it at the end of the feature. The Pitest exclusion is configured anyway (section 5.2). |

Facts behind the decisions (web research, 2026-12-07):

- **Versions:** Maven Central lists MapStruct 1.6.3 as the latest stable release and `1.7.0.Beta2` (2026-06-27) as a pre-release. Neither states JDK 25 support, so WP1 checks it by compiling.
- **Lombok binding:** the MapStruct reference guide says `lombok-mapstruct-binding` is still needed with Lombok 1.18.16 and later.
- **`@Generated` and JaCoCo:** MapStruct annotates the implementation with `javax.annotation.processing.Generated`, which has SOURCE retention. JaCoCo filters only annotations with CLASS or RUNTIME retention whose name contains "Generated", so the generated classes are **not** filtered automatically. That is why D27-3 needs explicit exclusions.
- **`typeConversionPolicy`:** an attribute of `@Mapper`/`@MapperConfig`, not a processor option.
- Sources:
  - [MapStruct reference guide 1.6](https://mapstruct.org/documentation/stable/reference/html/)
  - [MapStruct 1.7.0.Beta2 news](https://mapstruct.org/news/2026-06-27-mapstruct-1_7_0_Beta2-is-out/)
  - [Lombok changelog](https://projectlombok.org/changelog)
  - [JaCoCo change history](https://www.jacoco.org/jacoco/trunk/doc/changes.html)

## 4. Scope

### 4.1 Mappings that move to MapStruct

Line numbers are from 2026-12-07; verify them before you edit. "Kind" is S (structural) or M (mixed: structural fields plus parameters or constants).

| # | Module | Site today | Source → target | Kind | Mapping notes |
|---|---|---|---|---|---|
| 1 | core-api | `payment/PaymentProcessor.java:57-65` (`store`) | `PaymentRequestDTO` (record) + `status` + `errorCode` → `Payment` (entity, `@Builder`) | M | The five fields are copied 1:1. `status` and `errorCode` stay computed in `PaymentProcessor` and are passed as mapper parameters. `id` and the timestamps are `ignore = true`. |
| 2 | core-api | `payment/PaymentStatusServiceImpl.java:147-153` (`toDTO`) | `Payment` → `PaymentStatusDTO` | S | Same-name fields. The `refunded` method (`:140-145`, constant status) stays handwritten. |
| 3 | partner | `query/EventConverter.java:76-83` (`convertEventToDTO`) | `Event` → `EventDTO` | S | `eventId` ← `id`. `ZonedDateTime` → epoch milliseconds through a default method of the mapper interface (logic, tested, section 5.3). `EventConverter` keeps the wrapper, sorting, the seat mapping and the price normalization, and calls the mapper for each event. |
| 4 | partner | `hold/TicketHistoryRecorder.java:19-28` | `Ticket` + `TicketRequest` + `action` + `reason` → `TicketHistory` | M | Nested sources (`ticket.event.id`, `ticket.seat.seatCode`). `action` and `reason` are parameters. |
| 5 | ticket-api | `reservation/ReservationController.java:89-100` (`buildReservationResponse`, `toZoned`) | `Reservation` → `ReservationResponseDTO` | M | `eventStart`/`eventEnd` → `startTime`/`endTime` through a default method (`Instant` → `ZonedDateTime` in `BUDAPEST_ZONE_ID`, null-safe; tested). `success` is a `constant = "true"`. |
| 6 | ticket-api | `reservation/ReservationServiceImpl.java:198-213` (`pendingReservation`, `toInstant`) | `ReservationDTO` → `Reservation` | S | `startTime`/`endTime` → `eventStart`/`eventEnd` through a default method (`ZonedDateTime` → `Instant`, null-safe; tested). The fields that the builder defaults or `insert` set (status, version, attempts, timestamps, `id`) are `ignore = true`, so the builder defaults stay in effect. Verify this in the generated code. |
| 7 | ticket-api | `reservation/remote/PaymentGateway.java:85-93` (`paymentRequest`) | `Reservation` → generated client `PaymentRequestDTO` (setter style) | S | `transactionId` → `paymentTransactionId`. The amount stays `BigDecimal` and is copied unchanged: T-29 validated and normalized it earlier. |
| 8 | ticket-api | `reservation/ReservationTransitionService.java:80-89` (`record`) | `Reservation` + `fromStatus` + `toStatus` + `reason` → `ReservationHistory` | M | Three parameters. |
| 9 | journal-api | `consumer/JournalServiceImpl.java:25-33` (`buildDbModel`) | `Journal` (lib/journal) → `JournalDbModel` (entity) | S | Same-name fields; `id` ignored. This is the WP1 pilot. |

### 4.2 Stays handwritten (do not touch)

| Site | Reason |
|---|---|
| core-api `PaymentConverter` (`Payment` → `PaymentResponseDTO`) | `success = status == PAID` is a business decision. |
| core-api `PaymentStatusServiceImpl` `refunded`, `storeVoided`, the constant answers; `PaymentLockServiceImpl`; `TokenValidationServiceImpl` | constants, generated ids, no source object |
| every exception handler (error DTOs) and every `Journal.builder()` call | error codes, journal texts, timestamps |
| ticket-api `ReservationServiceImpl.readSeatPrice`, `checkEvent` | lookups, `MoneyRules` validation, the event-started decision |
| ticket-api `SeatGateway` outcome classification, `PaymentGateway` synthetic answer, `partnerquery/EventConverter` (pass-through) | business classification; the pass-through belongs to T-25 |
| ticket-api `ReservationController` request building (`:76-80`), `ReservationLockServiceImpl` | parameters and generated ids, no source object |
| partner `EventConverter` wrapper, sorting, `extractSeat` (price `MoneyRules.normalize`, `reserved` rule), `TicketStatusDTO` factories, `SeatHoldController.request`, `SeatHoldService` state transitions | business rules |
| main-api | no model mapping; it passes the client models through (T-25) |

### 4.3 Out of scope

- Pitest runs (D27-5).
- T-25 (contract-first; its future boundary mappers will use this setup), T-28, T-23.
- Refactoring beyond the listed sites; renaming classes other than the new mappers.
- Any contract file, journal text or log text change.

## 5. Design

### 5.1 Build setup (root `pom.xml`)

- **Properties:** `mapstruct.version` 1.6.3, `lombok-mapstruct-binding.version` 0.2.0. Lombok keeps the Boot-managed `${lombok.version}`.
- **`dependencyManagement`** (new in the root POM): `org.mapstruct:mapstruct:${mapstruct.version}`. Modules that use mappers declare `org.mapstruct:mapstruct` without a version.
- **`maven-compiler-plugin` `annotationProcessorPaths`,** in this order (MAVEN-COMPILER-001):
  1. `org.projectlombok:lombok:${lombok.version}` (already there);
  2. `org.projectlombok:lombok-mapstruct-binding:${lombok-mapstruct-binding.version}`;
  3. `org.mapstruct:mapstruct-processor:${mapstruct.version}`.
- **`mapstruct-processor`** is never a dependency of any module.
- **Compiler argument:** `-Amapstruct.suppressGeneratorTimestamp=true`, so the generated sources are reproducible. The component model and the policies are set in the shared `@MapperConfig` (5.3), not as processor options, so they are visible in the code.
- **The artifacts are in the local repository** (`C:/maven/repository2`: MapStruct 1.6.3, `lombok-mapstruct-binding`). Build offline first; use `--online` only if one is missing, and say why.

### 5.2 Quality gate exclusions (D27-3)

- **JaCoCo** (root `pom.xml`, the existing exclude list): add `hu/otp/**/*MapperImpl*`.
- **Pitest** (the existing `excludedClasses`): add `hu.otp.**.*MapperImpl`.
- Write a `<!-- NOTE: ... -->` comment next to both: "generated MapStruct implementations; logic lives in the mapper interfaces' default methods, which are counted (T-27, D27-3)".
- Do not change any threshold or any other pattern.

### 5.3 Mapper rules

- **Shared configuration:** `lib/common` gets `hu.otp.ticket.service.mapping.MapperDefaults`, a `@MapperConfig` with:
  - `componentModel = MappingConstants.ComponentModel.SPRING`;
  - `injectionStrategy = InjectionStrategy.CONSTRUCTOR`;
  - `unmappedTargetPolicy = ReportingPolicy.ERROR`;
  - `unmappedSourcePolicy = ReportingPolicy.IGNORE`;
  - `typeConversionPolicy = ReportingPolicy.ERROR` (a lossy conversion such as `BigDecimal` → `Long` fails the build).

  Every mapper uses `@Mapper(config = MapperDefaults.class)`. `lib/common` declares `org.mapstruct:mapstruct`; every module that has a mapper gets it through `lib/common`, or declares it.
- **Naming and place:** `<Subject>Mapper` interfaces next to their callers, for example `payment/PaymentMapper`. Never in a `model` package, and never with `Error`, `Exception`, `Gateway`, `Controller`, `Configuration`, `Const` or `Mock` in the name, because the gates exclude those patterns and the mapper's default methods would silently escape coverage.
- **No logic in generated code:**
  - `expression`, `defaultExpression` and `conditionExpression` are not allowed: they are copied into the excluded `*MapperImpl`, so their logic would be untested.
  - Logic (date conversions, null handling beyond MapStruct's own) goes into `default` methods of the mapper interface, or `@Named` methods of a handwritten class.
  - These are counted by JaCoCo and need unit tests with 100% line and branch coverage (TEST-SCOPE-001).
  - `constant = "..."` and `ignore = true` are allowed; they are not logic.
- **Ignored targets:** every `ignore = true` gets a reason in the brief's table (4.1) or a `// NOTE:` comment when it is not obvious (for example builder defaults).
- **Lombok:**
  - Builders are detected automatically.
  - Entities with a plain `@Builder` on a `@SuperBuilder` parent (`DatabaseEntry`) do not expose `id` in their builder. If MapStruct reports `id` anyway, ignore it.
  - `Journal` has no setters and no public no-args constructor, but it is only a source here.
- **Generated client models** (`PaymentRequestDTO` of `lib/core-api-client`) have setters and fluent methods; check in the generated code that each property is set once.
- **No behavior change through conversions:**
  - MapStruct converts an unknown `String` into an enum by throwing an exception, where some handwritten code returns null (`EnumUtils.getEnum`). None of the sites in 4.1 converts `String` to enum. If one does, stop and ask.
  - A null source object: MapStruct returns null where the handwritten code may have thrown an NPE. Keep the caller's existing null handling.
- **Comments:** no Javadoc. Comments only with the `NOTE:`, `IMPORTANT:`, `TODO:` or `FIXME:` prefix. No `@Autowired` on constructors.

### 5.4 Tests

- **Callers' tests stay the behavior oracle.** The existing tests of the callers (`PaymentProcessorTest`, `PaymentStatusServiceImplTest`, partner `EventConverterTest`, `TicketHistoryRecorder` tests, `ReservationServiceImplTest`, `PaymentGatewayTest`, `ReservationTransitionService` tests, `JournalServiceImplTest`, the contract tests) keep their assertions. They change only in wiring:
  - a unit test with `@InjectMocks` gets the real mapper, for example `@Spy PaymentMapper paymentMapper = new PaymentMapperImpl();` with its own mapper dependencies passed in the constructor;
  - a `@WebMvcTest` slice gets `@Import(XMapperImpl.class)` (TEST-REST-001).
- **A test that loses assertions or changes an expected value is a stop condition.**
- **Mapper default methods:** a `XMapperTest` per mapper that has default methods, testing them directly. For example:
  - `Instant` ↔ `ZonedDateTime` with a value and with null;
  - the `BUDAPEST_ZONE_ID` zone;
  - epoch milliseconds.
- **Field-level mappings without logic:** no dedicated test (D27-3). The compile-time `unmappedTargetPolicy = ERROR` and the callers' tests cover them.

## 6. Work packages

Every package ends green (section 7) and with one commit (D27-4). Each commit must compile on its own.

### WP1: build setup and pilot (journal-api, #9), then a checkpoint

If every check below holds, continue with WP2 without waiting; otherwise stop at the first failing check.

- Changes: section 5.1, section 5.2, `MapperDefaults` in `lib/common`, `JournalMapper` in journal-api replacing `buildDbModel`, test wiring.
- Checks (record each observed result in the report):
  - (a) The build compiles on JDK 25 with MapStruct 1.6.3 and Lombok 1.18.48.
  - (b) The generated `JournalMapperImpl` is under `app/journal-api/target/generated-sources/annotations` and uses `JournalDbModel.builder()`.
  - (c) The processor order is effective: Lombok getters and builders are visible to MapStruct, and no "Unknown property" error appears.
  - (d) The JaCoCo report of journal-api does not list `JournalMapperImpl`.
  - (e) Enforcer `dependencyConvergence` is green.
  - (f) Checkstyle does not scan `target/generated-sources`.
- Stop conditions, each with a report and a question:
  - MapStruct 1.6.3 does not work on JDK 25;
  - the processor order cannot be made to work;
  - Enforcer reports a convergence error that needs a version override;
  - Checkstyle scans the generated code.
- Commit: `build: introduce MapStruct with an explicit annotation processor order` (or similar), including the pilot.

### WP2: core-api (#1, #2)

- `PaymentMapper`: `toPayment(PaymentRequestDTO request, PaymentStatus status, Integer errorCode)` and `toStatusDTO(Payment payment)`.
- `PaymentProcessor.store` and `PaymentStatusServiceImpl.toDTO` call it.
- Tests: wiring only (5.4).

### WP3: partner (#3, #4)

- `EventMapper` (`toEventDTO` with a default method for the epoch milliseconds) and `TicketHistoryMapper` (`toHistory(Ticket, TicketRequest, action, reason)`).
- `EventConverter` and `TicketHistoryRecorder` call them; `EventConverterTest` stays green unchanged except wiring.
- Partner's package base is `hu.otp.partner`, so check the gate patterns once more.

### WP4: ticket-api (#5 to #8)

- `ReservationMapper` (#5, #6, with the date default methods), `PaymentRequestMapper` (#7; do not name it `*Gateway*`), `ReservationHistoryMapper` (#8).
- `ReservationController` uses the mapper, so the ticket-api contract tests need `@Import`.
- Verify in the generated `ReservationMapperImpl` that the builder defaults of `Reservation` (status, attempts, version) are not overwritten.

### WP5: documentation and final verification

- `knowledge/`: a short note (English) on how to write a mapper in this project:
  - the shared config;
  - the "no logic in generated code" rule;
  - naming against the gate patterns;
  - test wiring.
- `TODO.md`: T-27 status `done` with a date and a pointer to this brief, after section 7.3 holds, apart from the user's Pitest run, which the entry names as still open.
- Final verification (section 7.3).

## 7. Validation and test runs (no Pitest)

### 7.1 How to run builds

- **Only through the `ticket-build` skill,** delegated to a subagent as its SKILL.md says (prompt: "Read `.claude/skills/ticket-build/references/runner.md` and follow it. Command: ..."). Never call `mvn` or `./mvnw` yourself; never pass `-s`, `-gs` or `javax.net.ssl.*`.
- **Command form (this machine):** `bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 <step>... [-- <extra Maven args>]`.
- **Offline by default;** `--online` only for a missing artifact.
- **Docker** must run for `it` and `all` (Testcontainers). If it does not run, stop and tell the user; do not start or stop Docker yourself.
- **Pitest is not run.** Do not add it as an extra argument.
- **Never** weaken a quality gate beyond the two exclusions of 5.2.

### 7.2 Per work package

| Package | Runs (in this order) | Must hold |
|---|---|---|
| WP1 | `check compile`; `unit it -- -pl app/journal-api -am` | checks (a) to (f) of WP1; journal-api tests green; JaCoCo gate green |
| WP2 | `check unit it -- -pl app/core-api -am` | all core-api tests and ITs green, no assertion changed; JaCoCo gate green |
| WP3 | `check unit it -- -pl app/partner -am` | as above for partner |
| WP4 | `check unit it -- -pl app/ticket-api -am` | as above for ticket-api, contract tests included |
| WP5 | `all` | section 7.3 |

If `-pl … -am` does not work with the build script for a module, run the step without `-pl` and say so.

### 7.3 Final validation (after WP5)

1. **Build:** `ticket-build all` is green with Docker: Checkstyle, Enforcer, unit tests, ITs, system tests, JaCoCo 97% on every module, docs.
2. **Contract files unchanged:** `git diff 71995a3 -- ':(glob)**/src/test/resources/contract/**'` is empty (`71995a3` is the branch head when this brief was written).
3. **No assertion weakened:** `git diff 71995a3 -- '*Test.java' '*IT.java'` shows only wiring changes (imports, `@Spy`/`@Import`, constructor arguments) and new mapper tests. List every other test change in the report with its reason.
4. **Rules of 5.3:**
   - Each of these greps returns nothing:
     ```bash
     grep -rnE "(expression|defaultExpression|conditionExpression)\s*=" app lib --include=*Mapper.java | grep -v /target/
     grep -rln "mapstruct-processor" app lib --include=pom.xml
     find app lib -path '*/src/main/*' -name '*Mapper.java' | grep -E '/model/|Error|Exception|Gateway|Controller|Configuration|Const|Mock'
     ```
   - Every mapper has `@Mapper(config = MapperDefaults.class)`; list them in the report.
5. **Coverage:** in each module's JaCoCo report, no `*MapperImpl` class appears, and every mapper interface with default methods has 100% line and branch coverage.
6. **Handwritten sites gone:** the bodies listed in 4.1 no longer copy fields by hand. Show `git diff --stat 71995a3` and name the sites.
7. **Smoke test (compose), without deleting data:**
   - start the services against the existing local database;
   - make one purchase through main-api with a free seat;
   - check that the journal entry is stored.

   **Never run `docker compose down -v`:** it deletes the developer's local database. If the landscape cannot be started, say so; do not skip silently.

## 8. When to stop and ask

- A stop condition of WP1 occurs.
- A test would need a changed expected value or a removed assertion.
- A mapping in 4.1 turns out to contain a business rule not described here, or a site in 4.2 looks purely structural.
- A conversion would change behavior (enum from `String`, null handling, `BigDecimal` scale).
- A quality gate fails and the only fix would be a further exclusion or a threshold change.
- The build fails for an environment reason (PKIX, a missing artifact, Docker not running): report it; do not work around it.
- T-25 has landed on the branch when you start: the boundary mappings then change shape; stop and ask.

## 9. Report at the end (and at the WP1 checkpoint)

- Per work package: the commit hash, what changed, and the test counts from the `ticket-build` report.
- The WP1 checks (a) to (f), as observed.
- The results of 7.3, each item with its evidence.
- Deviations from this brief, each with its reason.
- Open items: the Pitest run (the user's), anything you could not verify.
