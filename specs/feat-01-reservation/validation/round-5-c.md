# FEAT-01 validation, round 5, reviewer C (S12 to S16)

Simulated strictly by [plan.md](../plan.md) version 5, with the section 7 conventions, from each scenario's first event to 60 minutes after it. Transaction ids: `tx-<user>` for a single request; S13 has two requests of user 2000 (`tx-A`, `tx-B`). Partner reservation id: `R-1`. Times are relative to `T0`.

## S12 Payment rejected, partner down at cancel

### Steps
1. T0 | client -> main-api -> ticket-api | `POST /reservation` (user 1000, E2/S1, card C0001) | section 4 | request reaches ticket-api.
2. T0 | ticket-api -> core-api | `POST /token/validate/1000` | section 4 step 1 | SUCCESS (NOW < T0+90 min).
3. T0 | ticket-api -> partner | pre-check `GET /getEvents`, `GET /getEvent/E2` | section 4 step 1 | E2 known, not started; S1 price 2000 HUF, currency HUF; `reserved` not checked. Passes. The outage is tied to the cancel call, so the pre-check succeeds.
4. T0 | ticket-api | insert `RESERVATION_LOCK` (1000, E2, tx-1000) | section 4 step 2 | lock taken.
5. T0 | ticket-api | insert `RESERVATION` PENDING (2000 HUF, E2 data); history null -> PENDING "request accepted" | section 4 step 3 | row created.
6. T0 | ticket-api -> partner | `POST /hold/event/E2/seat/S1`, `x-transaction-id` tx-1000 | section 4 step 4; 3.1 hold | partner: S1 FREE, no hold; sets `HOLD_TX_ID` tx-1000, `HOLD_EXPIRES_AT` T0+30 min; history HOLD "held until T0+30min". Answer 200 HELD. ticket-api: PENDING -> HELD, history "seat held until T0+30min".
7. T0 | ticket-api -> core-api | `POST /pay` (tx-1000, 2000 HUF, C0001) | section 4 step 5; 3.2 | `PAYMENT_LOCK` taken; card owned by 1000, exists, not expired, currency HUF; balance 1000 < 2000: business rejection 10101. `PAYMENT` row REJECTED with `ERROR_CODE` 10101 stored; lock released. Answer 400 10101. No debit.
8. T0 | ticket-api | HELD -> CANCELLING (conditional update on `VERSION`); history "payment rejected 10101" | section 4 step 5; 3.4 | done. Step 5 definite rejection, so step 7 follows.
9. T0 | ticket-api -> partner | step 7: `POST /cancel/event/E2/seat/S1`, body `{reason: "payment rejected 10101"}` | section 4 step 7; 3.3; section 7 | partner unreachable (outage from this call to T0+45 min): connect timeout after 10 s, outcome unknown. Row stays CANCELLING. No partner change.
10. T0+10 s | ticket-api | answer 400 10101 to the client (row still exists, so `transactionId` is present); step 9: delete own lock `WHERE TRANSACTION_ID = tx-1000` | section 4 step 5, step 9 | client answered. Assumption: the answer is returned after the step 7 attempt. The content is the same if it is returned before.
11. T0+1, T0+2, T0+3 min | reconciler | rows with `UPDATED_AT` = T0 are not older than 3 min | section 5; section 7 (strict age) | skipped.
12. T0+4 min | reconciler | round 1: `ATTEMPTS` 1, `UPDATED_AT` T0+4; CANCELLING -> step 7: `POST /cancel` reason "payment rejected 10101" | section 5; section 4 step 7 | partner unreachable, 10 s, unknown. Row stays CANCELLING.
13. T0+8, T0+12, ..., T0+44 min | reconciler | rounds 2 to 11, every 4 min (each round writes `UPDATED_AT`, so the next eligible round is more than 3 min later); each: `ATTEMPTS` +1, cancel unknown | section 5; 3.3 | partner still unreachable (outage excludes T0+45).
14. T0+30 min | partner expiry job (full minute; partner's own job, not affected by the ticket-api outage) | S1: `SOLD_TX_ID` null, `HOLD_EXPIRES_AT` T0+30 <= NOW | section 3.1 expiry; section 7 | hold cleared; history EXPIRE "hold expired at T0+30min", caller EXPIRY_JOB. Seat FREE.
15. T0+48 min | reconciler round 12 (first call after the outage; T0+45 succeeds) | section 5; 3.1 cancel | `ATTEMPTS` 12, `UPDATED_AT` T0+48; cancel reason "payment rejected 10101": no hold of tx-1000 and not sold -> 200 NOTHING_TO_CANCEL, no partner history row. Same transaction: delete `RESERVATION` row, history CANCELLING -> CANCELLED "nothing to release".
16. T0+48 to T0+60 min | reconciler, expiry job | no non-terminal row, no lock, no hold. Nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | PENDING (T0) -> HELD (T0) -> CANCELLING (T0) -> deleted (T0+48 min); no row at the end |
| ticket-api RESERVATION_HISTORY (rows added) | none | null -> PENDING "request accepted" (T0); PENDING -> HELD "seat held until T0+30min" (T0); HELD -> CANCELLING "payment rejected 10101" (T0); CANCELLING -> CANCELLED "nothing to release" (T0+48 min) |
| ticket-api RESERVATION_LOCK | none | tx-1000 taken at T0, released at T0+10 s; none |
| partner TICKET S1 | HOLD null, SOLD null, RESERVATION_ID null (FREE) | HOLD tx-1000, expires T0+30 (T0); hold cleared at T0+30 min; SOLD null; FREE |
| partner TICKET_HISTORY (rows added) | none | HOLD "held until T0+30min" (TICKET-API, T0); EXPIRE "hold expired at T0+30min" (EXPIRY_JOB, T0+30 min). No CANCEL row (NOTHING_TO_CANCEL) |
| core-api PAYMENT | none | one row tx-1000: REJECTED, ERROR_CODE 10101, user 1000, card C0001, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released inside the `/pay` call; none |
| card balances | C0001 1000 | C0001 1000 (no debit); all other cards unchanged |

### Client answers
- Request of user 1000 (tx-1000), answered at T0+10 s: HTTP 400, errorCode 10101, transactionId tx-1000. Body `{success: false, errorCode: 10101, transactionId: tx-1000}`.

### Final state
The payment was rejected and nothing was debited. The seat hold from T0 expired at T0+30 min and was cleared by the partner's expiry job. The reconciler's cancel at T0+48 min, after the partner recovered, found nothing to release, and the reservation row was deleted with its final history row. The partner seat is FREE, the card balance is unchanged, no lock or payment lock remains. For the first 48 min the seat key was blocked in `RESERVATION`, so other users got 400 20010 for the seat during the outage. That is consistent with the plan (I10 excludes outages).

### Invariants
- I1 PASS: no sale of S1 took place.
- I2 PASS: no debit for tx-1000; the transaction ends without a sale and without a refund.
- I3 PASS: the hold expired at T0+30 min and was cleared at T0+30 min (0 s after expiry).
- I4 PASS: the hold of the definitely failed payment was released by the expiry job at T0+30 min; the cancel attempts before that failed and the reconciler's cancel at T0+48 min found nothing to release.
- I5 PASS: every reservation status change and every partner hold/expiry change has a history row with a section 3.4 reason; NOTHING_TO_CANCEL writes no row, as specified.
- I6 PASS: the client got 400 10101 with `transactionId`, as step 5 and section 3.5 require; no success.
- I7 PASS: every write is in its own transaction; no transaction spans the partner or core-api calls.
- I8 PASS: the repeated cancel calls for tx-1000 changed nothing and did not debit or sell.
- I9 PASS: after the definite failure answer, the card was never debited and no refund was needed.
- I10 PASS: the row settled at T0+48 min, the first round after the partner came back; the lock was released at T0+10 s.

### Plan gaps
none

### Verdict
CORRECT

## S13 Double click

### Steps
1. T0 | client -> main-api -> ticket-api | request A: `POST /reservation` (user 2000, E2/S1, card C0002), tx-A | section 4 | request reaches ticket-api.
2. T0 | ticket-api -> core-api | step 1: `POST /token/validate/2000` | section 4 step 1 | SUCCESS.
3. T0 | ticket-api -> partner | pre-check (S1 FREE, 2000 HUF) | section 4 step 1 | passes.
4. T0 | ticket-api | step 2: insert `RESERVATION_LOCK` (2000, E2, tx-A) | section 4 step 2 | lock taken.
5. T0 | ticket-api | step 3: insert `RESERVATION` PENDING tx-A; history null -> PENDING "request accepted" | section 4 step 3 | row created.
6. T0 | ticket-api -> partner | step 4: hold tx-A | section 4 step 4; 3.1 | partner: HOLD tx-A, expires T0+30 min, history HOLD. 200 HELD. ticket-api: PENDING -> HELD "seat held until T0+30min".
7. T0 | ticket-api -> core-api | step 5: `POST /pay` (tx-A, 2000 HUF, C0002) | section 4 step 5; 3.2 | call takes 2 s. `PAYMENT_LOCK` tx-A is held for the call; all checks pass; 2000 debited from C0002; `PAYMENT` PAID stored; lock released at T0+2 s. Answer 200.
8. T0+50 ms | client -> main-api -> ticket-api | request B: same request again, new client request, so a new transaction id tx-B | section 2.3 (`TRANSACTION_ID` per client request) | request reaches ticket-api while A waits for `/pay`.
9. T0+50 ms | ticket-api -> core-api | step 1 for B: `POST /token/validate/2000` | section 4 step 1 | SUCCESS (core-api is busy with A's `/pay`; the plan gives no effect on the token check).
10. T0+50 ms | ticket-api -> partner | step 1 for B: pre-check | section 4 step 1 | passes; `reserved` true is not checked.
11. T0+50 ms | ticket-api | step 2 for B: insert `RESERVATION_LOCK` (2000, E2, tx-B) | section 2.3 unique (USER_ID, EVENT_ID); section 4 step 2 | violated by A's lock: 409 20012. Nothing else changes; no row is inserted for tx-B.
12. T0+50 ms | ticket-api | step 9 for B: `DELETE ... WHERE TRANSACTION_ID = tx-B` | section 2.3 (own lock only) | deletes nothing; A's lock is not touched.
13. T0+50 ms | client | answer for B: 409 20012, no `transactionId` | section 3.5 | no `RESERVATION` row for tx-B, so no `transactionId`.
14. T0+2 s | ticket-api | step 5 success: HELD -> PAID "payment accepted" | section 4 step 5; 3.4 | done.
15. T0+2 s | ticket-api -> partner | step 6: confirm tx-A | section 4 step 6; 3.1 confirm | partner: HOLD tx-A, hold not past expiry: sell. `SOLD_TX_ID` tx-A, `RESERVATION_ID` R-1, hold cleared; history CONFIRM "sold". Answer 200 SOLD R-1.
16. T0+2 s | ticket-api | PAID -> CONFIRMED "sale confirmed R-1"; store `PARTNER_RESERVATION_ID` R-1; step 9: release own lock tx-A | section 4 step 6, step 9 | answer 200 to A.
17. T0+1 to T0+60 min | reconciler, expiry job | no non-terminal row, no lock; S1 SOLD, so the expiry job does nothing | section 5; 3.1 expiry | nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | tx-A: PENDING -> HELD -> PAID -> CONFIRMED (kept, keeps the seat key). tx-B: never inserted |
| ticket-api RESERVATION_HISTORY (rows added) | none | null -> PENDING "request accepted" (T0); PENDING -> HELD "seat held until T0+30min" (T0); HELD -> PAID "payment accepted" (T0+2 s); PAID -> CONFIRMED "sale confirmed R-1" (T0+2 s). None for tx-B |
| ticket-api RESERVATION_LOCK | none | tx-A taken at T0, released at T0+2 s; tx-B never got a lock |
| partner TICKET S1 | FREE | HELD tx-A (expires T0+30) -> SOLD tx-A, `RESERVATION_ID` R-1, hold cleared |
| partner TICKET_HISTORY (rows added) | none | HOLD "held until T0+30min" (TICKET-API, T0); CONFIRM "sold" (TICKET-API, T0+2 s) |
| core-api PAYMENT | none | one row tx-A: PAID, user 2000, card C0002, 2000 HUF |
| core-api PAYMENT_LOCK | none | tx-A during the `/pay` call (T0 to T0+2 s); none afterwards |
| card balances | C0002 2000 | C0002 0 |

### Client answers
- Request A (tx-A), answered at T0+2 s: HTTP 200, `{success: true, transactionId: tx-A, eventName, seatCode: S1, startTime, endTime}`; no errorCode.
- Request B (tx-B), answered at T0+50 ms: HTTP 409, errorCode 20012, no `transactionId`.

### Final state
One sale: S1 is sold to tx-A (reservation R-1) and the card C0002 was debited 2000 once. Request B got a definite failure 409 20012 and no row, lock or money was touched by it. Residual risk, not a plan gap: a duplicate sent while the first request is in flight is told 409 20012, which section 3.5 classifies as a definite failure, while the first purchase may still end CONFIRMED. The client that sees the 409 last can conclude the purchase failed. The 202 branch of step 3 (HELD/PAID) is only reached after the first request has released its lock.

### Invariants
- I1 PASS: S1 is sold to tx-A only.
- I2 PASS: the 2000 debited for tx-A ends in the sale to tx-A; tx-B was never debited.
- I3 PASS: the hold was cleared by the confirm at T0+2 s, before its expiry at T0+30 min.
- I4 PASS: no payment of this scenario failed definitely; no hold is left behind.
- I5 PASS: every status change and every partner change has a history row with a section 3.4 reason.
- I6 PASS: success only for tx-A (CONFIRMED); tx-B got 409 20012, a definite failure in section 3.5.
- I7 PASS: each write and each call is in its own transaction; tx-B's lock attempt is a separate short transaction.
- I8 PASS: tx-A's calls ran once; tx-B is a different transaction and produced no debit and no sale.
- I9 PASS: tx-B's definite failure answer is not followed by any debit.
- I10 PASS: tx-A reached CONFIRMED at T0+2 s and its lock was released.

### Plan gaps
none

### Verdict
CORRECT

## S14 Hold answer lost

### Steps
1. T0 | client -> main-api -> ticket-api | `POST /reservation` (user 2000, E2/S1, card C0002), tx-A | section 4 | request reaches ticket-api.
2. T0 | ticket-api -> core-api | step 1: `POST /token/validate/2000` | section 4 step 1 | SUCCESS.
3. T0 | ticket-api -> partner | pre-check | section 4 step 1 | passes.
4. T0 | ticket-api | step 2: insert `RESERVATION_LOCK` (2000, E2, tx-A) | section 4 step 2 | lock taken.
5. T0 | ticket-api | step 3: insert `RESERVATION` PENDING tx-A; history null -> PENDING "request accepted"; `UPDATED_AT` T0 | section 4 step 3; section 1 | row created.
6. T0 | ticket-api -> partner | step 4: hold tx-A | section 4 step 4; 3.1 | partner reached: sets HOLD tx-A, expires T0+30 min, history HOLD "held until T0+30min". The answer never arrives.
7. T0+30 s | ticket-api | read timeout on the hold call: outcome unknown | section 3.3; section 7 (reached but no answer: 30 s) | row stays PENDING, no history row. Answer 503 20404 (step 4 unknown branch).
8. T0+30 s | ticket-api | step 9: delete own lock tx-A | section 4 step 9 | lock released.
9. T0+1 min, T0+2 min | reconciler | row `UPDATED_AT` T0, age not older than 3 min | section 5; section 7 | skipped.
10. T0+3 min | reconciler | age exactly 3 min, not strictly older | section 7 | skipped.
11. T0+4 min | reconciler | round 1: `ATTEMPTS` 1, `UPDATED_AT` T0+4; PENDING -> CANCELLING "hold outcome unknown", history row | section 5 (PENDING row) | status changed.
12. T0+4 min | reconciler -> partner | step 7: `POST /cancel/event/E2/seat/S1`, body `{reason: "hold outcome unknown"}` | section 4 step 7; 3.1 cancel | partner reachable: `HOLD_TX_ID` tx-A cleared; history CANCEL "hold outcome unknown" (caller TICKET-API). Answer 200 FREE.
13. T0+4 min | reconciler | step 7, 200 FREE: delete `RESERVATION` row and write history CANCELLING -> CANCELLED "seat released" in the same transaction | section 4 step 7; 3.4 | row gone.
14. T0+5 to T0+60 min | reconciler, partner expiry job | no row, no lock; the hold was already cleared at T0+4 min, so the expiry job at T0+30 min finds nothing | section 3.1 expiry | nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | PENDING (T0) -> CANCELLING (T0+4 min) -> deleted (T0+4 min); no row at the end |
| ticket-api RESERVATION_HISTORY (rows added) | none | null -> PENDING "request accepted" (T0); PENDING -> CANCELLING "hold outcome unknown" (T0+4 min); CANCELLING -> CANCELLED "seat released" (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | tx-A taken at T0, released at T0+30 s; none |
| partner TICKET S1 | FREE | HOLD tx-A, expires T0+30 (T0); hold cleared at T0+4 min; FREE |
| partner TICKET_HISTORY (rows added) | none | HOLD "held until T0+30min" (TICKET-API, T0); CANCEL "hold outcome unknown" (TICKET-API, T0+4 min) |
| core-api PAYMENT | none | none (no `/pay` call) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 2000 (unchanged) |

### Client answers
- Request of user 2000 (tx-A), answered at T0+30 s: HTTP 503, errorCode 20404, transactionId tx-A. Body `{success: false, errorCode: 20404, transactionId: tx-A}`. Section 3.5: a definite failure, because a PENDING row never reaches `/pay`.

### Final state
The hold reached the partner, but the answer was lost. The client was told a definite failure at T0+30 s. The reconciler released the hold with a cancel at T0+4 min, and the reservation row was deleted with its final history row. The seat is FREE, nothing was sold, and nothing was debited.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit, and no sale, so nothing to settle.
- I3 PASS: the hold was cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the hold of tx-A was released (cancel at T0+4 min); no payment was involved.
- I5 PASS: every reservation status change and every partner hold/cancel has a history row with a section 3.4 reason.
- I6 PASS: the client got a 503 with `transactionId` and no success, as section 3.5 requires.
- I7 PASS: the timeout, the cancel and the delete are in separate transactions; no transaction spans the partner call.
- I8 PASS: the cancel repeated nothing that would sell or debit; the seat was never sold.
- I9 PASS: after the definite failure answer, no debit.
- I10 PASS: the row settled at T0+4 min with the partner reachable; the lock was released at T0+30 s.

### Plan gaps
none

### Verdict
CORRECT

## S15 Token expires during the purchase

### Steps
1. T0+89 min 59 s | client -> main-api -> ticket-api | `POST /reservation` (user 2000, E2/S1, card C0002), tx-A | section 4 | request reaches ticket-api.
2. T0+89 min 59 s | ticket-api -> core-api | step 1: `POST /token/validate/2000` | section 4 step 1; 3.2 token | SUCCESS (NOW < T0+90 min).
3. T0+89 min 59 s | ticket-api -> partner | pre-check | section 4 step 1 | passes. Pre-check, hold and token check together take 1 s (scenario).
4. T0+89 min 59 s | ticket-api | step 2: insert `RESERVATION_LOCK` (2000, E2, tx-A) | section 4 step 2 | lock taken.
5. T0+89 min 59 s | ticket-api | step 3: insert `RESERVATION` PENDING tx-A; history null -> PENDING "request accepted" | section 4 step 3 | row created.
6. T0+90 min | partner | step 4: `POST /hold` tx-A; the 1 s block ends here, so the hold is taken at T0+90 min; `HOLD_EXPIRES_AT` = T0+120 min | section 4 step 4; 3.1 hold; section 1 (NOW from the writing service) | 200 HELD; history HOLD "held until T0+120min". ticket-api: PENDING -> HELD "seat held until T0+120min".
7. T0+90 min | ticket-api -> core-api | step 5: `POST /pay` (tx-A, 2000 HUF, C0002) | section 4 step 5; 3.2 `/pay` | core NOW = T0+90 min >= T0+90 min: token expired. 401 10051, not stored (no `PAYMENT` row, no lock). Definite rejection (3.3).
8. T0+90 min | ticket-api | HELD -> CANCELLING (conditional update); history "payment rejected 10051" | section 4 step 5; 3.4 | done. Step 5 answer: 401 10051.
9. T0+90 min | ticket-api -> partner | step 7: `POST /cancel/event/E2/seat/S1`, body `{reason: "payment rejected 10051"}` | section 4 step 7; 3.1 cancel | partner reachable: `HOLD_TX_ID` tx-A cleared; history CANCEL "payment rejected 10051". Answer 200 FREE.
10. T0+90 min | ticket-api | step 7, 200 FREE: delete `RESERVATION` row; history CANCELLING -> CANCELLED "seat released" | section 4 step 7; 3.4 | row gone.
11. T0+90 min | ticket-api | answer 401 10051 to the client with `transactionId` tx-A. Assumption: the row was created by this request, so section 3.5 (row "created by it") gives the `transactionId`; the answer is the same if it is returned before step 7 | section 3.5; section 4 step 5 | client answered.
12. T0+90 min | ticket-api | step 9: delete own lock tx-A | section 4 step 9 | lock released.
13. T0+90 min to T0+149 min 59 s | reconciler, partner expiry job | no row, no lock, no hold; the expiry job at T0+120 min finds nothing | section 3.1 expiry | nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | PENDING (T0+89 min 59 s) -> HELD -> CANCELLING -> deleted (T0+90 min); no row at the end |
| ticket-api RESERVATION_HISTORY (rows added) | none | null -> PENDING "request accepted" (T0+89 min 59 s); PENDING -> HELD "seat held until T0+120min" (T0+90 min); HELD -> CANCELLING "payment rejected 10051" (T0+90 min); CANCELLING -> CANCELLED "seat released" (T0+90 min) |
| ticket-api RESERVATION_LOCK | none | tx-A taken at T0+89 min 59 s, released at T0+90 min; none |
| partner TICKET S1 | FREE | HOLD tx-A, expires T0+120 min (T0+90 min); hold cleared at T0+90 min; FREE |
| partner TICKET_HISTORY (rows added) | none | HOLD "held until T0+120min" (TICKET-API, T0+90 min); CANCEL "payment rejected 10051" (TICKET-API, T0+90 min) |
| core-api PAYMENT | none | none (token error is not stored) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 2000 (unchanged) |

### Client answers
- Request of user 2000 (tx-A), answered at T0+90 min: HTTP 401, errorCode 10051, transactionId tx-A. Body `{success: false, errorCode: 10051, transactionId: tx-A}`.

### Final state
The token expired between the token check (T0+89 min 59 s) and `/pay` (T0+90 min). The payment was not stored and not debited. The hold taken in the meantime was cancelled by the reconciler's path, which here is the request's own step 7, so the seat is FREE at the partner and the reservation row is deleted. The client got 401 10051 with a `transactionId`.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit for tx-A; the transaction ends without a sale and without a refund.
- I3 PASS: the hold was cleared at T0+90 min, 30 min before its expiry at T0+120 min.
- I4 PASS: the hold of the definitely failed payment was released by cancel at T0+90 min.
- I5 PASS: every status change and partner hold/cancel has a history row with a section 3.4 reason.
- I6 PASS: 401 10051 with `transactionId`, as section 3.5 requires; no success.
- I7 PASS: the token check, the hold, the `/pay` call, the cancel and the delete are separate transactions.
- I8 PASS: no call with tx-A was repeated; nothing was sold or debited.
- I9 PASS: after the definite failure answer, no debit.
- I10 PASS: the row was deleted at T0+90 min with all services reachable; the lock was released at the same time.

### Plan gaps
none

### Verdict
CORRECT

## S16 Event already started

### Steps
1. T0 | client -> main-api -> ticket-api | `POST /reservation` (user 2000, E1/S1, card C0002); no transaction id exists yet, step 2 creates it | section 4 | request reaches ticket-api.
2. T0 | ticket-api -> core-api | step 1: `POST /token/validate/2000` | section 4 step 1 | SUCCESS.
3. T0 | ticket-api -> partner | pre-check: `GET /getEvents` gives E1 (start T0 - 30 days); `GET /getEvent/E1` | section 4 step 1 | the rule order is unknown event 20001, started 20011, unknown seat 20002. E1 is known and started, so 20011. Assumption: the rules are applied in the listed order; the initial state does not say whether S1 exists in E1, and the listed order makes that irrelevant.
4. T0 | ticket-api | answer 400 20011 | section 4 step 1 | no lock, no `RESERVATION` row, no history row, no `transactionId`; nothing is stored.
5. T0 to T0+60 min | reconciler, expiry job, partner | no row, no lock, no hold, no payment | sections 3.1, 5 | nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | no row | no row |
| ticket-api RESERVATION_HISTORY (rows added) | none | none |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET (E1/S1) | unchanged | unchanged (no hold) |
| partner TICKET_HISTORY (rows added) | none | none |
| core-api PAYMENT | none | none |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 2000 (unchanged) |

### Client answers
- Request of user 2000 (E1/S1), answered at T0: HTTP 400, errorCode 20011, no `transactionId`. Body `{success: false, errorCode: 20011}`.

### Final state
Nothing was stored and nothing was sent to the partner beyond the two read calls of the pre-check. The request ended at the pre-check with 400 20011. No sale, no hold, no debit.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit.
- I3 PASS: no hold was set.
- I4 PASS: no hold was set, so there is none to release.
- I5 PASS: no status or partner ticket changed, so no history row is required.
- I6 PASS: 400 20011 is a definite failure in section 3.5; no success.
- I7 PASS: no transaction spans a remote call; no write happened.
- I8 PASS: nothing was repeated.
- I9 PASS: no money moved.
- I10 PASS: no non-terminal row and no lock exists.

### Plan gaps
none

### Verdict
CORRECT

## Summary

| Scenario | Verdict | Failed invariants | Gaps |
|---|---|---|---|
| S12 Payment rejected, partner down at cancel | CORRECT | none | 0 |
| S13 Double click | CORRECT | none | 0 |
| S14 Hold answer lost | CORRECT | none | 0 |
| S15 Token expires during the purchase | CORRECT | none | 0 |
| S16 Event already started | CORRECT | none | 0 |

Out of scope, not simulated and not counted: section 4 step 5 answers the definite `/pay` rejections 10103, 10105 and 10107 with `400 20999`. Section 3.5 and the other steps use 20999 for pending or unknown outcomes (202, 503), and section 3.5 does not list `400 20999`. Worth checking in a later round.
