# T-29 plan validation (2026-12-04)

The plan was reviewed adversarially by an independent reviewer (subagent) with read-only access to the code, the knowledge base and the library bytecode. I then re-checked the marked items in the code. No leftovers of the earlier variants (DECIMAL(19,2), 17 digits, `1000.00` output) were found.

Status legend:

- **V:** verified by the reviewer.
- **V2:** re-checked by me.
- **S:** suspected.

## Gaps

| # | Sev. | Plan part | Gap | Fix to the plan | Status |
|---|---|---|---|---|---|
| G1 | major | §5.2, §9, steps 3-7 | Nothing protects the Q29-4 output format. JSONAssert compares numbers numerically, so `4590`, `4590.0000` and `1E+3` all pass. The mapper customizer and the controllers are excluded from JaCoCo and Pitest. The planned unit tests feed integers, which are already normalized. | Assert the raw answer text in the partner, ticket-api and main-api contract tests (`"price":4590,`, no `E+`, no `.0`). Feed database-scale values (`4590.0000`) into the converter and journal tests. Define `normalize` as `stripTrailingZeros()` followed by `setScale(0)` when the scale is negative, so `toString()` is always plain and no mapper customizer is needed. | V |
| G2 | major | §5.2, D29-5 | A null currency would turn 10104 into a 500. `hasInvalidParameter` checks the amount before the currency (`PaymentController:136-140`), and `PaymentContractTest:218` expects `"currency": null` to answer 10104. `isValidAmount(amount, null)` would throw an NPE. | `isValidAmount(x, null)` returns false; add a test. | V, V2 |
| G3 | major | §5.2 ticket-api, step 6 | "Keep the current handling" of an invalid partner price is impossible. Today a null price throws an uncaught NPE at `ReservationServiceImpl:79` before the lock. Without `longValue()`, null would reach `/pay`, which answers 10104, mapped to 20999 after a hold. ticket-api holds the currency as a `String`. | Decide the error code (for example `PARTNER_NOT_AVAILABLE`) and reject in `readSeatPrice` before the lock. Convert the currency `String` to `Currency` at the boundary. Test null, zero, `0.001` and an unknown currency. | V, V2 |
| G4 | major | D29-4, §7 | The data gate is only a procedure, and its failure mode is silent money loss: an old ticket-api truncates `4590.5` to 4590. ADR-0010 requires expand then contract; an in-place `MODIFY` is neither, and the plan does not justify it. | Make the gate technical: an integer-only `CHECK (AMOUNT = TRUNCATE(AMOUNT, 0))` in V3/V4. A later migration drops it once all services run the new version; that migration opens the gate. Record the ADR-0010 deviation in the new ADR. | S (depends on spike c, e) |
| G5 | minor | §5.2, §2 | The Jackson feature is `StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN`, not `JsonWriteFeature`. Section 2 is wrong that only the journal mapper is customized: every generated client builds its own mapper (`ApiClient.createDefaultMapper`), and `TicketApiAnswer`/`RemoteErrorCode` use static mappers. A Boot customizer reaches none of them. | The G1 fix makes it moot; correct the text. | V |
| G6 | minor | step 3 | `MoneyRules` in the `model` package would be excluded from the gates by `**/model/**`. Missing test cases: `1.000` (kills a removed `stripTrailingZeros`), `999999999999999.99`, `1000000000000000` (invalid; catches a check on `precision()` instead of `precision() - scale()`), `1E+3`. | Name the package (for example `...service.util`); add the cases. | V |
| G7 | minor | §5.1 | The lock duration ignores the metadata-lock wait. The `ALTER` waits behind open transactions (up to 30 s in core-api), new DML queues behind it, and `lock_wait_timeout` defaults to one year. | `SET SESSION lock_wait_timeout = <n>;` in each migration; the stall bound goes into the ADR. | S |
| G8 | minor | §7 | The rollback is inexact. ADR-0010 is forward-only, so a rollback is a new release with a forward `MODIFY` back. The reservation column goes back to `BIGINT`. It is lossless only if no value is fractional and none exceeds the INT maximum, and the new validation accepts 15 integer digits before the gate. | Correct the text; the G4 `CHECK` can also cap the range until the gate opens. | V |
| G9 | minor | Q29-1 + D29-5 | 15 integer digits plus 2 fraction digits is 17 significant digits, beyond what a double holds exactly. The JavaScript frontend and Postman scripts round silently. | Cap the integer digits (for example 13) or document a schema `maximum`; record it in the ADR. | V |
| G10 | minor | ADR, step 8 | Unlisted behavior change: an amount between 0 and 1 is rejected today and will be accepted. If T-25 landed first, the spec's contract version must be bumped. Nothing checks the hand-edited `swagger.json` against `/v3/api-docs`. | Add both to the ADR and approval list; add a manual diff to step 8. | V |
| G11 | minor | §3 T-27 | MapStruct converts `BigDecimal` to and from `Long` implicitly, so a missed field compiles and truncates. | If T-27 lands first: `typeConversionPolicy = ReportingPolicy.ERROR`. | S |
| G12 | minor | §2, steps | Unlisted touch points: partner `knownobject/Tickets.java` (`.price(4590)`), `StubbedRemoteSupport:90`, the `ReservationController:111` journal text (`ReservationDTO.toString()` carries the amount), the refund log line in `PaymentStatusServiceImpl`. In system-test, `Data.balance()` with `Long.class` and `Invariants` would compile and truncate silently. The existing `ReservationMigrationIT` is the pattern to extend. `docs/backend-feladat/*.json` (the task description) stays unchanged. | Add them to the steps and to the grep checklist. | V |
| G13 | minor | steps 3-10 | Steps 3-10 have no done-when criteria. The migration ITs must also assert that `PAYMENT.AMOUNT` stays nullable (void rows) and that the comments are kept. `TICKET.PRICE` has no comment today, so "comments restated" does not hold. A risk row names a step 5 test that step 5 does not list. | Add the criteria and assertions; decide the comment. | V |
| N1 | nit | — | Step 9's TODO correction is already done (TODO.md). The ADR number may collide with the T-25 and T-30 ADRs; add the index row. Spike e also covers `Integer` (partner). A credit past 15 digits fails in MySQL strict mode. Mockito `verify` with `BigDecimal` is scale-sensitive; use `argThat(compareTo)`. | Align. | V |

## Claims confirmed

- Next migration versions: core-api V3, partner V3, ticket-api V4; no clash with the `db/seed` files.
- The line references of §2.
- The contract files with amounts; the reservation answers carry none.
- `ddl-auto: none`; `MODIFY` keeps the column position; `ALGORITHM=COPY`.
- `PaymentGateway` reads the amount from the entity.
- The journal-api mapper is unaffected.
- No Lombok `@Data` on money classes.
- The JDK gives HUF 2 fraction digits; `stripTrailingZeros()` of zero gives `BigDecimal.ZERO`.
- Partner and ticket-api depend on `lib/common`.
- `type: number` maps to `BigDecimal` (documented; not tried).

## Resolution (plan version 2, 2026-12-04)

Every gap is addressed in [plan.md](plan.md) version 2:

| Gaps | Where in version 2 |
|---|---|
| G1 | D29-5 `normalize` (always plain); the raw-text assertions in steps 5 to 7 |
| G2 | D29-5 (null currency) and D29-6 |
| G3 | D29-6 (20404 before the lock) |
| G4 | D29-4: CHECK constraints as the gate; step 11 |
| G5 | §2; §5.2 Jackson |
| G6 | D29-5 package; step 3 cases |
| G7 | §5.1 locking |
| G8 | §7 |
| G9 | D29-5 13-digit cap; §5.3 `maximum` |
| G10 | §4.3; §3 T-25; step 9 diff |
| G11 | §3 T-27 |
| G12 | §2; steps 4 to 8 |
| G13 | done-when criteria in steps 1 to 11; the migration IT assertions; the `TICKET.PRICE` comment |
| N1 | step 2 (index row); spike d (`Integer`); §5.1 strict mode; D29-1 matcher |
