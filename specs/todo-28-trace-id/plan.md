# T-28 plan: a trace id across the services

- Status: draft, version 2
  - Version 1: the user decided Q28-1 to Q28-4 (2026-12-04).
  - Version 2: fixes the gaps of [validation.md](validation.md); the user decided Q28-5 (2026-12-04).
- Date: 2026-12-04
- Source: [TODO.md T-28](../../TODO.md) (major)
- Door: two-way. The header is optional: a service without the change ignores it, and a service with the change generates an id when the header is missing. No ADR is needed.

## 1. Goal and scope

Goal: the log lines of one call carry the same trace id in every service it touches, so `grep <id>` over the logs of main-api, ticket-api, core-api, partner and journal-api returns the whole call.

In scope:

- inbound HTTP of the four REST services (core-api, main-api, partner, ticket-api);
- the RabbitMQ journal listener of journal-api;
- the scheduled jobs (ticket-api reconciler, partner expiry job);
- outbound REST through the three client libraries;
- every message sent through Boot's `RabbitTemplate`;
- the log pattern of every `logback.xml`;
- the minimum log lines that make every service show up in a call (section 5.4).

Out of scope:

- spans, timing and an exporter (Zipkin, OTLP);
- a per-row MDC key in the reconciler (it can be added later in the same way);
- writing the trace id into the database or the journal records;
- journal-api's actuator HTTP endpoints: they are operational, not part of a call, and are not filtered;
- the raw `x-api-name` value in `ApiKeyFilter`'s warning: a separate log-injection finding (section 9), not fixed here.

Accepted limits (written into the AsciiDoc):

- **Lines after the filter.** Tomcat logs an exception that escapes every `@RestControllerAdvice` (for example from actuator or springdoc) after the filter's `finally`, so that line has no id.
- **Container error handler.** The RabbitMQ container's own error handler runs outside the advised listener call, so its lines have no id. `QueueListener` catches every exception itself, so this does not happen today.

## 2. Current state (checked on 2026-12-04, corrected after validation)

| Area | Fact |
|---|---|
| Inbound HTTP | Controllers: core-api `PaymentController`, `TokenValidationController`; main-api `EventQueryController`, `ReservationController`; ticket-api `ReservationController`, `partnerquery/EventQueryController`; partner `SeatHoldController`, `query/EventQueryController`. No Spring Security. |
| Partner filter | `security/ApiKeyFilter` (a `OncePerRequestFilter` `@Component` with no order) answers 401 and logs a warning before any controller runs. |
| Exception handlers | Package-scoped `@RestControllerAdvice` exception handlers in every service. |
| RabbitMQ in | journal-api `QueueListener.listenJournalQueue(String)` (`@RabbitListener`, payload only, catches every exception itself). |
| RabbitMQ out | `lib/journal` `ExternalJournalService.save()` sends a `String` with `rabbitTemplate.convertAndSend(exchange, routingKey, raw)` on the caller's thread, through Boot's auto-configured `RabbitTemplate`. These tests capture the 3-argument call: `ExternalJournalServiceTest:67,90` and `JournalMessageFormatTest:52` in core-api, main-api and ticket-api. |
| Scheduled | ticket-api `reconciler/ReconcilerJob.reconcile()` and partner `hold/HoldExpiryJob.expireHolds()`, both `@Scheduled` + `@SchedulerLock`. ShedLock 7.12.0 defaults to `interceptMode = PROXY_METHOD` with order `Integer.MAX_VALUE` (checked in the bytecode). Its "Not executing" skip log is DEBUG under `net.javacrumbs`, which logs at INFO, so it is not visible. |
| Outbound REST | `lib/{core,partner,ticket}-api-client`: generated `restclient` clients. Each `*ClientConfiguration` builds its `RestClient` from `ApiClient.buildRestClientBuilder(mapper)`, a plain `RestClient.builder()`, so Boot `RestClientCustomizer` beans do not reach them. No interceptor today. |
| Thread hops | None in `src/main`: no `@Async`, executor, `CompletableFuture`, parallel stream or virtual threads. |
| Logging | Five identical main `logback.xml` (core-api, journal-api, main-api, partner, ticket-api) and two test ones (core-api, partner) with `${TIMESTAMP} [%thread] %level %logger.%method:%line - %msg%n`. `hu.otp` logs at DEBUG, root at INFO. |
| Log readers | `ReconciliationHandlerTest`, `ReservationLockServiceImplTest` and `ReconcilerTwoInstancesIT` (`contains` or substring count); `TokenValidationServiceImplTest:70-81` (`ListAppender`, formatted message); system-test `ServiceContainer` (`Wait.forLogMessage(".*Started .* in .* seconds.*")`) and `ContainerLogs`. None depends on the line prefix. |
| Log lines per call | main-api writes only `warn`/`error` (`ReservationController:83`, `MainApiExceptionHandler`); journal-api writes only `trace` and `error` (`QueueListener:21,26`). A successful purchase leaves no line in either. |
| Component scan | main-api and ticket-api scan `@ComponentScan("hu.otp.ticket.service.*")`; the other apps scan their own package. |
| Dependencies | No module has AOP or Micrometer Tracing. Actuator is in every app. `spring-aop` is on every app's classpath through `spring-context`. |
| Module boundaries | `app/pom.xml:32-36` gives every app `lib/common`. The client libraries do not depend on `lib/common`. |
| Error ids | Every 500 body carries a random `ErrorMessage.id` (`BaseExceptionHandler`; `MainApiExceptionHandler:41`), which is not logged together with anything else. |
| System test | `Api.send` and its `Answer` record carry no headers. The journal hop is asynchronous (`Waits` helper exists). `Landscape` runs an A and a B instance per service. |

KB rules that apply:

- **JAVA-LOG-001:** correlation ids go through the MDC; no secrets in logs; business events are logged.
- **BAS-COMMON-003:** technical failures carry a correlation id.
- **ARCH-LAYER-001:** inbound adapters set up or propagate the correlation context.
- **`java/basics.md`:** propagation across REST and messaging.
- **TEST-SCOPE-001:** new code has 100% line and branch coverage.
- **MAVEN-MODULE-001:** declare only the dependencies a module uses.
- **JAVA-LOG-002:** its enterprise log4j2 and `ESL_CONTEXT` details are not applied (project CLAUDE.md).

## 3. Independence from the other TODOs

This plan starts from the current `master` and needs no other TODO first.

- **T-25 (contract-first):** the header is read by a filter and an interceptor, not by operation signatures, so no OpenAPI document or generated interface changes. Both plans touch the three `*ClientConfiguration` classes and partner's `ApiKeyFilter` area. That is a merge-order matter, not a dependency: step 4 adds one interceptor line wherever the `RestClient` is built.
- **T-29 (BigDecimal), T-27 (MapStruct):** no overlap.
- **T-23 (header case):** the filter reads the header through `HttpServletRequest.getHeader`, which ignores case.
- **T-24 (Postman):** both edit the Postman collection. Whichever lands second rebases its edit.

## 4. Decisions

### 4.1 Decided

| ID | Decision | Source |
|---|---|---|
| D28-1 | Own header `x-trace-id`; MDC key `traceId`. | user, 2026-12-04 |
| D28-2 | Every entry point sets the MDC key and, in `finally`, restores the value that was there before (normally none). So a nested call, for example a test or an endpoint that runs a `@Scheduled` method directly, gets its old id back. | TODO T-28, validation G7 |
| D28-3 | A new module `lib/trace` with the Java package `hu.otp.trace`. The package is outside main-api's and ticket-api's `hu.otp.ticket.service.*` component scan, so only explicit `@Import`s load its configurations. It is inside `hu/otp/**`, so JaCoCo and Pitest cover it. It is a separate module, not `lib/common`, because the client libraries must not depend on `lib/common` (`BaseExceptionHandler`, springdoc). | this plan, validation G2 and G4 |
| D28-4 | No thread-hop support now; there is no hop. A future executor gets a `TaskDecorator` that copies the MDC; `knowledge/` records this as a rule. | this plan |
| D28-5 | The scheduled jobs use Spring AOP, not AspectJ: an `Advisor` with an `AnnotationMatchingPointcut` on `@Scheduled` and a `MethodInterceptor`, the same model as the listener advice. `spring-aop` is already on the classpath, so no `spring-boot-starter-aspectj` dependency is needed and nothing can fail for a missing AspectJ. This is the AOP of the decided direction (Q28-1) in its lightest form. | validation N1 |
| D28-6 | The id of a 500 answer: `BaseExceptionHandler` and `MainApiExceptionHandler` log their random `ErrorMessage.id` in the same `error` line, which carries the trace id. A reported error id then leads to the trace id. | validation G11 |

### 4.2 Decided by the user (2026-12-04)

| ID | Question | Decision |
|---|---|---|
| Q28-1 | Mechanism for inbound HTTP | A `OncePerRequestFilter` first in the chain for HTTP; AOP only where there is no filter: the scheduled jobs (D28-5) and the RabbitMQ listener. |
| Q28-2 | May main-api accept an `x-trace-id` sent by an outside client? | Yes, if it is well-formed; an invalid value is replaced. |
| Q28-3 | Accepted format | `[A-Za-z0-9._-]{1,64}`; generated ids are random UUIDs. |
| Q28-4 | Echo the id in every HTTP response | Yes, in `x-trace-id`. Only accepted or generated values are echoed, so a CR/LF can never reach a response header. |

### 4.3 Decided by the user (2026-12-04, after validation)

| ID | Question | Decision |
|---|---|---|
| Q28-5 | Should ticket-api send `x-trace-id` to partner, a simulated external system? With Q28-2 the value may have been chosen by an outside client. | Yes, partner gets the header. The value is format-checked, carries no data, and makes partner's log lines part of the call. For a real third party it would be a per-integration decision; the partner client configuration keeps the interceptor in one line, so dropping it is trivial. |

## 5. Design

### 5.1 `lib/trace` module (`hu.otp.trace`)

| Class | Responsibility |
|---|---|
| `TraceIds` | Constants `HEADER = "x-trace-id"` and `MDC_KEY = "traceId"`. `String accept(String candidate)`: the candidate if it matches Q28-3, otherwise a new UUID. `String current()`. `Scope open(String id)`: puts the id and returns an `AutoCloseable` that restores the previous value (D28-2). All MDC handling is in `Scope`, so it is tested in one place. |
| `TraceIdFilter extends OncePerRequestFilter` | Reads the header and resolves it with `accept`. Stores the id in a request attribute, so the error dispatch reuses it. Opens a `Scope`, sets the response header, runs the chain, and logs one DEBUG summary line (method, path, status, duration ms) before the scope closes. `shouldNotFilterErrorDispatch()` returns `false`; on the error dispatch it takes the id from the attribute and writes no second summary. |
| `TraceIdRequestInterceptor implements ClientHttpRequestInterceptor` | Adds `x-trace-id` from the MDC when present; sends nothing without one. |
| `TraceIdMessagePostProcessor implements MessagePostProcessor` | Sets the AMQP header `x-trace-id` from the MDC when present. |
| `TraceIdListenerAdvice implements MethodInterceptor` | Advice for the listener container. It reads the header of the incoming `Message` (`ContainerDelegate.invokeListener(Channel, Object)` receives the `Message` on the listener thread, checked in spring-rabbit 4.1.3), resolves it with `accept`, and opens a `Scope`. |
| `ScheduledTraceInterceptor implements MethodInterceptor` | Opens a `Scope` with a new UUID per invocation (D28-5). |
| `TraceWebConfiguration` | A `FilterRegistrationBean<TraceIdFilter>` with order `Ordered.HIGHEST_PRECEDENCE`, dispatcher types `REQUEST` and `ERROR`. Boot's `OrderedCharacterEncodingFilter` has the same order; the two do not depend on each other, so their relative order does not matter. |
| `TraceAmqpConfiguration` | A `RabbitTemplateCustomizer` bean that calls `addBeforePublishPostProcessors(new TraceIdMessagePostProcessor())`, so every send through Boot's `RabbitTemplate` carries the header and `lib/journal` stays unchanged (validation G3). Also a `ContainerCustomizer<SimpleMessageListenerContainer>` bean that sets the advice chain to `TraceIdListenerAdvice`. |
| `TraceSchedulingConfiguration` | A `DefaultPointcutAdvisor(AnnotationMatchingPointcut.forMethodAnnotation(Scheduled.class), new ScheduledTraceInterceptor())` with order `Ordered.HIGHEST_PRECEDENCE`. It runs outside ShedLock's advice (order `Integer.MAX_VALUE`), so every log line of a round, ShedLock's included, carries the round's id. |

Limits of the `ContainerCustomizer` (written into the class as a `NOTE:`):

- `setAdviceChain` replaces the whole chain. If listener retry is enabled later, its advice must be added to the same customizer.
- Boot applies a `ContainerCustomizer` of a container type only if it is the only one. A second bean of the same type disables both.

Dependencies of `lib/trace`:

- `spring-webmvc`, `jakarta.servlet-api` (provided), `slf4j-api`, `spring-aop`;
- `spring-rabbit` and `spring-boot-amqp` as `optional`.

No AspectJ dependency (D28-5). The client libraries depend on `lib/trace`.

### 5.2 Wiring per service

| Service | `@Import` | Inbound | Outbound | Jobs |
|---|---|---|---|---|
| main-api | `TraceWebConfiguration`, `TraceAmqpConfiguration` | filter; accepts a valid client id | core and ticket clients: interceptor; RabbitMQ: post-processor | none |
| ticket-api | web, AMQP, scheduling | filter | core and partner clients: interceptor (partner per Q28-5); RabbitMQ: post-processor | reconciler |
| core-api | web, AMQP | filter | RabbitMQ: post-processor | none |
| partner | web, scheduling | filter, before `ApiKeyFilter` | none | expiry job |
| journal-api | AMQP | listener advice | none | none |

### 5.3 Log format

All seven `logback.xml` files change to:

```
${TIMESTAMP} [%thread] [%X{traceId:--}] %level %logger.%method:%line - %msg%n
```

ticket-api, main-api and journal-api get a test `logback.xml` with the same pattern, so a test can check the pattern of every service. A shared `<include>` is not used: each service keeps its own configuration file, which is the current convention.

### 5.4 Log lines that make a call visible

- Every service writes `TraceIdFilter`'s DEBUG summary line per request, which covers main-api.
- journal-api `JournalServiceImpl` logs one INFO line "Journal entry stored" with the journal type (a business event, JAVA-LOG-001; no content, which may hold personal data).
- These are the only new log lines; the rest of the call is already logged.

## 6. Steps

Every build goes through `ticket-build` in a subagent.

**Step 0: spike.** One open item: does `shouldNotFilterErrorDispatch=false` see the error dispatch with the request attribute of the first dispatch (Servlet spec, plausible)? Use a throw-away test.

Already settled by the validation:

- the listener advice receives the `Message`;
- ShedLock's order.

Done when: the answer is recorded in section 9.

**Step 1: `lib/trace` module, `TraceIds` and `Scope`.**

- Changes: the new module in `lib/pom.xml`; dependencies as in 5.1; Checkstyle, JaCoCo and Pitest as in `lib/common`.
- Tests (`TraceIdsTest`):
  - accepted: a UUID, 32 hex characters, 64 characters, `.`, `_`, `-`;
  - replaced by a new UUID: null, blank, 65 characters, CR, LF, `%`, a space, non-ASCII;
  - `Scope` restores the previous value, also nested and after an exception.
- Done when: the module builds, with 100% line and branch coverage (TEST-SCOPE-001) and the Pitest threshold of 97% or more.

Pitest's `avoidCallsTo org.slf4j` leaves `MDC.put` and `MDC.remove` unmutated. The restore logic therefore sits in its own branches around those calls, and the `Scope` tests assert the MDC state directly.

**Step 2: inbound HTTP filter.**

- Changes: `TraceIdFilter`, `TraceWebConfiguration`, `@Import` in core-api, main-api, partner and ticket-api.
- Tests (unit, `MockHttpServletRequest`):
  - the id is in the MDC inside the chain, and the old value is back after it, also when the chain throws;
  - an invalid header gets a new id, and the response header carries the accepted or generated id;
  - the error dispatch keeps the id and writes no second summary line;
  - the summary line is written at DEBUG with status and duration.
- Context test: main-api's application context starts, which proves that the `@Import`s work and nothing scans `hu.otp.trace`.
- Done when: the existing contract tests pass unchanged (the response header is new; the contract files hold bodies).

**Step 3: partner filter order.**

- Test: a partner slice test sends a wrong API key with a known `x-trace-id`. The answer is 401, and the `ApiKeyFilter` warning, captured with a logback `ListAppender`, has that id in its MDC map.
- Done when: `ApiKeyFilter` rejections are traceable.

**Step 4: outbound REST.**

- Changes: `TraceIdRequestInterceptor`; one `.requestInterceptor(new TraceIdRequestInterceptor())` in `CoreApiClientConfiguration`, `PartnerApiClientConfiguration` (per Q28-5) and `TicketApiClientConfiguration`; the client libraries depend on `lib/trace`.
- Tests: each `*ClientContractTest` (WireMock) gets one case. With the MDC set, the request carries `x-trace-id` once; with the MDC empty, no header.
- Done when: all three clients propagate.

**Step 5: RabbitMQ.**

- Changes: `TraceIdMessagePostProcessor`, `TraceIdListenerAdvice`, `TraceAmqpConfiguration`, `@Import` in main-api, ticket-api, core-api and journal-api. `lib/journal` does not change.
- Tests:
  - unit tests of the post-processor and the advice: header set or read, a generated id without a header, the previous MDC value restored, also after an exception;
  - core-api's `JournalMessageFormatTest` (or a new test next to it) with the real `RabbitTemplate` and the customizer: a sent message carries the header;
  - the journal-api IT (RabbitMQ in Testcontainers): a message with a header produces the "Journal entry stored" line with that id.
- Done when: the journal path propagates; the four existing `convertAndSend` tests pass unchanged.

**Step 6: scheduled jobs.**

- Changes: `ScheduledTraceInterceptor`, `TraceSchedulingConfiguration`, `@Import` in ticket-api and partner.
- Tests:
  - the advisor with a proxied test bean: a different id per invocation; a caller's id restored after a direct call (D28-2);
  - `ReconcilerTwoInstancesIT` keeps passing, and the log lines of one round share one id.
- Done when: every job round has its own id.

**Step 7: log pattern and log lines.**

- Changes:
  - the seven `logback.xml` files and three new test ones;
  - the journal-api "Journal entry stored" line;
  - the error-id logging of D28-6.
- Tests:
  - one test per service, in its own test module, asserts that a captured line contains `[<id>]`;
  - the existing log readers pass;
  - `BaseExceptionHandler`'s test asserts that the error line holds the `ErrorMessage.id`.
- Done when: every line of every service shows the id or `[-]`.

**Step 8: end-to-end proof.**

- Changes in `app/system-test`:
  - `Api.send` takes optional request headers, and `Answer` exposes the response headers;
  - a scenario buys a seat through main-api with a known `x-trace-id`;
  - it waits with `Waits` until the journal entry exists;
  - it reads the logs of the A and B instances of all five services (`ContainerLogs`) and asserts that their union contains the id for each service.
- A second case without the header takes main-api's echoed id and asserts the same.
- Done when: both cases pass locally with Docker.

**Step 9: documentation.**

- AsciiDoc (Hungarian, like the rest of it): the header, its format, the echo, how to search the logs, the accepted limits of section 1, the error-id relationship (D28-6).
- Postman: an optional `x-trace-id` header on main-api requests, rebased on T-24 if that landed first.
- `docs/frontend/frontend-brief.md`: move the T-28 row of section 4.5 into the API description (the `x-trace-id` response header, the accepted request format, the dev proxy passing it through).
- `knowledge/`: the MDC-copy rule for future executors (D28-4).
- `TODO.md`: T-28 done after step 10; a new finding for the raw `x-api-name` in the `ApiKeyFilter` log.
- Done when: the documentation review finds no statement that contradicts the code.

**Step 10: verification.** Section 8.

## 7. Rollout and rollback

- **Any deploy order works.** An old service ignores the header. A new service behind an old one generates its own id; that hop is not linked, but nothing breaks.
- **Several pods:** no shared state; the id travels with the request or the message.
- **Rollback:** redeploy the previous version; no data and no schema change.
- **Log format:** the change affects anyone who parses the logs. In the repository nothing depends on the prefix (section 2); an outside log shipper must be told.

## 8. Verification (Definition of Done)

- `ticket-build all` with Docker is green. `lib/trace` has 100% line and branch coverage; JaCoCo's 97% holds for the changed classes.
- Pitest of 97% or more on `lib/trace` and the changed modules runs once, after everything else is green.
- The system-test scenario of step 8 passes.
- Every contract test passes with unchanged contract files.
- Compose smoke test: one purchase and one `grep` for the id over `docker compose logs` returns lines from all five services.

## 9. Risks and open points

| Item | Status | Handling |
|---|---|---|
| The error dispatch reuses the request attribute | plausible (`OncePerRequestFilter` clears its marker in `finally`) | Step 0 and a step 2 test. |
| A future thread hop silently loses the id | residual risk | D28-4 knowledge rule; a review item for every new executor. |
| A caller-chosen id mixes unrelated calls in the logs | accepted (Q28-2) | Only well-formed values are accepted. The id is a log key, not a security boundary. |
| A later listener retry advice or a second container customizer | residual risk | `NOTE:` in `TraceAmqpConfiguration` (5.1). |
| Lines without an id: Tomcat after the filter, the container error handler | accepted | Documented (section 1). |
| `ApiKeyFilter` logs the raw `x-api-name` (log injection) | out of scope | A new TODO (step 9). |
| Alternative not chosen: Micrometer Tracing with a baggage field `x-trace-id` | considered | It needs a tracer bridge and the three clients rewired onto Boot's `RestClient.Builder`. It has no fallback id for a missing header and no automatic id for `@Scheduled`. Reconsider when spans or an exporter become a requirement. |
