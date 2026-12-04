# FEAT-01 validation round 2-a: scenarios S1 to S5

Simulated strictly by [plan.md](../plan.md) version 2, with the conventions of its section 7, against the initial state of [scenarios.md](../scenarios.md).

Identifiers used: S1 `tx-S1`, S2 `tx-S2`, S3 `tx-S3`, S4 `tx-S4`, S5 `tx-A` (user 2000) and `tx-B` (user 3000). `R1` is the partner's generated `RESERVATION_ID` of the sale. `T0` is the request time; all calls answer at once. The reconciler and the partner expiry job run at every full minute from `T0+1 min` to `T0+60 min`, the end of each scenario window.

Gap G1 (the source of the price and of the 200 body fields) applies to every scenario; it is written in full under S1 and referenced in the others.

---

## S1 Happy path
### Steps
1. T0 | client | `POST /reservation` for `E2/S1`, card `C0002`, user 2000, via main-api | §4 intro | request starts, `tx-S1` generated.
2. T0 | ticket-api -> core-api | token validation | §4 step 1 | token valid until `T0+90 min`: pass.
3. T0 | ticket-api -> partner | pre-check `GET /getEvent` for `E2` | §4 step 1 | `E2` known, not started, `S1` known: pass. Price and event data taken from this response (G1).
4. T0 | ticket-api | take `RESERVATION_LOCK` (2000, E2) with `tx-S1` | §4 step 2 | taken.
5. T0 | ticket-api | insert `RESERVATION` `PENDING` (2000 HUF); history `null -> PENDING` "request accepted" | §4 step 3, §3.4 | committed, no `UQ_EVENT_SEAT` violation.
6. T0 | ticket-api -> partner | `POST /hold/E2/S1`, `x-transaction-id: tx-S1`, caller `TICKET-API` | §3.1 hold | `S1` FREE: `HOLD_TX_ID = tx-S1`, `HOLD_EXPIRES_AT = T0+30 min`; `TICKET_HISTORY` `HOLD` "held until T0+30 min". Answer 200 `{status: HELD, holdExpiresAt: T0+30 min}`.
7. T0 | ticket-api | conditional update `PENDING -> HELD`, store `HOLD_EXPIRES_AT`; history "seat held until T0+30 min" | §4 step 4, §3.4 | committed.
8. T0 | ticket-api -> core-api | `POST /pay` `tx-S1`, user 2000, `C0002`, 2000 HUF | §3.2 pay, §4 step 5 | valid parameters, token valid, no `PAYMENT`, no lock; lock taken; card owned, not expired, currency HUF, balance 2000 >= 2000. Debit to 0; `PAYMENT` `PAID`; lock released. Answer 200 success.
9. T0 | ticket-api | conditional update `HELD -> PAID`; history "payment accepted" | §4 step 5, §3.4 | committed.
10. T0 | ticket-api -> partner | `POST /confirm/E2/S1`, `tx-S1` | §3.1 confirm, §4 step 6 | `HOLD_TX_ID = tx-S1`, hold not expired: sell. `SOLD_TX_ID = tx-S1`, `RESERVATION_ID = R1`, hold cleared; `TICKET_HISTORY` `CONFIRM` "sold". Answer 200 `{status: SOLD, reservationId: R1}`.
11. T0 | ticket-api | conditional update `PAID -> CONFIRMED`, store `PARTNER_RESERVATION_ID = R1`; history "sale confirmed R1" | §4 step 6, §3.4 | committed.
12. T0 | ticket-api | `DELETE RESERVATION_LOCK WHERE TRANSACTION_ID = tx-S1` | §4 step 9 | lock released.
13. T0 | ticket-api -> client | 200 sale confirmed | §4 step 6, §3.5 | returned with `eventName`, `seatCode S1`, `startTime`, `endTime` (G1).
14. T0+1 min to T0+60 min | reconciler | takes non-terminal rows: none; deletes locks older than 3 min: none | §5 | no action.
15. T0+1 min to T0+60 min | partner expiry job | `S1` has `SOLD_TX_ID` set | §3.1 expiry | no action.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | row `tx-S1`, `E2/S1`, user 2000, `C0002`, 2000 HUF, `CONFIRMED`, `HOLD_EXPIRES_AT = T0+30 min`, `PARTNER_RESERVATION_ID = R1` (kept, terminal) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed R1" |
| ticket-api RESERVATION_LOCK | none | none (taken in step 4, released in step 12) |
| partner TICKET `E2/S1` (hold/sold) | FREE: `HOLD_TX_ID` null, `SOLD_TX_ID` null | SOLD: `SOLD_TX_ID = tx-S1`, `RESERVATION_ID = R1`, `HOLD_TX_ID` and `HOLD_EXPIRES_AT` cleared |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` "held until T0+30 min" (TICKET-API); `CONFIRM` "sold" (TICKET-API) |
| core-api PAYMENT | none | row `tx-S1`, `PAID`, user 2000, `C0002`, 2000 HUF |
| core-api PAYMENT_LOCK | none | none (taken and released in step 8) |
| card balances | `C0002` 2000; `C0001` 1000; `C0003` 3000 | `C0002` 0; `C0001` 1000; `C0003` 3000 |

### Client answers
- `tx-S1`: HTTP 200, no errorCode, transactionId `tx-S1`, body `{success: true, transactionId: tx-S1, eventName, seatCode: S1, startTime, endTime}`.

### Final state
The seat `E2/S1` is sold to `tx-S1` with `R1`. The ticket-api row is `CONFIRMED` and keeps the seat key. The 2000 HUF debit of `C0002` is backed by the sale. No lock, no hold and no non-terminal row remains.

### Invariants
- I1 PASS: only `tx-S1` sold `S1`.
- I2 PASS: the only debit (`tx-S1`, 2000 HUF) ends in a sale to `tx-S1`.
- I3 PASS: the hold was cleared by the sale at `T0`; no expiry was due.
- I4 PASS: no failed payment; no held seat left behind.
- I5 PASS: each of the 4 status changes and the 2 partner changes wrote one history row with a section 3.4 reason.
- I6 PASS: the client got 200 for a `CONFIRMED` reservation; body per 3.5.
- I7 PASS: each write is a separate step (4, 5, 7, 9, 11, 12); remote calls (3, 6, 8, 10) run outside any transaction.
- I8 PASS: no call was repeated in this scenario; the single debit is the only one.
- I9 PASS: no definite failure answer was given.
- I10 PASS: no non-terminal row remains; the lock was released at `T0`.

### Plan gaps
- G1 (applies to S1 to S5): plan.md does not state where `AMOUNT` and `CURRENCY` (written in step 3, used in step 5) come from, nor where the 200 body fields `eventName`, `startTime`, `endTime` (3.5) come from. Assumption: the step-1 pre-check `GET /getEvent` response supplies event name, seat price, currency HUF, start and end time. The `getEvent` contract in section 3.1 does not list these fields, so the origin of `endTime` is unverified.

### Verdict
DEFECT: all invariants pass; the only finding is plan gap G1 (gap only, no invariant fails).

---

## S2 Insufficient funds
### Steps
1. T0 | client | `POST /reservation` `E2/S1`, card `C0001`, user 1000 | §4 intro | `tx-S2` generated.
2. T0 | ticket-api -> core-api | token validation for user 1000 | §4 step 1 | valid: pass.
3. T0 | ticket-api -> partner | pre-check `GET /getEvent` `E2` | §4 step 1 | pass (G1 for price).
4. T0 | ticket-api | take `RESERVATION_LOCK` (1000, E2) | §4 step 2 | taken.
5. T0 | ticket-api | insert `RESERVATION` `PENDING` (2000 HUF); history `null -> PENDING` | §4 step 3 | committed.
6. T0 | ticket-api -> partner | `POST /hold/E2/S1`, `tx-S2` | §3.1 hold | `S1` FREE: hold set until `T0+30 min`; `TICKET_HISTORY` `HOLD`. Answer 200 HELD.
7. T0 | ticket-api | `PENDING -> HELD`; history "seat held until T0+30 min" | §4 step 4 | committed.
8. T0 | ticket-api -> core-api | `POST /pay` `tx-S2`, user 1000, `C0001`, 2000 HUF | §3.2 pay | token valid; no `PAYMENT`, lock taken; owned, found, not expired, currency HUF; balance 1000 < 2000: rejected 10101. `PAYMENT` `REJECTED` (error 10101) stored; lock released. Answer 400 10101. Balance unchanged.
9. T0 | ticket-api | definite rejection: `HELD -> CANCELLING`; history "payment rejected 10101" | §4 step 5, §3.4 | committed.
10. T0 | ticket-api -> partner | `POST /cancel/E2/S1` `tx-S2`, body `{reason: "payment rejected 10101"}` | §3.1 cancel, §4 step 7 | `HOLD_TX_ID = tx-S2`: hold cleared; `TICKET_HISTORY` `CANCEL` "payment rejected 10101". Answer 200 FREE.
11. T0 | ticket-api | `DELETE` the row; history `CANCELLING -> CANCELLED` "seat released", same transaction | §4 step 7, §3.4 | row gone, seat key free.
12. T0 | ticket-api | `DELETE RESERVATION_LOCK WHERE TRANSACTION_ID = tx-S2` | §4 step 9 | released.
13. T0 | ticket-api -> client | 400 10101 | §4 step 5, §3.5 | returned after step 11.
14. T0+1 min to T0+60 min | reconciler; partner expiry job | no non-terminal row, no lock, no hold | §5, §3.1 expiry | no action.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (inserted in step 5, deleted in step 11) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> CANCELLING` "payment rejected 10101"; `CANCELLING -> CANCELLED` "seat released" |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET `E2/S1` | FREE | FREE (hold set in step 6, cleared in step 10) |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` "held until T0+30 min" (TICKET-API); `CANCEL` "payment rejected 10101" (TICKET-API) |
| core-api PAYMENT | none | row `tx-S2`, `REJECTED`, error 10101, user 1000, `C0001`, 2000 HUF |
| core-api PAYMENT_LOCK | none | none |
| card balances | `C0001` 1000 | `C0001` 1000 (no debit); others unchanged |

### Client answers
- `tx-S2`: HTTP 400, errorCode 10101, transactionId `tx-S2`, body `{success: false, errorCode: 10101, transactionId: tx-S2}`.

### Final state
No seat is sold or held. The `RESERVATION` row is deleted, its history is kept, and `C0001` is untouched. The `PAYMENT` row records the rejection.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit for `tx-S2`.
- I3 PASS: the hold was cleared at `T0`, well before its expiry.
- I4 PASS: the hold of the rejected payment was released by cancel at `T0` (step 10).
- I5 PASS: 4 reservation changes and 2 partner changes each wrote one history row with a section 3.4 reason.
- I6 PASS: no success answer; 400 per 3.5.
- I7 PASS: remote calls (2, 3, 6, 8, 10) run outside transactions; each write is its own step.
- I8 PASS: no repeated call.
- I9 PASS: definite failure answer; the card was never debited.
- I10 PASS: no non-terminal row, no lock left.

### Plan gaps
- G1 (same as S1): source of `AMOUNT`, `CURRENCY` and of the 200 body fields is not stated. Assumption as in S1.

### Verdict
DEFECT: all invariants pass; the only finding is plan gap G1 (gap only).

---

## S3 Card of another user
### Steps
1. T0 | client | `POST /reservation` `E2/S1`, card `C0003` (owned by user 3000), user 2000 | §4 intro | `tx-S3` generated.
2. T0 | ticket-api -> core-api | token validation, user 2000 | §4 step 1 | pass.
3. T0 | ticket-api -> partner | pre-check `GET /getEvent` `E2` | §4 step 1 | pass (G1).
4. T0 | ticket-api | take `RESERVATION_LOCK` (2000, E2) | §4 step 2 | taken.
5. T0 | ticket-api | insert `PENDING` (2000 HUF, card `C0003`); history `null -> PENDING` | §4 step 3 | committed.
6. T0 | ticket-api -> partner | `POST /hold/E2/S1`, `tx-S3` | §3.1 hold | `S1` FREE: hold until `T0+30 min`; `TICKET_HISTORY` `HOLD`. Answer 200 HELD.
7. T0 | ticket-api | `PENDING -> HELD`; history "seat held until T0+30 min" | §4 step 4 | committed.
8. T0 | ticket-api -> core-api | `POST /pay` `tx-S3`, user 2000, `C0003`, 2000 HUF | §3.2 pay | token valid; no `PAYMENT`, lock taken; card not owned by user 2000: 10100. `PAYMENT` `REJECTED` (error 10100) stored; lock released. Answer 400 10100. No debit.
9. T0 | ticket-api | `HELD -> CANCELLING`; history "payment rejected 10100" | §4 step 5 | committed.
10. T0 | ticket-api -> partner | `POST /cancel/E2/S1` `tx-S3`, reason "payment rejected 10100" | §3.1 cancel, §4 step 7 | hold cleared; `TICKET_HISTORY` `CANCEL` "payment rejected 10100". Answer 200 FREE.
11. T0 | ticket-api | `DELETE` row; history `CANCELLING -> CANCELLED` "seat released" | §4 step 7 | done.
12. T0 | ticket-api | release `RESERVATION_LOCK` `tx-S3` | §4 step 9 | released.
13. T0 | ticket-api -> client | 400 10100 | §4 step 5, §3.5 | returned.
14. T0+1 min to T0+60 min | reconciler; partner expiry job | nothing non-terminal; no hold | §5, §3.1 | no action.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> CANCELLING` "payment rejected 10100"; `CANCELLING -> CANCELLED` "seat released" |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET `E2/S1` | FREE | FREE |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` "held until T0+30 min" (TICKET-API); `CANCEL` "payment rejected 10100" (TICKET-API) |
| core-api PAYMENT | none | row `tx-S3`, `REJECTED`, error 10100, user 2000, `C0003`, 2000 HUF |
| core-api PAYMENT_LOCK | none | none |
| card balances | `C0003` 3000; `C0002` 2000 | unchanged |

### Client answers
- `tx-S3`: HTTP 400, errorCode 10100, transactionId `tx-S3`, body `{success: false, errorCode: 10100, transactionId: tx-S3}`.

### Final state
No seat is sold or held; the row is deleted; no money moved from `C0003` (user 3000) or from user 2000's card `C0002`. The rejection is recorded in `PAYMENT`.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit for `tx-S3`.
- I3 PASS: hold cleared at `T0`.
- I4 PASS: hold of a definitely failed payment released by cancel at `T0`.
- I5 PASS: all 6 changes wrote a history row with a section 3.4 reason.
- I6 PASS: 400 per 3.5, no success.
- I7 PASS: remote calls outside transactions.
- I8 PASS: no repeated call.
- I9 PASS: definite failure, no debit.
- I10 PASS: no non-terminal row, lock released.

### Plan gaps
- G1 (same as S1): source of `AMOUNT`, `CURRENCY` and of the 200 body fields is not stated. Assumption as in S1.

### Verdict
DEFECT: all invariants pass; the only finding is plan gap G1 (gap only).

---

## S4 Seat already sold
Initial state for this scenario (from scenarios.md): partner `E2/S1` has `SOLD_TX_ID = tx-old`, `RESERVATION_ID = 900`, one `CONFIRM` history row. Assumption: that row's CALLER is `OTHER-RESELLER` (the initial state does not name it).

### Steps
1. T0 | client | `POST /reservation` `E2/S1`, card `C0003`, user 3000 | §4 intro | `tx-S4` generated.
2. T0 | ticket-api -> core-api | token validation, user 3000 | §4 step 1 | pass.
3. T0 | ticket-api -> partner | pre-check `GET /getEvent` `E2` | §4 step 1 | `E2` known, not started, `S1` known: pass. The `reserved` flag is not checked (plan section 4 step 1).
4. T0 | ticket-api | take `RESERVATION_LOCK` (3000, E2) | §4 step 2 | taken.
5. T0 | ticket-api | insert `PENDING` (2000 HUF); no existing `E2/S1` row in ticket-api; history `null -> PENDING` | §4 step 3 | committed.
6. T0 | ticket-api -> partner | `POST /hold/E2/S1`, `tx-S4` | §3.1 hold | `SOLD_TX_ID = tx-old` is not `tx-S4`, not held: rejected 90010; `TICKET_HISTORY` `HOLD_REJECTED` "seat sold". Answer 422 `{success: false, errorCode: 90010}`. Partner ticket unchanged.
7. T0 | ticket-api | definite rejection: `DELETE` the row; history `PENDING -> FAILED` "hold rejected 90010", same transaction | §4 step 4, §3.4 | row gone.
8. T0 | ticket-api | release `RESERVATION_LOCK` `tx-S4` | §4 step 9 | released.
9. T0 | ticket-api -> client | 400 20010 | §4 step 4, §3.5 | returned.
10. T0+1 min to T0+60 min | reconciler; partner expiry job | no non-terminal row, no lock; `S1` is sold (expiry skips it) | §5, §3.1 expiry | no action.

No core-api call is made (step 5 of section 4 is never reached).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row for `E2/S1` | no row |
| ticket-api RESERVATION_HISTORY | none | 2 rows added: `null -> PENDING` "request accepted"; `PENDING -> FAILED` "hold rejected 90010" |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET `E2/S1` | SOLD: `SOLD_TX_ID = tx-old`, `RESERVATION_ID = 900` | unchanged |
| partner TICKET_HISTORY | 1 row: `CONFIRM` (tx-old) | 2 rows: + `HOLD_REJECTED` "seat sold" (TICKET-API, tx-S4) |
| core-api PAYMENT | none | none (no call) |
| core-api PAYMENT_LOCK | none | none |
| card balances | `C0003` 3000 | unchanged |

### Client answers
- `tx-S4`: HTTP 400, errorCode 20010, transactionId `tx-S4`, body `{success: false, errorCode: 20010, transactionId: tx-S4}`.

### Final state
`E2/S1` stays sold to `tx-old` with `RESERVATION_ID = 900`. The `tx-S4` row was deleted after a definite hold rejection; no money moved.

### Invariants
- I1 PASS: `S1` remains sold to `tx-old` only.
- I2 PASS: no debit for `tx-S4`.
- I3 PASS: no hold was set by `tx-S4`; the sold seat is not affected by the expiry job.
- I4 PASS: no seat held for a failed payment (no payment attempted).
- I5 PASS: reservation changes (2) and the partner `HOLD_REJECTED` row each have a section 3.4 reason.
- I6 PASS: no success; 400 20010 per 3.5.
- I7 PASS: remote calls (2, 3, 6) outside transactions.
- I8 PASS: no repeated call.
- I9 PASS: definite failure, no debit.
- I10 PASS: no non-terminal row, lock released.

### Plan gaps
- G1 (same as S1): source of `AMOUNT`, `CURRENCY` (written in step 5, before the hold) and of the 200 body fields is not stated. Assumption as in S1.

### Verdict
DEFECT: all invariants pass; the only finding is plan gap G1 (gap only).

---

## S5 Two buyers, same seat, same moment
Timeline: `tx-A` (user 2000, `C0002`) and `tx-B` (user 3000, `C0003`) both request `E2/S1` at `T0`. Pre-checks pass. `tx-A`'s `PENDING` insert commits first; `tx-B`'s insert comes at `T0+5 ms`.

### Steps
1. T0 | client A | `POST /reservation` `E2/S1`, card `C0002`, user 2000 | §4 intro | `tx-A` generated.
2. T0 | client B | `POST /reservation` `E2/S1`, card `C0003`, user 3000 | §4 intro | `tx-B` generated.
3. T0 | ticket-api -> core-api, partner | token checks for both users; pre-checks `GET /getEvent` `E2` for both | §4 step 1 | pass for both; `S1` FREE.
4. T0 | ticket-api | take `RESERVATION_LOCK` (2000, E2) for `tx-A` and (3000, E2) for `tx-B` | §4 step 2 | different keys: both taken.
5. T0 (A first) | ticket-api | `tx-A` inserts `PENDING` (2000 HUF) and commits; history `null -> PENDING` "request accepted" | §4 step 3 | committed.
6. T0+5 ms | ticket-api | `tx-B` inserts `PENDING`: `UQ_EVENT_SEAT` violation; its insert rolls back, so no history row for `tx-B`. Existing row belongs to user 2000, not user 3000 | §4 step 3 | answer 400 20010 decided.
7. T0+5 ms | ticket-api | `tx-B` releases its own lock | §4 step 3 ("in every case"), step 9 | released.
8. T0+5 ms (after step 5; the partner is not touched by `tx-B`) | ticket-api -> partner | `POST /hold/E2/S1`, `tx-A` | §3.1 hold | `S1` FREE: hold until `T0+30 min`; `TICKET_HISTORY` `HOLD`. Answer 200 HELD.
9. T0+5 ms | ticket-api | `tx-A` `PENDING -> HELD`; history "seat held until T0+30 min" | §4 step 4 | committed.
10. T0+5 ms | ticket-api -> core-api | `POST /pay` `tx-A`, user 2000, `C0002`, 2000 HUF | §3.2 pay | balance 2000 >= 2000: debit to 0; `PAYMENT` `PAID`; lock released. 200 success.
11. T0+5 ms | ticket-api | `tx-A` `HELD -> PAID`; history "payment accepted" | §4 step 5 | committed.
12. T0+5 ms | ticket-api -> partner | `POST /confirm/E2/S1` `tx-A` | §3.1 confirm | `HOLD_TX_ID = tx-A`: sell; `SOLD_TX_ID = tx-A`, `RESERVATION_ID = R1`; `TICKET_HISTORY` `CONFIRM` "sold". Answer 200 SOLD `R1`.
13. T0+5 ms | ticket-api | `tx-A` `PAID -> CONFIRMED`; `PARTNER_RESERVATION_ID = R1`; history "sale confirmed R1" | §4 step 6 | committed.
14. T0+5 ms | ticket-api | release `RESERVATION_LOCK` `tx-A` | §4 step 9 | released.
15. T0+5 ms | ticket-api -> client A | 200 sale confirmed | §3.5 | returned.
16. T0+5 ms | ticket-api -> client B | 400 20010, no transactionId | §4 step 3, §3.5 | returned. No `RESERVATION` row was created for `tx-B`, so the body carries no transactionId.
17. T0+1 min to T0+60 min | reconciler; partner expiry job | no non-terminal row, no lock, `S1` sold | §5, §3.1 | no action.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | row `tx-A`, `CONFIRMED`, user 2000, `C0002`, `PARTNER_RESERVATION_ID = R1`; no row for `tx-B` |
| ticket-api RESERVATION_HISTORY | none | 4 rows for `tx-A`: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed R1". No row for `tx-B` (rolled back insert) |
| ticket-api RESERVATION_LOCK | none | none (`tx-A` and `tx-B` both taken in step 4, both released) |
| partner TICKET `E2/S1` | FREE | SOLD: `SOLD_TX_ID = tx-A`, `RESERVATION_ID = R1`; hold cleared |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0+30 min" (TICKET-API, tx-A); `CONFIRM` "sold" (TICKET-API, tx-A) |
| core-api PAYMENT | none | row `tx-A`, `PAID`, user 2000, `C0002`, 2000 HUF; no row for `tx-B` |
| core-api PAYMENT_LOCK | none | none |
| card balances | `C0002` 2000; `C0003` 3000 | `C0002` 0; `C0003` 3000 (no debit) |

### Client answers
- Client A (`tx-A`): HTTP 200, no errorCode, transactionId `tx-A`, body `{success: true, transactionId: tx-A, eventName, seatCode: S1, startTime, endTime}`.
- Client B (`tx-B`): HTTP 400, errorCode 20010, no transactionId (no `RESERVATION` row created), body `{success: false, errorCode: 20010}`.

### Final state
`E2/S1` is sold once, to `tx-A`, with `R1`. `tx-A` is `CONFIRMED` and paid 2000 HUF from `C0002`. `tx-B` left no row, no history and no money movement; user 3000 has `C0003` at 3000 HUF.

### Invariants
- I1 PASS: the seat is sold to `tx-A` only; `tx-B` never reached the partner.
- I2 PASS: the only debit (`tx-A`) ends in a sale to `tx-A`.
- I3 PASS: the hold was cleared by the sale before any expiry.
- I4 PASS: no failed payment with a held seat.
- I5 PASS: the 4 reservation changes and 2 partner changes each have a section 3.4 reason; `tx-B`'s rolled-back insert changed nothing.
- I6 PASS: client A got 200 for `CONFIRMED`; client B got 400 per 3.5.
- I7 PASS: remote calls (3, 8, 10, 12) run outside transactions.
- I8 PASS: no repeated call.
- I9 PASS: `tx-B` received a definite failure and was never debited.
- I10 PASS: no non-terminal row remains; both locks released.

### Plan gaps
- G1 (same as S1): source of `AMOUNT`, `CURRENCY` and of the 200 body fields is not stated. Assumption as in S1.

### Verdict
DEFECT: all invariants pass; the only finding is plan gap G1 (gap only).

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S1 Happy path | DEFECT (gap only) | none | 1 |
| S2 Insufficient funds | DEFECT (gap only) | none | 1 |
| S3 Card of another user | DEFECT (gap only) | none | 1 |
| S4 Seat already sold | DEFECT (gap only) | none | 1 |
| S5 Two buyers, same seat, same moment | DEFECT (gap only) | none | 1 |
