# T-28 plan: a trace id across the services

- Status: draft; the open questions of section 4.2 were decided by the user on 2026-12-04
- Date: 2026-12-04
- Source: [TODO.md T-28](../../TODO.md) (major)
- Door: two-way. The header is optional; a service without the change ignores it, and a service with the change generates an id when the header is missing. No ADR is needed. An ADR is only needed if Q28-1 picks Micrometer Tracing, because that adds a framework.

## 1. Goal and scope

Goal: the log lines of one call carry the same trace id in every service it touches, so `grep <id>` over the logs of main-api, ticket-api, core-api, partner and journal-api returns the whole call.

In scope:

- Inbound HTTP of the four REST services (core-api, main-api, partner, ticket-api).
- The RabbitMQ journal listener of journal-api.
- The scheduled jobs: the ticket-api reconciler and the partner expiry job.
- Outbound REST through the three client libraries.
- The journal messages sent through `lib/journal`.
- The log pattern of every `logback.xml`.

Out of scope:

- Spans, timing and an exporter (Zipkin, OTLP).
- A per-row MDC key in the reconciler, for example the transaction id. It can be added later in the same way; it is left out so the log pattern changes only once.
- Writing the trace id into the database or the journal records.

## 2. Current state (checked on 2026-12-04)

| Area | Fact |
|---|---|
| Inbound HTTP | Controllers: core-api `PaymentController`, `TokenValidationController`; main-api `EventQueryController`, `ReservationController`; ticket-api `ReservationController`, `partnerquery/EventQueryController`; partner `SeatHoldController`, `query/EventQueryController`. |
| Partner filter | `security/ApiKeyFilter` (a `OncePerRequestFilter` `@Component` with no order) answers 401 and logs a warning before any controller runs. |
| Exception handlers | Each service has `@RestControllerAdvice` exception handlers. |
| RabbitMQ in | journal-api `QueueListener.listenJournalQueue(String)` (`@RabbitListener`, payload only, catches every exception itself). |
| RabbitMQ out | `lib/journal` `ExternalJournalService.save()` sends a `String` with `rabbitTemplate.convertAndSend(exchange, routingKey, raw)`, on the caller's thread. The `RabbitTemplate` is Boot's auto-configured one. |
| Scheduled | ticket-api `reconciler/ReconcilerJob.reconcile()` and partner `hold/HoldExpiryJob.expireHolds()`, both `@Scheduled` + `@SchedulerLock`. ShedLock runs in its default proxy mode, so the job beans are already AOP proxies (inferred from ShedLock's documented default). |
| Outbound REST | `lib/{core,partner,ticket}-api-client`: generated `restclient` clients. Each `*ClientConfiguration` builds its `RestClient` from `ApiClient.buildRestClientBuilder(mapper)`, which is a plain `RestClient.builder()`. So Boot `RestClientCustomizer` beans and Boot tracing do not reach them. No interceptor exists today. |
| Thread hops | None in the request paths: no `@Async`, executor, `CompletableFuture`, parallel stream or virtual threads. MDC is per thread, so nothing is lost today. |
| Logging | Five identical main `logback.xml` (core-api, journal-api, main-api, partner, ticket-api) and two test ones (core-api, partner) with the pattern `${TIMESTAMP} [%thread] %level %logger.%method:%line - %msg%n`. |
| Log assertions | `ReconciliationHandlerTest`, `ReservationLockServiceImplTest` and `ReconcilerTwoInstancesIT` assert with `contains` or substring counting, so a longer prefix does not break them. Nothing else parses logs. |
| Dependencies | No module has AOP or Micrometer Tracing. Actuator is in every app. Spring Boot 4.1.3 renamed `spring-boot-starter-aop` to `spring-boot-starter-aspectj` (Boot 4.0 migration guide). |
| Module boundaries | The client libraries and partner do not depend on `lib/common`. `lib/journal` depends on `lib/common`. Header constants live in `lib/common` `Const` (`X_USER_TOKEN`) or locally. |

KB rules that apply:

- **JAVA-LOG-001:** correlation ids go through the MDC; no secrets in logs.
- **BAS-COMMON-003:** technical failures carry a correlation id.
- **ARCH-LAYER-001:** inbound adapters set up or propagate the correlation context.
- **`java/basics.md` (propagation):** the correlation context is propagated across REST and messaging.
- **JAVA-LOG-002:** its log4j2 and `ESL_CONTEXT` details presuppose the enterprise platform and are not applied (project CLAUDE.md).

## 3. Independence from the other TODOs

This plan starts from the current `master` and needs no other TODO first.

- **T-25 (contract-first):** the header is read by a filter and an interceptor, not by controller signatures, so no OpenAPI document or generated interface changes. If T-25 lands first, the three `*ClientConfiguration` classes may have moved or changed. Step 4 adds one interceptor line wherever the `RestClient` is built.
- **T-29 (BigDecimal):** no overlap.
- **T-27 (MapStruct):** no overlap.
- **T-23 (header case):** the filter reads the header through `HttpServletRequest.getHeader`, which ignores case. It does not depend on the T-23 fix.

## 4. Decisions

### 4.1 Decided

| ID | Decision | Source |
|---|---|---|
| D28-1 | Own header `x-trace-id`; MDC key `traceId`. | user, 2026-12-04 |
| D28-2 | The MDC is filled at every entry point and cleared in `finally`. | TODO T-28 |
| D28-3 | A new small module `lib/trace` holds everything shared: constants, id validation and generation, the servlet filter, the REST interceptor, the AMQP post-processor and advice, and the scheduled aspect. The apps and the client libraries depend on it. It is not put in `lib/common`, because partner and the client libraries do not depend on `lib/common` today, and pulling `BaseExceptionHandler` and springdoc into them adds coupling. | this plan |
| D28-4 | No thread-hop support now: there is no hop to support. A future executor gets a `TaskDecorator` that copies the MDC. This is written into `knowledge/` as a rule. | this plan |

### 4.2 Decided by the user (2026-12-04)

| ID | Question | Decision |
|---|---|---|
| Q28-1 | Mechanism for inbound HTTP. An aspect around the controller methods does not see `ApiKeyFilter`'s 401 log or the error dispatch. | As recommended: a `OncePerRequestFilter` at `Ordered.HIGHEST_PRECEDENCE` for HTTP; AOP (aspect or listener advice) only where there is no filter: the scheduled jobs and the RabbitMQ listener. |
| Q28-2 | Trust boundary: may main-api accept an `x-trace-id` sent by an outside client? | Yes, if it is well-formed. A client can then quote its own id in a complaint. An invalid value is replaced, so there is no log injection. |
| Q28-3 | Accepted format. | `[A-Za-z0-9._-]{1,64}`. This covers UUIDs and W3C trace ids, so a later gateway can pass its own. Generated ids are random UUIDs. |
| Q28-4 | Should every HTTP response echo the id in `x-trace-id`? | Yes. A caller can report the id of a failed call, including 202 (20999) and 500 answers. |

## 5. Design

### 5.1 `lib/trace` module

| Class | Responsibility |
|---|---|
| `TraceIds` | Constants `HEADER = "x-trace-id"` and `MDC_KEY = "traceId"`. `String accept(String candidate)`: returns the candidate if it matches the accepted format (Q28-3), otherwise a new UUID. `String current()`: the MDC value or null. |
| `TraceIdFilter extends OncePerRequestFilter` | Reads the header and resolves it with `accept`. It stores the id in a request attribute, so the error dispatch reuses the same id. It puts the id into the MDC, sets the response header (Q28-4), calls the chain, and removes the MDC key in `finally`. `shouldNotFilterErrorDispatch()` returns `false`, and on the error dispatch the filter takes the id from the request attribute. |
| `TraceIdRequestInterceptor implements ClientHttpRequestInterceptor` | Adds `x-trace-id` from the MDC when present. With no MDC value it sends nothing, and the receiver generates an id. |
| `TraceIdMessagePostProcessor implements MessagePostProcessor` | Sets the AMQP header `x-trace-id` from the MDC when present. |
| `TraceIdListenerAdvice implements MethodInterceptor` | Goes into the advice chain of the listener container factory. It reads the header of the incoming `Message`, resolves it with `accept`, fills the MDC and clears it in `finally`. It covers every listener, without touching the `QueueListener` signature. |
| `ScheduledTraceAspect` | `@Around("@annotation(org.springframework.scheduling.annotation.Scheduled)")`. It runs at `@Order(Ordered.HIGHEST_PRECEDENCE)` so that it wraps ShedLock's advice and ShedLock's own log lines carry the id. It sets a new UUID per round and clears it in `finally`. |
| `TraceWebConfiguration`, `TraceAmqpConfiguration`, `TraceSchedulingConfiguration` | Plain `@Configuration` classes that each app `@Import`s explicitly. A service imports only what it uses: journal-api imports AMQP only, and partner imports web and scheduling. There is no auto-configuration magic. |

Dependencies of `lib/trace`, versions managed by the Boot parent:

- `spring-web`, `jakarta.servlet-api` (provided), `slf4j-api`;
- `spring-rabbit` as `optional`;
- `spring-boot-starter-aspectj` as `optional`.

Each app adds the optional ones it needs. `spring-boot-starter-aspectj` is added only to ticket-api and partner.

### 5.2 Wiring per service

| Service | Inbound | Outbound | Jobs |
|---|---|---|---|
| main-api | filter (accepts a valid client id, Q28-2) | core and ticket clients: interceptor; journal: post-processor | none |
| ticket-api | filter | core and partner clients: interceptor; journal: post-processor | reconciler: aspect |
| core-api | filter | journal: post-processor | none |
| partner | filter, ordered before `ApiKeyFilter` | none | expiry job: aspect |
| journal-api | listener advice | none | none |

`ApiKeyFilter` gets no order change; the trace filter's `HIGHEST_PRECEDENCE` puts it first. Step 3 checks the order in a test.

### 5.3 Log format

All seven `logback.xml` files (the five main ones and the core-api and partner test ones) change to:

```
${TIMESTAMP} [%thread] [%X{traceId:--}] %level %logger.%method:%line - %msg%n
```

A line without an id shows `[-]`.

## 6. Steps

Every build goes through `ticket-build` in a subagent. The first build that resolves `spring-boot-starter-aspectj` 4.1.3 needs `--online`, because the local repository has only 4.1.0.

**Step 0: spike (no production code).** Check the unverified assumptions in section 9 with a throw-away test in the scratchpad or a test class that is deleted afterwards:

- (a) the listener container advice chain receives the `Message`;
- (b) ShedLock proxy mode and the aspect order;
- (c) `shouldNotFilterErrorDispatch=false` sees the error dispatch with the same request attribute.

Result: confirmed or corrected design notes in this plan.

**Step 1: `lib/trace` module and `TraceIds`.**

- Changes: new module in `lib/pom.xml`, managed versions, Checkstyle, JaCoCo and Pitest as in `lib/common`.
- Tests: `TraceIdsTest` accepts a UUID, a 32-hex id and a 64-character id. It replaces null, blank, 65 characters, CR/LF and `%` with a new UUID.
- Done when: the module builds with the gates.

**Step 2: inbound HTTP filter.**

- Changes: `TraceIdFilter`, `TraceWebConfiguration` (a `FilterRegistrationBean` at `HIGHEST_PRECEDENCE`, dispatcher types `REQUEST` and `ERROR`), `@Import` in core-api, main-api, partner and ticket-api.
- Tests (unit, `MockHttpServletRequest`):
  - the MDC holds the id inside the chain and is empty after it, also when the chain throws;
  - an invalid header gets a new id;
  - the response header is set;
  - the error dispatch keeps the id.
- Done when: the existing contract tests pass unchanged. The response header is new, and the contract files hold bodies only.

**Step 3: partner filter order.**

- Tests: a `@WebMvcTest` or slice test in partner. A request with a wrong API key gets 401, and the captured `ApiKeyFilter` warning carries the sent trace id (logback `ListAppender` reading the MDC map).
- Done when: `ApiKeyFilter` rejections are traceable.

**Step 4: outbound REST.**

- Changes: `TraceIdRequestInterceptor`. One `.requestInterceptor(new TraceIdRequestInterceptor())` in each of `CoreApiClientConfiguration`, `PartnerApiClientConfiguration` and `TicketApiClientConfiguration`. The client libraries depend on `lib/trace`.
- Tests: each `*ClientContractTest` (WireMock) gets one case. With the MDC set, the request carries `x-trace-id`; with the MDC empty, it carries no header.
- Done when: all three clients propagate.

**Step 5: RabbitMQ.**

- Changes: `ExternalJournalService.save()` calls the `convertAndSend(exchange, routingKey, raw, postProcessor)` overload. `TraceAmqpConfiguration` registers `TraceIdListenerAdvice` on the listener container factory through Boot's container factory customization. Step 0 confirms the hook, for example a `ContainerCustomizer<SimpleMessageListenerContainer>` setting the advice chain.
- Tests:
  - `ExternalJournalServiceTest`: the header is set from the MDC.
  - Unit test of the advice: the MDC is filled from the header, a new id is generated without one, and the MDC is cleared after an exception.
  - The journal-api IT with RabbitMQ in Testcontainers: a message with the header produces a log line with that id.
- Done when: the journal path propagates.

**Step 6: scheduled jobs.**

- Changes: `ScheduledTraceAspect`, `TraceSchedulingConfiguration` (`@EnableAspectJAutoProxy` is not needed with the starter), `@Import` in ticket-api and partner.
- Tests:
  - unit test of the aspect with a proxied test bean: a different id per invocation, and the MDC empty afterwards;
  - `ReconcilerTwoInstancesIT` keeps passing; a round's log lines share one id.
- Done when: every job round has its own id, also in ShedLock's skip logs.

**Step 7: log pattern.**

- Changes: the seven `logback.xml` files.
- Tests: the existing `CapturedOutput` assertions (substring based) pass. One test asserts that a captured line contains `[<id>]`.
- Done when: every line shows the id or `[-]`.

**Step 8: end-to-end proof.**

- Changes: a system-test scenario (`app/system-test`): one purchase through main-api with a known `x-trace-id`. It reads the container logs of all five services (`container.getLogs()`) and asserts that each contains the id. A second case without the header asserts that main-api's response header holds a generated id that appears in all logs.
- Done when: the scenario passes locally with Docker.

**Step 9: documentation.**

- AsciiDoc: the header, the accepted format, the echo, and how to search the logs.
- Postman: an optional `x-trace-id` header on main-api requests.
- `knowledge/`: the MDC-copy rule for future executors (D28-4).
- `TODO.md`: T-28 marked done after verification.

## 7. Rollout and rollback

- Any deploy order works. An old service ignores the header. A new service downstream of an old one generates its own id, so that hop is not linked, but nothing breaks.
- Several pods: no shared state; the id travels with the request.
- Rollback: redeploy the previous version. There is no data and no schema change.
- The log format change affects anyone who parses the logs. None exist in the repository (checked); an outside log shipper must be told.

## 8. Verification (Definition of Done)

- `ticket-build all` with Docker is green. JaCoCo 97% holds for `lib/trace` and the changed classes. Pitest runs at the end of the TODO (M8 of the FEAT-01 phases).
- The system-test scenario of step 8 passes.
- Every contract test passes with unchanged contract files.
- A compose smoke test: one purchase and one `grep` for the id over `docker compose logs` returns lines of all five services.

## 9. Risks and unverified assumptions

| Item | Status | Handling |
|---|---|---|
| The listener container advice chain sees the `Message` and runs on the listener thread | inferred (Spring AMQP advice chain) | Step 0. Fallback: a `@Header(name = "x-trace-id", required = false)` parameter on `QueueListener` with `try/finally`. |
| ShedLock uses proxy mode, and the aspect order puts the trace aspect outside it | inferred | Step 0. If ShedLock runs in scheduler mode, the aspect still wraps the method, and only ShedLock's skip log loses the id (accepted). |
| An error dispatch reuses the request attribute | inferred (Servlet spec) | Step 0 and a step 2 test. |
| A future thread hop silently loses the id | residual risk | D28-4 knowledge rule; a review item for every new executor. |
| A caller-chosen id mixes unrelated calls in the logs (Q28-2) | accepted if Q28-2 is "yes" | Only well-formed values are accepted. The id is a log key, not a security boundary. |
| Alternative not chosen: Micrometer Tracing with a baggage field `x-trace-id` | considered | It needs a tracer bridge and the three clients rewired onto Boot's `RestClient.Builder`. It has no fallback id for a missing header and no automatic id for `@Scheduled`. It is heavier than about six small classes for one header. Reconsider when spans or an exporter become a requirement. |
