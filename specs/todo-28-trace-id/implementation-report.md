# T-28 trace id: implementation report

Record of the execution of [implementation-brief.md](implementation-brief.md) on branch `feature/todo-23-27-28-29`, 2026-12-07. Section numbers refer to the brief.

## 1. Commits

| WP | Commit | Content | Build (7.2) |
|---|---|---|---|
| 1 | `2ed6b60` | module `lib/trace`: `TraceIds` with `Scope` | `check unit -pl lib/trace -am`: green |
| 2-3 | `b240a1c` | `TraceIdFilter`, `TraceWebConfiguration`, `@Import` in core-api, main-api, partner, ticket-api; real-Tomcat error-dispatch test; partner `RejectedCallTraceTest` (the `ApiKeyFilter` warning carries the id) | `check unit it` on lib/trace and the four services: 669 unit, 117 IT (2 skipped), green |
| 4 | `9c8bea5` | `TraceIdRequestInterceptor` in the three client configurations; two cases in each client contract test | `check unit it` on the clients, main-api, ticket-api: 464 unit, 63 IT, green |
| 5 | `c2bab32` | `TraceIdMessagePostProcessor`, `TraceIdListenerAdvice`, `TraceAmqpConfiguration`, `@Import` in main-api, ticket-api, core-api, journal-api; journal-api "Journal entry stored" line; core-api `JournalTraceHeaderTest`; journal-api round trip with the id | `check unit it` on lib/trace, core-api, main-api, ticket-api, journal-api: 597 unit, 92 IT, green |
| 6 | `4886308` | `ScheduledTraceInterceptor`, `TraceSchedulingConfiguration` (`@Role(ROLE_INFRASTRUCTURE)`, highest order), `@Import` in partner and ticket-api; context test; partner `HoldExpiryTwoInstancesIT` case | `check unit it` on lib/trace, partner, ticket-api: 531 unit, 92 IT (2 skipped), green |
| 7 | `4db3972` | `[%X{traceId:--}]` in all seven `logback.xml`, three new test `logback.xml`; `LogPatternTest` per service; D28-12 in main-api with `MainApiExceptionHandlerTest` | `check unit it`, whole reactor: 706 unit, 151 IT (2 skipped), green |
| 8 | `3188e06` | system-test `Api` request headers, `Answer` response headers, `TraceSystemIT` (two scenarios) | `check it -pl app/system-test -am -Dit.test=TraceSystemIT`: 2 IT green |
| 9 | this commit | AsciiDoc, Postman, frontend brief, `knowledge/engineering/trace-id.md`, `TODO.md` (T-28 done, T-32 new), this report | `all`: see section 2 |

The 2 skipped IT are partner's `EventQueryControllerIT`, `@Disabled` before T-28.

## 2. Final checks (7.3)

| Item | Result |
|---|---|
| 1. `ticket-build all` | **Green** (`.build-logs/20261207-161813-all.log`): 679 unit tests, 122 IT, 31 system tests (`TraceSystemIT` 2 of them), 0 failures, 2 skipped; JaCoCo "All coverage checks have been met" in every module with counted code; no Checkstyle or Enforcer violation. No T-31 test failed, so D28-8 was not needed. No test passed only on a rerun (no flake or rerun line in the log). The log's 13 timeout lines (`Read timed out`, `connect timed out`, `HttpTimeoutException`) come from tests that provoke a timeout on purpose and assert its handling: `RemoteCallTest`, `CommonServiceImplTest`, `EventQueryServiceImplTest`, `ReconcilerIT`, `ReservationFlowIT`, `MainApiContractTest`, all green. |
| 2. Contract files | `git diff 42f2c46 -- ':(glob)**/src/test/resources/contract/**'` is empty |
| 3. Test changes | `git diff 42f2c46 --stat -- '*Test.java' '*IT.java'`: 22 files, 1304 insertions, 0 deletions: only new test classes and new cases; no assertion changed |
| 4. No AspectJ, no tracing library | both greps are empty |
| 5. Wiring | web: core-api, main-api, partner, ticket-api; AMQP: core-api, main-api, ticket-api, journal-api; scheduling: partner, ticket-api; `TraceIdRequestInterceptor` in the three client configurations |
| 6. Log pattern | `grep -L "%X{traceId:--}"` over every `logback.xml` returns nothing |
| 7. Coverage | `lib/trace` JaCoCo (`target/reports/jacoco/jacoco.csv` of the `all` run): `TraceIds`, `TraceIds.Scope`, `TraceIdFilter`, `TraceIdRequestInterceptor`, `TraceIdMessagePostProcessor`, `TraceIdListenerAdvice`, `ScheduledTraceInterceptor` at 100% line and branch; the three `Trace*Configuration` classes hold no logic and fall under the existing `*Configuration*` exclusion. `git diff 42f2c46 -- pom.xml` is empty. |
| 8. Smoke test | section 3 |

## 3. Smoke test (7.4)

Local JVMs on the compose infrastructure (`ts_dev_database`, `ts_rabbit`, both stopped before and stopped again afterwards; no `down`).

- **Purchase** through main-api with `x-trace-id: smoke-t28-20261207164101`: 200, transaction `fa3a765f-eb4b-4ab6-a7fd-411df4bf88e5`, event 2 ("Májusi mulatság") seat S1, user 5500, card C0006; the answer echoed the id.
- **Lines with the id:** main-api 1, ticket-api 19, core-api 18, partner 9, journal-api 4. One line each:
  - main-api: `[http-nio-8082-exec-3] [smoke-t28-20261207164101] DEBUG hu.otp.trace.TraceIdFilter.doFilterInternal:40 - POST /reservation ended with status 200 in 803 ms`
  - ticket-api: `[http-nio-8083-exec-6] [smoke-t28-20261207164101] INFO ...ReservationController.reserve:71 - Seat reservation requested for seat S1 at event 2 for userId 5500. ...`
  - core-api: `[http-nio-8081-exec-5] [smoke-t28-20261207164101] INFO ...TokenValidationServiceImpl.validate:29 - Token validation started for user: 5500`
  - partner: `[http-nio-8084-exec-6] [smoke-t28-20261207164101] DEBUG hu.otp.partner.query.EventQueryController.getEvents:34 - Listing all events...`
  - journal-api: `[org.springframework.amqp.rabbit.RabbitListenerEndpointContainer#0-1] [smoke-t28-20261207164101] INFO ...JournalServiceImpl.saveJournal:25 - Journal entry stored, type: ...`
- **Without a header:** `GET /events/all` answered with `x-trace-id: 4ad88f2e-c680-4c34-8485-b66eafb303b4`, and main-api logged its summary line with that id. An earlier call with the expired token answered 401 10051 and also carried a generated id.
- **Local data changed:**
  - `PARTNER.flyway_schema_history` version 2: checksum `-960020256` replaced by `-1843309691` (Flyway `repair`, the user's decision); partner then applied V3 (`price as decimal`). V2 had been applied on 2026-12-03 13:45 from a working-tree version, before its commit `d0c4e00` (14:20).
  - `CORE_DEV.TOKEN` row 8 (user 5500): `VALID_TO` from 2026-12-03 11:01:18 to 2026-12-08 16:40:45, the procedure of the frontend brief 5.3 narrowed to one user.
  - the purchase above: seat S1 of event 2 sold, card C0006 debited 2000 HUF, its reservation, history, payment and journal rows. A first attempt on event 1 seat S2 was rejected with 400 20011 (event already started), before anything was stored.

## 4. Deviations from the brief

- **WP2 and WP3 in one commit:** the partner test needs the filter and its wiring; the plan list carried them as one step.
- **"Journal entry stored" moved from WP7 to WP5:** the WP5 journal-api IT asserts that line.
- **`lib/trace` test dependency:** `spring-boot-starter-test` instead of `spring-test`, for the embedded Tomcat of the error-dispatch test, which replaced the step-0 spike (D28-7 confirmed on a real Tomcat: the `/error` dispatch runs with the original id and writes no second summary).
- **WP6 context test:** `TraceSchedulingConfigurationTest` uses a real `AnnotationConfigApplicationContext` with the auto-proxy creator that transaction management registers, and the real-application proof is the partner `HoldExpiryTwoInstancesIT` case: pod B's proxied `HoldExpiryJob`, called twice, logs two rounds with two different ids. In `ReconcilerTwoInstancesIT` the tests call `Reconciler.runRound` directly, below the `@Scheduled` entry point, so those lines show `[-]`; the one scheduled round in that IT log wrote 18 lines, all with one id.
- **WP8:** `Api.reserve` has an overload with request headers, passed to `send`; the scenarios are named `trace1…` and `trace2…`, because S1 to S29 are FEAT-01 scenario numbers. They wait for journal-api's line with the id (the evidence of the stored journal entry) rather than for a database row.
- **D28-12:** only main-api's unhandled-exception line was missing the id; `BaseExceptionHandler` already logs it and is unchanged, so the plan's `BaseExceptionHandler` test was not added.
- **Checkstyle fixes during the packages:** line length in a client contract test, method length (20 lines) of the journal-api IT; both through helpers, no rule changed.
- **Smoke test:** the JVMs need `-Djdk.net.unixdomain.tmpdir=C:/temp/jdk-uds` (non-ASCII user home, `knowledge/environment/local-toolchain.md`); partner's Flyway validation failed on the local database, and the user chose `repair` (section 3).

## 5. Open

- The Pitest run (the user's).
- **The applied partner V2 schema is not compared with the committed V2:** `repair` only aligned the checksum. The smoke purchase worked, but if the working-tree version of 2026-12-03 differed, the local `PARTNER` schema may differ from a fresh one.
- T-32 (new): the raw `x-api-name` in `ApiKeyFilter`'s warning, a log-injection finding left out of T-28's scope.
