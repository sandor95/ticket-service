# FEAT-01 validation round 3-c: scenarios S12 to S16

Simulated strictly by [plan.md](../plan.md) version 3, section 7 conventions, from the initial state in [scenarios.md](../scenarios.md). Times are relative to `T0`. Local steps and successful calls take no time. Reconciler and expiry job run at every full minute. The reconciler picks a row when `UPDATED_AT` is strictly older than 3 min. Client body `transactionId` is present only when a `RESERVATION` row was created (section 3.5 note).

Common notation: `tx-A` is the transaction id generated for the request in each scenario (step 2). `S1` is seat `E2/S1`. "Unreachable" means a connection failure with no simulated duration; no outcome below depends on that duration.

---

## S12 Payment rejected, partner down at cancel

### Steps
1. T0, client: user 1000 `POST /reservation` for `E2/S1` with `C0001`. Plan 4 step 1: token valid (until T0+90); pre-check at partner: event not started, price 2000 HUF. Passes, partner still reachable.
2. T0, ticket-api: step 2, take `RESERVATION_LOCK` (1000, E2) owned by `tx-A`. Passes.
3. T0, ticket-api: step 3, insert `RESERVATION` `PENDING`, amount 2000, currency HUF, card `C0001`; history `null -> PENDING` "request accepted".
4. T0, ticket-api to partner: step 4, `POST /hold`. Partner 3.1: seat FREE, event open, no tx match, so set `HOLD_TX_ID = tx-A`, `HOLD_EXPIRES_AT = T0+30`; `TICKET_HISTORY` `HOLD` "held until T0+30min". Answer 200 HELD. ticket-api: `HELD`, history `PENDING -> HELD` "seat held until T0+30min".
5. T0, ticket-api to core: step 5, `POST /pay` 2000 HUF, `C0001`. Core 3.2: token valid, no `PAYMENT`, no lock; card owned by user 1000, not expired, currency matches; balance 1000 < 2000, so 10101. Stores `PAYMENT` `REJECTED`, `ERROR_CODE 10101`; lock released; balance unchanged. Answer 400 10101. Step 5 definite rejection: row `CANCELLING`, history `HELD -> CANCELLING` "payment rejected 10101"; the client answer is the one step 5 names (400 10101), it does not wait for step 7.
6. T0, ticket-api to partner: step 7, `POST /cancel` with reason "payment rejected 10101". Partner unreachable from this call until T0+45. Unknown: row stays `CANCELLING`. No history row.
7. T0, ticket-api: step 9, release `RESERVATION_LOCK` `tx-A`. Request ends.
8. T0+30, partner expiry job (partner's own job, not affected by the outage): ticket with `HOLD_TX_ID = tx-A`, `SOLD_TX_ID` null, `HOLD_EXPIRES_AT <= NOW()`. Clears hold, history `EXPIRE` "hold expired at T0+30min", caller `EXPIRY_JOB`. Seat `FREE`.
9. T0+1, T0+2, T0+3, reconciler: row `UPDATED_AT = T0`, age 1, 2, 3 min. Not strictly older than 3 min, so skipped.
10. T0+4, reconciler: row `CANCELLING`, age 4 min. Picked: `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Step 7: cancel with reason "payment rejected 10101". Partner unreachable. Unknown: stays `CANCELLING`. Attempts that fail write no history row (only `ATTEMPTS` changes).
11. T0+8, T0+12, ..., T0+44, reconciler: each pick happens 4 min after the previous pick (each pick sets `UPDATED_AT`), `ATTEMPTS` 2 to 11. Each partner cancel fails, since T0+44 is inside the outage (T0+45 is the first success). Alert threshold of 20 not reached.
12. T0+48, reconciler: row age 4 min since T0+44, picked, `ATTEMPTS = 12`. Partner reachable (T0+45 succeeds). Step 7: no hold for `tx-A` (cleared at T0+30), so 200 `NOTHING_TO_CANCEL`, no partner history row. Delete `RESERVATION` row and write history `CANCELLING -> CANCELLED` "nothing to release" in the same transaction.
13. T0+49 to T0+60: no `RESERVATION`, no lock, no hold. Window ends.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | T0: PENDING, HELD, then CANCELLING (`UPDATED_AT` T0). T0+48: deleted (`ATTEMPTS` 12). |
| ticket-api RESERVATION_HISTORY | none | +4 rows: T0 `null -> PENDING` "request accepted"; T0 `PENDING -> HELD` "seat held until T0+30min"; T0 `HELD -> CANCELLING` "payment rejected 10101"; T0+48 `CANCELLING -> CANCELLED` "nothing to release". |
| ticket-api RESERVATION_LOCK | none | `tx-A` taken at T0, released at T0 (step 9). |
| partner TICKET S1 (HOLD_TX_ID, HOLD_EXPIRES_AT, SOLD_TX_ID, RESERVATION_ID) | FREE (all null) | T0: HOLD `tx-A`, expires T0+30. T0+30: hold cleared, FREE. Never sold. |
| partner TICKET_HISTORY | none | +2 rows: T0 `HOLD` (TICKET-API) "held until T0+30min"; T0+30 `EXPIRE` (EXPIRY_JOB) "hold expired at T0+30min". No row for the cancel attempts, none for T0+48 `NOTHING_TO_CANCEL`. |
| core-api PAYMENT | none | +1 row: `tx-A`, `REJECTED`, `10101`, user 1000, `C0001`, 2000 HUF, at T0. |
| core-api PAYMENT_LOCK | none | `tx-A` taken and released within T0. |
| card balances | C0001 = 1000 | C0001 = 1000 (unchanged). C0002, C0003 unchanged. |

### Client answers
- T0 (request): HTTP 400, errorCode `10101`, transactionId `tx-A`, body `{success: false, errorCode: 10101, transactionId: tx-A}`.

### Final state
The payment was rejected with no debit. The partner hold was cleared by the expiry job at T0+30 while the outage was still on. The reconciler retried the cancel every 4 min, failed 11 times, and succeeded at T0+48 with `NOTHING_TO_CANCEL`. The `RESERVATION` row was then deleted with its final history row. The seat is FREE, no `RESERVATION` or lock remains.

### Invariants
- I1 PASS: no sale of the seat.
- I2 PASS: no debit for `tx-A`; no sale and no refund needed.
- I3 PASS: hold expired at T0+30 and cleared at T0+30 (within one interval).
- I4 PASS: hold of the failed payment released by expiry at T0+30.
- I5 PASS: all four `RESERVATION` status changes and both partner ticket changes have a history row with the section 3.4 reason.
- I6 PASS: the client got only 400 10101, never success.
- I7 PASS: each step is its own transaction; no transaction spans the remote calls.
- I8 PASS: no call was repeated with the same transaction id.
- I9 PASS: after the 400 answer, the money of `tx-A` was never debited.
- I10 PASS: the row was resolved at T0+48, after the partner recovered at T0+45, within one reconciler attempt cycle.

### Plan gaps
none

### Verdict
CORRECT

---

## S13 Double click

### Steps
1. T0, client A: user 2000 `POST /reservation` for `E2/S1` with `C0002`. Token valid, pre-check passes (price 2000 HUF).
2. T0, ticket-api: step 2, take `RESERVATION_LOCK` (2000, E2) owned by `tx-A`.
3. T0, ticket-api: step 3, insert `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted".
4. T0, ticket-api to partner: step 4, hold. Partner 3.1: seat FREE; `HOLD_TX_ID = tx-A`, `HOLD_EXPIRES_AT = T0+30`; `TICKET_HISTORY` `HOLD` "held until T0+30min". Answer 200 HELD. Row `HELD`, history `PENDING -> HELD` "seat held until T0+30min".
5. T0, ticket-api to core: step 5, `POST /pay` 2000 HUF, `C0002`. Scenario gives the call a 2 s duration. Core: no `PAYMENT`, no lock; `PAYMENT_LOCK` `tx-A` taken; card owned, not expired, currency matches, balance 2000 >= 2000. Debit to 0. Store `PAYMENT` `PAID`; release lock at T0+2s. Answer 200 success.
6. T0+50 ms, client B: same user 2000 sends the same request for `E2/S1` with `C0002`. Step 1: token valid, pre-check passes (partner reads only). Step 2: `RESERVATION_LOCK` (2000, E2) is held by `tx-A`, so 409 20012. Nothing else changes; no `RESERVATION` row is created for B, so B never reaches `/pay`. Per the section 3.5 note, B's body carries no transactionId (assumption, see Plan gaps: none).
7. T0+2s, ticket-api: step 5 success, row `PAID`; history `HELD -> PAID` "payment accepted" (request).
8. T0+2s, ticket-api to partner: step 6, `POST /confirm`. Partner 3.1: `HOLD_TX_ID = tx-A`, hold not yet expired: sell. `SOLD_TX_ID = tx-A`, `RESERVATION_ID = R-1` (generated), hold cleared; `TICKET_HISTORY` `CONFIRM` "sold". Answer 200 SOLD. Row `CONFIRMED`, `PARTNER_RESERVATION_ID = R-1`; history `PAID -> CONFIRMED` "sale confirmed R-1".
9. T0+2s, ticket-api: step 9, release `RESERVATION_LOCK` `tx-A`. Answer 200 success to A.
10. T0+1 min to T0+60 min: reconciler skips the `CONFIRMED` row (terminal). Expiry job skips the ticket (`SOLD_TX_ID` set). No further changes.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | `tx-A` `CONFIRMED` from T0+2s, `PARTNER_RESERVATION_ID = R-1`, `ATTEMPTS = 0`. Kept (terminal, seat key stays). |
| ticket-api RESERVATION_HISTORY | none | +4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0+2s); `PAID -> CONFIRMED` "sale confirmed R-1" (T0+2s). |
| ticket-api RESERVATION_LOCK | none | `tx-A` taken at T0, released at T0+2s. B never took or touched a lock. |
| partner TICKET S1 | FREE | T0: HOLD `tx-A` until T0+30. T0+2s: SOLD, `SOLD_TX_ID = tx-A`, `RESERVATION_ID = R-1`, hold cleared. |
| partner TICKET_HISTORY | none | +2 rows: T0 `HOLD` (TICKET-API) "held until T0+30min"; T0+2s `CONFIRM` (TICKET-API) "sold". |
| core-api PAYMENT | none | +1 row: `tx-A`, `PAID`, user 2000, `C0002`, 2000 HUF, at T0+2s. |
| core-api PAYMENT_LOCK | none | `tx-A` from T0 to T0+2s, then none. |
| card balances | C0002 = 2000 | C0002 = 0. |

### Client answers
- Client B, T0+50 ms: HTTP 409, errorCode `20012`, no transactionId (no `RESERVATION` row created).
- Client A, T0+2s: HTTP 200, `{success: true, transactionId: tx-A, eventName, seatCode: S1, startTime, endTime}` (event data from the pre-check).

### Final state
One sale of `E2/S1` to `tx-A` (reservation `R-1`), one debit of 2000 HUF from `C0002`, one `PAID` and one `CONFIRMED` path. The double click created no second reservation, no second debit and no second `/pay`. Locks and holds are released. Nothing non-terminal remains.

### Invariants
- I1 PASS: the seat was sold once, to `tx-A`.
- I2 PASS: 2000 debited for `tx-A`, ended in a sale to `tx-A`.
- I3 PASS: hold cleared by the sale at T0+2s, no expiry needed.
- I4 PASS: no failed payment, so no hold to release.
- I5 PASS: every status change of the row and every partner ticket change has a history row with a section 3.4 reason.
- I6 PASS: success only for the `CONFIRMED` reservation; B received 409 20012, a definite failure.
- I7 PASS: no transaction spans a remote call (`/pay` 2 s call ran outside any transaction).
- I8 PASS: B has its own (never stored) transaction id and never reached `/pay`; no call with `tx-A` was repeated.
- I9 PASS: B's 409 is a definite failure; no money was debited for B's transaction.
- I10 PASS: no row or lock outlives the request; `CONFIRMED` is terminal.

### Plan gaps
none

### Verdict
CORRECT

---

## S14 Hold answer lost

### Steps
1. T0, client: user 2000 `POST /reservation` for `E2/S1` with `C0002`. Token valid, pre-check passes.
2. T0, ticket-api: step 2, take `RESERVATION_LOCK` (2000, E2) owned by `tx-A`.
3. T0, ticket-api: step 3, insert `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted". `UPDATED_AT = T0`.
4. T0, ticket-api to partner: step 4, `POST /hold`. Partner 3.1 stores the hold: `HOLD_TX_ID = tx-A`, `HOLD_EXPIRES_AT = T0+30`; `TICKET_HISTORY` `HOLD` "held until T0+30min". The answer is lost: ticket-api's read timeout (30 s) fires at T0+30s. Unknown outcome: row stays `PENDING`, answer 503 20404 (definite failure per section 3.3 and 3.5).
5. T0+30s, ticket-api: step 9, release `RESERVATION_LOCK` `tx-A`. Request ends with the 503.
6. T0+1, T0+2, T0+3, reconciler: row `UPDATED_AT = T0`, age 1, 2, 3 min. Not strictly older than 3 min, skipped.
7. T0+4, reconciler: row `PENDING`, age 4 min. Picked: `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Action: `PENDING -> CANCELLING`, history "hold outcome unknown".
8. T0+4, reconciler, step 7: partner `POST /cancel` with reason "hold outcome unknown". Partner reachable. `HOLD_TX_ID = tx-A`: clear hold, `TICKET_HISTORY` `CANCEL` "hold outcome unknown". Answer 200 FREE. Reconciler deletes the `RESERVATION` row and writes history `CANCELLING -> CANCELLED` "seat released" in the same transaction.
9. T0+5 to T0+60: no `RESERVATION`, no lock, seat FREE. Expiry job at T0+30 finds nothing to clear.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | `PENDING` at T0; `CANCELLING` at T0+4 (`ATTEMPTS` 1); deleted at T0+4. |
| ticket-api RESERVATION_HISTORY | none | +3 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> CANCELLING` "hold outcome unknown" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4). |
| ticket-api RESERVATION_LOCK | none | `tx-A` taken at T0, released at T0+30s. |
| partner TICKET S1 | FREE | T0: HOLD `tx-A` until T0+30. T0+4: hold cleared, FREE. |
| partner TICKET_HISTORY | none | +2 rows: T0 `HOLD` (TICKET-API) "held until T0+30min"; T0+4 `CANCEL` (TICKET-API) "hold outcome unknown". |
| core-api PAYMENT | none | none (no `/pay` call, a `PENDING` row never reaches `/pay`). |
| core-api PAYMENT_LOCK | none | none. |
| card balances | C0002 = 2000 | C0002 = 2000 (unchanged). |

### Client answers
- T0+30s (request): HTTP 503, errorCode `20404`, transactionId `tx-A`, body `{success: false, errorCode: 20404, transactionId: tx-A}`.

### Final state
The client was told a definite failure at T0+30s; the partner had held the seat for an unseen transaction. The reconciler found the row `PENDING` after 3 min, cancelled the hold with reason "hold outcome unknown" at T0+4 and deleted the row. The seat is FREE, no row or lock remains, and no money moved.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit, no sale, nothing owed.
- I3 PASS: hold cleared at T0+4, before its expiry at T0+30.
- I4 PASS: the hold belonged to a transaction that never paid; released by cancel at T0+4.
- I5 PASS: each status change and each partner ticket change has its section 3.4 reason.
- I6 PASS: client got 503 20404, not success.
- I7 PASS: the hold call and the cancel call ran with no open transaction.
- I8 PASS: no repeat of a call with the same transaction id.
- I9 PASS: 503 is a definite failure; no debit for `tx-A`.
- I10 PASS: the `PENDING` row settled at T0+4, one round after it became eligible (age gate T0+3 strict, so first eligible at T0+4).

### Plan gaps
none

### Verdict
CORRECT

---

## S15 Token expires during the purchase

### Steps
1. T0+89 min 59 s, client: user 2000 `POST /reservation` for `E2/S1` with `C0002`. Step 1: token valid until T0+90, validation passes. Pre-check passes (partner reachable, event E2 not started).
2. T0+89:59, ticket-api: step 2, take `RESERVATION_LOCK` (2000, E2) owned by `tx-A`.
3. T0+89:59, ticket-api: step 3, insert `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted".
4. T0+89:59, ticket-api to partner: step 4, `POST /hold`. Partner: `HOLD_TX_ID = tx-A`, `HOLD_EXPIRES_AT = T0+119:59`; `TICKET_HISTORY` `HOLD` "held until T0+119min59s" (the partner's `NOW()` plus 30 min). Answer 200 HELD. Row `HELD`; history `PENDING -> HELD` "seat held until T0+119min59s".
   Assumption for the token timing, see Plan gaps: the hold call's answer arrives at T0+90:00 (1 s after the request), so `/pay` runs after the token expires.
5. T0+90:00, ticket-api to core: step 5, `POST /pay` 2000 HUF, `C0002`. Core 3.2: token expired, so 401 10051, not stored (no `PAYMENT` row, no lock).
   Step 5 definite rejection: row `CANCELLING`; history `HELD -> CANCELLING` "payment rejected 10051". Client answer 401 10051 (named by step 5).
6. T0+90:00, ticket-api to partner: step 7, `POST /cancel` with reason "payment rejected 10051". Partner reachable: `HOLD_TX_ID = tx-A`, clear hold, `TICKET_HISTORY` `CANCEL` "payment rejected 10051". Answer 200 FREE. Ticket-api deletes the row and writes history `CANCELLING -> CANCELLED` "seat released" in the same transaction.
7. T0+90:00, ticket-api: step 9, release `RESERVATION_LOCK` `tx-A` (the lock is already gone with the row's cancel path; the request still releases its own lock, no row affected). Request ends.
8. T0+90:00 to T0+149:59: no `RESERVATION`, no lock, seat FREE. Expiry job at T0+119:59 finds nothing to clear (`HOLD_TX_ID` null).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | `PENDING` (T0+89:59), `HELD`, `CANCELLING` (T0+90:00), deleted (T0+90:00). |
| ticket-api RESERVATION_HISTORY | none | +4 rows: `null -> PENDING` "request accepted" (T0+89:59); `PENDING -> HELD` "seat held until T0+119min59s" (T0+89:59); `HELD -> CANCELLING` "payment rejected 10051" (T0+90:00); `CANCELLING -> CANCELLED` "seat released" (T0+90:00). |
| ticket-api RESERVATION_LOCK | none | `tx-A` taken at T0+89:59, released at T0+90:00. |
| partner TICKET S1 | FREE | T0+89:59: HOLD `tx-A` until T0+119:59. T0+90:00: hold cleared, FREE. |
| partner TICKET_HISTORY | none | +2 rows: T0+89:59 `HOLD` (TICKET-API) "held until T0+119min59s"; T0+90:00 `CANCEL` (TICKET-API) "payment rejected 10051". |
| core-api PAYMENT | none | none (401 10051 is not stored). |
| core-api PAYMENT_LOCK | none | none. |
| card balances | C0002 = 2000 | C0002 = 2000 (unchanged). |

### Client answers
- T0+90:00 (request): HTTP 401, errorCode `10051`, transactionId `tx-A`, body `{success: false, errorCode: 10051, transactionId: tx-A}`.

### Final state
The token expired between the hold and `/pay`. The purchase failed with 401 10051, no money moved, and the seat was released by the cancel at T0+90:00, long before the hold's own expiry at T0+119:59. The seat is FREE, no row or lock remains.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit for `tx-A`; no sale.
- I3 PASS: hold cleared at T0+90:00, before its expiry at T0+119:59.
- I4 PASS: hold of the failed payment released by cancel at T0+90:00.
- I5 PASS: every status change and partner ticket change has its section 3.4 reason.
- I6 PASS: client got 401 10051, not success.
- I7 PASS: no transaction spans the hold, `/pay` or cancel calls.
- I8 PASS: no call was repeated.
- I9 PASS: 401 10051 is a definite failure; no money debited.
- I10 PASS: resolved within the request; no lock or row remains.

### Plan gaps
- Section 7 makes successful calls take no time, and the scenario gives the token expiry only as "after the hold and before /pay" with no duration. With zero-time steps `/pay` would run at T0+89:59 with a valid token, so the 401 10051 in the scenario cannot happen under the plan's convention. Assumption used: the hold call takes 1 s (answer at T0+90:00), `/pay` runs at T0+90:00, and "valid until T0+90 min" means expired at T0+90:00. The outcome then matches the scenario. The plan (or the scenario) should give the duration and whether the token boundary is inclusive.

### Verdict
DEFECT: plan gap only (scenario timing under section 7 is not simulable as written). No invariant failed; the outcome of the flow itself is correct.

---

## S16 Event already started

### Steps
1. T0, client: user 2000 `POST /reservation` for `E1/S1` with `C0002`. Plan 4 step 1: token valid; pre-check `GET /getEvent` for `E1`: start time `T0-30 days` is `<= NOW()` (T0). Rule: started, so 400 20011.
2. T0, ticket-api: step 1 fails, so steps 2 to 9 do not run. No `RESERVATION_LOCK` taken, no `RESERVATION` row, no transaction id stored, no partner write, no core call.
3. T0 to T0+60: no rows, no locks, no reconciler or expiry-job work on E1.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none |
| ticket-api RESERVATION_HISTORY | none | none |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET (E1/S1) | unchanged (partner only read by GET) | unchanged |
| partner TICKET_HISTORY | unchanged | unchanged |
| core-api PAYMENT | none | none |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 = 2000 | C0002 = 2000 |

### Client answers
- T0 (request): HTTP 400, errorCode `20011`, no transactionId (no `RESERVATION` row was created, per the section 3.5 note), body `{success: false, errorCode: 20011}`.

### Final state
The request was rejected in the pre-check, before any lock, row, hold or payment. Nothing was written in any store. The user, the card and the seat are unchanged.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit.
- I3 PASS: no hold was created.
- I4 PASS: no hold exists.
- I5 PASS: no status change or ticket change occurred, so no history row is required.
- I6 PASS: client got 400 20011, not success.
- I7 PASS: only read calls to the partner, no transaction open across them.
- I8 PASS: no repeated call.
- I9 PASS: no debit.
- I10 PASS: no non-terminal reservation or lock was created.

### Plan gaps
none

### Verdict
CORRECT

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S12 Payment rejected, partner down at cancel | CORRECT | none | 0 |
| S13 Double click | CORRECT | none | 0 |
| S14 Hold answer lost | CORRECT | none | 0 |
| S15 Token expires during the purchase | DEFECT (plan gap) | none | 1 |
| S16 Event already started | CORRECT | none | 0 |
