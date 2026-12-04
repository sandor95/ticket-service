# FEAT-01 validation round 2, set C: S11 to S15

Simulated strictly by [plan.md](../plan.md) version 2, section 7 conventions, from [scenarios.md](../scenarios.md).

## Notation and common assumptions

- `T0+ε` means within the first 100 ms of the scenario. The partner's `NOW()` and the database `NOW()` are read as the same clock.
- A hold created at `T0+ε` gets `HOLD_EXPIRES_AT = T0+30:00+ε`. The expiry job runs at each full minute and clears a hold once `HOLD_EXPIRES_AT <= NOW()`, so a 30-minute hold is cleared by the job run at `T0+31:00`.
- The partner expiry job and the partner itself keep working during a "for ticket-api" outage (scenarios.md, initial state).
- A call to an unreachable partner or core takes 30 s and is an unknown outcome (section 1, section 7).
- The reconciler runs at each full minute. A row is picked up only when `UPDATED_AT` is older than 3 min. Each pick-up writes `ATTEMPTS` and `UPDATED_AT`, so a row that stays unsettled is picked up every 4 min (rounds at T0+4, T0+8, ...).
- Gap G1 (below) applies to S11, S12, S13 and S15. Each of them is simulated with the timing that the scenario names.

---

## S11 Partner down at confirm, seat still free

### Steps
1. T0+0 | client via main-api to ticket-api | `POST /reservation` E2/S1, user 2000, card C0002 | section 4 step 1 | Token valid through core-api (valid to T0+90 min). Pre-check `GET /getEvent` OK (E2 not started, S1 known). Partner reachable.
2. T0+ε | ticket-api | insert `RESERVATION_LOCK` (2000, E2), tx-A | section 4 step 2 | Lock taken.
3. T0+ε | ticket-api | insert `RESERVATION` PENDING, history null -> PENDING "request accepted" | section 4 step 3 | Row created, `UPDATED_AT` = T0+ε.
4. T0+ε | ticket-api to partner | `POST /hold` S1, tx-A | section 3.1 hold | Seat FREE -> HELD: `HOLD_TX_ID` = tx-A, `HOLD_EXPIRES_AT` = T0+30:00+ε. TICKET_HISTORY HOLD "held until T0+30:00+ε". Answer 200 HELD.
5. T0+ε | ticket-api | status PENDING -> HELD, history "seat held until T0+30:00+ε" | section 4 step 4 | OK.
6. T0+ε | ticket-api to core | `POST /pay` 2000 HUF, card C0002 | section 3.2 / section 4 step 5 | Owned, valid, balance 2000 >= 2000. Debit: C0002 2000 -> 0. PAYMENT tx-A PAID. Answer 200 success.
7. T0+ε | ticket-api | status HELD -> PAID, history "payment accepted" | section 4 step 5 (success) | OK.
8. T0+1 s | ticket-api to partner | `POST /confirm` S1, tx-A | section 4 step 6 / section 3.3 | Partner unreachable from T0+1 s. 30 s timeout. Outcome unknown.
9. T0+31 s | ticket-api | row stays PAID | section 4 step 6 (unknown) | Answer 202 20999 tx-A. Step 9: release lock tx-A.
10. T0+31 min | partner expiry job | hold with `HOLD_EXPIRES_AT` T0+30:00+ε is expired; clear hold | section 3.1 expiry job | Seat FREE. TICKET_HISTORY EXPIRE "hold expired at T0+30:00+ε", CALLER `EXPIRY_JOB`, TRANSACTION_ID tx-A. The partner runs during the outage.
11. T0+4 min | reconciler | row PAID, `UPDATED_AT` T0+ε older than 3 min; `ATTEMPTS` 1 | section 5 (PAID -> step 6) | Confirm to partner: outage, 30 s timeout. Row stays PAID. No history row.
12. T0+8, T0+12, ..., T0+36 min | reconciler | each round: `ATTEMPTS` +1, `UPDATED_AT` reset | section 5 | Partner still down; confirm times out each time. Attempts 2 to 9. Below `RECONCILER_ALERT_ATTEMPTS` (20).
13. T0+40 min | reconciler (partner reachable at exactly T0+40) | `ATTEMPTS` 10; PAID -> step 6 confirm | section 3.1 confirm; section 5 | Seat FREE, so the partner sells: `SOLD_TX_ID` = tx-A, `RESERVATION_ID` = R1, hold columns already clear. TICKET_HISTORY CONFIRM "sold from free seat". Answer 200 SOLD R1. Row PAID -> CONFIRMED, history "sale confirmed R1", `PARTNER_RESERVATION_ID` = R1.
14. T0+40 to T0+60 min | reconciler | nothing to do | section 5 | Row CONFIRMED, terminal. The client never repeats, so it receives no further answer.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | T0: PENDING -> HELD (T0+ε) -> PAID (T0+ε) -> CONFIRMED at T0+40 min (ATTEMPTS 10). Terminal row kept. |
| ticket-api RESERVATION_HISTORY (rows added) | none | (1) null -> PENDING "request accepted", T0; (2) PENDING -> HELD "seat held until T0+30:00+ε", T0; (3) HELD -> PAID "payment accepted", T0+ε; (4) PAID -> CONFIRMED "sale confirmed R1", T0+40 min |
| ticket-api RESERVATION_LOCK | none | tx-A created at T0; released at T0+31 s (step 9) |
| partner TICKET (S1) | FREE | T0: HELD (HOLD_TX_ID tx-A, HOLD_EXPIRES_AT T0+30:00+ε); T0+31 min: FREE (hold cleared); T0+40 min: SOLD (SOLD_TX_ID tx-A, RESERVATION_ID R1) |
| partner TICKET_HISTORY (rows added) | none | (1) HOLD "held until T0+30:00+ε", TICKET-API, T0; (2) EXPIRE "hold expired at T0+30:00+ε", EXPIRY_JOB, T0+31 min; (3) CONFIRM "sold from free seat", TICKET-API, T0+40 min |
| core-api PAYMENT | none | tx-A: PAID, user 2000, card C0002, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released inside the /pay call at T0+ε; none left |
| card balances | C0002 = 2000 | C0002 = 0 |

### Client answers
- T0+31 s: HTTP 202, errorCode 20999, transactionId tx-A, body `{success: false, errorCode: 20999, transactionId: tx-A}`.

### Final state
The payment succeeded and the seat was sold to tx-A at T0+40 min, after the hold had expired at T0+31 min and the seat had been FREE for 9 minutes. The reservation is CONFIRMED (R1) and kept as the terminal row. The client received only the 202 and did not repeat; it never received the success.

### Invariants
- I1 PASS: one sale of S1, to tx-A only.
- I2 PASS: 2000 debited for tx-A; it ends in the sale to tx-A at T0+40 min.
- I3 PASS: hold expired at T0+30:00+ε and was cleared at T0+31 min (at most 60 s later).
- I4 PASS (vacuous): the payment did not fail; no seat was held for a failed payment.
- I5 PASS: every status change and every partner change wrote a history row with a section 3.4 reason.
- I6 PASS: the client received 202 20999, which section 3.5 allows; no success was given.
- I7 PASS: each DB write is its own short transaction; the remote calls are outside them.
- I8 PASS: no repeat with the same transaction id in this scenario; no debit or sale was repeated.
- I9 PASS (vacuous): the client received no definite failure.
- I10 PASS: the row settled at T0+40 min while the partner was reachable; the lock was released at T0+31 s.

### Plan gaps
- G1 (see Plan gaps note G1 in the report header): the confirm is placed after the outage starts at T0+1 s. Section 7 gives answer times, not the time between calls, so the plan does not place the confirm in the outage. Assumption: the confirm is sent at T0+1 s, as the scenario name says. Under a literal "answers at once" reading the confirm would succeed at T0+ε.

### Verdict
DEFECT. No invariant fails. The only reason is G1, a gap in the simulation convention, not in the design logic.

---

## S12 Payment rejected, partner down at cancel

### Steps
1. T0 | client | `POST /reservation` E2/S1, user 1000, card C0001 | section 4 step 1 | Token valid. Pre-check OK.
2. T0+ε | ticket-api | insert `RESERVATION_LOCK` (1000, E2), tx-B | section 4 step 2 | Taken.
3. T0+ε | ticket-api | insert `RESERVATION` PENDING, history null -> PENDING "request accepted" | section 4 step 3 | OK.
4. T0+ε | ticket-api to partner | `POST /hold` S1, tx-B | section 3.1 hold | Seat FREE -> HELD, `HOLD_TX_ID` = tx-B, `HOLD_EXPIRES_AT` = T0+30:00+ε. TICKET_HISTORY HOLD. 200 HELD.
5. T0+ε | ticket-api | status HELD, history "seat held until T0+30:00+ε" | section 4 step 4 | OK.
6. T0+ε | ticket-api to core | `POST /pay` 2000 HUF, card C0001 | section 3.2 | Owned, valid, balance 1000 < 2000: rejection 10101. PAYMENT tx-B REJECTED, `ERROR_CODE` 10101. No debit.
7. T0+ε | ticket-api | status HELD -> CANCELLING, history "payment rejected 10101" | section 4 step 5 (definite rejection) | OK.
8. T0+1 s | ticket-api to partner | `POST /cancel` S1, tx-B, reason "payment rejected 10101" | section 4 step 7 | Partner unreachable from T0+1 s. 30 s timeout. Unknown: row stays CANCELLING. See G1.
9. T0+31 s | ticket-api | answer | section 4 step 5, section 3.5 | 400 10101 tx-B. Step 9: release lock tx-B. The answer is fixed by the core rejection, not by the cancel outcome.
10. T0+31 min | partner expiry job (partner runs during the outage) | hold tx-B expired at T0+30:00+ε; clear | section 3.1 expiry job | Seat FREE. TICKET_HISTORY EXPIRE "hold expired at T0+30:00+ε", EXPIRY_JOB, tx-B.
11. T0+4 min | reconciler | row CANCELLING, `UPDATED_AT` T0+ε older than 3 min; `ATTEMPTS` 1 | section 5 (CANCELLING -> step 7) | Cancel: outage, 30 s timeout. Row stays CANCELLING.
12. T0+8 to T0+44 min | reconciler | rounds every 4 min; `ATTEMPTS` 2 to 11 | section 5 | Cancel times out each round (outage until T0+45 min). Below the alert threshold.
13. T0+48 min | reconciler (partner reachable since T0+45 min; `ATTEMPTS` 12) | step 7 cancel tx-B, reason "payment rejected 10101" | section 3.1 cancel; section 4 step 7 | Partner: no hold for tx-B and no sale, so "otherwise nothing to do", no history row. Answer 200 NOTHING_TO_CANCEL. Delete row, history CANCELLING -> CANCELLED "nothing to release".
14. T0+48 to T0+60 min | reconciler | nothing to do | section 5 | Row deleted. Window ends at T0+60 min.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | PENDING -> HELD -> CANCELLING (T0) -> deleted at T0+48 min |
| ticket-api RESERVATION_HISTORY (rows added) | none | (1) null -> PENDING "request accepted", T0; (2) PENDING -> HELD "seat held until T0+30:00+ε", T0; (3) HELD -> CANCELLING "payment rejected 10101", T0+ε; (4) CANCELLING -> CANCELLED "nothing to release", T0+48 min |
| ticket-api RESERVATION_LOCK | none | tx-B created at T0; released at T0+31 s |
| partner TICKET (S1) | FREE | HELD (tx-B) at T0; FREE at T0+31 min (expiry job) |
| partner TICKET_HISTORY (rows added) | none | (1) HOLD "held until T0+30:00+ε", TICKET-API, T0; (2) EXPIRE "hold expired at T0+30:00+ε", EXPIRY_JOB, T0+31 min. No CANCEL row (the cancel found nothing to do). |
| core-api PAYMENT | none | tx-B: REJECTED, error 10101, user 1000, card C0001, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released inside /pay; none left |
| card balances | C0001 = 1000 | C0001 = 1000 (no change) |

### Client answers
- T0+31 s: HTTP 400, errorCode 10101, transactionId tx-B, body `{success: false, errorCode: 10101, transactionId: tx-B}`.

### Final state
The payment was rejected and nothing was debited. The hold was released by the partner expiry job at T0+31 min while the partner was down for ticket-api. The reconciler then cancelled the row as "nothing to release" at T0+48 min, after the outage. The row is deleted and the seat is FREE.

### Invariants
- I1 PASS: the seat was never sold.
- I2 PASS (vacuous): nothing was debited for tx-B.
- I3 PASS: the hold expired at T0+30:00+ε and was cleared at T0+31 min (within 60 s).
- I4 PASS: the seat held for tx-B, whose payment was definitely rejected, was released by the expiry job at T0+31 min.
- I5 PASS: every change has a section 3.4 reason; the partner row is EXPIRE with its reason; the reservation rows have their reasons.
- I6 PASS: the client got 400 10101, a definite failure per section 3.5, with transactionId.
- I7 PASS: no DB transaction spans a remote call; each write is separate.
- I8 PASS: no repeat in this scenario; no debit happened.
- I9 PASS: the answer is a definite failure (400, not 202); the card balance is unchanged.
- I10 PASS: the row was deleted at T0+48 min, 3 min after the partner returned; the lock was released at T0+31 s.

### Plan gaps
- G1: the cancel is placed after the outage starts at T0+1 s. The plan does not define time between calls. Assumption: the cancel is sent at T0+1 s, as the scenario title says.

### Verdict
DEFECT. No invariant fails. The only reason is G1.

---

## S13 Double click

### Steps
1. T0 | client | request R1: `POST /reservation` E2/S1, user 2000, card C0002 | section 4 step 1 | Token valid. Pre-check OK.
2. T0+ε | ticket-api | R1 step 2: insert `RESERVATION_LOCK` (2000, E2), tx-1 | section 4 step 2 | Taken. R1 is still running (the scenario).
3. T0+50 ms | client | request R2: same body | section 4 step 1 | Token valid. Pre-check OK.
4. T0+50 ms | ticket-api | R2 step 2: insert lock (2000, E2), new tx-2 | section 4 step 2 | Lock held by tx-1: rejected with 409 20012. Nothing else changes. No `RESERVATION` row for tx-2, so no transactionId in the answer. R2 releases only its own lock, none, so nothing to delete.
5. T0+ε | ticket-api (R1) | step 3: insert `RESERVATION` PENDING tx-1, history null -> PENDING "request accepted" | section 4 step 3 | OK.
6. T0+ε | ticket-api to partner | `POST /hold` S1, tx-1 | section 3.1 | Seat FREE -> HELD (tx-1, expiry T0+30:00+ε). TICKET_HISTORY HOLD. 200 HELD.
7. T0+ε | ticket-api (R1) | status HELD, history "seat held until T0+30:00+ε" | section 4 step 4 | OK.
8. T0+ε | ticket-api to core | `POST /pay` 2000 HUF, card C0002 | section 3.2 | Success: C0002 2000 -> 0; PAYMENT tx-1 PAID. 200 success.
9. T0+ε | ticket-api (R1) | status PAID, history "payment accepted" | section 4 step 5 | OK.
10. T0+ε | ticket-api to partner | `POST /confirm` S1, tx-1 | section 3.1 confirm | HOLD_TX_ID = tx-1, not expired: sold. Hold columns cleared, `SOLD_TX_ID` = tx-1, `RESERVATION_ID` = R1. TICKET_HISTORY CONFIRM "sold". 200 SOLD R1.
11. T0+ε | ticket-api (R1) | status PAID -> CONFIRMED, history "sale confirmed R1"; `PARTNER_RESERVATION_ID` = R1 | section 4 step 6 | OK. Answer 200 success to R1.
12. T0+ε | ticket-api (R1) | step 9: delete own lock tx-1 | section 4 step 9 | Lock released.
13. T0+1 min to T0+60 min | reconciler, expiry job | no non-terminal row; the seat is SOLD, so no hold to expire | section 5, section 3.1 | Nothing to do.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | tx-1: PENDING -> HELD -> PAID -> CONFIRMED (terminal, kept). tx-2 never created. |
| ticket-api RESERVATION_HISTORY (rows added) | none | (1) null -> PENDING "request accepted"; (2) PENDING -> HELD "seat held until T0+30:00+ε"; (3) HELD -> PAID "payment accepted"; (4) PAID -> CONFIRMED "sale confirmed R1". All tx-1, T0 to T0+ε. |
| ticket-api RESERVATION_LOCK | none | tx-1 created at T0; released at T0+ε. R2's insert was rejected. |
| partner TICKET (S1) | FREE | HELD (tx-1) -> SOLD (tx-1, R1), hold columns cleared |
| partner TICKET_HISTORY (rows added) | none | (1) HOLD "held until T0+30:00+ε", TICKET-API; (2) CONFIRM "sold", TICKET-API. Both tx-1. |
| core-api PAYMENT | none | tx-1: PAID, user 2000, card C0002, 2000 HUF. No row for tx-2. |
| core-api PAYMENT_LOCK | none | taken and released inside /pay |
| card balances | C0002 = 2000 | C0002 = 0 |

### Client answers
- R1, T0+ε: HTTP 200, body `{success: true, transactionId: tx-1, eventName, seatCode: S1, startTime, endTime}`. The event fields come from the partner's event record, which the scenarios do not give.
- R2, T0+50 ms: HTTP 409, errorCode 20012, no transactionId (no `RESERVATION` row was created), body `{success: false, errorCode: 20012}`.

### Final state
One payment of 2000 HUF was taken and the seat was sold to tx-1 (R1). The second click was rejected by the user-event lock and never reached the partner or core. The reservation is CONFIRMED and kept as the terminal row.

### Invariants
- I1 PASS: one sale, to tx-1.
- I2 PASS: 2000 was debited once, for tx-1, and it ends in the sale to tx-1.
- I3 PASS (vacuous): the hold was consumed by the sale, not expired.
- I4 PASS (vacuous): no payment failed.
- I5 PASS: every change of the reservation and the partner ticket has a section 3.4 reason.
- I6 PASS: R1 got success for a CONFIRMED row; R2 got 409 20012, which section 3.5 allows.
- I7 PASS: each write is separate; remote calls are outside transactions.
- I8 PASS: the two requests have different transaction ids, so I8 is not hit directly; no second debit or sale happened, because the lock rejected R2 before any remote call. Stated as a note, not a failure.
- I9 PASS: R2's definite failure (409 20012) followed no debit.
- I10 PASS: the lock was released at T0+ε; the row settled at once.

### Plan gaps
- G1: R2 arrives while R1 is still running, which the scenario states, but the plan does not give time between calls. Assumption: R1 still holds the lock when R2 reaches step 2, as the scenario says. Under a literal "answers at once" reading R1 would finish before R2 arrives. R2 would then get 200 with R1's reservation through section 4 step 3 (same user, CONFIRMED). That outcome also passes every invariant.

### Verdict
DEFECT. No invariant fails. The only reason is G1.

---

## S14 Hold answer lost

### Steps
1. T0 | client | `POST /reservation` E2/S1, user 2000, card C0002 | section 4 step 1 | Token valid. Pre-check OK.
2. T0 | ticket-api | insert `RESERVATION_LOCK` (2000, E2), tx-1 | section 4 step 2 | Taken.
3. T0 | ticket-api | insert `RESERVATION` PENDING, history null -> PENDING "request accepted" | section 4 step 3 | OK. `UPDATED_AT` = T0.
4. T0+ε | partner | `POST /hold` S1, tx-1: stores the hold, `HOLD_EXPIRES_AT` = T0+30:00+ε, TICKET_HISTORY HOLD; the 200 answer is lost | section 3.1 | Seat FREE -> HELD (tx-1). Partner is authoritative.
5. T0+30 s | ticket-api | hold call times out (read timeout) | section 3.3 (unknown) | Row stays PENDING. No write.
6. T0+30 s | ticket-api | step 4 unknown: answer 503 20404 (literal step 4 rule); step 9: release lock tx-1 | section 4 step 4 | See G2.
7. T0+31 min | partner expiry job | not needed: the hold is cleared in step 8 | section 3.1 | Nothing to expire yet.
8. T0+4 min | reconciler | row PENDING, `UPDATED_AT` T0 older than 3 min; `ATTEMPTS` 1 | section 5 (PENDING) | PENDING -> CANCELLING, history "hold outcome unknown", then step 7.
9. T0+4 min | ticket-api to partner | `POST /cancel` S1, tx-1, reason "hold outcome unknown" | section 3.1 cancel | Partner reachable. HOLD_TX_ID = tx-1: clear hold, TICKET_HISTORY CANCEL "hold outcome unknown". 200 FREE.
10. T0+4 min | reconciler | step 7 done: delete row; history CANCELLING -> CANCELLED "seat released" | section 4 step 7 | Row deleted. Terminal failure rows are deleted with their final history row.
11. T0+31 min | partner expiry job | no hold on S1 | section 3.1 | Nothing to do.
12. T0+60 min | end | no RESERVATION row; partner S1 FREE | - | Window ends.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | T0: PENDING; T0+4 min: CANCELLING; then deleted |
| ticket-api RESERVATION_HISTORY (rows added) | none | (1) null -> PENDING "request accepted", T0; (2) PENDING -> CANCELLING "hold outcome unknown", T0+4 min; (3) CANCELLING -> CANCELLED "seat released", T0+4 min |
| ticket-api RESERVATION_LOCK | none | tx-1 created at T0; released at T0+30 s |
| partner TICKET (S1) | FREE | HELD (tx-1, expiry T0+30:00+ε) at T0; FREE at T0+4 min (cancel) |
| partner TICKET_HISTORY (rows added) | none | (1) HOLD "held until T0+30:00+ε", TICKET-API, T0; (2) CANCEL "hold outcome unknown", TICKET-API, T0+4 min |
| core-api PAYMENT | none | none (no /pay was sent) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 = 2000 | C0002 = 2000 |

### Client answers
- T0+30 s: HTTP 503, errorCode 20404, transactionId tx-1, body `{success: false, errorCode: 20404, transactionId: tx-1}`. Section 3.5 lists this as a definite failure. See G2.

### Final state
The hold reached the partner but its answer was lost. The client was told 503 20404 and the reconciler cancelled the row at T0+4 min as "hold outcome unknown". The partner released the seat through the cancel. Nothing was paid, the row is deleted, and the seat is FREE.

### Invariants
- I1 PASS: no sale.
- I2 PASS (vacuous): nothing was debited.
- I3 PASS: the hold was cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS (vacuous): no payment was attempted; the seat was released anyway.
- I5 PASS: every change of the reservation and the partner ticket has a section 3.4 reason.
- I6 PASS (literal): the client got 503 20404, which section 3.5 lists as a definite failure with transactionId. See G2 for the mismatch with the actual state.
- I7 PASS: no DB transaction spans the hold call; the write of PENDING is before it.
- I8 PASS: no repeat in this scenario.
- I9 PASS: the answer is a definite failure, and no money was debited.
- I10 PASS: the row was settled at T0+4 min; the lock was released at T0+30 s.

### Plan gaps
- G2: contradiction between section 4 step 4 and section 3.5. Step 4 answers 503 20404 when the hold outcome is unknown (row stays PENDING, seat may be held). Section 3.5 lists 503 20404 as a definite failure, and reserves 202 20999 for "outcome pending (reconciler will settle it)", which is exactly this case. Assumption: I applied the specific step 4 rule (503 20404 with transactionId). The client is therefore told a definite failure while the partner still holds the seat for tx-1 until the reconciler cancels it. No invariant fails, because no money moved, but a client that retries after 503 gets a 202 from step 3 for the same user. The plan should choose one answer (probably 202 20999).

### Verdict
DEFECT. The only reason is G2, a contradiction between step 4 and section 3.5 on the answer to an unknown hold outcome.

---

## S15 Token expires during the purchase

### Steps
1. T0+89 min 59 s | client | `POST /reservation` E2/S1, user 2000, card C0002 | section 4 step 1 | Token valid until T0+90 min: check passes. Pre-check OK.
2. T0+89 min 59 s | ticket-api | insert `RESERVATION_LOCK` (2000, E2), tx-1 | section 4 step 2 | Taken.
3. T0+89 min 59 s | ticket-api | insert `RESERVATION` PENDING, history null -> PENDING "request accepted" | section 4 step 3 | OK.
4. T0+89 min 59 s | ticket-api to partner | `POST /hold` S1, tx-1 | section 3.1 | Seat FREE -> HELD, `HOLD_EXPIRES_AT` = T0+119 min 59 s. TICKET_HISTORY HOLD. 200 HELD.
5. T0+89 min 59 s | ticket-api | status HELD, history "seat held until T0+119 min 59 s" | section 4 step 4 | OK.
6. T0+90 min+ (token expired at this call, per the scenario; see G1) | ticket-api to core | `POST /pay` 2000 HUF, card C0002, tx-1 | section 3.2 | Token expired: 401 10051. Not stored: no PAYMENT row, no lock, no debit.
7. T0+90 min+ | ticket-api | status HELD -> CANCELLING, history "payment rejected 10051" | section 4 step 5 (definite rejection) | OK.
8. T0+90 min+ | ticket-api to partner | `POST /cancel` S1, tx-1, reason "payment rejected 10051" | section 4 step 7 | Partner reachable. HOLD_TX_ID = tx-1: clear hold. TICKET_HISTORY CANCEL "payment rejected 10051". 200 FREE.
9. T0+90 min+ | ticket-api | delete row; history CANCELLING -> CANCELLED "seat released" | section 4 step 7 | Row deleted.
10. T0+90 min+ | ticket-api | answer 401 10051; step 9: release lock tx-1 | section 4 step 5, section 3.5 | Answer given.
11. T0+91 min to T0+149 min 59 s | reconciler, expiry job | no non-terminal row; no hold | section 5, section 3.1 | Nothing to do. Window ends at T0+149 min 59 s.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | T0+89:59: PENDING -> HELD -> CANCELLING (T0+90 min+) -> deleted |
| ticket-api RESERVATION_HISTORY (rows added) | none | (1) null -> PENDING "request accepted"; (2) PENDING -> HELD "seat held until T0+119:59"; (3) HELD -> CANCELLING "payment rejected 10051"; (4) CANCELLING -> CANCELLED "seat released". All tx-1. |
| ticket-api RESERVATION_LOCK | none | tx-1 created at T0+89:59; released at the end of the request |
| partner TICKET (S1) | FREE | HELD (tx-1, expiry T0+119:59) -> FREE (cancel) |
| partner TICKET_HISTORY (rows added) | none | (1) HOLD "held until T0+119 min 59 s", TICKET-API; (2) CANCEL "payment rejected 10051", TICKET-API |
| core-api PAYMENT | none | none (401 10051 is not stored) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 = 2000 | C0002 = 2000 |

### Client answers
- T0+90 min+: HTTP 401, errorCode 10051, transactionId tx-1, body `{success: false, errorCode: 10051, transactionId: tx-1}`.

### Final state
The token passed the first check and expired before /pay. Core-api rejected the payment with 10051 and stored nothing. The request cancelled its own hold in the same flow. The seat is FREE, the row is deleted, and the card balance is unchanged.

### Invariants
- I1 PASS: no sale.
- I2 PASS (vacuous): nothing was debited.
- I3 PASS: the hold was cleared at once by the cancel, well before its expiry at T0+119:59.
- I4 PASS: the seat held for tx-1, whose payment was definitely rejected, was released by cancel.
- I5 PASS: every change has a section 3.4 reason.
- I6 PASS: the client got 401 10051 with transactionId, which section 3.5 allows.
- I7 PASS: each write is separate; the hold and cancel calls are outside transactions.
- I8 PASS: no repeat in this scenario; nothing was debited.
- I9 PASS: 401 is a definite failure and nothing was debited.
- I10 PASS: the row was deleted in the same request; the lock was released in the same request.

### Plan gaps
- G1: the scenario places the /pay call after the token expiry (T0+90 min), but the token was checked at T0+89 min 59 s. Section 7 gives answer times, not the time between calls, so the plan does not allow this placement. Assumption: the /pay call is sent after T0+90 min, as the scenario says.

### Verdict
DEFECT. No invariant fails. The only reason is G1.

---

## Gap list

- G1 (simulation convention, section 7): the plan fixes answer times but not the time between two calls. Scenarios that place a call relative to an outage or to another request (S11 confirm, S12 cancel, S13 R2 arrival, S15 /pay) cannot be derived from the plan. Each was simulated with the timing that the scenario names. A literal "answers at once" reading gives different outcomes: S11 confirm succeeds, S12 cancel succeeds, S13 R2 gets 200 with R1's reservation, S15 token still valid at /pay. All of these outcomes also pass the invariants. Fix: add an inter-call latency or a timeline rule to section 7.
- G2 (plan.md section 4 step 4 vs section 3.5): an unknown hold outcome answers 503 20404, which section 3.5 defines as a definite failure. Section 3.5 reserves 202 20999 for a pending outcome that the reconciler settles, which is this case. No invariant fails, but the client is told a definite failure while the seat is still held.

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S11 Partner down at confirm, seat still free | DEFECT | none | 1 (G1) |
| S12 Payment rejected, partner down at cancel | DEFECT | none | 1 (G1) |
| S13 Double click | DEFECT | none | 1 (G1) |
| S14 Hold answer lost | DEFECT | none | 1 (G2) |
| S15 Token expires during the purchase | DEFECT | none | 1 (G1) |
