# FEAT-01 validation round 7, reviewer c: S11 to S15

Simulated strictly by [plan.md](../plan.md) version 7 (sections 1 to 7), initial state from [scenarios.md](../scenarios.md). Time is relative to `T0`. Notation: `tx-N` is ticket-api's transaction id of the named request; `R-N` is the partner's generated `RESERVATION_ID`.

Conventions applied in all scenarios (section 7 and section 1): local steps and successful calls take no time; ticket-api's reconciler ticks and the partner's expiry job tick at `T0 + n min`; a call to an unreachable service fails after 10 s; a call to a service that does not answer fails after 30 s; an outage "from A to B" includes A and excludes B; `RECONCILER_MIN_AGE` is strict (a row is picked when its `UPDATED_AT` is more than 3 min old). Per section 1, the reconciler's `ATTEMPTS` increment sets `UPDATED_AT`, so a row that stays unsettled is picked every 4 minutes, not every minute. This is what the text prescribes; it is recorded as an observation only, not as a gap.

## S11 Partner down at confirm, seat still free

### Steps
1. T0, main-api to ticket-api `POST /reservation` (user 2000, `E2/S1`, `C0002`), `tx-2000`. Step 1: token check at core (`/token/validate/2000`) returns SUCCESS. Pre-check: `getEvents` and `getEvent` succeed (`E2` not started, price 2000 HUF, `reserved` false). The outage starts with the confirm call, so earlier partner calls succeed.
2. T0, step 2: `RESERVATION_LOCK` (2000, E2) taken by `tx-2000`.
3. T0, step 3: `RESERVATION` inserted `PENDING`. History `null -> PENDING` "request accepted".
4. T0, step 4: partner hold (`TICKET-API`, `tx-2000`) succeeds. `S1` FREE to HELD, `HOLD_EXPIRES_AT = T0+30`. `TICKET_HISTORY` HOLD "held until T0+30 min". Answer 200 HELD. Row to `HELD`, history `PENDING -> HELD` "seat held until T0+30 min".
5. T0, step 5: core `/pay` (2000 HUF, `C0002`). No `PAYMENT` row, no active lock. Lock taken (`C0002`, user 2000, `tx-2000`, `EXPIRES_AT = T0+60 s`). Card, currency and balance (2000 >= 2000) pass. Debit to 0, `PAYMENT` `PAID`, lock deleted. Answer 200. Row to `PAID`, history `HELD -> PAID` "payment accepted".
6. T0, step 6: partner confirm (`TICKET-API`, `tx-2000`). Unreachable (this call starts the outage). Connect timeout, unknown outcome at T0+10 s. Row stays `PAID` (no write, `UPDATED_AT = T0`).
7. T0+10 s, step 9: own lock released. Step 6 unknown: answer 202 20999 with `tx-2000`.
8. T0+30, partner expiry job (partner is reachable for its own job): `S1` hold `tx-2000` with `HOLD_EXPIRES_AT <= NOW()` cleared. `TICKET_HISTORY` EXPIRE "hold expired at T0+30 min" by `EXPIRY_JOB`. `S1` FREE.
9. Reconciler ticks T0+1, +2, +3: row not older than 3 min, not picked.
10. T0+4, reconciler attempt 1 (`ATTEMPTS = 1`, `UPDATED_AT = T0+4`). Status `PAID`, step 6: confirm unreachable (outage), 10 s, unknown. No status change, so no journal entry.
11. T0+8, +12, +16, +20, +24, +28, +32, +36: attempts 2 to 9. Each confirm is unreachable (10 s), unknown, no status change.
12. T0+40: outage ends (excluded). Attempt 10 (`UPDATED_AT = T0+40`). Confirm succeeds: `S1` is FREE and the event has not started, so the partner sells it. `SOLD_TX_ID = tx-2000`, `SOLD_CALLER = TICKET-API`, `RESERVATION_ID = R-11`, hold cleared. `TICKET_HISTORY` CONFIRM "sold from free seat". Answer 200 SOLD. Row to `CONFIRMED`, history `PAID -> CONFIRMED` "sale confirmed R-11", `PARTNER_RESERVATION_ID = R-11`. One `RECONCILIATION` journal entry.
13. T0+40 to T0+60: no further action. Attempts 10 is below the alert threshold of 20, so no `ERROR` entry. The client does not repeat the request.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | one row `tx-2000`, `CONFIRMED` at T0+40, `ATTEMPTS = 10`, `PARTNER_RESERVATION_ID = R-11`; intermediate states PENDING (T0), HELD (T0), PAID (T0) |
| RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> CONFIRMED` "sale confirmed R-11" (T0+40, reconciler) |
| RESERVATION_LOCK | none | none (taken at T0, released at T0+10 s) |
| partner TICKET `S1` | FREE | HELD by (TICKET-API, `tx-2000`) at T0, FREE at T0+30 (expiry), SOLD by (TICKET-API, `tx-2000`), `RESERVATION_ID = R-11` at T0+40 |
| TICKET_HISTORY | none | 3 rows: HOLD "held until T0+30 min" (T0); EXPIRE "hold expired at T0+30 min" (T0+30, EXPIRY_JOB); CONFIRM "sold from free seat" (T0+40) |
| core PAYMENT | none | `tx-2000`, `PAID`, user 2000, `C0002`, 2000 HUF (T0) |
| PAYMENT_LOCK | none | created at T0 for (`C0002`, 2000, `tx-2000`), deleted at T0 |
| card balance `C0002` | 2000 | 0 |
| job locks | none | reconciler lock taken on each tick from T0+4 (single instance, no contention); expiry lock taken each minute |
| journal RECONCILIATION | none | 1 entry at T0+40 (`PAID -> CONFIRMED`) |
| journal ERROR | none | none |

### Client answers
- T0+10 s: HTTP 202, `errorCode 20999`, `transactionId tx-2000`. No later answer (the client did not repeat).

### Final state
The seat `S1` is sold to `tx-2000` (`R-11`), the reservation is `CONFIRMED` at T0+40, the debit of 2000 HUF stands and the card balance is 0. The hold expired at T0+30 while the partner was down for ticket-api; the sale at T0+40 is a "sold from free seat" confirm. Observation: the client got 202 and never learned the final outcome, which is the designed behavior for a pending outcome.

### Invariants
- I1 PASS: `S1` sold only to `tx-2000`.
- I2 PASS: the debit of `tx-2000` ends in its sale at T0+40.
- I3 PASS: the hold expired at T0+30 and was cleared at T0+30 (0 s late), before the sale.
- I4 PASS (not triggered): the payment succeeded; no hold of a failed payment.
- I5 PASS: every status change and partner change has a history row with a section 3.4 reason; ATTEMPTS increments are not status changes.
- I6 PASS: the only client answer is 202 20999 with `transactionId`, as section 3.5 requires; no success was given before `CONFIRMED`.
- I7 PASS: each step is its own transaction; the reconciler's remote calls are outside transactions.
- I8 PASS: the repeated confirm calls with `tx-2000` (ten attempts) produced one sale.
- I9 PASS (not triggered): the answer was 202, not a definite failure; the money was not refunded and the sale completed.
- I10 PASS: the row became `CONFIRMED` once the partner was reachable; the lock was released at T0+10 s.
- I11 PASS: the payment lock was released at T0 after success.
- I12 PASS: one partner instance and one ticket-api instance; each round had one writer.

### Plan gaps
none

### Verdict
CORRECT

## S12 Payment rejected, partner down at cancel

### Steps
1. T0, step 1: token check (user 1000) SUCCESS. Pre-check passes (`E2` not started, `S1` 2000 HUF, `reserved` false).
2. T0, step 2: `RESERVATION_LOCK` (1000, E2) taken by `tx-1000`.
3. T0, step 3: `RESERVATION` inserted `PENDING`, history `null -> PENDING` "request accepted".
4. T0, step 4: partner hold succeeds. `S1` FREE to HELD by (TICKET-API, `tx-1000`), `HOLD_EXPIRES_AT = T0+30`. `TICKET_HISTORY` HOLD "held until T0+30 min". Row `HELD`, history "seat held until T0+30 min".
5. T0, step 5: core `/pay` (2000 HUF, `C0001`, user 1000). No `PAYMENT` row, no active lock. Lock taken (`C0001`, 1000, `tx-1000`). Card owned, not expired, currency HUF. Balance 1000 < 2000: business rejection 10101. `PAYMENT` stored `REJECTED`, `ERROR_CODE = 10101`. Lock deleted. Answer 400 10101. Row to `CANCELLING`, history `HELD -> CANCELLING` "payment rejected 10101".
6. T0, step 7: partner cancel (reason "payment rejected 10101"). This is the call that starts the outage, so it fails after the 10 s connect timeout: unknown. Row stays `CANCELLING`.
7. T0+10 s, step 9: own lock released. The client answer is sent: 400 10101 with `tx-1000`.
8. T0+30, partner expiry job: `S1` hold of `tx-1000` cleared. `TICKET_HISTORY` EXPIRE "hold expired at T0+30 min" by `EXPIRY_JOB`. `S1` FREE.
9. Reconciler attempts on the row at T0+4, +8, +12, +16, +20, +24, +28, +32, +36, +40 (attempts 1 to 10). Each runs the cancel, which is unreachable (10 s each, unknown). No status change, no journal entry. Attempt 11 at T0+44 also fails (outage excludes T0+45, and T0+44 is inside it).
10. T0+48, attempt 12 (partner reachable). Cancel for `tx-1000`: `S1` is FREE, so the partner answers 200 NOTHING_TO_CANCEL with no partner history row. Row deleted, history `CANCELLING -> CANCELLED` "nothing to release". One `RECONCILIATION` journal entry.
11. T0+48 to T0+60: nothing more. Attempts 12 is below the alert threshold of 20, so no `ERROR` entry.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | row `tx-1000` created at T0 (`PENDING`, `HELD`, `CANCELLING`), deleted at T0+48 |
| RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> CANCELLING` "payment rejected 10101" (T0); `CANCELLING -> CANCELLED` "nothing to release" (T0+48) |
| RESERVATION_LOCK | none | created at T0 for (1000, E2), deleted at T0+10 s |
| partner TICKET `S1` | FREE | HELD by (TICKET-API, `tx-1000`) at T0, FREE at T0+30 (expiry); FREE at T0+48 |
| TICKET_HISTORY | none | 2 rows: HOLD "held until T0+30 min" (T0, TICKET-API); EXPIRE "hold expired at T0+30 min" (T0+30, EXPIRY_JOB). No CANCEL row (NOTHING_TO_CANCEL writes none) |
| core PAYMENT | none | `tx-1000`, `REJECTED`, `ERROR_CODE 10101`, user 1000, `C0001`, 2000 HUF (T0) |
| PAYMENT_LOCK | none | created at T0 for (`C0001`, 1000, `tx-1000`), deleted at T0 |
| card balance `C0001` | 1000 | 1000 (no debit) |
| job locks | none | reconciler lock taken on each tick that picks the row (T0+4 to T0+48); expiry lock each minute |
| journal RECONCILIATION | none | 1 entry at T0+48 (`CANCELLING -> CANCELLED`) |
| journal ERROR | none | none |

### Client answers
- T0+10 s: HTTP 400, `errorCode 10101`, `transactionId tx-1000`.

### Final state
The request was rejected for insufficient funds (10101), the balance stays 1000 HUF and no payment was debited. The seat hold of `tx-1000` expired at T0+30 and was cleared by the expiry job. The reconciler's cancel reached the partner at T0+48, found the seat FREE, returned NOTHING_TO_CANCEL, and deleted the reservation row. No seat or money is left in an unsettled state.

### Invariants
- I1 PASS: no sale.
- I2 PASS (not triggered): no debit, and no sale.
- I3 PASS: the hold was cleared by the expiry job at its expiry (T0+30).
- I4 PASS: the seat held for the rejected payment was released by expiry at T0+30.
- I5 PASS: every status change and partner change has a history row with a section 3.4 reason; NOTHING_TO_CANCEL writes no partner row, as section 3.1 requires.
- I6 PASS: the only client answer is 400 10101, as section 3.5 and step 5 require.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated debit or sale.
- I9 PASS: after the 400 answer the money was not debited.
- I10 PASS: the row left `CANCELLING` at T0+48 while the services were reachable; the lock was released at T0+10 s.
- I11 PASS: the payment lock was released at T0 after the rejection.
- I12 PASS: one writer per round; one instance per service.

### Plan gaps
none

### Verdict
CORRECT

## S13 Double click

### Steps
1. T0, request A (`tx-A`, user 2000, `E2/S1`, `C0002`): token SUCCESS, pre-check passes, `RESERVATION_LOCK` (2000, E2) taken by `tx-A`.
2. T0, request A: `RESERVATION` `PENDING`, history `null -> PENDING`. Partner hold succeeds (`S1` HELD by (TICKET-API, `tx-A`), expiry T0+30). `TICKET_HISTORY` HOLD. Row `HELD`, history "seat held until T0+30 min".
3. T0, request A, step 5: core `/pay` (2000 HUF, `C0002`) takes 2 s. Assumption: core takes its payment lock and debits at call start; the outcome of this scenario does not depend on it. Lock (`C0002`, 2000, `tx-A`) taken, debit 2000 to 0, `PAYMENT` `PAID`, lock deleted. The answer arrives at T0+2 s.
4. T0+50 ms, request B (`tx-B`, same user, event, seat, card): token check SUCCESS (core serves it while `/pay` of A is in flight), pre-check passes.
5. T0+50 ms, request B, step 2: insert into `RESERVATION_LOCK` (2000, E2) fails because `tx-A` owns it. Answer 409 20012. Nothing else changes: no `RESERVATION` row, no history row, no partner call, no core call.
6. T0+2 s, request A, step 5 answer PAID: row to `PAID`, history `HELD -> PAID` "payment accepted" (T0+2 s).
7. T0+2 s, request A, step 6: partner confirm (`tx-A`). `S1` HELD by (TICKET-API, `tx-A`), own hold not past expiry, event not started: sell. `SOLD_TX_ID = tx-A`, `RESERVATION_ID = R-13`, hold cleared. `TICKET_HISTORY` CONFIRM "sold". Answer 200 SOLD. Row to `CONFIRMED`, history `PAID -> CONFIRMED` "sale confirmed R-13".
8. T0+2 s, request A, step 9: `RESERVATION_LOCK` released. Client answer 200 success (section 3.5).
9. T0+2 s to T0+60 min: row `CONFIRMED` is terminal, not picked by the reconciler. Partner has no holds to expire. No further events.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | row `tx-A`, `CONFIRMED` at T0+2 s; no row for `tx-B` |
| RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment accepted" (T0+2 s); `PAID -> CONFIRMED` "sale confirmed R-13" (T0+2 s) |
| RESERVATION_LOCK | none | `tx-A` created at T0, deleted at T0+2 s; request B's insert refused (no row) |
| partner TICKET `S1` | FREE | HELD by (TICKET-API, `tx-A`) at T0; SOLD by (TICKET-API, `tx-A`), `RESERVATION_ID = R-13` at T0+2 s |
| TICKET_HISTORY | none | 2 rows: HOLD "held until T0+30 min" (T0); CONFIRM "sold" (T0+2 s) |
| core PAYMENT | none | `tx-A`, `PAID`, user 2000, `C0002`, 2000 HUF (T0+2 s) |
| PAYMENT_LOCK | none | created for (`C0002`, 2000, `tx-A`) and deleted at the end of the payment; none for request B |
| card balance `C0002` | 2000 | 0 |
| job locks | none | none taken (no reconciler or expiry action) |
| journal RECONCILIATION / ERROR | none | none |

### Client answers
- T0+50 ms, request B: HTTP 409, `errorCode 20012`, no `transactionId` (no `RESERVATION` row exists for request B, section 3.5).
- T0+2 s, request A: HTTP 200, `success: true`, `transactionId tx-A`, event name, seat `S1`, start and end time from the pre-check.

### Final state
One purchase, `tx-A`, is `CONFIRMED`: the seat is sold once to `tx-A` (`R-13`) and the card paid 2000 HUF. The double click was stopped at step 2 of request B by `RESERVATION_LOCK`, so it never reached core-api and never created a second payment, hold or row.

### Invariants
- I1 PASS: one sale, to `tx-A`.
- I2 PASS: the debit of `tx-A` ends in its sale at T0+2 s.
- I3 PASS: the hold was cleared by the sale before any expiry.
- I4 PASS (not triggered): no failed payment.
- I5 PASS: every status change and partner change has a section 3.4 history row.
- I6 PASS: request A's success follows `CONFIRMED`; request B's 409 follows section 3.5.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: request B made no call with a transaction that could debit or sell.
- I9 PASS: request B's 409 is a definite failure and no money of `tx-B` was debited (it never reached core).
- I10 PASS: `CONFIRMED` is reached without the reconciler; no lock outlives its request.
- I11 PASS: the payment lock was released after the success.
- I12 PASS: one writer per row.

### Plan gaps
none

### Verdict
CORRECT

## S14 Hold answer lost

### Steps
1. T0, step 1: token SUCCESS for user 2000; pre-check passes.
2. T0, step 2: `RESERVATION_LOCK` (2000, E2) taken by `tx-2000`.
3. T0, step 3: `RESERVATION` inserted `PENDING`, history `null -> PENDING` "request accepted". `UPDATED_AT = T0`.
4. T0, step 4: partner hold (TICKET-API, `tx-2000`) reaches the partner. `S1` FREE to HELD by (TICKET-API, `tx-2000`), `HOLD_EXPIRES_AT = T0+30`, `TICKET_HISTORY` HOLD "held until T0+30 min". The partner's answer does not come back: ticket-api's 30 s read timeout fires at T0+30 s. Outcome unknown; the row stays `PENDING` with no write.
5. T0+30 s, step 9: own lock released. Step 4 unknown: answer 503 20404 with `tx-2000`.
6. Reconciler ticks T0+1, +2, +3: row `UPDATED_AT = T0` is not older than 3 min, not picked.
7. T0+4, reconciler picks the row (`ATTEMPTS = 1`, `UPDATED_AT = T0+4`). Status `PENDING` to `CANCELLING` (reason "hold outcome unknown"), history row, `RECONCILIATION` journal entry #1. Step 7: partner cancel (TICKET-API, `tx-2000`, reason "hold outcome unknown"). Reachable. `HOLD_TX_ID` = tx, so the hold is cleared; `TICKET_HISTORY` CANCEL "hold outcome unknown". Answer 200 FREE. Row deleted, history `CANCELLING -> CANCELLED` "seat released", `RECONCILIATION` journal entry #2. Section 5 writes one journal entry per status change.
8. T0+30, partner expiry job: no hold left, nothing to clear, no history row.
9. T0+5 to T0+60: nothing more; the lock was released at T0+30 s and no `RESERVATION_LOCK` is older than 3 min.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | row `tx-2000` created at T0 (`PENDING`), deleted at T0+4 |
| RESERVATION_HISTORY | none | 3 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> CANCELLING` "hold outcome unknown" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4) |
| RESERVATION_LOCK | none | created at T0 for (2000, E2), deleted at T0+30 s |
| partner TICKET `S1` | FREE | HELD by (TICKET-API, `tx-2000`) at T0, FREE at T0+4 (cancel) |
| TICKET_HISTORY | none | 2 rows: HOLD "held until T0+30 min" (T0, TICKET-API); CANCEL "hold outcome unknown" (T0+4, TICKET-API) |
| core PAYMENT | none | none (no `/pay` call) |
| PAYMENT_LOCK | none | none |
| card balance `C0002` | 2000 | 2000 |
| job locks | none | reconciler lock taken at the T0+4 tick |
| journal RECONCILIATION | none | 2 entries at T0+4 (`PENDING -> CANCELLING`, `CANCELLING -> CANCELLED`) |
| journal ERROR | none | none |

### Client answers
- T0+30 s: HTTP 503, `errorCode 20404`, `transactionId tx-2000`.

### Final state
The request failed definitively with 503 20404 at T0+30 s, and no payment was made. The partner had stored the hold at T0, and the reconciler released it at T0+4 with a cancel, which returned FREE. The reservation row and the request's lock are gone; `S1` is FREE and the card balance is unchanged.

### Invariants
- I1 PASS: no sale.
- I2 PASS (not triggered): no debit.
- I3 PASS: the hold was cleared by cancel at T0+4, well before its expiry at T0+30, so no expiry delay applies.
- I4 PASS: the seat held for `tx-2000` (whose payment never ran) was released by cancel.
- I5 PASS: every status change and partner change has a section 3.4 history row.
- I6 PASS: the client got 503 20404 with `transactionId`, a definite failure per section 3.5 and step 4.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated debit or sale.
- I9 PASS: after the 503 answer, no debit occurred.
- I10 PASS: the row was deleted at T0+4; the lock was released at T0+30 s.
- I11 PASS (not triggered): no payment lock was taken.
- I12 PASS: one writer per row, one instance per service.

### Plan gaps
none

### Verdict
CORRECT

## S15 Token expires during the purchase

### Steps
1. T0+89 min 59 s, step 1: token check for user 2000 SUCCESS (`NOW < T0+90 min`). Pre-check passes. The scenario's 1 s is spent across the pre-check and the hold.
2. T0+89 min 59 s, step 2: `RESERVATION_LOCK` (2000, E2) taken by `tx-2000`.
3. T0+89 min 59 s, step 3: `RESERVATION` inserted `PENDING`, history `null -> PENDING` "request accepted".
4. T0+89 min 59 s, step 4: partner hold succeeds. `S1` FREE to HELD by (TICKET-API, `tx-2000`), `HOLD_EXPIRES_AT = T0+119 min 59 s`. `TICKET_HISTORY` HOLD "held until T0+119 min 59 s". Row `HELD`, history "seat held until T0+119 min 59 s". Assumption: the partner's write time is T0+89 min 59 s; the 1 s is outcome-independent, and HOLD_EXPIRES_AT would only move 1 s.
5. T0+90 min 00 s, step 5: core `/pay` (2000 HUF, `C0002`). The token is no longer valid (`NOW >= T0+90 min`): 401 10051, not stored, no lock taken, balance unchanged. Definite rejection: row `HELD` to `CANCELLING`, history "payment rejected 10051".
6. T0+90 min 00 s, step 7: partner cancel (TICKET-API, `tx-2000`, reason "payment rejected 10051"). Reachable. `HOLD_TX_ID` = tx, so the hold is cleared; `TICKET_HISTORY` CANCEL "payment rejected 10051". Answer 200 FREE. Row deleted, history `CANCELLING -> CANCELLED` "seat released".
7. T0+90 min 00 s, step 9: own lock released. Client answer 401 10051 with `tx-2000` (sent after step 7 ran).
8. T0+90 min 00 s to T0+149 min 59 s: no `RESERVATION` row, no hold, no reconciler work. Nothing further happens.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | row `tx-2000` created at T0+89 min 59 s (`PENDING`, `HELD`, `CANCELLING`), deleted at T0+90 min |
| RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0+89:59); `PENDING -> HELD` "seat held until T0+119 min 59 s" (T0+89:59); `HELD -> CANCELLING` "payment rejected 10051" (T0+90:00); `CANCELLING -> CANCELLED` "seat released" (T0+90:00) |
| RESERVATION_LOCK | none | created at T0+89:59 for (2000, E2), deleted at T0+90:00 |
| partner TICKET `S1` | FREE | HELD by (TICKET-API, `tx-2000`) at T0+89:59; FREE at T0+90:00 (cancel) |
| TICKET_HISTORY | none | 2 rows: HOLD "held until T0+119 min 59 s" (T0+89:59); CANCEL "payment rejected 10051" (T0+90:00, TICKET-API) |
| core PAYMENT | none | none (token error is not stored) |
| PAYMENT_LOCK | none | none (the token check fails before the lock) |
| card balance `C0002` | 2000 | 2000 |
| job locks | none | none |
| journal RECONCILIATION / ERROR | none | none |

### Client answers
- T0+90 min 00 s: HTTP 401, `errorCode 10051`, `transactionId tx-2000`.

### Final state
The purchase ended with a definite failure, 401 10051 for the expired token. The payment never started and no money moved. The seat hold created at T0+89:59 was cancelled at T0+90:00 by the request's own cancel, so `S1` is FREE and no reservation row remains.

### Invariants
- I1 PASS: no sale.
- I2 PASS (not triggered): no debit.
- I3 PASS: the hold was cleared by cancel at T0+90:00, long before its expiry at T0+119:59.
- I4 PASS: the seat held for `tx-2000` (payment definitely failed) was released by cancel.
- I5 PASS: every status change and partner change has a section 3.4 history row.
- I6 PASS: the client got 401 10051 with `transactionId`, per section 3.5.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated debit or sale.
- I9 PASS: after the 401 answer, no debit occurred.
- I10 PASS: the row was deleted at T0+90:00; the lock was released at T0+90:00.
- I11 PASS (not triggered): the token check failed before the payment lock.
- I12 PASS: one writer per row, one instance per service.

### Plan gaps
none

### Verdict
CORRECT

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S11 Partner down at confirm, seat still free | CORRECT | none | 0 |
| S12 Payment rejected, partner down at cancel | CORRECT | none | 0 |
| S13 Double click | CORRECT | none | 0 |
| S14 Hold answer lost | CORRECT | none | 0 |
| S15 Token expires during the purchase | CORRECT | none | 0 |

## Diagram contradictions (section 10 against the text; the text wins)

- 10.2, the payment-rejected branch: the diagram deletes the row and writes `CANCELLED` unconditionally after the cancel call. Section 4 step 7 deletes only on 200 FREE or NOTHING_TO_CANCEL; on 409 90011 the status goes back to `PAID`, and on an unknown outcome it stays `CANCELLING`.
- 10.2, the confirm-rejected branch: the diagram deletes the row and writes `REFUNDED` unconditionally after the refund call. Section 4 step 8 deletes only on 200; otherwise the row stays `REFUND_PENDING`.
- 10.3, the refund branch: `refund -- other --> wait` omits the `ERROR` journal entry that section 3.3 requires for a core refund 409.
- 10.3, the GET /pay branch: the `REFUNDED -> ERROR journal entry, wait` case from section 5 is missing from the diagram.
- 10.2, the hold-rejected label "400 + 200xx" is a notation shorthand; the codes are 20001, 20002, 20010, 20011. Not a contradiction, noted for clarity only.
