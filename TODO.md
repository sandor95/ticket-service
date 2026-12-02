# TODO

Findings of the documentation-versus-behavior review of 2026-12-02. Every item is decided as "to fix"; item T-02 is deferred.

| ID | Status | Severity | Item |
|---|---|---|---|
| T-01 | open | major | main-api: `ticket-api.url` reads `CORE_API_URL` |
| T-02 | deferred | major | `ticket-build release` and the release plugin need `<scm>` |
| T-03 | open | major | Hard-coded Windows local repository in `.mvn/settings.xml` |
| T-04 | open | major | Known functional defects pinned by the regression tests |
| T-05 | open | minor | partner-api API key authentication is commented out |
| T-06 | open | minor | Checkstyle and Enforcer rules weaker than intended |
| T-07 | open | minor | MySQL Dockerfile ignores its build arguments |
| T-08 | open | nit | README inaccuracies |

## T-01 main-api: wrong environment variable for the ticket-api URL

`app/main-api/src/main/resources/application.yml` sets `ticket-api.url: '${CORE_API_URL:http://localhost:8083/}'`. When `CORE_API_URL` is set (for example in a container), main-api sends its ticket-api calls to core-api. Locally the defaults hide the defect.

Done when: the property reads `TICKET_API_URL`, and a test proves that the ticket-api client uses `ticket-api.url`.

## T-02 Release step cannot run (deferred)

No POM declares `<scm>`, so `release:prepare` fails. This affects the `release` step of `.claude/skills/ticket-build` and the `maven-release-plugin` in the root POM. This finding comes from the plugin's documented behavior and was not executed.

Done when: either `<scm>` is declared and a local `ticket-build release` succeeds, or the release step and plugin are removed from the build and the skill.

## T-03 Hard-coded Windows local repository

`.mvn/settings.xml` sets `<localRepository>C:/maven/repository2</localRepository>`. On Linux or macOS this is a relative path and creates `C:/maven/repository2` under the working directory. CI works around it with `-Dmaven.repo.local`, so a clean checkout builds as documented only on this Windows machine.

Done when: the committed settings carry no machine-specific path (the Maven default local repository, or a per-machine value passed by `build.sh` and the `ticket-build` script), CI needs no override, and the build still never reads the user-level settings.

## T-04 Known functional defects

The regression tests characterize these defects on purpose (comment `// characterizes current behavior, known defect`). Fixing one changes a contract file, which needs the product owner's approval per change.

| Module | Defect | Test |
|---|---|---|
| core-api | `Payment.currency` has no `@Enumerated`: the ordinal is stored in a VARCHAR column and cannot be read back | `CorePersistenceIT` |
| core-api | `PAYMENT.CARD_ID` holds the `BANK_CARD` primary key instead of the card id | `CorePersistenceIT` (runbook) |
| core-api | Missing transaction id: the exception advice fails, the error escapes | `PaymentContractTest` |
| core-api | Rejected token answers 500 instead of error code 10050 or 10051 | `PaymentContractTest` |
| main-api | The ticket service's error code is lost | `MainApiContractTest` |
| ticket-api | Invalid user answers 500 on reservation, 401 on the event endpoints | `ReservationContractTest` |
| partner | Unknown event answers 500 instead of error code 90001 | `EventQueryContractTest` |
| partner | The generic advice answers before the reservation advice | `ReservationContractTest` |
| partner | Seeded event times are read one hour later than seeded | `PartnerPersistenceIT` |

Further defects named in the 2026-11-26 review (`knowledge/upgrade/boot-4.1-java-25/runbook.md`), not yet pinned by a test: missing compensation after a failed payment, tokens in logs, negative payment amounts, stale seed dates that make a successful purchase impossible.

Done when: each defect is fixed with its contract file updated after approval, its characterization comment is removed, and the unpinned ones have a regression test.

## T-05 partner-api authentication

The task description requires partner-api to authenticate ticket-api. `app/partner/src/main/java/hu/otp/partner/security/*` and the `spring-boot-starter-security` dependency are commented out, so partner-api is open. The documentation (`docs/documentation/ticket_service_documentation.adoc`) explains the gap with Spring Boot 3, which is outdated since the Spring Boot 4.1 upgrade.

Done when: partner-api requires an API key on its business endpoints (Swagger UI and API docs stay reachable), the partner client in ticket-api sends the key from configuration, tests cover accepted and rejected keys, and the AsciiDoc section describes the working solution.

## T-06 Checkstyle and Enforcer rules

Rules intended for the build but missing:

- Enforcer: `requireNoRepositories`, so no POM can add a repository besides Maven Central.
- Checkstyle: `ParameterNumber` (max 4, constructors exempt), nesting depth at most 3 (`NestedIfDepth`, `NestedForDepth`, `NestedTryDepth`), `includeTestSourceDirectory=true`.
- `MethodLength` stays at 20 (stricter than the 50 once proposed).

Done when: the rules are active, the existing code passes or carries reasoned suppressions, and `ticket-build all` is green.

## T-07 MySQL Dockerfile build arguments

`tools/database/Dockerfile` sets `ENV MYSQL_*=$MYSQL_*` without declaring `ARG`, so the build arguments from `docker-compose.yml` are unused and the variables are empty in the image. It works only because `env_file: .env` sets them at runtime.

Done when: either the `ARG` declarations exist, or the dead `ENV` lines and the compose `build.args` are removed and `env_file` stays the single source.

## T-08 README inaccuracies

- Checkstyle runs in the `validate` phase, not in `compile`.
- The AsciiDoctor output is `docs/target/docs/documentation/`, not `target/docs/documentation/`.

Done when: `README.md` states both correctly.
