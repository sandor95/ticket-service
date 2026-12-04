# FEAT-01 validation round 5-b: scenarios S7 to S11

Simulated strictly by [plan.md](../plan.md) version 5 (sections 1 to 7) and [scenarios.md](../scenarios.md). Times are relative to `T0`. Transaction ids: `TX-S7` ... `TX-S11`; `TX-OTHER` for OTHER-RESELLER in S10 and S11. Conventions applied: local steps and successful calls take no time; a call to an unreachable service fails after 10 s (connect); the reconciler and the expiry job run at every full minute; the reconciler's "older than 3 min" gate is strict and every reconciler round on a row sets `UPDATED_AT` (ATTEMPTS increment), so a row that is retried every round is next eligible 4 minutes after the previous round.

---

## S7 Payment request lost, arrives late

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, E2/S1, C0002). Token validated at core-api (`/token/validate`): SUCCESS. Pre-check at partner: event E2 and S1 price 2000 HUF, seat not started. Section 4 step 1.
2. T0, ticket-api: `RESERVATION_LOCK` (user 2000, E2) taken with `TX-S7`. Section 4 step 2.
3. T0, ticket-api: `RESERVATION` inserted `PENDING`; history `null -> PENDING` "request accepted". Section 4 step 3.
4. T0, ticket-api -> partner: `POST /hold` (caller TICKET-API). Seat FREE: hold set, `HOLD_EXPIRES_AT = T0+30 min`; TICKET_HISTORY `HOLD` "held until T0+30 min". Answer 200 HELD. Section 3.1, section 4 step 4.
5. T0, ticket-api: row -> `HELD`, `HOLD_EXPIRES_AT` stored; history `PENDING -> HELD` "seat held until T0+30 min". `UPDATED_AT = T0`. Section 4 step 4.
6. T0, ticket-api -> core-api: `POST /pay` (TX-S7, 2000 HUF). The request never reaches core-api. Duration: section 1 says a call that times out takes 30 s; section 7 gives 10 s for an unreachable service. The scenario says the request was lost without reaching core-api, so I used the section 1 rule (30 s). The outcome is the same for either duration. Unknown outcome, section 3.3.
7. T0+30 s, ticket-api: row stays `HELD` (no write). Answer 202 20999 with `transactionId`. Section 4 step 5 (unknown). Lock released by the request. Section 4 step 9.
8. T0+1 min, T0+2 min, T0+3 min: reconciler rounds. Row `HELD` with `UPDATED_AT = T0`; age is 1, 2, then exactly 3 min. The gate is strict, so the row is not taken. Section 5, section 7. The lock (created T0, already released) is not present.
9. T0+4 min, reconciler: row age 4 min > 3 min, taken. `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Section 5, status `HELD`.
10. T0+4 min, reconciler -> core-api: `GET /pay/TX-S7`. No `PAYMENT` row and no lock: `NOT_FOUND`. Section 3.2, section 5.
11. T0+4 min, reconciler -> core-api: `POST /pay/TX-S7/void`. No row and no lock: store `PAYMENT` `VOIDED` (no user, card, amount or currency). Answer 200 VOIDED. Section 3.2.
12. T0+4 min, reconciler: row -> `CANCELLING`; history `HELD -> CANCELLING` "payment voided". Section 5 (NOT_FOUND -> void: 200 -> CANCELLING), section 3.4.
13. T0+4 min, reconciler -> partner: `POST /cancel` with `{reason: "payment voided"}` (caller TICKET-API). `HOLD_TX_ID = TX-S7`: hold cleared; TICKET_HISTORY `CANCEL` "payment voided". Answer 200 FREE. Section 3.1, step 7.
14. T0+4 min, reconciler: row deleted; history `CANCELLING -> CANCELLED` "seat released" in the same transaction. Section 4 step 7, section 2.3.
15. T0+4 min, reconciler: deletes locks older than 3 min: none left. Section 5.
16. T0+6 min, delayed original `POST /pay` (TX-S7) reaches core-api. `PAYMENT` row with TX-S7 exists with `VOIDED`: answer 409 10107. Nothing debited, nothing stored. Section 3.2. Nobody on the ticket-api side listens any more (the request ended at step 7).
17. T0+6 min to T0+60 min: no further events. The row is gone; the seat is FREE.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (row inserted T0 as `PENDING`, `HELD` at T0, `CANCELLING` at T0+4, deleted at T0+4) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> CANCELLING` "payment voided" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4) |
| ticket-api RESERVATION_LOCK | none | none (taken T0, released by the request at T0+30 s, step 9) |
| partner TICKET (S1) | FREE | FREE (HELD by TX-S7 from T0 to T0+4; hold cleared at T0+4) |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0+30 min" (T0, TICKET-API); `CANCEL` "payment voided" (T0+4, TICKET-API) |
| core-api PAYMENT | none | 1 row: TX-S7 `VOIDED` (T0+4); no change at T0+6 (409 10107) |
| core-api PAYMENT_LOCK | none | none (never taken) |
| card balances | C0002 = 2000 | C0002 = 2000 |

### Client answers
- T0+30 s: HTTP 202, `errorCode: 20999`, `transactionId: TX-S7`, body `{success: false, errorCode: 20999, transactionId: TX-S7}` (section 3.5, pending outcome). Client sends no repeat in S7.

### Final state
The seat S1 is FREE, the payment is VOIDED, the card balance is unchanged at 2000, and the reservation row is deleted with a final history row (`CANCELLING -> CANCELLED`). The client's only answer was 202 (pending) and the client never learns the final outcome. The late `/pay` at T0+6 was refused with 409 10107 and debited nothing.

### Invariants
- I1 PASS: the seat was never sold.
- I2 PASS: no money was debited for TX-S7 (the late `/pay` was refused with 409 10107).
- I3 PASS: the hold was cleared at T0+4, before its expiry at T0+30.
- I4 PASS: the seat held for TX-S7 was released (cancel at T0+4) after the payment was voided.
- I5 PASS: each status change has a history row with a section 3.4 reason (ticket-api rows: 4; partner rows: HOLD, CANCEL).
- I6 PASS: the client got 202 only, never success.
- I7 PASS: each step runs in its own transaction; no transaction spans a remote call (checked per step above).
- I8 PASS: the late duplicate `/pay` with TX-S7 was refused (409 10107), no second debit.
- I9 PASS: the client got no definite failure answer (202). The money was never debited anyway.
- I10 PASS: the row was non-terminal for 4 min (T0 to T0+4), within the bound; the lock was released by the request at T0+30 s.

### Plan gaps
none. Section 1 (a call that times out takes 30 s) and section 7 (an unreachable service fails after 10 s) differ for a lost request. The outcome does not depend on the choice, so I did not treat it as a gap.

### Verdict
CORRECT

---

## S8 ticket-api crash after hold

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, E2/S1, C0002). Token validated: SUCCESS. Pre-check passes. Section 4 step 1.
2. T0, ticket-api: `RESERVATION_LOCK` (user 2000, E2) taken with `TX-S8`. Section 4 step 2.
3. T0, ticket-api: `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted". Section 4 step 3.
4. T0, ticket-api -> partner: `POST /hold` (TICKET-API). Seat FREE: hold set, `HOLD_EXPIRES_AT = T0+30 min`; TICKET_HISTORY `HOLD` "held until T0+30 min". Answer 200 HELD. Section 3.1.
5. T0, ticket-api: row -> `HELD`; history `PENDING -> HELD` "seat held until T0+30 min"; `UPDATED_AT = T0`. Section 4 step 4.
6. T0, ticket-api crashes before calling `/pay`. The lock `RESERVATION_LOCK` (user 2000, E2, `TX-S8`, `CREATED_AT = T0`) stays, since step 9 never runs.
7. T0, main-api: connection to ticket-api fails. main-api answers 202 without `transactionId`. Section 3.5 (no answer from ticket-api).
8. T0 to T0+1 min: ticket-api is down. Its jobs are down too. The partner keeps its hold (partner is reachable).
9. T0+1 min: ticket-api restarts. Reconciler (single instance, enabled) runs at its next full-minute tick.
10. T0+1 min, T0+2 min, T0+3 min: reconciler rounds. The row `HELD` has `UPDATED_AT = T0` and age 1, 2, then exactly 3 min: not taken (strict gate). The lock is also exactly 3 min old: not deleted (strict gate). Sections 5 and 7.
11. T0+4 min, reconciler: row taken (age 4 min > 3 min). `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Lock (age 4 min > 3 min) deleted. Section 5.
12. T0+4 min, reconciler -> core-api: `GET /pay/TX-S8`: no row, no lock: `NOT_FOUND`. Section 3.2.
13. T0+4 min, reconciler -> core-api: `POST /pay/TX-S8/void`: store `PAYMENT` `VOIDED`; answer 200 VOIDED. Section 3.2.
14. T0+4 min, reconciler: row -> `CANCELLING`; history `HELD -> CANCELLING` "payment voided". Section 5.
15. T0+4 min, reconciler -> partner: `POST /cancel` `{reason: "payment voided"}`: `HOLD_TX_ID = TX-S8` cleared; TICKET_HISTORY `CANCEL` "payment voided"; answer 200 FREE. Section 3.1, step 7.
16. T0+4 min, reconciler: row deleted; history `CANCELLING -> CANCELLED` "seat released". Section 4 step 7.
17. T0+4 min to T0+60 min: no further events. Seat FREE.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (row inserted and `HELD` at T0; `CANCELLING` at T0+4; deleted at T0+4) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> CANCELLING` "payment voided" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4) |
| ticket-api RESERVATION_LOCK | none | none (created T0 by the crashed request; deleted by the reconciler at T0+4) |
| partner TICKET (S1) | FREE | FREE (HELD by TX-S8 T0 to T0+4; cleared at T0+4) |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0+30 min" (T0, TICKET-API); `CANCEL` "payment voided" (T0+4, TICKET-API) |
| core-api PAYMENT | none | 1 row: TX-S8 `VOIDED` (T0+4) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 = 2000 | C0002 = 2000 |

### Client answers
- T0: HTTP 202, `errorCode: 20999`, no `transactionId` (main-api, section 3.5: no answer from ticket-api). Body `{success: false, errorCode: 20999}`. The client sends no repeat in S8.

### Final state
The seat S1 is FREE. The core-api payment for TX-S8 is VOIDED and nothing was debited. The reservation row and the lock are gone, with a final history row (`CANCELLING -> CANCELLED`) written at T0+4. The client got 202 with no `transactionId` and no later answer.

### Invariants
- I1 PASS: the seat was never sold.
- I2 PASS: no money was debited for TX-S8 and none is owed.
- I3 PASS: the hold was cleared at T0+4, before its expiry at T0+30.
- I4 PASS: the seat held for TX-S8 was released at T0+4 (payment voided).
- I5 PASS: every status change and partner change has a history row with a section 3.4 reason.
- I6 PASS: the client got 202 only.
- I7 PASS: each step runs in its own transaction; no transaction spans a remote call.
- I8 PASS: no repeated call in S8 (the reconciler used the same tx only for GET and void).
- I9 PASS: no definite failure answer; no debit.
- I10 PASS: the row lived 4 min (T0 to T0+4) and the lock lived 4 min (T0 to T0+4), which equals RECONCILER_MIN_AGE (3 min) plus one round.

### Plan gaps
none.

### Verdict
CORRECT

---

## S9 ticket-api crash after payment

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, E2/S1, C0002). Token OK; pre-check OK. Section 4 step 1.
2. T0, ticket-api: `RESERVATION_LOCK` (user 2000, E2) taken with `TX-S9`. Section 4 step 2.
3. T0, ticket-api: `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted". Section 4 step 3.
4. T0, ticket-api -> partner: `POST /hold` (TICKET-API): seat FREE, hold set, `HOLD_EXPIRES_AT = T0+30 min`; TICKET_HISTORY `HOLD` "held until T0+30 min". Answer 200 HELD. Section 3.1.
5. T0, ticket-api: row -> `HELD`; history `PENDING -> HELD` "seat held until T0+30 min"; `UPDATED_AT = T0`. Section 4 step 4.
6. T0, ticket-api -> core-api: `POST /pay` (TX-S9, 2000 HUF). core-api: no row, no lock; takes `PAYMENT_LOCK`; checks pass (card owned by 2000, not expired, currency HUF, balance 2000 >= 2000); debits C0002 to 0; stores `PAYMENT` `PAID`; releases `PAYMENT_LOCK`. Answer 200 success. Section 3.2.
7. T0, ticket-api crashes before writing `PAID`. Row stays `HELD` in the database. The lock `RESERVATION_LOCK` (TX-S9, `CREATED_AT = T0`) stays, since step 9 never runs.
8. T0, main-api: no answer from ticket-api (crash). main-api answers 202 without `transactionId`. Section 3.5.
9. T0 to T0+1 min: ticket-api down.
10. T0+1 min: ticket-api restarts. Its reconciler runs at full-minute ticks.
11. T0+1 min, T0+2 min, T0+3 min: reconciler rounds. Row `HELD` with `UPDATED_AT = T0` has age 1, 2, then exactly 3 min: not taken. Lock exactly 3 min: not deleted. Sections 5 and 7.
12. T0+4 min, reconciler: row taken (age 4 min). `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Lock (age 4 min) deleted. Section 5.
13. T0+4 min, reconciler -> core-api: `GET /pay/TX-S9`: `PAID`. Section 5, HELD row.
14. T0+4 min, reconciler: row -> `PAID`; history `HELD -> PAID` "payment found paid". Section 5.
15. T0+4 min, reconciler -> partner: `POST /confirm` (TX-S9). `HOLD_TX_ID = TX-S9`, hold not past expiry (T0+4 < T0+30): sell. `SOLD_TX_ID = TX-S9`, `RESERVATION_ID = RES-S9` set, hold cleared; TICKET_HISTORY `CONFIRM` "sold". Answer 200 SOLD `RES-S9`. Section 3.1, step 6.
16. T0+4 min, reconciler: row -> `CONFIRMED`; `PARTNER_RESERVATION_ID = RES-S9`; history `PAID -> CONFIRMED` "sale confirmed RES-S9". Section 4 step 6.
17. T0+4 min to T0+30 min: the partner expiry job runs each minute; the S1 row is SOLD, so it is skipped (`SOLD_TX_ID` set). Section 3.1.
18. T0+4 min to T0+60 min: no further events. The row stays `CONFIRMED` and keeps the seat key (section 2.3).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | 1 row: TX-S9 `CONFIRMED` with `PARTNER_RESERVATION_ID = RES-S9` (`UPDATED_AT = T0+4`) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment found paid" (T0+4); `PAID -> CONFIRMED` "sale confirmed RES-S9" (T0+4) |
| ticket-api RESERVATION_LOCK | none | none (created T0 by the crashed request; deleted by the reconciler at T0+4) |
| partner TICKET (S1) | FREE | SOLD to TX-S9, `RESERVATION_ID = RES-S9`; hold cleared (HELD T0 to T0+4) |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0+30 min" (T0, TICKET-API); `CONFIRM` "sold" (T0+4, TICKET-API) |
| core-api PAYMENT | none | 1 row: TX-S9 `PAID`, 2000 HUF, user 2000, card C0002 (T0) |
| core-api PAYMENT_LOCK | none | none (taken and released at T0) |
| card balances | C0002 = 2000 | C0002 = 0 |

### Client answers
- T0: HTTP 202, `errorCode: 20999`, no `transactionId` (main-api, crash of ticket-api). Body `{success: false, errorCode: 20999}`. The client sends no repeat in S9, so it never learns that the purchase was confirmed.

### Final state
The seat S1 is SOLD to TX-S9 with `RESERVATION_ID = RES-S9`. The 2000 HUF debit is matched by the sale. The reservation is `CONFIRMED` (kept with the seat key). The client's only answer was 202 without `transactionId`.

### Invariants
- I1 PASS: the seat is sold to exactly one transaction (TX-S9).
- I2 PASS: the debit for TX-S9 ends in a sale to TX-S9 (reconciler confirm at T0+4).
- I3 PASS: the hold was not cleared by the expiry job; the seat was sold at T0+4, before expiry.
- I4 PASS: the payment did not fail; no release required.
- I5 PASS: each change has a history row with a section 3.4 reason (ticket-api: 4 rows; partner: HOLD, CONFIRM).
- I6 PASS: the client got 202 only.
- I7 PASS: each step runs in its own transaction; the reconciler's GET and confirm are separate from its DB writes.
- I8 PASS: the reconciler used `GET /pay` rather than a second `/pay`, so no second debit; the confirm ran once.
- I9 PASS: no definite failure answer.
- I10 PASS: the row reached a terminal status at T0+4; the lock lived 4 min (3 min plus one round).

### Plan gaps
none.

### Verdict
CORRECT

---

## S10 Partner down at confirm, seat resold

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, E2/S1, C0002). Token OK; pre-check OK. Section 4 step 1.
2. T0, ticket-api: lock (user 2000, E2) taken with `TX-S10`. Section 4 step 2.
3. T0, ticket-api: `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted". Section 4 step 3.
4. T0, ticket-api -> partner: `POST /hold` (TICKET-API). The partner is still reachable (the outage starts at the confirm call). Seat FREE: hold, `HOLD_EXPIRES_AT = T0+30 min`; TICKET_HISTORY `HOLD` "held until T0+30 min". Answer 200 HELD. Section 3.1.
5. T0, ticket-api: row -> `HELD`; history `PENDING -> HELD` "seat held until T0+30 min"; `UPDATED_AT = T0`. Section 4 step 4.
6. T0, ticket-api -> core-api: `POST /pay` (TX-S10). Success: C0002 debited to 0; `PAYMENT` `PAID`. Answer 200. Section 3.2.
7. T0, ticket-api: row -> `PAID`; history `HELD -> PAID` "payment accepted". `UPDATED_AT = T0`. Section 4 step 5.
8. T0, ticket-api -> partner: `POST /confirm` (TX-S10). The partner is unreachable for ticket-api from this call onward (outage T0 to T0+40 min). Connect timeout 10 s. Unknown outcome, section 3.3.
9. T0+10 s, ticket-api: row stays `PAID`; answer 202 20999 with `transactionId`. Section 4 step 6 (unknown). Lock released. Section 4 step 9.
10. T0+4 min, reconciler (first round with age > 3 min, `UPDATED_AT = T0`): `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Row `PAID` -> step 6: `POST /confirm` (TX-S10): unreachable, 10 s, unknown. Row stays `PAID`. Sections 5 and 3.3.
11. T0+8, T0+12, T0+16, T0+20, T0+24, T0+28, T0+32, T0+36 min: the same. Each round sets `UPDATED_AT` (ATTEMPTS increments), so the next eligible round is 4 min later; each confirm is unknown (partner unreachable for ticket-api). Section 5, section 7.
12. T0+30 min, partner expiry job (partner reachable for the job): S1 has `SOLD_TX_ID` null and `HOLD_EXPIRES_AT = T0+30 <= NOW()`: clear hold; TICKET_HISTORY `EXPIRE` "hold expired at T0+30 min" (caller EXPIRY_JOB). Seat FREE. Section 3.1, section 7 (`NOW() >= HOLD_EXPIRES_AT`).
13. T0+35 min, OTHER-RESELLER -> partner: `POST /hold` (TX-OTHER). Seat FREE: hold set, `HOLD_EXPIRES_AT = T0+65 min`; TICKET_HISTORY `HOLD` "held until T0+65 min" (caller OTHER-RESELLER). Answer 200 HELD. Section 3.1.
14. T0+35 min, OTHER-RESELLER -> partner: `POST /confirm` (TX-OTHER). `HOLD_TX_ID = TX-OTHER`, hold not past expiry: sell. `SOLD_TX_ID = TX-OTHER`, `RESERVATION_ID = RES-OTHER`, hold cleared; TICKET_HISTORY `CONFIRM` "sold" (caller OTHER-RESELLER). Answer 200 SOLD `RES-OTHER`. Section 3.1. The partner is reachable for OTHER-RESELLER (the outage is for ticket-api only).
15. T0+36 min, reconciler: round, row `PAID`: confirm -> unreachable, unknown; `ATTEMPTS` and `UPDATED_AT` set to T0+36. Section 5.
16. T0+40 min, reconciler: row age 4 min; `ATTEMPTS` incremented, `UPDATED_AT = T0+40`. Row `PAID` -> step 6: `POST /confirm` (TX-S10). The outage ends at T0+40 (excluded), so the call succeeds at the partner. Partner: S1 is `SOLD_TX_ID = TX-OTHER`, sold to another transaction: 422 90010. TICKET_HISTORY `CONFIRM_REJECTED` "seat sold to another transaction" (caller TICKET-API). Definite rejection, section 3.3.
17. T0+40 min, reconciler: row -> `REFUND_PENDING`; history `PAID -> REFUND_PENDING` "confirm rejected 90010". Section 5, step 6.
18. T0+40 min, reconciler -> core-api: `POST /pay/TX-S10/refund`: `PAID` -> credit C0002 back (2000); status `REFUNDED`; answer 200. Section 3.2, step 8.
19. T0+40 min, reconciler: row deleted; history `REFUND_PENDING -> REFUNDED` "payment refunded" in the same transaction. Section 4 step 8.
20. T0+40 min to T0+60 min: no further events. Seat sold to TX-OTHER only.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (row inserted T0, `HELD` T0, `PAID` T0, deleted T0+40) |
| ticket-api RESERVATION_HISTORY | none | 5 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> REFUND_PENDING` "confirm rejected 90010" (T0+40); `REFUND_PENDING -> REFUNDED` "payment refunded" (T0+40) |
| ticket-api RESERVATION_LOCK | none | none (taken T0, released by the request at T0+10 s) |
| partner TICKET (S1) | FREE | SOLD to TX-OTHER, `RESERVATION_ID = RES-OTHER` (from T0+35). History of the seat: FREE -> HELD TX-S10 (T0) -> FREE (T0+30) -> HELD TX-OTHER (T0+35) -> SOLD TX-OTHER (T0+35) |
| partner TICKET_HISTORY | none | 5 rows: `HOLD` "held until T0+30 min" (T0, TICKET-API, TX-S10); `EXPIRE` "hold expired at T0+30 min" (T0+30, EXPIRY_JOB, TX-S10); `HOLD` "held until T0+65 min" (T0+35, OTHER-RESELLER, TX-OTHER); `CONFIRM` "sold" (T0+35, OTHER-RESELLER, TX-OTHER); `CONFIRM_REJECTED` "seat sold to another transaction" (T0+40, TICKET-API, TX-S10) |
| core-api PAYMENT | none | 1 row: TX-S10 `REFUNDED` (2000 HUF, user 2000, C0002) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 = 2000 | C0002 = 0 (T0 to T0+40), 2000 again at T0+40 |

### Client answers
- T0+10 s: HTTP 202, `errorCode: 20999`, `transactionId: TX-S10`, body `{success: false, errorCode: 20999, transactionId: TX-S10}` (confirm unknown). The client sends no repeat in S10.

### Final state
The reservation for TX-S10 was refunded at T0+40 and its row deleted (final history row `REFUND_PENDING -> REFUNDED`). The seat S1 belongs to OTHER-RESELLER (TX-OTHER, `RESERVATION_ID = RES-OTHER`). The user's card C0002 is back at 2000 HUF. The client never got a success and got only 202 at T0+10 s.

### Invariants
- I1 PASS: the seat is sold to one transaction only (TX-OTHER); the confirm of TX-S10 was rejected with 90010.
- I2 PASS: the debit for TX-S10 ends in a refund (T0+40).
- I3 PASS: the hold of TX-S10 was cleared at T0+30 (the expiry instant, within one job interval). The seat was not sold to TX-S10.
- I4 PASS: no payment of TX-S10 definitely failed; the hold of TX-S10 was cleared by expiry anyway.
- I5 PASS: each status and partner change has a history row with a section 3.4 reason.
- I6 PASS: the client got 202 only, never success.
- I7 PASS: each step runs in its own transaction; no transaction spans a remote call.
- I8 PASS: the repeated unknown confirms (T0 and 10 rounds) did not sell or debit twice; the one refund ran once.
- I9 PASS: the money of TX-S10 was refunded (the client got a 202, so no definite failure answer applied).
- I10 PASS with a note: the row stayed non-terminal from T0 to T0+40 min. The partner was unreachable for ticket-api in that window, so the "all services reachable" condition did not hold. Once the partner was reachable the row settled at its next round (T0+40). The lock was released by the request at T0+10 s.

### Plan gaps
none.

### Verdict
CORRECT

---

## S11 Partner down at confirm, seat still free

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, E2/S1, C0002). Token OK; pre-check OK. Section 4 step 1.
2. T0, ticket-api: lock (user 2000, E2) taken with `TX-S11`. Section 4 step 2.
3. T0, ticket-api: `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted". Section 4 step 3.
4. T0, ticket-api -> partner: `POST /hold` (TICKET-API): seat FREE, hold set, `HOLD_EXPIRES_AT = T0+30 min`; TICKET_HISTORY `HOLD` "held until T0+30 min". Answer 200 HELD. Section 3.1.
5. T0, ticket-api: row -> `HELD`; history `PENDING -> HELD` "seat held until T0+30 min"; `UPDATED_AT = T0`.
6. T0, ticket-api -> core-api: `POST /pay` (TX-S11): success; C0002 debited to 0; `PAYMENT` `PAID`. Answer 200.
7. T0, ticket-api: row -> `PAID`; history `HELD -> PAID` "payment accepted"; `UPDATED_AT = T0`.
8. T0, ticket-api -> partner: `POST /confirm` (TX-S11): outage for ticket-api (T0 to T0+40 min), connect timeout 10 s. Unknown.
9. T0+10 s, ticket-api: row stays `PAID`; answer 202 20999 with `transactionId`. Lock released.
10. T0+4 min, reconciler: row `PAID`, age 4 min. `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Step 6: confirm unreachable, unknown. Row stays `PAID`.
11. T0+8 to T0+36 min: reconciler rounds at 8, 12, 16, 20, 24, 28, 32, 36 min. Each round takes the row (age 4 min), increments ATTEMPTS and calls confirm: unreachable, unknown, row stays `PAID`.
12. T0+30 min, partner expiry job: S1 `SOLD_TX_ID` null, `HOLD_EXPIRES_AT = T0+30 <= NOW()`: hold cleared; TICKET_HISTORY `EXPIRE` "hold expired at T0+30 min" (EXPIRY_JOB). Seat FREE.
13. T0+40 min, reconciler: row age 4 min; `ATTEMPTS = 10`, `UPDATED_AT = T0+40`. Step 6: `POST /confirm` (TX-S11). Outage ended at T0+40 (excluded), call succeeds. Partner: S1 FREE: sell. `SOLD_TX_ID = TX-S11`, `RESERVATION_ID = RES-S11`; TICKET_HISTORY `CONFIRM` "sold from free seat". Answer 200 SOLD `RES-S11`. Section 3.1, section 3.4.
14. T0+40 min, reconciler: row -> `CONFIRMED`; `PARTNER_RESERVATION_ID = RES-S11`; history `PAID -> CONFIRMED` "sale confirmed RES-S11". Section 4 step 6.
15. T0+40 min to T0+60 min: no further events. The row is CONFIRMED and keeps the seat key.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | 1 row: TX-S11 `CONFIRMED`, `PARTNER_RESERVATION_ID = RES-S11` (`UPDATED_AT = T0+40`, `ATTEMPTS = 10`) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> CONFIRMED` "sale confirmed RES-S11" (T0+40) |
| ticket-api RESERVATION_LOCK | none | none (taken T0, released by the request at T0+10 s) |
| partner TICKET (S1) | FREE | SOLD to TX-S11, `RESERVATION_ID = RES-S11`; hold cleared (HELD T0 to T0+30, FREE T0+30 to T0+40) |
| partner TICKET_HISTORY | none | 3 rows: `HOLD` "held until T0+30 min" (T0, TICKET-API); `EXPIRE` "hold expired at T0+30 min" (T0+30, EXPIRY_JOB); `CONFIRM` "sold from free seat" (T0+40, TICKET-API) |
| core-api PAYMENT | none | 1 row: TX-S11 `PAID`, 2000 HUF, user 2000, C0002 |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 = 2000 | C0002 = 0 |

### Client answers
- T0+10 s: HTTP 202, `errorCode: 20999`, `transactionId: TX-S11`, body `{success: false, errorCode: 20999, transactionId: TX-S11}`. The client sends no repeat in S11, so it never learns that the purchase was confirmed at T0+40 (the design requires a repeat, section 3.5 and step 3).

### Final state
The reservation for TX-S11 is CONFIRMED at T0+40 with `RESERVATION_ID = RES-S11`, after the partner's hold expired at T0+30 and the seat was FREE. The 2000 HUF debit is matched by the sale. The client only received 202 and was not told of the success.

### Invariants
- I1 PASS: the seat is sold to exactly one transaction (TX-S11).
- I2 PASS: the debit for TX-S11 ends in a sale to TX-S11 (T0+40).
- I3 PASS: the hold was cleared at T0+30 by the expiry job, at its expiry instant. The seat was sold later from FREE, which the I3 exception and section 3.4 allow.
- I4 PASS: no payment of TX-S11 definitely failed.
- I5 PASS: each status and partner change has a history row with a section 3.4 reason.
- I6 PASS: the client got 202 only. It was never given success for a confirmed reservation, which is consistent with I6.
- I7 PASS: each step runs in its own transaction; no transaction spans a remote call.
- I8 PASS: the 10 unknown confirms did not sell; the one successful confirm sold once; no second debit.
- I9 PASS: no definite failure answer to the client.
- I10 PASS with a note: the row was non-terminal from T0 to T0+40 while the partner was unreachable for ticket-api. It settled in the first round after the outage ended (T0+40).

### Plan gaps
none. The client never repeats in this scenario, so it learns the CONFIRMED result only by repeating the request (section 3.5, step 3). That is the designed behavior, not a gap; it is a residual user-experience risk.

### Verdict
CORRECT

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S7 Payment request lost, arrives late | CORRECT | none | 0 |
| S8 ticket-api crash after hold | CORRECT | none | 0 |
| S9 ticket-api crash after payment | CORRECT | none | 0 |
| S10 Partner down at confirm, seat resold | CORRECT | none | 0 |
| S11 Partner down at confirm, seat still free | CORRECT | none | 0 |
