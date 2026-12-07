# T-27 MapStruct: implementation report

Record of the execution of [implementation-brief.md](implementation-brief.md) on branch `feature/todo-23-27-28-29`, 2026-12-07. Section numbers refer to the brief.

## 1. Commits

| WP | Commit | Content | Build (7.2) |
|---|---|---|---|
| 1 | `60d959f` | root POM (properties, `dependencyManagement`, processor order, `-Amapstruct.suppressGeneratorTimestamp=true`, JaCoCo and Pitest exclusions); `MapperDefaults` in `lib/common`; journal-api `JournalMapper` (#9) | `check compile` green; `unit it -pl app/journal-api -am`: 5 unit, 3 IT green |
| 2 | `88ac8e0` | core-api `PaymentMapper` (#1, #2) | `check unit it -pl app/core-api -am`: 154 tests green |
| 3 | `daf70d7` | partner `EventMapper` (#3, default method `toEpochMilli`), `TicketHistoryMapper` (#4), `EventMapperTest` | `check unit it -pl app/partner -am`: 155 tests green, 2 skipped (`EventQueryControllerIT`, `@Disabled` before T-27) |
| 4 | `e196518` | ticket-api `ReservationMapper` (#5, #6, default methods `toBudapestTime`, `toInstant`), `PaymentRequestMapper` (#7), `ReservationHistoryMapper` (#8), `ReservationMapperTest` | `check unit it -pl app/ticket-api -am`: 433 tests green |
| 5 | this commit | `knowledge/engineering/mapstruct-mappers.md`, `TODO.md` (T-27 delivered, T-31 new), this report | `all`: see section 3 |

## 2. WP1 checks

| Check | Observed |
|---|---|
| (a) JDK 25 compile | `@Generated(comments = "version: 1.6.3, compiler: javac, environment: Java 25.0.2")`; build success |
| (b) generated implementation | `app/journal-api/target/generated-sources/annotations/.../JournalMapperImpl.java` uses `JournalDbModel.builder()` |
| (c) processor order | no "Unknown property" or unmapped-target error; Lombok builders and getters used |
| (d) JaCoCo | journal-api bundle analysed 2 classes (`JournalServiceImpl`, `QueueListener`); `JournalMapperImpl` not among them |
| (e) Enforcer | `DependencyConvergence passed` |
| (f) Checkstyle | runs at `validate`, after `clean` and before generation; 0 violations |

## 3. Final validation (7.3)

| Item | Result |
|---|---|
| 1. `ticket-build all` | **Not green.** Four runs; every module up to main-api green each time (794 tests, 0 failures, 2 skipped). The system-test module failed one different timing-sensitive test in three runs (`InstanceSystemIT.s22`, `InstanceSystemIT.s25`, `AbnormalStateSystemIT.s18`); one run failed because the agent's shell held `app/system-test/target/system-logs` open, so `clean` could not delete it. Analysis and follow-up: `TODO.md` T-31. |
| 2. Contract files | `git diff 71995a3 -- ':(glob)**/src/test/resources/contract/**'` is empty |
| 3. Test changes | wiring only (`@Spy` with `new XMapperImpl()`, `@Import(XMapperImpl.class)`, constructor arguments, imports) plus the new `EventMapperTest` and `ReservationMapperTest`; no assertion changed |
| 4. Rules of 5.3 | the expression and `mapstruct-processor` greps are empty; the name grep lists only `PartnerErrorMapper`, a handwritten class from before T-27 that is not a MapStruct mapper; all seven mappers use `@Mapper(config = MapperDefaults.class)` |
| 5. Coverage | no `*MapperImpl` in any JaCoCo report; `EventMapper` line 1/1, `ReservationMapper` line 2/2 and branch 4/4 |
| 6. Handwritten sites | removed: `JournalServiceImpl.buildDbModel`, the `Payment` builder in `PaymentProcessor.store`, `PaymentStatusServiceImpl.toDTO`, `EventConverter.convertEventToDTO`, the `TicketHistory` builder in `TicketHistoryRecorder.record`, `ReservationController.buildReservationResponse` and `toZoned`, `ReservationServiceImpl.pendingReservation` and `toInstant`, `PaymentGateway.paymentRequest`, the `ReservationHistory` builder in `ReservationTransitionService.record` |
| 7. Compose smoke test | not run; the system-test landscape (purchase through main-api, journal entry) ran with Testcontainers in every `all` run, with 28 of 29 scenarios green each time |

Generated code checked by reading it: `ReservationMapperImpl.toPendingReservation` does not set status, attempts or version, so the `@Builder.Default` values stay; `PaymentRequestMapperImpl` sets each property once, through the setters.

## 4. Deviations from the brief

- **Fixes during the packages:** the partner `AuthenticationContractTest` slice also imports `EventConverter` and needed `EventMapperImpl` in its `@Import`; `PaymentGateway.pay` exceeded the 130-character line limit and now builds the request before the remote call.
- **`PaymentStatusServiceImpl`** has a handwritten constructor, so the mapper is a new constructor parameter; its test passes `new PaymentMapperImpl()`.
- **Null handling:** nested sources such as `ticket.event.id` are null-safe in generated code, where the handwritten getter chain threw. The entity relations are mandatory, so this changes no reachable behavior. `EventMapper.toEpochMilli` keeps the handwritten converter's exception on a missing time (`EventMapperTest`).
- **Processor option warning:** javac warns that `mapstruct.suppressGeneratorTimestamp` was not recognized in modules without a mapper; harmless.
- **Build runs:** the third `all` run was started with the `ticket-build` script directly, not through a subagent, after two subagents stopped on API errors.

## 5. Open

- A green `ticket-build all`: blocked by T-31; whether T-27 plays any part is to be measured on `7820e47` (T-31).
- The Pitest run (the user's).
