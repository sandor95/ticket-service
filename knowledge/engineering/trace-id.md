---
title: Working with the trace id
date: 2026-12-07
status: decided
source: T-28 implementation (specs/todo-28-trace-id/implementation-brief.md) and its build runs 2026-12-07
---

# Working with the trace id

Every log line shows the trace id of its call as `[%X{traceId:--}]`. The id is an MDC value with the key `traceId`, carried between services in the `x-trace-id` HTTP and AMQP header. Background and decisions: [specs/todo-28-trace-id/plan.md](../../specs/todo-28-trace-id/plan.md) and [implementation-brief.md](../../specs/todo-28-trace-id/implementation-brief.md) (T-28).

## Rules for new code

- **Only entry points create an id.** The HTTP filter, the RabbitMQ listener advice and the `@Scheduled` advisor open a `TraceIds.Scope`; outbound REST and RabbitMQ only copy the current id and send nothing without one.
- **Open a scope, never `MDC.put` directly.** `TraceIds.open(id)` returns an `AutoCloseable` that restores the previous value, also after an exception; use it in try-with-resources.
- **A new thread does not inherit the MDC.** Work handed to an `Executor`, `CompletableFuture.supplyAsync` or a `@Async` method runs without an id. Copy it: take `MDC.getCopyOfContextMap()` on the caller's thread and set it in the task (for a Spring `ThreadPoolTaskExecutor`, a `TaskDecorator`), clearing it at the end of the task.
- **A new entry point** (another listener type, a new scheduler, a batch job) opens its own scope with `TraceIds.accept(header)` or `TraceIds.newId()`.
- **Never log a header before `TraceIds.accept`:** it lets only `[A-Za-z0-9._-]{1,64}` through, so a caller cannot put CR, LF or control characters into a log line.

## Wiring

- `lib/trace` (package `hu.otp.trace`) is outside every component scan. An application loads what it needs with `@Import`: `TraceWebConfiguration` (REST services), `TraceAmqpConfiguration` (services that send or receive RabbitMQ messages), `TraceSchedulingConfiguration` (services with `@Scheduled` jobs).
- The client libraries add `TraceIdRequestInterceptor` in their `*ClientConfiguration`; a new client library does the same.
- **The `@Scheduled` advisor has `@Role(ROLE_INFRASTRUCTURE)`.** Without AspectJ, Spring Boot registers only the infrastructure auto-proxy creator (through transaction management), which applies infrastructure advisors only; a plain advisor bean would be ignored without an error. Its order is the highest, so it wraps ShedLock's advice and ShedLock's lines carry the round's id. A service with scheduled jobs but no transaction management would need an auto-proxy creator; `TraceSchedulingConfigurationTest` shows the minimal one.
- **The container customizer limits:** `setAdviceChain` replaces the whole advice chain, so a listener retry advice must be added in `TraceAmqpConfiguration`'s customizer. Spring Boot applies a `ContainerCustomizer<SimpleMessageListenerContainer>` only if it is the only bean of that type; a second one disables both.
- The filter runs first (`HIGHEST_PRECEDENCE`) and also on the error dispatch, which reuses the id from a request attribute. A filter that logs (such as partner's `ApiKeyFilter`) therefore logs with the id.

## Tests

- A test that asserts a DEBUG line with a `ListAppender` sets the logger level itself: a `@SpringBootTest` in the same JVM resets the root level to INFO.
- `LogPatternTest` in each service formats an event with the encoder of the service's own `src/main/resources/logback.xml`; a new service copies it.
- Checkstyle counts test methods too (20 lines): move appender setup and data builders into helpers.
