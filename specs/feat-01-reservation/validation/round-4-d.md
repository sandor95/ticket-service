# FEAT-01 validation round 4-d: scenarios S17 to S21

Source of rules: [plan.md](../plan.md) version 4. Scenarios: [scenarios.md](../scenarios.md).

Conventions used throughout (plan.md section 7): local steps and successful calls take no time; a call that times out or cannot reach its target (outage) takes the 30 s read timeout; the reconciler and the partner expiry job run at every full minute after `T0`; the reconciler picks a row when `UPDATED_AT < NOW() - 3 min` (strict). Transaction ids: `tx-<scenario>` for the client request, as named in each scenario.

---

## S17 Refund fails at first

### Steps
1. `T0`, client: user 2000 `POST /reservation` for `E2/S1` with `C0002`. ticket-api step 1: token valid (`NOW < T0+90`), pre-check `GET /getEvents`, `GET /getEvent/E2/S1` succeed (price 2000 HUF, currency HUF, `reserved` false, not used). Plan 4 step 1.
2. `T0`, ticket-api: insert `RESERVATION_LOCK` (2000, E2, tx-17). Free, taken. Plan 4 step 2.
3. `T0`, ticket-api: insert `RESERVATION` `PENDING` (tx-17, 2000 HUF, `C0002`); history `null -> PENDING` "request accepted". Plan 4 step 3, 3.4.
4. `T0`, ticket-api to partner: `POST /hold` (TICKET-API, tx-17). Partner: `S1` FREE, sets hold, `HOLD_EXPIRES_AT = T0+30`, history `HOLD` "held until T0+30min". 200 `HELD`. Ticket-api: `PENDING -> HELD`, history "seat held until T0+30min", stores `HOLD_EXPIRES_AT`. Plan 4 step 4, 3.1.
5. `T0`, ticket-api to core-api: `POST /pay` (tx-17, 2000 HUF). Core: card `C0002` owned by user 2000, valid, balance 2000 >= 2000; debit to 0; `PAYMENT` tx-17 `PAID`; `PAYMENT_LOCK` released. 200. Ticket-api: `HELD -> PAID`, history "payment accepted". Plan 4 step 5, 3.2.
6. `T0`, ticket-api to partner: `POST /confirm` (tx-17). The partner is unreachable for ticket-api (outage starts with this call). The call fails as a timeout after 30 s, so the answer is unknown (3.3). The row stays `PAID`. Plan 4 step 6. Note: an unreachable call is treated as a timeout of 30 s (plan 7); a 10 s connect timeout would only move the 202 earlier and no invariant depends on it.
7. `T0+30 s`, ticket-api: step 6 unknown, answer 202 `20999`, tx-17. Step 9: release own lock (tx-17). Plan 4 steps 6, 9.
8. `T0+1 min`, `T0+2 min`, `T0+3 min`, reconciler: the row's `UPDATED_AT = T0` is not older than 3 min (at `T0+3` the age is exactly 3 min, not strictly older). No locks to delete. Plan 5, 7.
9. `T0+4`, reconciler: row picked, `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0+4`. `PAID`: step 6, confirm to partner, unreachable, 30 s timeout, unknown, row stays `PAID`. Plan 5 (PAID row), 4 step 6.
10. `T0+8, +12, +16, +20, +24, +28, +32, +36`, reconciler: the row is picked every 4 min (age 4 min > 3 min); each confirm times out; `ATTEMPTS` 2 to 9; no status change. Plan 5.
11. `T0+30`, partner expiry job: `S1` has `SOLD_TX_ID` null and `HOLD_EXPIRES_AT = T0+30 <= NOW`. Clears hold (tx-17); history `EXPIRE` (caller EXPIRY_JOB) "hold expired at T0+30min". Plan 3.1 expiry, 3.4. Not affected by the ticket-api outage.
12. `T0+35`, OTHER-RESELLER: `POST /hold` (tx-other). `S1` FREE. Hold set, `HOLD_EXPIRES_AT = T0+65`, history `HOLD` "held until T0+65min". 200 `HELD`. Plan 3.1.
13. `T0+35`, OTHER-RESELLER: `POST /confirm` (tx-other). Own hold not past expiry: sell, `SOLD_TX_ID = tx-other`, new `RESERVATION_ID` (RID-other), hold cleared, history `CONFIRM` "sold". 200 `SOLD`. Plan 3.1, 3.4.
14. `T0+36`, reconciler: row picked (age 4 min since `T0+32`), `ATTEMPTS` 8 -> 9. Partner still unreachable for ticket-api (outage to `T0+40` exclusive): timeout, stays `PAID`. Plan 5.
    Attempt count: picks at T0+4 (1), +8 (2), +12 (3), +16 (4), +20 (5), +24 (6), +28 (7), +32 (8), +36 (9), +40 (10).
15. `T0+40`, reconciler: row picked (`ATTEMPTS` 10, `UPDATED_AT = T0+40`). Partner reachable (outage excludes `T0+40`). Confirm tx-17: `SOLD_TX_ID = tx-other`, so 422 `90010`; partner history `CONFIRM_REJECTED` (TICKET-API, tx-17) "seat sold to another transaction". Ticket-api: `PAID -> REFUND_PENDING`, history "confirm rejected 90010", `UPDATED_AT = T0+40`. Plan 5 (PAID -> step 6), 4 step 6 (definite rejection -> step 8), 3.3.
16. `T0+40`, reconciler, step 8: core refund (tx-17). Core is unreachable for ticket-api from `T0+40` (inclusive): 30 s timeout, unknown, row stays `REFUND_PENDING`. Plan 4 step 8, 3.3.
17. `T0+44`, reconciler: picked (age 4 min since `T0+40`), `ATTEMPTS` 11. `REFUND_PENDING`: refund, core still unreachable (outage to `T0+50`), timeout, stays. Plan 5.
18. `T0+48`, reconciler: picked, `ATTEMPTS` 12. Refund, core still unreachable, timeout, stays. Plan 5.
19. `T0+52`, reconciler: picked, `ATTEMPTS` 13. Refund, core reachable: `PAID` -> credit 2000 to `C0002`, `PAYMENT` `REFUNDED`, 200. Ticket-api: row deleted in the same transaction as history `REFUND_PENDING -> REFUNDED` "payment refunded". Plan 4 step 8, 5, 3.4, 2.3.
20. `T0+52` to `T0+60`: nothing else; no rows, no locks. Window end.

### State changes

| store | before | after |
|---|---|---|
| ticket-api RESERVATION (tx-17) | none | `PENDING` (T0) -> `HELD` (T0, `HOLD_EXPIRES_AT` T0+30) -> `PAID` (T0) -> `REFUND_PENDING` (T0+40, `ATTEMPTS` 10) -> row deleted (T0+52, `ATTEMPTS` 13) |
| ticket-api RESERVATION_HISTORY | none | (1) `null -> PENDING` "request accepted" at T0; (2) `PENDING -> HELD` "seat held until T0+30min" at T0; (3) `HELD -> PAID` "payment accepted" at T0; (4) `PAID -> REFUND_PENDING` "confirm rejected 90010" at T0+40; (5) `REFUND_PENDING -> REFUNDED` "payment refunded" at T0+52 |
| ticket-api RESERVATION_LOCK | none | tx-17 lock at T0, released at T0+30 s (step 9); none after |
| partner TICKET `S1` (of E2) | FREE | `HELD` tx-17 (T0, expires T0+30) -> FREE (T0+30, expiry job) -> `HELD` tx-other (T0+35, expires T0+65) -> `SOLD` tx-other, `RESERVATION_ID` RID-other (T0+35), hold cleared. tx-17 never sold. |
| partner TICKET_HISTORY (S1) | none | (1) `HOLD` TICKET-API tx-17 "held until T0+30min" at T0; (2) `EXPIRE` EXPIRY_JOB tx-17 "hold expired at T0+30min" at T0+30; (3) `HOLD` OTHER-RESELLER tx-other "held until T0+65min" at T0+35; (4) `CONFIRM` OTHER-RESELLER tx-other "sold" at T0+35; (5) `CONFIRM_REJECTED` TICKET-API tx-17 "seat sold to another transaction" at T0+40 |
| core-api PAYMENT (tx-17) | none | `PAID` 2000 HUF, user 2000, `C0002` (T0) -> `REFUNDED` (T0+52) |
| core-api PAYMENT_LOCK (tx-17) | none | taken and released during `/pay` at T0; none after |
| card balances | `C0002` 2000, `C0001` 1000, `C0003` 3000 | `C0002` 0 (T0) -> 2000 (T0+52); `C0001`, `C0003` unchanged |

### Client answers
- `T0+30 s`, user 2000, `E2/S1`: HTTP 202, errorCode `20999`, transactionId tx-17. (Plan 3.5: outcome pending.)

No further client request in this scenario.

### Final state
The seat `S1` is sold to tx-other (OTHER-RESELLER, RID-other). Transaction tx-17 paid 2000 HUF at `T0`, was never sold, and was refunded at `T0+52` after four failed refund attempts during the core outage; its reservation row is deleted and the core payment is `REFUNDED`. The client received 202 and no success.

### Invariants
- I1 PASS: the seat is sold once, to tx-other at `T0+35`; the confirm of tx-17 was rejected with 90010.
- I2 PASS: the debit of tx-17 (T0) ends in a refund (T0+52); tx-17 is not sold.
- I3 PASS: the hold of tx-17 expired at `T0+30` and was cleared by the job at `T0+30` (0 min after expiry). The later hold of tx-other was sold, so it is exempt.
- I4 PASS: no payment of tx-17 definitely failed; the hold was cleared at expiry anyway.
- I5 PASS: every status change of the row and every partner change has a history row with its section 3.4 reason (see the tables above).
- I6 PASS: the only client answer is 202 20999; no success was given for a non-`CONFIRMED` reservation.
- I7 PASS: every step is its own transaction; no transaction spans a remote call.
- I8 PASS: `/pay` was called once (T0); the confirm and refund were repeated (10 confirms, 4 refunds) without a second debit, sale or refund.
- I9 PASS: the answer 202 is not a definite failure, so I9 does not apply; the money of tx-17 is refunded anyway at T0+52.
- I10 PASS: the reservation reached a deleted terminal state at T0+52 while all services were reachable again (after T0+50); the lock was released at T0+30 s.

### Plan gaps
none

### Verdict
CORRECT

---

## S18 Expiry job and confirm at the same moment

Start state at `T0+30` (given): row `tx-2000` for user 2000, `E2/S1`, `PAID`, 2000 debited from `C0002`, `UPDATED_AT = T0+26`, `ATTEMPTS = 6`; partner `S1` `HELD` by tx-2000 with `HOLD_EXPIRES_AT = T0+30`; all services reachable. Assumed (not stated): no `RESERVATION_LOCK` for user 2000 / E2 (the request that created the row released it at step 9).

Both lock orders are simulated. Common first step: the reconciler and the expiry job both run at the full minute `T0+30`.

### Steps

Common:
1. `T0+30`, reconciler: row `tx-2000` picked (age 4 min > 3 min). `ATTEMPTS` 6 -> 7, `UPDATED_AT = T0+30`. Status `PAID`: step 6 (confirm). Plan 5, 4 step 6.

Order A (confirm locks first):
2. `T0+30`, reconciler to partner: `POST /confirm` (tx-2000). Partner takes the `S1` row lock first. `SOLD_TX_ID` null, `HOLD_TX_ID = tx-2000`, `HOLD_EXPIRES_AT = T0+30`: `NOW >= HOLD_EXPIRES_AT`, so the hold is past its expiry but not cleared: sell. `SOLD_TX_ID = tx-2000`, new `RESERVATION_ID` RID-18, hold cleared, history `CONFIRM` "sold after hold expiry". 200 `SOLD`. Plan 3.1, 2.2, 3.4.
3. `T0+30`, partner expiry job (same minute): `FOR UPDATE SKIP LOCKED` finds the row locked, or after the commit the row has `SOLD_TX_ID` not null; either way it is not selected. No `EXPIRE` row. Plan 3.1 expiry.
4. `T0+30`, ticket-api: confirm success, `PAID -> CONFIRMED`, history "sale confirmed RID-18", stores `PARTNER_RESERVATION_ID` = RID-18. Plan 5 (PAID row), 4 step 6 success.
5. `T0+30` to `T0+90`: row is terminal `CONFIRMED`, keeps its seat key; no lock; nothing else happens. Plan 2.3.

Order B (expiry job locks first):
2. `T0+30`, partner expiry job: takes the `S1` row lock first (`SKIP LOCKED`, not locked). `SOLD_TX_ID` null and `HOLD_EXPIRES_AT <= NOW`: clears the hold, history `EXPIRE` (caller EXPIRY_JOB, tx-2000) "hold expired at T0+30min". Commit. Plan 3.1 expiry, 3.4.
3. `T0+30`, reconciler to partner: `POST /confirm` (tx-2000) waits for the row lock, then sees `SOLD_TX_ID` null and `HOLD_TX_ID` null: `FREE`. Sell: `SOLD_TX_ID = tx-2000`, new `RESERVATION_ID` RID-18, history `CONFIRM` "sold from free seat" (plan 3.4 covers every confirm of a FREE seat). 200 `SOLD`. Plan 3.1, 3.4.
4. `T0+30`, ticket-api: `PAID -> CONFIRMED`, history "sale confirmed RID-18", `PARTNER_RESERVATION_ID` = RID-18. Plan 5, 4 step 6.
5. `T0+30` to `T0+90`: terminal `CONFIRMED`; nothing else. Plan 2.3.

### State changes

Values for Order A / Order B.

| store | before | after |
|---|---|---|
| ticket-api RESERVATION (tx-2000) | `PAID`, `UPDATED_AT T0+26`, `ATTEMPTS 6` | `CONFIRMED`, `UPDATED_AT T0+30`, `ATTEMPTS 7`, `PARTNER_RESERVATION_ID` RID-18 (both orders) |
| ticket-api RESERVATION_HISTORY (tx-2000) | (given, assumed: earlier rows up to `HELD -> PAID`) | Added at T0+30, both orders: `PAID -> CONFIRMED` "sale confirmed RID-18". No `REFUND`, no `FAILED` rows. |
| ticket-api RESERVATION_LOCK | none (assumed) | none (both orders) |
| partner TICKET `S1` | `HELD` tx-2000, `HOLD_EXPIRES_AT T0+30`, not sold | Order A: `SOLD` tx-2000, RID-18, hold cleared. Order B: `SOLD` tx-2000, RID-18, hold cleared (after the expiry clear). |
| partner TICKET_HISTORY (S1) | (given: `HOLD` tx-2000 row) | Order A: `CONFIRM` TICKET-API tx-2000 "sold after hold expiry" (no `EXPIRE`). Order B: `EXPIRE` EXPIRY_JOB tx-2000 "hold expired at T0+30min", then `CONFIRM` TICKET-API tx-2000 "sold from free seat". |
| core-api PAYMENT (tx-2000) | `PAID` 2000 HUF | unchanged `PAID` (no core call in either order) |
| core-api PAYMENT_LOCK | none | none |
| card balances | `C0002` 0 | unchanged |

### Client answers
None. No client request in this scenario.

### Final state
Both orders end in the same state: `tx-2000` is `CONFIRMED` with `RESERVATION_ID` RID-18, the seat `S1` is sold to tx-2000, the 2000 HUF debit stands, and no hold or lock remains. The orders differ only in the partner history: order A has a `CONFIRM` "sold after hold expiry" with no `EXPIRE` row; order B has an `EXPIRE` row followed by a `CONFIRM` "sold from free seat".

### Invariants
- I1 PASS (both orders): the seat is sold only to tx-2000; the job never re-sells or double-sells it.
- I2 PASS (both orders): the debit of tx-2000 ends in the sale of `S1` to tx-2000.
- I3 PASS (both orders): order A: the hold was not cleared by the job but the seat was sold, so it is exempt; order B: the hold was cleared at its expiry (0 min after expiry).
- I4 PASS (both orders): no payment failed; not applicable.
- I5 PASS (both orders): every partner change and the status change have history rows with section 3.4 reasons.
- I6 PASS (both orders): no client request in the scenario; no client success is given.
- I7 PASS (both orders): the row lock on the partner is per operation; ticket-api writes are separate transactions from the remote calls.
- I8 PASS (both orders): the sale happens once; the job and the confirm both act on the same transaction without a double sale.
- I9 PASS (both orders): no definite failure answer exists in this scenario.
- I10 PASS (both orders): the row settled at `T0+30`, within the window; no lock outlives its age limit.

### Plan gaps
none

### Verdict
CORRECT (both lock orders)

---

## S19 Seat sold between pre-check and hold

### Steps
1. `T0`, client: user 3000 `POST /reservation` for `E2/S1` with `C0003`. ticket-api step 1: token valid, pre-check passes (E2 not started, `S1` price 2000 HUF, currency HUF; `reserved` not used). Plan 4 step 1.
2. `T0`, ticket-api: insert `RESERVATION_LOCK` (3000, E2, tx-19). Plan 4 step 2.
3. `T0`, ticket-api: insert `RESERVATION` `PENDING` (tx-19, 2000 HUF, `C0003`); history `null -> PENDING` "request accepted". No conflict on `UQ_EVENT_SEAT`. Plan 4 step 3.
4. `T0`, OTHER-RESELLER (between the pre-check and the hold; the scenario does not fix the order against step 2 or 3, and neither affects the other party's rows): `POST /hold` tx-other on `S1`. `S1` FREE, hold set, expires `T0+30`, history `HOLD` "held until T0+30min". 200 `HELD`. Plan 3.1.
5. `T0`, OTHER-RESELLER: `POST /confirm` tx-other. Own hold not past expiry: sold, `SOLD_TX_ID = tx-other`, new RID-other, history `CONFIRM` "sold". 200 `SOLD`. Plan 3.1, 3.4.
6. `T0`, ticket-api: `POST /hold` (TICKET-API, tx-19) on `S1`. `SOLD_TX_ID = tx-other`, which is another transaction: 90010, history `HOLD_REJECTED` (TICKET-API, tx-19) "seat sold". 422 `90010`. Plan 3.1, 3.3 (definite rejection).
7. `T0`, ticket-api: definite rejection: row deleted; history `PENDING -> FAILED` "hold rejected 90010". Answer 400 `20010` with tx-19 (plan 3.5: the row was created by this request, so transactionId is carried). Plan 4 step 4.
8. `T0`, ticket-api: step 9, lock released (tx-19). Plan 4 step 9.
9. `T0+1 min` to `T0+60`, reconciler: no non-terminal rows, no locks; nothing to do. Plan 5.

### State changes

| store | before | after |
|---|---|---|
| ticket-api RESERVATION (tx-19) | none | `PENDING` (T0), deleted (T0, same transaction as the FAILED history row) |
| ticket-api RESERVATION_HISTORY | none | (1) `null -> PENDING` "request accepted" (T0); (2) `PENDING -> FAILED` "hold rejected 90010" (T0) |
| ticket-api RESERVATION_LOCK | none | tx-19 lock at T0, released at T0 (step 9); none after |
| partner TICKET `S1` | FREE | `HELD` tx-other (T0, expires T0+30) -> `SOLD` tx-other, RID-other (T0). tx-19 never held. |
| partner TICKET_HISTORY (S1) | none | (1) `HOLD` OTHER-RESELLER tx-other "held until T0+30min"; (2) `CONFIRM` OTHER-RESELLER tx-other "sold"; (3) `HOLD_REJECTED` TICKET-API tx-19 "seat sold" (all at T0) |
| core-api PAYMENT | none | none (no `/pay` call) |
| core-api PAYMENT_LOCK | none | none |
| card balances | `C0003` 3000 | `C0003` 3000 (unchanged) |

### Client answers
- `T0`, user 3000, `E2/S1`: HTTP 400, errorCode `20010`, transactionId tx-19.

### Final state
The seat `S1` is sold to tx-other (OTHER-RESELLER, RID-other). Tx-19 was rejected at the hold with 20010 and never reached payment: no debit, no partner change, no row left. The client has a definite failure.

### Invariants
- I1 PASS: the seat is sold once, to tx-other.
- I2 PASS: no money was debited for tx-19 and it was not sold; nothing to settle.
- I3 PASS: tx-19 holds no seat; tx-other's sale was not a hold of ours.
- I4 PASS: tx-19 never held the seat; no payment definitely failed.
- I5 PASS: every status change (`null -> PENDING`, `PENDING -> FAILED`) and every partner change has its section 3.4 reason.
- I6 PASS: the client got 400 20010 with transactionId, the definite-failure form of section 3.5; no success.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeat was sent; the rejection is not repeated.
- I9 PASS: after the definite failure answer, the money of tx-19 was never debited.
- I10 PASS: the row was deleted at T0; no non-terminal row or lock remains.

### Plan gaps
none

### Verdict
CORRECT

---

## S20 Client repeats after a pending answer

As S6. Core `/pay` for tx-20 succeeds on core-api but the answer is lost.

### Steps
1. `T0`, client: user 2000 `POST /reservation` for `E2/S1` with `C0002` (tx-20). Token and pre-check pass. Lock (2000, E2, tx-20) taken. Insert `PENDING`, history "request accepted". Partner hold: 200 `HELD`, expires `T0+30`, history `HOLD`. Row -> `HELD`, history "seat held until T0+30min". Plan 4 steps 1 to 4, 3.1.
2. `T0`, ticket-api to core-api: `POST /pay` (tx-20, 2000 HUF). Core debits `C0002` to 0, stores `PAYMENT` `PAID`, releases `PAYMENT_LOCK`. The answer does not reach ticket-api: 30 s read timeout. Unknown: row stays `HELD`. Plan 4 step 5, 3.3.
3. `T0+30 s`, ticket-api: answer 202 `20999` tx-20 to the client. Step 9: lock (2000, E2) released. Plan 4 steps 5, 9, 3.5.
4. `T0+2 min`, client repeat (tx-20b): token and pre-check pass; lock (2000, E2, tx-20b) taken (the first lock was released at T0+30 s). Insert `RESERVATION` conflicts on `UQ_EVENT_SEAT`; the existing row is the same user's `HELD`: 202 `20999` with tx-20. Own lock (tx-20b) released. Plan 4 step 3, 3.5. The partner is not called after the pre-check; the row is not written.
5. `T0+1 min` to `T0+3 min`, reconciler: row `UPDATED_AT = T0` is not older than 3 min (at `T0+3` exactly 3 min, not strict). Plan 5, 7.
6. `T0+4`, reconciler: row picked, `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0+4`. `HELD`: `GET /pay/tx-20`: `PAID`, so `HELD -> PAID` "payment found paid" (history), then step 6. Plan 5 (HELD row).
7. `T0+4`, reconciler to partner: `POST /confirm` (tx-20): hold not past expiry (`T0+4 < T0+30`): sold, `SOLD_TX_ID = tx-20`, RID-20, hold cleared, history `CONFIRM` "sold". 200 `SOLD`. Ticket-api: `PAID -> CONFIRMED`, history "sale confirmed RID-20", `PARTNER_RESERVATION_ID` = RID-20. Plan 5 step 6, 3.1, 3.4.
8. `T0+10 min`, client repeat (tx-20c): token and pre-check pass; lock taken; insert conflicts with the existing row of the same user, `CONFIRMED`: 200 with that reservation (tx-20, `EVENT_NAME`, `SEAT_CODE`, `EVENT_START`, `EVENT_END` from the row). Own lock released. Plan 4 step 3, 3.5.
9. `T0+8` onward, reconciler: no non-terminal rows (the row is `CONFIRMED`); no locks. Plan 5.

### State changes

| store | before | after |
|---|---|---|
| ticket-api RESERVATION (tx-20) | none | `PENDING` (T0) -> `HELD` (T0, `HOLD_EXPIRES_AT` T0+30) -> `CONFIRMED` (T0+4, `ATTEMPTS` 1, `PARTNER_RESERVATION_ID` RID-20); kept (terminal) |
| ticket-api RESERVATION_HISTORY (tx-20) | none | (1) `null -> PENDING` "request accepted" (T0); (2) `PENDING -> HELD` "seat held until T0+30min" (T0); (3) `HELD -> PAID` "payment found paid" (T0+4); (4) `PAID -> CONFIRMED` "sale confirmed RID-20" (T0+4) |
| ticket-api RESERVATION_LOCK | none | tx-20 at T0 (released T0+30 s); tx-20b at T0+2 min and tx-20c at T0+10 min, each taken and released in the same request; none after |
| partner TICKET `S1` | FREE | `HELD` tx-20 (T0, expires T0+30) -> `SOLD` tx-20, RID-20 (T0+4), hold cleared |
| partner TICKET_HISTORY (S1) | none | (1) `HOLD` TICKET-API tx-20 "held until T0+30min" (T0); (2) `CONFIRM` TICKET-API tx-20 "sold" (T0+4) |
| core-api PAYMENT (tx-20) | none | `PAID` 2000 HUF, user 2000, `C0002` (T0); unchanged afterwards |
| core-api PAYMENT_LOCK | none | taken and released during `/pay` at T0; none after |
| card balances | `C0002` 2000 | `C0002` 0 (T0); unchanged afterwards |

### Client answers
- `T0+30 s`, user 2000, `E2/S1` (first request): HTTP 202, errorCode `20999`, transactionId tx-20.
- `T0+2 min`, repeat: HTTP 202, errorCode `20999`, transactionId tx-20.
- `T0+10 min`, repeat: HTTP 200, `success: true`, transactionId tx-20, eventName = E2 name, seatCode `S1`, startTime = E2 start (`T0+7 days`), endTime = E2 end, as stored from the pre-check.

### Final state
The seat `S1` is sold to tx-20 (RID-20), reservation tx-20 is `CONFIRMED`, and the client has received success on its repeat at `T0+10 min`. Payment was taken once, at `T0`, and was never repeated. No hold, lock or non-terminal row remains.

### Invariants
- I1 PASS: one sale of `S1`, to tx-20.
- I2 PASS: the debit of tx-20 (T0) ends in the sale to tx-20 (T0+4).
- I3 PASS: the hold of tx-20 was sold at `T0+4`, before its expiry at `T0+30`.
- I4 PASS: no payment definitely failed.
- I5 PASS: every status change and partner change has a history row with its section 3.4 reason.
- I6 PASS: the 202 answers are pending, not success; the success at `T0+10 min` is given only after `CONFIRMED`.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: `/pay` was called once for tx-20; the repeats used new transaction ids, found the existing row, and never reached `/pay` or the partner's sale a second time.
- I9 PASS: no definite failure answer was given; the 202 answers are excluded.
- I10 PASS: the row settled at `T0+4` (within the window); all locks were released in their requests.

### Plan gaps
none

### Verdict
CORRECT

---

## S21 Client repeats while the earlier attempt is released

As S14. The hold call to the partner is stored but its answer times out.

### Steps
1. `T0`, client: user 2000 `POST /reservation` for `E2/S1` with `C0002` (tx-21). Token and pre-check pass; lock (2000, E2, tx-21); insert `PENDING`, history "request accepted". Partner stores the hold (`HELD`, expires `T0+30`, history `HOLD`) but the answer times out after 30 s. Unknown: row stays `PENDING`. Plan 4 steps 1 to 4, 3.3.
2. `T0+30 s`, ticket-api: answer 503 `20404` with tx-21 (definite failure, plan 4 step 4, 3.5). Step 9: lock (2000, E2) released. Plan 4 steps 4, 9. The reconciler will only release the hold; no `/pay` is made.
3. `T0+1 min`, client repeat (tx-21b): token and pre-check pass; the partner's state is not read beyond the pre-check; lock (2000, E2, tx-21b) taken (the first lock was released at T0+30 s). Insert conflicts with the existing row of the same user, `PENDING`: 409 `20012` with tx-21. Own lock (tx-21b) released. Plan 4 step 3 (PENDING), 3.5. The row is not written.
4. `T0+1 min` to `T0+3 min`, reconciler: row `UPDATED_AT = T0` is not older than 3 min (at `T0+3` exactly 3 min, not strict). Plan 5, 7.
5. `T0+4`, reconciler: row picked, `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0+4`. `PENDING -> CANCELLING` "hold outcome unknown" (history). Step 7: `POST /cancel` (TICKET-API, tx-21, reason "hold outcome unknown") to the partner (reachable). Hold of tx-21 cleared, history `CANCEL` "hold outcome unknown". 200 `FREE`. Ticket-api: row deleted in the same transaction as history `CANCELLING -> CANCELLED` "seat released". Plan 5 (PENDING row), 4 step 7, 3.1, 3.4.
6. `T0+6`, client repeat (tx-21c): token and pre-check pass (`S1` is `FREE` again). Lock (2000, E2, tx-21c) taken. Insert `RESERVATION` `PENDING` succeeds (the old row is gone): history `null -> PENDING` "request accepted". Partner hold: `S1` FREE, hold set, expires `T0+36`, history `HOLD` "held until T0+36min"; 200 `HELD`. Row -> `HELD`, history "seat held until T0+36min". Plan 4 steps 2 to 4, 3.1.
7. `T0+6`, ticket-api to core-api: `POST /pay` (tx-21c, 2000 HUF). Card `C0002` valid and owned, balance 2000 (never debited by tx-21): debit to 0; `PAYMENT` `PAID`; lock released. 200. Row `HELD -> PAID` "payment accepted". Plan 4 step 5, 3.2.
8. `T0+6`, ticket-api to partner: `POST /confirm` (tx-21c): hold not past expiry: sold, RID-21c, hold cleared, history `CONFIRM` "sold". 200 `SOLD`. Ticket-api: `PAID -> CONFIRMED` "sale confirmed RID-21c". Plan 4 step 6, 3.1, 3.4.
9. `T0+6`, ticket-api: answer 200 success with tx-21c; step 9 releases the lock (tx-21c). Plan 4 steps 6, 9, 3.5.
10. Reconciler at `T0+6` (same full minute as step 6 to 9): the row tx-21c is not older than 3 min; no lock older than 3 min. `T0+7` to `T0+60`: no non-terminal rows and no locks. Plan 5.

### State changes

| store | before | after |
|---|---|---|
| ticket-api RESERVATION (tx-21) | none | `PENDING` (T0) -> deleted (T0+4, `ATTEMPTS` 1) |
| ticket-api RESERVATION (tx-21c) | none | `PENDING` (T0+6) -> `HELD` (T0+6, expires T0+36) -> `PAID` (T0+6) -> `CONFIRMED` (T0+6, RID-21c) |
| ticket-api RESERVATION_HISTORY (tx-21) | none | (1) `null -> PENDING` "request accepted" (T0); (2) `PENDING -> CANCELLING` "hold outcome unknown" (T0+4); (3) `CANCELLING -> CANCELLED` "seat released" (T0+4) |
| ticket-api RESERVATION_HISTORY (tx-21c) | none | (1) `null -> PENDING` "request accepted" (T0+6); (2) `PENDING -> HELD` "seat held until T0+36min" (T0+6); (3) `HELD -> PAID` "payment accepted" (T0+6); (4) `PAID -> CONFIRMED` "sale confirmed RID-21c" (T0+6) |
| ticket-api RESERVATION_LOCK | none | tx-21 at T0 (released T0+30 s); tx-21b at T0+1 min and tx-21c at T0+6 min, each taken and released in its request; none after |
| partner TICKET `S1` | FREE | `HELD` tx-21 (T0, expires T0+30) -> FREE (T0+4, cancelled) -> `HELD` tx-21c (T0+6, expires T0+36) -> `SOLD` tx-21c, RID-21c (T0+6), hold cleared |
| partner TICKET_HISTORY (S1) | none | (1) `HOLD` TICKET-API tx-21 "held until T0+30min" (T0); (2) `CANCEL` TICKET-API tx-21 "hold outcome unknown" (T0+4); (3) `HOLD` TICKET-API tx-21c "held until T0+36min" (T0+6); (4) `CONFIRM` TICKET-API tx-21c "sold" (T0+6) |
| core-api PAYMENT | none | tx-21c `PAID` 2000 HUF, user 2000, `C0002` (T0+6); none for tx-21 |
| core-api PAYMENT_LOCK | none | tx-21c taken and released during `/pay` at T0+6; none after |
| card balances | `C0002` 2000 | `C0002` 0 (T0+6); `C0001`, `C0003` unchanged |

### Client answers
- `T0+30 s`, user 2000, `E2/S1` (first request): HTTP 503, errorCode `20404`, transactionId tx-21.
- `T0+1 min`, repeat: HTTP 409, errorCode `20012`, transactionId tx-21.
- `T0+6 min`, repeat: HTTP 200, `success: true`, transactionId tx-21c, eventName = E2 name, seatCode `S1`, startTime = E2 start, endTime = E2 end, as stored from the pre-check.

### Final state
The seat `S1` is sold to tx-21c (RID-21c) for user 2000 at `T0+6`. Tx-21 was cancelled by the reconciler at `T0+4` (its hold released, its row deleted) and was never charged. The card `C0002` is debited 2000 once, for tx-21c. No hold, lock or non-terminal row remains.

### Invariants
- I1 PASS: one sale of `S1`, to tx-21c.
- I2 PASS: tx-21 was never debited; the debit of tx-21c ends in its sale.
- I3 PASS: the hold of tx-21 was cleared at `T0+4` (before its expiry); the hold of tx-21c was sold before its expiry.
- I4 PASS: tx-21's hold was released at `T0+4` (outcome unknown, cancelled), and no payment of tx-21 exists.
- I5 PASS: every status change of both rows and every partner change has a history row with its section 3.4 reason.
- I6 PASS: the 503 and 409 answers are definite failures with transactionId as in section 3.5; success is given only for the `CONFIRMED` tx-21c.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: tx-21 never reached `/pay`; tx-21b did not write; tx-21c was paid and sold once; each request has its own transaction id.
- I9 PASS: after the 503 (`T0+30 s`) and 409 (`T0+1 min`) answers, the money of those transactions was never debited.
- I10 PASS: tx-21 settled at `T0+4`, tx-21c at `T0+6`; no lock outlives its age limit.

### Plan gaps
none

### Verdict
CORRECT

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S17 Refund fails at first | CORRECT | none | 0 |
| S18 Expiry job and confirm at the same moment (both lock orders) | CORRECT | none | 0 |
| S19 Seat sold between pre-check and hold | CORRECT | none | 0 |
| S20 Client repeats after a pending answer | CORRECT | none | 0 |
| S21 Client repeats while the earlier attempt is released | CORRECT | none | 0 |
