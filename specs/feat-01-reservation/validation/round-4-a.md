# FEAT-01 validation round 4-a: scenarios S1 to S6

Source: [plan.md](../plan.md) version 4 (the only rule source) and [scenarios.md](../scenarios.md).

Conventions used (plan.md section 7 and section 1):

- Local steps and successful calls take zero time. A timeout takes 30 s.
- T0 is a full minute; reconciler and expiry job run at T0 + k min, k >= 1.
- Reconciler picks a row when `UPDATED_AT < NOW() - 3 min` (strict).
- Transaction ids are named per scenario (`tx-S1`, ...). Partner reservation ids are named `R-n`.
- Card expiry is not given in the initial state; all cards are treated as not expired (needed for the 10102 check only).
- Gap G1 (token validation contract) is defined in S1 and recurs unchanged in S2 to S6.

---

## S1 Happy path

### Steps
1. T0, client: `POST /reservation` for user 2000, `E2/S1`, card `C0002`, through main-api. main-api passes to ticket-api. Result: request accepted.
2. T0, ticket-api: token check through core-api (section 4 step 1). Result: token valid (`NOW() < T0 + 90 min`). The operation itself is not defined in section 3.2 (G1).
3. T0, ticket-api: pre-check `GET /getEvents` and `GET /getEvent/E2` (section 4 step 1). Result: E2 not started (starts T0 + 7 d); S1 price 2000 HUF, currency HUF, `reserved` false. Nothing to reject.
4. T0, ticket-api: take `RESERVATION_LOCK` (2000, E2) with tx-S1 (section 4 step 2). Result: lock taken.
5. T0, ticket-api: insert `RESERVATION` PENDING with price, currency and event data; history `null -> PENDING` "request accepted" (step 3). Result: insert succeeds, no `UQ_EVENT_SEAT` clash.
6. T0, partner: `POST /hold/E2/S1` by TICKET-API, tx-S1 (3.1). Result: seat FREE, so `HOLD_TX_ID` = tx-S1, `HOLD_EXPIRES_AT` = T0 + 30 min; TICKET_HISTORY `HOLD` "held until T0 + 30 min"; answer 200 `{status: HELD, holdExpiresAt}`.
7. T0, ticket-api: conditional update PENDING -> HELD, store `HOLD_EXPIRES_AT`; history "seat held until T0 + 30 min" (step 4). Result: updated.
8. T0, core-api: `POST /pay` 2000 HUF, card `C0002`, tx-S1 (3.2). Result: parameters valid; no `PAYMENT` row and no lock; card owned by user 2000; currency match; balance 2000 is not lower than 2000. Debit to 0, `PAYMENT` PAID, lock released; answer 200 success.
9. T0, ticket-api: conditional update HELD -> PAID, history "payment accepted" (step 5, success).
10. T0, partner: `POST /confirm/E2/S1` tx-S1 (3.1). Result: `HOLD_TX_ID` = tx-S1, so sell: `SOLD_TX_ID` = tx-S1, `RESERVATION_ID` = R-1, hold cleared; TICKET_HISTORY `CONFIRM` "sold" (hold not past expiry); answer 200 `{status: SOLD, reservationId: R-1}`.
11. T0, ticket-api: PAID -> CONFIRMED, store `PARTNER_RESERVATION_ID` = R-1; history "sale confirmed R-1" (step 6, success).
12. T0, ticket-api: release own `RESERVATION_LOCK` (step 9).
13. T0, client: answer 200 (section 3.5, sale confirmed).
14. T0 + 1 to T0 + 60 min, reconciler and expiry job: the reconciler finds no non-terminal row (`CONFIRMED` is terminal) and no lock; the expiry job does not select S1 (`SOLD_TX_ID` not null). Nothing happens.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | row `CONFIRMED` for tx-S1 (E2/S1, user 2000, C0002, 2000 HUF, `PARTNER_RESERVATION_ID` R-1, kept as the seat key) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0 + 30 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed R-1" |
| ticket-api RESERVATION_LOCK | none | taken at step 4, released at step 12: none |
| partner TICKET S1 (E2) | FREE (hold and sale columns empty) | SOLD: `SOLD_TX_ID` = tx-S1, `RESERVATION_ID` = R-1, `HOLD_TX_ID` and `HOLD_EXPIRES_AT` cleared |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` "held until T0 + 30 min"; `CONFIRM` "sold" |
| core-api PAYMENT | none | 1 row added: tx-S1, `PAID`, user 2000, C0002, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released: none |
| card balances | C0002 = 2000 | C0002 = 0; C0001 = 1000 and C0003 = 3000 unchanged |

### Client answers
- 200, errorCode: none, transactionId: tx-S1. Body: `success: true`, eventName, seatCode S1, startTime, endTime (from pre-check).

### Final state
Seat S1 of E2 is sold to tx-S1 with reservation R-1. The reservation row is `CONFIRMED` and keeps the seat key. User 2000 paid 2000 HUF. No lock, no open hold, no non-terminal row remains.

### Invariants
- I1 PASS: S1 is sold once, to tx-S1.
- I2 PASS: the 2000 HUF debit ends in the sale of S1 to tx-S1.
- I3 PASS: no hold outlives its expiry; the hold is replaced by the sale before expiry.
- I4 PASS: no definite payment failure occurs.
- I5 PASS: all 6 status and seat changes have a history row with a section 3.4 reason.
- I6 PASS: success is returned only for `CONFIRMED`, with the 3.5 body.
- I7 PASS: each step is a separate local transaction around one remote call.
- I8 PASS: no call is repeated.
- I9 PASS: no definite failure occurs.
- I10 PASS: the row is terminal at T0; no lock remains.

### Plan gaps
- G1: section 3.2 defines no core-api operation for the token check that section 4 step 1 requires. Its endpoint, response shape and the answer when core-api is unreachable at step 1 are not stated. Assumption: the check returns a valid token for user 2000 at T0. Recurs in S2 to S6.

### Verdict
DEFECT: gap G1 only. All invariants pass.

---

## S2 Insufficient funds

### Steps
1. T0, client: request for user 1000, `E2/S1`, card `C0001`.
2. T0, ticket-api: token check through core-api; valid. (G1)
3. T0, ticket-api: pre-check: S1 price 2000 HUF, E2 not started. OK.
4. T0, ticket-api: lock (1000, E2) for tx-S2 (step 2). Taken.
5. T0, ticket-api: insert PENDING; history `null -> PENDING` (step 3). OK.
6. T0, partner: hold S1 for tx-S2 (3.1). Seat FREE, so hold set until T0 + 30 min; TICKET_HISTORY `HOLD`; answer 200 HELD.
7. T0, ticket-api: PENDING -> HELD; history "seat held until T0 + 30 min" (step 4).
8. T0, core-api: `POST /pay` 2000 HUF, `C0001`, tx-S2. Parameters valid; token valid; card owned by user 1000; currency match; balance 1000 < 2000, so business rejection 10101. `PAYMENT` REJECTED with `ERROR_CODE` 10101; no debit; lock released; answer 400 10101.
9. T0, ticket-api: definite rejection (3.3). HELD -> CANCELLING, history "payment rejected 10101" (step 5).
10. T0, ticket-api: partner cancel for tx-S2 with body reason "payment rejected 10101" (step 7). Partner: `HOLD_TX_ID` = tx-S2, hold cleared; TICKET_HISTORY `CANCEL` "payment rejected 10101"; answer 200 FREE.
11. T0, ticket-api: CANCELLING -> CANCELLED, history "seat released"; the row is deleted in the same transaction (step 7).
12. T0, ticket-api: release own lock (step 9).
13. T0, client: answer 400 10101 (step 5 mapping; 3.5 definite failure).
14. T0 + 1 to T0 + 60 min: reconciler finds no row and no lock; expiry job finds no hold. Nothing happens.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (created and deleted in this request) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0 + 30 min"; `HELD -> CANCELLING` "payment rejected 10101"; `CANCELLING -> CANCELLED` "seat released" |
| ticket-api RESERVATION_LOCK | none | taken at step 4, released at step 12: none |
| partner TICKET S1 (E2) | FREE | FREE (hold set at step 6, cleared at step 10) |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` "held until T0 + 30 min"; `CANCEL` "payment rejected 10101" |
| core-api PAYMENT | none | 1 row added: tx-S2, `REJECTED`, `ERROR_CODE` 10101, user 1000, C0001, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released: none |
| card balances | C0001 = 1000 | C0001 = 1000 (no debit) |

### Client answers
- 400, errorCode 10101, transactionId tx-S2.

### Final state
Seat S1 is FREE. The reservation row is deleted with a final history row. Core-api holds a `REJECTED` payment for tx-S2 and no money moved.

### Invariants
- I1 PASS: no sale occurs.
- I2 PASS: no debit; no sale.
- I3 PASS: the hold is cleared at step 10, before any expiry.
- I4 PASS: the seat held for tx-S2 is released at T0 (cancel).
- I5 PASS: each status and partner change has its section 3.4 reason.
- I6 PASS: definite failure answer per 3.5 and step 5 mapping.
- I7 PASS: each step is a separate local transaction.
- I8 PASS: no call is repeated.
- I9 PASS: the definite failure (400 10101) is followed by no debit.
- I10 PASS: no non-terminal row remains; no lock remains.

### Plan gaps
- G1 (see S1). Recurs unchanged.

### Verdict
DEFECT: gap G1 only. All invariants pass.

---

## S3 Card of another user

### Steps
1. T0, client: request for user 2000, `E2/S1`, card `C0003` (owned by user 3000).
2. T0, ticket-api: token check (G1); valid.
3. T0, ticket-api: pre-check OK (S1 2000 HUF, FREE, E2 not started).
4. T0, ticket-api: lock (2000, E2) for tx-S3 (step 2).
5. T0, ticket-api: insert PENDING (step 3).
6. T0, partner: hold for tx-S3 (3.1); seat FREE; hold until T0 + 30 min; TICKET_HISTORY `HOLD`; 200 HELD.
7. T0, ticket-api: PENDING -> HELD; history "seat held until T0 + 30 min".
8. T0, core-api: `POST /pay` 2000 HUF, `C0003`, user 2000, tx-S3. Parameters valid; card exists and is not owned by user 2000, so 10100 (checked before "card not found"). `PAYMENT` REJECTED `ERROR_CODE` 10100; no debit; lock released; answer 400 10100.
9. T0, ticket-api: HELD -> CANCELLING, history "payment rejected 10100" (step 5).
10. T0, ticket-api: partner cancel tx-S3 with reason "payment rejected 10100"; partner clears hold, TICKET_HISTORY `CANCEL`; answer 200 FREE.
11. T0, ticket-api: CANCELLING -> CANCELLED "seat released"; row deleted.
12. T0, ticket-api: release lock (step 9).
13. T0, client: answer 400 10100, transactionId tx-S3.
14. T0 + 1 to T0 + 60 min: nothing to reconcile or expire.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (created and deleted) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0 + 30 min"; `HELD -> CANCELLING` "payment rejected 10100"; `CANCELLING -> CANCELLED` "seat released" |
| ticket-api RESERVATION_LOCK | none | taken and released: none |
| partner TICKET S1 (E2) | FREE | FREE |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` "held until T0 + 30 min"; `CANCEL` "payment rejected 10100" |
| core-api PAYMENT | none | 1 row added: tx-S3, `REJECTED`, `ERROR_CODE` 10100, user 2000, C0003, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released: none |
| card balances | C0003 = 3000 | C0003 = 3000 (no debit) |

### Client answers
- 400, errorCode 10100, transactionId tx-S3.

### Final state
Seat S1 is FREE. No row remains. Core-api stores a `REJECTED` (10100) payment for tx-S3. Card C0003 is untouched.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit; no sale.
- I3 PASS: hold cleared at T0.
- I4 PASS: the seat is released at T0.
- I5 PASS: all changes have their section 3.4 reasons.
- I6 PASS: 400 10100 per 3.5 and step 5.
- I7 PASS: separate local transactions.
- I8 PASS: no repeat.
- I9 PASS: no debit after the definite failure.
- I10 PASS: no non-terminal row or lock remains.

### Plan gaps
- G1 (see S1). Recurs unchanged.

### Verdict
DEFECT: gap G1 only. All invariants pass.

---

## S4 Seat already sold

### Steps
0. Before T0 (initial state of this scenario): partner S1 SOLD: `SOLD_TX_ID` = tx-old, `RESERVATION_ID` = 900, one TICKET_HISTORY `CONFIRM` "sold from free seat" (the reason for a FREE seat per 3.4; the scenario does not state it). No RESERVATION rows.
1. T0, client: request for user 3000, `E2/S1`, card `C0003`.
2. T0, ticket-api: token check (G1); valid.
3. T0, ticket-api: pre-check: S1 price 2000 HUF, `reserved` true. Section 4 step 1: the flag is not checked here; the hold decides.
4. T0, ticket-api: lock (3000, E2) for tx-S4 (step 2).
5. T0, ticket-api: insert PENDING; no clashing row; history `null -> PENDING` (step 3).
6. T0, partner: hold for tx-S4 (3.1). `SOLD_TX_ID` is tx-old, not tx-S4; S1 is sold to another tx, so 90010. TICKET_HISTORY `HOLD_REJECTED` "seat sold"; answer 422 `{success: false, errorCode: 90010}`.
7. T0, ticket-api: definite rejection (3.3). Delete row; history `PENDING -> FAILED` "hold rejected 90010" (step 4). Answer mapping 90010 -> 20010.
8. T0, ticket-api: release own lock (step 9).
9. T0, client: answer 400 20010, transactionId tx-S4 (the row was created by this request, 3.5).
10. T0 + 1 to T0 + 60 min: no row, no lock, no hold of tx-S4; the expiry job does not select S1 (sold). Nothing happens.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (created and deleted) |
| ticket-api RESERVATION_HISTORY | none | 2 rows added: `null -> PENDING` "request accepted"; `PENDING -> FAILED` "hold rejected 90010" |
| ticket-api RESERVATION_LOCK | none | taken and released: none |
| partner TICKET S1 (E2) | SOLD (tx-old, R 900) | SOLD (tx-old, R 900), unchanged |
| partner TICKET_HISTORY | 1 row (`CONFIRM`, tx-old) | 2 rows: + `HOLD_REJECTED` "seat sold" for tx-S4 |
| core-api PAYMENT | none | none (no pay call) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0003 = 3000 | C0003 = 3000 |

### Client answers
- 400, errorCode 20010, transactionId tx-S4.

### Final state
S1 remains sold to tx-old (reservation 900). The request for tx-S4 is deleted with a final history row. No money moved for tx-S4.

### Invariants
- I1 PASS: S1 is sold once, to tx-old; the hold for tx-S4 is rejected.
- I2 PASS: no debit for tx-S4, and no sale to tx-S4.
- I3 PASS: no hold was set.
- I4 PASS: no hold for tx-S4 exists.
- I5 PASS: the partner row has `HOLD_REJECTED` "seat sold"; the reservation has 2 rows with 3.4 reasons.
- I6 PASS: 400 20010 with transactionId per 3.5 definite failure.
- I7 PASS: separate local transactions.
- I8 PASS: no repeat.
- I9 PASS: no debit.
- I10 PASS: no non-terminal row or lock remains.

### Plan gaps
- G1 (see S1). Recurs unchanged.

### Verdict
DEFECT: gap G1 only. All invariants pass.

---

## S5 Two buyers, same seat, same moment

### Steps
1. T0 (before the insert of user 3000): both requests pass the token check (G1) and the pre-check (S1 FREE, price 2000 HUF, E2 not started). The pre-check does not decide the race.
2. T0, user 2000 (tx-S5a): lock (2000, E2) (step 2); insert PENDING, committed at T0 (step 3).
3. T0, user 2000: hold 200 HELD until T0 + 30 min (3.1); HELD write (step 4).
4. T0, user 2000: core `/pay` 2000 HUF, `C0002`: PAID, debit to 0, lock released; 200 (step 5). HELD -> PAID.
5. T0, user 2000: partner confirm: sell, `RESERVATION_ID` R-1, CONFIRM "sold"; 200 SOLD. PAID -> CONFIRMED "sale confirmed R-1" (step 6). Lock released (step 9). Answer 200. All steps are zero time, so the row is `CONFIRMED` at T0.
6. T0, user 3000 (tx-S5b): token check (G1); pre-check passed earlier (flag not decisive). Lock (3000, E2) (step 2).
7. T0 + 5 ms, user 3000: insert `RESERVATION` PENDING (step 3). `UQ_EVENT_SEAT` is violated by user 2000's row. The existing row belongs to another user, so answer 400 20010 without transactionId (step 3). The insert is rolled back: no row, no history.
8. T0 + 5 ms, user 3000: release own lock (step 9).
9. T0 + 5 ms, user 3000: no hold call and no pay call were made.
10. T0 + 1 to T0 + 60 min: reconciler finds no non-terminal row and no lock; expiry job finds the seat sold. Nothing happens.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | 1 row added: tx-S5a `CONFIRMED` (user 2000, C0002, 2000 HUF, R-1); no row for user 3000 |
| ticket-api RESERVATION_HISTORY | none | 4 rows for tx-S5a: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0 + 30 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed R-1". No rows for user 3000. |
| ticket-api RESERVATION_LOCK | none | taken for user 2000 and for user 3000, both released: none |
| partner TICKET S1 (E2) | FREE | SOLD: `SOLD_TX_ID` = tx-S5a, `RESERVATION_ID` = R-1 |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0 + 30 min"; `CONFIRM` "sold" (both tx-S5a) |
| core-api PAYMENT | none | 1 row: tx-S5a `PAID`, user 2000, C0002, 2000 HUF. None for user 3000. |
| core-api PAYMENT_LOCK | none | taken and released: none |
| card balances | C0002 = 2000; C0003 = 3000 | C0002 = 0; C0003 = 3000 |

### Client answers
- User 2000: 200, errorCode none, transactionId tx-S5a (success).
- User 3000: 400, errorCode 20010, no transactionId.

### Final state
S1 is sold once, to user 2000 (reservation R-1). User 2000 paid 2000 HUF. User 3000 was rejected at the insert and paid nothing. No lock or open row remains.

### Invariants
- I1 PASS: S1 is sold to tx-S5a only; user 3000 never reached the partner.
- I2 PASS: the debit for tx-S5a ends in its sale; user 3000 had no debit.
- I3 PASS: hold replaced by sale at T0.
- I4 PASS: no definite payment failure occurs.
- I5 PASS: all changes have 3.4 reasons. A failed insert changes no status and writes no row.
- I6 PASS: user 3000 gets 400 20010 without transactionId, per 3.5 and step 3.
- I7 PASS: each step is a separate local transaction.
- I8 PASS: no repeat.
- I9 PASS: user 3000 has no debit; its definite failure answer leaves no debit.
- I10 PASS: no non-terminal row or lock remains.

### Plan gaps
- G1 (see S1). Recurs unchanged.

### Verdict
DEFECT: gap G1 only. All invariants pass.

---

## S6 Payment answer lost, payment done

### Steps
1. T0, client: request for user 2000, `E2/S1`, card `C0002`.
2. T0, ticket-api: token check (G1); valid.
3. T0, ticket-api: pre-check OK (S1 2000 HUF, FREE).
4. T0, ticket-api: lock (2000, E2) for tx-S6 (step 2).
5. T0, ticket-api: insert PENDING; history `null -> PENDING` (step 3).
6. T0, partner: hold for tx-S6 (3.1); seat FREE; hold until T0 + 30 min; TICKET_HISTORY `HOLD`; 200 HELD.
7. T0, ticket-api: PENDING -> HELD; history "seat held until T0 + 30 min"; UPDATED_AT = T0.
8. T0, core-api: `POST /pay` 2000 HUF, `C0002`, tx-S6: debit to 0, `PAYMENT` PAID, lock released. The answer is lost.
9. T0 + 30 s, ticket-api: `/pay` read timeout (30 s). Unknown outcome (3.3). Row stays `HELD`; no write, so UPDATED_AT stays T0. Answer 202 20999 (step 5).
10. T0 + 30 s, ticket-api: release own lock (step 9).
11. T0 + 30 s, client: 202 20999, transactionId tx-S6.
12. T0 + 1, T0 + 2, T0 + 3 min, reconciler: row age is 1, 2 and 3 min, not strictly older than 3 min. Not picked up.
13. T0 + 4 min, reconciler: row age 4 min > 3 min; picked up. ATTEMPTS = 1 and UPDATED_AT = T0 + 4 min. Status `HELD`: `GET /pay/tx-S6` returns `PAID` (3.2). Section 5: HELD -> PAID, history "payment found paid".
14. T0 + 4 min, reconciler: step 6, partner confirm for tx-S6. Partner: `HOLD_TX_ID` = tx-S6, hold not past expiry (T0 + 4 < T0 + 30): sell, `RESERVATION_ID` R-1, TICKET_HISTORY `CONFIRM` "sold"; answer 200 SOLD. ticket-api: PAID -> CONFIRMED, `PARTNER_RESERVATION_ID` = R-1, history "sale confirmed R-1".
15. T0 + 5 to T0 + 60 min: reconciler finds no non-terminal row; no lock older than 3 min; expiry job does not select S1 (sold). Nothing happens.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | row tx-S6 `CONFIRMED` (user 2000, C0002, 2000 HUF, R-1, ATTEMPTS 1, UPDATED_AT T0 + 4 min) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0 + 30 min" (T0); `HELD -> PAID` "payment found paid" (reconciler, T0 + 4 min); `PAID -> CONFIRMED` "sale confirmed R-1" (reconciler, T0 + 4 min) |
| ticket-api RESERVATION_LOCK | none | taken at step 4, released at step 10: none |
| partner TICKET S1 (E2) | FREE | SOLD: `SOLD_TX_ID` = tx-S6, `RESERVATION_ID` = R-1 |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0 + 30 min"; `CONFIRM` "sold" (at T0 + 4 min) |
| core-api PAYMENT | none | 1 row: tx-S6 `PAID`, user 2000, C0002, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released: none |
| card balances | C0002 = 2000 | C0002 = 0 |

### Client answers
- 202, errorCode 20999, transactionId tx-S6, at T0 + 30 s. The client gets no further answer in this scenario (S20 covers repeats).

### Final state
Seat S1 is sold to tx-S6 (reservation R-1) at T0 + 4 min. The row is `CONFIRMED`. The client received only a 202, which is correct for an unknown outcome. User 2000 paid once, 2000 HUF.

### Invariants
- I1 PASS: S1 is sold once, to tx-S6.
- I2 PASS: the debit for tx-S6 ends in the sale of S1 to tx-S6, after the reconciler settled it.
- I3 PASS: the hold is replaced by the sale at T0 + 4 min, before its expiry at T0 + 30 min.
- I4 PASS: no definite payment failure.
- I5 PASS: each change has its 3.4 reason; the reconciler reasons are used for HELD -> PAID.
- I6 PASS: 202 20999 with transactionId for an outcome pending (3.5); success is not returned to the client, and the row is CONFIRMED.
- I7 PASS: each step is a separate local transaction around one remote call.
- I8 PASS: the reconciler's `GET /pay` and the confirm are idempotent for tx-S6; no second debit or sale.
- I9 PASS: no definite failure answer was given (202 is not a definite failure).
- I10 PASS: the row reaches `CONFIRMED` at T0 + 4 min; the lock was released at T0 + 30 s.

### Plan gaps
- G1 (see S1). Recurs unchanged.

### Verdict
DEFECT: gap G1 only. All invariants pass.

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S1 Happy path | DEFECT | none | 1 |
| S2 Insufficient funds | DEFECT | none | 1 |
| S3 Card of another user | DEFECT | none | 1 |
| S4 Seat already sold | DEFECT | none | 1 |
| S5 Two buyers, same seat, same moment | DEFECT | none | 1 |
| S6 Payment answer lost, payment done | DEFECT | none | 1 |
