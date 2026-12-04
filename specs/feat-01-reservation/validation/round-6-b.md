# FEAT-01 validation, round 6-b (S6 to S10)

Simulated strictly by [plan.md](../plan.md) version 6 and the scenarios in [scenarios.md](../scenarios.md). `T0` is the scenario start. `TX` is the transaction id that ticket-api generates for the request. `RID` is the partner's generated `RESERVATION_ID`. Steps 1 to 4 of the request flow are the same in S6 to S10 and are written out once per scenario so each scenario reads on its own.

## S6 Payment answer lost, payment done

### Steps
1. T0 | client, main-api, ticket-api pod | `POST /reservation` (user 2000, E2/S1, C0002) | 4 step 1 | Token check at core-api `POST /token/validate/2000`: SUCCESS. Pre-check `GET /getEvents` and `GET /getEvent/E2`: title, start T0+7d, S1 price 2000 HUF, `reserved` false. Event not started, seat exists. Passes.
2. T0 | ticket-api pod | take `RESERVATION_LOCK` (2000, E2) owner `TX` | 4 step 2 | Taken.
3. T0 | ticket-api pod | insert `RESERVATION` `PENDING` (amount 2000, HUF, event data), history `null -> PENDING` "request accepted" | 4 step 3 | Inserted, `UPDATED_AT = T0`.
4. T0 | ticket-api pod, partner pod | `POST /hold/event/E2/seat/S1` (`TX`, caller TICKET-API) | 3.1, 4 step 4 | S1 FREE: hold set, `HOLD_EXPIRES_AT = T0+30 min`, `TICKET_HISTORY` HOLD. 200 `HELD`. Row `PENDING -> HELD` "seat held until T0+30 min", `HOLD_EXPIRES_AT` stored.
5. T0 | ticket-api pod, core-api | `POST /pay` (`TX`, 2000 HUF, C0002) | 3.2, 4 step 5 | Lock `TX` taken (expires T0+60 s). Checks pass, balance 2000 debited to 0, `PAYMENT` `PAID` stored, lock released. Core-api answers 200, the answer is lost.
6. T0 | ticket-api pod | read timeout on `/pay` (core-api reached, no answer) | 7 (30 s read timeout), 3.3 | Fails at T0+30 s, unknown outcome. Step 5 unknown: row stays `HELD`, answer 202 20999 `TX`. Step 9: `RESERVATION_LOCK` released.
7. T0 | main-api | passes ticket-api's answer on | 3.5 | 202 to client at T0+30 s.
8. T0+1 to T0+3 min | reconciler pod | rounds run, job lock taken | 5 | Row `UPDATED_AT = T0`, age 1 to 3 min, not strictly older than 3 min: no row selected.
9. T0+4 min | reconciler pod | round selects the row, `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0+4 min` | 5 | Status `HELD`: `GET /pay/TX` gives `PAID`. Row `HELD -> PAID` "payment found paid". `RECONCILIATION` entry.
10. T0+4 min | reconciler pod, partner pod | step 6, `POST /confirm` (`TX`) | 5 `PAID`, 3.1, 4 step 6 | Hold by `TX`, not past expiry: sold, `RID` generated, `TICKET_HISTORY` CONFIRM "sold". 200 `SOLD`. Row `PAID -> CONFIRMED` "sale confirmed RID", `PARTNER_RESERVATION_ID` stored. `RECONCILIATION` entry.
11. T0+5 to T0+60 min | reconciler pod, partner expiry job | nothing to do | 5, 3.1 | No non-terminal row. Partner S1 is sold, the expiry job skips it.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | `TX` `CONFIRMED`, `PARTNER_RESERVATION_ID = RID`, `ATTEMPTS = 1`, `UPDATED_AT = T0+4 min`; row kept (terminal success) |
| ticket-api RESERVATION_HISTORY | none | added: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment found paid" (T0+4 min); `PAID -> CONFIRMED` "sale confirmed RID" (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | taken T0, released T0+30 s (step 9) |
| partner TICKET S1 | FREE | T0: HELD (`HOLD_TX_ID = TX`, `HOLD_EXPIRES_AT = T0+30 min`); T0+4 min: SOLD (`SOLD_TX_ID = TX`, `RESERVATION_ID = RID`, hold cleared) |
| partner TICKET_HISTORY | none | added: HOLD "held until T0+30 min" (TICKET-API, T0); CONFIRM "sold" (TICKET-API, T0+4 min) |
| core-api PAYMENT | none | `TX` `PAID`, 2000 HUF, user 2000, C0002, at T0 |
| core-api PAYMENT_LOCK | none | taken T0 (`EXPIRES_AT = T0+60 s`), released T0 after success. No lock left |
| card balance C0002 | 2000 HUF | 0 HUF |
| job locks | none | reconciler lock taken and released each round from T0+1 min; one instance; no lock held after its round |
| journal RECONCILIATION | none | 2 entries at T0+4 min (`HELD -> PAID`, `PAID -> CONFIRMED`) |
| journal ERROR | none | none |

### Client answers
- T0+30 s, `POST /reservation`: HTTP 202, errorCode 20999, transactionId `TX`, body `{success: false, errorCode: 20999, transactionId: TX}`.

### Final state
The seat S1 is sold to `TX` (RID), the reservation row is `CONFIRMED` and kept, the 2000 HUF is debited once, and no lock remains. The client was told "pending" and never repeated the request in this scenario, so it learned nothing more.

### Invariants
- I1 PASS: S1 sold only to `TX`.
- I2 PASS: the debit of `TX` ends in a sale of S1 to `TX` at T0+4 min.
- I3 PASS: the hold was cleared by the sale before its expiry (T0+30 min).
- I4 PASS: no definite payment failure in this scenario.
- I5 PASS: every status change has a history row with a section 3.4 reason; partner HOLD and CONFIRM rows carry their reasons.
- I6 PASS: the client got 202 with `transactionId`, the outcome was pending, and no success was sent before `CONFIRMED`.
- I7 PASS: every write is in its own transaction; no transaction spans a remote call.
- I8 PASS: no call was repeated with the same transaction id, so no double debit or sale.
- I9 PASS: the client answer is 202, not a definite failure; the money ends in a sale.
- I10 PASS: the row reached `CONFIRMED` at T0+4 min; the lock was released at T0+30 s.
- I11 PASS: the payment lock was taken and released at T0; it never blocked the card.
- I12 PASS: one reconciler instance, each row write conditional on `VERSION`.

### Plan gaps
none

### Verdict
CORRECT

## S7 Payment request lost, arrives late

### Steps
1. T0 | client, main-api, ticket-api pod | `POST /reservation` (user 2000, E2/S1, C0002) | 4 step 1 | Token OK, pre-check OK (as S6 step 1).
2. T0 | ticket-api pod | take `RESERVATION_LOCK` (2000, E2) owner `TX` | 4 step 2 | Taken.
3. T0 | ticket-api pod | insert `PENDING`, history `null -> PENDING` | 4 step 3 | Inserted.
4. T0 | ticket-api pod, partner pod | hold S1 (`TX`) | 3.1, 4 step 4 | 200 `HELD`, `HOLD_EXPIRES_AT = T0+30 min`. Row `PENDING -> HELD`.
5. T0 | ticket-api pod, core-api | `POST /pay` (`TX`) | 3.3, 4 step 5 | The request never reaches core-api. Section 7 covers a call that does not reach its service as unreachable, so the timeout is the 10 s connect timeout (the outcome is the same with a 30 s read timeout). Unknown outcome.
6. T0+10 s | ticket-api pod | step 5 unknown | 4 step 5 | Row stays `HELD`, answer 202 20999 `TX`. Step 9: `RESERVATION_LOCK` released. No PAYMENT_LOCK was ever taken.
7. T0+10 s | main-api | passes the answer on | 3.5 | 202 to client.
8. T0+1 to T0+3 min | reconciler pod | rounds run | 5 | Row `UPDATED_AT = T0`, not strictly older than 3 min at T0+3 min: skipped.
9. T0+4 min | reconciler pod | round selects the row, `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0+4 min` | 5 | Status `HELD`: `GET /pay/TX` at core-api: no PAYMENT row, no active lock, so `NOT_FOUND`. Void rule applies: `POST /pay/TX/void`: no row and no active lock, so store `VOIDED` (user, card, amount, currency null) and answer 200. Row `HELD -> CANCELLING` "payment voided". `RECONCILIATION` entry.
10. T0+4 min | reconciler pod, partner pod | step 7, `POST /cancel` with reason "payment voided" (`TX`) | 3.1, 5, 4 step 7 | `HOLD_TX_ID = TX`: hold cleared, `TICKET_HISTORY` CANCEL "payment voided". 200 `FREE`. Row deleted in the same transaction as `RESERVATION_HISTORY` `CANCELLING -> CANCELLED` "seat released". `RECONCILIATION` entry.
11. T0+4 min | reconciler pod | lock sweep | 5 | No `RESERVATION_LOCK` left (released at T0+10 s).
12. T0+6 min | core-api | delayed original `POST /pay` (`TX`) arrives | 3.2 | A `PAYMENT` row `TX` with status `VOIDED` exists: stored outcome 409 10107. No lock taken, no debit. ticket-api no longer waits for this answer.
13. T0+5 to T0+60 min | reconciler, partner expiry job | nothing to do | 5, 3.1 | No non-terminal row. S1 is FREE, no hold to expire.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (deleted at T0+4 min as a terminal failure) |
| ticket-api RESERVATION_HISTORY | none | added: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> CANCELLING` "payment voided" (T0+4 min); `CANCELLING -> CANCELLED` "seat released" (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | taken T0, released T0+10 s |
| partner TICKET S1 | FREE | T0: HELD by `TX` (expires T0+30 min); T0+4 min: FREE again (hold cleared) |
| partner TICKET_HISTORY | none | added: HOLD "held until T0+30 min" (TICKET-API, T0); CANCEL "payment voided" (TICKET-API, T0+4 min) |
| core-api PAYMENT | none | `TX` `VOIDED` at T0+4 min (user, card, amount, currency null); unchanged by the late request at T0+6 min (409 10107) |
| core-api PAYMENT_LOCK | none | none taken at any time (the request never reached core-api; the late request was answered from the stored VOIDED row) |
| card balance C0002 | 2000 HUF | 2000 HUF |
| job locks | none | reconciler lock taken and released each round from T0+1 min |
| journal RECONCILIATION | none | 2 entries at T0+4 min (`HELD -> CANCELLING`, `CANCELLING -> CANCELLED`) |
| journal ERROR | none | none |

### Client answers
- T0+10 s, `POST /reservation`: HTTP 202, errorCode 20999, transactionId `TX`, body `{success: false, errorCode: 20999, transactionId: TX}`.

### Final state
The payment `TX` is `VOIDED` and nothing was debited, the seat S1 is FREE again, and the reservation row is deleted with its final history row. The late `/pay` at T0+6 min was refused with 409 10107 and charged nothing. The client only ever received the 202.

### Invariants
- I1 PASS: S1 was never sold.
- I2 PASS: no money debited for `TX`; no sale needed.
- I3 PASS: the hold was cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the seat held for `TX` was released (cancel) after the payment was voided.
- I5 PASS: every status change and every partner ticket change has a history row with a section 3.4 reason.
- I6 PASS: client got 202 with `transactionId`, no success.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the late `/pay` with the same `TX` did not debit (stored VOIDED answer).
- I9 PASS: no definite failure answer, no debit.
- I10 PASS: the row was deleted at T0+4 min and the lock at T0+10 s, well within MIN_AGE plus one round.
- I11 PASS: no payment lock was ever taken.
- I12 PASS: single reconciler instance; conditional writes.

### Plan gaps
none

### Verdict
CORRECT

## S8 ticket-api crash after hold

### Steps
1. T0 | client, main-api, ticket-api pod | `POST /reservation` (user 2000, E2/S1, C0002) | 4 step 1 | Token OK, pre-check OK.
2. T0 | ticket-api pod | take `RESERVATION_LOCK` (2000, E2) owner `TX` | 4 step 2 | Taken.
3. T0 | ticket-api pod | insert `PENDING`, history `null -> PENDING` | 4 step 3 | Inserted.
4. T0 | ticket-api pod, partner pod | hold S1 (`TX`) | 3.1, 4 step 4 | 200 `HELD`, `HOLD_EXPIRES_AT = T0+30 min`. Row `PENDING -> HELD` "seat held until T0+30 min".
5. T0 | ticket-api pod | crash after the hold answer, before step 5 | 4 | Row stays `HELD`, `UPDATED_AT = T0`. `RESERVATION_LOCK` `TX` stays, because step 9 cannot run.
6. T0 | main-api | connection error to ticket-api | 3.5 row 4 | Answers 202 `{success: false, errorCode: 20999}` without `transactionId`.
7. T0+1 min | ticket-api (restarted pod) | restart; reconciler runs from the round at T0+1 min | 1, 5 | Row age 1 min: skipped. Lock age 1 min: not swept.
8. T0+2 and T0+3 min | reconciler pod | rounds run | 5 | Row age 2 and 3 min (3 is not strictly older): skipped.
9. T0+4 min | reconciler pod | round selects the row, `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0+4 min` | 5 | Status `HELD`: `GET /pay/TX` gives `NOT_FOUND` (no row, no lock). Void: `POST /pay/TX/void` stores `VOIDED`, answers 200. Row `HELD -> CANCELLING` "payment voided". `RECONCILIATION` entry.
10. T0+4 min | reconciler pod, partner pod | step 7, `POST /cancel` reason "payment voided" | 3.1, 4 step 7 | Hold cleared, `TICKET_HISTORY` CANCEL "payment voided". 200 `FREE`. Row deleted with `CANCELLING -> CANCELLED` "seat released". `RECONCILIATION` entry.
11. T0+4 min | reconciler pod | lock sweep | 5 | `RESERVATION_LOCK` `TX` (created T0, age 4 min, strictly older than 3 min) deleted.
12. T0+5 to T0+60 min | reconciler, partner expiry job | nothing to do | 5, 3.1 | No non-terminal row, S1 FREE.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (deleted at T0+4 min) |
| ticket-api RESERVATION_HISTORY | none | added: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> CANCELLING` "payment voided" (T0+4 min); `CANCELLING -> CANCELLED` "seat released" (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | taken T0; left by the crash; deleted by the reconciler at T0+4 min |
| partner TICKET S1 | FREE | T0: HELD by `TX` (expires T0+30 min); T0+4 min: FREE |
| partner TICKET_HISTORY | none | added: HOLD "held until T0+30 min" (TICKET-API, T0); CANCEL "payment voided" (TICKET-API, T0+4 min) |
| core-api PAYMENT | none | `TX` `VOIDED` at T0+4 min |
| core-api PAYMENT_LOCK | none | none (`/pay` was never called) |
| card balance C0002 | 2000 HUF | 2000 HUF |
| job locks | none | reconciler lock taken and released each round from T0+1 min |
| journal RECONCILIATION | none | 2 entries at T0+4 min |
| journal ERROR | none | none |

### Client answers
- T0, `POST /reservation`: HTTP 202, errorCode 20999, no transactionId, body `{success: false, errorCode: 20999}` (from main-api).

### Final state
The seat S1 is FREE, the payment `TX` is `VOIDED`, nothing was debited, the reservation row and the crashed request's lock are both gone. The client got a 202 without a transactionId and no repeat happened, so it did not learn the outcome.

### Invariants
- I1 PASS: S1 was never sold.
- I2 PASS: nothing debited, nothing to settle.
- I3 PASS: hold cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the seat held for `TX` was released; the payment was voided, not definitively failed (no definite failure).
- I5 PASS: all status and partner changes have reasons.
- I6 PASS: 202 pending, no success.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated call with `TX` in this scenario.
- I9 PASS: client answer is 202; no debit.
- I10 PASS: row and lock gone at T0+4 min (MIN_AGE 3 min plus one round).
- I11 PASS: no payment lock.
- I12 PASS: single reconciler instance; conditional writes.

### Plan gaps
none

### Verdict
CORRECT

## S9 ticket-api crash after payment

### Steps
1. T0 | client, main-api, ticket-api pod | `POST /reservation` (user 2000, E2/S1, C0002) | 4 step 1 | Token OK, pre-check OK.
2. T0 | ticket-api pod | take `RESERVATION_LOCK` (2000, E2) owner `TX` | 4 step 2 | Taken.
3. T0 | ticket-api pod | insert `PENDING`, history `null -> PENDING` | 4 step 3 | Inserted.
4. T0 | ticket-api pod, partner pod | hold S1 (`TX`) | 3.1, 4 step 4 | 200 `HELD`, `HOLD_EXPIRES_AT = T0+30 min`. Row `PENDING -> HELD`.
5. T0 | ticket-api pod, core-api | `POST /pay` (`TX`) | 3.2, 4 step 5 | Lock `TX` taken (expires T0+60 s), 2000 debited to 0, `PAID` stored, lock released. Core-api answers 200 success.
6. T0 | ticket-api pod | crash before writing `PAID` | 4 step 5 | Row stays `HELD`. The `RESERVATION_LOCK` `TX` stays. The success answer is lost with the process.
7. T0 | main-api | connection error to ticket-api | 3.5 row 4 | 202 `{success: false, errorCode: 20999}` without transactionId.
8. T0+1 min | ticket-api (restarted pod) | restart | 1 | Reconciler runs from the round at T0+1 min.
9. T0+1 to T0+3 min | reconciler pod | rounds run | 5 | Row age 1 to 3 min: skipped.
10. T0+4 min | reconciler pod | round selects the row, `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0+4 min` | 5 | Status `HELD`: `GET /pay/TX` gives `PAID`. Row `HELD -> PAID` "payment found paid". `RECONCILIATION` entry.
11. T0+4 min | reconciler pod, partner pod | step 6, `POST /confirm` (`TX`) | 3.1, 4 step 6 | Hold by `TX`, not past expiry: sold, `RID`, `TICKET_HISTORY` CONFIRM "sold". 200 `SOLD`. Row `PAID -> CONFIRMED` "sale confirmed RID". `RECONCILIATION` entry.
12. T0+4 min | reconciler pod | lock sweep | 5 | `RESERVATION_LOCK` `TX` (age 4 min) deleted.
13. T0+5 to T0+60 min | reconciler, partner expiry job | nothing to do | 5 | No non-terminal row. S1 sold.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | `TX` `CONFIRMED`, `PARTNER_RESERVATION_ID = RID`, `ATTEMPTS = 1`, `UPDATED_AT = T0+4 min`; kept |
| ticket-api RESERVATION_HISTORY | none | added: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment found paid" (T0+4 min); `PAID -> CONFIRMED` "sale confirmed RID" (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | taken T0; left by the crash; deleted at T0+4 min |
| partner TICKET S1 | FREE | T0: HELD by `TX`; T0+4 min: SOLD to `TX` (`RESERVATION_ID = RID`, hold cleared) |
| partner TICKET_HISTORY | none | added: HOLD "held until T0+30 min" (TICKET-API, T0); CONFIRM "sold" (TICKET-API, T0+4 min) |
| core-api PAYMENT | none | `TX` `PAID`, 2000 HUF, at T0 |
| core-api PAYMENT_LOCK | none | taken T0, released T0 (success) |
| card balance C0002 | 2000 HUF | 0 HUF |
| job locks | none | reconciler lock taken and released each round from T0+1 min |
| journal RECONCILIATION | none | 2 entries at T0+4 min (`HELD -> PAID`, `PAID -> CONFIRMED`) |
| journal ERROR | none | none |

### Client answers
- T0, `POST /reservation`: HTTP 202, errorCode 20999, no transactionId, body `{success: false, errorCode: 20999}` (from main-api).

### Final state
The seat S1 is sold to `TX` (RID), the reservation is `CONFIRMED` and kept, 2000 HUF is debited once, and the crashed request's lock is swept. The client got only the transactionless 202 and never repeated, so it does not know the purchase succeeded.

### Invariants
- I1 PASS: S1 sold only to `TX`.
- I2 PASS: the debit of `TX` ends in the sale to `TX` at T0+4 min.
- I3 PASS: the hold was cleared by the sale before its expiry.
- I4 PASS: no definite payment failure.
- I5 PASS: every status change and partner change has a reason-bearing history row.
- I6 PASS: client got 202, no success before `CONFIRMED`.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the reconciler's `GET /pay` and `confirm` did not debit or sell twice.
- I9 PASS: no definite failure answer; the money ends in a sale.
- I10 PASS: settled at T0+4 min; lock swept at T0+4 min.
- I11 PASS: payment lock released at T0 after success.
- I12 PASS: single reconciler instance; conditional writes.

### Plan gaps
none

### Verdict
CORRECT

## S10 Partner down at confirm, seat resold

### Steps
1. T0 | client, main-api, ticket-api pod | `POST /reservation` (user 2000, E2/S1, C0002) | 4 step 1 | Token OK, pre-check OK (partner reachable).
2. T0 | ticket-api pod | take `RESERVATION_LOCK` (2000, E2) owner `TX` | 4 step 2 | Taken.
3. T0 | ticket-api pod | insert `PENDING`, history `null -> PENDING` | 4 step 3 | Inserted.
4. T0 | ticket-api pod, partner pod | hold S1 (`TX`) | 3.1, 4 step 4 | Partner reachable at T0: 200 `HELD`, `HOLD_EXPIRES_AT = T0+30 min`. Row `PENDING -> HELD`.
5. T0 | ticket-api pod, core-api | `POST /pay` (`TX`) | 3.2, 4 step 5 | Lock `TX` taken (expires T0+60 s), 2000 debited to 0, `PAID` stored, lock released. 200 success. Row `HELD -> PAID` "payment accepted" (a request, so no RECONCILIATION entry).
6. T0 | ticket-api pod, partner | step 6, `POST /confirm` (`TX`) | 7 (connect timeout), 3.3, 4 step 6 | The outage for ticket-api starts with this call: unreachable. 10 s connect timeout at T0+10 s, unknown outcome. Row stays `PAID`, answer 202 20999 `TX`. Step 9: `RESERVATION_LOCK` released at T0+10 s.
7. T0+1 to T0+3 min | reconciler pod | rounds run | 5 | Row `UPDATED_AT = T0`, not strictly older than 3 min: skipped.
8. T0+4 min | reconciler pod | attempt 1, `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0+4 min` | 5 | Status `PAID`: step 6, confirm unreachable, 10 s, unknown. Row stays `PAID`. No status change, so no journal entry.
9. T0+8, +12, +16, +20, +24, +28 min | reconciler pod | attempts 2 to 7 | 5 | Each round selects the row (age 4 min since the previous attempt's write), `ATTEMPTS` increments, confirm unreachable (10 s connect), unknown. Row stays `PAID`.
10. T0+30 min | partner expiry job | runs at full minute; job lock taken | 3.1, 7 | S1 `HOLD_TX_ID = TX`, `HOLD_EXPIRES_AT = T0+30 min <= NOW()`, `SOLD_TX_ID` null: hold cleared, `TICKET_HISTORY` EXPIRE "hold expired at T0+30 min" (CALLER EXPIRY_JOB). S1 FREE. The job runs on the partner's own database and is not affected by the ticket-api outage.
11. T0+32 min | reconciler pod | attempt 8 | 5 | Confirm unreachable (outage still in force), unknown. `ATTEMPTS = 8`.
12. T0+35 min | OTHER-RESELLER (partner pod) | `POST /hold/event/E2/seat/S1` (`tx-other`) | 3.1 | S1 FREE: hold set, `HOLD_EXPIRES_AT = T0+65 min`, `TICKET_HISTORY` HOLD "held until T0+65 min" (OTHER-RESELLER). 200 `HELD`.
13. T0+35 min | OTHER-RESELLER (partner pod) | `POST /confirm/event/E2/seat/S1` (`tx-other`) | 3.1 | Hold by `tx-other`, not past expiry: sold, `RID-OTHER`, `TICKET_HISTORY` CONFIRM "sold". 200 `SOLD`. Partner outage does not apply to OTHER-RESELLER.
14. T0+36 min | reconciler pod | attempt 9 | 5 | Confirm unreachable (T0+36 is before T0+40), unknown. `ATTEMPTS = 9`.
15. T0+40 min | reconciler pod | attempt 10, row age 4 min since T0+36 | 5 | The partner is reachable again (a call at exactly T0+40 min succeeds). Step 6, `POST /confirm` (`TX`): `SOLD_TX_ID = tx-other`, not `TX`: 422 90010, `TICKET_HISTORY` CONFIRM_REJECTED "seat sold to another transaction" (TICKET-API). Definite rejection: row `PAID -> REFUND_PENDING` "confirm rejected 90010". `RECONCILIATION` entry.
16. T0+40 min | reconciler pod, core-api | step 8, `POST /pay/TX/refund` | 3.2, 4 step 8 | `PAID`: card C0002 credited 2000, `PAYMENT` `REFUNDED`. 200. Row deleted with `REFUND_PENDING -> REFUNDED` "payment refunded". `RECONCILIATION` entry.
17. T0+40 min | reconciler pod | lock sweep | 5 | No `RESERVATION_LOCK` left (released at T0+10 s).
18. T0+41 to T0+60 min | reconciler, partner expiry job | nothing to do | 5, 3.1 | No non-terminal row. S1 sold to `tx-other`.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | `TX` `PAID` from T0; `ATTEMPTS = 10`, `UPDATED_AT = T0+40 min`; deleted at T0+40 min (refund) |
| ticket-api RESERVATION_HISTORY | none | added: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> REFUND_PENDING` "confirm rejected 90010" (T0+40 min); `REFUND_PENDING -> REFUNDED` "payment refunded" (T0+40 min) |
| ticket-api RESERVATION_LOCK | none | taken T0, released T0+10 s |
| partner TICKET S1 | FREE | T0: HELD by `TX` (expires T0+30 min); T0+30 min: FREE (expiry job); T0+35 min: HELD by `tx-other` (expires T0+65 min); T0+35 min: SOLD to `tx-other` (`RESERVATION_ID = RID-OTHER`) |
| partner TICKET_HISTORY | none | added: HOLD "held until T0+30 min" (TICKET-API, T0); EXPIRE "hold expired at T0+30 min" (EXPIRY_JOB, T0+30 min, `TX`); HOLD "held until T0+65 min" (OTHER-RESELLER, T0+35 min, `tx-other`); CONFIRM "sold" (OTHER-RESELLER, T0+35 min, `tx-other`); CONFIRM_REJECTED "seat sold to another transaction" (TICKET-API, T0+40 min, `TX`) |
| core-api PAYMENT | none | `TX` `PAID` at T0, then `REFUNDED` at T0+40 min |
| core-api PAYMENT_LOCK | none | taken T0 (`EXPIRES_AT = T0+60 s`), released T0 after success. No expired lock, no lock left |
| card balance C0002 | 2000 HUF | 0 HUF at T0, back to 2000 HUF at T0+40 min |
| job locks | none | reconciler lock taken and released each round (T0+4 to T0+40 min, one instance, one row); partner expiry job lock taken and released each minute |
| journal RECONCILIATION | none | 2 entries at T0+40 min (`PAID -> REFUND_PENDING`, `REFUND_PENDING -> REFUNDED`) |
| journal ERROR | none | none (10 attempts, below `RECONCILER_ALERT_ATTEMPTS` = 20) |

### Client answers
- T0+10 s, `POST /reservation` by user 2000: HTTP 202, errorCode 20999, transactionId `TX`, body `{success: false, errorCode: 20999, transactionId: TX}`.
- No further client answers: the client did not repeat. The partner answers to OTHER-RESELLER (200 `HELD`, 200 `SOLD`) are not ticket-api client answers.

### Final state
The client's 2000 HUF was debited at T0 and refunded at T0+40 min, the card is back at 2000 HUF, and the reservation row is deleted with its history. S1 was sold to `tx-other` at T0+35 min, after the partner's expiry job had cleared `TX`'s hold at T0+30 min, so the client lost the seat and was refunded. The client learned only the 202 and was never told the refund happened.

### Invariants
- I1 PASS: S1 sold only to `tx-other`; `TX`'s confirm was refused with 90010.
- I2 PASS: the debit of `TX` ends in a refund at T0+40 min.
- I3 PASS: `TX`'s hold expired at T0+30 min and was cleared at T0+30 min (within one EXPIRY_JOB_INTERVAL). The seat sold to `tx-other` is not an expiry case.
- I4 PASS: `TX`'s payment did not definitively fail; the hold was released by expiry.
- I5 PASS: every status change and every partner ticket change has a reason-bearing history row.
- I6 PASS: the client got 202 with transactionId, no success.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the refund and confirm were each applied once; no second debit or sale.
- I9 PASS: no definite failure answer to the client; the money of `TX` is refunded.
- I10 PASS: the row settled at T0+40 min when the partner became reachable; the lock was released at T0+10 s.
- I11 PASS: the payment lock was released at T0 after success; no card block.
- I12 PASS: one reconciler instance; each row write is conditional on the expected status and `VERSION`.

### Plan gaps
none

### Verdict
CORRECT

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S6 Payment answer lost, payment done | CORRECT | none | 0 |
| S7 Payment request lost, arrives late | CORRECT | none | 0 |
| S8 ticket-api crash after hold | CORRECT | none | 0 |
| S9 ticket-api crash after payment | CORRECT | none | 0 |
| S10 Partner down at confirm, seat resold | CORRECT | none | 0 |
