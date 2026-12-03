# FEAT-01 validation round 6-d: S16 to S20

Simulated strictly by [plan.md](../plan.md) version 6, using its section 7 conventions: local steps and successful calls take zero time; an unreachable service fails after 10 s (connect); a reached service that does not answer fails after 30 s (read); an outage "from A to B" includes A and excludes B; the reconciler and the expiry job run at every full minute after T0; "older than RECONCILER_MIN_AGE" is strict (age > 3 min).

Conventions used in the simulation:
- Transaction ids: `tx-2000` is user 2000's first request for `E2/S1`; `tx-2000b` is a repeated request that is generated but never stored (S20); `tx-3000` is user 3000's request (S19); `tx-other` is OTHER-RESELLER's purchase.
- Reservation ids (partner `RESERVATION_ID`) are written as `RES-<name>` because the plan does not define their format.
- "Repeated answers" follow section 4 step 3 and section 3.5.

## S16 Event already started

### Steps
1. T0, client -> main-api -> ticket-api: `POST /reservation`, user 2000, `E1/S1`, card `C0002`. main-api passes the request through.
2. T0, ticket-api pod: step 1, token check `POST /token/validate/2000` at core-api. Token valid (`NOW < T0 + 90 min`): `SUCCESS`. Section 4 step 1.
3. T0, ticket-api pod: pre-check `GET /getEvents` returns `E1` with start `T0 - 30 d`. Start `<= NOW()` applies, so the rule "started: 400 20011" fires. Section 4 step 1 lists unknown event, then started, then unknown seat, so the seat check (20002) is not reached. The seat `E1/S1` is not in the initial state, but the plan's order makes it irrelevant.
4. T0, ticket-api pod: definite failure answer 400 `20011`. Step 2 (lock) and step 3 (insert) never run, so no `RESERVATION_LOCK`, no `RESERVATION`, no history. Section 3.5: no `RESERVATION` row exists, so no `transactionId`.
5. T0 to T0 + 60 min, reconciler (every minute, job lock taken and released each round): no non-terminal rows, no locks; nothing to do. Expiry job (every minute): `E1/S1` has no hold; nothing to do.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none |
| ticket-api RESERVATION_HISTORY | none | none |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET (E1/S1) | not changed by the request | not changed |
| partner TICKET_HISTORY | none | none |
| core-api PAYMENT | none | none |
| core-api PAYMENT_LOCK | none | none (no lock taken) |
| card balances (C0002) | 2000 | 2000 |
| job locks | free | free (each round takes and releases its lock) |
| journal RECONCILIATION / ERROR | none | none |

### Client answers
- T0: HTTP 400, `errorCode` 20011, no `transactionId` (no row exists for the request).

### Final state
The request is refused in step 1 before any write. No reservation, lock, hold, payment or journal entry was created, and the card keeps its 2000 HUF.

### Invariants
- I1 PASS: no seat sold.
- I2 PASS: no money debited.
- I3 PASS: no hold created.
- I4 PASS: no hold exists.
- I5 PASS: no status changed, so no history row is required.
- I6 PASS: the answer is a definite failure from section 3.5 (400, 20011, no row, no `transactionId`).
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeat in this scenario.
- I9 PASS: definite failure, and no money was debited.
- I10 PASS: no non-terminal reservation exists.
- I11 PASS: no payment lock taken.
- I12 PASS: no job writes.

### Plan gaps
none

### Verdict
CORRECT

---

## S17 Refund fails at first

Same as S10 (see Assumptions below), except that core-api is unreachable for ticket-api from T0 + 40 min to T0 + 50 min.

### Steps
1. T0, client: `POST /reservation`, user 2000, `E2/S1`, `C0002`.
2. T0, ticket-api: step 1, token check at core-api: `SUCCESS`. Pre-check: `E2` starts T0 + 7 d (not started); `S1` price 2000 HUF, currency HUF.
3. T0, ticket-api: step 2, `RESERVATION_LOCK` (user 2000, `E2`) taken for `tx-2000`.
4. T0, ticket-api: step 3, `RESERVATION` inserted `PENDING`, amount 2000, currency HUF; history `null -> PENDING` "request accepted".
5. T0, ticket-api: step 4, partner `POST /hold/E2/S1` with `tx-2000`. Partner: `FREE`, so hold set, `HOLD_EXPIRES_AT = T0 + 30 min`. Partner history `HOLD` "held until T0+30min". Answer 200 `HELD`. Row `HELD`, history `PENDING -> HELD` "seat held until T0+30min".
6. T0, ticket-api: step 5, core `POST /pay` (2000 HUF). Core: `PAYMENT_LOCK` (user 2000, `C0002`, `tx-2000`) taken, `CREATED_AT = T0`, `EXPIRES_AT = T0 + 60 s`. Checks pass. Balance 2000 debited to 0, `PAYMENT` `PAID`, lock deleted in the same transaction. Answer 200. Row `PAID`, history `HELD -> PAID` "payment accepted".
7. T0, ticket-api: step 6, partner `POST /confirm/E2/S1` with `tx-2000`. Partner unreachable for ticket-api (outage from T0). Connect timeout after 10 s: unknown outcome. Row stays `PAID`, no history row.
8. T0 + 10 s, ticket-api: step 6 unknown: answer 202 `20999` with `transactionId = tx-2000`. Step 9: `RESERVATION_LOCK` (`tx-2000`) deleted.
9. T0 + 30 min, partner expiry job: `S1` has `HOLD_TX_ID = tx-2000`, `SOLD_TX_ID` null, `HOLD_EXPIRES_AT = T0 + 30 min <= NOW`. Hold cleared; partner history `EXPIRE` by `EXPIRY_JOB` "hold expired at T0+30min". Seat `FREE`.
10. T0 + 35 min, OTHER-RESELLER (direct, partner reachable for it): `POST /hold/E2/S1` with `tx-other`. Seat `FREE`, so hold set until T0 + 65 min; partner history `HOLD` by `OTHER-RESELLER` "held until T0+65min".
11. T0 + 35 min, OTHER-RESELLER: `POST /confirm/E2/S1` with `tx-other`. `HOLD_TX_ID = tx-other`, not past expiry: sold. `SOLD_TX_ID = tx-other`, `RESERVATION_ID = RES-OTHER`, hold cleared; history `CONFIRM` "sold".
12. T0 + 4 min, reconciler round (job lock; row `UPDATED_AT = T0`, age 4 min > 3). `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0 + 4`. Status `PAID`: step 6, `POST /confirm/E2/S1` with `tx-2000`. Unreachable: 10 s, unknown. No status change, no journal entry.
13. T0 + 8, 12, 16, 20, 24, 28, 32, 36 min: the same round repeats (row picked each time, age 4 min). Each confirm is unknown after 10 s. `ATTEMPTS` 2 to 9. Rounds at T0 + 1, 2, 3 min do not pick the row (age not strictly above 3 min).
14. T0 + 40 min, reconciler round: `ATTEMPTS` 10. Step 6, confirm reaches the partner (outage excludes T0 + 40). Partner: `S1` `SOLD_TX_ID = tx-other`: 90010 "sold to another tx". Partner history `CONFIRM_REJECTED` by `TICKET-API` "seat sold to another transaction". Definite rejection: status `PAID -> REFUND_PENDING`, history "confirm rejected 90010", `RECONCILIATION` entry. Step 8: core `POST /pay/tx-2000/refund`. core-api unreachable for ticket-api (outage from T0 + 40 includes T0 + 40): 10 s, unknown. Row stays `REFUND_PENDING`, `UPDATED_AT = T0 + 40`.
15. T0 + 44 min, reconciler round: age 4 min, picked. `ATTEMPTS` 11, `UPDATED_AT = T0 + 44`. Step 8, refund unreachable, unknown after 10 s. No write beyond the attempt.
16. T0 + 48 min, reconciler round: `ATTEMPTS` 12. Step 8, refund unreachable (48 < 50), unknown.
17. T0 + 52 min, reconciler round: age 4 min, `ATTEMPTS` 13, `UPDATED_AT = T0 + 52`. Step 8, refund reachable: core `PAYMENT` `PAID` -> `REFUNDED`, balance 0 -> 2000 (one transaction). Answer 200. Row deleted in the same transaction as history `REFUND_PENDING -> REFUNDED` "payment refunded"; `RECONCILIATION` entry.
18. T0 + 52 min to T0 + 60 min: no non-terminal row; no lock; expiry job does nothing on `S1` (sold).

Attempts stay below `RECONCILER_ALERT_ATTEMPTS` (20), so no `ERROR` entry.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION (tx-2000) | none | created T0 as `PENDING`, `HELD` T0, `PAID` T0, `PAID` until T0+40, `REFUND_PENDING` T0+40 to T0+52; deleted at T0+52 (final state: no row) |
| ticket-api RESERVATION_HISTORY | none | 5 rows: T0 `null -> PENDING` "request accepted"; T0 `PENDING -> HELD` "seat held until T0+30min"; T0 `HELD -> PAID` "payment accepted"; T0+40 `PAID -> REFUND_PENDING` "confirm rejected 90010"; T0+52 `REFUND_PENDING -> REFUNDED` "payment refunded" |
| ticket-api RESERVATION_LOCK | none | taken T0, deleted T0+10 s (step 9) |
| partner TICKET (E2/S1) | FREE | T0 HELD by tx-2000 (`HOLD_EXPIRES_AT` T0+30); T0+30 FREE; T0+35 HELD by tx-other then SOLD (`SOLD_TX_ID` tx-other, `RESERVATION_ID` RES-OTHER) |
| partner TICKET_HISTORY | none | 5 rows: T0 `HOLD` TICKET-API "held until T0+30min"; T0+30 `EXPIRE` EXPIRY_JOB "hold expired at T0+30min"; T0+35 `HOLD` OTHER-RESELLER "held until T0+65min"; T0+35 `CONFIRM` OTHER-RESELLER "sold"; T0+40 `CONFIRM_REJECTED` TICKET-API "seat sold to another transaction" |
| core-api PAYMENT (tx-2000) | none | T0 `PAID` (2000 HUF); T0+52 `REFUNDED` |
| core-api PAYMENT_LOCK | none | taken T0 (`EXPIRES_AT` T0+60 s), released T0 at success; never expired |
| card C0002 balance | 2000 | T0 0; T0+52 2000 |
| job locks | free | reconciler and expiry job locks taken and released each round |
| journal RECONCILIATION | none | 2 entries: T0+40 (PAID -> REFUND_PENDING), T0+52 (REFUND_PENDING -> REFUNDED) |
| journal ERROR | none | none |

### Client answers
- T0 + 10 s: HTTP 202, `errorCode` 20999, `transactionId` tx-2000.

### Final state
The seat is sold to OTHER-RESELLER (`tx-other`, `RES-OTHER`). The 2000 HUF of tx-2000 was debited at T0 and refunded at T0 + 52 min by the reconciler after the confirm was rejected with 90010. The reservation row is deleted; no lock remains.

### Invariants
- I1 PASS: the seat is sold only to tx-other.
- I2 PASS: the debit of tx-2000 ends in a refund at T0 + 52 min after the reconciler settled.
- I3 PASS: the hold of tx-2000 is cleared at T0 + 30 min, at its expiry (within 60 s).
- I4 PASS (not applicable): tx-2000's payment did not fail definitely.
- I5 PASS: each status change and each partner change has a history row with a section 3.4 reason.
- I6 PASS: the client got 202 20999 with `transactionId`, the answer of section 3.5 for an unknown outcome.
- I7 PASS: every write is in its own short transaction.
- I8 PASS: no repeat in this scenario; the reconciler's refund and confirm repeats did not double any effect (refund returns 200 once; the confirm is rejected without a second sale).
- I9 PASS: the client answer was 202, not a definite failure; the money was refunded anyway.
- I10 PASS: the row settled at T0 + 52 min while all services were reachable again; the lock was released at T0 + 10 s.
- I11 PASS: the payment lock was released at T0 at success and never blocked the card.
- I12 PASS: one ticket-api instance; each round had one writer per row.

### Plan gaps
none

### Verdict
CORRECT

---

## S18 Expiry job and confirm at the same moment

### Steps (common to both orders)
Start state at T0 + 30 min: ticket-api row `tx-2000` (user 2000, `E2/S1`) `PAID`, `UPDATED_AT = T0 + 26`, `ATTEMPTS = 6`; partner `S1` `HOLD_TX_ID = tx-2000`, `HOLD_EXPIRES_AT = T0 + 30`, not sold; core `PAYMENT` `tx-2000` `PAID`, card `C0002` balance 0.

Assumption: no `RESERVATION_LOCK` for user 2000 / `E2` exists in the start state (the original request released it in step 9). The scenario does not state it; a lock would only be deleted by the reconciler's cleanup and does not change the outcome.

At T0 + 30 min both the reconciler (ticket-api job lock) and the expiry job (partner job lock) run. The row is picked: `UPDATED_AT = T0 + 26`, age 4 min > 3 min.

Reconciler round, both orders: `ATTEMPTS` 6 -> 7, `UPDATED_AT = T0 + 30`. Status `PAID`: step 6, confirm `tx-2000` on `S1`.

#### Order A: confirm locks first
1. T0 + 30 min, partner: confirm takes the `S1` row (`FOR UPDATE`). `SOLD_TX_ID` null; `HOLD_TX_ID = tx-2000`, hold not cleared, `NOW >= HOLD_EXPIRES_AT`: rule "sell (also after `HOLD_EXPIRES_AT`, before the job cleared it)". Sets `SOLD_TX_ID = tx-2000`, `RESERVATION_ID = RES-A`, clears the hold. History `CONFIRM` by `TICKET-API` "sold after hold expiry". Answer 200 `SOLD`, `reservationId` RES-A. Commit.
2. T0 + 30 min, partner expiry job: `SELECT ... FOR UPDATE SKIP LOCKED` on `S1`. Either the row is still locked (skipped) or it is already committed as `SOLD` (not selected). No `EXPIRE` row. Round ends.
3. T0 + 30 min, ticket-api: status `PAID -> CONFIRMED`, `PARTNER_RESERVATION_ID = RES-A`, history "sale confirmed RES-A", `RECONCILIATION` entry. Row kept (terminal). `UPDATED_AT = T0 + 30`.
4. T0 + 31 min to T0 + 60 min: `CONFIRMED` is terminal; the reconciler does not pick it. The expiry job finds `S1` sold and does nothing.

#### Order B: expiry job locks first
1. T0 + 30 min, partner expiry job: `SELECT ... FOR UPDATE SKIP LOCKED` on `S1`: `SOLD_TX_ID` null, `HOLD_EXPIRES_AT <= NOW`. Hold cleared; history `EXPIRE` by `EXPIRY_JOB` "hold expired at T0+30min". Commit. Seat `FREE`.
2. T0 + 30 min, partner: confirm of `tx-2000` (waits for the row lock, then reads the committed state): `FREE`: rule "sell". Sets `SOLD_TX_ID = tx-2000`, `RESERVATION_ID = RES-B`; history `CONFIRM` by `TICKET-API` "sold from free seat" (the hold was already cleared, section 3.4). Answer 200 `SOLD`, `reservationId` RES-B.
3. T0 + 30 min, ticket-api: status `PAID -> CONFIRMED`, `PARTNER_RESERVATION_ID = RES-B`, history "sale confirmed RES-B", `RECONCILIATION` entry.
4. T0 + 31 min to T0 + 60 min: as in order A (terminal, nothing to do).

### State changes (order A | order B)
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION (tx-2000) | `PAID`, `ATTEMPTS` 6, `UPDATED_AT` T0+26 | `CONFIRMED`, `ATTEMPTS` 7, `UPDATED_AT` T0+30, `PARTNER_RESERVATION_ID` RES-A (A) / RES-B (B) |
| ticket-api RESERVATION_HISTORY | 4 earlier rows (not given in detail) | + 1 row: `PAID -> CONFIRMED`, "sale confirmed RES-A" (A) / "sale confirmed RES-B" (B) |
| ticket-api RESERVATION_LOCK | none assumed | none |
| partner TICKET (E2/S1) | HELD by tx-2000, `HOLD_EXPIRES_AT` T0+30 | SOLD to tx-2000, `RESERVATION_ID` RES-A (A) / RES-B (B); hold columns cleared |
| partner TICKET_HISTORY | prior rows (HOLD) | A: + `CONFIRM` TICKET-API "sold after hold expiry". B: + `EXPIRE` EXPIRY_JOB "hold expired at T0+30min", + `CONFIRM` TICKET-API "sold from free seat" |
| core-api PAYMENT (tx-2000) | `PAID` | `PAID` (unchanged) |
| core-api PAYMENT_LOCK | none | none (no payment in this scenario) |
| card C0002 balance | 0 | 0 |
| job locks | free | reconciler and expiry job locks taken and released in the round |
| journal RECONCILIATION | none | 1 entry: `PAID -> CONFIRMED` (both orders) |
| journal ERROR | none | none |

### Client answers
None in this scenario. The client already received 202 20999 before the start state.

### Final state
Both orders end the same way: the seat is sold to `tx-2000` once, the reservation is `CONFIRMED` with a partner reservation id, and the card's 2000 HUF stays debited for that sale. Only the partner history differs (order B has an `EXPIRE` row followed by a "sold from free seat" confirm).

### Invariants
- I1 PASS: the seat is sold once in both orders.
- I2 PASS: the debit of tx-2000 ends in a sale of the seat to tx-2000.
- I3 PASS: order A: the hold ends in a sale, so clearing is not required. Order B: the hold is cleared at T0 + 30 min, at its expiry.
- I4 PASS (not applicable): the payment did not fail.
- I5 PASS: order A has `CONFIRM` "sold after hold expiry" and `PAID -> CONFIRMED`; order B has `EXPIRE` "hold expired at T0+30min", `CONFIRM` "sold from free seat" and `PAID -> CONFIRMED`.
- I6 PASS: no client answer in this scenario; the reservation reaches `CONFIRMED`, the only state from which success is returned.
- I7 PASS: the confirm and the expiry job each use their own transaction, with no remote call inside one.
- I8 PASS: the confirm for tx-2000 happens once; the job never sells or debits.
- I9 PASS (not applicable): no definite failure answer.
- I10 PASS: the row reaches a terminal status at T0 + 30 min.
- I11 PASS: no payment lock is involved.
- I12 PASS: one reconciler writer and one expiry-job writer per row; the partner row lock serialized them, and the reconciler's `VERSION` check was not raced.

### Plan gaps
none

### Verdict
CORRECT (both orders)

---

## S19 Seat sold between pre-check and hold

### Steps
1. T0, client: `POST /reservation`, user 3000, `E2/S1`, `C0003`.
2. T0, ticket-api: step 1, token check: `SUCCESS` (`NOW < T0 + 90 min`). Pre-check: `E2` not started; `S1` price 2000 HUF, currency HUF; `reserved` not checked.
3. T0, ticket-api: step 2, `RESERVATION_LOCK` (user 3000, `E2`) taken for `tx-3000`.
4. T0, ticket-api: step 3, `RESERVATION` inserted `PENDING` (amount 2000, HUF, event data); history `null -> PENDING` "request accepted". No `UQ_EVENT_SEAT` conflict.
5. T0 (between the pre-check and the hold, the scenario's event): OTHER-RESELLER `POST /hold/E2/S1` with `tx-other`: `FREE`, hold until T0 + 30 min; partner history `HOLD` OTHER-RESELLER "held until T0+30min".
6. T0 (same moment, after the hold): OTHER-RESELLER `POST /confirm/E2/S1` with `tx-other`: `HOLD_TX_ID = tx-other`, not past expiry: sold. `SOLD_TX_ID = tx-other`, `RESERVATION_ID = RES-OTHER`; history `CONFIRM` "sold".
7. T0, ticket-api: step 4, partner `POST /hold/E2/S1` with `tx-3000`: `SOLD_TX_ID` is `tx-other`, so the rule "sold or held by another tx: 90010", history `HOLD_REJECTED` "seat sold". Answer 422 `90010`.
8. T0, ticket-api: definite rejection (90010): delete the row, history `PENDING -> FAILED` "hold rejected 90010", in one transaction. Answer 400 with 90010 -> `20010`.
9. T0, ticket-api: step 9, `RESERVATION_LOCK` (`tx-3000`) deleted.
10. T0 to T0 + 60 min: no non-terminal row, no lock; reconciler and expiry job have nothing to do.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | created `PENDING`, then deleted in the same transaction as `FAILED` (final: no row) |
| ticket-api RESERVATION_HISTORY | none | 2 rows: `null -> PENDING` "request accepted"; `PENDING -> FAILED` "hold rejected 90010" |
| ticket-api RESERVATION_LOCK | none | taken and deleted at T0 (tx-3000) |
| partner TICKET (E2/S1) | FREE | HELD by tx-other, then SOLD to tx-other (`RESERVATION_ID` RES-OTHER); no change for tx-3000 |
| partner TICKET_HISTORY | none | 3 rows: `HOLD` OTHER-RESELLER "held until T0+30min"; `CONFIRM` OTHER-RESELLER "sold"; `HOLD_REJECTED` TICKET-API "seat sold" |
| core-api PAYMENT | none | none (no `/pay` call) |
| core-api PAYMENT_LOCK | none | none |
| card C0003 balance | 3000 | 3000 |
| job locks | free | free after each round |
| journal RECONCILIATION / ERROR | none | none (no reconciler outcome, no row left) |

### Client answers
- T0: HTTP 400, `errorCode` 20010, `transactionId` tx-3000.

### Final state
The seat is sold to OTHER-RESELLER. The purchase of user 3000 failed definitely at the hold, before any payment: no row, no lock, no hold, no debit; card C0003 keeps 3000 HUF.

### Invariants
- I1 PASS: the seat is sold once, to tx-other.
- I2 PASS: no money of tx-3000 was debited.
- I3 PASS: no hold of ticket-api exists for tx-3000.
- I4 PASS: tx-3000 never held the seat; the other buyer's hold became a sale and is not this transaction's problem.
- I5 PASS: each change has a history row with a section 3.4 reason (`null -> PENDING`, `PENDING -> FAILED` "hold rejected 90010", `HOLD_REJECTED` "seat sold").
- I6 PASS: 400 20010 with `transactionId` is the definite-failure answer of section 3.5 for 90010 (row existed during the request).
- I7 PASS: each write is its own transaction, no transaction spans the partner call.
- I8 PASS: no repeat.
- I9 PASS: after the definite failure no `/pay` was sent, so nothing was debited.
- I10 PASS: the row was deleted and the lock released at T0.
- I11 PASS: no payment lock taken.
- I12 PASS: no job writes.

### Plan gaps
none

### Verdict
CORRECT

---

## S20 Client repeats after a pending answer

Same as S6: user 2000, `E2/S1`, card `C0002`; core-api debits and stores `PAID`, but its answer to ticket-api is lost.

### Steps
1. T0, client: `POST /reservation`, user 2000, `E2/S1`, `C0002`.
2. T0, ticket-api: step 1, token `SUCCESS`; pre-check: `E2` not started, `S1` 2000 HUF HUF.
3. T0, ticket-api: step 2, `RESERVATION_LOCK` (user 2000, `E2`) taken for `tx-2000`.
4. T0, ticket-api: step 3, row inserted `PENDING`; history `null -> PENDING` "request accepted".
5. T0, ticket-api: step 4, partner `POST /hold/E2/S1` with `tx-2000`: `FREE`, hold until T0 + 30 min; partner history `HOLD` TICKET-API "held until T0+30min". Answer 200 `HELD`. Row `HELD`; history `PENDING -> HELD` "seat held until T0+30min".
6. T0, core-api: step 5, `POST /pay` `tx-2000`: `PAYMENT_LOCK` (user 2000, `C0002`, `tx-2000`) taken, `CREATED_AT = T0`, `EXPIRES_AT = T0 + 60 s`. Checks pass; balance 2000 -> 0; `PAYMENT` `PAID`; lock deleted (`PAYMENT_LOCK` released at success). The answer is lost.
7. T0 + 30 s, ticket-api: the `/pay` read timeout (core reached but silent): unknown. Row stays `HELD`, `UPDATED_AT = T0`.
8. T0 + 30 s, ticket-api: step 5 unknown: answer 202 `20999`, `transactionId` tx-2000. Step 9: `RESERVATION_LOCK` (`tx-2000`) deleted.
9. T0 + 2 min, client repeats (user 2000, `E2/S1`, `C0002`), new generated id `tx-2000b`:
   - step 1: token `SUCCESS`; pre-check OK.
   - step 2: `RESERVATION_LOCK` (user 2000, `E2`) taken for `tx-2000b` (free since T0 + 30 s).
   - step 3: insert conflicts on `UQ_EVENT_SEAT`; the existing row is user 2000's, `HELD`: section 4 step 3 "same user, HELD or PAID: 202 20999".
   - Answer 202 `20999` with the existing `transactionId` tx-2000. `tx-2000b` is not stored. Step 9: lock `tx-2000b` deleted. No partner or core call, no write to the row.
10. T0 + 1, 2, 3 min, reconciler: row age 1, 2, 3 min, not strictly older than 3 min: not picked.
11. T0 + 4 min, reconciler (job lock): row `UPDATED_AT = T0`, age 4 min. `ATTEMPTS` 0 -> 1, `UPDATED_AT = T0 + 4`. Status `HELD`: `GET /pay/tx-2000` at core-api: `PAYMENT` `PAID` -> 200 `PAID`. Rule "PAID -> PAID, step 6": status `HELD -> PAID`, history "payment found paid", `RECONCILIATION` entry.
12. T0 + 4 min, reconciler step 6: `POST /confirm/E2/S1` `tx-2000`: `HOLD_TX_ID = tx-2000`, not past its expiry: sold. Partner sets `SOLD_TX_ID = tx-2000`, `RESERVATION_ID = RES-1`, hold cleared; history `CONFIRM` TICKET-API "sold". Answer 200 `SOLD`. Status `PAID -> CONFIRMED`, `PARTNER_RESERVATION_ID = RES-1`, history "sale confirmed RES-1", `RECONCILIATION` entry.
13. T0 + 5 min to T0 + 9 min: the row is terminal; the reconciler does not pick it.
14. T0 + 10 min, client repeats the request (user 2000, `E2/S1`, `C0002`):
   - step 1: token `SUCCESS`; pre-check OK (`reserved` is not checked).
   - step 2: lock taken for a new id (free).
   - step 3: `UQ_EVENT_SEAT` conflict; existing row same user, `CONFIRMED`: section 4 step 3 "200 with that reservation". Answer 200 with the row's event data and seat S1.
   - Lock released (step 9).
15. T0 + 10 min to T0 + 60 min: no non-terminal rows, no locks; the expiry job finds `S1` sold and does nothing.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION (tx-2000) | none | created `PENDING` (T0), `HELD` (T0), `HELD` until T0+4 min (202 answers do not write), `PAID` (T0+4), `CONFIRMED` (T0+4, `PARTNER_RESERVATION_ID` RES-1), `ATTEMPTS` 1, `UPDATED_AT` T0+4 |
| ticket-api RESERVATION_HISTORY | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment found paid" (T0+4); `PAID -> CONFIRMED` "sale confirmed RES-1" (T0+4) |
| ticket-api RESERVATION_LOCK | none | tx-2000 taken T0, deleted T0 + 30 s; tx-2000b taken and deleted T0 + 2 min; repeat at T0 + 10 min taken and deleted; none at the end |
| partner TICKET (E2/S1) | FREE | HELD by tx-2000 (T0, until T0+30); SOLD to tx-2000 (T0+4, `RESERVATION_ID` RES-1) |
| partner TICKET_HISTORY | none | 2 rows: `HOLD` TICKET-API "held until T0+30min" (T0); `CONFIRM` TICKET-API "sold" (T0+4) |
| core-api PAYMENT (tx-2000) | none | `PAID`, 2000 HUF (T0), unchanged afterwards |
| core-api PAYMENT_LOCK (user 2000, `C0002`) | none | taken T0 (`EXPIRES_AT` T0+60 s), released T0 at success; no expiry; no lock from the repeats (they never reach `/pay`) |
| card C0002 balance | 2000 | 0 (T0), unchanged |
| job locks | free | reconciler lock taken and released at T0+4 min; expiry job lock taken and released every minute |
| journal RECONCILIATION | none | 2 entries at T0+4: `HELD -> PAID` "payment found paid", `PAID -> CONFIRMED` "sale confirmed RES-1" |
| journal ERROR | none | none |

### Client answers
- T0 + 30 s: HTTP 202, `errorCode` 20999, `transactionId` tx-2000.
- T0 + 2 min (repeat): HTTP 202, `errorCode` 20999, `transactionId` tx-2000.
- T0 + 10 min (repeat): HTTP 200, `success` true, `transactionId` tx-2000, `seatCode` S1, `eventName`, `startTime`, `endTime` from the row.

### Final state
The seat is sold once to tx-2000 (`RES-1`) and the reservation is `CONFIRMED`. The payment was debited exactly once at T0 and never repeated; the repeats only read the existing row. The client's first two answers were 202 and the third 200.

### Invariants
- I1 PASS: one sale of the seat.
- I2 PASS: the 2000 HUF debit ends in the sale to tx-2000.
- I3 PASS: the hold ends in a sale at T0 + 4 min, before its expiry at T0 + 30 min.
- I4 PASS (not applicable): the payment did not fail.
- I5 PASS: every status change and partner change has a history row with its reason.
- I6 PASS: 202 for the pending outcome; 200 only after `CONFIRMED` at T0 + 4 min, and the 200 at T0 + 10 min is after it.
- I7 PASS: each write is a separate transaction; no transaction spans the core or partner call.
- I8 PASS: the repeats did not reach `/pay` or the partner; the single `/pay` and the single confirm sold and debited once.
- I9 PASS (not applicable to the 202 answers, which are not definite failures).
- I10 PASS: the row reaches `CONFIRMED` at T0 + 4 min; the lock of the first request was released at T0 + 30 s.
- I11 PASS: the payment lock was released at T0 after success and never blocked the repeats.
- I12 PASS: one ticket-api instance; each reconciler write used the expected status and `VERSION`.

### Plan gaps
none

### Verdict
CORRECT

---

## Assumptions (not gaps: the plan answers them or the scenario is silent)
- S18 start state: no `RESERVATION_LOCK` for user 2000 / `E2`. The scenario does not state it; the original request's step 9 releases its lock.
- S20: the reconciler writes one `RECONCILIATION` entry per status change (section 5: "every outcome it reaches (a status change)"), so the T0 + 4 min round writes two entries.
- S16: the seat `E1/S1` does not appear in the initial state; the plan's order (started before unknown seat) gives 20011 regardless.
- S10 (basis of S17): tx-2000's first request: hold at T0 (200), payment at T0 (200), confirm unreachable (10 s) so 202 at T0 + 10 s.

## Summary

| Scenario | Verdict | Failed invariants | Gaps |
|---|---|---|---|
| S16 Event already started | CORRECT | none | 0 |
| S17 Refund fails at first | CORRECT | none | 0 |
| S18 Expiry job and confirm at the same moment (both orders) | CORRECT | none | 0 |
| S19 Seat sold between pre-check and hold | CORRECT | none | 0 |
| S20 Client repeats after a pending answer | CORRECT | none | 0 |
