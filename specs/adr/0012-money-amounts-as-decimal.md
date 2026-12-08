# 0012. Money amounts as decimal

- Status: accepted (product owner, 2026-12-07); errata to point 9 and to the behavior table on 2026-12-08, approved by the product owner; gate released on 2026-12-08 (point 8)
- Date: 2026-12-07
- Door: one-way (column types and API types change; once fractional amounts exist, no way back is lossless)

## Context

Every money amount is an integer today: the card balance and the payment amount in core-api (`Long`, `INT(10)`), the ticket price in partner (`Integer`, `INTEGER`), the reservation amount in ticket-api (`Long`, `BIGINT`), and `integer` in the three client `swagger.json` files (TODO T-29). A fractional amount (a price of 1999.50, a currency with minor units) cannot be represented, `INT(10)` overflows at 2 147 483 647, and integer types invite silent truncation.

The services run in several pods and are deployed one by one, so old and new versions run side by side during a rollout and a rollback. The spike of 2026-12-07 (plan section 9.1) showed that a service of the previous version **silently truncates** a fractional amount in both directions: Jackson 3 reads `4590.5` into an `Integer` as `4590`, and Connector/J 9.7.0 reads a `DECIMAL` `1000.5000` into a `Long` or `Integer` as `1000`, without an error. Whole values are read correctly (`1000.0000` as `1000`).

Design and validation: [specs/todo-29-money-bigdecimal/plan.md](../todo-29-money-bigdecimal/plan.md) (version 3) and its [validation.md](../todo-29-money-bigdecimal/validation.md).

## Decision

1. **Java:** every amount and price is a `BigDecimal`. No `double` or `float` anywhere on the way; comparisons with `compareTo` or `signum`, never `equals`.
2. **Database:** `DECIMAL(19,4)` for `BANK_CARD.AMOUNT`, `PAYMENT.AMOUNT` (core-api), `TICKET.PRICE` (partner) and `RESERVATION.AMOUNT` (ticket-api), changed by new Flyway migrations (core-api V3 and V4, partner V3, ticket-api V4); the applied migrations stay (ADR-0010). The debit and credit SQL keep their atomic conditional form (`AMOUNT >= :amount`).
3. **API:** an amount is a JSON number (`type: number`, no `format`; OpenAPI 3.0: `minimum: 0`, `exclusiveMinimum: true`, `maximum: 9999999999999.99`). The clients do not enable bean validation, so these bounds are documentation; the validation is in code. Whole amounts are written without fraction or exponent (`1000`, `1999.5`, never `1000.0000` or `1E+3`).
4. **Rules in one place:** `lib/common` `MoneyRules`:
   - `isValidAmount(amount, currency)` is false for a null amount or currency, zero or less, more fraction digits than the currency allows after stripping trailing zeros (`java.util.Currency` default fraction digits, ISO 4217: HUF 2), or more than 13 integer digits;
   - `normalize(amount)` strips trailing zeros and never rounds; every answer, journal text and log line writes the normalized value.
5. **13 integer digits:** at most 15 significant digits reach a client, so a double-based client (a JavaScript frontend, Postman scripts) still holds every valid amount exactly. The column has room for 15 integer digits; the last two fraction digits stay zero until a rule allows them.
6. **No rounding exists.** A future computation on amounts (a discount, a fee, a conversion) chooses its `RoundingMode` explicitly and records it in its own decision.
7. **Boundaries:**
   - core-api `/pay` answers 10104 for an amount `MoneyRules` rejects; every other parameter check stays as it is.
   - ticket-api checks the partner seat price and currency before it takes the purchase lock; a missing or invalid price or an unknown currency answers 503 20404.
8. **The gate (expand, then contract; ADR-0010):** the migrations of this decision add an integer-only CHECK constraint to every converted column, `CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647)` (`PRICE` for partner). Until a later, separate release drops these constraints, every stored amount is whole and inside the old integer range, so the database rejects a fractional value (error 3819) instead of letting an old pod truncate it. The gate release is made only after every service runs the new version in every environment; it is the one-way point.
   - **Gate released (2026-12-08):** core-api V5 (`BANK_CARD`) and V6 (`PAYMENT`), partner V4 (`TICKET`) and ticket-api V5 (`RESERVATION`) drop the constraints, one `ALTER` each. Decided by the product owner: the project is in development, no environment keeps data or runs the previous version, and other currencies with minor units are planned. Fractional amounts and amounts above the old range are now stored.
9. **Migration locking:** a column type change rebuilds the table (`ALGORITHM=COPY`) and blocks concurrent writes. Each migration sets `lock_wait_timeout = 30`, so the wait for the metadata lock behind running transactions is bounded; a timeout fails the migration and the pod's start. The tables are small; the rebuild takes milliseconds to seconds.
   - **Erratum (2026-12-08):** the original text said "a restart retries it"; that is wrong. MySQL has no transactional DDL, so Flyway records a failed migration in its history (`success = 0`), and every later start stops at validation until the row is removed. core-api's V3 held two `ALTER` statements, so a failure of the second would have left the first applied; it was split into V3 (`BANK_CARD`) and V4 (`PAYMENT`) on 2026-12-08, before it had run on any database that keeps its data, so every money migration now holds one `ALTER` and is atomic. Recovery is manual: [knowledge/engineering/flyway-failed-migration.md](../../knowledge/engineering/flyway-failed-migration.md). The decision itself is unchanged.

## Behavior changes (product owner approval)

| Change | Before | After |
|---|---|---|
| `/pay` with an amount between 0 and 1 (for example `0.50`) | 400 10104 | accepted, once the gate is open; before that the database rejects it (500) |
| `/pay` with a whole amount above 2 147 483 647 (10 to 13 integer digits); erratum of 2026-12-08 | 500: the `INT(10)` insert fails out of range (inferred from the schema, not tested) | **until the gate 500**: `MoneyRules` accepts it, the debit changes no row, and storing the rejected payment breaks `CK_PAYMENT_AMOUNT_WHOLE` (error 3819). After the gate the debit decides: paid, or 400 10101 if the balance does not cover it |
| `/pay` with more than 2 fraction digits (HUF) or more than 13 integer digits | a fractional amount is silently truncated by Jackson (spike c) and processed; a large whole amount fails only at the debit condition | 400 10104 |
| partner seat price missing or invalid | ticket-api 500 (an uncaught exception) | ticket-api 503 20404, before the lock and the hold |
| schema type of an amount | `integer` (`int64` or `int32`) | `number` (`BigDecimal` in the generated clients); whole values look the same on the wire |

Until the gate release, fractional amounts were refused by the CHECK constraints, so the first row had its full effect only after the gate. The gate was released on 2026-12-08 (point 8): the "after the gate" behavior applies.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| **`DECIMAL(19,4)`, JSON number, CHECK gate** (chosen) | exact; room for currencies with minor units; mixed versions safe during the rollout; whole values unchanged on the wire | two releases (expand, then the gate); a CHECK per column until the gate |
| `DECIMAL(19,2)` | matches HUF and EUR exactly | no room for a later finer unit without another one-way migration |
| Minor units in an integer (`Long` of fillér) | no decimal type; fast arithmetic | every reader must know the scale per currency; the wire value of every amount changes (×100); the task's sample data would no longer match |
| Amount as a JSON string | no double conversion in any client | every client and contract file changes; the task description uses numbers |
| Change everything in one release, no gate | one release | an old pod truncates a fractional amount silently (spike c, d): money is lost or created during a rollout or a rollback |

## Consequences

- **Rollout before the gate:** any deploy order; within a service the first new pod migrates and old pods keep reading whole `DECIMAL` values as `Long`/`Integer` (spike d).
- **Rollback before the gate:** a new release with the old code and a forward migration back to `INT`/`BIGINT` that drops the CHECK constraints (ADR-0010 has no down-migrations); lossless because the CHECK guarantees whole values inside the old range.
- **After the gate:** fractional amounts can exist, and a type rollback would truncate them; going back is a forward fix only.
- **Migration:** each table is rebuilt once; writes to it wait up to about 30 s for the metadata lock plus the rebuild.
- **Residual risk:** opening the gate before every pod runs the new version reintroduces the silent truncation of spike c and d; the gate release therefore checks the deployed versions explicitly.

## Verification

- Migration ITs per service: from the previous migration with integer rows to the new one; equal values, nullability, comments, and the CHECK rejecting `0.5` (core-api spike: `DecimalAmountSpikeIT`).
- Contract tests assert the written form of amounts in the raw answer (no fraction, no exponent); no contract file changes.
- A grep checklist finds no `int`, `long`, `Integer`, `Long`, `double` or `float` money field in code, and no `integer` amount in the client specifications.
- `MoneyRules` has 100% line and branch coverage.
- After the gate release: a system-test scenario buys a seat priced `1999.5` and the card is debited exactly.
