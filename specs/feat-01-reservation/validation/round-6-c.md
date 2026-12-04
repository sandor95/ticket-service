# FEAT-01 validation round 6-c: scenarios S11 to S15

Source: [plan.md](../plan.md) version 6, [scenarios.md](../scenarios.md). Simulated strictly by plan.md, conventions of section 7.

Conventions adopted for all scenarios (plan.md is silent on the labels only, so these are labels, not rules):

- Transaction ids are labels chosen here (`tx-2000`, `tx-1000`). Partner reservation ids are labels `R1`.
- Reconciler and expiry job run at every full minute after `T0` (first run `T0+1 min`). Job locks are single-instance and do not skip rounds (`lockAtLeastFor` 30 s is shorter than the 60 s interval).
- Reconciler pick rule (section 5, `RECONCILER_MIN_AGE` strict): a row whose `UPDATED_AT` is `X` is first picked at `X + 4 min`. Each pick sets `UPDATED_AT` to the pick time, so an unchanged row is picked every 4 min.
- A `RECONCILIATION` journal entry is written per status change (section 5: "every outcome it reaches (a status change)").
- Local steps and successful calls take no time; the step numbers refer to section 4 (ticket-api flow) and section 3 (partner and core operations).

---

## S11 Partner down at confirm, seat still free

### Steps
1. T0, client: `POST /reservation` user 2000, `E2/S1`, card `C0002`, via main-api to ticket-api.
2. T0, ticket-api: step 1. Token check at core-api: `SUCCESS`. Pre-check: `GET /getEvents` and `GET /getEvent/E2` succeed (E2 starts T0+7 d, price 2000 HUF, `reserved` not checked). Passes.
3. T0, ticket-api: step 2. `RESERVATION_LOCK` (2000, E2) taken for `tx-2000`.
4. T0, ticket-api: step 3. `RESERVATION` inserted `PENDING`, `RESERVATION_HISTORY` `null -> PENDING` "request accepted".
5. T0, ticket-api to partner: step 4, hold. Partner: `S1` FREE, E2 not started, so the hold is set (`HOLD_TX_ID = tx-2000`, `HOLD_EXPIRES_AT = T0+30 min`), `TICKET_HISTORY` `HOLD` "held until T0+30min". Answer 200 `HELD`. ticket-api: `PENDING -> HELD` "seat held until T0+30min".
6. T0, ticket-api to core-api: step 5, `/pay` 2000 HUF, card `C0002`. Core: `PAYMENT_LOCK` taken (C0002, 2000, `tx-2000`, expires T0+60 s); token valid; card owned, not expired, currency matches, balance 2000 >= 2000. Debit to 0, `PAYMENT` `PAID`, lock deleted. Answer 200 success. ticket-api: `HELD -> PAID` "payment accepted".
7. T0, ticket-api to partner: step 6, confirm. Partner unreachable (outage T0 to T0+40 min): connect timeout, unknown after 10 s. Row stays `PAID`.
8. T0+10 s, ticket-api: step 9 deletes own `RESERVATION_LOCK`. Client answer: `202 20999` (step 6 unknown, no step 7 or 8 started).
9. T0+1, T0+2 min, reconciler: row `UPDATED_AT = T0`, age 1 and 2 min, not picked. Expiry job: nothing to clear.
10. T0+3 min, reconciler: age exactly 3 min, not strictly older, not picked.
11. T0+4 min, reconciler (pick 1): `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. `PAID` -> step 6, partner confirm unreachable, unknown, stays `PAID`. No status change, no journal entry.
12. T0+8, +12, +16, +20, +24, +28, +32, +36 min (picks 2 to 9): same as pick 1, all unreachable. `ATTEMPTS` 2 to 9.
13. T0+30 min, partner expiry job (partner reachable for its own jobs): `S1` has `SOLD_TX_ID` null and `HOLD_EXPIRES_AT <= NOW()` (T0+30). Hold cleared, `TICKET_HISTORY` `EXPIRE` by `EXPIRY_JOB` "hold expired at T0+30min". Seat is now `FREE`.
14. T0+40 min, reconciler (pick 10): `ATTEMPTS = 10`, `UPDATED_AT = T0+40`. `PAID` -> step 6, partner confirm. Partner reachable (outage excludes T0+40). Seat `FREE`, so the sale is made: `SOLD_TX_ID = tx-2000`, `RESERVATION_ID = R1`, `TICKET_HISTORY` `CONFIRM` "sold from free seat". Answer 200 SOLD. ticket-api: `PAID -> CONFIRMED` "sale confirmed R1", `PARTNER_RESERVATION_ID = R1`; `RECONCILIATION` journal entry. Row stays (terminal `CONFIRMED`).
15. T0+41 to T0+60 min: no non-terminal row, no hold, no lock. Nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION (`tx-2000`) | none | `CONFIRMED`, `PARTNER_RESERVATION_ID = R1`, `HOLD_EXPIRES_AT = T0+30`, `ATTEMPTS = 10`, `UPDATED_AT = T0+40`; kept (seat key) |
| ticket-api RESERVATION_HISTORY | none | `null -> PENDING` (T0, request accepted); `PENDING -> HELD` (T0, seat held until T0+30min); `HELD -> PAID` (T0, payment accepted); `PAID -> CONFIRMED` (T0+40, sale confirmed R1) |
| ticket-api RESERVATION_LOCK | none | taken T0, released T0+10 s; none left |
| partner TICKET `E2/S1` (HOLD / SOLD columns) | FREE | HELD by `tx-2000` (T0); FREE (T0+30, expiry); SOLD: `SOLD_TX_ID = tx-2000`, `RESERVATION_ID = R1`, hold cleared (T0+40) |
| partner TICKET_HISTORY | none | `HOLD` (T0, held until T0+30min); `EXPIRE` (T0+30, EXPIRY_JOB, hold expired at T0+30min); `CONFIRM` (T0+40, TICKET-API, sold from free seat) |
| core-api PAYMENT (`tx-2000`) | none | `PAID`, card `C0002`, user 2000, 2000 HUF (T0) |
| core-api PAYMENT_LOCK | none | taken T0 (C0002 / user 2000 / `tx-2000`, expires T0+60 s), released T0; none left |
| card balances | C0002 2000; C0001 1000; C0003 3000 | C0002 0; others unchanged |
| job locks | free | reconciler and expiry job acquire and release each minute; no round skipped |
| journal RECONCILIATION | none | 1 entry (T0+40, `PAID -> CONFIRMED`) |
| journal ERROR | none | none (`ATTEMPTS` 10 < 20) |

### Client answers
- T0+10 s: HTTP 202, `errorCode: 20999`, `transactionId: tx-2000`. Body `{success: false, errorCode: 20999, transactionId: "tx-2000"}`. (Passed through by main-api.)

No other answer: the client did not repeat (S20 covers repeats).

### Final state
The reservation `tx-2000` is `CONFIRMED` at T0+40 min with `PARTNER_RESERVATION_ID = R1`. The partner sold `E2/S1` to `tx-2000` once, the card paid 2000 HUF once. The client had been told 202 pending at T0+10 s. No lock is left. Between T0+30 min (hold expired and cleared) and T0+40 min the seat was FREE, so any other buyer could have taken it; in this scenario nobody did, and plan section 3.1 explicitly allows the sale from a free seat.

### Invariants
- I1 PASS: seat sold only to `tx-2000`.
- I2 PASS: 2000 HUF debited for `tx-2000`; it ends in the sale to `tx-2000` at T0+40 min.
- I3 PASS: hold expired at T0+30 min and was cleared by the expiry job at T0+30 min (lag 0).
- I4 PASS (vacuous): no payment definitively failed.
- I5 PASS: all four reservation status changes and the three partner changes (HOLD, EXPIRE, CONFIRM) have history rows with section 3.4 reasons.
- I6 PASS: client got 202 with `transactionId`, never success before `CONFIRMED`; the 202 is allowed by section 3.5.
- I7 PASS: every step is a separate short transaction; the remote calls are outside transactions.
- I8 PASS: no repeat call of any transaction; the sale and the debit happened once each.
- I9 PASS: the answer was 202, not a definite failure; the money was not refunded and ends in a sale.
- I10 PASS: row reached `CONFIRMED` at T0+40 min (services reachable from T0+40 min); lock released at T0+10 s.
- I11 PASS: `PAYMENT_LOCK` released at T0 after the success.
- I12 PASS: single instance per job, one writer per round, versions sequential.

### Plan gaps
none

### Verdict
CORRECT

---

## S12 Payment rejected, partner down at cancel

### Steps
1. T0, client: `POST /reservation` user 1000, `E2/S1`, card `C0001` (balance 1000).
2. T0, ticket-api: step 1. Token `SUCCESS`. Pre-check passes (price 2000 HUF).
3. T0, ticket-api: step 2. `RESERVATION_LOCK` (1000, E2) taken for `tx-1000`.
4. T0, ticket-api: step 3. `RESERVATION` `PENDING`, history `null -> PENDING` "request accepted".
5. T0, ticket-api to partner: step 4, hold. Partner reachable: `S1` FREE, hold set (`HOLD_TX_ID = tx-1000`, `HOLD_EXPIRES_AT = T0+30 min`), `TICKET_HISTORY` `HOLD`. Answer 200 `HELD`. ticket-api: `PENDING -> HELD` "seat held until T0+30min".
6. T0, ticket-api to core-api: step 5, `/pay` 2000 HUF, card `C0001`, user 1000. Core: `PAYMENT_LOCK` taken (C0001 / user 1000 / `tx-1000`, expires T0+60 s); token valid; card owned, not expired, currency matches; balance 1000 < 2000: `10101`. `PAYMENT` stored `REJECTED` with `ERROR_CODE 10101`. Lock deleted. Answer 400 `10101`.
7. T0, ticket-api: step 5 definite rejection. `HELD -> CANCELLING` "payment rejected 10101". Step 7: partner cancel (reason "payment rejected 10101") to the partner: unreachable (outage T0 to T0+45 min), connect timeout 10 s, unknown. Row stays `CANCELLING`.
8. T0+10 s, ticket-api: the step 7 call has ended, so the answer is sent: 400 `10101`. Step 9 deletes own lock.
9. T0+1 to T0+3 min, reconciler: `UPDATED_AT = T0`, not picked.
10. T0+4 min (pick 1): `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. `CANCELLING` -> step 7, partner cancel unreachable, unknown, stays `CANCELLING`. Picks 2 to 11 at T0+8, +12, ..., +44 are the same; the last at T0+44 is still before T0+45, so unreachable.
11. T0+30 min, partner expiry job: `S1` hold expired (`HOLD_EXPIRES_AT <= NOW()`), cleared, `TICKET_HISTORY` `EXPIRE` "hold expired at T0+30min" by `EXPIRY_JOB`. Seat `FREE`. (Partner is reachable for its own jobs.)
12. T0+48 min (pick 12, age 4 min since T0+44): `ATTEMPTS = 12`. Partner reachable (outage excludes T0+45 and later). Partner cancel: `S1` `FREE`, no hold of `tx-1000`, not sold: `200 NOTHING_TO_CANCEL`, no partner history row. Step 7: row deleted in the same transaction as `CANCELLING -> CANCELLED` "nothing to release". `RECONCILIATION` journal entry.
13. T0+49 to T0+60 min: nothing left.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION (`tx-1000`) | none | `PENDING`, `HELD`, `CANCELLING` (T0), then deleted (T0+48, `ATTEMPTS = 12`) |
| ticket-api RESERVATION_HISTORY | none | `null -> PENDING` (T0, request accepted); `PENDING -> HELD` (T0, seat held until T0+30min); `HELD -> CANCELLING` (T0, payment rejected 10101); `CANCELLING -> CANCELLED` (T0+48, nothing to release) |
| ticket-api RESERVATION_LOCK | none | taken T0, released T0+10 s |
| partner TICKET `E2/S1` | FREE | HELD by `tx-1000` (T0); FREE (T0+30, expiry); unchanged afterwards (no cancel row) |
| partner TICKET_HISTORY | none | `HOLD` (T0, held until T0+30min); `EXPIRE` (T0+30, EXPIRY_JOB, hold expired at T0+30min) |
| core-api PAYMENT (`tx-1000`) | none | `REJECTED`, `ERROR_CODE 10101`, card `C0001`, user 1000, 2000 HUF (T0) |
| core-api PAYMENT_LOCK | none | taken T0 (C0001 / user 1000 / `tx-1000`, expires T0+60 s), released T0; none left |
| card balances | C0001 1000 | C0001 1000 (unchanged) |
| job locks | free | reconciler and expiry job run each minute; no round skipped |
| journal RECONCILIATION | none | 1 entry (T0+48, `CANCELLING -> CANCELLED`) |
| journal ERROR | none | none (`ATTEMPTS` 12 < 20) |

### Client answers
- T0+10 s: HTTP 400, `errorCode: 10101`, `transactionId: tx-1000`. Body `{success: false, errorCode: 10101, transactionId: "tx-1000"}`.

### Final state
The reservation `tx-1000` is deleted at T0+48 min after the partner returned, with final history row `CANCELLING -> CANCELLED`, so the seat key is free. The seat `E2/S1` is FREE, the payment of user 1000 is `REJECTED` and was never debited (card C0001 still 1000 HUF). No lock is left. The hold was released by the expiry job at T0+30 min, before the cancel succeeded.

### Invariants
- I1 PASS: no sale.
- I2 PASS (vacuous): no debit for `tx-1000`.
- I3 PASS: hold expired at T0+30 min and was cleared at T0+30 min by the expiry job.
- I4 PASS: the seat held for `tx-1000` whose payment was definitively rejected was released (expiry at T0+30 min).
- I5 PASS: all reservation status changes and partner changes have history rows with reasons from section 3.4.
- I6 PASS: client got 400 `10101` with `transactionId` (section 3.5 definite failure).
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated transaction.
- I9 PASS: definite failure answer, money not debited (no debit in PAYMENT, card unchanged).
- I10 PASS: row removed at T0+48 min (partner reachable from T0+45 min); lock released at T0+10 s.
- I11 PASS: `PAYMENT_LOCK` released at T0 after the rejection.
- I12 PASS: single instance, sequential versions.

### Plan gaps
none

### Verdict
CORRECT

---

## S13 Double click

### Steps
1. T0, client A: `POST /reservation` user 2000, `E2/S1`, card `C0002`, transaction `tx-2000a`.
2. T0, ticket-api: step 1 passes (token and pre-check). Step 2: `RESERVATION_LOCK` (2000, E2) taken for `tx-2000a`. Step 3: `RESERVATION` `PENDING`, history `null -> PENDING`.
3. T0, ticket-api to partner: step 4, hold `tx-2000a` succeeds: `HOLD_EXPIRES_AT = T0+30 min`, `TICKET_HISTORY` `HOLD`. Status `HELD`, history `PENDING -> HELD`.
4. T0, ticket-api to core-api: step 5, `/pay` `tx-2000a`. Core takes `PAYMENT_LOCK` (C0002 / user 2000 / `tx-2000a`, expires T0+60 s). The call takes 2 s, so the call is in progress until T0+2 s.
5. T0+50 ms, client B: the same request again (new client request, so transaction `tx-2000b`). Step 1 passes (token and pre-check are successful calls, no time). Step 2: `RESERVATION_LOCK` (2000, E2) is held by `tx-2000a`, so taken fails: 409 `20012`. Nothing else changes. Step 9: `DELETE ... WHERE TRANSACTION_ID = tx-2000b` removes 0 rows; `tx-2000a`'s lock is untouched. Client B answered at T0+50 ms.
6. T0+2 s, core-api: `/pay` `tx-2000a` completes. Debit 2000 (C0002 to 0), `PAYMENT` `PAID`, lock deleted. Answer 200 success.
7. T0+2 s, ticket-api: step 5 success, `HELD -> PAID` "payment accepted".
8. T0+2 s, ticket-api to partner: step 6, confirm `tx-2000a`. Partner reachable: `S1` held by `tx-2000a`, hold not past its expiry (T0+2 s < T0+30 min): sold. `SOLD_TX_ID = tx-2000a`, `RESERVATION_ID = R1`, hold cleared, `TICKET_HISTORY` `CONFIRM` "sold". Answer 200 SOLD `R1`. ticket-api: `PAID -> CONFIRMED` "sale confirmed R1".
9. T0+2 s, ticket-api: step 9 deletes lock of `tx-2000a`. Client A answer 200 (sent after step 6, step 9 deletes lock).
10. T0+1 min onward: row is `CONFIRMED` (terminal); the reconciler and expiry job find nothing to do.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION (`tx-2000a`) | none | `CONFIRMED`, `PARTNER_RESERVATION_ID = R1` (T0+2 s); `tx-2000b` never inserted |
| ticket-api RESERVATION_HISTORY | none | `null -> PENDING` (T0, request accepted); `PENDING -> HELD` (T0, seat held until T0+30min); `HELD -> PAID` (T0+2 s, payment accepted); `PAID -> CONFIRMED` (T0+2 s, sale confirmed R1). Nothing for `tx-2000b` |
| ticket-api RESERVATION_LOCK | none | `tx-2000a` taken T0, released T0+2 s; none for `tx-2000b` |
| partner TICKET `E2/S1` | FREE | HELD by `tx-2000a` (T0); SOLD: `SOLD_TX_ID = tx-2000a`, `RESERVATION_ID = R1`, hold cleared (T0+2 s) |
| partner TICKET_HISTORY | none | `HOLD` (T0, held until T0+30min); `CONFIRM` (T0+2 s, sold) |
| core-api PAYMENT (`tx-2000a`) | none | `PAID`, card `C0002`, user 2000, 2000 HUF (T0+2 s). No row for `tx-2000b` |
| core-api PAYMENT_LOCK | none | taken T0 (`tx-2000a`), released T0+2 s; none left |
| card balances | C0002 2000 | C0002 0 |
| job locks | free | no change |
| journal RECONCILIATION / ERROR | none | none |

### Client answers
- Client A, T0+2 s: HTTP 200, `transactionId: tx-2000a`. Body `{success: true, transactionId: "tx-2000a", eventName: <E2 title from pre-check>, seatCode: "S1", startTime, endTime}`.
- Client B, T0+50 ms: HTTP 409, `errorCode: 20012`, no `transactionId` (no `RESERVATION` row was created for `tx-2000b`). Body `{success: false, errorCode: 20012}`.

### Final state
One purchase, `tx-2000a`, is `CONFIRMED` for `E2/S1` (partner reservation `R1`). The card paid 2000 HUF once. Client B was refused at the lock, before any payment call or hold. No row, history, lock or payment exists for `tx-2000b`.

### Invariants
- I1 PASS: `S1` sold to `tx-2000a` only.
- I2 PASS: 2000 HUF debited for `tx-2000a`, ends in the sale to `tx-2000a`.
- I3 PASS: no hold outlived its expiry; the hold was cleared by the sale.
- I4 PASS (vacuous): no payment failed.
- I5 PASS: each status change and partner change has its history row and reason.
- I6 PASS: client A got success only for `CONFIRMED`; client B got 409 20012 (section 3.5).
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated transaction id; `tx-2000a` debited and sold once.
- I9 PASS: client B's 409 is a definite failure, and no money of `tx-2000b` was ever debited; the debit of `tx-2000a` was not a failure.
- I10 PASS: `CONFIRMED` at T0+2 s; lock released at T0+2 s.
- I11 PASS: `PAYMENT_LOCK` released at T0+2 s after the success.
- I12 PASS: single writer per row; no same-version move.

### Plan gaps
none

### Verdict
CORRECT

---

## S14 Hold answer lost

### Steps
1. T0, client: `POST /reservation` user 2000, `E2/S1`, card `C0002`, transaction `tx-2000`.
2. T0, ticket-api: step 1 passes. Step 2: `RESERVATION_LOCK` (2000, E2) taken for `tx-2000`. Step 3: `RESERVATION` `PENDING`, history `null -> PENDING` "request accepted", `UPDATED_AT = T0`.
3. T0, ticket-api to partner: step 4, hold. Partner reached and stores the hold: `S1` `HOLD_TX_ID = tx-2000`, `HOLD_EXPIRES_AT = T0+30 min`, `TICKET_HISTORY` `HOLD` "held until T0+30min". Its answer does not arrive.
4. T0+30 s, ticket-api: read timeout (reached service, no answer). Outcome unknown. Step 4 unknown: row stays `PENDING`. Answer 503 `20404` (definite failure, row exists, so `transactionId` is included; no `PENDING` row reaches `/pay`).
5. T0+30 s, ticket-api: step 9 deletes own lock.
6. T0+1 to T0+3 min, reconciler: `PENDING` row with `UPDATED_AT = T0`, age 1 to 3 min, not picked. Expiry job: hold not yet expired.
7. T0+4 min, reconciler (pick 1): `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. `PENDING` -> `CANCELLING` "hold outcome unknown" (history). Step 7: partner cancel with reason "hold outcome unknown". Partner reachable: `S1` held by `tx-2000`, so hold cleared, `TICKET_HISTORY` `CANCEL` "hold outcome unknown". Answer 200 `FREE`. Row deleted in the same transaction as `CANCELLING -> CANCELLED` "seat released". Two `RECONCILIATION` journal entries (one per status change).
8. T0+5 to T0+60 min: nothing to do (no row, no hold, no lock). The expiry job finds no hold for `S1` at T0+30 min.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION (`tx-2000`) | none | `PENDING` (T0), `CANCELLING` (T0+4 min), deleted (T0+4 min, `ATTEMPTS = 1`) |
| ticket-api RESERVATION_HISTORY | none | `null -> PENDING` (T0, request accepted); `PENDING -> CANCELLING` (T0+4 min, hold outcome unknown); `CANCELLING -> CANCELLED` (T0+4 min, seat released) |
| ticket-api RESERVATION_LOCK | none | taken T0, released T0+30 s |
| partner TICKET `E2/S1` | FREE | HELD by `tx-2000` (T0); FREE (T0+4 min, cancel) |
| partner TICKET_HISTORY | none | `HOLD` (T0, held until T0+30min); `CANCEL` (T0+4 min, TICKET-API, hold outcome unknown) |
| core-api PAYMENT | none | none (`/pay` never called) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 2000 (unchanged) |
| job locks | free | reconciler and expiry job run each minute; no round skipped |
| journal RECONCILIATION | none | 2 entries (T0+4 min: `PENDING -> CANCELLING`, `CANCELLING -> CANCELLED`) |
| journal ERROR | none | none |

### Client answers
- T0+30 s: HTTP 503, `errorCode: 20404`, `transactionId: tx-2000`. Body `{success: false, errorCode: 20404, transactionId: "tx-2000"}`.

### Final state
The request ended as a definite failure at T0+30 s. The reconciler released the partner hold at T0+4 min and deleted the reservation row with its final history row. The seat `E2/S1` is FREE, no payment was made, and no lock is left.

### Invariants
- I1 PASS: no sale.
- I2 PASS (vacuous): no debit.
- I3 PASS: the hold was cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the hold of `tx-2000` was released by cancel (T0+4 min).
- I5 PASS: all reservation and partner changes have history rows with section 3.4 reasons.
- I6 PASS: client got 503 `20404` with `transactionId`, as section 3.5 defines.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated transaction id.
- I9 PASS: definite failure answer; no money was ever debited, so nothing needed a refund.
- I10 PASS: row deleted at T0+4 min; lock released at T0+30 s.
- I11 PASS (vacuous): no payment lock was taken.
- I12 PASS: single instance per job; sequential versions.

### Plan gaps
none

### Verdict
CORRECT

---

## S15 Token expires during the purchase

### Steps
1. T0+89 min 59 s, client: `POST /reservation` user 2000, `E2/S1`, card `C0002`, transaction `tx-2000`.
2. T0+89 min 59 s, ticket-api: step 1. Token check at core-api: `NOW < T0+90 min`, so `SUCCESS`. Pre-check passes (price 2000 HUF). Step 2: lock (2000, E2) taken. Step 3: `RESERVATION` `PENDING`, history `null -> PENDING`.
3. T0+89 min 59 s, ticket-api to partner: step 4, hold. Token check, pre-check and hold together take 1 s (scenario), so the hold call is processed at partner clock T0+89 min 59 s (assumption, see note) and the step ends at T0+90 min. Partner: `S1` FREE, hold set (`HOLD_TX_ID = tx-2000`, `HOLD_EXPIRES_AT = T0+119 min 59 s`), `TICKET_HISTORY` `HOLD` "held until T0+119min59s". Answer 200 `HELD`. ticket-api: `PENDING -> HELD` "seat held until T0+119min59s".
4. T0+90 min, ticket-api to core-api: step 5, `/pay` 2000 HUF, card `C0002`. Core checks the token first: `NOW >= T0+90 min`, so expired: 401 `10051`. Not stored, no `PAYMENT_LOCK` taken.
5. T0+90 min, ticket-api: step 5 definite rejection. `HELD -> CANCELLING` "payment rejected 10051". Step 7: partner cancel (reason "payment rejected 10051"), reachable: `S1` held by `tx-2000`, hold cleared, `TICKET_HISTORY` `CANCEL` "payment rejected 10051". Answer 200 `FREE`. Row deleted in the same transaction as `CANCELLING -> CANCELLED` "seat released".
6. T0+90 min, ticket-api: client answer 401 `10051` (sent after step 7). Step 9 deletes own lock.
7. T0+90 min to T0+149 min 59 s: nothing left (no row, hold or lock).

Note on step 3: the scenario gives one combined 1 s for token check, pre-check and hold. The split does not change any outcome of this scenario (the hold is cancelled at T0+90 min); the hold expiry is taken as T0+119 min 59 s.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION (`tx-2000`) | none | `PENDING` (T0+89m59s), `HELD`, `CANCELLING` (T0+90 min), deleted (T0+90 min) |
| ticket-api RESERVATION_HISTORY | none | `null -> PENDING` (request accepted); `PENDING -> HELD` (seat held until T0+119min59s); `HELD -> CANCELLING` (payment rejected 10051); `CANCELLING -> CANCELLED` (seat released). All at T0+89m59s to T0+90 min |
| ticket-api RESERVATION_LOCK | none | taken T0+89m59s, released T0+90 min |
| partner TICKET `E2/S1` | FREE | HELD by `tx-2000` (T0+89m59s); FREE (T0+90 min, cancel) |
| partner TICKET_HISTORY | none | `HOLD` (T0+89m59s, held until T0+119min59s); `CANCEL` (T0+90 min, TICKET-API, payment rejected 10051) |
| core-api PAYMENT | none | none (token rejected before storage) |
| core-api PAYMENT_LOCK | none | none (token check precedes the lock) |
| card balances | C0002 2000 | C0002 2000 (unchanged) |
| job locks | free | no change |
| journal RECONCILIATION / ERROR | none | none (no reconciler action) |

### Client answers
- T0+90 min: HTTP 401, `errorCode: 10051`, `transactionId: tx-2000`. Body `{success: false, errorCode: 10051, transactionId: "tx-2000"}`.

### Final state
The purchase of `tx-2000` ended as a definite failure at T0+90 min because the token expired during the purchase. The hold was cancelled in the same moment, the reservation row was deleted with its final history row, the seat `E2/S1` is FREE, and the card was not debited.

### Invariants
- I1 PASS: no sale.
- I2 PASS (vacuous): no debit.
- I3 PASS: the hold was cleared at T0+90 min, before its expiry at T0+119 min 59 s.
- I4 PASS: the hold of `tx-2000` whose payment definitively failed was released by cancel.
- I5 PASS: all reservation and partner changes have history rows with section 3.4 reasons.
- I6 PASS: client got 401 `10051` with `transactionId` (section 3.5 definite failure).
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated transaction id.
- I9 PASS: definite failure, no money debited, card still 2000 HUF.
- I10 PASS: row deleted at T0+90 min; lock released at T0+90 min.
- I11 PASS (vacuous): no payment lock was taken, so none can block.
- I12 PASS: single instance per job; sequential versions.

### Plan gaps
none

### Verdict
CORRECT

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S11 Partner down at confirm, seat still free | CORRECT | none | 0 |
| S12 Payment rejected, partner down at cancel | CORRECT | none | 0 |
| S13 Double click | CORRECT | none | 0 |
| S14 Hold answer lost | CORRECT | none | 0 |
| S15 Token expires during the purchase | CORRECT | none | 0 |
