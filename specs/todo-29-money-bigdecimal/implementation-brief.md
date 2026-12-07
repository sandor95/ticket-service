# T-29 implementation brief for a coding agent

- Date: 2026-12-07
- Source: [TODO.md T-29](../../TODO.md) (major), [plan.md](plan.md) version 2 (validated: [validation.md](validation.md))
- Branch: `feature/todo-23-27-28-29` (already created; do not create another one)
- Audience: a coding agent that implements T-29 up to and including plan step 10, without Pitest.

This brief is the work order. [plan.md](plan.md) is the design and stays the source of truth for decisions (D29-1 to D29-6, Q29-1 to Q29-4). Where this brief corrects the plan (section 3), the brief wins. When the brief and the plan disagree anywhere else, stop and ask.

## 1. Read before you start

1. [CLAUDE.md](../../CLAUDE.md) of the repository: build rules, quality gates, contract-file rule, language rules.
2. [plan.md](plan.md) completely, then [validation.md](validation.md).
3. [.claude/skills/ticket-build/SKILL.md](../../.claude/skills/ticket-build/SKILL.md): the only way to run Maven.
4. [knowledge/environment/local-toolchain.md](../../knowledge/environment/local-toolchain.md): JDK and local repository.
5. [specs/adr/README.md](../adr/README.md) and [ADR-0010](../adr/0010-database-migrations-with-flyway.md) (Flyway, forward-only, expand then contract).
6. `app/ticket-api/src/test/java/**/it/ReservationMigrationIT.java`: the pattern for the new migration ITs.

## 2. The change request

Every money amount (card balance, payment amount, ticket price, reservation amount) must be represented exactly as a decimal: `BigDecimal` in Java, `DECIMAL(19,4)` in MySQL, `type: number` in the API documents. No integer or floating-point type may remain on the way of an amount. Until a later release opens the gate (plan step 11, **out of scope**), a database CHECK keeps every stored amount whole and inside the old integer range, so mixed old and new service versions and a rollback stay lossless.

Behavior changes this brings (plan 4.3, approval through the ADR):

- `/pay` accepts amounts between 0 and 1 (for example `0.50`); today it answers 10104.
- `/pay` rejects more than 2 fraction digits (HUF) and more than 13 integer digits with 10104.
- A missing or invalid partner seat price gives ticket-api 503 20404 instead of 500.
- The schema type of amounts changes from `integer` to `number`; whole values look the same on the wire (`1000`, never `1000.0` or `1E+3`).

## 3. Decisions of 2026-12-07 and corrections to the plan

| ID | Item |
|---|---|
| B1 (user) | **Stop after the spike and the ADR.** Work package WP1 ends with the ADR in status `proposed`. Then stop and report; write no production code before the user accepts the ADR. |
| B2 (user) | **Plan step 11 is out of scope.** No gate migration (`DROP CHECK`), no fractional-price system-test scenario. `TODO.md` keeps T-29 open. |
| B3 (user) | **One commit per work package** on `feature/todo-23-27-28-29`, after the package is green: repository-local Git identity (`git config --local user.email` must be set; if it is not, stop and ask), English Conventional Commits, no `Co-Authored-By` or other trailer, no push. |
| B4 (correction) | Plan 5.3 writes `exclusiveMinimum: 0`. That is OpenAPI 3.1 syntax; the three `swagger.json` files are OpenAPI 3.0.1, where it is `"minimum": 0, "exclusiveMinimum": true`. Use the 3.0 form. |
| B5 (correction) | The clients do not set `useBeanValidation` (the java generator's default is false), so `minimum`, `exclusiveMinimum` and `maximum` produce no annotations and no checks in the generated clients (checked in the 7.28.0 templates: only `beanValidationCore.mustache` uses them). They are documentation only; the validation stays in `MoneyRules`. |
| B6 (scope) | No pass-through of T-25 or T-27 is assumed: the contract source is the `swagger.json` files, and the mappings are handwritten. If either has landed on the branch when you start, stop and ask. |

## 4. Scope

In scope (plan section 1 and 2, steps 1 to 10):

- `lib/common`: new `hu.otp.ticket.service.util.MoneyRules`.
- core-api: `BankCard.amount`, `Payment.amount`, `PaymentRequestDTO.amount`, `BankCardRepository.debit/credit`, `PaymentRepository` insert, `PaymentController.hasInvalidParameter`, `PaymentProcessor` guard, `PaymentStatusServiceImpl` journal and log texts, migration `V3__money_as_decimal.sql`.
- partner: `Ticket.price`, `SeatDTO.price`, `EventConverter`, test fixture `knownobject/Tickets.java`, migration `V3__price_as_decimal.sql`.
- ticket-api: `Reservation.amount`, `ReservationDTO.amount` (and its `toString()`), `ReservationServiceImpl.readSeatPrice`, `PaymentGateway`, `StubbedRemoteSupport`, `ReconcilerSupport`, migration `V4__amount_as_decimal.sql`.
- main-api: compile against the regenerated ticket-api client; tests.
- The three client libraries: the amount and price properties in `swagger.json`, regenerated code, client contract tests.
- `app/system-test`, the Postman collection description, the AsciiDoc documentation (Hungarian).
- A new ADR in `specs/adr/`.

Out of scope:

- Plan step 11 (gate), Pitest runs (the user runs Pitest at the end of the feature).
- A new currency, currency conversion, the `Currency` ordinal-storage defect, `docs/backend-feladat/*.json`.
- Any contract file change under `src/test/resources/contract/` (plan §8). The files keep their values (`1000`, `4590`); the tests that read them change only in Java types.
- Refactoring beyond the listed places, MapStruct (T-27), OpenAPI contract-first (T-25), trace id (T-28), header case (T-23).

## 5. Work packages

Every package ends green (section 7) and with one commit (B3). Line numbers in the plan are from 2026-12-04; verify them before you edit.

### WP1: spike and ADR (plan steps 1 and 2), then STOP

Spike items, each as a small test that stays in the repository where it protects behavior (location in brackets). Record each result (observed, not expected) in plan section 9 and in the ADR.

| Item | Question | Prior research (2026-12-07, not run here) | Test |
|---|---|---|---|
| a | WireMock 3.13.2 `equalToJson`: does `1000` match `1000.0` and `1000.00`? | Probably yes: the jar contains `NormalisedNumberComparator` (strips trailing zeros); one community report, no primary source. | `lib/core-api-client` test: a stub with `equalToJson("{\"amount\":1000}")`, a request body with `1000.0`. |
| b | openapi-generator 7.28.0 maps `type: number` without `format` to `BigDecimal` | Documented on master (`AbstractJavaCodegen`), not checked for 7.28.0 | Generate and inspect `target/generated-sources` of one client. No test needed; record the observed type. |
| c | Jackson 3: `4590.5` into an old `Integer`/`Long` field | Not researched | `lib/common` test (`JsonMapper` default config): record truncation or exception. |
| d | Connector/J 9.7.0 with Hibernate 7.4: `DECIMAL(19,4)` `1000.0000` into an old `Long` and `Integer` entity field; and `1000.5000` | Docs: conversion allowed, "round-off, overflow or loss of precision may occur"; truncation versus exception not found | core-api IT (Testcontainers MySQL 9.7.4): a throwaway entity or a JDBC read with `getLong`/`getInt` and `getObject(…, Long.class)`. |
| e | MySQL 9.7.4: `MODIFY … DECIMAL(19,4)` and `ADD CONSTRAINT … CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647)` in one `ALTER`; existing rows validated; violation error | Manual 9.5: combined alter specifications allowed, existing rows validated (failure leaves the table unchanged), type change is `ALGORITHM=COPY` and blocks DML; error 3819 from general knowledge; `TRUNCATE()` determinism not confirmed in the manual | Covered by the migration ITs of WP3 to WP5; in WP1, one IT on core-api that runs the V3 statement on a V2 schema and inserts `0.5`. |

Stop conditions inside WP1:

- (d) shows that an old `Long`/`Integer` field cannot read a whole `DECIMAL` value: the rolling-update argument of plan §7 fails. Stop and ask.
- (e) shows that the CHECK cannot be added together with `MODIFY`, or `TRUNCATE` is not allowed: propose the alternative (for example two statements, or `AMOUNT = FLOOR(AMOUNT)`), and stop and ask.
- (a) shows that WireMock compares by text: the client contract tests need a different matcher. Propose it, and stop and ask.

ADR: `specs/adr/0012-money-amounts-as-decimal.md` (check that 0012 is the next free number), status `proposed`, with the index row in `specs/adr/README.md`. Content per plan step 2, plus B4 and B5 and the spike results. Write it in English, in the style of ADR-0009 to ADR-0011.

Commit: `docs(adr): propose money amounts as decimal (T-29)` (the spike tests may go into a separate `test(…)` commit before it).

**Then stop.** Report the spike results and the ADR path; wait for the user's acceptance. On acceptance, set the ADR status to `accepted` in the first commit of WP2.

### WP2: `MoneyRules` (plan step 3)

- `lib/common`, package `hu.otp.ticket.service.util` (not `model`: the gates exclude `**/model/**`).
- API exactly per D29-5: `isValidAmount(BigDecimal, Currency)`, `normalize(BigDecimal)`. No rounding anywhere.
- Tests: the parameterized cases of plan step 3, including `1000000000000000` (catches a `precision()` check without `- scale()`). Assert `normalize` on `toString()`.
- Done when: 100% line and branch coverage of `MoneyRules` (JaCoCo report of `lib/common`).
- Commit: `feat(common): add money validation and normalization rules`.

### WP3: core-api (plan step 4)

- Changes and tests exactly per plan step 4 and D29-6. Keep every other clause of `hasInvalidParameter`; only the amount clause becomes `!MoneyRules.isValidAmount(amount, currency)`.
- Migration `V3__money_as_decimal.sql` per plan 5.1: `SET SESSION lock_wait_timeout = 30;`, `MODIFY` restates `NOT NULL`/`NULL` and the comment, the CHECK constraints `CK_BANK_CARD_AMOUNT_WHOLE` and `CK_PAYMENT_AMOUNT_WHOLE`.
- `PaymentMigrationIT` per plan step 4 (Flyway to V2, integer rows including a voided payment with a null amount, then V3; equal values, nullability, comments, CHECK rejects `0.5`).
- Mockito matchers on amounts: `argThat(a -> a.compareTo(x) == 0)` (D29-1); never `eq(BigDecimal)`.
- Commit: `feat(core-api): store and validate money amounts as decimal`.

### WP4: partner (plan step 5)

- Changes and tests per plan step 5. The `TICKET.PRICE` column gets a comment (it has none today).
- The contract test adds a raw-text assertion on the answer body: `"price":4590` followed by `,` or `}`, no `.0`, no `E`.
- Commit: `feat(partner): store ticket prices as decimal`.

### WP5: ticket-api (plan step 6)

- Changes and tests per plan step 6 and D29-6: `readSeatPrice` converts the currency `String` once, checks `isValidAmount`, and throws `ReservationException(PARTNER_NOT_AVAILABLE)` before the lock and before the hold for a null price, an unknown currency or an invalid amount.
- `ReservationDTO.toString()` prints the normalized amount (the journal text of `ReservationController` embeds it); a test asserts today's journal text for a whole amount.
- Extend `ReservationMigrationIT` with V4.
- This package needs two regenerated clients: the partner client (`SeatDTO.price`) and the core-api client (`PaymentRequestDTO.amount`, used by `PaymentGateway`). So the partner and core-api parts of WP7 (`lib/partner-api-client/swagger.json`, `lib/core-api-client/swagger.json`, with the property rules of WP7) are done here, in the same commit.
- Commit: `feat(ticket-api): carry reservation amounts as decimal`.

### WP6: main-api (plan step 7)

- Needs the regenerated ticket-api client: the ticket-api part of WP7 (`lib/ticket-api-client/swagger.json`) is done here, in the same commit.
- `MainApiContractTest` with `BigDecimal` prices and the raw-text assertion.
- Commit: `feat(main-api): pass seat prices through as decimal`.

### WP7: client libraries (plan step 9)

- The `swagger.json` edits themselves were done in WP5 (partner, core-api) and WP6 (ticket-api), because their consumers need them to compile. This package completes the client side: the property rules below are checked on all three files, the drift diff is made, and the client contract tests are extended.
- Each edited property: `"type": "number"` without `format`, `"minimum": 0`, `"exclusiveMinimum": true`, `"maximum": 9999999999999.99`, a description of the scale rule (B4).
- Manual diff of each edited `swagger.json` against the provider's `/v3/api-docs` (start the provider locally or read the springdoc output in a test): the edit must add no drift beyond the type change. Record the diff result in the commit description.
- Client contract tests with `BigDecimal`; a fractional value round-trips through WireMock per spike (a).
- Commit: `feat(clients): document money amounts as decimal numbers`.

The package order WP3 → WP7 may be adjusted to keep every commit compiling; each commit must build on its own (`ticket-build compile`).

### WP8: system tests and Postman (plan step 8)

- `Data.balance()` and `Invariants` read `BigDecimal` and compare with `compareTo`; update `Api`, `CardPause`, `AbnormalStateSystemIT`, `InstanceSystemIT`, `LostAnswerSystemIT`, `RequestFlowSystemIT`.
- No fractional-price scenario (B2: the CHECK forbids it).
- Postman: the amount example stays `1000`; the request description mentions decimal amounts and the limits.
- Commit: `test(system-test): read money amounts as decimal`.

### WP9: documentation and final verification (plan step 10)

- AsciiDoc (Hungarian): amount format, scale per currency, limits (13 integer digits, 2 fraction digits for HUF), the CHECK gate and that fractional amounts come only with the later gate release.
- `TODO.md`: T-29 stays open; add one line under T-29 stating what was delivered and that step 11 (gate) is pending.
- Run the full verification of section 7.
- Commit: `docs: describe decimal money amounts (T-29)`.

## 6. When to stop and ask

Stop, report what you found, and ask before you continue when:

- a stop condition of WP1 occurs, or the ADR is not yet accepted;
- a contract file under `src/test/resources/contract/` would have to change;
- a quality gate (Checkstyle, Enforcer, JaCoCo 97%) fails and the fix is not a test or a code change inside the scope (never lower a threshold, never add an exclusion, never `@Disabled` a test);
- a fact of plan section 2 is wrong in a way that changes the design (not just a shifted line number);
- a change outside the scope of section 4 seems necessary;
- the build fails for an environment reason (PKIX, missing artifact, Docker not running): report it, do not work around it;
- `git config --local user.email` is not set.

Ask one question at a time, with your recommendation and the alternatives.

## 7. Validation and test runs (no Pitest)

### 7.1 How to run builds

- Only through the `ticket-build` skill, delegated to a subagent as its SKILL.md says. Never call `mvn` or `./mvnw` yourself, never pass `-s`, `-gs` or `javax.net.ssl.*`.
- Command form (this machine): `bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 <step>... [-- <extra Maven args>]`.
- Offline by default; use `--online` only when a new artifact must be downloaded, and say why.
- Docker must run for `it` and `all` (Testcontainers, MySQL 9.7.4, RabbitMQ).
- Pitest is not run by this agent (`ticket-build` steps do not include it; do not add it as an extra argument).

### 7.2 Per work package

| Package | Runs (in this order) | Must hold |
|---|---|---|
| WP1 | `compile`; `it -- -pl app/core-api -am` for the spike ITs; `unit -- -pl lib/common,lib/core-api-client -am` | spike tests green or their result recorded as a documented finding |
| WP2 | `check unit -- -pl lib/common -am` | `MoneyRules` 100% line and branch |
| WP3 | `check unit it -- -pl app/core-api -am` | all core-api tests and ITs green; JaCoCo gate green |
| WP4 | `check unit it -- -pl app/partner -am` | as above for partner |
| WP5 | `check unit it -- -pl app/ticket-api -am` | as above for ticket-api |
| WP6 | `check unit it -- -pl app/main-api -am` | as above for main-api |
| WP7 | `check unit -- -pl lib/core-api-client,lib/partner-api-client,lib/ticket-api-client -am` | client contract tests green |
| WP8 | `it -- -pl app/system-test -am` | system tests green |
| WP9 | `all` | everything green, then section 7.3 |

If `-pl … -am` does not work with the build script's `clean` for a module, run the step without `-pl` and say so.

### 7.3 Final validation (after WP9)

1. **Build:** `ticket-build all` green with Docker: Checkstyle, Enforcer, unit tests, ITs, system tests, JaCoCo 97% on every module, docs.
2. **Contract files unchanged:** `git diff master -- ':(glob)**/src/test/resources/contract/**'` is empty.
3. **No integer or floating money field** (plan step 10 checklist). Each grep returns nothing except the listed non-money hits, which you justify one by one in the report:
   ```bash
   grep -rnE "(Long|long|Integer|int|Double|double|Float|float)\s+(amount|price|balance)\b" app lib --include=*.java | grep -v /target/
   grep -rnE "(amount|price|balance)\(\)\s*[<>]=?\s*[0-9]|\.equals\(.*(amount|price)" app lib --include=*.java | grep -v /target/
   grep -rnE "queryForObject\(.*(AMOUNT|PRICE).*(Long|Integer)\.class" app --include=*.java
   grep -nE "\"(amount|price)\"\s*:\s*\{[^}]*\"type\"\s*:\s*\"integer\"" lib/*/swagger.json
   ```
4. **Written form:** the raw-text assertions of WP4 to WP6 are green (no `.0`, no exponent).
5. **Migrations:** the migration ITs of core-api, partner and ticket-api prove equal values, nullability, comments and the CHECK.
6. **Journal texts:** the tests of WP3 and WP5 prove `amount: 1500 HUF` from a database-scale value and today's reservation journal text.
7. **Smoke test (compose):** from an empty database (`docker compose down -v`, then up, in `tools/`), one purchase through main-api with the seed data succeeds, and the card balance drops by the seat price. Record the commands and answers in the report. If the compose landscape cannot be started, say so; do not skip silently.

## 8. Report at the end (and at the WP1 stop)

- Per work package: commit hash, what changed, test counts from the `ticket-build` report.
- Spike results (observed).
- The grep results of 7.3 with the justification of each remaining hit.
- Deviations from this brief or the plan, each with its reason.
- Open items: step 11 (gate), Pitest (the user's run), anything you could not verify.
