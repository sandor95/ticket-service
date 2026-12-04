# FEAT-01 validation round 4, reviewer C: S12 to S16

Basis: [plan.md](../plan.md) version 4 (sections 1 to 7) and [scenarios.md](../scenarios.md). Times are relative to `T0`. Simulation conventions of plan.md section 7: successful calls and local steps take no time, a read timeout takes 30 s, the reconciler and the expiry job run at every full minute, an outage "from A to B" includes A and excludes B.

Transaction ids are generated per client request (section 2.3). Names used here: `tx-1000` (S12), `tx-A` and `tx-B` (S13), `tx-2000` (S14, S15). `RID-1` is the partner's generated `RESERVATION_ID`.

---

## S12 Payment rejected, partner down at cancel

### Steps
1. T0, client to main-api to ticket-api: `POST /reservation`, user 1000, `E2/S1`, card `C0001`. Ticket-api creates `tx-1000`. Section 4, start.
2. T0, ticket-api to core-api: token check. Token valid (`NOW() < T0+90 min`). Section 4 step 1.
3. T0, ticket-api to partner pre-check (`GET /getEvents`, `GET /getEvent/E2`): event not started, price 2000 HUF, currency HUF. Section 4 step 1.
4. T0, ticket-api: insert `RESERVATION_LOCK` (1000, E2, `tx-1000`). Section 4 step 2.
5. T0, ticket-api: insert `RESERVATION` `PENDING`, amount 2000, HUF; history `null -> PENDING` "request accepted". Section 4 step 3.
6. T0, ticket-api to partner hold: `HOLD_TX_ID = tx-1000`, `HOLD_EXPIRES_AT = T0+30 min`, `TICKET_HISTORY` `HOLD` "held until T0+30 min"; answer 200 `HELD`. Row to `HELD`, history `PENDING -> HELD` "seat held until T0+30 min". Section 4 step 4. The outage is tied to the cancel call (scenario wording, section 7), so the hold is not affected.
7. T0, ticket-api to core-api `/pay` (2000 HUF, user 1000, card `C0001`, balance 1000). Core: no `PAYMENT`, no lock, card owned, not expired, currency matches, balance 1000 lower than 2000: rule 10101. Stores `PAYMENT` `REJECTED` with `ERROR_CODE` 10101, releases its lock. Answer 400 10101. Section 3.2, section 3.3 definite rejection.
8. T0, ticket-api: row `HELD -> CANCELLING`, history "payment rejected 10101", `UPDATED_AT = T0`. Section 4 step 5, definite rejection.
9. T0, ticket-api to partner cancel (reason "payment rejected 10101"): partner unreachable for ticket-api, the call times out at T0+30 s. Unknown: row stays `CANCELLING`, no write. Section 4 step 7, section 3.3.
10. T0+30 s, ticket-api: step 5 answer is sent, 400 10101 with `transactionId`. Step 9: release `RESERVATION_LOCK` `tx-1000`. Section 4 step 9.
11. T0+1, T0+2, T0+3 min, reconciler: row `UPDATED_AT = T0` is not older than 3 min (strict). Skipped. Section 5, section 7.
12. T0+4 min, reconciler: row is older than 3 min. `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Status `CANCELLING`, step 7: partner unreachable, timeout at T0+4:30, unknown, row stays `CANCELLING`. Section 5 table.
13. T0+8, T0+12, ..., T0+44 min, reconciler (11 rounds in total including step 12): each round picks the row (age exactly 4 min at each round, which is over 3 min), `ATTEMPTS` increments, `UPDATED_AT` is set to the round's time, partner cancel times out (partner still unreachable before T0+45). Row stays `CANCELLING`. The rounds at T0+5, T0+6, T0+7, T0+9, T0+10, T0+11 are skipped (age 1 to 3 min).
14. T0+30 min, partner expiry job (also runs at T0+1 to T0+29, nothing due then): `SOLD_TX_ID` null and `HOLD_EXPIRES_AT <= NOW()`: clears hold of `tx-1000`, `TICKET_HISTORY` `EXPIRE` "hold expired at T0+30 min", caller `EXPIRY_JOB`. The seat is `FREE`. Section 3.1 expiry job, section 3.4.
15. T0+48 min, reconciler (12th attempt, `ATTEMPTS = 12`, `UPDATED_AT = T0+48`): partner reachable (outage ended at T0+45). Partner cancel for `tx-1000`: no hold of this transaction, answer 200 `NOTHING_TO_CANCEL`, no partner history row. Step 7: in one transaction, history `CANCELLING -> CANCELLED` "nothing to release" and delete the row. Section 3.1 cancel, section 4 step 7.
16. T0+48 to T0+60 min: no reconciler or expiry effect (no row, no lock, no hold).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (row `tx-1000` created at T0, deleted at T0+48 min) |
| ticket-api RESERVATION_HISTORY (rows added) | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> CANCELLING` "payment rejected 10101" (T0); `CANCELLING -> CANCELLED` "nothing to release" (T0+48 min) |
| ticket-api RESERVATION_LOCK | none | none (taken at T0, released at T0+30 s) |
| partner TICKET `E2/S1` (hold/sold) | FREE | HELD (`HOLD_TX_ID = tx-1000`, `HOLD_EXPIRES_AT = T0+30 min`) from T0; FREE (hold cleared) from T0+30 min; `SOLD_TX_ID` null throughout |
| partner TICKET_HISTORY (rows added) | none | 2 rows: `HOLD` tx-1000 "held until T0+30 min" (T0, caller `TICKET-API`); `EXPIRE` tx-1000 "hold expired at T0+30 min" (T0+30 min, caller `EXPIRY_JOB`). The cancel at T0+48 min added no row (`NOTHING_TO_CANCEL`) |
| core-api PAYMENT | none | 1 row: `tx-1000`, `REJECTED`, `ERROR_CODE` 10101, user 1000, card `C0001`, 2000 HUF |
| core-api PAYMENT_LOCK | none | none (taken and released within the `/pay` call) |
| card balances | `C0001` 1000 HUF | `C0001` 1000 HUF (no debit) |

### Client answers
- T0+30 s: HTTP 400, `errorCode` 10101, `transactionId` `tx-1000`, body `{success: false, errorCode: 10101, transactionId: tx-1000}`.

### Final state
The payment was rejected and never debited. The partner seat stayed `HELD` for `tx-1000` from T0 to T0+30 min, because the cancel never reached the partner during the outage. The expiry job released it at T0+30 min. The reconciler's cancel at T0+48 min found nothing to release, and the reservation row was deleted with its final history row. The seat is `FREE`, no lock remains, the card balance is unchanged.

### Invariants
- I1 PASS: the seat was never sold.
- I2 PASS: no debit for `tx-1000`; the outcome is a rejection, and balance stays 1000 HUF.
- I3 PASS: the hold was cleared at T0+30 min, which is the expiry instant (within 60 s).
- I4 PASS: the seat held for `tx-1000` (payment definitely rejected) was released by expiry at T0+30 min; the cancel was unreachable, so expiry is the release path the plan allows.
- I5 PASS: all 4 reservation changes and both partner ticket changes have history rows with the section 3.4 reasons.
- I6 PASS: the only client answer is 400 10101 with `transactionId`, as section 4 step 5 and section 3.5 define.
- I7 PASS: each step runs in its own transaction; the cancel call that times out holds no database transaction.
- I8 PASS: no call was repeated with the same transaction id.
- I9 PASS: after the 400 answer the transaction was never debited.
- I10 PASS: the row reached a terminal state at T0+48 min, after the partner was reachable again; the lock was released at T0+30 s.

### Plan gaps
none

### Verdict
CORRECT

---

## S13 Double click

### Steps
1. T0, client to ticket-api: request A, user 2000, `E2/S1`, card `C0002`. Token valid, pre-check passes (2000 HUF). Section 4 steps 1.
2. T0, ticket-api: lock `RESERVATION_LOCK` (2000, E2, `tx-A`). Insert `RESERVATION` `PENDING`, history `null -> PENDING` "request accepted". Section 4 steps 2 and 3.
3. T0, ticket-api to partner hold: `HOLD_TX_ID = tx-A`, `HOLD_EXPIRES_AT = T0+30 min`, `TICKET_HISTORY` `HOLD`; 200 `HELD`. Row `PENDING -> HELD`. Section 4 step 4.
4. T0, ticket-api to core-api `/pay` (2000 HUF, card `C0002`): call takes 2 s (scenario duration, section 7). Core takes `PAYMENT_LOCK` `tx-A` for the duration.
5. T0+50 ms, client to ticket-api: request B, same user, same request, new `tx-B`. Step 1: token valid, pre-check passes. Step 2: `RESERVATION_LOCK` (2000, E2) is taken by `tx-A`: answer 409 20012, nothing else changes. No row is created, so step 3 is not reached; the answer has no `transactionId` (section 3.5: `transactionId` only for a row created by the request or found in step 3). Step 9: nothing to release for `tx-B`. Section 4 step 2.
6. T0+2 s, core-api: `/pay` for `tx-A` succeeds. Debits 2000 from `C0002` (balance 0), stores `PAYMENT` `PAID`, releases `PAYMENT_LOCK`. Answer 200. Section 3.2.
7. T0+2 s, ticket-api: row `HELD -> PAID`, history "payment accepted". Section 4 step 5.
8. T0+2 s, ticket-api to partner confirm (`tx-A`): `HOLD_TX_ID = tx-A`, hold not past expiry, so sell: `SOLD_TX_ID = tx-A`, new `RESERVATION_ID` `RID-1`, hold cleared, `TICKET_HISTORY` `CONFIRM` "sold". Answer 200 `SOLD`. Section 3.1 confirm.
9. T0+2 s, ticket-api: row `PAID -> CONFIRMED`, history "sale confirmed RID-1", `PARTNER_RESERVATION_ID` stored. Answer 200 to the client. Section 4 step 6.
10. T0+2 s, ticket-api: release the lock of `tx-A`. Section 4 step 9.
11. T0+1 min to T0+60 min, reconciler and expiry job: the only row is terminal, no lock exists, no hold is pending. No effect. Section 5, section 3.1.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | `tx-A` `CONFIRMED`, `PARTNER_RESERVATION_ID` `RID-1`, `ATTEMPTS = 0` (terminal, kept) |
| ticket-api RESERVATION_HISTORY (rows added) | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment accepted" (T0+2 s); `PAID -> CONFIRMED` "sale confirmed RID-1" (T0+2 s) |
| ticket-api RESERVATION_LOCK | none | none (`tx-A` lock released at T0+2 s; `tx-B` never inserted one) |
| partner TICKET `E2/S1` (hold/sold) | FREE | SOLD: `SOLD_TX_ID = tx-A`, `RESERVATION_ID = RID-1`, hold cleared |
| partner TICKET_HISTORY (rows added) | none | 2 rows: `HOLD` tx-A "held until T0+30 min" (T0); `CONFIRM` tx-A "sold" (T0+2 s) |
| core-api PAYMENT | none | 1 row: `tx-A` `PAID`, user 2000, card `C0002`, 2000 HUF |
| core-api PAYMENT_LOCK | none | none (`tx-A` taken at T0, removed at T0+2 s) |
| card balances | `C0002` 2000 HUF | `C0002` 0 HUF |

### Client answers
- Request B, T0+50 ms: HTTP 409, `errorCode` 20012, no `transactionId`, body `{success: false, errorCode: 20012}`.
- Request A, T0+2 s: HTTP 200, body `{success: true, transactionId: tx-A, eventName, seatCode: S1, startTime, endTime}` (event data from the pre-check).

### Final state
One purchase happened. `tx-A` is `CONFIRMED` with `RID-1`, the seat is sold to `tx-A`, and 2000 HUF was debited once from `C0002`. Request B was refused at the lock and never reached the partner or core-api. No row, lock or money belongs to `tx-B`.

### Invariants
- I1 PASS: the seat was sold once, to `tx-A`.
- I2 PASS: the single debit of `tx-A` ends in the sale of `S1` to `tx-A`.
- I3 PASS: the hold was consumed by the sale before its expiry.
- I4 PASS: no failed payment, so no hold had to be released.
- I5 PASS: each status change and each partner ticket change has a history row with a section 3.4 reason.
- I6 PASS: success only for `CONFIRMED`; the 409 20012 answer follows the section 3.5 table.
- I7 PASS: no database transaction spans the `/pay` or partner calls.
- I8 PASS: request B has its own transaction id and is refused before any debit or sale; no debit or sale happens twice.
- I9 PASS: `tx-B` got a definite failure and was never debited.
- I10 PASS: the row reached `CONFIRMED` at T0+2 s and the lock was released at T0+2 s.

### Plan gaps
none

Observation, not a gap: the same user sees a definite failure (409 20012, section 3.5) for request B while `tx-A` succeeds. Section 4 step 2 and section 3.5 specify this answer, so it is not a plan gap.

### Verdict
CORRECT

---

## S14 Hold answer lost

### Steps
1. T0, client to ticket-api: user 2000, `E2/S1`, card `C0002`, transaction `tx-2000`. Token valid, pre-check passes. Section 4 step 1.
2. T0, ticket-api: lock `RESERVATION_LOCK` (2000, E2, `tx-2000`); insert `RESERVATION` `PENDING`, history `null -> PENDING` "request accepted". Section 4 steps 2 and 3.
3. T0, ticket-api to partner hold: the partner stores `HOLD_TX_ID = tx-2000`, `HOLD_EXPIRES_AT = T0+30 min`, `TICKET_HISTORY` `HOLD` "held until T0+30 min". The answer is lost; ticket-api's read timeout fires at T0+30 s. Unknown outcome (timeout). Section 3.3, section 4 step 4.
4. T0+30 s, ticket-api: row stays `PENDING` (no write, `UPDATED_AT = T0`). Answer 503 20404 with `transactionId`. Step 9: release lock `tx-2000`. Section 4 step 4, section 3.5.
5. T0+1, T0+2, T0+3 min, reconciler: `UPDATED_AT = T0` is not older than 3 min. Skipped. Section 5.
6. T0+4 min, reconciler: row older than 3 min. `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Status `PENDING -> CANCELLING`, history "hold outcome unknown". Step 7: partner cancel with reason "hold outcome unknown". Partner reachable, `HOLD_TX_ID = tx-2000`: clears the hold, `TICKET_HISTORY` `CANCEL` "hold outcome unknown", answer 200 `FREE`. Row `CANCELLING -> CANCELLED`, history "seat released", row deleted in the same transaction. Section 5, section 4 step 7, section 3.1 cancel.
7. T0+4 min to T0+60 min, reconciler and expiry job: no row, no lock, no hold. The expiry job never sees the hold (it was cleared at T0+4 min, before its expiry at T0+30 min). No effect. Section 3.1, section 5.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (row `tx-2000` `PENDING` from T0 to T0+4 min, deleted at T0+4 min) |
| ticket-api RESERVATION_HISTORY (rows added) | none | 3 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> CANCELLING` "hold outcome unknown" (T0+4 min); `CANCELLING -> CANCELLED` "seat released" (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | none (taken at T0, released at T0+30 s) |
| partner TICKET `E2/S1` (hold/sold) | FREE | HELD (`HOLD_TX_ID = tx-2000`) from T0; FREE from T0+4 min |
| partner TICKET_HISTORY (rows added) | none | 2 rows: `HOLD` tx-2000 "held until T0+30 min" (T0, caller `TICKET-API`); `CANCEL` tx-2000 "hold outcome unknown" (T0+4 min, caller `TICKET-API`) |
| core-api PAYMENT | none | none (`/pay` never called) |
| core-api PAYMENT_LOCK | none | none |
| card balances | `C0002` 2000 HUF | `C0002` 2000 HUF |

### Client answers
- T0+30 s: HTTP 503, `errorCode` 20404, `transactionId` `tx-2000`, body `{success: false, errorCode: 20404, transactionId: tx-2000}`.

### Final state
The partner had stored a hold that the client never learned about. The payment was never attempted. The reconciler cancelled the hold at T0+4 min, which released the seat, and it deleted the reservation row with its final history row. The seat is `FREE`, no lock or payment exists, and the card balance is unchanged.

### Invariants
- I1 PASS: the seat was never sold.
- I2 PASS: no debit and no `PAYMENT` row for `tx-2000`.
- I3 PASS: the hold was cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the hold of `tx-2000` (outcome unknown, no payment) was released by cancel at T0+4 min.
- I5 PASS: all reservation and partner ticket changes have history rows with section 3.4 reasons.
- I6 PASS: the client got 503 20404 with `transactionId`, as section 3.5 defines for a definite failure.
- I7 PASS: the hold call held no database transaction; each reconciler step ran in its own transaction.
- I8 PASS: no call was repeated with the same transaction id.
- I9 PASS: after the 503 answer `tx-2000` was never debited.
- I10 PASS: the row reached a terminal state at T0+4 min with all services reachable; the lock was released at T0+30 s.

### Plan gaps
none

### Verdict
CORRECT

---

## S15 Token expires during the purchase

### Steps
1. T0+89 min 59 s, client to ticket-api: user 2000, `E2/S1`, card `C0002`, transaction `tx-2000`. Section 4, start.
2. T0+89 min 59 s, ticket-api to core-api: token check. `NOW() < T0+90 min`, so the token is valid. Section 4 step 1.
3. T0+89 min 59 s, ticket-api: pre-check passes. Section 4 step 1.
4. Same instant, ticket-api: lock `RESERVATION_LOCK` (2000, E2, `tx-2000`); insert `RESERVATION` `PENDING`, history `null -> PENDING` "request accepted". Section 4 steps 2 and 3.
5. Token check, pre-check and hold together take 1 s (scenario duration), so the hold completes at T0+90 min. Partner: `HOLD_TX_ID = tx-2000`, `HOLD_EXPIRES_AT` = partner `NOW()` at the hold + 30 min (about T0+120 min; the exact instant lies inside the 1 s window and changes no outcome), `TICKET_HISTORY` `HOLD`. Answer 200 `HELD`. Row `PENDING -> HELD`, history "seat held until <HOLD_EXPIRES_AT>". Section 4 step 4, section 3.4.
6. T0+90 min, ticket-api to core-api `/pay` (2000 HUF, card `C0002`). Core checks the token first: `NOW() >= T0+90 min`, so expired: 401 10051. Not stored (section 3.2 token errors). Section 3.2.
7. T0+90 min, ticket-api: definite rejection (401 with 10051). Row `HELD -> CANCELLING`, history "payment rejected 10051", `UPDATED_AT = T0+90 min`. Section 4 step 5, section 3.3.
8. T0+90 min, ticket-api to partner cancel (reason "payment rejected 10051"): partner reachable, `HOLD_TX_ID = tx-2000`: clears the hold, `TICKET_HISTORY` `CANCEL` "payment rejected 10051", answer 200 `FREE`. Row `CANCELLING -> CANCELLED`, history "seat released", row deleted in the same transaction. Section 4 step 7, section 3.1.
9. T0+90 min, ticket-api: step 5 answer 401 with 10051 and `transactionId`. Step 9: release lock `tx-2000`. Section 4 steps 5 and 9.
10. T0+90 min to T0+150 min (window end: 60 min after the first event), reconciler and expiry job: no row, no lock, no hold. No effect.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (row `tx-2000` from T0+89 min 59 s to T0+90 min, deleted) |
| ticket-api RESERVATION_HISTORY (rows added) | none | 4 rows: `null -> PENDING` "request accepted" (T0+89 min 59 s); `PENDING -> HELD` "seat held until <HOLD_EXPIRES_AT>" (T0+90 min); `HELD -> CANCELLING` "payment rejected 10051" (T0+90 min); `CANCELLING -> CANCELLED` "seat released" (T0+90 min) |
| ticket-api RESERVATION_LOCK | none | none (taken at T0+89 min 59 s, released at T0+90 min) |
| partner TICKET `E2/S1` (hold/sold) | FREE | HELD (`HOLD_TX_ID = tx-2000`) from the hold; FREE after the cancel at T0+90 min |
| partner TICKET_HISTORY (rows added) | none | 2 rows: `HOLD` tx-2000 "held until <HOLD_EXPIRES_AT>" (caller `TICKET-API`); `CANCEL` tx-2000 "payment rejected 10051" (T0+90 min, caller `TICKET-API`) |
| core-api PAYMENT | none | none (token errors are not stored) |
| core-api PAYMENT_LOCK | none | none (no lock taken: the token check comes first) |
| card balances | `C0002` 2000 HUF | `C0002` 2000 HUF |

### Client answers
- T0+90 min: HTTP 401, `errorCode` 10051, `transactionId` `tx-2000`, body `{success: false, errorCode: 10051, transactionId: tx-2000}`.

### Final state
The token expired between the hold and the payment, so core-api refused the payment without storing anything. The seat was released by cancel in the same minute. The reservation row was deleted with its final history row. The seat is `FREE`, no lock or payment remains, and the card balance is unchanged.

### Invariants
- I1 PASS: the seat was never sold.
- I2 PASS: no debit for `tx-2000`.
- I3 PASS: the hold was cleared at T0+90 min, about 30 min before its expiry.
- I4 PASS: the hold of `tx-2000` (payment definitely failed) was released by cancel.
- I5 PASS: every reservation and partner ticket change has a history row with a section 3.4 reason.
- I6 PASS: the client got 401 10051 with `transactionId`, as section 3.5 defines.
- I7 PASS: no database transaction spans the core or partner calls.
- I8 PASS: no call was repeated.
- I9 PASS: after the 401 answer `tx-2000` was never debited.
- I10 PASS: the row reached a terminal state at T0+90 min with all services reachable; the lock was released at the same time.

### Plan gaps
none

### Verdict
CORRECT

---

## S16 Event already started

### Steps
1. T0, client to ticket-api: user 2000, `E1/S1`, card `C0002`. Section 4, start. No transaction id is created yet.
2. T0, ticket-api to core-api: token check, valid. Section 4 step 1.
3. T0, ticket-api to partner pre-check (`GET /getEvents`, `GET /getEvent/E1`): `E1` started at T0 minus 30 days, so `START_TIME <= NOW()`. Answer 400 20011. Section 4 step 1.
4. T0, ticket-api: request ends at step 1. Steps 2 to 9 are not reached: no lock, no `RESERVATION` row, no hold, no `/pay`, no partner write. Section 4 step 1.
5. T0 to T0+60 min, reconciler and expiry job: nothing exists to act on. No effect.

Assumption (plan gap check): section 4 step 1 lists "unknown event 20001; started 20011; unknown seat 20002" in that order, so the started check comes before the seat check. The initial state does not say whether `E1` has a seat `S1`; with the started check first, the answer is 20011 either way.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none |
| ticket-api RESERVATION_HISTORY (rows added) | none | none |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET `E1/S1` (hold/sold) | unchanged (not in the initial state) | unchanged |
| partner TICKET_HISTORY (rows added) | none | none |
| core-api PAYMENT | none | none |
| core-api PAYMENT_LOCK | none | none |
| card balances | `C0002` 2000 HUF | `C0002` 2000 HUF |

### Client answers
- T0: HTTP 400, `errorCode` 20011, no `transactionId` (no `RESERVATION` row exists for the request, section 3.5), body `{success: false, errorCode: 20011}`.

### Final state
The request was refused at the pre-check because `E1` had already started. Nothing was written in any store, no money moved, and no reservation row or lock exists.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit.
- I3 PASS: no hold was created.
- I4 PASS: no hold exists.
- I5 PASS: no state changed, so no history row is needed.
- I6 PASS: the client got 400 20011, as section 3.5 defines for a definite failure without a row.
- I7 PASS: the pre-check is a remote read without a database transaction.
- I8 PASS: no call was repeated.
- I9 PASS: no transaction was debited.
- I10 PASS: no non-terminal row or lock was created.

### Plan gaps
none

### Verdict
CORRECT

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S12 Payment rejected, partner down at cancel | CORRECT | none | 0 |
| S13 Double click | CORRECT | none | 0 |
| S14 Hold answer lost | CORRECT | none | 0 |
| S15 Token expires during the purchase | CORRECT | none | 0 |
| S16 Event already started | CORRECT | none | 0 |
