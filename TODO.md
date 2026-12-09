# TODO

Open findings and decided work. T-01 to T-16 come from the documentation-versus-behavior review of 2026-12-02; later items from the FEAT-01 reviews, the merge review and the project status assessment of 2026-12-08 ([specs/assessment-2026-12-08/](specs/assessment-2026-12-08/), tribunal verdict in `tribunal/verdict.md`). Status `done` means fixed and verified by `ticket-build all`; the item says when its Pitest run is still open. State on 2026-12-08: `ticket-build all` is green on the code of `e876ca9` (three consecutive runs, 916 tests each, 34 of them system tests; `.build-logs/20261208-214857-all.log`), without Pitest. The last Pitest run is at `1092cc6` (`.build-logs/20261208-164616-all.log`); every ticket-api change after it (`4538c8c`, `2fb38dc`, `9731e96`, `e3eeed0`) still needs one, and the items say so. Pitest is not bound to a step: it runs as an extra goal with the `all` or `it` step, never with `unit` (see `CLAUDE.md`).

| ID | Status | Severity | Item |
|---|---|---|---|
| T-01 | done | major | main-api: `ticket-api.url` reads `CORE_API_URL` |
| T-02 | deferred | major | `ticket-build release` and the release plugin need `<scm>` |
| T-03 | done | major | Hard-coded Windows local repository in `.mvn/settings.xml` |
| T-04 | done | major | Known functional defects pinned by the regression tests |
| T-05 | done | minor | partner-api API key authentication is commented out |
| T-06 | done | minor | Checkstyle and Enforcer rules weaker than intended |
| T-07 | done | minor | MySQL Dockerfile ignores its build arguments |
| T-08 | done | nit | README inaccuracies |
| T-09 | done | minor | ticket-api never answers 20404 when the partner is unreachable |
| T-10 | done | minor | A card of another user reaches the client as 20999 instead of 10100 |
| T-11 | done | minor | `endTime` of the reservation response is always null |
| T-12 | done | contract | main-api interface differs from the task description |
| T-13 | done | contract | partner interface differs from the task description |
| T-14 | done | nit | Events and seats are returned unsorted |
| T-15 | done | nit | main-api journals every error as `TOKEN_VALIDATION` |
| FEAT-01 | done | feature | Compensation after a failed payment or reservation |
| T-16 | done | minor | A concurrent payment of the same card reaches the client as 20999 |
| T-17 | done | minor | ticket-api answers 500 for an unexpected partner answer in the pre-check |
| T-18 | done | minor | Every integrity violation of the `PENDING` insert is read as a repeated request |
| T-19 | open | minor | The `SERIALIZABLE` purchase lock insert may deadlock under parallel requests (to investigate) |
| T-20 | done | minor | A failed release of the purchase lock replaces the decided answer |
| T-21 | open | nit | A voided payment is recorded as `payment rejected 10107` |
| T-22 | done | minor | The Postman collection is not verified against the running services |
| T-23 | done | minor | Header names of `x-user-token` are matched case-sensitively |
| T-24 | open | nit | Postman: `Pay` ignores the collection variables; the default seat is sold in the seed |
| T-25 | open | critical | The REST APIs are code-first; migrate them to OpenAPI contract-first |
| T-26 | open | minor | core-api: a parallel `/pay` with the same transaction id can answer 10110 for a debited payment |
| T-27 | done | minor | Structural mappings are handwritten; introduce MapStruct |
| T-28 | done | major | No trace id across the services; calls cannot be followed in the logs |
| T-29 | done | major | Money amounts are integers; use `BigDecimal` |
| T-30 | open | minor | The REST paths are not versioned (`/v1`) |
| T-31 | done | major | Timing-sensitive system tests fail intermittently on a loaded machine |
| T-33 | deferred | minor | core-api void, refund and status endpoints do not authenticate the caller |
| T-34 | deferred | minor | No readiness and liveness probes or business metrics |
| T-35 | open | blocker | No read-only query of a purchase's outcome; asking again after a 202 can start a new purchase |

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

### Decisions of 2026-12-02 (product owner)

The contract files may change as follows; the error body is the endpoint's existing response DTO with `success: false` and `errorCode` set.

| ID | Decision |
|---|---|
| D1 | A missing user token answers **401** with 10050, an expired, unknown or undecodable token **401** with 10051: on core `/pay`, on every ticket-api endpoint (also the invalid user on reservation) and on main-api. ticket-api passes 10050/10051 through instead of mapping them to 20999. |
| D2 | core `/pay` with a missing or invalid parameter (user, card, amount, currency, transaction id) answers **400** with 10104. The amount must be at least 1; zero and negative amounts are invalid. |
| D3 | partner `GET /getEvent/{id}` for an unknown event answers **404** with 90001; ticket-api maps it to 20001. |
| D4 | The partner reservation advice answers before the generic advice: reservation rejections answer **422** with 90001, 90002, 90010 or 90090. ticket-api reads the body of every 4xx from partner and core and maps the partner codes to 20001, 20002, 20010, 20011 and the core codes through `getErrorFromCoreApiError`. |
| D5 | main-api passes the status and body of a ticket-api or core-api error response through unchanged; an unexpected error answers **500**, not 400. |
| D6 | `Payment.currency` is stored as the enum name, `PAYMENT.CARD_ID` references `BANK_CARD.CARD_ID`, every JDBC URL sets `connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true` (also in the ITs), so seeded times are read as seeded. No migration script: the seed holds no payment rows; a local database is rebuilt with `docker compose down -v`. |
| D7 | Seed dates are relative to the database initialization: card expiry and event times lie in the future, except one event that stays in the past for the 20011 path. The token expiry stays unchanged (90 minutes after initialization). |
| D8 | User tokens never appear in logs or journal entries; only the user id does. |
| D9 | The missing compensation after a failed payment is not fixed here: it becomes feature FEAT-01. |

Resolution: D1 to D8 implemented with new contract files per module; no characterization comment is left. Deviations: a core rejection with 10100, 10103, 10104 or 10105 reaches the client as 20999 (400), as `getErrorFromCoreApiError` maps them; the persistence and time-zone fixes (D6) and the seed changes (D7) are verified by the Testcontainers ITs. Not verified: a manual smoke test on the `docker compose` stack (an existing local database must be rebuilt with `docker compose down -v`).

## T-05 partner-api authentication

The task description requires partner-api to authenticate ticket-api. `app/partner/src/main/java/hu/otp/partner/security/*` and the `spring-boot-starter-security` dependency are commented out, so partner-api is open. The documentation (`docs/documentation/ticket_service_documentation.adoc`) explains the gap with Spring Boot 3, which is outdated since the Spring Boot 4.1 upgrade.

Done when: partner-api requires an API key on its business endpoints (Swagger UI and API docs stay reachable), the partner client in ticket-api sends the key from configuration, tests cover accepted and rejected keys, and the AsciiDoc section describes the working solution.

Decision of 2026-12-02 (E1): a plain servlet filter in partner, without Spring Security; the commented-out security code and dependency are removed. ticket-api sends `x-api-name: TICKET-API` and `x-api-key`; partner compares the key in constant time with the configured key of that caller (`application.yml`, environment variable with a dummy local default). A missing or wrong name or key answers **401** with `{"success": false, "errorCode": 90401}`. Swagger UI, `/v3/api-docs` and `/error` stay open. The user token is not involved.

## T-06 Checkstyle and Enforcer rules

Rules intended for the build but missing:

- Enforcer: `requireNoRepositories`, so no POM can add a repository besides Maven Central.
- Checkstyle: `ParameterNumber` (max 4, constructors exempt), nesting depth at most 3 (`NestedIfDepth`, `NestedForDepth`, `NestedTryDepth`), `includeTestSourceDirectory=true`.
- `MethodLength` stays at 20 (stricter than the 50 once proposed).

Resolution: all rules active. `ParameterNumber` ignores methods annotated with a request mapping (an endpoint's parameters are its HTTP contract); `IT` is an allowed abbreviation (failsafe naming); `TicketApiClient.reserveSeat` carries a reasoned suppression. 96 test-code violations were fixed by refactoring.

Done when: the rules are active, the existing code passes or carries reasoned suppressions, and `ticket-build all` is green.

## T-07 MySQL Dockerfile build arguments

`tools/database/Dockerfile` sets `ENV MYSQL_*=$MYSQL_*` without declaring `ARG`, so the build arguments from `docker-compose.yml` are unused and the variables are empty in the image. It works only because `env_file: .env` sets them at runtime.

Done when: either the `ARG` declarations exist, or the dead `ENV` lines and the compose `build.args` are removed and `env_file` stays the single source.

## T-08 README inaccuracies

- Checkstyle runs in the `validate` phase, not in `compile`.
- The AsciiDoctor output is `docs/target/docs/documentation/`, not `target/docs/documentation/`.

Done when: `README.md` states both correctly.

## T-09 Partner unreachable is not reported as 20404

The task description requires error code 20404 ("A külső rendszer nem elérhető") when the partner system is not available. `ReservationError.PARTNER_NOT_AVAILABLE` exists in ticket-api but nothing produces it: a connection failure to partner ends in the generic 500. Found while fixing T-04.

Done when: a partner I/O failure (connection refused, timeout) answers 20404 on the event and reservation endpoints, with an agreed HTTP status (503 recommended), covered by a client or contract test.

Resolution (2026-12-02): connection failures, timeouts and partner 5xx answers map to 20404 with HTTP 503 on every partner-backed endpoint; main-api passes it through. The partner client uses a 10 s connect and a 30 s read timeout (configurable). Residual risk: a read timeout or 5xx on `/reserve` leaves the outcome unknown; the seat may be reserved at the partner (FEAT-01).

## T-10 Card of another user reaches the client as 20999

Smoke test of 2026-12-02: reserving with a card that belongs to another user answers 400 with 20999 (unknown error). `ReservationError.getErrorFromCoreApiError` maps 10100, 10103, 10104, 10105 and 10106 to `UNKNOWN_ERROR`, while 10101 and 10102 pass through. The task description defines 10100 ("Ez a bankkártya nem ehhez a felhasználóhoz tartozik").

Done when: 10100 reaches the client like 10101, covered by a mapping and a contract test.

Resolution (2026-12-02): new `ReservationError.CARD_NOT_OWNED` (10100, HTTP 400); 10103, 10104, 10105 and 10106 still map to 20999.

## T-11 `endTime` of the reservation response is always null

Smoke test of 2026-12-02: the successful reservation response of ticket-api and main-api carries `startTime` but `endTime: null`; `ReservationResponseDTO.endTime` is never filled.

Done when: `endTime` holds the event's end time, or the field is removed from the response with the product owner's approval; contract files updated.

Resolution (2026-12-02): `endTime` is filled from the partner event's end time (null only when the partner sends none); `reserve-success.json` of ticket-api and `reservation-success.json` of main-api carry the value.

## T-12 main-api interface differs from the task description

The task description defines `GET /getEvents`, `GET /getEvent` (EventId), `POST /pay` (EventId, SeatId, CardId), the header `User-Token` and a reservation answer with `success` and a generated `reservationId`. main-api offers `GET /events/all`, `GET /events/{id}/details`, `POST /reservation` with a mandatory `userid` query parameter, the header `x-user-token`, and answers with a UUID `transactionId`, `eventName`, `seatCode`, `startTime`, `endTime`. This is a one-way door for every caller.

Done when: the product owner decides to either align the interface (new contract, ADR) or document the deviation in the AsciiDoc documentation.

Resolution (2026-12-02): the product owner decided to keep the implemented interface; ADR-0008 records the deviation and the AsciiDoc documentation lists both.

## T-13 partner interface differs from the task description

The task description serves the sample JSON files: timestamps as strings in seconds (`"startTimeStamp": "1577836800"`), `GET /getEvent` with an EventId parameter, `POST /reserve` with EventId and SeatId parameters. partner answers timestamps as numbers in milliseconds and takes the ids as path segments (`/getEvent/{id}`, `/reserve/event/{eventId}/seat/{seatId}`). ticket-api is the only caller.

Done when: the product owner decides to align or to document the deviation; contract files and the generated partner client follow the decision.

Resolution (2026-12-02): the product owner decided to keep the implemented interface; ADR-0008 records the deviation and the AsciiDoc documentation lists both.

## T-14 Events and seats are returned unsorted

Smoke test of 2026-12-02: the event list and the seat list come in database order (for example S4, S8, S6, ...); the samples of the task description are sorted by id.

Done when: events are sorted by id (or start time) and seats by their number, covered by tests.

Resolution (2026-12-02): partner's `EventConverter` collected into sets, which lost every order. It now returns lists: events by id, seats by prefix and number (S1, S2, ..., S10). ticket-api and main-api keep the partner's order.

## T-15 main-api journals every error as `TOKEN_VALIDATION`

`MainApiExceptionHandler` saves unexpected errors and passed-through downstream errors with journal type `TOKEN_VALIDATION`.

Done when: each journal entry carries a type that matches the event (for example a new error type), covered by tests.

Resolution (2026-12-02): new `JournalType.ERROR`; main-api journals unexpected and passed-through errors as `ERROR` and token rejections as `TOKEN_VALIDATION`. The journal column stores the enum name, so no schema change.

## FEAT-01 Compensation after a failed payment or reservation

Decided on 2026-12-02 to handle as a feature of its own, not as part of T-04.

Today `ticket-api` reserves the seat at the partner first (committed there), then pays at core (committed there), then stores the `RESERVATION` row. Nothing is undone on a later failure:

- Payment rejected, timed out or failed: the partner seat stays reserved for good; partner has no cancel endpoint.
- Payment succeeded but storing the reservation failed: the money is debited and the seat taken, without a ticket record; the caller gets 500.
- The partner reservation id is not stored, so an orphan reservation cannot even be found.
- A retry with the same transaction id hits the unique transaction id and does not return the original result.
- Observed in the smoke test of 2026-12-02: after a rejected payment (card of another user, insufficient funds) the seat stays reserved at the partner for good; every later attempt on that seat answers 20010.

Starting points from the analysis: a `PENDING` reservation persisted before the remote calls, a partner cancel and a core refund (both idempotent, keyed by reservation id and transaction id), a status query for unknown outcomes, and a reconciler for failed compensations. This changes three service contracts (a one-way door) and needs an ADR before implementation.

Design: `specs/adr/0009-reserve-a-seat-with-hold-pay-confirm.md` (proposed, 2026-12-02): hold with a 30-minute expiry, pay, confirm; cancel on a rejected payment; reconciler; seat history tables. Detailed plan: `specs/feat-01-reservation/plan.md` (version 5.1), validated by simulating 21 scenarios (`specs/feat-01-reservation/validation/`).

Resolution (2026-12-03): implemented on branch `feature/feat-01-reservation` in phases P0 to P5 (`specs/feat-01-reservation/phases.md`) by plan version 7.8 and ADR-0009 to ADR-0011: hold, pay, confirm; cancel, void and refund; `PENDING` row and status history before the remote calls; reconciler and expiry job with cluster-wide locks; 202 for a pending outcome; Flyway migrations. The 29 scenarios pass as system tests; Definition of Done review: `specs/feat-01-reservation/validation/dod.md`. Findings of the work that stay open: T-17 to T-21, T-23, T-24.

## T-16 A concurrent payment of the same card reaches the client as 20999

Found in FEAT-01 phase P1 (2026-12-03). When two payments of the same card run at once, core-api now refuses the second with 409 and 10110 (`CARD_PAYMENT_IN_PROGRESS`); before P1 it answered 500. ticket-api maps the answer to 20999 (unknown error), as it did with the 500. The client cannot tell a busy card from an unexpected failure, so this is not acceptable as the final behavior.

Done when: ticket-api maps 10109 and 10110 to an agreed answer (error code and HTTP status decided by the product owner) instead of 20999, main-api passes it through, and a mapping and a contract test cover it.

Resolved in FEAT-01 phase P3b (2026-12-03) by plan section 3.3 and 3.5: 409 10110 answers 409 10110 with `transactionId` (contract `reserve-card-payment-in-progress.json`, scenario test S22); 409 10109 is an unknown outcome and answers 202 20999 (pending), settled by the reconciler.

## T-17 ticket-api answers 500 for an unexpected partner answer in the pre-check

Found in FEAT-01 phase P3b (review F1, 2026-12-03). `PartnerErrorMapper` turns a partner 5xx or connection error into 20404 and a known 900xx code into its error; anything else (a 2xx with an unparsable body, a 4xx without a code) escapes as an exception, and ticket-api answers 500 `{message, id}`. main-api reads a 5xx without `errorCode` as "no answer" and answers 202 20999, although nothing was stored: the client is told the outcome is pending, and a repeat gets the same answer.

Done when: every pre-check partner answer that is not a definite rejection ends as 503 20404 without `transactionId` (plan 4 step 1), and a test per answer kind covers it.

Fixed on 2026-12-08 (branch `fix/small-fixes-2026-12-08`): `PartnerGateway` answers every `RestClientException` that is not a known partner rejection (an unreadable body, a 4xx without a known code) as 20404, and a 2xx without `success` (no event list, no event details) is 20404 instead of 20001; the partner's own 404 90001 stays 20001. `PartnerGatewayTest` and `ReservationPreCheckTest` cover each kind. The event query endpoints (`partnerquery`) keep their behavior. Still open: a Pitest run of ticket-api after `e3eeed0`.

## T-18 Every integrity violation of the `PENDING` insert is read as a repeated request

Found in FEAT-01 phase P3b (review F4, 2026-12-03). `ReservationServiceImpl.purchase` catches every `DataIntegrityViolationException` of `accept` as the seat key `UQ_EVENT_SEAT`. Another violation (a value too long for a column, a NOT NULL of the history row) reaches `RepeatedRequestAnswer`, which finds no row and answers 409 20012 ("retry later") on every attempt, hiding the real error.

Same pattern (assessment 2026-12-08): `takeLock` reads every `DataIntegrityViolationException` of the purchase lock insert as "lock held" (409 20012); it is fixed together with this item.

Done when: only the seat key violation leads to the repeated-request answer, and only the lock key violation to "lock held"; any other violation is a server error that is logged with its cause, and a test covers each.

Fixed on 2026-12-08 (branch `fix/small-fixes-2026-12-08`): `UniqueKeys.isViolated` reads the key name from Hibernate's `ConstraintViolationException` (MySQL reports `TABLE.KEY`); `purchase` and `takeLock` act only on `UQ_EVENT_SEAT` and `UQ_EVENT_USER`, and rethrow any other violation after an error log. `ReservationLockIT` and `ReservationTransitionIT` prove the key names on MySQL, including a too-long seat code that is not read as a repeat. Still open: a Pitest run of ticket-api after `e3eeed0`.

## T-19 The `SERIALIZABLE` purchase lock insert may deadlock under parallel requests

Found in FEAT-01 phase P3b (review F8, 2026-12-03; not reproduced). `ReservationLockServiceImpl.lock` inserts the `RESERVATION_LOCK` row in a `SERIALIZABLE` transaction. Several parallel inserts of the same (event, user) key can deadlock on MySQL; Spring reports that as a locking failure, not as a duplicate key, so the request answers 500 (202 from main-api) instead of 409 20012.

Done when: a test with several parallel lock attempts of one key shows the actual MySQL behavior, and the isolation level and the exception handling are decided by its result (every losing attempt answers 409 20012).

## T-20 A failed release of the purchase lock replaces the decided answer

Found in FEAT-01 phase P3b (review F3, 2026-12-03). `ReservationServiceImpl.reserve` releases the purchase lock in `finally`. If `unlock` throws (for example a transient database error), its exception replaces the answer already decided: the client gets 500, which main-api turns into 202 20999 without `transactionId`. The lock stays until the reconciler removes it as stale.

Decided (product owner, 2026-12-03): when the purchase succeeded or the seat was released, a failed unlock writes an error log and the request keeps its answer; the stale lock is left to the reconciler's cleanup.

Consequence to state in the fix (tribunal J2-1, 2026-12-08): while the stale lock stays, the same buyer's next purchase of the event answers 409 20012 for up to the lock's minimum age (`PT3M`) plus one reconciler round. The answer must say so (retry later), and a test pins it.

Done when: a failed unlock is logged as an error and never changes the request's answer, and a test covers a successful purchase and a released seat with a failing unlock.

Fixed on 2026-12-08 (branch `fix/small-fixes-2026-12-08`): `reserve` releases the lock through `release`, which logs a failed unlock as an error and keeps the answer; `ReservationServiceImplTest` covers a confirmed sale and a payment rejection (seat released) with a failing unlock. The J2-1 consequence (409 20012 until the reconciler removes the stale lock) is in the AsciiDoc; `ReservationLockIT` already pins the refusal and the release of a stale lock. Still open: a Pitest run of ticket-api after `e3eeed0`.

## T-21 A voided payment is recorded as `payment rejected 10107`

Found in FEAT-01 phase P3b (review F5, 2026-12-03). When `/pay` answers 409 10107 (the payment was voided), the request flow moves the row to `CANCELLING` with the reason `payment rejected 10107`. Plan section 3.4 has the reason `payment voided` for this case.

Done when: a 409 10107 of `/pay` writes `payment voided`, and a test covers it.

## T-22 The Postman collection is not verified against the running services

Found in FEAT-01 phase P5 (2026-12-03). `tools/ticket_service_requests.postman_collection_v2_1.json` was rewritten for the hold, pay and confirm flow: new partner operations (`/hold`, `/confirm`, `/cancel`) with the caller headers, core-api payment status, void and refund, collection variables, and example responses taken from the contract files. It was checked only as valid JSON and against the code by review; no request was sent.

Done when: every request of the collection was run against the compose landscape with the seed data, each answers as its example or description says (or the collection is corrected), and the run is recorded.

Resolution (2026-12-03, FEAT-01 DoD review): every request was run against the compose landscape (separate compose project, seed data, the jars of the `all` run), once with the shipped variables and once with a free seat, fresh transaction ids and user 12000. Every answer with an example matched one of its examples by status and `errorCode`; the requests without an example answered as their description says. Record: `specs/feat-01-reservation/validation/dod.md`. Findings: T-23, T-24.

## T-23 Header names of `x-user-token` are matched case-sensitively

Found in the FEAT-01 DoD review (2026-12-03); present on master. core-api (`PaymentController`, `TokenValidationController`) and main-api (`EventQueryController`, `ReservationController`) take the headers as `@RequestHeader Map<String, String>` and read `headers.get("x-user-token")`. That map is case-sensitive, while HTTP header names are not (RFC 9110). A client that sends `X-User-Token` (Python `urllib` does) gets 401 10050 (token missing). Fix: `@RequestHeader(X_USER_TOKEN)` or `HttpHeaders`; a contract or controller test with a differently cased header.

ticket-api (`partnerquery/EventQueryController`, `reservation/ReservationController`) has the same defect (FEAT-01 code review). Work order (2026-12-08): [specs/todo-23-header-case/implementation-brief.md](specs/todo-23-header-case/implementation-brief.md), eight methods in three services, `@RequestHeader(name = X_USER_TOKEN, required = false) String`, contract tests and a system-test scenario.

Delivered on 2026-12-08 (commits `813f5da`, `4c72d79`; record: [specs/todo-23-header-case/implementation-report.md](specs/todo-23-header-case/implementation-report.md)): the eight methods in core-api, main-api and ticket-api read the token through `@RequestHeader(name = X_USER_TOKEN, required = false) String`, which matches the name case-insensitively; a missing token still answers 401 10050. Contract tests send `X-User-Token` and `X-USER-TOKEN`, and `HeaderCaseSystemIT` buys a seat through main-api on a real Tomcat with `X-User-Token`; every new test failed on the old code first. The springdoc output keeps one `x-user-token` parameter per operation, now with an explicit `required: false`. No contract file changed and no test lost an assertion. Still open: the Pitest run.

Revised on 2026-12-08 by the user's decision after the T-23 validation ([ADR-0013](specs/adr/0013-user-token-header-lower-case-one-line.md); commits `9817956`, `1f2d4f6`, `f839916`; record: [specs/todo-23-header-case/strict-header-report.md](specs/todo-23-header-case/strict-header-report.md)): only one header line named exactly `x-user-token` is read, through `UserTokenHeader` (`lib/common`). Another case is treated as a missing token (10050); two or more lines in any case answer the endpoint's invalid-token answer (10051) without a call to core-api. The contract tests and `HeaderCaseSystemIT` now assert these answers; the OpenAPI output is back to its pre-T-23 form. Pitest was green on 2026-12-08 at `1092cc6` (`.build-logs/20261208-164616-all.log`).

Follow-up of the assessment (tribunal M-2, commit `4538c8c`): ticket-api journals a repeated header as an invalid token (`CommonService.rejectRepeatedToken`), still without a call to core-api. Still open: a Pitest run of ticket-api after `4538c8c` (one run after `e3eeed0` covers it).

## T-24 Postman: `Pay` ignores the collection variables; the default seat is sold in the seed

Found in the FEAT-01 DoD review (2026-12-03). The body of core-api `Pay` has `userId` 2000 and `cardId` `C0002` written out instead of `{{userId}}` and `{{cardId}}`. The default `eventId` 2 and `seatCode` `S2` is a seat the seed sells, so with the shipped variables the hold, confirm and reservation requests answer the rejection examples (90010, 20010); a success needs a free seat. Fix: use the variables in the body; default to a free seat and describe in the collection that repeated runs need new transaction ids.

## T-25 The REST APIs are code-first; migrate them to OpenAPI contract-first

Recorded on 2026-12-04 (FEAT-01 merge review), severity set by the user. The knowledge base requires contract-first REST (BAS-API-001, RES-OPENAPI-001, RES-OPENAPI-002). Today the opposite is true:

- core-api, partner, ticket-api and main-api write their controllers and DTOs by hand; springdoc derives the OpenAPI document from the code at runtime.
- The client libraries (`lib/core-api-client`, `lib/partner-api-client`, `lib/ticket-api-client`) generate their clients from hand-maintained `swagger.json` files. Nothing checks these files against the provider's `/v3/api-docs`, so a provider change can drift from its client unnoticed (merge review `specs/feat-01-reservation/validation/code-review.md`, B9 and R41).

Scope (refined by the user on 2026-12-07):

- **Mandatory for every REST API:** each REST provider (partner, core-api, ticket-api, main-api) gets an OpenAPI specification, and both its server side and its client side are generated from it. No provider is left code-first, and no provider is left without a generated client: main-api gets a client library too (`lib/main-api-client`).
- One versioned OpenAPI specification per provider under `src/main/resources/openapi/<service>/`, whose file name names the API and the contract version (not the application version).
- **Complete responses:** the specification declares every response code each operation can answer, each with its response body (schema and media type), or explicitly no body. This includes the answers of the controllers, the exception advices, the servlet filters (partner `ApiKeyFilter` 401), the shared `BaseExceptionHandler` (400, 500) and the framework (for example a missing or unparsable parameter, an unsupported media type). A `default` response or a free-form body is not allowed; main-api's passed-through downstream errors are listed by status and body. Completeness is enforced by tests: every contract-test response is validated against the specification, and every declared response has at least one contract file.
- Server code generated in `generate-sources` (openapi-generator `spring`, `interfaceOnly`, `skipDefaultInterface`, `useJakartaEe`, `documentationProvider=springdoc`, no supporting files; generated code only under `target`). Controllers implement the generated interfaces and stay thin. The success bodies are generated models built at the boundary; every error body is a Spring `ProblemDetail`, declared in the specification. Generated models are mapped to application models at the boundary and never become domain models.
- Each client library generates from its provider's specification (a single source, not a hand-written copy).
- **Unified error body (user, 2026-12-07):** every error answer (4xx, 5xx) of every REST API becomes an `org.springframework.http.ProblemDetail` (RFC 9457, `application/problem+json`), inside T-25. Today's `errorCode` stays as an extension property; statuses do not change; the 202 pending answer is not an error and keeps its shape. The error contract files change with the user's approval; the consumers read both formats during the rollout.
- Otherwise the external behavior does not change: every success contract file under `src/test/resources/contract/` passes unchanged. Any other deviation the specification makes visible (status codes, required fields, enum values, the `x-user-token` header) is documented as it is and recorded as a separate contract-change TODO for the product owner.

Decisions before implementation (one-way door, ADR in `specs/adr/`):

- Path versioning (`/v1/...`, RES-OPENAPI-002): decided by the user on 2026-12-08 (T-30): `/v1` paths from the start inside T-25, no transition period; the ADR of T-25 supersedes the path part of ADR-0008.
- The migration order (for example partner, core-api, ticket-api, main-api) and whether a service can switch on its own while the others stay code-first.
- How the client libraries obtain the provider specification (Maven artifact of the provider, or a copy that keeps the provider's version in its file name and is never edited locally).

Plan: [specs/todo-25-contract-first/plan.md](specs/todo-25-contract-first/plan.md) (independent of T-27, T-28 and T-29).

Done when: the ADR is accepted and supersedes the path part of ADR-0008; every REST service compiles its controllers against generated interfaces from a versioned specification whose paths start with `/v1` (T-30); every REST service, main-api included, has a client library generated from its specification; every error answer is a `ProblemDetail`; every specification declares every possible response code with its body, with no `default` response, enforced by the response validation and the coverage test; no hand-written transport DTO or `swagger.json` is left; every contract test passes; and `ticket-build all` with Pitest is green.

## T-26 core-api: a parallel `/pay` with the same transaction id can answer 10110 for a debited payment

Found in the FEAT-01 merge review (2026-12-04, `specs/feat-01-reservation/validation/code-review.md` R2). Requests A and B carry the same transaction id and both read "no payment row" in `PaymentServiceImpl.pay`. A takes the payment lock; B's lock insert hits the unique key, and `PaymentLockServiceImpl.refused()` only asks whether a lock of the transaction is active. If A commits `PAID` and releases its lock in between, B answers 409 10110 (`CARD_PAYMENT_IN_PROGRESS`), which plan 3.3 reads as "nothing debited", while the card was debited.

Not reachable in normal operation today (checked on 2026-12-04): ticket-api is the only caller of `/pay`; it generates a random transaction id per purchase (`ReservationController`), calls `/pay` once per id (`ReservationServiceImpl`), has no retry on the call, and the reconciler never calls `/pay` (it reads the status, voids or refunds). It becomes reachable as soon as a caller retries `/pay` or reuses a transaction id.

Done when: a refused lock re-reads the payment row and answers its stored outcome when one exists (fix in the review, R2), and a unit test drives the interleaving.

## T-27 Structural mappings are handwritten; introduce MapStruct

Recorded on 2026-12-04 (FEAT-01 merge review). Field-by-field copies are written by hand, for example `PaymentProcessor.store` (lines 57-65, `PaymentRequestDTO` to `Payment`), the converters of core-api, partner and ticket-api, and the response mappings of ticket-api and main-api. The knowledge base prefers MapStruct for structural mapping and handwritten code for business mapping (basics, architecture guideline).

Scope and constraints:

- MapStruct and `lombok-mapstruct-binding` with an explicit annotation processor order in the root POM (`dependencyManagement` and the compiler plugin), versions managed centrally.
- Only structural mappings move to mappers; mappings with business rules (status, error code, seat state) stay handwritten.
- The quality gates stay: generated `*MapperImpl` classes count for JaCoCo 97% and Pitest 97% unless an exclusion of generated code is decided explicitly; that is not a weakening of the gates only if the decision says so.
- Independent of T-25: the mappers are introduced for today's handwritten mappings; T-25's future boundary mappings reuse the setup.

Decided by the user (2026-12-07): MapStruct 1.6.3 with `lombok-mapstruct-binding` 0.2.0; scope is the structural mappings plus the mixed ones whose business part is a caller-computed parameter; the generated `*MapperImpl` classes are excluded from JaCoCo and Pitest, and any logic in a mapping lives in counted, tested handwritten code. Work order: [specs/todo-27-mapstruct/implementation-brief.md](specs/todo-27-mapstruct/implementation-brief.md).

Delivered on 2026-12-07 (commits `60d959f`, `88ac8e0`, `daf70d7`, `e196518`; record: [specs/todo-27-mapstruct/implementation-report.md](specs/todo-27-mapstruct/implementation-report.md); how to write a mapper: [knowledge/engineering/mapstruct-mappers.md](knowledge/engineering/mapstruct-mappers.md)): the processor order, the shared `MapperDefaults`, the gate exclusions of the generated implementations, and seven mappers in journal-api, core-api, partner and ticket-api. Every module build is green, no contract file changed, and no test lost an assertion. Closed on 2026-12-08: `ticket-build all` with Pitest is green at `1092cc6` (`.build-logs/20261208-164616-all.log`); the earlier red runs were T-31 timing failures.

Done when: the processor order is set, the listed structural mappings use mappers with unit tests, no contract test changes, and `ticket-build all` with Pitest is green.

## T-28 No trace id across the services; calls cannot be followed in the logs

Recorded on 2026-12-04. A purchase runs through main-api, ticket-api, core-api, partner and, through RabbitMQ, journal-api, plus the reconciler and the expiry job later. No identifier connects these log lines: the transaction id exists only from ticket-api on, and the token checks, event queries and errors before it carry nothing. Diagnosing a 202 (pending) answer or a reconciler round across modules needs a time-window guess today.

Requirement (user): a trace id travels in the request headers and is stored in the logging MDC, so the logs of one call can be filtered across modules.

Decided direction (user, 2026-12-04): an own header, for example `x-trace-id`; an aspect (for example AspectJ, through Spring AOP) reads it on the inbound side and puts it into the logging MDC, so that every log line of the request carries it. The log format may have to change for that.

Design points:

- **Inbound HTTP:** at the entry of a request the aspect reads `x-trace-id` (case-insensitive, see T-23); if it is missing, blank or not well-formed (for example not a UUID, longer than 64 characters, control characters, so no log injection), it generates a new UUID. It puts the value into the MDC under one key (for example `traceId`) and removes it in `finally`, so a pooled thread never carries it into the next request. Optionally the answer echoes it in `x-trace-id`.
- **Where the aspect cuts:** an aspect around the controller methods does not see what runs before or around them: servlet filters (the partner `ApiKeyFilter`, which already answers 401), the exception handlers and the error page. Either the pointcut covers those too, or the inbound side is a `OncePerRequestFilter` registered first and the aspect is used where no filter exists (the RabbitMQ listener, the scheduled jobs). To decide in the implementation; the requirement is that every log line of a request carries the id.
- **Outbound REST:** every client (`lib/core-api-client`, `lib/partner-api-client`, `lib/ticket-api-client`, and the clients of main-api) adds `x-trace-id` from the MDC through one shared interceptor, for example in `lib/common`.
- **RabbitMQ:** the journal sender (`lib/journal`, `ExternalJournalService`) sets the id as a message header; the journal-api listener puts it into the MDC (aspect around the `@RabbitListener` method) and clears it afterwards.
- **Scheduled jobs:** the reconciler and the expiry job generate a new trace id per round; each reconciled row may also put its transaction id into the MDC under its own key.
- **Trust boundary:** whether main-api accepts an id sent by an outside client or always generates its own (a caller-chosen id can mix unrelated calls in the logs).
- **Log format:** every `logback.xml` (core-api, journal-api, main-api, partner, ticket-api; today `${TIMESTAMP} [%thread] %level %logger.%method:%line - %msg%n`) prints the key, for example `${TIMESTAMP} [%thread] [%X{traceId:--}] %level %logger.%method:%line - %msg%n`. The test `logback.xml` files follow. Anything that parses the current format must be checked before the change.
- **Dependency:** the aspect needs the Spring Boot AOP starter (AspectJ annotations through Spring AOP proxies; `spring-boot-starter-aspectj` since Spring Boot 4.0, renamed from `spring-boot-starter-aop`); no module uses AOP today. It is managed in the root POM.

Scope: every inbound HTTP entry point and the RabbitMQ listener fill the MDC and clear it after the request; every outbound REST call and journal message carries the id; every `logback.xml` pattern prints it. The header is optional, so no contract file changes; it is documented in the AsciiDoc. It is read by a filter and an interceptor, not by operation signatures, so it does not depend on T-25.

Plan: [specs/todo-28-trace-id/plan.md](specs/todo-28-trace-id/plan.md) (independent of T-25, T-27 and T-29).

Work order (2026-12-07): [specs/todo-28-trace-id/implementation-brief.md](specs/todo-28-trace-id/implementation-brief.md). Decided by the user on 2026-12-07: `ticket-build all` counts as green when the only failure is one of the known T-31 tests with its evidence recorded (D28-8, retired on 2026-12-08 when T-31 closed); the smoke test runs the five services as local JVMs on the compose infrastructure, without deleting data (D28-9).

Delivered on 2026-12-07 (commits `2ed6b60`, `b240a1c`, `9c8bea5`, `c2bab32`, `4886308`, `4db3972`, `3188e06`; record: [specs/todo-28-trace-id/implementation-report.md](specs/todo-28-trace-id/implementation-report.md); rules for new code: [knowledge/engineering/trace-id.md](knowledge/engineering/trace-id.md)): module `lib/trace` with a filter, a REST interceptor, a RabbitMQ post-processor and listener advice and a `@Scheduled` advisor, wired by `@Import`, without AspectJ; `[%X{traceId:--}]` in every log pattern; `x-trace-id` echoed on every answer. `ticket-build all` is green, `TraceSystemIT` follows one purchase through all five services, and the local smoke test found the id in all five logs. No contract file changed and no test lost an assertion. New finding from the scope: T-32 (the raw `x-api-name` in a partner log line; dropped by the user on 2026-12-08, the log line stays as it is). Pitest was green on 2026-12-08 at `1092cc6` (`.build-logs/20261208-164616-all.log`).

Done when: one purchase through main-api shows the same trace id in the logs of main-api, ticket-api, core-api, partner and journal-api; tests cover propagation over REST and RabbitMQ and the MDC cleanup; and `ticket-build all` is green.

## T-29 Money amounts are integers; use `BigDecimal`

Recorded on 2026-12-04, severity set by the user. Every money amount is an integer type, so a fractional amount (a price of 1 999.50, a currency with minor units such as EUR) cannot be represented, and integer types invite overflow and silent truncation:

| Module | Where | Type today |
|---|---|---|
| core-api | `BankCard.amount`, `Payment.amount`, `PaymentRequestDTO.amount`, `BankCardRepository.debit`/`credit` | `Long` / `long` |
| core-api | `BANK_CARD.AMOUNT`, `PAYMENT.AMOUNT` (`V1__baseline.sql`) | `INT(10)` (max 2 147 483 647; a larger credit fails, a larger request is rejected only by the debit condition) |
| partner | `Ticket.price`, `SeatDTO.price`; `TICKET.PRICE` | `Integer`; `INTEGER` |
| ticket-api | `Reservation.amount`, `ReservationDTO.amount`; `RESERVATION.AMOUNT` | `Long`; `BIGINT` |
| clients | `lib/*-api-client/swagger.json` | `integer` (`int64` core-api, `int32` partner and ticket-api) |

Scope:

- Java: `BigDecimal` for every amount and price in models, DTOs, repositories and mappings; comparisons with `compareTo`, never `equals` (scale); no `double` anywhere on the way.
- Database: `DECIMAL(p, s)` columns in new migrations of core-api, partner and ticket-api (the applied migrations stay); precision and scale decided once for all services (for example `DECIMAL(19, 4)`), with a backfill-free `ALTER ... MODIFY` where the conversion is lossless.
- API: amounts as `number` (or a string with a decimal format) in the specifications; the generated clients map them to `BigDecimal`. This changes the contract of core-api `/pay`, the partner event and seat answers, and the ticket-api and main-api reservation answers: one-way door, product owner approval of the contract files, and an ADR.
- Rules: the scale per currency (HUF without minor units, EUR with two), the rounding mode, and the validation (amount greater than zero, at most the decided scale) at the boundary; the debit and credit SQL keep their atomic conditional form (`AMOUNT >= :amount`).
- Independent of T-25 and T-27: the type changes wherever the contract source is at implementation time (`swagger.json` today, the OpenAPI specification if T-25 landed first).

Plan: [specs/todo-29-money-bigdecimal/plan.md](specs/todo-29-money-bigdecimal/plan.md). Correction (2026-12-04): the reservation answers carry no amount; the changed contracts are core-api `/pay` and the event-details answers of partner, ticket-api and main-api.

Delivered on 2026-12-07 (ADR-0012, plan steps 1 to 10): `BigDecimal` and `DECIMAL(19,4)` everywhere, `MoneyRules` validation and normalization, the expand migrations with the integer-only CHECK gate, and `number` amounts in the client specifications. Step 11, the gate release, was made on 2026-12-08 by the user's decision (no environment keeps data or runs the previous version): core-api V5 and V6, partner V4 and ticket-api V5 drop the CHECK constraints, and a system-test scenario buys a seat priced `1999.5` and the card is debited exactly. Pitest was green on 2026-12-08 at `1092cc6` (`.build-logs/20261208-164616-all.log`), before the gate release; the release changed only migrations and tests. Review finding m-1 fixed on 2026-12-08 (branch `fix/small-fixes-2026-12-08`): ticket-api copies the partner seat price normalized (`MoneyRules.normalize`, D29-6). Still open: a Pitest run after the release and after `e3eeed0` (m-1).

Done when: the ADR and the contract changes are approved; no money amount is an integer or floating-point type in code, schema or specification; migrations convert the existing data losslessly and are tested on a database at the previous version; every contract test passes with the approved files; and `ticket-build all` with Pitest is green.

## T-30 The REST paths are not versioned (`/v1`)

Recorded on 2026-12-04; split from T-25 by the user's decision (T-25 plan, Q25-1). The knowledge base expects versioned paths (`/v1/...`, RES-OPENAPI-002), while ADR-0008 keeps the implemented, unversioned paths. Introducing `/v1` breaks every caller, the Postman collection and the client contract tests, so it needs a new ADR that supersedes the path part of ADR-0008. The transition period first planned here was dropped by the decision below.

Decided by the user on 2026-12-08: T-30 is done inside T-25. There are no consumers and no data to keep while the project is in development, so the T-25 specifications use `/v1` paths from the start, without a transition period; the ADR of T-25 supersedes the path part of ADR-0008. T-30 closes with T-25.

Done when: T-25 is delivered with `/v1` paths in every specification and client, its ADR supersedes the path part of ADR-0008, and every contract test passes with the approved files. No transition period (user decision of 2026-12-08).

## T-31 Timing-sensitive system tests fail intermittently on a loaded machine

Recorded on 2026-12-07 during the T-27 validation. Severity raised to major on 2026-12-08 (assessment): the D28-8 rule lets one known failure count as green, so a real regression in these scenarios can hide behind it. Three `ticket-build all` runs on the same code each failed one different system test; every one of them passed in the other runs and in the last run before T-27 (10:45 the same day). The system-test module took 12 to 13 minutes in every run, the green one included, so the runs were not systematically slower. Observed causes, from the service logs in `app/system-test/target/system-logs`:

- `InstanceSystemIT.s22`: core-api stored the payment as `PAID` after 1.49 s; ticket-api's scenario read timeout is 1500 ms, so it answered 202 / 20999 instead of 200.
- `InstanceSystemIT.s25`: the hold expired (`EXPIRE` at 14:07:12.345) before the test inserted the dead pod's expiry job lock (14:07:14.096, both on the partner database clock): the step `timeline.at(29)` was reached late, so the scenario's precondition did not hold.
- `AbnormalStateSystemIT.s18`: the partner sold the seat "from free seat" while the expiry job cleared no hold, and a sold ticket kept `HOLD_CALLER = 'TICKET-API'` (I4). Inference: the reconciler confirmed the back-dated `PAID` row before the test setup wrote the hold, and the setup then wrote the hold onto the sold ticket. The database was gone when this was analysed, so the order is not proven.

None of the failures is in mapping code. The FEAT-01 code review already named the flake risk of these timings (`specs/feat-01-reservation/validation/code-review.md`, R8 to R11, R40, R45). Whether T-27 plays any part is not measured yet: the control is two or three `ticket-build all` runs on `7820e47`, the commit before T-27.

Observed since: the T-28 `ticket-build all` run of 2026-12-07 16:18 (`.build-logs/20261207-161813-all.log`, after T-27 and T-28) was green, with `InstanceSystemIT.s22`, `s25` and `AbnormalStateSystemIT.s18` passing and no rerun; the system-test module took 11:58 min. One green run does not show that the races are gone.

The T-23 `ticket-build all` run of 2026-12-08 13:21 (`.build-logs/20261208-132145-all.log`) failed `InstanceSystemIT.s22` alone, with the known signature: core-api received the payment at 13:39:31.392 and stored it as `PAID` at 13:39:32.859 (1.47 s, 1.41 s of it after the payment lock was taken), and ticket-api answered 202 / 20999 at 13:39:32.905, after its 1500 ms scenario read timeout. `s25` and `s18` passed; no rerun.

Also in scope (assessment 2026-12-08):

- `RequestFlowSystemIT.s15` (token expiry) back-dates the token on the database clock (`Data.java`) while core-api checks the expiry on the JVM clock (`UserTokenBusinessValidator`) (review p-1); the scenario uses one clock.
- The Docker VM clock steps back (measured 1.27 s and 0.71 s, also after a WSL restart; [knowledge/environment/docker-vm-clock.md](knowledge/environment/docker-vm-clock.md)). ShedLock `usingDbTime` and every assertion that compares a database time with a JVM time are exposed; the tests tolerate it or avoid the comparison.

Scope:

- Make each scenario's setup independent of the background jobs' rounds (for example write the hold before the reservation becomes due, or pause the reconciler and the expiry job during the setup).
- Give the scenarios that race against a timeout a margin that does not depend on the machine's load, or assert the precondition (for example that the hold still exists at `timeline.at(29)`) so a late step fails as "precondition missed", not as a product defect.
- No product timeout or job interval changes only to make the tests pass.

Done when: the control runs on `7820e47` are recorded; the setup races are removed; two consecutive `ticket-build all` runs pass the system tests (reduced from five by the user on 2026-12-08); and the D28-8 rule ("one known T-31 failure counts as green") is retired. Decided by the user on 2026-12-08: D28-8 ends when T-31 closes.

Fixed on 2026-12-08 (branch `fix/todo-31-timing-tests`), every cause in the tests or their scenario profile, none in product code:

- **More room on a loaded machine (user decision: 1 to 2 s of margin):** the scenario profile read timeouts of ticket-api go from 1.5 s to 3 s and core-api's payment lock TTL from 3 s to 6 s (the production ratio); `Timing.LOST` goes from 4 s to 5 s; the waits that a test step must beat use the new `Timing.SLOWER` (2 s): the payment before the partner cut (`payThenLosePartner`, `OutageSystemIT.s12`) and the event details before the other reseller's sale (`RequestFlowSystemIT.s19`, which failed once with its 0.4 s margin during this work).
- **`InstanceSystemIT.s25`:** the dead pod's expiry lock is written right after the payment, until 5 s after the hold expiry (computed in the database), and rewritten until it survives one round of partner B.
- **`AbnormalStateSystemIT.s18`:** the reservation row, which the reconciler picks up, is written last.
- **`RequestFlowSystemIT.s15`:** the token is expired by a whole minute while the hold is slow, after the stored row shows that the token check passed; no 1 s validity window and no clock step can break it. The clock mix of review p-1 was not a cause: core-api and MySQL both run on the Docker VM clock.
- **Partner ShedLock ITs:** `SeatHoldScenarioIT.s18ExpiryJobFirst…` and `HoldExpiryTwoInstancesIT.shouldLogEachRoundWithItsOwnTraceId` repeat the direct job call, for up to 5 s, until the round ran.

Three consecutive `ticket-build all` runs were green (`.build-logs/20261208-210751-all.log`, `20261208-212849-all.log` and `20261208-214857-all.log`, 916 tests each, system tests 12:34, 12:13 and 12:51 min). Closed on 2026-12-08 by the user: the control runs on `7820e47` are dropped (the causes found are in the tests and independent of T-27), and D28-8 is retired: from now on only a fully green `ticket-build all` counts as green.

## T-33 core-api void, refund and status endpoints do not authenticate the caller (deferred)

Recorded on 2026-12-08 (assessment, tribunal P-1). core-api's `POST /pay/{transactionId}/void`, `POST /pay/{transactionId}/refund` and `GET /pay/{transactionId}` take no credential; only the network keeps them internal. Severity minor by the user's decision (2026-12-08): nothing but ticket-api reaches core-api for now; it rises to major once core-api is reachable by others. Deferred until a deployment is planned.

Done when: the deployment exposes core-api beyond the service network, or a decision names service-to-service authentication; then only ticket-api can call these endpoints, and a test rejects another caller.

## T-34 No readiness and liveness probes or business metrics (deferred)

Recorded on 2026-12-08 (assessment, tribunal J2-2). `spring-boot-starter-actuator` is on the classpath (`app/pom.xml`), but no `application.yml` has a `management` setting: readiness and liveness probes are not configured, and the purchase flow publishes no metric (pending answers, reconciler rounds, expired holds). In the multi-pod target an orchestrator cannot tell a starting or stuck pod from a healthy one. Deferred by the user (2026-12-08) until the multi-pod rollout.

Done when: every service answers readiness and liveness probes that check its database and broker, and the purchase flow publishes counters for 202 answers, reconciler outcomes and expired holds.

## T-35 No read-only query of a purchase's outcome; asking again after a 202 can start a new purchase

Recorded on 2026-12-09 (documentation review, D-1); severity blocker by the user's decision. main-api offers only `GET /events/all`, `GET /events/{id}/details` and `POST /reservation`; ticket-api has no status endpoint either, and core-api's `GET /pay/{transactionId}` is internal, returns only the payment state and is not exposed (T-33). After a 202 the only way to learn the outcome is to send the same `POST /reservation` again:

- `RepeatedRequestAnswer` answers it from the earlier purchase's row only while that row exists: 200 (confirmed), 202 (held or paid), 409 20012 (pending or cancelling), 400 20010 (refund pending).
- A purchase that ended `FAILED`, `CANCELLED` or `REFUNDED` has its row deleted, so the same request starts a new purchase: new transaction id, new hold, new debit.
- A 202 from main-api without an answer of ticket-api carries no `transactionId`, so the client has nothing to ask about.

The client must therefore choose between not knowing the outcome and risking an unintended second purchase. The documentation states this since `cfec0e8`; the behavior is unchanged.

Scope (one-way door: public API of main-api and ticket-api; ADR required):

- A read-only, idempotent outcome query, for example `GET /reservations/{transactionId}` in main-api and ticket-api, authenticated with the user's token and answering only the user's own purchases, including the settled ones (`FAILED`, `CANCELLED`, `REFUNDED` from `RESERVATION_HISTORY` or a kept outcome).
- A client-generated idempotency key on `POST /reservation`, so that a repeated request never starts a new purchase and a request without an answer can still be queried; the key's uniqueness scope, retention and conflict answer are decided in the ADR.
- Designed inside T-25 (contract-first, `/v1`), or before it if the frontend needs it first.

Done when: the ADR is accepted; a client can learn the final outcome of every purchase it sent, with or without a `transactionId`, without starting a new purchase; a repeated `POST /reservation` with the same idempotency key never creates a second hold or debit; contract and system tests cover a lost answer, a settled failure and a repeat; the frontend brief and the AsciiDoc describe the query instead of the repeat.
