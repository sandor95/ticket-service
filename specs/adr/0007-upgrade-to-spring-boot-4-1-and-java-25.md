# 0007. Upgrade to Spring Boot 4.1 and Java 25

- Status: accepted (product owner, 2026-11-27)
- Date: 2026-11-27
- Door: one-way

## Context

ticket-service ran on Java 17 and Spring Boot 3.2.2 (out of support), with Maven 3.6.3 from the machine, MySQL 8.0.35 and RabbitMQ 3.12.10. The product owner asked for the newest stack: Java 25 (LTS), the newest Spring Boot line, the newest plugins, libraries and Docker images, with unchanged external behavior. Plan and execution: `knowledge/upgrade/boot-4.1-java-25/runbook.md`.

Decisions taken by the product owner on 2026-11-26:

| ID | Decision |
|---|---|
| D-1 | MySQL `9.7.4-oracle` (LTS line) instead of the innovation release 26.10 |
| D-2 | Generated HTTP clients on the `restclient` library instead of `resttemplate` |
| D-3 | `app/main-api` in the Maven reactor |
| D-4 | Jackson 3, without the `spring-boot-jackson2` bridge |
| D-5 | The newest Spring Boot 4.1.x (4.1.3), not 4.2 |

Further decision of 2026-11-26: the Testcontainers integration tests do not run on GitHub Actions (`-Pno-docker`).

## Decision

- Java 25, Spring Boot 4.1.3 (Spring Framework 7.0, Jackson 3, Hibernate 7.4, Spring AMQP 4.1, JUnit 6), Maven 3.10.2 through the Maven Wrapper, Checkstyle 14.4.0, JaCoCo 0.8.16, Pitest 1.30.2, Testcontainers 2.0.5.
- MySQL 9.7.4 and RabbitMQ 4.4.1 for local development and integration tests.
- External behavior is preserved by configuration where the new versions changed defaults:
  - the journal producers keep the Jackson 2 property order;
  - the journal consumer detects package-private constructors (Jackson 3 creator visibility);
  - the generated clients use HTTP/1.1 through `SimpleClientHttpRequestFactory`;
  - the database init scripts run in a fixed order and set `utf8mb4` themselves, because the MySQL 9.7 client no longer runs `source` in batch mode.
- A regression safety net is part of the build: HTTP contract tests with stored JSON, journal format tests, client tests against WireMock, and Testcontainers integration tests. Known functional defects are characterized, not fixed.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| Spring Boot 4.2.0 | newest line | three days old when decided; D-5 chose 4.1.x |
| Stay on Spring Boot 3.5 | no Jackson 3, no Spring Framework 7 | support ends 2026-06-30 (already passed); Java 25 support limited |
| Jackson 2 bridge (`spring-boot-jackson2`) | fewer code changes | deprecated; Jackson 2 detection is removed in Spring Framework 7.2 |
| Keep `resttemplate` clients | no wrapper changes | `RestTemplate` deprecation documented in Spring Framework 7.0 |
| MySQL 26.10 innovation release | newest MySQL | replaced within about three months; no LTS |

## Consequences

- Positive: supported versions everywhere (Java 25 LTS until 2031, MySQL 9.7 LTS until 2031); a regression safety net now guards every later change; the build no longer depends on the machine's Maven.
- Negative: the clients and the journal code depend on explicit compatibility settings (property order, creator visibility, HTTP/1.1) that hide new defaults; the Testcontainers ITs do not run in CI.
- Residual risks: the known functional defects remain (listed in the runbook); Mockito attaches its agent dynamically, which a later JDK may forbid; the CI workflow is verified only by its runs on GitHub.
- Rollback: tag `pre-boot4-upgrade` marks the state before the upgrade; each phase is a separate commit set on `upgrade/boot-4.1-java-25`.

## Verification

- `ticket-build all` on Java 25: 159 unit tests and 23 integration tests green (2 skipped), Pitest equal to the baseline of tag `regression-baseline`.
- The contract JSON files are unchanged since the baseline.
- Smoke test with the compose stack on Java 25 (runbook Phase 5).
