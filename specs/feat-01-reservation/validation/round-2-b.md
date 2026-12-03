# FEAT-01 validation round 2-b: S6 to S10

Simulated strictly by [plan.md](../plan.md) version 2, conventions of section 7. Scenarios from [scenarios.md](../scenarios.md).

## Readings used

These follow from the plan text and are not gaps:

- "Older than X" means strictly greater than X. A row or lock written at minute m is first picked at m+4 min (reconciler ticks are full minutes). After the reconciler's `ATTEMPTS` write at m, the next pick is at m+4 min.
- Local steps (token check, lock, insert, status updates, database writes) happen at T0 within milliseconds.
- A call that "answers at once" happens at the instant it is sent. A timeout answers at +30 s.
- A connection error to an unreachable partner answers at once (the plan's 30 s applies only to timeouts).
- Clearing a hold sets `HOLD_TX_ID` and `HOLD_EXPIRES_AT` to null (section 2.2: both are "set while the seat is held").
- The partner expiry job keeps running during a ticket-api-only outage.
- Step 9 releases the request's own lock when the request answers, and a crashed request never releases its lock.
- Transaction ids: `tx-s6`, `tx-s7`, etc. Partner reservation ids: `RID-s6`, etc.

## S6 Payment answer lost, payment done

### Steps
1. T0 | client to main-api to ticket-api: `POST /reservation`, user 2000, `E2/S1`, card `C0002` | step 1 | Token valid (until T0+90 min), core answers. Pre-check `GET /getEvent`: E2 not started, S1 exists, passes. No client answer yet.
2. T0 | ticket-api | Insert `RESERVATION_LOCK` (user 2000, E2, `tx-s6`, created T0) | step 2 | Lock taken.
3. T0 | ticket-api | Insert `RESERVATION` `PENDING`; history `null -> PENDING`, "request accepted" | step 3 | Row created.
4. T0 | ticket-api to partner | `POST /hold` E2/S1, caller TICKET-API, `tx-s6` | step 4; section 3.1 | Seat free. Partner sets `HOLD_TX_ID = tx-s6`, `HOLD_EXPIRES_AT = T0+30 min`; `TICKET_HISTORY` HOLD "held until T0+30 min". Answers 200 `HELD`.
5. T0 | ticket-api | Conditional update `PENDING -> HELD`, stores `HOLD_EXPIRES_AT`; history "seat held until T0+30 min" | step 4 | Row `HELD`, `UPDATED_AT = T0`.
6. T0 | ticket-api to core | `POST /pay` 2000 HUF, card `C0002`, user 2000, `tx-s6` | step 5; section 3.2 | Core: no row, no lock; checks pass; lock taken; balance 2000 debited to 0; `PAYMENT` `PAID`; lock released. Core answers 200, but the answer is lost.
7. T0+30 s | ticket-api | Read timeout on `/pay` | section 3.3 | Unknown. Row stays `HELD` (no write). Answer 202 `20999`.
8. T0+30 s | ticket-api | Release own lock (`DELETE ... WHERE TRANSACTION_ID = tx-s6`) | step 9 | Lock deleted.
9. T0+30 s | main-api to client | Answer 202 | section 3.5 | Client gets pending, not failure.
10. T0+4 min | reconciler | Picks row (`HELD`, `UPDATED_AT = T0`, age 4 min); `ATTEMPTS = 1`, `UPDATED_AT = T0+4 min` | section 5 | `HELD` branch.
11. T0+4 min | reconciler to core | `GET /pay/tx-s6` | section 5, 3.2 | 200 `PAID`.
12. T0+4 min | reconciler | `HELD -> PAID`, "payment found paid" | section 5, 3.4 | Row `PAID`.
13. T0+4 min | reconciler to partner | `POST /confirm` E2/S1, caller TICKET-API, `tx-s6` | step 6; section 3.1 | `HOLD_TX_ID = tx-s6`; hold not expired (T0+30 > T0+4), so sell: `SOLD_TX_ID = tx-s6`, `RESERVATION_ID = RID-s6`, hold cleared; history CONFIRM "sold". Answers 200 `SOLD`.
14. T0+4 min | reconciler | `PAID -> CONFIRMED`, "sale confirmed RID-s6"; stores `PARTNER_RESERVATION_ID` | step 6 | Row `CONFIRMED`, kept.
15. T0+5 to T0+60 min | partner expiry job | Seat is `SOLD`; the job selects nothing | section 3.1 | No change. No further reconciler action; no locks outstanding.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | one row `tx-s6`: `PENDING` (T0), `HELD` with `HOLD_EXPIRES_AT = T0+30 min` (T0), `PAID` (T0+4 min), `CONFIRMED` with `PARTNER_RESERVATION_ID = RID-s6` (T0+4 min); row kept; `ATTEMPTS = 1` |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment found paid" (T0+4, reconciler); `PAID -> CONFIRMED` "sale confirmed RID-s6" (T0+4) |
| ticket-api RESERVATION_LOCK | none | `tx-s6` created T0; deleted T0+30 s (step 9) |
| partner TICKET (E2/S1) | FREE | T0: `HOLD_TX_ID = tx-s6`, `HOLD_EXPIRES_AT = T0+30 min`; T0+4 min: `SOLD_TX_ID = tx-s6`, `RESERVATION_ID = RID-s6`, hold cleared (SOLD) |
| partner TICKET_HISTORY | none | 2 rows: HOLD "held until T0+30 min" (TICKET-API, tx-s6, T0); CONFIRM "sold" (TICKET-API, tx-s6, T0+4) |
| core-api PAYMENT | none | `tx-s6` `PAID`, user 2000, card `C0002`, 2000 HUF (T0) |
| core-api PAYMENT_LOCK | none | taken and released inside the `/pay` at T0; none after |
| card balances | C0002: 2000 | C0002: 0 |

### Client answers
- T0+30 s: HTTP 202, `errorCode: 20999`, `transactionId: tx-s6`, body `success: false`.

No other answer (the reconciler never answers a client).

### Final state
Seat S1 is sold to `tx-s6` as `RID-s6`. The reservation is `CONFIRMED` and kept, the card balance is 0, and no lock or open status remains. The client only ever received 202 and learns the outcome only by repeating the request (step 3 path; S20 covers this).

### Invariants
- I1 PASS: S1 is sold only to `tx-s6`.
- I2 PASS: 2000 debited for `tx-s6`; it ended in the sale to `tx-s6` at T0+4 min.
- I3 PASS: the hold was turned into a sale at T0+4 min, well before its expiry at T0+30 min; the expiry job never acted.
- I4 PASS: not triggered; the payment succeeded, so no seat was held for a failed payment.
- I5 PASS: all 4 reservation status changes and both partner changes (HOLD, CONFIRM) have a history row with a section 3.4 reason.
- I6 PASS: the client got 202 only; `CONFIRMED` happened later and was not reported to the client by a success answer.
- I7 PASS: every step is its own transaction; the `/pay` and partner calls are outside any transaction.
- I8 PASS: no call was repeated with the same id; the reconciler's `GET /pay` is read-only and no second debit occurs.
- I9 PASS: no definite failure answer was given; the money was not refunded and not debited twice.
- I10 PASS: the row reached `CONFIRMED` at T0+4 min; the lock was removed at T0+30 s.

### Plan gaps
none

### Verdict
CORRECT

## S7 Payment request lost, arrives late

### Steps
1. T0 | client to ticket-api: `POST /reservation`, user 2000, `E2/S1`, `C0002` | step 1 | Token valid; pre-check passes.
2. T0 | ticket-api | Insert lock (user 2000, E2, `tx-s7`) | step 2 | Taken.
3. T0 | ticket-api | Insert row `PENDING`; history `null -> PENDING` "request accepted" | step 3 | Created.
4. T0 | ticket-api to partner | `POST /hold` E2/S1, TICKET-API, `tx-s7` | step 4 | 200 `HELD`; partner sets hold until T0+30 min; `TICKET_HISTORY` HOLD "held until T0+30 min".
5. T0 | ticket-api | `PENDING -> HELD`, history "seat held until T0+30 min" | step 4 | `HELD`, `UPDATED_AT = T0`.
6. T0 | ticket-api to core | `POST /pay` `tx-s7` | step 5 | Request times out without reaching core-api. Core stores nothing.
7. T0+30 s | ticket-api | Read timeout | section 3.3 | Unknown. Row stays `HELD`. Answer 202 `20999`.
8. T0+30 s | ticket-api | Release own lock | step 9 | Lock deleted.
9. T0+30 s | main-api to client | 202 | section 3.5 | Pending.
10. T0+4 min | reconciler | Picks row (age 4 min); `ATTEMPTS = 1`, `UPDATED_AT = T0+4 min` | section 5 | `HELD` branch.
11. T0+4 min | reconciler to core | `GET /pay/tx-s7` | section 3.2 | No row, no lock: 200 `NOT_FOUND`.
12. T0+4 min | reconciler to core | `POST /pay/tx-s7/void` | section 3.2 | No row and no lock: stores `VOIDED` (user, card, amount, currency null); 200 `VOIDED`.
13. T0+4 min | reconciler | `HELD -> CANCELLING`, "payment voided" | section 5, 3.4 | `CANCELLING`.
14. T0+4 min | reconciler to partner | `POST /cancel` E2/S1, body `{reason: "payment voided"}`, TICKET-API, `tx-s7` | step 7; section 3.1 | `HOLD_TX_ID = tx-s7`: hold cleared, `TICKET_HISTORY` CANCEL "payment voided"; answer 200 `FREE`.
15. T0+4 min | reconciler | Delete row; history `CANCELLING -> CANCELLED`, "seat released" | step 7 | Row gone; seat key free.
16. T0+4 min | reconciler | Delete locks older than 3 min: none (own lock already gone) | section 5 | No change.
17. T0+6 min | core-api | Delayed original `POST /pay` `tx-s7` arrives (user 2000, `C0002`) | section 3.2 | Token valid; parameters valid; a `PAYMENT` row with `tx-s7` exists with status `VOIDED`: answers 409 `10107`. No lock taken, no debit, no change. Nobody receives this answer (ticket-api's request ended at T0+30 s).
18. T0+30 min | partner expiry job | Ticket has no hold (cleared at T0+4 min, `HOLD_EXPIRES_AT` null) | section 3.1 | No action.
19. T0+5 to T0+60 min | all services | Nothing further | | No change.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | `tx-s7` `PENDING` (T0), `HELD` (T0), `CANCELLING` (T0+4 min), row deleted (T0+4 min) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> CANCELLING` "payment voided" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4) |
| ticket-api RESERVATION_LOCK | none | `tx-s7` created T0; deleted T0+30 s |
| partner TICKET (E2/S1) | FREE | T0: `HELD` (`HOLD_TX_ID = tx-s7`, expires T0+30 min); T0+4 min: `FREE` (hold columns null) |
| partner TICKET_HISTORY | none | 2 rows: HOLD "held until T0+30 min" (TICKET-API, T0); CANCEL "payment voided" (TICKET-API, T0+4) |
| core-api PAYMENT | none | `tx-s7` `VOIDED` (user, card, amount, currency null) at T0+4; unchanged by the late `/pay` at T0+6 |
| core-api PAYMENT_LOCK | none | none at any time |
| card balances | C0002: 2000 | C0002: 2000 |

### Client answers
- T0+30 s: HTTP 202, `errorCode: 20999`, `transactionId: tx-s7`.

### Final state
Seat S1 is `FREE`; no reservation row exists; no money moved. The core-api `VOIDED` marker for `tx-s7` makes the late `/pay` harmless (409 10107, no debit).

### Invariants
- I1 PASS: no sale occurred.
- I2 PASS: no debit for `tx-s7`, including the late `/pay`.
- I3 PASS: the hold was cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the seat held for `tx-s7` was released (cancel at T0+4 min) after the payment was voided.
- I5 PASS: every status change and partner change has a history row with a section 3.4 reason.
- I6 PASS: the client got 202 only.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the late repeat of `/pay` `tx-s7` gave 409 10107 and no debit.
- I9 PASS: no definite failure answer; no debit.
- I10 PASS: row removed at T0+4 min; lock removed at T0+30 s.

### Plan gaps
none

### Verdict
CORRECT

## S8 ticket-api crash after hold

### Steps
1. T0 | client to ticket-api: `POST /reservation`, user 2000, `E2/S1`, `C0002` | step 1 | Token valid; pre-check passes.
2. T0 | ticket-api | Insert lock (user 2000, E2, `tx-s8`) | step 2 | Taken.
3. T0 | ticket-api | Insert row `PENDING`; history `null -> PENDING` | step 3 | Created.
4. T0 | ticket-api to partner | `POST /hold` E2/S1, `tx-s8` | step 4 | 200 `HELD`; hold until T0+30 min; history HOLD.
5. T0 | ticket-api | `PENDING -> HELD`, history "seat held until T0+30 min" | step 4 | `HELD`, `UPDATED_AT = T0`.
6. T0 | ticket-api | Crashes before calling `/pay`. The request never answers and never releases its lock. | step 5, 9 not executed | Row `HELD`, lock `tx-s8` present.
7. T0 | main-api to client | Connection to ticket-api fails | section 3.5 | 500 `{message: "Error", id}`.
8. T0+1 min | ticket-api | Restarts (with the reconciler instance) | | Nothing touches the row.
9. T0+1 to T0+3 min | reconciler | Row age 1 to 3 min is not older than 3 min; lock too | section 5 | No pick, no lock deletion.
10. T0+4 min | reconciler | Deletes lock `tx-s8` (age 4 min > 3 min) | section 5 | Lock deleted.
11. T0+4 min | reconciler | Picks row (`HELD`, age 4 min); `ATTEMPTS = 1`, `UPDATED_AT = T0+4 min` | section 5 | `HELD` branch.
12. T0+4 min | reconciler to core | `GET /pay/tx-s8` | section 3.2 | 200 `NOT_FOUND`.
13. T0+4 min | reconciler to core | `POST /pay/tx-s8/void` | section 3.2 | Stores `VOIDED`; 200.
14. T0+4 min | reconciler | `HELD -> CANCELLING`, "payment voided" | section 3.4 | `CANCELLING`.
15. T0+4 min | reconciler to partner | `POST /cancel` E2/S1, body `{reason: "payment voided"}`, `tx-s8` | step 7 | Hold cleared; CANCEL history; 200 `FREE`.
16. T0+4 min | reconciler | Delete row; `CANCELLING -> CANCELLED`, "seat released" | step 7 | Row gone.
17. T0+30 min | partner expiry job | No hold | section 3.1 | No action.
18. T0+5 to T0+60 min | all | Nothing further | | No change.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | `tx-s8` `PENDING` (T0), `HELD` (T0), `CANCELLING` (T0+4 min), deleted (T0+4 min) |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> CANCELLING` "payment voided" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4) |
| ticket-api RESERVATION_LOCK | none | `tx-s8` created T0; deleted T0+4 min by the reconciler (lives 4 min = MIN_AGE + one round) |
| partner TICKET (E2/S1) | FREE | T0: `HELD` (`tx-s8`, expires T0+30 min); T0+4 min: `FREE` |
| partner TICKET_HISTORY | none | 2 rows: HOLD "held until T0+30 min" (TICKET-API, T0); CANCEL "payment voided" (TICKET-API, T0+4) |
| core-api PAYMENT | none | `tx-s8` `VOIDED` (null fields) at T0+4 |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002: 2000 | C0002: 2000 |

### Client answers
- T0: HTTP 500 from main-api, body `{message: "Error", id}` (no `transactionId`; section 3.5 row "ticket-api unreachable or crashed").

### Final state
Seat S1 is `FREE`; no reservation row; no money moved; the crashed request's lock was removed by the reconciler at T0+4 min. The client has no transaction id from this request.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit.
- I3 PASS: the hold was cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the seat held for `tx-s8` was released after the payment was voided.
- I5 PASS: all status and partner changes have section 3.4 reasons.
- I6 PASS: the client got 500, not success.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no call repeated.
- I9 PASS: no debit; the 500 is not a 202.
- I10 PASS: row removed at T0+4 min; lock removed at T0+4 min (MIN_AGE + one round).

### Plan gaps
none

### Verdict
CORRECT

## S9 ticket-api crash after payment

### Steps
1. T0 | client to ticket-api: `POST /reservation`, user 2000, `E2/S1`, `C0002` | step 1 | Token valid; pre-check passes.
2. T0 | ticket-api | Insert lock (user 2000, E2, `tx-s9`) | step 2 | Taken.
3. T0 | ticket-api | Insert row `PENDING`; history `null -> PENDING` | step 3 | Created.
4. T0 | ticket-api to partner | `POST /hold` E2/S1, `tx-s9` | step 4 | 200 `HELD`; hold until T0+30 min; history HOLD.
5. T0 | ticket-api | `PENDING -> HELD`, history "seat held until T0+30 min" | step 4 | `HELD`, `UPDATED_AT = T0`.
6. T0 | ticket-api to core | `POST /pay` 2000 HUF, `C0002`, `tx-s9` | step 5 | Debit 2000 (balance 0); `PAYMENT` `PAID`; 200 success returned to ticket-api.
7. T0 | ticket-api | Crashes before writing `PAID`. Row stays `HELD`; lock `tx-s9` stays. | step 5 not completed | Inconsistent in between (money debited, row `HELD`).
8. T0 | main-api to client | Connection fails | section 3.5 | 500 `{message: "Error", id}`.
9. T0+1 min | ticket-api | Restarts | | Nothing touches the row.
10. T0+4 min | reconciler | Deletes lock `tx-s9` (age 4 min) | section 5 | Lock deleted.
11. T0+4 min | reconciler | Picks row (`HELD`, age 4 min); `ATTEMPTS = 1`, `UPDATED_AT = T0+4 min` | section 5 | `HELD` branch.
12. T0+4 min | reconciler to core | `GET /pay/tx-s9` | section 5, 3.2 | 200 `PAID`.
13. T0+4 min | reconciler | `HELD -> PAID`, "payment found paid" | section 5, 3.4 | `PAID`.
14. T0+4 min | reconciler to partner | `POST /confirm` E2/S1, `tx-s9` | step 6 | Hold not expired (T0+30 > T0+4): sell. `SOLD_TX_ID = tx-s9`, `RESERVATION_ID = RID-s9`, hold cleared; history CONFIRM "sold"; 200 `SOLD`.
15. T0+4 min | reconciler | `PAID -> CONFIRMED`, "sale confirmed RID-s9"; stores `PARTNER_RESERVATION_ID` | step 6 | `CONFIRMED`, kept.
16. T0+5 to T0+60 min | partner expiry job | Seat `SOLD`; nothing selected | section 3.1 | No change.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | `tx-s9` `PENDING` (T0), `HELD` (T0), `PAID` (T0+4 min), `CONFIRMED` with `PARTNER_RESERVATION_ID = RID-s9` (T0+4 min); kept; `ATTEMPTS = 1` |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment found paid" (T0+4, reconciler); `PAID -> CONFIRMED` "sale confirmed RID-s9" (T0+4) |
| ticket-api RESERVATION_LOCK | none | `tx-s9` created T0; deleted T0+4 min by the reconciler |
| partner TICKET (E2/S1) | FREE | T0: `HELD` (`tx-s9`); T0+4 min: `SOLD` (`SOLD_TX_ID = tx-s9`, `RESERVATION_ID = RID-s9`) |
| partner TICKET_HISTORY | none | 2 rows: HOLD "held until T0+30 min" (TICKET-API, T0); CONFIRM "sold" (TICKET-API, T0+4) |
| core-api PAYMENT | none | `tx-s9` `PAID`, user 2000, `C0002`, 2000 HUF (T0) |
| core-api PAYMENT_LOCK | none | taken and released in `/pay` at T0 |
| card balances | C0002: 2000 | C0002: 0 |

### Client answers
- T0: HTTP 500 from main-api, body `{message: "Error", id}` (no `transactionId`).

### Final state
Seat S1 is sold to `tx-s9` as `RID-s9`; the reservation is `CONFIRMED`; the card is debited 2000 HUF. The reconciler settled the crashed request at T0+4 min. The client received only the 500 and has no transaction id from this request.

### Invariants
- I1 PASS: S1 sold only to `tx-s9`.
- I2 PASS: 2000 debited for `tx-s9`; ended in the sale to `tx-s9` at T0+4 min.
- I3 PASS: hold replaced by the sale at T0+4 min, before its expiry.
- I4 PASS: not triggered; the payment succeeded.
- I5 PASS: all changes have section 3.4 reasons (4 reservation rows, 2 partner rows).
- I6 PASS: the client got 500, not success; `CONFIRMED` is consistent with section 3.5.
- I7 PASS: no transaction spans a remote call; the crash happened between two transactions.
- I8 PASS: no call repeated; the reconciler's `GET /pay` is read-only.
- I9 PASS: no definite failure answer; the money was not refunded and not debited twice.
- I10 PASS: row `CONFIRMED` at T0+4 min; lock removed at T0+4 min.

### Plan gaps
none

### Verdict
CORRECT

## S10 Partner down at confirm, seat resold

### Steps
1. T0 | client to ticket-api: `POST /reservation`, user 2000, `E2/S1`, `C0002` | step 1 | Token valid; pre-check passes (partner reachable before T0+1 s).
2. T0 | ticket-api | Insert lock (user 2000, E2, `tx-s10`) | step 2 | Taken.
3. T0 | ticket-api | Insert row `PENDING`; history `null -> PENDING` | step 3 | Created.
4. T0 | ticket-api to partner | `POST /hold` E2/S1, `tx-s10` | step 4 | 200 `HELD`; hold until T0+30 min; history HOLD "held until T0+30 min".
5. T0 | ticket-api | `PENDING -> HELD`, stores `HOLD_EXPIRES_AT` | step 4 | `HELD`.
6. T0 | ticket-api to core | `POST /pay` 2000 HUF, `C0002`, `tx-s10` | step 5 | Debit 2000 (balance 0); `PAYMENT` `PAID`; 200 success.
7. T0 | ticket-api | `HELD -> PAID`, "payment accepted" | step 5 | `PAID`, `UPDATED_AT = T0`.
8. T0+1 s | ticket-api to partner | `POST /confirm` E2/S1, `tx-s10` | step 6 | Partner unreachable for ticket-api (outage starts at T0+1 s; see gap G1 on the timing). Connection error: unknown. Row stays `PAID`.
9. T0+1 s | ticket-api | Release own lock | step 9 | Lock deleted.
10. T0+1 s | main-api to client | 202 | section 3.5 | Pending.
11. T0+4 min | reconciler | Picks row (`PAID`, age 4 min); `ATTEMPTS = 1`, `UPDATED_AT = T0+4 min` | section 5 | `PAID` branch, step 6.
12. T0+4 min | reconciler to partner | `POST /confirm` `tx-s10` | step 6 | Outage: connection error, unknown; row stays `PAID`.
13. T0+8, +12, +16, +20, +24, +28, +32, +36 min | reconciler | Attempts 2 to 9, each 4 min apart; each increments `ATTEMPTS` and `UPDATED_AT`, each confirm fails with a connection error, row stays `PAID` | section 5 | No change except attempt counter.
14. T0+30 min | partner expiry job | `SOLD_TX_ID` null and `HOLD_EXPIRES_AT = T0+30 min <= NOW()`: clears hold (`HOLD_TX_ID`, `HOLD_EXPIRES_AT` null); history EXPIRE "hold expired at T0+30 min", caller EXPIRY_JOB | section 3.1 | Seat `FREE`. The job runs during the ticket-api-only outage.
15. T0+35 min | OTHER-RESELLER to partner | `POST /hold` E2/S1, `tx-other` | section 3.1 | Seat free; sets hold until T0+65 min; history HOLD "held until T0+65 min" (OTHER-RESELLER). Answers 200 `HELD`.
16. T0+35 min | OTHER-RESELLER to partner | `POST /confirm` E2/S1, `tx-other` | section 3.1 | `HOLD_TX_ID = tx-other`, sell: `SOLD_TX_ID = tx-other`, `RESERVATION_ID = RID-other`, hold cleared; history CONFIRM "sold" (OTHER-RESELLER). Answers 200 `SOLD`.
17. T0+36 min | reconciler (attempt 9) | Confirm for `tx-s10` still unreachable (outage until T0+40 min exclusive): connection error, unknown; row stays `PAID`. | section 5 | No change.
18. T0+40 min | reconciler (attempt 10) | `POST /confirm` E2/S1, `tx-s10` | step 6 | Outage ended (a call at exactly T0+40 min succeeds). `SOLD_TX_ID = tx-other` is not `tx-s10`: 90010. History CONFIRM_REJECTED "seat sold to another transaction" (TICKET-API). Answers 422 `90010`: definite rejection.
19. T0+40 min | reconciler | `PAID -> REFUND_PENDING`, "confirm rejected 90010" | step 6 | `REFUND_PENDING`, `UPDATED_AT = T0+40 min`.
20. T0+40 min | reconciler to core | `POST /pay/tx-s10/refund` | step 8; section 3.2 | `PAID`: credits 2000 back to `C0002`; status `REFUNDED`; 200.
21. T0+40 min | reconciler | Delete row; history `REFUND_PENDING -> REFUNDED`, "payment refunded" | step 8 | Row gone.
22. T0+41 to T0+60 min | all | Nothing further; no locks outstanding; the reconciler never answers a client | | No change.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | `tx-s10` `PENDING` (T0), `HELD` (T0), `PAID` (T0), `ATTEMPTS` 10 by T0+40 min, `REFUND_PENDING` (T0+40 min), deleted (T0+40 min) |
| ticket-api RESERVATION_HISTORY | none | 5 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> REFUND_PENDING` "confirm rejected 90010" (T0+40); `REFUND_PENDING -> REFUNDED` "payment refunded" (T0+40) |
| ticket-api RESERVATION_LOCK | none | `tx-s10` created T0; deleted T0+1 s (step 9) |
| partner TICKET (E2/S1) | FREE | T0: `HELD` (`tx-s10`, expires T0+30 min); T0+30 min: `FREE` (expiry job); T0+35 min: `HELD` (`tx-other`, expires T0+65 min); T0+35 min: `SOLD` (`tx-other`, `RID-other`) |
| partner TICKET_HISTORY | none | 5 rows: HOLD "held until T0+30 min" (TICKET-API, tx-s10, T0); EXPIRE "hold expired at T0+30 min" (EXPIRY_JOB, tx-s10, T0+30); HOLD "held until T0+65 min" (OTHER-RESELLER, tx-other, T0+35); CONFIRM "sold" (OTHER-RESELLER, tx-other, T0+35); CONFIRM_REJECTED "seat sold to another transaction" (TICKET-API, tx-s10, T0+40) |
| core-api PAYMENT | none | `tx-s10` `PAID` (T0), then `REFUNDED` (T0+40); user 2000, `C0002`, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released inside `/pay` at T0; refund takes no lock change at end |
| card balances | C0002: 2000 | T0: 0; T0+40 min: 2000 |

### Client answers
- T0+1 s: HTTP 202, `errorCode: 20999`, `transactionId: tx-s10`.
- OTHER-RESELLER (partner API, not a user client of ticket-api): T0+35 min: 200 `{status: HELD, holdExpiresAt: T0+65 min}`; 200 `{status: SOLD, reservationId: RID-other}`.

The user 2000 client receives nothing else; the refund at T0+40 min is not reported to the client.

### Final state
Seat S1 is sold to `tx-other` as `RID-other`. The reservation of `tx-s10` is deleted with final history row "payment refunded"; user 2000's card is back at 2000 HUF. The client's only answer was 202 and the refund reached the user with no client-facing message.

### Invariants
- I1 PASS: S1 is sold only to `tx-other`; the confirm of `tx-s10` was rejected.
- I2 PASS: 2000 debited for `tx-s10`; ended in a refund at T0+40 min.
- I3 PASS: the hold of `tx-s10` was cleared at T0+30 min, exactly at its expiry.
- I4 PASS: the seat held for `tx-s10` was released by the expiry job at T0+30 min; no seat is left held for `tx-s10`.
- I5 PASS: every reservation and partner change has a section 3.4 reason.
- I6 PASS: the client got 202 only; no success was given.
- I7 PASS: each step is its own transaction; the partner and core calls are outside transactions.
- I8 PASS: the reconciler repeated confirm `tx-s10` ten times; none sold the seat, none was rejected into a sale; the refund happened once.
- I9 PASS: the client never got a definite failure; the money was refunded anyway.
- I10 PASS: the row reached a terminal state at T0+40 min, when the partner became reachable; the lock was removed at T0+1 s.

### Plan gaps
G1 (timing, S10 only): section 7 says calls "answer at once" but gives no duration for a successful call. The payment and the confirm both happen at T0, before the outage starts at T0+1 s, so the confirm would succeed and S10 would be a happy path. The scenario premise (partner down at confirm) holds only if the confirm is attempted at or after T0+1 s. Assumption used: the confirm is attempted at T0+1 s. The plan should state the call durations or the confirm timing.

### Verdict
DEFECT: no invariant fails; the only issue is plan gap G1 (call timing at the outage boundary), which the rules make a DEFECT.

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S6 Payment answer lost, payment done | CORRECT | none | 0 |
| S7 Payment request lost, arrives late | CORRECT | none | 0 |
| S8 ticket-api crash after hold | CORRECT | none | 0 |
| S9 ticket-api crash after payment | CORRECT | none | 0 |
| S10 Partner down at confirm, seat resold | DEFECT | none (G1 only) | 1 |
