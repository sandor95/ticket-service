# FEAT-01 validation round 5, simulation A (S1 to S6)

Source: [plan.md](../plan.md) version 5, [scenarios.md](../scenarios.md).
Times are `T0+mm:ss`. Local steps and successful calls take no time (plan 7). A call that times out takes 30 s (plan 1). An unreachable service fails after the 10 s connect timeout (plan 7). Reconciler and expiry job run at every full minute after T0 (plan 7). The reconciler picks a row when `UPDATED_AT` is strictly older than 3 min (plan 7).

Transaction ids are named per scenario (`tx-s1` etc.). Partner reservation ids are named `RID-*`.

---

## S1 Happy path

### Steps
1. T0+00:00 | main-api | forwards `POST /reservation` (user 2000, E2/S1, C0002) to ticket-api | forwarding, no rule | forwarded.
2. T0+00:00 | ticket-api | step 1: `POST /token/validate/2000` | plan 4 step 1 | SUCCESS. Pre-check: `GET /getEvents` (E2 title, start T0+7d, end), `GET /getEvent/E2` (S1 price 2000 HUF, currency HUF, reserved false). Event not started, seat known. Pass.
3. T0+00:00 | ticket-api | step 2: insert `RESERVATION_LOCK` (2000, E2, tx-s1) | plan 4 step 2 | taken: no. Lock taken.
4. T0+00:00 | ticket-api | step 3: insert `RESERVATION` PENDING (2000 HUF, event data), history `null -> PENDING` "request accepted" | plan 4 step 3 | inserted, no UQ violation.
5. T0+00:00 | partner | `POST /hold` S1, caller TICKET-API, tx-s1 | plan 3.1 hold | FREE: hold set, `HOLD_EXPIRES_AT = T0+30:00`, TICKET_HISTORY `HOLD`. 200 `{status: HELD, holdExpiresAt}`.
6. T0+00:00 | ticket-api | step 4 answer HELD: store `HOLD_EXPIRES_AT`, history `PENDING -> HELD` "seat held until T0+30:00" | plan 4 step 4 | status HELD.
7. T0+00:00 | core-api | `POST /pay` (tx-s1, C0002, 2000 HUF) | plan 3.2 pay | token valid, no row, no lock, card owned, not expired, HUF, balance 2000 >= 2000. Lock taken, debit to 0, `PAYMENT` PAID, lock released. 200 success.
8. T0+00:00 | ticket-api | step 5 success: status PAID, history `HELD -> PAID` "payment accepted" | plan 4 step 5 | PAID.
9. T0+00:00 | partner | `POST /confirm` S1 (tx-s1) | plan 3.1 confirm | `HOLD_TX_ID = tx-s1`, hold not past expiry: sell. `SOLD_TX_ID = tx-s1`, `RESERVATION_ID = RID-s1`, hold cleared, TICKET_HISTORY `CONFIRM` "sold". 200 `{status: SOLD, reservationId: RID-s1}`.
10. T0+00:00 | ticket-api | step 6 success: status CONFIRMED, store `PARTNER_RESERVATION_ID`, history `PAID -> CONFIRMED` "sale confirmed RID-s1" | plan 4 step 6 | CONFIRMED.
11. T0+00:00 | ticket-api | step 9: delete own `RESERVATION_LOCK` | plan 4 step 9 | released. Answer 200 to client.
12. T0+01:00 to T0+60:00 | reconciler | rounds: no non-terminal row, no lock | plan 5 | no effect.
13. T0+01:00 to T0+60:00 | partner expiry job | S1 is SOLD, `SOLD_TX_ID` not null | plan 3.1 expiry | no action.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | row CONFIRMED, `PARTNER_RESERVATION_ID = RID-s1`, `ATTEMPTS = 0` |
| ticket-api RESERVATION_HISTORY | 0 rows | 4 rows: `null->PENDING` "request accepted"; `PENDING->HELD` "seat held until T0+30:00"; `HELD->PAID` "payment accepted"; `PAID->CONFIRMED` "sale confirmed RID-s1" |
| ticket-api RESERVATION_LOCK | none | taken at step 3, deleted at step 11: none |
| partner TICKET S1 | FREE (hold null, sold null) | SOLD: `SOLD_TX_ID = tx-s1`, `RESERVATION_ID = RID-s1`, hold cleared |
| partner TICKET_HISTORY | 0 rows | 2 rows: `HOLD` (tx-s1) "held until T0+30:00"; `CONFIRM` (tx-s1) "sold" |
| core-api PAYMENT | no row | row PAID (tx-s1, user 2000, C0002, 2000 HUF) |
| core-api PAYMENT_LOCK | none | taken and removed within the call: none |
| card balances | C0002 2000 | C0002 0 (C0001 1000, C0003 3000 unchanged) |

### Client answers
- T0+00:00: HTTP 200, errorCode none, transactionId tx-s1, body `{success: true, transactionId: tx-s1, eventName, seatCode: S1, startTime, endTime}` from the pre-check.

### Final state
Seat S1 is sold to tx-s1 (RID-s1). The reservation is CONFIRMED and kept. Card C0002 paid 2000 HUF. No open rows, no locks.

### Invariants
- I1 PASS: one sale of S1, to tx-s1 only.
- I2 PASS: 2000 debited for tx-s1 and the seat sold to tx-s1.
- I3 PASS: no hold cleared; the hold was cleared by the sale.
- I4 PASS: no failed payment.
- I5 PASS: every status change and partner ticket change has its history row with a section 3.4 reason.
- I6 PASS: 200 only for a CONFIRMED row, body per section 3.5.
- I7 PASS: each step is a separate transaction; no DB transaction spans a call.
- I8 PASS: no repeated call.
- I9 PASS: no definite failure answer.
- I10 PASS: terminal CONFIRMED at T0; lock removed at T0.

### Plan gaps
none

### Verdict
CORRECT

---

## S2 Insufficient funds

### Steps
1. T0+00:00 | main-api | forwards request (user 1000, E2/S1, C0001) | forwarding | forwarded.
2. T0+00:00 | ticket-api | step 1: token validate 1000 SUCCESS; pre-check: S1 price 2000 HUF | plan 4 step 1 | pass.
3. T0+00:00 | ticket-api | step 2: lock (1000, E2, tx-s2) | plan 4 step 2 | taken.
4. T0+00:00 | ticket-api | step 3: insert PENDING (2000 HUF), history `null->PENDING` | plan 4 step 3 | inserted.
5. T0+00:00 | partner | hold S1 for tx-s2 | plan 3.1 hold | FREE to HELD, expiry T0+30:00, TICKET_HISTORY `HOLD`. 200 HELD.
6. T0+00:00 | ticket-api | status HELD, history `PENDING->HELD` "seat held until T0+30:00" | plan 4 step 4 | HELD.
7. T0+00:00 | core-api | `POST /pay` (tx-s2, C0001, 2000 HUF) | plan 3.2 pay | owned, not expired, HUF, balance 1000 < 2000: business rejection 10101. `PAYMENT` REJECTED, `ERROR_CODE 10101`, lock released. 400 10101.
8. T0+00:00 | ticket-api | step 5 definite rejection 10101: status CANCELLING, history `HELD->CANCELLING` "payment rejected 10101" | plan 4 step 5 | CANCELLING.
9. T0+00:00 | partner | step 7: `POST /cancel` S1 body `{reason: "payment rejected 10101"}` | plan 3.1 cancel | `HOLD_TX_ID = tx-s2`: hold cleared, TICKET_HISTORY `CANCEL` "payment rejected 10101". 200 FREE.
10. T0+00:00 | ticket-api | step 7 on 200 FREE: delete row, history `CANCELLING->CANCELLED` "seat released" | plan 4 step 7 | row gone.
11. T0+00:00 | ticket-api | step 9: release lock. Answer 400 to client | plan 4 steps 5, 9 | assumption: the answer follows step 7 (the request runs its steps in order and step 9 releases the lock last). Timing only; the content is fixed by step 5.
12. T0+01:00 to T0+60:00 | reconciler, expiry job | no non-terminal row, no lock, S1 FREE | plan 5, 3.1 | no effect.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | no row (deleted) |
| ticket-api RESERVATION_HISTORY | 0 rows | 4 rows: `null->PENDING` "request accepted"; `PENDING->HELD` "seat held until T0+30:00"; `HELD->CANCELLING` "payment rejected 10101"; `CANCELLING->CANCELLED` "seat released" |
| ticket-api RESERVATION_LOCK | none | taken at step 2, released at step 11: none |
| partner TICKET S1 | FREE | FREE, hold cleared |
| partner TICKET_HISTORY | 0 rows | 2 rows: `HOLD` (tx-s2) "held until T0+30:00"; `CANCEL` (tx-s2) "payment rejected 10101" |
| core-api PAYMENT | no row | row REJECTED, `ERROR_CODE 10101` (tx-s2, user 1000, C0001, 2000 HUF) |
| core-api PAYMENT_LOCK | none | taken and removed: none |
| card balances | C0001 1000 | C0001 1000 (no debit) |

### Client answers
- T0+00:00: HTTP 400, errorCode 10101, transactionId tx-s2, body `{success: false, errorCode: 10101, transactionId: tx-s2}`.

### Final state
No sale, no debit. The row is deleted, the seat is FREE and the partner hold was cancelled. No locks or open rows.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no money debited and no sale; nothing to settle.
- I3 PASS: the hold was cleared by cancel at T0, before its expiry.
- I4 PASS: the hold of a definitely failed payment was released (cancel at T0).
- I5 PASS: all changes have history rows with section 3.4 reasons.
- I6 PASS: 400 definite failure, body per section 3.5.
- I7 PASS: no transaction spans a call.
- I8 PASS: no repeated call.
- I9 PASS: no debit; the answer is a definite failure.
- I10 PASS: terminal at T0; no lock outlives the request.

### Plan gaps
none

### Verdict
CORRECT

---

## S3 Card of another user

### Steps
1. T0+00:00 | main-api | forwards request (user 2000, E2/S1, C0003) | forwarding | forwarded.
2. T0+00:00 | ticket-api | step 1: token validate 2000 SUCCESS; pre-check OK | plan 4 step 1 | pass.
3. T0+00:00 | ticket-api | step 2: lock (2000, E2, tx-s3) | plan 4 step 2 | taken.
4. T0+00:00 | ticket-api | step 3: PENDING (2000 HUF), history `null->PENDING` | plan 4 step 3 | inserted.
5. T0+00:00 | partner | hold S1 for tx-s3 | plan 3.1 hold | FREE to HELD, expiry T0+30:00. 200 HELD.
6. T0+00:00 | ticket-api | status HELD, history `PENDING->HELD` | plan 4 step 4 | HELD.
7. T0+00:00 | core-api | `POST /pay` (tx-s3, C0003, 2000 HUF, user 2000) | plan 3.2 pay | card C0003 not owned by user 2000: 10100. `PAYMENT` REJECTED `ERROR_CODE 10100`, lock released. 400 10100.
8. T0+00:00 | ticket-api | step 5 definite rejection: CANCELLING, history `HELD->CANCELLING` "payment rejected 10100" | plan 4 step 5 | CANCELLING.
9. T0+00:00 | partner | step 7 cancel S1, reason "payment rejected 10100" | plan 3.1 cancel | hold cleared, `CANCEL` history. 200 FREE.
10. T0+00:00 | ticket-api | delete row, history `CANCELLING->CANCELLED` "seat released"; step 9 lock release; answer 400 (assumption on timing as in S2) | plan 4 steps 7, 9 | done.
11. T0+01:00 to T0+60:00 | reconciler, expiry job | nothing to do | plan 5, 3.1 | no effect.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | no row (deleted) |
| ticket-api RESERVATION_HISTORY | 0 rows | 4 rows: `null->PENDING` "request accepted"; `PENDING->HELD` "seat held until T0+30:00"; `HELD->CANCELLING` "payment rejected 10100"; `CANCELLING->CANCELLED` "seat released" |
| ticket-api RESERVATION_LOCK | none | none (released) |
| partner TICKET S1 | FREE | FREE, hold cleared |
| partner TICKET_HISTORY | 0 rows | 2 rows: `HOLD` (tx-s3) "held until T0+30:00"; `CANCEL` (tx-s3) "payment rejected 10100" |
| core-api PAYMENT | no row | row REJECTED `ERROR_CODE 10100` (tx-s3, user 2000, C0003, 2000 HUF) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000, C0003 3000 | unchanged |

### Client answers
- T0+00:00: HTTP 400, errorCode 10100, transactionId tx-s3, body `{success: false, errorCode: 10100, transactionId: tx-s3}`.

### Final state
No sale, no debit. Seat S1 FREE. Both cards unchanged. No open rows or locks.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit, no sale.
- I3 PASS: hold cleared at T0 by cancel.
- I4 PASS: hold of a definitely failed payment released at T0.
- I5 PASS: every change has its history row with a section 3.4 reason.
- I6 PASS: 400 definite failure per section 3.5.
- I7 PASS: no transaction spans a call.
- I8 PASS: no repeated call.
- I9 PASS: no debit.
- I10 PASS: terminal at T0.

### Plan gaps
none

### Verdict
CORRECT

---

## S4 Seat already sold

Initial state for this scenario: partner S1 has `SOLD_TX_ID = tx-old`, `RESERVATION_ID = 900`, one TICKET_HISTORY row `CONFIRM` (tx-old, caller OTHER-RESELLER). Assumption: that row's reason is "sold from free seat" (plan 3.4, the only confirm rule for a FREE seat). ticket-api has no row for E2/S1 (the sale was made by another reseller).

### Steps
1. T0+00:00 | main-api | forwards request (user 3000, E2/S1, C0003) | forwarding | forwarded.
2. T0+00:00 | ticket-api | step 1: token validate 3000 SUCCESS; pre-check: price 2000 HUF; `reserved` true, not checked | plan 4 step 1 | pass.
3. T0+00:00 | ticket-api | step 2: lock (3000, E2, tx-s4) | plan 4 step 2 | taken.
4. T0+00:00 | ticket-api | step 3: insert PENDING; no existing row for E2/S1 in ticket-api, so no UQ violation; history `null->PENDING` | plan 4 step 3 | inserted.
5. T0+00:00 | partner | hold S1 for tx-s4 | plan 3.1 hold | `SOLD_TX_ID = tx-old` is not tx-s4: sold to another tx: 90010. TICKET_HISTORY `HOLD_REJECTED` "seat sold". 422 `{success: false, errorCode: 90010}`.
6. T0+00:00 | ticket-api | step 4 definite rejection 90010: delete row, history `PENDING->FAILED` "hold rejected 90010". Answer 400 with 20010 | plan 4 step 4, 3.5 | row deleted; the row was created by this request, so transactionId is carried (plan 3.5).
7. T0+00:00 | ticket-api | step 9: release lock | plan 4 step 9 | released.
8. T0+01:00 to T0+60:00 | reconciler, expiry job | no row, no lock; S1 remains SOLD | plan 5, 3.1 | no effect.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | no row (deleted) |
| ticket-api RESERVATION_HISTORY | 0 rows | 2 rows: `null->PENDING` "request accepted"; `PENDING->FAILED` "hold rejected 90010" |
| ticket-api RESERVATION_LOCK | none | none (released) |
| partner TICKET S1 | SOLD (tx-old, RESERVATION_ID 900) | unchanged |
| partner TICKET_HISTORY | 1 row (`CONFIRM` tx-old) | 2 rows: + `HOLD_REJECTED` (tx-s4) "seat sold" |
| core-api PAYMENT | no row | no row |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0003 3000 | unchanged |

### Client answers
- T0+00:00: HTTP 400, errorCode 20010, transactionId tx-s4, body `{success: false, errorCode: 20010, transactionId: tx-s4}`.

### Final state
S1 remains sold to tx-old (RESERVATION_ID 900). The request left no reservation row. No money moved. No locks.

### Invariants
- I1 PASS: S1 sold only to tx-old.
- I2 PASS: no debit for tx-s4.
- I3 PASS: no hold made by tx-s4.
- I4 PASS: no hold of tx-s4 exists.
- I5 PASS: the ticket-api rows and the partner `HOLD_REJECTED` row each have a section 3.4 reason.
- I6 PASS: 400 definite failure, body per section 3.5.
- I7 PASS: no transaction spans a call.
- I8 PASS: no repeated call.
- I9 PASS: no debit.
- I10 PASS: no non-terminal row remains; no lock remains.

### Plan gaps
none

### Verdict
CORRECT

---

## S5 Two buyers, same seat, same moment

### Steps
1. T0+00:00 | main-api | forwards request A (user 2000, E2/S1, C0002, tx-5a) and request B (user 3000, E2/S1, C0003, tx-5b) | forwarding | forwarded.
2. T0+00:00 | ticket-api | step 1 for A and B: token validate SUCCESS for both; pre-checks pass (price 2000 HUF) | plan 4 step 1 | pass for both.
3. T0+00:00 | ticket-api | step 2 for A: lock (2000, E2) | plan 4 step 2 | taken.
4. T0+00:00 | ticket-api | step 3 for A: insert PENDING, commits; history `null->PENDING` | plan 4 step 3 | committed.
5. T0+00:00 | partner | step 4 for A: hold S1 for tx-5a | plan 3.1 hold | FREE to HELD, expiry T0+30:00. 200 HELD. Status HELD, history `PENDING->HELD`.
6. T0+00:00 | core-api | step 5 for A: `POST /pay` (tx-5a, C0002, 2000 HUF) | plan 3.2 pay | debit to 0, `PAYMENT` PAID. Status PAID, history `HELD->PAID`.
7. T0+00:00 | partner | step 6 for A: `POST /confirm` S1 (tx-5a) | plan 3.1 confirm | sell: `SOLD_TX_ID = tx-5a`, `RESERVATION_ID = RID-5a`, history CONFIRM "sold". 200 SOLD. Status CONFIRMED, history `PAID->CONFIRMED`.
8. T0+00:00 | ticket-api | step 9 for A: release lock (2000, E2) | plan 4 step 9 | released. Answer 200 to A.
9. T0+00:00 + 5 ms | ticket-api | step 2 for B: lock (3000, E2) | plan 4 step 2 | taken (A's lock was released; B's is new).
10. T0+00:00 + 5 ms | ticket-api | step 3 for B: insert PENDING: UQ_EVENT_SEAT violation with A's CONFIRMED row (user 2000) | plan 4 step 3 | existing row belongs to another user: 400 20010 without transactionId. Nothing inserted.
11. T0+00:00 + 5 ms | ticket-api | step 9 for B: release own lock (3000, E2) | plan 4 step 9 | released. Answer 400 to B.
12. T0+01:00 to T0+60:00 | reconciler, expiry job | nothing to do; S1 SOLD | plan 5, 3.1 | no effect.

Note: A's hold, pay and confirm are zero-time, so A's row is already CONFIRMED when B's insert runs at +5 ms. Whether A is HELD or CONFIRMED at +5 ms, B's insert hits the same UQ violation with a different user, so the outcome is the same.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | row CONFIRMED for (E2, S1), owner user 2000, `PARTNER_RESERVATION_ID = RID-5a`. No row for user 3000 |
| ticket-api RESERVATION_HISTORY | 0 rows | 4 rows for tx-5a: `null->PENDING` "request accepted"; `PENDING->HELD` "seat held until T0+30:00"; `HELD->PAID` "payment accepted"; `PAID->CONFIRMED` "sale confirmed RID-5a". No rows for tx-5b |
| ticket-api RESERVATION_LOCK | none | taken for A and for B, both released: none |
| partner TICKET S1 | FREE | SOLD to tx-5a, `RESERVATION_ID = RID-5a`, hold cleared |
| partner TICKET_HISTORY | 0 rows | 2 rows: `HOLD` (tx-5a) "held until T0+30:00"; `CONFIRM` (tx-5a) "sold". No row for tx-5b (no partner call) |
| core-api PAYMENT | no row | row PAID (tx-5a, user 2000, C0002, 2000 HUF). No row for user 3000 |
| core-api PAYMENT_LOCK | none | taken and removed: none |
| card balances | C0002 2000, C0003 3000 | C0002 0, C0003 3000 |

### Client answers
- User 2000 (tx-5a), T0+00:00: HTTP 200, errorCode none, transactionId tx-5a, body `{success: true, transactionId: tx-5a, eventName, seatCode: S1, startTime, endTime}`.
- User 3000 (tx-5b), T0+00:00 + 5 ms: HTTP 400, errorCode 20010, no transactionId, body `{success: false, errorCode: 20010}`.

### Final state
S1 is sold once, to user 2000 (tx-5a, RID-5a). User 3000 is refused and nothing of user 3000 was stored or debited. Card C0002 is at 0. No open rows or locks.

### Invariants
- I1 PASS: the seat is sold to tx-5a only; B never reached the partner.
- I2 PASS: 2000 debited for tx-5a, sold to tx-5a. Nothing debited for tx-5b.
- I3 PASS: no hold cleared; the hold was turned into a sale.
- I4 PASS: no failed payment.
- I5 PASS: every status and partner change has its history row.
- I6 PASS: 200 only for CONFIRMED; B's 400 follows section 3.5 ("another user: 400 20010 without a transaction id").
- I7 PASS: no transaction spans a call.
- I8 PASS: no repeated call.
- I9 PASS: B got a definite failure and was never debited.
- I10 PASS: both requests terminal or released at T0.

### Plan gaps
none

### Verdict
CORRECT

---

## S6 Payment answer lost, payment done

### Steps
1. T0+00:00 | main-api | forwards request (user 2000, E2/S1, C0002) | forwarding | forwarded.
2. T0+00:00 | ticket-api | step 1: token validate SUCCESS; pre-check OK | plan 4 step 1 | pass.
3. T0+00:00 | ticket-api | step 2: lock (2000, E2, tx-s6) | plan 4 step 2 | taken.
4. T0+00:00 | ticket-api | step 3: PENDING, history `null->PENDING` | plan 4 step 3 | inserted.
5. T0+00:00 | partner | step 4: hold S1 for tx-s6 | plan 3.1 | HELD, expiry T0+30:00. 200 HELD. Status HELD, history `PENDING->HELD`.
6. T0+00:00 | core-api | step 5: `POST /pay` (tx-s6, C0002, 2000 HUF) | plan 3.2 pay | debit to 0, `PAYMENT` PAID, lock released. Success answer is lost on the way back.
7. T0+00:30 | ticket-api | `/pay` answer not received: read timeout 30 s; core-api was reached but did not answer | plan 1, 3.3 | unknown outcome. Row stays HELD (no status change; `UPDATED_AT` still T0+00:00).
8. T0+00:30 | ticket-api | step 5 unknown: step 9 release lock. Answer 202 | plan 4 step 5, 9, 3.5 | answered.
9. T0+01:00, T0+02:00, T0+03:00 | reconciler | row HELD, `UPDATED_AT` T0+00:00 is not strictly older than 3 min | plan 5, 7 | skipped.
10. T0+04:00 | reconciler | pick row: `ATTEMPTS = 1`, `UPDATED_AT = T0+04:00`. HELD: `GET /pay/tx-s6` returns PAID | plan 5 HELD row | status PAID, history `HELD->PAID` "payment found paid".
11. T0+04:00 | reconciler | step 6: partner `POST /confirm` S1 (tx-s6): `HOLD_TX_ID = tx-s6`, not past expiry: sell | plan 3.1 confirm | `SOLD_TX_ID = tx-s6`, `RESERVATION_ID = RID-s6`, hold cleared, TICKET_HISTORY `CONFIRM` "sold". 200 SOLD. Status CONFIRMED, `PARTNER_RESERVATION_ID`, history `PAID->CONFIRMED` "sale confirmed RID-s6".
12. T0+04:00 | reconciler | lock sweep: no lock older than 3 min (deleted at T0+00:30) | plan 5 | none.
13. T0+01:00 to T0+60:00 | expiry job | S1 SOLD from T0+04:00; the hold of tx-s6 was no longer active | plan 3.1 expiry | no action.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | row CONFIRMED, `ATTEMPTS = 1`, `PARTNER_RESERVATION_ID = RID-s6` |
| ticket-api RESERVATION_HISTORY | 0 rows | 4 rows: `null->PENDING` "request accepted"; `PENDING->HELD` "seat held until T0+30:00"; `HELD->PAID` "payment found paid" (reconciler); `PAID->CONFIRMED` "sale confirmed RID-s6" |
| ticket-api RESERVATION_LOCK | none | taken at T0, released at T0+00:30: none |
| partner TICKET S1 | FREE | SOLD to tx-s6, `RESERVATION_ID = RID-s6`, hold cleared |
| partner TICKET_HISTORY | 0 rows | 2 rows: `HOLD` (tx-s6) "held until T0+30:00"; `CONFIRM` (tx-s6) "sold" |
| core-api PAYMENT | no row | row PAID (tx-s6, user 2000, C0002, 2000 HUF) |
| core-api PAYMENT_LOCK | none | taken and removed in the call: none |
| card balances | C0002 2000 | C0002 0 |

### Client answers
- T0+00:30: HTTP 202, errorCode 20999, transactionId tx-s6, body `{success: false, errorCode: 20999, transactionId: tx-s6}`. No later answer (no repeat in S6; repeats are S20).

### Final state
The payment was debited once (2000 HUF) and the seat is sold to tx-s6 (RID-s6). The reservation is CONFIRMED by the reconciler at T0+04:00. The client was told 202 pending and never learned the success (repeat is S20). No open rows or locks.

### Invariants
- I1 PASS: one sale, to tx-s6.
- I2 PASS: debited for tx-s6; the reconciler ended it in a sale to tx-s6.
- I3 PASS: the sale happened before the hold's expiry, so no hold was cleared by the job.
- I4 PASS: no failed payment.
- I5 PASS: all status and partner changes have history rows.
- I6 PASS: the client got 202 pending (section 3.5); no success for a non-CONFIRMED row.
- I7 PASS: no transaction spans a call.
- I8 PASS: the reconciler did not call `/pay` again; the state moved by GET and confirm.
- I9 PASS: the answer was not a definite failure; the money ended in a sale.
- I10 PASS: the row is CONFIRMED at T0+04:00, within the window.

### Plan gaps
none

### Verdict
CORRECT

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S1 Happy path | CORRECT | none | 0 |
| S2 Insufficient funds | CORRECT | none | 0 |
| S3 Card of another user | CORRECT | none | 0 |
| S4 Seat already sold | CORRECT | none | 0 |
| S5 Two buyers, same seat, same moment | CORRECT | none | 0 |
| S6 Payment answer lost, payment done | CORRECT | none | 0 |

Observations that are not gaps for S1 to S6 (not exercised here, reported for round 5 B or later): section 4 step 5 answers 400 20999 for core rejections 10103, 10104 and 10105, which section 3.3 classifies as definite rejections, while 20999 is the code for an outcome still pending (section 3.5). Scenarios in this round do not reach that branch.
