# T-28 trace id: implementation brief for a coding agent

- Status: ready for implementation
- Date: 2026-12-07
- Source: [TODO.md T-28](../../TODO.md) (major); design: [plan.md](plan.md) version 2 with [validation.md](validation.md)
- Branch: `feature/todo-23-27-28-29`
- Door: two-way. The header is optional, nothing is stored, and no contract file changes (plan, header).

This brief is the work order. The plan is the design: read sections 1, 4 and 5 of the plan before you start. Where this brief and the plan differ, this brief wins. It reflects the code as of 2026-12-07, after T-27 and T-29 landed, and the user's answers of 2026-12-07.

## 1. Requirement

One call has one trace id in every log line it causes in main-api, ticket-api, core-api, partner and journal-api, so `grep <id>` over their logs returns the whole call. In detail:

- **Inbound HTTP:** every request of the four REST services gets an id. The id is the request header `x-trace-id` when it is well-formed, otherwise a new random UUID. The id goes into the MDC under `traceId`, and the answer echoes it in `x-trace-id`.
- **Outbound:** every outbound REST call (the three client libraries) and every RabbitMQ message carries the current id in `x-trace-id`.
- **journal-api:** its listener takes the id from the message header.
- **Scheduled jobs:** each round of the ticket-api reconciler and the partner expiry job gets its own new id.
- **Log pattern:** every log line prints the id, or `-` when there is none.
- **MDC lifetime:** every entry point restores the previous MDC value when it ends (D28-2). A pooled thread never carries an id into the next request.

## 2. Decisions

### 2.1 From the plan (unchanged)

| ID | Decision |
|---|---|
| D28-1 | Header `x-trace-id`, MDC key `traceId`. |
| D28-2 | Each entry point opens a scope and restores the previous MDC value in `finally`. |
| D28-3 | A new module `lib/trace`, Java package `hu.otp.trace`. It sits outside the `hu.otp.ticket.service.*` component scan, so it is loaded only by explicit `@Import`. The client libraries depend on it; it does not depend on `lib/common`. |
| D28-4 | No thread-hop support; a `knowledge/` rule for future executors. |
| D28-5 | Scheduled jobs: a Spring AOP `Advisor` with a `@Scheduled` pointcut; no AspectJ dependency. |
| D28-6 | The id of a 500 answer is logged in the same line as the trace id. |
| Q28-1 | `OncePerRequestFilter` first in the chain for HTTP; advice only for the listener and the jobs. |
| Q28-2 | main-api accepts a well-formed id from an outside client. |
| Q28-3 | Accepted format `[A-Za-z0-9._-]{1,64}`; generated ids are random UUIDs. |
| Q28-4 | Every HTTP answer echoes the accepted or generated id. |
| Q28-5 | ticket-api also sends the header to partner. |

### 2.2 Added by this brief (2026-12-07)

| ID | Decision | Source |
|---|---|---|
| D28-7 | **Step 0 of the plan is settled; there is no spike.** Spring Framework 7.0.11 `OncePerRequestFilter.doFilter` removes its "already filtered" marker in `finally`. With `shouldNotFilterErrorDispatch() == false`, the filter therefore runs again on the ERROR dispatch. Tomcat 11 (`StandardHostValve`) forwards to `/error` with the same request object, on the same thread, after the first chain has returned; request attributes survive. The MDC value is already removed by then, so the filter must re-read the request attribute and reopen the scope. A WP2 test proves this on a real Tomcat. | research subagent: [OncePerRequestFilter v7.0.11](https://github.com/spring-projects/spring-framework/blob/v7.0.11/spring-web/src/main/java/org/springframework/web/filter/OncePerRequestFilter.java), [StandardHostValve 11.0.x](https://github.com/apache/tomcat/blob/11.0.x/java/org/apache/catalina/core/StandardHostValve.java) |
| D28-8 | **Definition of "green" for `ticket-build all`** (user): green is either a fully green run, or a run that meets all of the following: every module before system-test is green; the new T-28 system-test scenarios pass; the only failure is one of the T-31 tests (`InstanceSystemIT.s22`, `InstanceSystemIT.s25`, `AbnormalStateSystemIT.s18`); and the report records that failure with the log evidence of its T-31 cause. Any other failure is a stop condition. | user |
| D28-9 | **Smoke test with local JVMs on the compose infrastructure** (user): procedure in 7.4. | user |
| D28-10 | **One commit per work package** on `feature/todo-23-27-28-29`, English Conventional Commits, **no** `Co-Authored-By` or any other trailer, no push. Every commit compiles and passes its WP build. | as T-27 |
| D28-11 | **No Pitest run.** Keep the code mutation-friendly (plan step 1, last paragraph). The user runs Pitest at the end. | user |
| D28-12 | Error ids (D28-6): `BaseExceptionHandler` already logs its `errorId` in the same line (`"Unexpected error occurred! [" + errorId + "]"`, likewise for 400). Only add the id where a handler builds an id without logging it (check `MainApiExceptionHandler`). Do not reword existing lines. | code check |

## 3. Current state (checked 2026-12-07)

The plan's section 2 is still correct. Additional facts:

- **Other TODOs:**
  - T-25 has **not** landed; only its plan changed: `ProblemDetail` errors, a main-api client library.
  - T-27 landed: MapStruct, shared `MapperDefaults`; `JournalServiceImpl` now calls `JournalMapper`.
  - T-29 landed: decimal amounts. Neither T-27 nor T-29 overlaps T-28.
- **Boot 4.1.3 class locations,** read from the local jars:
  - `org.springframework.boot.amqp.autoconfigure.RabbitTemplateCustomizer` (module `spring-boot-amqp`);
  - `org.springframework.amqp.rabbit.config.ContainerCustomizer` (spring-rabbit 4.1.3). `RabbitAnnotationDrivenConfiguration.simpleRabbitListenerContainerFactory(...)` takes an `ObjectProvider<ContainerCustomizer<SimpleMessageListenerContainer>>`;
  - `org.springframework.boot.web.servlet.FilterRegistrationBean` (`spring-boot`).
- **AOP without AspectJ:**
  - Boot's `AopAutoConfiguration.ClassProxyingConfiguration` registers only the **infrastructure** auto-proxy creator (`InfrastructureAdvisorAutoProxyCreator`). That creator applies only advisors with role `ROLE_INFRASTRUCTURE`.
  - Therefore the `@Scheduled` advisor bean of `TraceSchedulingConfiguration` needs `@Role(BeanDefinition.ROLE_INFRASTRUCTURE)`, unless the WP6 context test shows that another creator is active.
  - **The WP6 test must run in a real application context,** not on a hand-built `ProxyFactory`: a hand-built proxy would pass even when the advisor is never applied.
- **Client libraries:** `CoreApiClientConfiguration`, `PartnerApiClientConfiguration` and `TicketApiClientConfiguration` build their `RestClient` from `ApiClient.buildRestClientBuilder(mapper).requestFactory(...)`. Add `.requestInterceptor(...)` there.
- **`ApiKeyFilter`** (partner) is a `@Component` `OncePerRequestFilter` with no explicit order. It skips `/error` and the springdoc paths.
- **Local run** (for 7.4):
  - ports: core-api 8081, main-api 8082, ticket-api 8083, partner 8084; journal-api has no HTTP port of its own;
  - the defaults point to `localhost` MySQL (3306) and RabbitMQ;
  - core-api and partner need `--spring.profiles.active=local` for the seed data;
  - logs go to the console only.
- **Gate patterns:** JaCoCo and Pitest exclude `*Configuration*`, `*Const*`, `*Controller*`, `*Exception*`, `*Error*`, `*Gateway*`, `*Mock*`, `model` packages and `*MapperImpl*`. Consequences:
  - keep every branch out of the `Trace*Configuration` classes; they only wire beans;
  - no new class with one of these words in its name gets logic.
- **Lessons from T-27:**
  - `@WebMvcTest` slices with their own `@SpringBootConfiguration` import exactly what they list;
  - Checkstyle allows 130 characters per line and runs at `validate`;
  - never `cd` into a `target` directory while a build runs (`clean` fails on Windows);
  - `ticket-build all` takes 18 to 25 minutes, so a subagent must run it in the background and report only after the `== all:` line.

## 4. Scope

### 4.1 In scope

- New module `lib/trace` (plan 5.1): `TraceIds` (with `Scope`), `TraceIdFilter`, `TraceIdRequestInterceptor`, `TraceIdMessagePostProcessor`, `TraceIdListenerAdvice`, `ScheduledTraceInterceptor`, `TraceWebConfiguration`, `TraceAmqpConfiguration`, `TraceSchedulingConfiguration`.
- **Wiring per service** (plan 5.2):
  - `@Import` on the application classes;
  - the interceptor line in the three client configurations;
  - the `lib/trace` dependency in the client libraries and in each app that uses it, not in `app/pom.xml` (MAVEN-MODULE-001; `system-test` does not need it).
- **Log pattern** (plan 5.3) in the seven existing `logback.xml` files, plus test `logback.xml` files for ticket-api, main-api and journal-api.
- **New log lines** (plan 5.4): the filter's DEBUG summary per request, and journal-api's INFO "Journal entry stored" with the journal type (no content).
- **D28-12:** error-id logging where it is missing.
- **System test:** request and response headers in `Api`/`Answer`, two scenarios (plan step 8).
- **Documentation:**
  - AsciiDoc in Hungarian;
  - Postman: an optional `x-trace-id` on main-api requests;
  - `docs/frontend/frontend-brief.md` section 4.5: the T-28 row moves into the API description;
  - `knowledge/`: the MDC-copy rule for future executors;
  - `TODO.md`: T-28, plus a new finding for the raw `x-api-name` in the `ApiKeyFilter` warning.

### 4.2 Out of scope

- Spans, exporters, Micrometer Tracing (plan section 9, last row).
- A per-row MDC key in the reconciler.
- The id in database rows or journal records.
- journal-api's actuator endpoints.
- **The log-injection finding of `ApiKeyFilter`:** record it in `TODO.md`, do not fix it.
- **Contract files,** `swagger.json`, the generated client sources and any OpenAPI change. The header is not part of the operation signatures.
- **T-31:** do not change any timing, interval or timeout of the existing system tests or of the services.
- **The other TODOs:** any fix belonging to T-17 to T-26 or T-30.

## 5. Design rules for the implementation

- **The plan's 5.1 table is binding,** with two clarifications: the advisor role (section 3) and the error-dispatch handling (D28-7).
- **`TraceIdFilter` on the ERROR dispatch:**
  - reads the id from its request attribute;
  - reopens a `Scope`;
  - does not set the response header a second time if it is already set;
  - writes no second summary line.
- **`TraceIds.accept`:** one precompiled `Pattern` for `[A-Za-z0-9._-]{1,64}`. The value is never logged before it is accepted.
- **`Scope.close()`:** restores the previous value. It calls `MDC.remove` when there was none, otherwise `MDC.put` with the previous value. Both branches are tested.
- **`TraceIdRequestInterceptor` and `TraceIdMessagePostProcessor`:** send nothing when the MDC has no id. They never generate an id: only entry points do.
- **`TraceAmqpConfiguration`:**
  - a `RabbitTemplateCustomizer` adds the post-processor through `addBeforePublishPostProcessors`;
  - one `ContainerCustomizer<SimpleMessageListenerContainer>` sets `setAdviceChain(new TraceIdListenerAdvice())`;
  - the plan's two limits go into a `// NOTE:` in the class.
- **The `@Scheduled` advisor:** order `Ordered.HIGHEST_PRECEDENCE`, so it wraps ShedLock's advice (order `Integer.MAX_VALUE`) and ShedLock's own lines carry the round's id.
- **Coding rules:**
  - no Javadoc; comments only with `NOTE:`, `IMPORTANT:`, `TODO:` or `FIXME:`;
  - no `@Autowired` on constructors;
  - Lombok as in the neighboring code;
  - English identifiers and log texts.
- **Coverage:** new code needs 100% line and branch coverage (TEST-SCOPE-001). JaCoCo's 97% gate must hold in every module without new exclusions.
- **Multi-pod safety:** no shared state. The id travels only with the request or the message.

## 6. Work packages

Each package ends with its build of 7.2 green and one commit (D28-10). If a package reveals that a later package's design does not hold, stop and ask.

### WP1 `lib/trace` module, `TraceIds`, `Scope` (plan step 1)

- **Changes:**
  - `lib/trace/pom.xml` (parent `hu.otp:lib`, groupId `hu.otp.ticket.service`, artifactId `trace`) and the module in `lib/pom.xml`, placed before the client libraries;
  - dependencies as in plan 5.1: `spring-rabbit` and `spring-boot-amqp` `optional`, `jakarta.servlet-api` `provided`;
  - `TraceIds` and `Scope`.
- **Tests:** `TraceIdsTest`, with the cases of plan step 1.
- **Done when:** the module builds; 100% coverage of `TraceIds` and `Scope`; Enforcer convergence green.
- **Commit:** for example `feat(trace): add the trace id module with MDC scope handling`.

### WP2 inbound HTTP filter (plan step 2, D28-7)

- **Changes:** `TraceIdFilter`, `TraceWebConfiguration` (`FilterRegistrationBean`, order `HIGHEST_PRECEDENCE`, dispatcher types `REQUEST` and `ERROR`), and `@Import(TraceWebConfiguration.class)` in core-api, main-api, partner and ticket-api; each of these declares the `lib/trace` dependency.
- **Unit tests** (`MockHttpServletRequest`, `MockFilterChain`): the cases of plan step 2.
- **Error-dispatch test on a real Tomcat:** one `@SpringBootTest(webEnvironment = RANDOM_PORT)` test, for example in core-api or partner. A request with a known `x-trace-id` hits a path that ends in Boot's `/error`, for example a controller that throws past every advice, or an unknown path that makes the container `sendError` 404. The test captures the log lines with a logback `ListAppender` and asserts:
  - the error-dispatch lines carry the known id;
  - the answer echoes the id;
  - exactly one summary line exists.
  If no such path exists without a test-only controller, add the controller in `src/test` only.
- **Context test:** main-api's application context starts with the `@Import`.
- **Done when:** all existing tests, the contract tests included, pass unchanged.

### WP3 partner filter order (plan step 3)

- A partner test with a wrong API key and a known `x-trace-id`:
  - the answer is 401;
  - the `ApiKeyFilter` warning, captured with a `ListAppender`, has that id in its MDC property map;
  - the answer echoes the id.
- **Changes:** only if the test fails. Then give `ApiKeyFilter` an explicit order after the trace filter; do not move it into `lib/trace`.
- WP3 may share one commit with WP2 if WP3 needs no main-code change; say so in the report.

### WP4 outbound REST (plan step 4)

- **Changes:**
  - `TraceIdRequestInterceptor`;
  - `.requestInterceptor(new TraceIdRequestInterceptor())` in the three `*ClientConfiguration` classes, partner included (Q28-5);
  - the `lib/trace` dependency in the three client POMs.
- **Tests:**
  - the interceptor's unit test;
  - one case in each `*ClientContractTest` (WireMock): with the MDC set, the request carries `x-trace-id` exactly once; with the MDC empty, it carries none.

### WP5 RabbitMQ (plan step 5)

- **Changes:** `TraceIdMessagePostProcessor`, `TraceIdListenerAdvice`, `TraceAmqpConfiguration`, and `@Import` in main-api, ticket-api, core-api and journal-api. `lib/journal` does not change.
- **Tests:**
  - unit tests of the post-processor and the advice: header set or read; a generated id without a header; the previous MDC value restored, also after an exception;
  - in core-api, next to `JournalMessageFormatTest`: with the real `RabbitTemplate` and the customizer, a sent message carries the header;
  - journal-api IT (Testcontainers RabbitMQ): a message with a header produces the "Journal entry stored" line with that id.
- **The four existing `convertAndSend` capture tests pass unchanged.** If one breaks because the template is now customized, that is a stop condition: tests keep their assertions.

### WP6 scheduled jobs (plan step 6)

- **Changes:** `ScheduledTraceInterceptor`, `TraceSchedulingConfiguration` (advisor with `@Role(BeanDefinition.ROLE_INFRASTRUCTURE)`, see section 3), and `@Import` in ticket-api and partner.
- **Tests:**
  - the interceptor's unit test: a different id per invocation; a caller's id restored after a direct call;
  - a **context test** with the real auto-proxy setup, for example `@SpringBootTest` with a test `@Scheduled` bean, or the partner `HoldExpiryJob` invoked through its proxy: a log line written inside the job carries an id, and two invocations carry two different ids;
  - `ReconcilerTwoInstancesIT` stays green, and the lines of one round share one id.

### WP7 log pattern, log lines, error ids (plan step 7, D28-12)

- **Changes:**
  - the seven `logback.xml` files get `${TIMESTAMP} [%thread] [%X{traceId:--}] %level %logger.%method:%line - %msg%n`;
  - new test `logback.xml` files for ticket-api, main-api and journal-api, with the same content as their main file;
  - journal-api's "Journal entry stored" INFO line (journal type only);
  - D28-12.
- **Tests:**
  - one per service: a captured, formatted line contains `[<id>]`, or `[-]` without an id;
  - the log readers of plan section 2 pass unchanged;
  - an error-id test where D28-12 changed code.
- `docs`-module and system-test log readers (`Wait.forLogMessage(".*Started .* in .* seconds.*")`) must keep matching.

### WP8 end-to-end system test (plan step 8)

- **Changes in `app/system-test`:**
  - `Api.send` takes optional request headers;
  - `Answer` exposes the response headers;
  - two scenarios: a purchase through main-api with a known `x-trace-id`, and one without the header that uses main-api's echoed id;
  - each waits with `Waits` for the journal entry, then asserts with `ContainerLogs` that the union of the A and B instance logs of each of the five services contains the id.
- **Rules for the new scenarios:**
  - **No fixed sleeps:** wait on conditions with the existing `Waits` helper.
  - **No dependence on background job rounds:** the T-31 lesson.
  - **Fresh test data:** use a seat and a card no other scenario of the same class uses at the same time.

### WP9 documentation, then final verification (plan step 9, section 7.3)

- **AsciiDoc (Hungarian):** the header, its format, the echo, how to search the logs, the accepted limits of plan section 1, and the error-id relationship.
- **Postman:** an optional `x-trace-id` header on the main-api requests (T-24 has not landed; do not fix T-24 items).
- **`docs/frontend/frontend-brief.md`:** move T-28 from the "planned changes" table of 4.5 into the API description: the `x-trace-id` response header, the accepted request format, and that the dev proxy must pass it through. A cross-origin client would also need `Access-Control-Expose-Headers`; there is no CORS configuration today, so state the same-origin proxy as the supported setup.
- **`knowledge/`:** a note on the MDC-copy rule for future executors (`TaskDecorator`) and on the trace module's wiring (`@Import`, the infrastructure-role advisor, the container customizer limits).
- **`TODO.md`:** T-28 delivered, with the commits, a pointer to this brief and the report; Pitest named as open. Add a new finding: the raw `x-api-name` in the `ApiKeyFilter` warning (log injection).
- **The report:** `specs/todo-28-trace-id/implementation-report.md`, in the shape of section 9.
- Then section 7.3 and 7.4.

## 7. Validation and test runs (no Pitest)

### 7.1 How to run builds

- **Only through the `ticket-build` skill.** Delegate each run to a haiku subagent with the prompt: "Read `.claude/skills/ticket-build/references/runner.md` and follow it. Command: ..."
- **Never** call `mvn` or `./mvnw` directly; never pass `-s`, `-gs` or `javax.net.ssl.*`.
- **Command form:** `bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 <step>... [-- <extra Maven args>]`.
- **Offline by default.** `--online` is allowed only for an artifact missing from `C:/maven/repository2`, and the reason goes into the report. `lib/trace` needs no new third-party artifact.
- **Docker:** must be running for `it` and `all`. If it is not, stop and tell the user; do not start or stop the Docker engine.
- **If a subagent dies** (API error), read the newest `.build-logs/*.log` summary lines before rerunning: the build may have finished.

### 7.2 Per work package

| WP | Runs | Must hold |
|---|---|---|
| 1 | `check unit -- -pl lib/trace -am` | `lib/trace` tests green, JaCoCo gate green, Enforcer green |
| 2, 3 | `check unit it -- -pl app/core-api,app/main-api,app/partner,app/ticket-api -am` | all tests green, contract tests unchanged |
| 4 | `check unit it -- -pl lib/core-api-client,lib/partner-api-client,lib/ticket-api-client,app/main-api,app/ticket-api -am` | client contract tests with the new cases green |
| 5 | `check unit it -- -pl app/core-api,app/main-api,app/ticket-api,app/journal-api -am` | the four `convertAndSend` tests unchanged and green; journal-api IT green |
| 6 | `check unit it -- -pl app/partner,app/ticket-api -am` | `ReconcilerTwoInstancesIT` green |
| 7 | `check unit it` (whole reactor, no system-test run needed: use `-- -pl '!app/system-test'` if the script accepts it, else the whole reactor) | every module green |
| 8, 9 | `all` | D28-8 |

If a `-pl` list does not work with the script, run the step without `-pl` and say so.

### 7.3 Final checks (after WP9)

1. **`ticket-build all`** is green by D28-8, and the new WP8 scenarios passed in that run.
2. **Contract files unchanged:** `git diff 42f2c46 -- ':(glob)**/src/test/resources/contract/**'` is empty (`42f2c46` is the branch head when this brief was written).
3. **No assertion weakened:** `git diff 42f2c46 -- '*Test.java' '*IT.java'` shows only new tests, new cases, and wiring (imports, `@Import`, constructor arguments). List every other change with its reason.
4. **No AspectJ, no tracing library:** each of these returns nothing:
   ```bash
   grep -rn "aspectj\|micrometer-tracing\|spring-boot-starter-aop" --include=pom.xml app lib
   grep -rn "@Aspect" --include=*.java app lib | grep -v /target/
   ```
5. **Wiring complete:**
   - `grep -rn "TraceWebConfiguration\|TraceAmqpConfiguration\|TraceSchedulingConfiguration" app/*/src/main` matches plan 5.2 exactly: web for 4 services, AMQP for 4, scheduling for 2;
   - `grep -rn "TraceIdRequestInterceptor" lib/*/src/main` hits the three client configurations.
6. **Log pattern:** `grep -L "%X{traceId:--}" $(find app -name logback.xml -not -path '*/target/*')` returns nothing.
7. **Coverage:** in the JaCoCo reports, every `hu/otp/trace` class with logic has 100% line and branch coverage. No new exclusion pattern exists in the root POM (`git diff 42f2c46 -- pom.xml` shows no JaCoCo or Pitest change).
8. **Smoke test:** section 7.4.

### 7.4 Smoke test with local JVMs (D28-9)

This test uses the developer's local database, `ts_dev_database`.

- **Never** run `docker compose down -v` (it deletes the data) and never `docker compose down`.
- Do not edit `tools/docker-compose.yml`.

1. **Infrastructure:**
   - in `tools`, `docker compose up -d`, which starts or keeps the existing MySQL and RabbitMQ containers;
   - wait until MySQL accepts connections;
   - if Flyway later refuses the schema (the "old init script" case of the README), stop and ask the user. Do not rebuild the database.
2. **Jars:** the WP9 `all` run has built them under `app/*/target/*.jar`.
3. **Start the five services** with Java 25 (`C:/java/openjdk-25.0.2/bin/java -jar ...`), each in the background:
   - core-api and partner with `--spring.profiles.active=local`;
   - stdout and stderr of each go to a file in the scratchpad (`smoke-<service>.log`);
   - wait for the `Started ... in ... seconds` line in each file.
4. **One purchase through main-api** (8082) with `x-trace-id: smoke-t28-<timestamp>`:
   - take the user id, token and card from the seed (`app/core-api/src/main/resources/db/seed/V1_1__seed_data.sql`) or the Postman collection;
   - pick a **free** seat from `GET /events/{id}/details` (T-24: the Postman default seat is sold in the seed);
   - record the answer status and the echoed `x-trace-id` header.
5. **Wait** until journal-api has logged "Journal entry stored", then `grep` the id in the five log files. Each file must contain at least one line with the id.
6. **Second request** without `x-trace-id`, for example the event list: the answer carries a generated UUID in `x-trace-id`, and main-api's log has it.
7. **Clean up:**
   - stop the five JVMs;
   - leave the compose containers running if they were running before step 1, otherwise `docker compose stop`.
   - The purchase changes the local data: one seat sold, one card debited. Record the transaction id, seat and card in the report; do not undo it by hand.

If the landscape cannot be started (port in use, Docker down, Flyway error), say so in the report and ask; do not skip silently.

## 8. When to stop and ask

- **A test would lose an assertion or change an expected value.**
- **A contract file would have to change,** or any OpenAPI or `swagger.json` change.
- **The infrastructure-role advisor does not work** (WP6 context test), and only AspectJ or a new dependency would.
- **The error-dispatch test of WP2 shows that the id is lost,** and only a design change of the filter would fix it.
- **A gate fails,** and only a new exclusion or a lower threshold would make it pass.
- **An `all` failure outside D28-8,** or a T-31 test failing in a way the T-31 analysis does not explain.
- **T-25 has landed on the branch** before or during the work (error bodies and clients change).
- **An environment failure:** Docker down, a missing artifact needing `--online` beyond `lib/trace`'s needs, a port in use, a Flyway error on the local database.
- **A design point of the plan that does not match the code** in a way that changes behavior.

## 9. Report at the end

Write `specs/todo-28-trace-id/implementation-report.md` (English), like `specs/todo-27-mapstruct/implementation-report.md`:

- **Per WP:** the commit hash, what changed, and the test counts from the `ticket-build` report.
- **The results of 7.3,** each item with its evidence.
- **The smoke test of 7.4:** the trace id, one matching line per service, and the data it changed.
- **Deviations from this brief,** each with its reason.
- **Open items:** the Pitest run (the user's), anything not verified, and any T-31 failure accepted by D28-8, with its evidence.
