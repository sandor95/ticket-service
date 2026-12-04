# FEAT-01 validation round 4-b: scenarios S7 to S11

Simulated strictly by [plan.md](../plan.md) version 4, using the conventions of its section 7. Times are relative to `T0`, which is a full minute. The reconciler (`RECONCILER_INTERVAL` 60 s, `RECONCILER_MIN_AGE` 3 min strict) runs at every full minute. The partner expiry job runs at every full minute. Local steps and successful calls take zero time. A call that times out takes 30 s. Abbreviations: `tx-X` is the transaction id of the request in that scenario, `R-n` is a generated partner `RESERVATION_ID`.

Common initial state (scenarios.md): partner `E2/S1` FREE, price 2000 HUF. core-api card `C0002` balance 2000 HUF (user 2000). Tokens valid until `T0 + 90 min`. No rows in any store.

---

## S7 Payment request lost, arrives late

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, `E2/S1`, `C0002`). ticket-api, step 1: token valid at core-api (10050/10051 not raised). Pre-check: event `E2` starts at `T0 + 7 d` (not started), seat `S1` known, price 2000 HUF, currency HUF. Zero time.
2. T0, ticket-api, step 2: `RESERVATION_LOCK` (user 2000, `E2`) inserted with `tx-A`. Success.
3. T0, ticket-api, step 3: `RESERVATION` `tx-A` inserted `PENDING`, `UPDATED_AT = T0`. History `null -> PENDING` "request accepted".
4. T0, ticket-api, step 4 -> partner `POST /hold/event/E2/seat/S1` (`x-transaction-id: tx-A`). Partner rules: seat FREE, so set hold, `HOLD_EXPIRES_AT = T0 + 30 min`, history `HOLD` "held until T0+30min". Answer 200 `HELD`. ticket-api: status `PENDING -> HELD`, history "seat held until T0+30min", stores `HOLD_EXPIRES_AT`, `UPDATED_AT = T0`.
5. T0, ticket-api, step 5 -> core-api `POST /pay` (`tx-A`, 2000 HUF). The request does not reach core-api; ticket-api waits the 30 s read timeout (section 7). Result at `T0 + 30 s`: unknown outcome, so the row stays `HELD` (no write, `UPDATED_AT` still `T0`). Answer 202 `20999` with `transactionId`.
6. T0 + 30 s, ticket-api, step 9: release `RESERVATION_LOCK` `tx-A`.
7. T0 + 4 min, reconciler round (first round where the row is older than 3 min; rounds at T0+1..T0+3 see age <= 3 min, not strictly older). Increments `ATTEMPTS = 1`, `UPDATED_AT = T0 + 4 min`. Status `HELD`: `GET /pay/tx-A` -> core-api has no `PAYMENT` row and no lock: `NOT_FOUND`. Action "void": `POST /pay/tx-A/void` -> no row, no lock: store `PAYMENT` `VOIDED` (user, card, amount, currency null), answer 200 `VOIDED`. Reconciler: `HELD -> CANCELLING`, reason "payment voided", step 7.
8. T0 + 4 min, reconciler step 7: partner `POST /cancel/event/E2/seat/S1` with `{reason: "payment voided"}`, `tx-A`. Partner: `HOLD_TX_ID = tx-A`, clear hold, history `CANCEL` "payment voided" (caller `TICKET-API`). Answer 200 `FREE`. ticket-api: `CANCELLING -> CANCELLED` "seat released"; delete `RESERVATION` row in the same transaction. Lock: none left (released at step 6).
9. T0 + 4 min, reconciler: no `RESERVATION_LOCK` older than 3 min exists. Nothing further.
10. T0 + 6 min, core-api receives the delayed original `POST /pay` (`tx-A`, 2000 HUF). Token valid (`NOW() < T0 + 90 min`), parameters valid. A `PAYMENT` row with `tx-A` exists, `VOIDED`: answer 409 `10107`. No lock taken, no debit. The answer goes nowhere: ticket-api has already finished the request.
11. T0 + 6 min to T0 + 60 min: no further events. The partner expiry job finds no held seat (hold cleared at step 8). The reconciler finds no rows.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (`tx-A` row created at T0 and deleted at T0+4 min) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> CANCELLING` "payment voided" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4) |
| ticket-api RESERVATION_LOCK | none | none (`tx-A` lock released at T0+30 s) |
| partner TICKET S1 | FREE | FREE (HOLD_TX_ID and HOLD_EXPIRES_AT cleared at T0+4 min) |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0+30min" (T0, TICKET-API, tx-A); `CANCEL` "payment voided" (T0+4, TICKET-API, tx-A) |
| core-api PAYMENT tx-A | none | `VOIDED` at T0+4 min; the delayed `/pay` at T0+6 min is rejected with 409 10107 and changes nothing |
| core-api PAYMENT_LOCK | none | none |
| card C0002 | 2000 HUF | 2000 HUF |

### Client answers
- T0 + 30 s: HTTP 202, `errorCode` 20999, `transactionId` tx-A (main-api passes through; body `{success: false, errorCode: 20999, transactionId: tx-A}`).

### Final state
The reservation for `tx-A` is deleted and the seat is FREE. No money moved: the original `/pay` was voided by the reconciler before it arrived, and the late `/pay` was refused with 10107. Client was told "pending" and never learned the final outcome; no repeat is in this scenario.

### Invariants
- I1 PASS: no sale of `S1`.
- I2 PASS: no debit for `tx-A`; the late `/pay` was refused.
- I3 PASS: hold cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the hold of `tx-A` was released (cancel after void).
- I5 PASS: every status change (`PENDING`, `HELD`, `CANCELLING`, `CANCELLED`) and every partner hold/clear has a history row with the section 3.4 reason.
- I6 PASS: the client received 202 with `errorCode` 20999 and `transactionId`, the "outcome pending" answer of section 3.5.
- I7 PASS: each step is its own transaction; no transaction spans a remote call (by construction of the steps).
- I8 PASS: the late repeat of `/pay` with `tx-A` returned 409 10107 and did not debit.
- I9 PASS: the client answer is 202, not a definite failure; no money was debited anyway.
- I10 PASS: the row was deleted at T0+4 min; the lock was released at T0+30 s (within 3 min + one round).

### Plan gaps
none

### Verdict
CORRECT

---

## S8 ticket-api crash after hold

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, `E2/S1`, `C0002`). Token valid, pre-check passes (price 2000 HUF). Zero time.
2. T0, ticket-api step 2: `RESERVATION_LOCK` (user 2000, `E2`) with `tx-B`. Success.
3. T0, ticket-api step 3: `RESERVATION` `tx-B` `PENDING`, `UPDATED_AT = T0`. History `null -> PENDING` "request accepted".
4. T0, ticket-api step 4 -> partner `POST /hold/event/E2/seat/S1` (`tx-B`). Seat FREE, so hold set, `HOLD_EXPIRES_AT = T0 + 30 min`, history `HOLD` "held until T0+30min". Answer 200 `HELD`. ticket-api: `PENDING -> HELD` "seat held until T0+30min", stores `HOLD_EXPIRES_AT`, `UPDATED_AT = T0`.
5. T0, ticket-api crashes before step 5 (`/pay` is never sent). Its open client connection drops.
6. T0, main-api: no answer from ticket-api (connection closed by the crash). Plan 3.5 row 4: answer 202 `{success: false, errorCode: 20999}` without `transactionId`. (Assumed immediate: the closed connection is detected at once.)
7. T0 to T0 + 1 min: ticket-api down. The `RESERVATION_LOCK` (`tx-B`, `CREATED_AT = T0`) and the `HELD` row stay as they are. No other actor writes to them.
8. T0 + 1 min: ticket-api restarts. Reconciler (on the instance with `reconciler.enabled=true`) runs at T0+1: row age 1 min, not picked. Lock age 1 min, not deleted.
9. T0 + 2 min and T0 + 3 min: reconciler rounds; row age 2 min and 3 min. Not strictly older than 3 min: not picked. Lock not deleted.
10. T0 + 4 min, reconciler: row `HELD` picked (age 4 min). `ATTEMPTS = 1`, `UPDATED_AT = T0 + 4 min`. `GET /pay/tx-B`: `NOT_FOUND` (never sent). Action "void": `POST /pay/tx-B/void`: store `VOIDED`, answer 200. Reconciler: `HELD -> CANCELLING` "payment voided", step 7.
11. T0 + 4 min, reconciler step 7: partner `POST /cancel/.../seat/S1` `{reason: "payment voided"}` (`tx-B`). Hold cleared, history `CANCEL` "payment voided". Answer 200 `FREE`. ticket-api: `CANCELLING -> CANCELLED` "seat released", row deleted in the same transaction.
12. T0 + 4 min, reconciler: deletes `RESERVATION_LOCK` `tx-B` (age 4 min > 3 min, strict). Lock deleted.
13. T0 + 4 min to T0 + 60 min: no further events.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (`tx-B` created at T0, deleted at T0+4 min) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> CANCELLING` "payment voided" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4) |
| ticket-api RESERVATION_LOCK | none | none (`tx-B` lock created at T0, deleted at T0+4 min by the reconciler) |
| partner TICKET S1 | FREE | FREE (hold `tx-B` cleared at T0+4 min) |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0+30min" (T0, TICKET-API, tx-B); `CANCEL` "payment voided" (T0+4, TICKET-API, tx-B) |
| core-api PAYMENT tx-B | none | `VOIDED` (T0+4 min) |
| core-api PAYMENT_LOCK | none | none |
| card C0002 | 2000 HUF | 2000 HUF |

### Client answers
- T0: HTTP 202, `errorCode` 20999, no `transactionId` (main-api, no answer from ticket-api).

### Final state
The `tx-B` reservation is deleted, the seat is FREE, the lock is gone and no money moved. The crash left a `HELD` row that the reconciler settled 4 minutes after the crash, as a void and a cancel. The client got an answer without a `transactionId` and no repeat is simulated.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit; the void prevents any later debit.
- I3 PASS: hold cleared at T0+4 min, before expiry at T0+30 min.
- I4 PASS: hold of `tx-B` released (cancel after void).
- I5 PASS: all status changes and partner changes have history rows with section 3.4 reasons.
- I6 PASS: 202 `20999` without `transactionId` follows section 3.5 row 4.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no `/pay` was sent, so no repeat-debit risk.
- I9 PASS: the client answer is 202; no money debited.
- I10 PASS: row deleted and lock deleted at T0+4 min, which equals `RECONCILER_MIN_AGE` (3 min) plus one round.

### Plan gaps
none

### Verdict
CORRECT

---

## S9 ticket-api crash after payment

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, `E2/S1`, `C0002`). Token and pre-check pass. Zero time.
2. T0, ticket-api step 2: `RESERVATION_LOCK` (user 2000, `E2`) with `tx-C`.
3. T0, ticket-api step 3: `RESERVATION` `tx-C` `PENDING`, `UPDATED_AT = T0`. History `null -> PENDING` "request accepted".
4. T0, step 4 -> partner hold `tx-C`: seat FREE, hold set, `HOLD_EXPIRES_AT = T0 + 30 min`, history `HOLD`. Answer 200 `HELD`. ticket-api: `PENDING -> HELD` "seat held until T0+30min", `UPDATED_AT = T0`.
5. T0, step 5 -> core-api `POST /pay` (`tx-C`, 2000 HUF). Token valid, card `C0002` owned by user 2000, not expired, currency HUF, balance 2000 >= 2000. Core takes `PAYMENT_LOCK`, debits card (balance 0), stores `PAYMENT` `PAID`, releases the lock. Answer 200 success.
6. T0, ticket-api crashes on receiving the answer, before writing `PAID`. The row stays `HELD` (`UPDATED_AT = T0`). Lock `tx-C` remains (`CREATED_AT = T0`).
7. T0, main-api: no answer from ticket-api. 202 `20999` without `transactionId` (section 3.5 row 4; assumed immediate).
8. T0 to T0 + 1 min: ticket-api down.
9. T0 + 1 min, restart. Reconciler runs; row age 1 min, not picked.
10. T0 + 2 min, T0 + 3 min: row age 2 and 3 min, not picked. Lock age 2 and 3 min, not deleted.
11. T0 + 4 min, reconciler: row `HELD` picked. `ATTEMPTS = 1`, `UPDATED_AT = T0 + 4 min`. `GET /pay/tx-C`: `PAID`. Action: `HELD -> PAID` "payment found paid", then step 6.
12. T0 + 4 min, step 6 -> partner `POST /confirm/.../seat/S1` (`tx-C`). Partner: `HOLD_TX_ID = tx-C`, `HOLD_EXPIRES_AT = T0 + 30 min > NOW()`, so the hold is not past expiry. Rule: sell. Set `SOLD_TX_ID = tx-C`, `RESERVATION_ID = R-1`, clear hold, history `CONFIRM` "sold". Answer 200 `SOLD` with `reservationId` R-1. ticket-api: `PAID -> CONFIRMED` "sale confirmed R-1", stores `PARTNER_RESERVATION_ID = R-1`.
13. T0 + 4 min, reconciler: deletes `RESERVATION_LOCK` `tx-C` (age 4 min > 3 min). Deleted.
14. T0 + 4 min to T0 + 60 min: no further events. The partner expiry job finds no hold (seat sold).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION tx-C | none | `CONFIRMED`, `PARTNER_RESERVATION_ID = R-1`, kept (terminal, keeps seat key) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment found paid" (T0+4); `PAID -> CONFIRMED` "sale confirmed R-1" (T0+4) |
| ticket-api RESERVATION_LOCK | none | none (`tx-C` created at T0, deleted at T0+4 min) |
| partner TICKET S1 | FREE | SOLD to tx-C, `RESERVATION_ID = R-1`, `SOLD_TX_ID = tx-C`, hold cleared |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` "held until T0+30min" (T0, TICKET-API, tx-C); `CONFIRM` "sold" (T0+4, TICKET-API, tx-C) |
| core-api PAYMENT tx-C | none | `PAID` (T0, 2000 HUF, card C0002) |
| core-api PAYMENT_LOCK | none | none |
| card C0002 | 2000 HUF | 0 HUF |

### Client answers
- T0: HTTP 202, `errorCode` 20999, no `transactionId` (main-api, no answer from ticket-api). No repeat in this scenario.

### Final state
The reservation is `CONFIRMED` with `R-1` and the seat is SOLD to `tx-C`. The card was debited once (2000 HUF) and that debit ends in a sale (I2). The client got a pending answer without `transactionId` and was never told the success; it would learn it only by repeating (section 3.5).

### Invariants
- I1 PASS: the seat is sold only to `tx-C`.
- I2 PASS: the debit of `tx-C` ends in the sale to `tx-C`.
- I3 PASS: the seat is sold, so the hold clearing rule does not apply; the sale cleared the hold at T0+4 min.
- I4 PASS: no failed payment.
- I5 PASS: every status change and partner change has a history row with its section 3.4 reason.
- I6 PASS: the client got 202 without `transactionId` (allowed), no success claimed.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: `/pay` was sent once; the reconciler used `GET /pay` and confirm, both idempotent.
- I9 PASS: no definite failure answer for `tx-C`.
- I10 PASS: `CONFIRMED` (terminal) at T0+4 min; the lock was deleted at T0+4 min.

### Plan gaps
none

### Verdict
CORRECT

---

## S10 Partner down at confirm, seat resold

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, `E2/S1`, `C0002`). Token and pre-check pass. Zero time.
2. T0, step 2: `RESERVATION_LOCK` (user 2000, `E2`) with `tx-D`.
3. T0, step 3: `RESERVATION` `tx-D` `PENDING`. History `null -> PENDING` "request accepted". `UPDATED_AT = T0`.
4. T0, step 4 -> partner hold `tx-D`: seat FREE, hold set, `HOLD_EXPIRES_AT = T0 + 30 min`, history `HOLD`. Answer 200 `HELD`. ticket-api: `PENDING -> HELD` "seat held until T0+30min".
5. T0, step 5 -> core `/pay` (`tx-D`, 2000 HUF): success. Card `C0002` debited to 0, `PAYMENT` `tx-D` `PAID`. ticket-api: `HELD -> PAID` "payment accepted". `UPDATED_AT = T0`.
6. T0, step 6 -> partner `POST /confirm/.../seat/S1` (`tx-D`). The partner is unreachable for ticket-api at T0 (the outage covers T0 to T0+40 min). Assumed to take 30 s (see Plan gaps). Result at T0 + 30 s: unknown outcome. The row stays `PAID`; no write. Answer 202 `20999` with `transactionId`.
7. T0 + 30 s, step 9: release `RESERVATION_LOCK` `tx-D`.
8. T0 + 30 min, partner expiry job (partner is up; only ticket-api is cut off): `S1` has `SOLD_TX_ID` null and `HOLD_EXPIRES_AT = T0 + 30 min <= NOW()`. Clear the hold, history `EXPIRE` "hold expired at T0+30min" (caller `EXPIRY_JOB`). Seat FREE.
9. Reconciler attempts on the `PAID` row. The row is older than 3 min from `UPDATED_AT = T0` at T0+4 min. Each attempt: `ATTEMPTS` += 1 and `UPDATED_AT = NOW()`, then step 6 (partner confirm, unreachable, unknown, row stays `PAID`). Attempts at T0+4, T0+8, T0+12, T0+16, T0+20, T0+24, T0+28, T0+32, T0+36 min, all unknown. The next attempt is 4 min after the previous one because of the strict 3 min rule.
10. T0 + 35 min, OTHER-RESELLER (directly at the partner, not via ticket-api): `POST /hold/.../seat/S1` (`tx-other`). Seat FREE (cleared at T0+30 min), so hold set, `HOLD_EXPIRES_AT = T0 + 65 min`, history `HOLD` "held until T0+65min" (caller `OTHER-RESELLER`). Answer 200 `HELD`.
11. T0 + 35 min, OTHER-RESELLER: `POST /confirm/.../seat/S1` (`tx-other`). `HOLD_TX_ID = tx-other`, not past expiry, so sell. `SOLD_TX_ID = tx-other`, `RESERVATION_ID = R-other`, clear hold, history `CONFIRM` "sold". Answer 200 `SOLD`.
12. T0 + 36 min, reconciler attempt on `tx-D` (outage still active): unknown, row stays `PAID`, `ATTEMPTS` += 1, `UPDATED_AT = T0 + 36 min`.
13. T0 + 40 min, reconciler attempt on `tx-D`. The outage excludes T0+40 min, so the call succeeds. Step 6 -> partner `POST /confirm/.../seat/S1` (`tx-D`). Partner: `SOLD_TX_ID = tx-other` is not `tx-D`: sold to another transaction, so 90010. History `CONFIRM_REJECTED` "seat sold to another transaction" (caller `TICKET-API`, `tx-D`). Answer 422 `{success: false, errorCode: 90010}`. Definite rejection (section 3.3). ticket-api: `PAID -> REFUND_PENDING` "confirm rejected 90010", then step 8.
14. T0 + 40 min, step 8 -> core `POST /pay/tx-D/refund`. Status `PAID`: credit card `C0002` by 2000, status `REFUNDED`. Answer 200. ticket-api: delete `RESERVATION` `tx-D` in the same transaction as the history row `REFUND_PENDING -> REFUNDED` "payment refunded".
15. T0 + 40 min to T0 + 60 min: no further events. The row is gone. No lock.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION tx-D | none | `PAID` (T0) with unknown confirm; `REFUND_PENDING` (T0+40); deleted (T0+40) |
| ticket-api RESERVATION_HISTORY | none | 5 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> REFUND_PENDING` "confirm rejected 90010" (T0+40); `REFUND_PENDING -> REFUNDED` "payment refunded" (T0+40) |
| ticket-api RESERVATION_LOCK | none | none (`tx-D` released at T0+30 s) |
| partner TICKET S1 | FREE | `HELD` by `tx-D` (T0), `FREE` (T0+30 min, EXPIRE), `HELD` by `tx-other` (T0+35), `SOLD` to `tx-other` with `R-other` (T0+35); unchanged afterwards |
| partner TICKET_HISTORY | none | 5 rows: `HOLD` "held until T0+30min" (T0, TICKET-API, tx-D); `EXPIRE` "hold expired at T0+30min" (T0+30, EXPIRY_JOB, tx-D); `HOLD` "held until T0+65min" (T0+35, OTHER-RESELLER, tx-other); `CONFIRM` "sold" (T0+35, OTHER-RESELLER, tx-other); `CONFIRM_REJECTED` "seat sold to another transaction" (T0+40, TICKET-API, tx-D) |
| core-api PAYMENT tx-D | none | `PAID` (T0) then `REFUNDED` (T0+40) |
| core-api PAYMENT_LOCK | none | none |
| card C0002 | 2000 HUF | 0 HUF (T0) then 2000 HUF (T0+40) |

### Client answers
- T0 + 30 s: HTTP 202, `errorCode` 20999, `transactionId` tx-D. No repeat in this scenario.

### Final state
The seat is SOLD to `tx-other` (`R-other`) through OTHER-RESELLER. The `tx-D` purchase was refunded in full at T0+40 min after the partner rejected its confirm with 90010, and its reservation row is deleted. Card `C0002` is back to 2000 HUF. The client never learned the final result, only the pending 202.

### Invariants
- I1 PASS: the seat is sold only to `tx-other`.
- I2 PASS: the 2000 HUF debited for `tx-D` ends in a refund at T0+40 min.
- I3 PASS: the `tx-D` hold was cleared by the expiry job at exactly its expiry (T0+30 min), within the 60 s bound.
- I4 PASS: no payment failed for `tx-D`; nothing to release beyond the expiry.
- I5 PASS: every status change and partner change has a history row with its section 3.4 reason.
- I6 PASS: the client got 202 with `transactionId` (section 3.5), no success claimed.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: confirm and refund were each repeated only in their own idempotent form; the sale happened once.
- I9 PASS: the partner's definite 90010 at T0+40 min was followed by a refund.
- I10 PASS: the row reached a terminal state (deleted) at T0+40 min, after the outage ended, with the services reachable; no lock outlives the bound.

### Plan gaps
- The duration of a call to an unreachable partner is not fixed. Section 1 gives a connect timeout of 10 s, while section 7 says "a call that times out takes 30 s" and section 3.3 classifies a connection error as unknown without a duration. Assumed: the unreachable confirm takes 30 s, so the client's 202 is at T0 + 30 s (not T0). No invariant or state depends on it, only the time of the client answer.

### Verdict
DEFECT (plan gap only: unreachable-call duration; all invariants PASS)

---

## S11 Partner down at confirm, seat still free

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation` (user 2000, `E2/S1`, `C0002`). Same as S10 up to step 5.
2. T0, steps 2 to 5 as in S10: lock `tx-E`, row `PENDING`, partner hold OK (`HOLD_EXPIRES_AT = T0 + 30 min`), `/pay` success (card `C0002` to 0, `PAYMENT` `PAID`). Row `HELD -> PAID` "payment accepted".
3. T0, step 6 -> partner confirm `tx-E`: unreachable for ticket-api (outage T0 to T0+40 min). Taken as 30 s (see Plan gaps). Unknown. Row stays `PAID`. Answer 202 `20999` with `transactionId` tx-E at T0 + 30 s.
4. T0 + 30 s, step 9: release `RESERVATION_LOCK` `tx-E`.
5. T0 + 30 min, partner expiry job: `S1` hold of `tx-E` has `HOLD_EXPIRES_AT <= NOW()`, `SOLD_TX_ID` null. Clear hold, history `EXPIRE` "hold expired at T0+30min" (EXPIRY_JOB). Seat FREE.
6. Reconciler attempts on the `PAID` row, every 4 min because of the strict 3 min age rule: T0+4, T0+8, ..., T0+36. Each: `ATTEMPTS` += 1, `UPDATED_AT = NOW()`, step 6, partner unreachable, unknown, row stays `PAID`.
7. T0 + 40 min, reconciler attempt. The outage excludes T0+40 min, so the call succeeds. Step 6 -> partner `POST /confirm/.../seat/S1` (`tx-E`). Partner: seat FREE (no hold, no sale). Rule for FREE: sell. `SOLD_TX_ID = tx-E`, `RESERVATION_ID = R-E`, history `CONFIRM` "sold from free seat". Answer 200 `SOLD` with `reservationId` R-E. ticket-api: `PAID -> CONFIRMED` "sale confirmed R-E", stores `PARTNER_RESERVATION_ID = R-E`.
8. T0 + 40 min, reconciler: deletes `RESERVATION_LOCK` (none left).
9. T0 + 40 min to T0 + 60 min: no further events. The seat stays SOLD to `tx-E`.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION tx-E | none | `PAID` (T0), `CONFIRMED` with `PARTNER_RESERVATION_ID = R-E` (T0+40), kept (terminal) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> CONFIRMED` "sale confirmed R-E" (T0+40) |
| ticket-api RESERVATION_LOCK | none | none (`tx-E` released at T0+30 s) |
| partner TICKET S1 | FREE | `HELD` by `tx-E` (T0), `FREE` (T0+30 min), `SOLD` to `tx-E` with `R-E` (T0+40); hold columns cleared |
| partner TICKET_HISTORY | none | 3 rows: `HOLD` "held until T0+30min" (T0, TICKET-API, tx-E); `EXPIRE` "hold expired at T0+30min" (T0+30, EXPIRY_JOB, tx-E); `CONFIRM` "sold from free seat" (T0+40, TICKET-API, tx-E) |
| core-api PAYMENT tx-E | none | `PAID` (T0) |
| core-api PAYMENT_LOCK | none | none |
| card C0002 | 2000 HUF | 0 HUF |

### Client answers
- T0 + 30 s: HTTP 202, `errorCode` 20999, `transactionId` tx-E. No repeat in this scenario.

### Final state
The reservation `tx-E` is CONFIRMED with `R-E`: the seat is SOLD to `tx-E` at T0+40 min, after the expiry job had freed it at T0+30 min. The 2000 HUF debit ends in that sale. The client got only the pending 202 and would learn the success by a repeat.

### Invariants
- I1 PASS: the seat is sold only to `tx-E`.
- I2 PASS: the debit of `tx-E` ends in the sale to `tx-E`.
- I3 PASS: the hold of `tx-E` was cleared by the expiry job at T0+30 min, exactly at its expiry.
- I4 PASS: no payment failed.
- I5 PASS: every status and partner change has a history row with its section 3.4 reason ("sold from free seat" for the confirm of a FREE seat).
- I6 PASS: 202 with `transactionId` per section 3.5; no success claimed.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the sale happened once; the failed confirm attempts changed nothing.
- I9 PASS: no definite failure answer for `tx-E`.
- I10 PASS: row CONFIRMED at T0+40 min with services reachable; lock released at T0+30 s.

### Plan gaps
- Same as S10: the duration of a call to an unreachable partner. Assumed 30 s, so the client's 202 is at T0 + 30 s. No invariant or state depends on it.

### Verdict
DEFECT (plan gap only: unreachable-call duration; all invariants PASS)

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S7 Payment request lost, arrives late | CORRECT | none | 0 |
| S8 ticket-api crash after hold | CORRECT | none | 0 |
| S9 ticket-api crash after payment | CORRECT | none | 0 |
| S10 Partner down at confirm, seat resold | DEFECT (plan gap only) | none | 1 |
| S11 Partner down at confirm, seat still free | DEFECT (plan gap only) | none | 1 |
