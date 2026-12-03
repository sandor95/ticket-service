# FEAT-01 validation round 7-d: scenarios S16 to S20

Simulated strictly by [plan.md](../plan.md) version 7 (sections 1 to 7 are the rules; section 10 checked against the text) and [scenarios.md](../scenarios.md). Labels: `tx-2000` is the transaction id of user 2000's request, `tx-3000` of user 3000's, `tx-R1`/`tx-R2` of repeated requests (section 2.3: generated per client request); `RID-n` is a partner `RESERVATION_ID`. The caller of the hold in S18 is not named in scenarios.md; assumed `TICKET-API` (needed for the confirm to match, section 2.2). The `TRANSACTION_ID` of an `EXPIRE` history row is assumed to be the transaction whose hold is cleared.

## S16 Event already started

### Steps
1. T0, user 2000, main-api, `POST /reservation` E1/S1, card C0002 (ticket-api transaction `tx-2000`). Plan 3.5, 4.
2. T0, ticket-api, step 1 token check: core-api `POST /token/validate/2000` reached; token valid while NOW < T0+90 min, so `SUCCESS`. Plan 4 step 1.
3. T0, ticket-api, step 1 pre-check: `GET /getEvents` returns E1 (title, start T0-30 d, end); `GET /getEvent/E1` returns S1 price 2000 HUF, reserved false. Event started (start <= NOW) so 400 20011. Plan 4 step 1, check order: unknown event, started, unknown seat.
4. T0, ticket-api, answer 400 `{success: false, errorCode: 20011}`. No `RESERVATION` row was ever created, so no `transactionId` (section 3.5). Steps 2 to 9 never run: no `RESERVATION_LOCK` is taken, no partner write, no core call other than the token check. Plan 4 step 1 ("nothing is stored before step 2").
5. T0 to T0+60 min, reconciler (every minute, job lock) and partner expiry job (every minute): no rows, no locks, no holds. Nothing to do. Plan 5, 3.1.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none |
| RESERVATION_HISTORY | none | none |
| RESERVATION_LOCK | none | none |
| partner TICKET (E1/S1) | FREE, no hold, no sale | unchanged |
| TICKET_HISTORY | none | none |
| core PAYMENT | none | none |
| PAYMENT_LOCK | none | none |
| card C0002 | 2000 HUF | 2000 HUF |
| job locks | reconciler and expiry job acquire/release their ShedLock every minute (no contention, one instance) | same |
| journal RECONCILIATION / ERROR | none | none |

### Client answers
- T0: HTTP 400, `errorCode` 20011, `transactionId` absent (no row). Body `{success: false, errorCode: 20011}`.

### Final state
Nothing changed. The started event is rejected in the pre-check before any state is written; no money moved, no seat touched, no lock or history row exists.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit for any transaction.
- I3 PASS: no hold exists.
- I4 PASS: no hold exists.
- I5 PASS: no status or ticket change, so no history row is due.
- I6 PASS: the only answer is 400 20011, a definite failure as in section 3.5; no success was given.
- I7 PASS: no database transaction is open during a remote call (only reads happen remotely).
- I8 PASS: nothing is debited or sold.
- I9 PASS: no debit for the definitely failed transaction.
- I10 PASS: no non-terminal row, no lock.
- I11 PASS: no payment lock was taken.
- I12 PASS: job rounds find nothing; no row is moved.

### Plan gaps
none

### Verdict
CORRECT

## S17 Refund fails at first

### Steps
1. T0, user 2000, `POST /reservation` E2/S1, card C0002, `tx-2000`. Plan 3.5, 4.
2. T0, step 1: token `SUCCESS` (core reachable). Pre-check: E2 not started, S1 price 2000 HUF, reserved false. Passes. Plan 4 step 1.
3. T0, step 2: `RESERVATION_LOCK` (2000, E2) taken for `tx-2000`. Plan 4 step 2.
4. T0, step 3: insert `RESERVATION` PENDING; history `null -> PENDING` "request accepted". Plan 4 step 3.
5. T0, step 4: partner hold (TICKET-API, tx-2000) succeeds; S1 HELD, `HOLD_EXPIRES_AT` = T0+30; TICKET_HISTORY `HOLD` "held until T0+30min"; row HELD; history `PENDING -> HELD` "seat held until T0+30min". Plan 3.1, 4 step 4.
6. T0, step 5: core `POST /pay` (2000 HUF, C0002). Core takes `PAYMENT_LOCK` (2000, C0002, tx-2000), expires T0+60 s; owner, card expiry, currency, balance 2000 >= 2000 all pass; conditional debit to 0; `PAYMENT` PAID; lock deleted. 200 success. Plan 3.2, 4 step 5, 2.1 (lock released after success).
7. T0, step 5: row HELD to PAID; history "payment accepted". Plan 4 step 5, 3.4.
8. T0, step 6: partner confirm (TICKET-API, tx-2000) is unreachable (outage from this call to T0+40 min). Connect timeout 10 s; unknown outcome. Row stays PAID. Plan 3.3, 4 step 6, 7 (unreachable = 10 s).
9. T0+10 s, step 6 "unknown": answer 202 `{success: false, errorCode: 20999, transactionId: tx-2000}`; step 9 deletes the request's `RESERVATION_LOCK`. Plan 4 step 6 and 9. No step 7 or 8 runs from the request.
10. T0+30 min, partner expiry job (job lock, rows with `SOLD_TX_ID` null and `HOLD_EXPIRES_AT <= NOW`): S1 cleared; TICKET_HISTORY `EXPIRE` by EXPIRY_JOB "hold expired at T0+30min". Plan 3.1, 3.4. Partner is reachable for its own job (outage is for ticket-api only, scenarios.md initial state).
11. T0+30 min, OTHER-RESELLER (direct at partner, not ticket-api) holds S1 (`tx-other`): FREE to HELD, `HOLD_EXPIRES_AT` = T0+65; TICKET_HISTORY `HOLD` "held until T0+65min" (OTHER-RESELLER). Plan 3.1. Scenario 10 says T0+35 (the expiry job ran at T0+30 first, so the seat is FREE at T0+35).
12. T0+35 min, OTHER-RESELLER confirms `tx-other`: own hold, not expired, so S1 SOLD (OTHER-RESELLER, tx-other, RID-other); TICKET_HISTORY `CONFIRM` "sold". Plan 3.1.
13. T0+40 min, reconciler round (job lock), picks row (`UPDATED_AT` = T0+36, age 4 min > 3 min strict): `ATTEMPTS` 9 to 10, `UPDATED_AT` = T0+40. Status PAID: step 6 partner confirm (TICKET-API, tx-2000). Outage ends at T0+40 and a call at exactly T0+40 succeeds. S1 SOLD to tx-other, so 422 90010. Plan 5, 7 (boundary), 3.1.
14. T0+40 min, reconciler: `PAID -> REFUND_PENDING` (reason "confirm rejected 90010"); `RECONCILIATION` journal entry. Plan 3.3, 3.4, 5, 4 step 6 "definite rejection: REFUND_PENDING, step 8".
15. T0+40 min, step 8: core `POST /pay/tx-2000/refund`. Core is unreachable (outage T0+40 to T0+50; start included). Connect timeout 10 s; unknown; row stays REFUND_PENDING. Plan 3.3, 4 step 8, 7 (unreachable = 10 s). Round budget (8 min) not reached.
16. T0+44, T0+48 min, reconciler picks the row each time (age 4 min): `ATTEMPTS` 11 and 12; refund call fails (core unreachable) each time after 10 s; row stays REFUND_PENDING. Plan 5, 3.3.
17. T0+52 min, reconciler picks the row (`ATTEMPTS` 13); core reachable. Step 8 refund: `PAYMENT` PAID to REFUNDED and card C0002 credited (`AMOUNT = AMOUNT + 2000`) in one transaction. 200. Plan 3.2, 4 step 8.
18. T0+52 min, reconciler: row deleted in the same transaction as history `REFUND_PENDING -> REFUNDED` "payment refunded"; `RECONCILIATION` journal entry. Plan 4 step 8, 2.3, 5.
19. T0+52 to T0+60 min: no non-terminal row, no lock, no hold for E2/S1 other than the sale. Nothing more happens.

Note: the expiry job at T0+30 ran before the reseller's hold at T0+35, so the seat was FREE when OTHER-RESELLER held it. Refund and confirm rules were applied as written; no conflict.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | row for tx-2000 created T0 (PENDING, HELD, PAID, REFUND_PENDING) and deleted at T0+52 (REFUNDED); final: no row |
| RESERVATION_HISTORY | none | +5 rows: T0 `null -> PENDING` "request accepted"; T0 `PENDING -> HELD` "seat held until T0+30min"; T0 `HELD -> PAID` "payment accepted"; T0+40 `PAID -> REFUND_PENDING` "confirm rejected 90010"; T0+52 `REFUND_PENDING -> REFUNDED` "payment refunded" |
| RESERVATION_LOCK (2000, E2) | none | taken T0, deleted T0+10 s (step 9); none after |
| partner TICKET E2/S1 | FREE | T0 HELD (TICKET-API, tx-2000, expiry T0+30); T0+30 FREE (expiry); T0+35 HELD (OTHER-RESELLER, tx-other, expiry T0+65); T0+35 SOLD (OTHER-RESELLER, tx-other, RID-other, hold cleared); final SOLD |
| partner TICKET_HISTORY | none | +5 rows: T0 `HOLD` "held until T0+30min" (TICKET-API, tx-2000); T0+30 `EXPIRE` "hold expired at T0+30min" (EXPIRY_JOB); T0+35 `HOLD` "held until T0+65min" (OTHER-RESELLER, tx-other); T0+35 `CONFIRM` "sold" (OTHER-RESELLER, tx-other); T0+40 `CONFIRM_REJECTED` "seat sold to another transaction" (TICKET-API, tx-2000) |
| core PAYMENT (tx-2000) | none | T0 PAID (2000 HUF, C0002); T0+52 REFUNDED |
| PAYMENT_LOCK | none | taken T0 for (2000, C0002, tx-2000), deleted T0 after success; none after |
| card C0002 | 2000 HUF | T0 0 HUF; T0+52 2000 HUF |
| job locks | reconciler and expiry job ShedLock taken and released per round; one instance | same; reconciler round at T0+40 has the refund call at 10 s, within `lockAtMostFor` |
| journal RECONCILIATION | none | 2 entries: T0+40 (PAID to REFUND_PENDING), T0+52 (REFUND_PENDING to REFUNDED) |
| journal ERROR | none | none (`ATTEMPTS` max 13, below 20) |

### Client answers
- T0+10 s: HTTP 202, `errorCode` 20999, `transactionId` tx-2000. Body `{success: false, errorCode: 20999, transactionId: tx-2000}`. Pending: the client has no further answer; the reconciler never answers a client.

### Final state
The purchase of tx-2000 was refunded at T0+52 (C0002 back to 2000 HUF) after the seat was sold to OTHER-RESELLER at T0+35. The reservation row is deleted; the seat E2/S1 is SOLD to tx-other. The client got only 202 20999 and no success.

### Invariants
- I1 PASS: S1 is sold once (tx-other); tx-2000's confirm was rejected with 90010.
- I2 PASS: 2000 HUF debited for tx-2000 at T0, refunded at T0+52, after the reconciler settled.
- I3 PASS: the hold was cleared by the expiry job at T0+30 (its expiry).
- I4 PASS: the hold of tx-2000 was for a successful payment; it was released by expiry, not for a definite payment failure. No violation.
- I5 PASS: every status change and every partner change has its history row with the section 3.4 reason.
- I6 PASS: the client answer is 202 20999 (pending), which section 3.5 allows; no success was given.
- I7 PASS: every write is in a short local transaction; no transaction spans a remote call.
- I8 PASS: the refund was retried; the failed attempts never reached core-api; a single refund credited the card.
- I9 PASS: no definite failure answer (the answer was 202); the money was refunded anyway.
- I10 PASS: REFUNDED at T0+52 while all services are reachable; no lock outlives the request's step 9.
- I11 PASS: the payment lock was deleted right after the success at T0.
- I12 PASS: one reconciler instance; each row write came from the same VERSION sequence (pick, then status write).

### Plan gaps
none

### Verdict
CORRECT

## S18 Expiry job and confirm at the same moment

Starting state at T0+30 min (given): row tx-2000 PAID, `UPDATED_AT` = T0+26, `ATTEMPTS` = 6; partner S1 HELD by (TICKET-API, tx-2000), `HOLD_EXPIRES_AT` = T0+30; all services reachable; C0002 already debited 2000 HUF. No `RESERVATION_LOCK` for the request (released at its step 9, plan 4).

### Steps
Common to both orders:
1. T0+30 min, reconciler round (job lock taken), picks the row: `UPDATED_AT` T0+26 is 4 min old (> 3 min strict). `ATTEMPTS` 6 to 7, `UPDATED_AT` = T0+30. Plan 5, 4 "every write sets UPDATED_AT".
2. T0+30 min, partner expiry job (job lock) runs its round at the full minute. The S1 row satisfies `SOLD_TX_ID` null and `HOLD_EXPIRES_AT <= NOW()` (T0+30 >= T0+30). Plan 3.1 (`FOR UPDATE SKIP LOCKED`), 3.1 expiry rule, 2.2 expiry rule.
3. Reconciler status PAID: step 6 partner confirm (TICKET-API, tx-2000).

Order A, confirm locks first:
4. The confirm's `SELECT ... FOR UPDATE` on S1 wins the row lock. `SOLD_TX_ID` null, `HOLD_TX_ID` = tx-2000 (same caller): "sell (also after HOLD_EXPIRES_AT, before the job cleared it)". Sets `SOLD_TX_ID` tx-2000, `SOLD_CALLER` TICKET-API, `RESERVATION_ID` RID-1, clears the hold. TICKET_HISTORY `CONFIRM` "sold after hold expiry" (own hold past expiry, not yet cleared). Commit. 200 `{status: SOLD, reservationId: RID-1}`. Plan 3.1, 3.4.
5. The expiry job's `FOR UPDATE SKIP LOCKED` skips S1 (locked by the confirm), or finds it SOLD after the commit. No hold to clear; no `EXPIRE` row. Plan 3.1.
6. Reconciler: row PAID to CONFIRMED, `PARTNER_RESERVATION_ID` = RID-1; history "sale confirmed RID-1"; `RECONCILIATION` journal entry. Plan 5, 3.4, 4 step 6.

Order B, expiry job locks first:
4. The expiry job's `FOR UPDATE SKIP LOCKED` takes the S1 row: clears the hold; TICKET_HISTORY `EXPIRE` "hold expired at T0+30min" (EXPIRY_JOB). Commit. S1 is FREE. Plan 3.1. (Assumption: the `EXPIRE` row's `TRANSACTION_ID` is tx-2000, the cleared hold.)
5. The confirm's row lock waits, then reads the committed row: no hold, no sale, `FREE`. Event E2 not started, so "FREE: sell". Sets `SOLD_TX_ID` tx-2000, `SOLD_CALLER` TICKET-API, `RESERVATION_ID` RID-1. TICKET_HISTORY `CONFIRM` "sold from free seat" (section 3.4: the seat was FREE, the hold had been cleared). 200 `{status: SOLD, reservationId: RID-1}`. Plan 3.1, 3.4.
6. Reconciler: row PAID to CONFIRMED, `PARTNER_RESERVATION_ID` = RID-1; history "sale confirmed RID-1"; `RECONCILIATION` journal entry. Plan 5, 3.4.

Both orders end here: the row is CONFIRMED and terminal, nothing else is due. The window continues to T0+90 min with no further change (no row, no lock, no hold).

### State changes
| store | before (T0+30) | after (both orders) |
|---|---|---|
| ticket-api RESERVATION (tx-2000) | PAID, `ATTEMPTS` 6, `UPDATED_AT` T0+26 | CONFIRMED, `ATTEMPTS` 7, `UPDATED_AT` T0+30, `PARTNER_RESERVATION_ID` RID-1 |
| RESERVATION_HISTORY | earlier rows (not listed in scenario) | +1 row: `PAID -> CONFIRMED` "sale confirmed RID-1" |
| RESERVATION_LOCK | none | none |
| partner TICKET E2/S1 | HELD (TICKET-API, tx-2000, expiry T0+30) | SOLD (TICKET-API, tx-2000, RID-1), hold cleared. Order A: via confirm, hold never cleared by job. Order B: FREE after expiry job, then SOLD |
| TICKET_HISTORY | earlier rows (HOLD at T0) | Order A: +1 `CONFIRM` "sold after hold expiry" (TICKET-API, tx-2000). Order B: +2 rows, `EXPIRE` "hold expired at T0+30min" (EXPIRY_JOB, tx-2000) then `CONFIRM` "sold from free seat" (TICKET-API, tx-2000) |
| core PAYMENT / PAYMENT_LOCK / card C0002 | PAID 2000 HUF; no lock; 0 HUF | unchanged |
| job locks | reconciler and expiry job taken at T0+30 (separate DBs) | released after `lockAtLeastFor` 30 s |
| journal RECONCILIATION | earlier entries | +1 entry: `PAID -> CONFIRMED` (both orders) |
| journal ERROR | none | none (`ATTEMPTS` 7) |

### Client answers
None in this window. The given state comes from an earlier request whose answer is not part of S18. No repeat is sent.

### Final state
Both orders end with the seat SOLD to (TICKET-API, tx-2000, RID-1) and the reservation CONFIRMED. The orders differ only in TICKET_HISTORY: order A has one `CONFIRM` "sold after hold expiry" row and no `EXPIRE` row; order B has an `EXPIRE` row followed by `CONFIRM` "sold from free seat". Money of tx-2000 (2000 HUF) ends in a sale, so no refund is due.

### Invariants
- I1 PASS: one sale of S1 (tx-2000) in both orders; no other tx touches it.
- I2 PASS: 2000 HUF debited for tx-2000 ends in its sale.
- I3 PASS: order A: the hold is not cleared at all, which is allowed because the seat is sold; order B: cleared at its expiry (T0+30), no later than `EXPIRY_JOB_INTERVAL`.
- I4 PASS: N/A, the payment succeeded.
- I5 PASS: each change has its history row with a section 3.4 reason (`sold after hold expiry` or `sold from free seat`, `hold expired at T0+30min`, `sale confirmed RID-1`).
- I6 PASS: no client answer in this window; nothing contradicts section 3.5.
- I7 PASS: the partner's serialization is local to its database; the reconciler's writes are separate transactions around the remote confirm.
- I8 PASS: the confirm runs once successfully; a repeat would answer 200 SOLD from the same owner (idempotent, section 3.1).
- I9 PASS: no definite failure answer.
- I10 PASS: the row reaches CONFIRMED (terminal) in the same round.
- I11 PASS: no payment lock is involved.
- I12 PASS: the two partner writers on S1 are serialized by the row lock (section 3.1); the expiry job runs on one instance per round; the ticket-api row is written by one reconciler only.

### Plan gaps
none

Checked and answered by the plan: a confirm of a seat that the expiry job already cleared (section 3.1 "FREE: sell" and section 3.4 "sold from free seat"); the job's `SKIP LOCKED` against a confirm on the same row (section 3.1). The caller of the given hold is not named in scenarios.md; assumed TICKET-API (section 2.2), which is a scenario input, not a plan gap.

### Verdict
CORRECT (both orders)

## S19 Seat sold between pre-check and hold

### Steps
1. T0, user 3000, `POST /reservation` E2/S1, card C0003 (`tx-3000`). Plan 3.5, 4.
2. T0, step 1: token `SUCCESS`. Pre-check: E2 not started; S1 price 2000 HUF; reserved false (not checked). Plan 4 step 1.
3. T0, between the pre-check and the hold (scenarios.md): OTHER-RESELLER holds S1 with `tx-other`: FREE to HELD, `HOLD_EXPIRES_AT` = T0+30; TICKET_HISTORY `HOLD` "held until T0+30min" (OTHER-RESELLER). Plan 3.1.
4. T0, OTHER-RESELLER confirms `tx-other` (own hold, not expired): S1 SOLD (OTHER-RESELLER, tx-other, RID-other), hold cleared; TICKET_HISTORY `CONFIRM` "sold". Plan 3.1.
5. T0, step 2: `RESERVATION_LOCK` (3000, E2) taken for `tx-3000`. Plan 4 step 2. (Placed after step 4 as the scenario says "before its hold"; the result is the same in either order.)
6. T0, step 3: insert `RESERVATION` PENDING (tx-3000, E2, S1, 2000 HUF, HUF); no seat-key conflict; history `null -> PENDING` "request accepted". Plan 4 step 3.
7. T0, step 4: partner hold (TICKET-API, tx-3000). Rules in order: event known, not started, seat known; `SOLD_TX_ID` = tx-other (not tx-3000); sold by another tx gives 90010; history `HOLD_REJECTED` "seat sold" (TICKET-API, tx-3000). 422 `{success: false, errorCode: 90010}`. Plan 3.1, 3.4.
8. T0, step 4 definite rejection: row deleted in one transaction with history `PENDING -> FAILED` "hold rejected 90010". Plan 4 step 4, 2.3 (terminal failures are deleted). No core call: step 5 never runs.
9. T0, answer 400 `{success: false, errorCode: 20010, transactionId: tx-3000}` (90010 maps to 20010). The row was created by this request and section 3.5 gives `transactionId` on definite failures; interpreted as the row created by the request, even though it is deleted in step 8. Plan 3.5, 4 step 4.
10. T0, step 9: `RESERVATION_LOCK` (3000, E2) deleted (`WHERE TRANSACTION_ID = tx-3000`). Plan 4 step 9.
11. T0 to T0+60 min: reconciler and expiry job find nothing to do (no row, no lock, no hold for tx-3000). The S1 sale to tx-other stays; ticket-api has no part in tx-other's money (out of scope, see Plan gaps).

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none (created T0, deleted T0 in step 8) |
| RESERVATION_HISTORY | none | +2 rows: `null -> PENDING` "request accepted"; `PENDING -> FAILED` "hold rejected 90010" |
| RESERVATION_LOCK (3000, E2) | none | taken and deleted at T0; none after |
| partner TICKET E2/S1 | FREE | HELD (OTHER-RESELLER, tx-other) then SOLD (OTHER-RESELLER, tx-other, RID-other); unchanged by tx-3000 |
| TICKET_HISTORY | none | +3 rows: `HOLD` "held until T0+30min" (OTHER-RESELLER, tx-other); `CONFIRM` "sold" (OTHER-RESELLER, tx-other); `HOLD_REJECTED` "seat sold" (TICKET-API, tx-3000) |
| core PAYMENT (tx-3000) | none | none (no pay call) |
| PAYMENT_LOCK | none | none |
| card C0003 | 3000 HUF | 3000 HUF |
| job locks | reconciler and expiry job, no contention | same |
| journal RECONCILIATION / ERROR | none | none |

### Client answers
- T0: HTTP 400, `errorCode` 20010, `transactionId` tx-3000. Body `{success: false, errorCode: 20010, transactionId: tx-3000}`. Definite failure.

### Final state
Seat E2/S1 is sold to OTHER-RESELLER (tx-other). User 3000's request ended with a definite failure 400 20010 before any payment; its row and lock are gone; card C0003 keeps 3000 HUF.

### Invariants
- I1 PASS: S1 is sold once, to tx-other; tx-3000 never got it.
- I2 PASS: no debit for tx-3000; it has no sale and no refund needed.
- I3 PASS: no hold of tx-3000 exists.
- I4 PASS: no hold of tx-3000 exists; nothing to release.
- I5 PASS: RESERVATION_HISTORY reasons `request accepted` and `hold rejected 90010`; TICKET_HISTORY `HOLD_REJECTED` "seat sold" and the reseller's rows carry their reasons.
- I6 PASS: 400 20010 with `transactionId` is a definite failure per section 3.5.
- I7 PASS: each write is a short transaction; no transaction spans the partner call.
- I8 PASS: no call repeated.
- I9 PASS: no debit happened; answer is a definite failure.
- I10 PASS: no non-terminal row remains; the lock is deleted in step 10.
- I11 PASS: no payment lock was taken.
- I12 PASS: no job row, one writer.

### Plan gaps
none

Out of scope, not a gap: the reseller's own payment is not part of section 3 (no core-api involvement for `OTHER-RESELLER`). Ticket-api invariants do not cover it.

### Verdict
CORRECT

## S20 Client repeats after a pending answer

### Steps
1. T0, user 2000, `POST /reservation` E2/S1, card C0002 (`tx-2000`). Same as S6.
2. T0, step 1: token `SUCCESS`; pre-check passes (E2 not started, S1 2000 HUF). Plan 4 step 1.
3. T0, step 2: `RESERVATION_LOCK` (2000, E2) taken for `tx-2000`. Plan 4 step 2.
4. T0, step 3: insert PENDING; history `null -> PENDING` "request accepted". Plan 4 step 3.
5. T0, step 4: partner hold (TICKET-API, tx-2000) succeeds: S1 HELD, `HOLD_EXPIRES_AT` = T0+30; TICKET_HISTORY `HOLD` "held until T0+30min"; row HELD; history `PENDING -> HELD`. Plan 3.1, 4 step 4.
6. T0, step 5: core `POST /pay` (2000 HUF, C0002, tx-2000). Core takes `PAYMENT_LOCK` (2000, C0002, tx-2000); checks pass; conditional debit to 0; `PAYMENT` PAID; lock deleted. The response is lost; ticket-api's read timeout fires after 30 s. Plan 3.2, 7 (reached but no answer = 30 s).
7. T0+30 s, step 5 "unknown": row stays HELD; step 9 deletes the request's lock; answer 202 `{success: false, errorCode: 20999, transactionId: tx-2000}` (client answer 1). Plan 4 step 5, 9, 3.5.
8. T0+2 min, repeat 1 (`tx-R1`, same request E2/S1, C0002): step 1 token `SUCCESS`; pre-check passes (reserved flag not checked). Plan 4 step 1.
9. T0+2 min, step 2: `RESERVATION_LOCK` (2000, E2) free (released at T0+30 s); taken for `tx-R1`. Step 3: insert conflicts with `UQ_EVENT_SEAT` (row tx-2000). Same user, HELD: 202 20999 with transactionId tx-2000 (the earlier purchase is still pending). Insert rolled back, no history row. Step 9: lock of tx-R1 deleted. Client answer 2: 202 `{success: false, errorCode: 20999, transactionId: tx-2000}`. Plan 4 step 3, 9.
10. T0+4 min, reconciler round (job lock). Row HELD, `UPDATED_AT` T0 (age 4 min > 3). `ATTEMPTS` 0 to 1, `UPDATED_AT` = T0+4. Status HELD: `GET /pay/tx-2000` on core returns PAID (core reached, row PAID). Plan 5 (HELD row), 3.2.
11. T0+4 min, reconciler: `HELD -> PAID` "payment found paid"; `RECONCILIATION` journal entry. Plan 5, 3.4.
12. T0+4 min, reconciler step 6: partner confirm (TICKET-API, tx-2000). S1 HELD by the same caller and tx, hold not expired (T0+4 < T0+30): "sell". `SOLD_TX_ID` tx-2000, `RESERVATION_ID` RID-1, hold cleared; TICKET_HISTORY `CONFIRM` "sold" (own hold not past expiry). 200. Plan 3.1, 3.4.
13. T0+4 min, reconciler: `PAID -> CONFIRMED`, `PARTNER_RESERVATION_ID` = RID-1; history "sale confirmed RID-1"; `RECONCILIATION` journal entry. Plan 5, 3.4.
14. T0+10 min, repeat 2 (`tx-R2`): step 1 token `SUCCESS`; pre-check passes. Step 2: lock (2000, E2) taken for tx-R2 (free). Step 3: insert conflicts with `UQ_EVENT_SEAT`; same user, CONFIRMED: 200 with that reservation (the earlier purchase succeeded), body from the row (`EVENT_NAME`, `EVENT_START`, `EVENT_END`, seat S1). Lock of tx-R2 deleted. Client answer 3. Plan 4 step 3, 3.5.
15. T0+10 to T0+60 min: row CONFIRMED is terminal (not picked); no locks; partner S1 SOLD (expiry job does nothing). Nothing more happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION (tx-2000) | none | CONFIRMED, `ATTEMPTS` 1, `UPDATED_AT` T0+4, `PARTNER_RESERVATION_ID` RID-1 (created T0 as PENDING, then HELD, PAID, CONFIRMED) |
| RESERVATION_HISTORY | none | +4 rows: T0 `null -> PENDING` "request accepted"; T0 `PENDING -> HELD` "seat held until T0+30min"; T0+4 `HELD -> PAID` "payment found paid"; T0+4 `PAID -> CONFIRMED` "sale confirmed RID-1" |
| RESERVATION_LOCK (2000, E2) | none | taken and deleted at T0 (30 s), then taken and deleted by tx-R1 (T0+2) and by tx-R2 (T0+10); none after |
| partner TICKET E2/S1 | FREE | HELD (TICKET-API, tx-2000, expiry T0+30) to SOLD (TICKET-API, tx-2000, RID-1), hold cleared at T0+4 |
| TICKET_HISTORY | none | +2 rows: T0 `HOLD` "held until T0+30min"; T0+4 `CONFIRM` "sold" (both TICKET-API, tx-2000) |
| core PAYMENT (tx-2000) | none | PAID, 2000 HUF, C0002 |
| PAYMENT_LOCK | none | taken T0 for (2000, C0002, tx-2000), deleted at T0 after the debit; none after |
| card C0002 | 2000 HUF | 0 HUF |
| job locks | reconciler and expiry job, one instance | reconciler acquired at T0+4 (rows done), expiry job runs each minute with no effect |
| journal RECONCILIATION | none | +2 entries: T0+4 `HELD -> PAID`, T0+4 `PAID -> CONFIRMED` |
| journal ERROR | none | none (`ATTEMPTS` 1) |

### Client answers
1. T0+30 s: HTTP 202, `errorCode` 20999, `transactionId` tx-2000. Body `{success: false, errorCode: 20999, transactionId: tx-2000}`.
2. T0+2 min: HTTP 202, `errorCode` 20999, `transactionId` tx-2000. Body `{success: false, errorCode: 20999, transactionId: tx-2000}`.
3. T0+10 min: HTTP 200, `transactionId` tx-2000, body `{success: true, transactionId: tx-2000, eventName: <E2 title from row>, seatCode: S1, startTime: T0+7 d, endTime: <E2 end>}`.

### Final state
The payment of tx-2000 was debited once (C0002 at 0 HUF); the reconciler found it paid at T0+4, confirmed the sale (RID-1) and the reservation is CONFIRMED. The repeats never debited or sold anything; the client's third answer (T0+10) is the first success.

### Invariants
- I1 PASS: S1 sold once, to tx-2000.
- I2 PASS: 2000 HUF debited for tx-2000 ends in its sale.
- I3 PASS: the hold was not cleared by the job; it was consumed by the sale at T0+4 (before T0+30).
- I4 PASS: the payment succeeded, so no release for a failed payment is due.
- I5 PASS: each status change and partner change has its history row with a section 3.4 reason.
- I6 PASS: 202 and 202 are pending answers, 200 is success for a CONFIRMED row; all follow section 3.5.
- I7 PASS: the repeats' lock and insert are short local transactions; no transaction spans a remote call.
- I8 PASS: the repeats used new transaction ids, never called hold or pay; the confirm ran once; the GET /pay read does not debit.
- I9 PASS: no definite failure answer.
- I10 PASS: the row reached CONFIRMED at T0+4 (all services reachable); no lock remains.
- I11 PASS: the payment lock was deleted at T0 after the debit.
- I12 PASS: one reconciler instance in the round; the row was written by one writer.

### Plan gaps
none

### Verdict
CORRECT

## Summary

| Scenario | Verdict | Failed invariants | Gaps |
|---|---|---|---|
| S16 Event already started | CORRECT | none | 0 |
| S17 Refund fails at first | CORRECT | none | 0 |
| S18 Expiry job and confirm at the same moment (both orders) | CORRECT | none | 0 |
| S19 Seat sold between pre-check and hold | CORRECT | none | 0 |
| S20 Client repeats after a pending answer | CORRECT | none | 0 |

### Diagram contradictions (section 10, text wins)
- D1 (10.2, sequence): the `alt` branches for lock taken (409 20012), seat key exists, hold rejected (900xx), hold unknown (503 20404), pay rejected and pay unknown have no stop; the flow continues to `pay` after a hold rejection, which section 4 forbids (steps 5 to 9 do not run after a definite hold failure).
- D2 (10.2): `release own RESERVATION_LOCK` is drawn only at the end of the successful path; section 4 step 3 and step 9 release it in every case, including the early answers. Diagram omission that reads as a contradiction.
- D3 (10.2): after `refund (txId)` the diagram always shows `delete row, history REFUNDED`; section 4 step 8 deletes only on refund success, otherwise the row stays `REFUND_PENDING` (confirmed in S17).
- D4 (10.2): after `cancel (txId, reason)` the diagram always shows `delete row, history CANCELLED`; section 4 step 7 says 409 90011 goes back to `PAID` (step 6) and unknown leaves `CANCELLING`. The 90011 path is missing.
- D5 (10.3, reconciler): no branch for core `REFUNDED` (section 5: `ERROR` journal entry, wait). Omission, not a direct conflict.
