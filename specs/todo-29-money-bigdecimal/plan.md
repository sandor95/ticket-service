# T-29 plan: money amounts as `BigDecimal`

- Status: draft; the open questions of section 4.2 were decided by the user on 2026-12-04
- Date: 2026-12-04
- Source: [TODO.md T-29](../../TODO.md) (major)
- Door: one-way. The database column types and the API types change. Once fractional amounts exist, no way back is lossless. An ADR is needed (step 1).

## 1. Goal and scope

Goal: no money amount is an integer or floating-point type in code, schema or API, so fractional amounts are represented exactly.

In scope:

- core-api card balance and payment amount;
- partner ticket price;
- ticket-api reservation amount;
- the seat price that ticket-api and main-api pass through;
- the three client libraries;
- tests, seed and system tests.

Out of scope:

- Adding a new currency such as EUR. `Currency` has `HUF` only. The scale rule of section 5.2 makes adding one a separate, small change.
- Currency conversion.
- Fixing the known `Currency` ordinal-storage defect (runbook `knowledge/upgrade/boot-4.1-java-25/runbook.md:139`); it stays a separate finding.

## 2. Current state (checked on 2026-12-04)

| Module | Where | Type today |
|---|---|---|
| core-api | `BankCard.amount`, `Payment.amount`, `PaymentRequestDTO.amount`; `BankCardRepository.debit/credit(@Param long amount)`; `PaymentRepository` native INSERT `:#{#payment.amount}` | `Long` / `long` |
| core-api | `BANK_CARD.AMOUNT INT(10) NOT NULL`, `PAYMENT.AMOUNT INT(10) NULL` (`V1__baseline.sql:35,44`) | `INT` (4 bytes) |
| core-api | `PaymentController.java:138` and `PaymentProcessor.java:72`: `amount == null \|\| amount < 1` gives 10104 | manual check |
| core-api | `PaymentStatusServiceImpl.java:114-116`: journal text `"... amount: " + amount + " " + currency` | `Long.toString` |
| partner | `Ticket.price`, `SeatDTO.price`; `TICKET.PRICE INTEGER NOT NULL` (`V1__baseline.sql:14`) | `Integer` |
| ticket-api | `Reservation.amount`, `ReservationDTO.amount`; `RESERVATION.AMOUNT BIGINT NULL` (`V2__...:6`); `ReservationServiceImpl.java:79` `seat.getPrice().longValue()`; `PaymentGateway.java:87` | `Long` |
| clients | `lib/core-api-client/swagger.json:325` amount `integer/int64`; `lib/partner-api-client/swagger.json:415` and `lib/ticket-api-client/swagger.json:374` price `integer/int32` | generated `Long` / `Integer` |
| main-api | no own money field; the seat price is in the ticket-api client model (`MainApiContractTest:353`) | `Integer` |

Other facts:

- **Hibernate never checks the schema:** `ddl-auto: none` in all services (BAS-RUNTIME-002).
- **Next migration versions:** core-api V3, partner V3, ticket-api V4.
- **The amount comes from partner:** ticket-api takes it from partner's seat price and passes it to core-api `/pay`; the client never sends an amount.
- **Contract files with amounts:**
  - `core/pay-request.json` (`"amount": 1000`);
  - `get-event-details.json` of partner (`4590` x4), ticket-api (`1000` x2) and main-api (`1000` x2).
  - The reservation answers carry no amount, so the TODO text is corrected in step 9.
- **Contract comparison:** the app contract tests use JSONAssert `NON_EXTENSIBLE`. The client contract tests use WireMock `equalToJson`.
- **Jackson 3** (`tools.jackson`) with Boot defaults; only the journal mapper is customized.
- **`Currency`** is `enum { HUF }` (`lib/common`).

KB rules that apply:

- **BAS-API-001, RES-OPENAPI-001:** a format change of a field needs a compatibility review.
- **AGENT-DECISION-004:** one-way door, so an ADR with migration, compatibility and rollback analysis.
- **RES-AVRO-001:** "exact decimal values MUST use the decimal logical type, never double". It is the KB's only money rule; it is Avro-specific, but its intent applies.
- The KB has no rule on rounding or currency scale.

## 3. Independence from the other TODOs

This plan starts from the current `master` and needs no other TODO first.

- **T-25 (contract-first):**
  - Today the API types come from the code (springdoc) and the client libraries from `swagger.json`. Step 8 changes the type wherever the contract source is when this plan is implemented: in `swagger.json` and the code annotations today, or in the OpenAPI specification if T-25 landed first.
  - The amount type does not depend on how the contract is written.
- **T-27 (MapStruct):** the mappings here are field copies of the same name; whether they are handwritten or MapStruct does not change the plan.
- **T-28 (trace id):** no overlap.

## 4. Decisions

### 4.1 Decided

| ID | Decision | Source |
|---|---|---|
| D29-1 | `BigDecimal` for every amount and price in Java; no `double`/`float` on the way; comparisons with `compareTo` or `signum`, never `equals`. | user, TODO T-29 |
| D29-2 | New Flyway migrations change the columns; the applied migrations stay. | TODO T-29, ADR-0010 |
| D29-3 | The debit and credit SQL keep their atomic conditional form (`AMOUNT >= :amount`). | TODO T-29 |
| D29-4 | No fractional amount may exist in any database or request until every service runs the new version (data gate, section 7). | this plan |
| D29-5 | The scale rule lives in one place, `lib/common` `MoneyRules`: `boolean isValidAmount(BigDecimal, Currency)` (> 0, scale after `stripTrailingZeros` at most the currency's fraction digits, at most 15 integer digits, the column's limit) and `BigDecimal normalize(BigDecimal)` (`stripTrailingZeros()`, Q29-4; the caller writes it with `toPlainString()` or the plain JSON writer). It never rounds. Rounding is not needed anywhere today, because no amount is computed, only copied; a future computation decides its rounding mode then, and `setScale` with `RoundingMode.UNNECESSARY` makes a missing decision fail loudly. | this plan |

### 4.2 Decided by the user (2026-12-04)

| ID | Question | Decision |
|---|---|---|
| Q29-1 | Wire format of an amount in JSON. | A JSON number (`type: number`), written in plain notation. The current integers stay valid input, and no client has to parse strings. Alternatives: a string (`"1000.00"`, exact in every client, but a breaking type change for every caller) or integer minor units (Stripe or Adyen style, exact, but a semantic change of the same field: `1000` would mean 10.00). |
| Q29-2 | Fraction digits of HUF. | ISO 4217: 2, taken from `java.util.Currency.getInstance(code).getDefaultFractionDigits()`, so no own table. The alternative is 0, the cash practice, which needs an own table and blocks fillér amounts. |
| Q29-3 | Database type. | `DECIMAL(19, 4)` everywhere (the user chose it over the recommended `DECIMAL(19, 2)`): 15 integer digits, 4 fraction digits as headroom for a currency with more minor units. The API still accepts at most the currency's fraction digits (D29-5), so the extra digits stay zero until a rule allows them. |
| Q29-4 | How an amount is written in the answers. | Without trailing zeros (the user chose it over the recommended currency scale): `1000`, `1999.5`. The contract files stay textually unchanged, and the journal text stays `amount: 1500 HUF`. The value read from `DECIMAL(19,4)` (`1000.0000`) is normalized with `stripTrailingZeros()` and written in plain notation, never `1E+3`. |

## 5. Design

### 5.1 Database

| Service | Migration | Statement |
|---|---|---|
| core-api | `V3__money_as_decimal.sql` | `ALTER TABLE BANK_CARD MODIFY AMOUNT DECIMAL(19,4) NOT NULL COMMENT 'Actual amount';` and `ALTER TABLE PAYMENT MODIFY AMOUNT DECIMAL(19,4) NULL COMMENT ...;` |
| partner | `V3__price_as_decimal.sql` | `ALTER TABLE TICKET MODIFY PRICE DECIMAL(19,4) NOT NULL COMMENT ...;` |
| ticket-api | `V4__amount_as_decimal.sql` | `ALTER TABLE RESERVATION MODIFY AMOUNT DECIMAL(19,4) NULL COMMENT ...;` |

- **Lossless:** every existing value is an integer. `INT` fits, and the `BIGINT` reservation amounts come from `INT` prices, so they fit into 15 integer digits.
- **Locking:** MySQL changes a column type only with `ALGORITHM=COPY`, which rebuilds the table and blocks concurrent DML (MySQL 8.4 online DDL table; 9.7 assumed the same). The tables are small, so the lock lasts milliseconds to seconds. It is noted in the ADR; there is no online-DDL tool.
- **NOT NULL and the comments are restated** in every `MODIFY`, because `MODIFY` replaces the whole column definition.
- **The seed** (`db/seed/V1_1__seed_data.sql`) stays: its integers are valid `DECIMAL` input.

### 5.2 Code

- **core-api:**
  - `BankCard`, `Payment`, `PaymentRequestDTO`: `BigDecimal amount`. `BankCardRepository.debit/credit(@Param BigDecimal amount)`.
  - The controller and the processor guard use `MoneyRules.isValidAmount`, which gives 10104 as today.
  - Journal text: `MoneyRules.normalize(amount).toPlainString()`, so `amount: 1500 HUF` stays as it is.
- **partner:** `Ticket.price`, `SeatDTO.price`: `BigDecimal`; the answer is normalized (Q29-4), so `4590.0000` from the database is written as `4590`.
- **ticket-api:**
  - `Reservation.amount`, `ReservationDTO.amount`: `BigDecimal`; `ReservationServiceImpl:79` copies the price without `longValue()`.
  - A price that is not a valid amount is a partner error, handled like an unreadable answer. Today a null price is the only such case; check its current handling in step 6 and keep it.
- **main-api:** compiles against the regenerated ticket-api client model; no own logic.
- **Jackson:** plain notation for `BigDecimal` in the REST answers (Jackson 3 `JsonWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN` through a `JsonMapperBuilderCustomizer` in each service), so a stripped `1E+3` is written as `1000`. Step 2 checks whether Boot 4 exposes this as a property.

### 5.3 API

- The amount and price properties: `type: number`, no `format`. openapi-generator maps `number` without a format to `BigDecimal` (to verify in step 2).
- Validation stays in code (10104), not in the schema, so the error answer does not change.
- The schema description states the scale rule.

## 6. Steps

Every build goes through `ticket-build` in a subagent; ITs need Docker.

**Step 1: ADR.**

- `specs/adr/NNNN-money-amounts-as-decimal.md` (next free number) with:
  - Q29-1 to Q29-4 as decided;
  - the data gate (D29-4) and the deployment order;
  - the locking note;
  - rollback: possible only before the gate opens.
- Done when: the product owner accepts it.

**Step 2: spike, the unverified facts of section 9.** Small tests, kept where they protect behavior:

- (a) JSONAssert compares `1000` with `1000.00` numerically; WireMock `equalToJson` does or does not.
- (b) openapi-generator 7.28.0 `type: number` gives `BigDecimal`.
- (c) Jackson 3 deserializes `4590.5` into an `Integer` field (old code): truncation or an error.
- (d) the Boot 4 property or customizer for plain `BigDecimal`.
- (e) MySQL Connector/J returns `DECIMAL(19,4)` `1000.0000` through Hibernate into an old `Long` field (rolling update with the new schema).

Done when: the answers are recorded in this plan; the contract file edits needed (if any) are listed and approved.

**Step 3: `MoneyRules` in `lib/common`.**

- Tests (parameterized):
  - valid: `1`, `0.01`, `1000.00`, the 15-digit maximum;
  - invalid: `0`, `-1`, `null`, `0.001`, 16 integer digits;
  - normalize: `1000.0000` gives `1000` (plain, not `1E+3`), and `1999.5000` gives `1999.5`.

**Step 4: core-api.**

- Changes: V3 migration, entities, DTO, repositories, validation through `MoneyRules`, journal text, springdoc schema type.
- Tests:
  - `PaymentProcessorTest` and `PaymentServiceImplTest` with `BigDecimal` and a fractional case (`999.50` debited exactly);
  - `PaymentStatusServiceImplTest` journal text unchanged (`amount: 1500 HUF`), plus a fractional case `amount: 999.5 HUF`;
  - `PaymentContractTest`: the request with `1000` and with `1000.50`; `0.001` gives 10104;
  - `CorePersistenceIT` and `PaymentScenarioIT` with `BigDecimal` balances and `compareTo`.
- **Migration IT** (new): Flyway with `target=2` on an empty Testcontainers MySQL, insert integer rows, migrate to the latest, then assert:
  - the values are equal;
  - `NOT NULL` is kept;
  - a debit of `0.50` works on the migrated row.

**Step 5: partner.**

- Changes: V3 migration, `Ticket`, `SeatDTO`, `EventConverter`, normalization.
- Tests: `EventConverterTest`, `PartnerPersistenceIT`, the contract test (`get-event-details.json`, per step 2), and a migration IT as in step 4.

**Step 6: ticket-api.**

- Changes: V4 migration, `Reservation`, `ReservationDTO`, `ReservationServiceImpl`, `PaymentGateway`.
- Tests:
  - `ReservationPreCheckTest`, `ReservationServiceImplTest` and `PaymentGatewayTest`, with a fractional price passed unchanged to `/pay`;
  - `ReservationTransitionIT`, `TicketPersistenceIT`, `ReconcilerSupport`;
  - `PartnerEventContractTest`;
  - a migration IT.

**Step 7: main-api.**

- Changes: compile against the regenerated ticket-api client.
- Tests: `MainApiContractTest` with `BigDecimal` prices.

**Step 8: client libraries and API documents.**

- Changes: the amount and price types in the three `swagger.json` files (or in the T-25 specifications if they exist), regeneration.
- Tests: `CoreApiClientContractTest`, `PartnerClientContractTest` and `TicketApiClientContractTest` with `BigDecimal`; a fractional value round-trips.

**Step 9: system tests, Postman, docs, TODO.**

- `app/system-test`: `Data`, `Invariants`, `Api`, `CardPause` and the `*SystemIT` balance assertions use `BigDecimal` and `compareTo`. One new scenario: a seat with a fractional price is bought, and the card is debited exactly.
- Postman: an amount example.
- AsciiDoc: the amount format and scale.
- `TODO.md`: correct the T-29 statement that the reservation answers carry an amount; mark T-29 done after verification.

**Step 10: verification.** `ticket-build all` with Docker, then Pitest; a compose smoke test from an empty database.

## 7. Rollout, compatibility and rollback

- **Data gate (D29-4):** first deploy all four services with this change while every amount is still an integer. Only then may a fractional price or balance be written (seed, admin SQL, a new partner price). Before the gate, every mixed-version pair works:
  - an old service reads `1000` as an integer;
  - a new service reads integers as `BigDecimal`;
  - the step 2 spike (c, e) confirms that, or the order below becomes mandatory.
- **Deployment order:** consumers before producers: core-api and main-api, then ticket-api, then partner. It makes even an early fractional price safe. With the gate, the order is a safeguard, not a requirement.
- **Rolling update within a service:** the first new pod migrates the schema. Old pods keep working on `DECIMAL` columns as long as the values are integers (step 2 e).
- **Rollback:**
  - Before the gate: redeploy the old version. The `DECIMAL` columns can stay, or a reverse migration (`MODIFY ... INT`) is lossless.
  - After the gate: no lossless rollback, because fractional values would be truncated. That is the one-way point the ADR records.

## 8. Verification (Definition of Done)

- The ADR is accepted, and the contract file changes, if step 2 shows any are needed, are approved.
- No money field is `int`, `long`, `Integer`, `Long`, `double` or `float` in `app/` and `lib/`. A grep check is part of the review, with the list of money fields of section 2 as the checklist.
- The migration ITs prove a lossless conversion from the previous version.
- A fractional amount works end to end (system test).
- `ticket-build all` with Pitest is green; every contract test passes.

## 9. Risks and unverified assumptions

| Item | Status | Handling |
|---|---|---|
| JSONAssert compares numbers numerically, while WireMock `equalToJson` may compare integer and decimal differently | unverified | Step 2 a; then decide on file changes with the user. |
| `type: number` maps to `BigDecimal` in generator 7.28.0 | documented mapping, not tried | Step 2 b. |
| Old code with `Integer`/`Long` silently truncates a fractional JSON value (Jackson accepts float as int by default) | inferred | Step 2 c; the data gate makes it harmless. |
| Old pods read `DECIMAL` into `Long` during the rolling update | inferred | Step 2 e; the data gate. |
| `ALGORITHM=COPY` blocks writes during the migration | verified for MySQL 8.4 | Small tables; recorded in the ADR. |
| A stripped `BigDecimal` written without the plain setting appears as `1E+3` | known | The plain JSON writer and `toPlainString()`; a test in steps 3 and 5. |
| A later computation (discount, fee, conversion) needs a rounding mode | residual risk | No rounding exists today; the ADR requires `setScale` with an explicit `RoundingMode` (or `UNNECESSARY`) for any future computation. |
