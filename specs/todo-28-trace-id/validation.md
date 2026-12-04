# T-28 plan validation (2026-12-04)

The plan was reviewed adversarially by an independent reviewer (subagent) with read-only access to the code, the knowledge base and the library bytecode. I then re-checked the marked items in the code.

Status legend:

- **V:** verified by the reviewer.
- **V2:** re-checked by me.
- **S:** suspected.

## Gaps

| # | Sev. | Plan part | Gap | Fix to the plan | Status |
|---|---|---|---|---|---|
| G1 | major | step 8, §8, TODO done-when | main-api and journal-api write no INFO or DEBUG line on a successful purchase. main-api logs only `warn`/`error`; journal-api logs `trace` and `error` only, and `hu.otp` is DEBUG. The end-to-end check "each container log contains the id" cannot pass. | Add log lines: a DEBUG request summary in `TraceIdFilter` (method, path, status, duration) and an INFO "journal stored" line in journal-api. | V, V2 |
| G2 | major | D28-3, §5.1 | `@ComponentScan("hu.otp.ticket.service.*")` in main-api and ticket-api picks up every `Trace*Configuration` in a `hu.otp.ticket.service.trace` package. That voids "import only what you use"; main-api would load the scheduled aspect without AspectJ on its classpath. | Name a package outside the scan but inside the gates (for example `hu.otp.trace`). Add a test that main-api's context starts without AspectJ. | V, V2 |
| G3 | major | step 5 | Changing `ExternalJournalService` breaks four tests that capture the 3-argument `convertAndSend`: three `JournalMessageFormatTest` classes and `ExternalJournalServiceTest`. It also needs a `lib/journal` → `lib/trace` dependency the plan does not list. | Use a `RabbitTemplateCustomizer` bean that calls `addBeforePublishPostProcessors(new TraceIdMessagePostProcessor())`. `lib/journal` and its tests then stay unchanged, and every send through Boot's `RabbitTemplate` is covered. | V, V2 |
| G4 | minor | §2, D28-3 | Wrong fact: partner depends on `lib/common` (`app/pom.xml:32-36` adds it to every app). Only the client libraries are free of it. The decision for a separate module still holds (client libraries, aspect isolation), but the rationale must change. | Correct the text. | V, V2 |
| G5 | minor | step 0b, §9, step 6 | ShedLock 7.12.0 defaults to `PROXY_METHOD` with order `Integer.MAX_VALUE`, so an aspect at `HIGHEST_PRECEDENCE` is the outer one, and step 0b is answered. ShedLock's skip log is DEBUG under `net.javacrumbs`, while root is INFO, so "also in ShedLock's skip logs" is unobservable. | Drop 0b and that criterion, or raise the logger in the test. | V |
| G6 | minor | step 5 | `setAdviceChain` replaces the whole chain; a later retry advice would be dropped silently. Boot applies a `ContainerCustomizer` only if it is unique. The container error handler runs outside the advised call, so its log lines have no id. | Write the limits down, or set the advice on the factory bean. | V |
| G7 | minor | §5.1 | `finally` removes the MDC key. A traced thread that calls a `@Scheduled` method directly (as `ReconcilerTwoInstancesIT` does) loses its own id. | Save the previous value and restore it in `finally`; add a nested-case test. | S |
| G8 | minor | §1 | Tomcat logs an exception that escapes the package-scoped advices after the filter's `finally`, so that line has no id. | Accept it and document it. | S |
| G9 | minor | step 8 | `Api.send` and `Answer` in the system tests carry no headers. The journal hop is asynchronous, so the check needs `Waits`. `Landscape` runs A and B pods. | Add the helper changes, the wait and log reading over both pods. | V |
| G10 | minor | §8, step 1 | TEST-SCOPE-001 requires 100% line and branch coverage for new code; 97% is the project minimum. "M8 of the FEAT-01 phases" is a stale reference. Pitest `avoidCallsTo org.slf4j` skips the `MDC.put`/`remove` lines. | State 100% for `lib/trace` and Pitest at the end. Keep the cleanup logic off the MDC lines, or cover it by explicit tests. | V |
| G11 | minor | Q28-2, Q28-4 consequence | Partner is a simulated external system: step 4 forwards a possibly client-chosen id to a third party. The 500 body already has an unrelated random `ErrorMessage.id`. | Decide whether partner gets the header. State the relationship of the two ids, or log the error id with the trace id. | V |
| G12 | minor | §2 | "Nothing else parses logs" is false. `TokenValidationServiceImplTest:70-81` (`ListAppender`), `ServiceContainer`'s `Wait.forLogMessage(...Started...)` and `ContainerLogs` read logs. None of them breaks. | Correct the text. | V |
| N1 | nit | §5.1/§5.2 | The two sections disagree on which apps import the AMQP configuration. `HIGHEST_PRECEDENCE` ties with Boot's character-encoding filter. `lib/trace` needs only the AspectJ annotations, not the starter; a Spring AOP advisor (`AnnotationMatchingPointcut` plus `MethodInterceptor`) avoids AspectJ entirely. One test cannot prove seven pattern files. The AsciiDoc is Hungarian. The Postman edit overlaps T-24. journal-api has actuator HTTP that is not filtered. The `ApiKeyFilter` log contains the raw `x-api-name` (out of scope). | Align and note. | V |

## Claims confirmed

- The controller list; `ApiKeyFilter` has no order; no Spring Security.
- `QueueListener` and `ExternalJournalService` as described.
- The jobs and ShedLock without `interceptMode`.
- The three client configurations; no thread hops.
- The `logback.xml` files.
- `spring-boot-starter-aspectj` 4.1.0 is the only local version.
- `ContainerDelegate.invokeListener` receives the `Message` on the listener thread (settles step 0a).
- Error-dispatch reuse is plausible.
- main-api does not copy downstream headers.
- The independence claims.
- Two-way rollout and rollback.

## Resolution (plan version 2, 2026-12-04)

Every gap is addressed in [plan.md](plan.md) version 2:

| Gaps | Where in version 2 |
|---|---|
| G1 | §5.4; steps 7 and 8 |
| G2 | D28-3 (package `hu.otp.trace`); the context test in step 2 |
| G3 | `TraceAmqpConfiguration` with a `RabbitTemplateCustomizer`; step 5 |
| G4 | §2; D28-3 |
| G5 | §2; D28-5; step 0 |
| G6 | §5.1 `NOTE:` limits; §9 |
| G7 | D28-2, `Scope` |
| G8 | §1 accepted limits |
| G9 | step 8 |
| G10 | step 1; §8 |
| G11 | Q28-5 (decided by the user: partner gets the header); D28-6 |
| G12 | §2 |
| N1 | §5.2 table; D28-5 (Spring AOP advisor, no AspectJ); §5.3; step 9 |
