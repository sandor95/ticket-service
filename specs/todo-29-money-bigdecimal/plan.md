# T-29 plan: money amounts as `BigDecimal`

- Status: draft, version 3
  - Version 1: the user decided Q29-1 to Q29-4 (2026-12-04).
  - Version 2: fixes the gaps of [validation.md](validation.md).
  - Version 3 (2026-12-07): spike results (section 9.1); corrections B4 and B5 of [implementation-brief.md](implementation-brief.md) applied to 5.3.
- Date: 2026-12-04
- Source: [TODO.md T-29](../../TODO.md) (major)
- Door: one-way. The database column types and the API types change, and once fractional amounts exist no way back is lossless. An ADR is needed (step 2).

## 1. Goal and scope

Goal: no money amount is an integer or floating-point type in code, schema or API, so fractional amounts are represented exactly.

In scope:

- core-api card balance and payment amount;
- partner ticket price;
- ticket-api reservation amount;
- the seat price that ticket-api and main-api pass through;
- the three client libraries;
- tests, fixtures, the system tests, Postman, and the journal and log texts that print an amount.

Out of scope:

- **A new currency such as EUR.** `Currency` has `HUF` only; the scale rule of D29-5 makes adding one a separate small change.
- **Currency conversion.**
- **The known `Currency` ordinal-storage defect** (runbook `knowledge/upgrade/boot-4.1-java-25/runbook.md:139`).
- **`docs/backend-feladat/*.json`:** the original task description, which stays as it is.

## 2. Current state (checked on 2026-12-04, completed after validation)

| Module | Where | Type today |
|---|---|---|
| core-api | `BankCard.amount`, `Payment.amount`, `PaymentRequestDTO.amount`; `BankCardRepository.debit/credit(@Param long amount)`; `PaymentRepository` native INSERT `:#{#payment.amount}` | `Long` / `long` |
| core-api | `BANK_CARD.AMOUNT INT(10) NOT NULL COMMENT 'Actual amount'`, `PAYMENT.AMOUNT INT(10) NULL` (`V1__baseline.sql:35,44`); `PAYMENT.AMOUNT` is null for a void | `INT` |
| core-api | `PaymentController.hasInvalidParameter` (`:136-140`): userId, cardId, `amount == null \|\| amount < 1`, `currency == null`, transaction id, giving 10104; `PaymentContractTest:218` expects 10104 for amount `0`, `-5`, `null` and for `"currency": null` | manual check |
| core-api | `PaymentProcessor.java:72` guard; `PaymentStatusServiceImpl` journal text `"... amount: " + amount + " " + currency` (`:114-116`) and the refund log line (around `:113`) | `Long.toString` |
| partner | `Ticket.price`, `SeatDTO.price`, `EventConverter:69`; `TICKET.PRICE INTEGER NOT NULL` without a comment (`V1__baseline.sql:14`); test fixture `knownobject/Tickets.java` (`.price(4590)`) | `Integer` |
| ticket-api | `Reservation.amount`, `ReservationDTO.amount`; `RESERVATION.AMOUNT BIGINT NULL` (`V2__...:6`); `ReservationServiceImpl.readSeatPrice` (`:79`) `seat.getPrice().longValue()` throws an uncaught NPE for a null price before the lock; the currency stays a `String` (`dto.setCurrency(seat.getCurrency())`); `PaymentGateway:87`; journal text of `ReservationController:111` embeds `ReservationDTO.toString()` | `Long` |
| clients | `lib/core-api-client/swagger.json:325` amount `integer/int64`; `lib/partner-api-client/swagger.json:415` and `lib/ticket-api-client/swagger.json:374` price `integer/int32`; every client builds its own mapper (`ApiClient.createDefaultMapper`) | generated `Long` / `Integer` |
| main-api | no own money field; the seat price is in the ticket-api client model (`MainApiContractTest:353`) | `Integer` |
| tests | `StubbedRemoteSupport:90` (`"price":2000`); system-test `Data.balance()` (`queryForObject(..., Long.class)`), `Invariants` (`SUM(AMOUNT)`), `Api:46`, `CardPause:18`, `AbnormalStateSystemIT:55`, `InstanceSystemIT:70`, `LostAnswerSystemIT:43`, `RequestFlowSystemIT:22,47,106` | `long` / `int` |
| Postman | `tools/ticket_service_requests.postman_collection_v2_1.json:658` (`"amount": 1000`) | integer |

Other facts:

- `ddl-auto: none` everywhere.
- Next migration versions: core-api V3, partner V3, ticket-api V4. The `db/seed/V1_1` files do not clash.
- ticket-api already has a migration IT pattern: `it/ReservationMigrationIT` (own database, Flyway `target`, then latest).
- The amount comes from partner's seat price; ticket-api passes it to core-api `/pay`; the client never sends an amount.
- Contract files with amounts:
  - `core/pay-request.json` (`1000`);
  - `get-event-details.json` of partner (`4590` x4), ticket-api (`1000` x2) and main-api (`1000` x2).

  The reservation answers carry none.
- Contract comparison:
  - JSONAssert `NON_EXTENSIBLE` compares numbers numerically, so `4590`, `4590.0000` and `1E+3` are equal to it. It does not protect the written form.
  - The client tests use WireMock `equalToJson`.
- JaCoCo and Pitest exclude `**/model/**`, `*Controller*`, `*Configuration*` and `*Gateway*`.
- Java gives HUF 2 default fraction digits (ISO 4217).
- ADR-0010 (Flyway) is forward-only and asks for expand, then contract.

KB rules that apply:

- **BAS-API-001, RES-OPENAPI-001:** a format change of a field needs a compatibility review.
- **AGENT-DECISION-004:** one-way door, so an ADR with the migration, compatibility and rollback analysis.
- **RES-AVRO-001:** exact decimal values, never `double` (its intent applies).
- **TEST-SCOPE-001:** new code has 100% line and branch coverage.

## 3. Independence from the other TODOs

This plan starts from the current `master` and needs no other TODO first.

- **T-25 (contract-first):**
  - Step 9 changes the type wherever the contract source is at implementation time: `swagger.json` and the code today, or the OpenAPI specification if T-25 landed first.
  - In the second case the change is an approved incompatible change under T-25's rules: a contract version bump in the file name, and the openapi-diff baseline replaced with a reference to the approval.
- **T-27 (MapStruct):** if T-27 landed first, its mappers must use `typeConversionPolicy = ReportingPolicy.ERROR`, because MapStruct converts `BigDecimal` to and from `Long` implicitly. A missed field would otherwise compile and truncate. Without T-27 the handwritten copies fail to compile, which is the safer state. Update 2026-12-07: T-27 landed after T-29 and its shared `MapperDefaults` sets this policy for every mapper.
- **T-28 (trace id):** no overlap.

## 4. Decisions

### 4.1 Decided

| ID | Decision | Source |
|---|---|---|
| D29-1 | `BigDecimal` for every amount and price in Java; no `double`/`float` on the way; comparisons with `compareTo` or `signum`, never `equals`; Mockito matchers on amounts use `argThat(a -> a.compareTo(x) == 0)`. | user, TODO T-29 |
| D29-2 | New Flyway migrations change the columns; the applied migrations stay. | ADR-0010 |
| D29-3 | The debit and credit SQL keep their atomic conditional form (`AMOUNT >= :amount`). | TODO T-29 |
| D29-4 | The data gate is technical. The migrations of this TODO add an integer-only CHECK constraint, which keeps every amount whole and within the old type's range. The constraint is dropped by a separate migration (the gate migration, step 11), released only after every service runs the new version. Until then, old and new versions can be mixed and rolled back without loss. This is the "expand" half of ADR-0010; the gate migration is the "contract" half. | validation G4 |
| D29-5 | `lib/common` `hu.otp.ticket.service.util.MoneyRules` (not in a `model` package, which the gates exclude): | validation G1, G2, G6, G9 |

D29-5 in detail:

- `boolean isValidAmount(BigDecimal amount, Currency currency)` is false for:
  - a null amount or a null currency;
  - an amount of zero or less;
  - more fraction digits than the currency allows, after `stripTrailingZeros` (`java.util.Currency` default fraction digits: HUF 2);
  - more than 13 integer digits.
- The 13 integer digits keep every valid amount (at most 15 significant digits) exact in a double-based client, for example the JavaScript frontend or Postman scripts.
- `BigDecimal normalize(BigDecimal amount)`: `stripTrailingZeros()`, then `setScale(0)` if the scale is negative. `toString()` of the result is then always plain: `4590.0000` gives `4590`, `1E+3` gives `1000`, `1999.5000` gives `1999.5`. No rounding exists; a future computation must choose its `RoundingMode` explicitly (ADR).

D29-6, the boundary rules:

- **core-api `/pay`:** `hasInvalidParameter` replaces only the amount clause with `!MoneyRules.isValidAmount(amount, currency)` and keeps every other clause, so `"currency": null` still answers 10104.
- **ticket-api:** `readSeatPrice` converts the seat currency `String` to `Currency` once and checks `isValidAmount`. A missing seat price, an unknown currency or an invalid amount throws `ReservationException(PARTNER_NOT_AVAILABLE)` (20404, 503) before the lock and before the hold. Today that is an uncaught NPE (500).
- **Every answer and text** writes `normalize(amount)`: partner and ticket-api answers, journal and log texts.

### 4.2 Decided by the user (2026-12-04)

| ID | Question | Decision |
|---|---|---|
| Q29-1 | Wire format of an amount in JSON | A JSON number (`type: number`). |
| Q29-2 | Fraction digits of HUF | 2, ISO 4217, from `java.util.Currency`. |
| Q29-3 | Database type | `DECIMAL(19, 4)` everywhere (chosen over the recommended `DECIMAL(19, 2)`). The column holds 15 integer digits; the API accepts at most 13 (D29-5) and at most the currency's fraction digits, so the last two fraction digits stay zero until a rule allows them. |
| Q29-4 | Written form in the answers | Without trailing zeros: `1000`, `1999.5` (chosen over the recommended currency scale). The contract files and the journal text `amount: 1500 HUF` stay textually unchanged. |

### 4.3 Behavior changes the ADR lists for approval

- `/pay` accepts an amount between 0 and 1 (for example `0.50`); today it answers 10104.
- `/pay` rejects more than 2 fraction digits and more than 13 integer digits with 10104.
- A partner seat price that is missing or invalid gives ticket-api 503 20404 instead of 500.
- The schema type of the amounts changes from `integer` to `number`. Integer values on the wire are unchanged.

## 5. Design

### 5.1 Database

| Service | Migration (expand) | Statements |
|---|---|---|
| core-api | `V3__money_as_decimal.sql` (split on 2026-12-08 into `V3__bank_card_amount_as_decimal.sql` and `V4__payment_amount_as_decimal.sql`) | `SET SESSION lock_wait_timeout = 30;` then `ALTER TABLE BANK_CARD MODIFY AMOUNT DECIMAL(19,4) NOT NULL COMMENT 'Actual amount', ADD CONSTRAINT CK_BANK_CARD_AMOUNT_WHOLE CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647);` and the same for `PAYMENT.AMOUNT` (`NULL`, `CK_PAYMENT_AMOUNT_WHOLE`; a null passes a CHECK) |
| partner | `V3__price_as_decimal.sql` | `TICKET.PRICE DECIMAL(19,4) NOT NULL COMMENT 'Ticket price in the event currency'` (a comment added; there is none today) with `CK_TICKET_PRICE_WHOLE` (`<= 2147483647`) |
| ticket-api | `V4__amount_as_decimal.sql` | `RESERVATION.AMOUNT DECIMAL(19,4) NULL COMMENT ...` with `CK_RESERVATION_AMOUNT_WHOLE` (`<= 2147483647`, the range of the source price) |

Notes:

- **Lossless:** every existing value is a whole number within `INT` range (the reservation amounts come from `INT` prices).
- **`MODIFY` restates the whole definition** (`NULL`/`NOT NULL`, comment), because it replaces it.
- **Locking:**
  - A column type change uses `ALGORITHM=COPY`: the table is rebuilt and concurrent DML is blocked.
  - Before that, the `ALTER` waits for the metadata lock behind open transactions; core-api's payments run up to 30 s. New DML queues behind the waiting `ALTER`.
  - `lock_wait_timeout = 30` bounds that wait. A timeout fails the migration and the pod's start. A restart does not retry it: MySQL has no transactional DDL, so Flyway records the failure (`success = 0`) and stops every later start at validation; recovery is manual ([knowledge/engineering/flyway-failed-migration.md](../../knowledge/engineering/flyway-failed-migration.md); ADR-0012 erratum of 2026-12-08). core-api's V3 held two `ALTER` statements and could be left half applied; it was split into V3 (`BANK_CARD`) and V4 (`PAYMENT`) on 2026-12-08 (tribunal verdict P-7).
  - The tables are small, so the rebuild itself takes milliseconds to seconds. The ADR states the bound: at most about 30 s of wait plus the rebuild.
- **The seed** (`db/seed/V1_1__seed_data.sql`) stays valid.
- **A credit or debit that breaks a CHECK** fails in MySQL strict mode (error 3819). Before the gate, a fractional amount is rejected by the database. After the gate, a credit past 15 integer digits fails as out of range. Both are failures, not silent truncation; at 13 accepted integer digits the second cannot happen through the API.
- **Gate migrations (step 11):** core-api V5 and V6 (one `ALTER` each), partner V4, ticket-api V5; released on 2026-12-08 (`ALTER TABLE ... DROP CHECK ...`), or the next free numbers then.

### 5.2 Code

- **core-api:**
  - `BankCard`, `Payment`, `PaymentRequestDTO`: `BigDecimal amount`; `BankCardRepository.debit/credit(@Param BigDecimal amount)`.
  - Validation per D29-6.
  - The `PaymentProcessor` guard calls `isValidAmount`.
  - The journal text and the refund log line write `normalize(amount).toPlainString()`.
- **partner:** `Ticket.price`, `SeatDTO.price`: `BigDecimal`; `EventConverter` writes `normalize(price)`.
- **ticket-api:**
  - `Reservation.amount`, `ReservationDTO.amount`: `BigDecimal`.
  - `readSeatPrice` per D29-6 copies the normalized price.
  - `PaymentGateway` passes it on.
  - `ReservationDTO.toString()` prints the normalized amount, because the journal text embeds it.
- **main-api:** compiles against the regenerated ticket-api client model; no own logic.
- **Jackson:** no mapper customization is needed. `normalize` produces values whose `toString()` is plain, and Jackson writes `BigDecimal` with `toString()`. This also holds for the generated clients' own mappers, which a Boot customizer would not reach.

### 5.3 API

- The amount and price properties: `type: number`, no `format`, `minimum: 0` with `exclusiveMinimum: true` (OpenAPI 3.0 form; the `swagger.json` files are 3.0.1), `maximum: 9999999999999.99`. The clients do not enable bean validation, so these bounds are documentation only.
- The description states the scale rule.
- Validation stays in code (10104), so the error answers do not change.

## 6. Steps

Every build goes through `ticket-build` in a subagent; ITs need Docker.

**Step 1: spike.** Small tests, kept where they protect behavior. Done when: the answers are recorded in section 9.

- (a) WireMock `equalToJson` compares `1000` with `1000.0` or `1000.00` (affects the client contract tests).
- (b) openapi-generator 7.28.0 maps `type: number` to `BigDecimal`.
- (c) Jackson 3 deserializes `4590.5` into an old `Integer` and `Long` field: truncation or an error. This is only relevant if the gate were opened early; it documents why the gate exists.
- (d) MySQL Connector/J with Hibernate reads `DECIMAL(19,4)` `1000.0000` into an old `Long` (core-api, ticket-api) and `Integer` (partner) field, for the rolling update with the new schema.
- (e) MySQL 9.7 enforces the CHECK constraints of 5.1, and `MODIFY ... ADD CONSTRAINT` in one statement works.

**Step 2: ADR.**

- `specs/adr/NNNN-money-amounts-as-decimal.md` (the next free number; add the index row in `specs/adr/README.md`). Contents:
  - Q29-1 to Q29-4 and D29-4 to D29-6;
  - the behavior changes of 4.3;
  - the locking bound;
  - the 13-digit cap and its reason;
  - the explicit rounding rule for future computations;
  - the gate and its rollback window (section 7).
- The ADR is written after step 1, so the spike results are in it before it is accepted.
- Done when: the product owner accepts it.

**Step 3: `MoneyRules`.**

- Tests (parameterized):
  - valid: `1`, `0.01`, `1.000`, `1000.00`, `1E+3`, `9999999999999.99`;
  - invalid: `0`, `0.00`, `-1`, `null` amount, `null` currency, `0.001`, `10000000000000` (14 integer digits), `1000000000000000` (which catches a `precision()` check without `- scale()`);
  - `normalize`: `4590.0000` → `"4590"`, `1E+3` → `"1000"`, `1999.5000` → `"1999.5"`, `0.50` → `"0.5"` (asserted on `toString()`).
- Done when: 100% line and branch coverage, and no surviving mutant in `MoneyRules`.

**Step 4: core-api.**

- Changes: the V3 migration, the entities, the DTO, the repositories, the validation (D29-6), the journal text, the refund log line, the springdoc schema.
- Tests:
  - `PaymentProcessorTest` and `PaymentServiceImplTest` with `BigDecimal`, including `999.50` debited exactly (matcher per D29-1).
  - `PaymentStatusServiceImplTest`:
    - the journal text with a database-scale value (`1500.0000`) gives `amount: 1500 HUF`;
    - `999.5000` gives `amount: 999.5 HUF`.
  - `PaymentContractTest`:
    - the request with `1000` and `1000.50`;
    - `0.001`, 14 integer digits and `"currency": null` give 10104.
  - `CorePersistenceIT` and `PaymentScenarioIT` with `BigDecimal` balances and `compareTo`.
  - A new `PaymentMigrationIT` (pattern: `ReservationMigrationIT`): Flyway to V2, integer rows inserted (a card, a paid payment, a voided payment with a null amount), then V3. It asserts:
    - equal values;
    - `BANK_CARD.AMOUNT` `NOT NULL`, `PAYMENT.AMOUNT` nullable;
    - the comments kept;
    - an insert of `0.5` rejected by the CHECK.
- Done when: `ticket-build` `it` for core-api is green.

**Step 5: partner.**

- Changes: the V3 migration, `Ticket`, `SeatDTO`, `EventConverter`, `knownobject/Tickets.java`.
- Tests:
  - `EventConverterTest` with `4590.0000` → `4590` and `1999.5000` → `1999.5`;
  - `PartnerPersistenceIT`;
  - a migration IT as in step 4;
  - the contract test additionally asserts the raw answer text: `"price":4590` followed by `,` or `}`, with no `E`, no `.0`.
- Done when: `ticket-build` `it` for partner is green.

**Step 6: ticket-api.**

- Changes: the V4 migration, `Reservation`, `ReservationDTO` (`toString`), `readSeatPrice` per D29-6, `PaymentGateway`, `StubbedRemoteSupport`, `ReconcilerSupport`.
- Tests:
  - `ReservationPreCheckTest`:
    - a fractional price is passed unchanged;
    - a null price, `0`, `0.001` and an unknown currency give 20404 before the lock;
  - `ReservationServiceImplTest`, `PaymentGatewayTest`, `ReservationTransitionIT`, `TicketPersistenceIT`;
  - `ReservationMigrationIT` extended with the V4 case (equal values, nullable, the CHECK);
  - `PartnerEventContractTest` with the raw-text assertion of step 5.
- Done when: `ticket-build` `it` for ticket-api is green.

**Step 7: main-api.**

- Changes: compile against the regenerated ticket-api client.
- Tests: `MainApiContractTest` with `BigDecimal` prices and the raw-text assertion.
- Done when: green.

**Step 8: system tests and Postman.**

- `app/system-test`: `Data.balance()` and `Invariants` read `BigDecimal` and compare with `compareTo`; `Api`, `CardPause`, `AbnormalStateSystemIT`, `InstanceSystemIT`, `LostAnswerSystemIT` and `RequestFlowSystemIT` are updated.
- No fractional-price scenario before the gate: the CHECK forbids it.
- Postman: the amount example stays `1000`; the description mentions decimals.
- Done when: the system tests pass.

**Step 9: client libraries and API documents.**

- Changes:
  - the amount and price types in the three `swagger.json` files, or in the T-25 specifications;
  - regeneration;
  - a manual diff of each edited `swagger.json` against the provider's `/v3/api-docs`, so the edit adds no further drift.
- Tests: `CoreApiClientContractTest`, `PartnerClientContractTest` and `TicketApiClientContractTest` with `BigDecimal`; a fractional value round-trips (WireMock per spike a).
- Done when: green, and the diff shows only the type change.

**Step 10: documentation and verification.**

- AsciiDoc (Hungarian): the amount format, the scale, the limits.
- A grep checklist from section 2: no money field is `int`, `long`, `Integer`, `Long`, `double` or `float`; the system-test SQL reads (`Long.class`, `count()`) are included, because they still compile.
- `ticket-build all` with Docker, then Pitest; a compose smoke test from an empty database.
- `TODO.md`: T-29 stays open until step 11 is released.
- Done when: section 8 holds, without the gate item.

**Step 11: open the gate (a later release).** Released on 2026-12-08 by the product owner's decision (no environment keeps data or runs the previous version).

- When every service runs the version of steps 4 to 9 in every environment: the gate migrations drop the CHECK constraints.
- Then a fractional price may be introduced: one system-test scenario buys a seat with price `1999.5`, and the card is debited exactly.
- Done when: the scenario passes; `TODO.md` marks T-29 done.

## 7. Rollout, compatibility and rollback

- **Before the gate (steps 4 to 10 deployed):**
  - The CHECK constraints keep every amount whole and within the old range, so every mixed-version pair works:
    - an old service reads whole values;
    - a new service reads them as `BigDecimal`;
    - spike (d) confirms the old read of `DECIMAL`.
  - Deploy order: any. A rolling update within a service is safe, because the first new pod migrates, and old pods read whole `DECIMAL` values.
- **Rollback before the gate:**
  - A new release with the old code and a forward migration back: `MODIFY ... INT` for core-api and partner, `BIGINT` for ticket-api, and drop the CHECKs.
  - ADR-0010 is forward-only, so it is never a down-migration.
  - Lossless, because the CHECK guarantees whole values within range.
- **The gate (step 11):** the one-way point. After it, fractional values can exist and a type rollback would truncate them; the ADR records this.

## 8. Verification (Definition of Done)

- The ADR is accepted, with the behavior changes of 4.3.
- No contract file changes; if spike (a) shows a client-side test needs one, it is approved first.
- No money field is an integer or floating-point type (the step 10 checklist).
- The migration ITs prove the lossless conversion, the nullability, the comments and the CHECK.
- The raw-text assertions prove the written form.
- `ticket-build all` with Pitest is green; `MoneyRules` has 100% coverage.
- After step 11: a fractional amount works end to end.

## 9. Risks and unverified assumptions

| Item | Status | Handling |
|---|---|---|
| WireMock `equalToJson` and `1000` vs `1000.0` | unverified | Spike (a). |
| `type: number` maps to `BigDecimal` in 7.28.0 | documented, not tried | Spike (b). |
| Old code reads `DECIMAL(19,4)` into `Long`/`Integer` | inferred | Spike (d); the CHECK keeps values whole. |
| MySQL 9.7 CHECK enforcement and `MODIFY` with `ADD CONSTRAINT` | inferred (8.0.16+ enforces CHECK) | Spike (e). |
| The metadata-lock wait during migration | bounded | `lock_wait_timeout = 30`; recorded in the ADR. |
| A future computation needs a rounding mode | residual risk | ADR rule; `normalize` never rounds. |
| The gate is opened before every service is upgraded | process risk | Step 11 is a separate release with an explicit check of the deployed versions. |

### 9.1 Spike results (2026-12-07, observed)

| Item | Result | Evidence |
|---|---|---|
| a | WireMock 3.13.2 `equalToJson` matches `1000` with `1000.0`, `1000.00` and `1000.0000`, and does not match `1000.5`. The client contract tests keep their whole-number contract files. | `lib/core-api-client` `JsonNumberMatchingTest`, 5 of 5 green |
| b | openapi-generator 7.28.0 maps `type: number` without `format` to `BigDecimal` (`DefaultCodegen` `typeMapping.put("number", "BigDecimal")`); `serializeBigDecimalAsString` is off by default. | bytecode of `openapi-generator-7.28.0.jar` (javap) |
| c | Jackson 3 (default `JsonMapper`) reads `4590.5` into an `Integer` field as `4590` and `1000.5` into a `Long` field as `1000`: **silent truncation**, no error. A service of the previous version would cut a fractional amount without notice; this is why the gate exists. | `lib/common` `LegacyAmountReadTest`, 3 of 3 green |
| d | MySQL Connector/J 9.7.0 reads a `DECIMAL(19,4)` `1000.0000` as `1000` through `getLong`, `getInt`, `getObject(…, Long.class)` and `getObject(…, Integer.class)` (the calls Hibernate uses for `Long` and `Integer` fields). `1000.5000` reads as `1000` through all four: **silent truncation**, no exception. The rolling-update argument of section 7 holds while the CHECK keeps values whole. | core-api `DecimalAmountSpikeIT`, MySQL 9.7.4 |
| e | MySQL 9.7.4 runs `MODIFY … DECIMAL(19,4) … COMMENT …, ADD CONSTRAINT … CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647)` as one statement on a V2 schema with data. Values, `NOT NULL`/`NULL` and the comments are kept; the CHECK rejects `0.5` with error 3819 and an update past 2147483647. | core-api `DecimalAmountSpikeIT`, 6 of 6 green |

