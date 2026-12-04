# FEAT-01 validation round 2, reviewer D

Scope: S16, S17, S18, S19, S20 simulated strictly by [plan.md](../plan.md) version 2, section 7 conventions, window T0 to T0+60 min. Names: tx-A = user 2000 request of the scenario; tx-B = user 3000 request (S19); tx-O = OTHER-RESELLER transaction; RID-x = partner reservation id of a sale. Times are relative to T0; "T0+1 s" etc. are exact.

## S16 Event already started

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` for E1/S1, user 2000, card C0002. Ticket-api validates the token through core-api (valid until T0+90 min): passes. Section 4 step 1.
2. T0, ticket-api -> partner `GET /getEvent` for E1: event known, `START_TIME` (T0-30 d) <= ticket-api NOW: started. Section 4 step 1 (checked before the unknown-seat rule, so E1/S1 needs no seat data).
3. T0, ticket-api answers 400 `{success: false, errorCode: 20011}`. Step 2 (lock) and later steps are not reached: no lock, no `RESERVATION` row, no `transactionId`. Sections 3.5 and 4 step 1.
4. T0+1 min to T0+60 min, reconciler (every 60 s): no non-terminal rows, no locks to delete. Section 5.
5. T0+1 min to T0+60 min, partner expiry job (every 60 s): no `HELD` seat. Section 3.1. Nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none |
| ticket-api RESERVATION_HISTORY | none | none (no status change, so no row) |
| ticket-api RESERVATION_LOCK | none | none (lock never taken) |
| partner TICKET E1/S1 and E2/S1 | E1/S1 FREE/unchanged; E2/S1 FREE | unchanged |
| partner TICKET_HISTORY | none | none (no partner call past the event pre-check) |
| core-api PAYMENT | none | none |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000, C0001 1000, C0003 3000 | unchanged |

### Client answers
- T0: HTTP 400, `errorCode` 20011, `transactionId` absent (no `RESERVATION` row was created; section 3.5 first sentence).

### Final state
Nothing changed anywhere. User 2000 is not charged, no reservation exists, and the seat state of E2/S1 is untouched. The client received a definite failure.

### Invariants
- I1 PASS: no seat was sold or held.
- I2 PASS: no money was debited for any transaction.
- I3 PASS: no hold exists.
- I4 PASS: no payment was attempted and no seat was held.
- I5 PASS: no status change and no partner ticket change occurred, so no history row is required.
- I6 PASS: the 400 with 20011 is a definite failure as section 3.5 requires.
- I7 PASS: the only remote call is the partner read; no database transaction spans it.
- I8 PASS: no call was repeated.
- I9 PASS: definite failure, no money debited.
- I10 PASS: no non-terminal reservation and no lock exists.

### Plan gaps
none

### Verdict
CORRECT

---

## S17 Refund fails at first

### Steps
1. T0, client -> ticket-api: `POST /reservation` E2/S1, user 2000, C0002. Step 1: token valid; partner `GET /getEvent` E2 passes (future event, S1 FREE). Section 4 step 1.
2. T0, step 2: `RESERVATION_LOCK` (2000, E2) taken with tx-A.
3. T0, step 3: `RESERVATION` tx-A inserted `PENDING`; history `null -> PENDING` "request accepted".
4. T0, step 4: partner `POST /hold` E2/S1 tx-A: FREE, so `HOLD_TX_ID` = tx-A, `HOLD_EXPIRES_AT` = T0+30 min; `TICKET_HISTORY` `HOLD` "held until T0+30min". Partner answers 200 `HELD`. Ticket-api: `PENDING -> HELD`, history "seat held until T0+30min".
5. T0, step 5: core `POST /pay` tx-A, 2000 HUF, card C0002: no `PAYMENT` row, no lock, card owned, not expired, currency matches, balance 2000 >= 2000. Debit to 0, `PAYMENT` `PAID`, `PAYMENT_LOCK` released. Answer 200. Ticket-api: `HELD -> PAID` "payment accepted".
6. T0+1 s, step 6: partner unreachable for ticket-api (outage starts; see gap G1). Confirm call fails at once (connection error), which is unknown under 3.3. Row stays `PAID`.
7. T0+1 s, step 9: request answers 202 `20999`; `RESERVATION_LOCK` (2000, E2) released.
8. T0+4 min, reconciler attempt 1 (section 5; rounds at T0+1 to T0+3 skip because UPDATED_AT = T0 is not older than 3 min): `PAID`, step 6 confirm unreachable, unknown; row stays `PAID`; `ATTEMPTS` = 1, `UPDATED_AT` = T0+4.
9. T0+8, T0+12, T0+16, T0+20, T0+24, T0+28, T0+32, T0+36 min, reconciler attempts 2 to 9: same as step 8 (partner still down; outage excludes T0+40). `ATTEMPTS` = 9 at T0+36.
10. T0+30 min, partner expiry job (partner's own job; the outage is for ticket-api only): `HOLD_EXPIRES_AT` (T0+30) <= NOW: hold cleared (`HOLD_TX_ID`, `HOLD_EXPIRES_AT` null); `TICKET_HISTORY` `EXPIRE` by `EXPIRY_JOB` "hold expired at T0+30min". Seat FREE.
11. T0+35 min, OTHER-RESELLER `POST /hold` E2/S1 tx-O: FREE, so `HOLD_TX_ID` = tx-O, expires T0+65; history `HOLD` "held until T0+65min" caller OTHER-RESELLER. Answer 200 `HELD`.
12. T0+35 min, OTHER-RESELLER `POST /confirm` E2/S1 tx-O: own hold, sell: `SOLD_TX_ID` = tx-O, `RESERVATION_ID` = RID-O, hold cleared; history `CONFIRM` "sold". Answer 200 `SOLD`.
13. T0+40 min, reconciler attempt 10. The partner is reachable at T0+40 (excluded end of outage). `PAID`, step 6 confirm tx-A: sold to tx-O, so 90010 (422). Partner history `CONFIRM_REJECTED` "seat sold to another transaction" caller TICKET-API. Ticket-api: `PAID -> REFUND_PENDING` "confirm rejected 90010"; `UPDATED_AT` = T0+40.
14. T0+40 min, same round, step 8: core `POST refund` tx-A. Core is unreachable from T0+40 (included). Connection error, unknown under 3.3; row stays `REFUND_PENDING`.
15. T0+44 min (attempt 11) and T0+48 min (attempt 12): refund again; core still unreachable (until T0+50 excluded). Row stays `REFUND_PENDING`. Section 5 cadence: rows updated at T0+40 are picked again at T0+44, T0+48, T0+52.
16. T0+52 min, reconciler attempt 13: core reachable. Refund: `PAID` -> credit card back (balance 0 -> 2000), `PAYMENT` `REFUNDED`, answer 200. Ticket-api: delete `RESERVATION` tx-A, history `REFUND_PENDING -> REFUNDED` "payment refunded". No lock remains.
17. T0+53 to T0+60 min: reconciler and expiry job find nothing to do.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none (tx-A created at T0, deleted at T0+52 min) |
| ticket-api RESERVATION_HISTORY | none | 5 rows for tx-A: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> REFUND_PENDING` "confirm rejected 90010" (T0+40 min); `REFUND_PENDING -> REFUNDED` "payment refunded" (T0+52 min) |
| ticket-api RESERVATION_LOCK | none | none (tx-A's lock released at T0+1 s) |
| partner TICKET E2/S1 | FREE | T0: HELD by tx-A (`HOLD_EXPIRES_AT` T0+30); T0+30: FREE; T0+35: HELD by tx-O, then SOLD: `SOLD_TX_ID` = tx-O, `RESERVATION_ID` = RID-O, hold cleared |
| partner TICKET_HISTORY | none | 5 rows: `HOLD` tx-A "held until T0+30min" (TICKET-API, T0); `EXPIRE` tx-A "hold expired at T0+30min" (EXPIRY_JOB, T0+30); `HOLD` tx-O "held until T0+65min" (OTHER-RESELLER, T0+35); `CONFIRM` tx-O "sold" (OTHER-RESELLER, T0+35); `CONFIRM_REJECTED` tx-A "seat sold to another transaction" (TICKET-API, T0+40) |
| core-api PAYMENT tx-A | none | T0: `PAID`, 2000 HUF, C0002; T0+52 min: `REFUNDED` |
| core-api PAYMENT_LOCK | none | none (released at T0) |
| card balances | C0002 2000, C0001 1000, C0003 3000 | C0002 2000 (debited to 0 at T0, credited back at T0+52 min), C0001 1000, C0003 3000 |

### Client answers
- T0+1 s: HTTP 202, `errorCode` 20999, `transactionId` tx-A. No further client answer in the window.

### Final state
Seat E2/S1 is SOLD to OTHER-RESELLER (RID-O). Tx-A has no `RESERVATION` row; its money was refunded in full at T0+52 min, 12 minutes after the payment. The client never received success.

### Invariants
- I1 PASS: the seat is sold once, to tx-O; the confirm of tx-A was rejected with 90010.
- I2 PASS: the 2000 debited for tx-A ends in a refund at T0+52 min, after the reconciler settled.
- I3 PASS: the hold of tx-A expired at T0+30 min and was cleared by the job at T0+30 min (0 min delay).
- I4 PASS: the hold of tx-A was released by the expiry job; the payment was not a definite failure, so the released hold is not an I4 case.
- I5 PASS: every status change and partner ticket change has a history row with a section 3.4 reason (see state table).
- I6 PASS: the client got only 202 `20999`, never success; section 3.5 allows it.
- I7 PASS: every step is a separate transaction; no transaction spans a remote call.
- I8 PASS: no call with the same transaction id was repeated; the refund retries reuse tx-A and core answers the retry from state (no second credit before the first succeeded).
- I9 PASS: no definite failure answer was given; the money was refunded anyway.
- I10 PASS: the reservation reached a deleted terminal state at T0+52 min, when core was reachable again; the lock was released at T0+1 s.

### Plan gaps
- G1 (time model of the outage start): section 7 says calls answer at once and gives no duration for ordinary calls, so hold (T0), pay (T0) and confirm (T0) would all run before the outage that starts at T0+1 s; the confirm would then succeed and the scenario name "partner down at confirm" would not hold. Assumption: the confirm call is made at T0+1 s, when the outage has begun, as the scenario states. Unreachable is treated as an immediate connection error (not a 30 s timeout); section 3.3 classifies both as unknown, so the outcome does not change.

### Verdict
DEFECT: no invariant fails, but the scenario cannot be simulated strictly without gap G1 (time model).

---

## S18 Expiry job and confirm at the same moment

### Steps
1. T0, client -> ticket-api: `POST /reservation` E2/S1, user 2000, C0002. Steps 1 to 5 as in S17: lock tx-A, `PENDING`, partner hold `HELD` (`HOLD_EXPIRES_AT` T0+30), core `/pay` 200 and `PAID` (balance 0).
2. T0+1 s, step 6: partner unreachable (outage from T0+1 s; gap G1). Confirm unknown; row stays `PAID`. Step 9: answer 202 `20999` tx-A; lock released.
3. T0+4 min to T0+28 min, reconciler attempts 1 to 7 (section 5): `PAID`, confirm unreachable, row stays `PAID`; `UPDATED_AT` = T0+28 after attempt 7.
4. T0+30 min, partner expiry job (partner-internal, not affected by the outage): `HOLD_EXPIRES_AT` (T0+30) <= NOW, not sold: hold cleared; `TICKET_HISTORY` `EXPIRE` by EXPIRY_JOB "hold expired at T0+30min". Seat FREE.
5. T0+31 min: the outage ends (excluded end, so the partner is reachable). Reconciler does not pick the row: `UPDATED_AT` T0+28 is exactly 3 min old, not older than `RECONCILER_MIN_AGE`. Expiry job: nothing to clear.
6. T0+32 min, reconciler attempt 8: `PAID`, step 6 confirm tx-A: seat FREE, so sell: `SOLD_TX_ID` = tx-A, `RESERVATION_ID` = RID-A; history `CONFIRM` "sold from free seat"; answer 200 `SOLD`. Ticket-api: `PAID -> CONFIRMED` "sale confirmed RID-A", `PARTNER_RESERVATION_ID` = RID-A. Terminal, row kept.
7. T0+33 min to T0+60 min: nothing to do.

Race at T0+31 min as the scenario defines it (both orders, forced; see gap G2). The plan's timeline above does not produce it.

Order A, confirm locks first: at T0+31 the hold of tx-A is still stored (not yet cleared), reconciler attempt 8 confirms: `HOLD_TX_ID` = tx-A, so sell (after `HOLD_EXPIRES_AT`, before the job cleared it): `SOLD_TX_ID` = tx-A, RID-A; history `CONFIRM` "sold after hold expiry"; 200 `SOLD`; ticket-api `PAID -> CONFIRMED`. The expiry job then runs for the same row: it selects with `FOR UPDATE SKIP LOCKED`, the row is locked, so it is skipped; and it is sold anyway. No `EXPIRE` row.

Order B, expiry job locks first: at T0+31 the expiry job locks the row first and clears the hold: history `EXPIRE` "hold expired at T0+30min". The reconciler's confirm then waits on the row lock, then sees FREE and sells: history `CONFIRM` "sold from free seat"; 200 `SOLD`; ticket-api `PAID -> CONFIRMED` "sale confirmed RID-A".

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION tx-A | none | plan timeline: `CONFIRMED` (PARTNER_RESERVATION_ID RID-A, from T0+32 min), kept. Order A: `CONFIRMED`. Order B: `CONFIRMED` |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> CONFIRMED` "sale confirmed RID-A" (T0+32 min, or T0+31 min in the forced race). Order B adds nothing further in ticket-api |
| ticket-api RESERVATION_LOCK | none | none (tx-A's lock released at T0+1 s) |
| partner TICKET E2/S1 | FREE | T0: HELD by tx-A; T0+30: FREE; sold at T0+32 (`SOLD_TX_ID` = tx-A, RID-A). Order A: HELD by tx-A until sold at T0+31 (no clear). Order B: FREE at T0+31, sold at T0+31 |
| partner TICKET_HISTORY | none | Plan timeline: `HOLD` tx-A "held until T0+30min" (T0); `EXPIRE` tx-A "hold expired at T0+30min" (EXPIRY_JOB, T0+30); `CONFIRM` tx-A "sold from free seat" (TICKET-API, T0+32). Order A: `HOLD`, then `CONFIRM` "sold after hold expiry" (T0+31), no `EXPIRE`. Order B: `HOLD`, `EXPIRE` (T0+31), `CONFIRM` "sold from free seat" (T0+31) |
| core-api PAYMENT tx-A | none | `PAID`, 2000 HUF, C0002 (no change after T0) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000, C0001 1000, C0003 3000 | C0002 0 (debited once), C0001 1000, C0003 3000 |

### Client answers
- T0+1 s: HTTP 202, `errorCode` 20999, `transactionId` tx-A. No repeat, so no further client answer.

### Final state
Seat E2/S1 is SOLD to tx-A (RID-A) and the reservation is CONFIRMED with one debit of 2000 HUF and no refund. Both lock orders end in the same state; only the partner history reasons and the presence of an `EXPIRE` row differ. The client still holds only the 202 from T0+1 s.

### Invariants
- I1 PASS: one sale, to tx-A; no second sale in either order (the expiry job never sells, the confirm is the only sale).
- I2 PASS: the debit of tx-A ends in a sale of the seat to tx-A.
- I3 PASS: plan timeline clears the hold at T0+30 min (the expiry instant). Order B clears it at T0+31 min, which is 1 min after expiry (within `EXPIRY_JOB_INTERVAL`). Order A: the seat is sold, so the rule does not apply.
- I4 PASS: no definite payment failure; the hold was not released for a failed payment.
- I5 PASS: each status and partner change has a history row with a section 3.4 reason (see table). Note: the plan timeline has the `EXPIRE` row, Order A has none, which is allowed since no change occurred.
- I6 PASS: the client got 202 `20999` only; section 3.5.
- I7 PASS: each operation is a separate transaction; the expiry job's `SKIP LOCKED` keeps it from waiting on the confirm.
- I8 PASS: no confirm was repeated; the reconciler's confirm succeeds once and any retry would return the idempotent success of section 3.1.
- I9 PASS: no definite failure answer.
- I10 PASS: `CONFIRMED` at T0+32 min (or T0+31 min in the forced race); no lock outlives the window.

### Plan gaps
- G1 (time model of the outage start): same as S17. Assumption: the confirm call is made at T0+1 s, when the outage has begun.
- G2 (scenario premise not produced by the plan timing): the scenario states that the reconciler's confirm and the expiry job reach the row at T0+31 min. The plan does not produce that moment. The expiry job clears a hold at its first run with `HOLD_EXPIRES_AT` <= NOW (section 3.1 and section 7), which is T0+30 min. The reconciler picks a PAID row only when `UPDATED_AT` is older than 3 min (section 5), so after the last write at T0+28 min its next pick is T0+32 min. Assumption for the forced race: both orders are simulated at T0+31 min, assuming the T0+30 min expiry pass did not clear this hold. The plan does not allow that, so the two orders are a variant outside the plan; the plan timeline above is the strict result.

### Verdict
DEFECT: no invariant fails, but the scenario cannot be simulated strictly by the plan (gaps G1 and G2); the forced race is outside the plan.

---

## S19 Seat sold between pre-check and hold

### Steps
1. T0, client -> ticket-api: `POST /reservation` E2/S1, user 3000, C0003. Step 1: token valid; partner `GET /getEvent` E2: future event, S1 exists. The reserved flag is not checked (section 4 step 1). Pre-check passes.
2. T0, step 2: `RESERVATION_LOCK` (3000, E2) taken with tx-B.
3. T0, step 3: `RESERVATION` tx-B inserted `PENDING`; history `null -> PENDING` "request accepted". No `UQ_EVENT_SEAT` violation (ticket-api has no row for E2/S1).
4. T0, between pre-check and hold (scenario event): OTHER-RESELLER `POST /hold` E2/S1 tx-O: FREE, so `HOLD_TX_ID` = tx-O, expires T0+30; history `HOLD` "held until T0+30min" caller OTHER-RESELLER. Answer 200 `HELD`.
5. T0, same moment: OTHER-RESELLER `POST /confirm` E2/S1 tx-O: own hold, sell: `SOLD_TX_ID` = tx-O, `RESERVATION_ID` = RID-O, hold cleared; history `CONFIRM` "sold". Answer 200 `SOLD`.
6. T0, step 4 of ticket-api: partner `POST /hold` E2/S1 tx-B: `SOLD_TX_ID` = tx-O is not tx-B, so "sold to another tx": 90010; history `HOLD_REJECTED` "seat sold" caller TICKET-API. Partner answers 422 `{success: false, errorCode: 90010}`.
7. T0, step 4, definite rejection: delete the `RESERVATION` row tx-B; history `PENDING -> FAILED` "hold rejected 90010". Answer 400 `20010` with `transactionId` tx-B (a row was created). No `/pay` call, because the hold comes before the payment.
8. T0, step 9: `RESERVATION_LOCK` (3000, E2) released.
9. T0+1 min to T0+60 min: reconciler finds no non-terminal rows and no locks. Expiry job: tx-O's sale is not a hold; nothing to clear.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION tx-B | none | none (created at T0, deleted at T0) |
| ticket-api RESERVATION_HISTORY | none | 2 rows for tx-B: `null -> PENDING` "request accepted" (T0); `PENDING -> FAILED` "hold rejected 90010" (T0) |
| ticket-api RESERVATION_LOCK | none | none (released at T0) |
| partner TICKET E2/S1 | FREE | SOLD: `SOLD_TX_ID` = tx-O, `RESERVATION_ID` = RID-O, hold cleared |
| partner TICKET_HISTORY | none | 3 rows: `HOLD` tx-O "held until T0+30min" (OTHER-RESELLER); `CONFIRM` tx-O "sold" (OTHER-RESELLER); `HOLD_REJECTED` tx-B "seat sold" (TICKET-API) |
| core-api PAYMENT | none | none (no `/pay` for tx-B) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000, C0001 1000, C0003 3000 | unchanged (C0003 3000) |

### Client answers
- T0: HTTP 400, `errorCode` 20010, `transactionId` tx-B.

### Final state
Seat E2/S1 is SOLD to OTHER-RESELLER (RID-O). User 3000 was not charged, has no `RESERVATION` row, and got a definite failure with 20010.

### Invariants
- I1 PASS: the seat is sold once, to tx-O.
- I2 PASS: no money was debited for tx-B; the debit of nothing ends in no sale, which is allowed.
- I3 PASS: no hold of tx-B exists; tx-O's hold was confirmed, not expired.
- I4 PASS: tx-B never held the seat, so nothing to release.
- I5 PASS: every change has a history row with a section 3.4 reason: `request accepted`, `hold rejected 90010`, `held until T0+30min`, `sold`, `seat sold`.
- I6 PASS: 400 with 20010 and transactionId, as sections 3.5 and 4 step 4 require.
- I7 PASS: each step is its own transaction; no transaction spans the partner call.
- I8 PASS: no call was repeated.
- I9 PASS: definite failure, no money moved.
- I10 PASS: no non-terminal row remains; the lock was released at T0.

### Plan gaps
none

### Verdict
CORRECT

---

## S20 Client repeats after a pending answer

### Steps
1. T0, client -> ticket-api: `POST /reservation` E2/S1, user 2000, C0002 (as S6). Token valid; pre-check passes; lock tx-A; `RESERVATION` tx-A `PENDING` (history `null -> PENDING` "request accepted").
2. T0, step 4: partner hold: FREE, so `HOLD_TX_ID` = tx-A, `HOLD_EXPIRES_AT` = T0+30; `TICKET_HISTORY` `HOLD` "held until T0+30min". Answer 200 `HELD`. Ticket-api: `PENDING -> HELD` "seat held until T0+30min".
3. T0, step 5: core `POST /pay` tx-A: no row, no lock; checks pass; debit to 0; `PAYMENT` `PAID`; lock released; core answers 200, but the answer is lost. Ticket-api's read timeout (30 s) fires at T0+30 s.
4. T0+30 s, step 5 unknown (timeout): row stays `HELD` (no write, `UPDATED_AT` = T0). Step 9: answer 202 `20999` tx-A; lock released.
5. T0+2 min, repeat by user 2000 (E2/S1, C0002): step 1: token valid, pre-check passes (the reserved flag is not checked). Step 2: lock tx-B taken (the tx-A lock was released at T0+30 s). Step 3: insert `PENDING` tx-B violates `UQ_EVENT_SEAT`; the insert rolls back; the existing row tx-A is the same user and non-terminal (`HELD`): answer 202 `20999` with tx-A. Step 9: lock tx-B released. No write to the tx-A row.
6. T0+4 min, reconciler attempt 1 (rounds T0+1 to T0+3 skip, `UPDATED_AT` = T0 not older than 3 min): `HELD`, `GET /pay/tx-A`: core answers `PAID`. Ticket-api: `HELD -> PAID` "payment found paid"; step 6 confirm tx-A: `HOLD_TX_ID` = tx-A, hold not expired: sell: `SOLD_TX_ID` = tx-A, `RESERVATION_ID` = RID-A, hold cleared; history `CONFIRM` "sold"; answer 200 `SOLD`. Ticket-api: `PAID -> CONFIRMED` "sale confirmed RID-A". `ATTEMPTS` = 1, `UPDATED_AT` = T0+4.
7. T0+10 min, repeat by user 2000 (same request). Step 1: token valid; pre-check passes. Step 2: lock tx-C taken (no other lock). Step 3: insert `PENDING` tx-C violates `UQ_EVENT_SEAT`; existing row tx-A is the same user and `CONFIRMED`: answer 200 with that reservation (section 4 step 3). Step 9: lock tx-C released.
8. T0+11 min to T0+60 min: reconciler finds no non-terminal rows and no locks; expiry job finds no hold (the seat is sold).

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION tx-A | none | `CONFIRMED` (PARTNER_RESERVATION_ID RID-A, `ATTEMPTS` 1, `UPDATED_AT` T0+4), kept |
| ticket-api RESERVATION_HISTORY | none | 4 rows for tx-A: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment found paid" (T0+4 min); `PAID -> CONFIRMED` "sale confirmed RID-A" (T0+4 min). Repeats add no row (the insert violations roll back) |
| ticket-api RESERVATION_LOCK | none | none (tx-A's lock released at T0+30 s; tx-B at T0+2 min; tx-C at T0+10 min) |
| partner TICKET E2/S1 | FREE | SOLD: `SOLD_TX_ID` = tx-A, `RESERVATION_ID` = RID-A, hold cleared (via HELD by tx-A from T0 to T0+4 min) |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` tx-A "held until T0+30min" (TICKET-API, T0); `CONFIRM` tx-A "sold" (TICKET-API, T0+4 min) |
| core-api PAYMENT tx-A | none | `PAID`, 2000 HUF, C0002 (T0) |
| core-api PAYMENT_LOCK | none | none (released at T0) |
| card balances | C0002 2000, C0001 1000, C0003 3000 | C0002 0 (debited once), C0001 1000, C0003 3000 |

### Client answers
- T0+30 s: HTTP 202, `errorCode` 20999, `transactionId` tx-A (answer to the first request).
- T0+2 min: HTTP 202, `errorCode` 20999, `transactionId` tx-A (repeat, section 4 step 3, same user non-terminal).
- T0+10 min: HTTP 200, `success` true, `transactionId` tx-A, plus `eventName`, `seatCode` S1, `startTime`, `endTime` from the partner's event record (section 3.5; the values are not in the scenario).

### Final state
Seat E2/S1 is SOLD to tx-A (RID-A); the reservation is CONFIRMED; user 2000 was charged exactly once (2000 HUF). The client's first two answers were 202, and the third (after the reconciler settled) was the 200 success.

### Invariants
- I1 PASS: one sale, to tx-A.
- I2 PASS: the single debit ends in the sale to tx-A.
- I3 PASS: no hold was left past expiry; the hold was converted to a sale at T0+4 min.
- I4 PASS: no definite payment failure occurred.
- I5 PASS: every status change and partner change has a history row with a section 3.4 reason.
- I6 PASS: 200 only after `CONFIRMED` (T0+10 min); the 202 answers follow section 3.5.
- I7 PASS: every step is a separate transaction; the repeats wait on no open transaction.
- I8 PASS: the core `/pay` for tx-A was never repeated (the reconciler uses `GET /pay`); the repeats use new transaction ids and stop before any `/pay` or hold.
- I9 PASS: no definite failure answer; the money was not refunded because the sale happened.
- I10 PASS: `CONFIRMED` at T0+4 min; no lock outlives the window.

### Plan gaps
none

### Verdict
CORRECT

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps |
|---|---|---|---|
| S16 Event already started | CORRECT | none | 0 |
| S17 Refund fails at first | DEFECT (plan gap G1) | none | 1 |
| S18 Expiry job and confirm at the same moment | DEFECT (plan gaps G1, G2) | none | 2 |
| S19 Seat sold between pre-check and hold | CORRECT | none | 0 |
| S20 Client repeats after a pending answer | CORRECT | none | 0 |
