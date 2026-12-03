# FEAT-01 validation round 5-d: S17 to S21

Basis: [plan.md](../plan.md) version 5, simulated with its section 7 conventions. Scenario data that the scenarios do not state (event title, event end, partner RESERVATION_ID values) are written as placeholders (`R1`, `R2`, stored `EVENT_NAME` / `EVENT_END`); they do not change any rule. Times are relative to `T0`.

## S17 Refund fails at first

### Steps
1. T0, client: `POST /reservation` for user 2000, `E2/S1`, card `C0002`, forwarded by main-api to ticket-api. Transaction `tx-2000`.
2. T0, ticket-api to core-api: `POST /token/validate/2000`. Section 4 step 1. SUCCESS (token valid while `NOW < T0+90 min`).
3. T0, ticket-api to partner: `GET /getEvents`, `GET /getEvent/E2`. Section 4 step 1. Pre-check passes: `E2` not started, `S1` price 2000 HUF, `reserved` false. The partner is still reachable for ticket-api; the outage starts at the confirm call (step 10).
4. T0, ticket-api: insert `RESERVATION_LOCK` (2000, E2) with `tx-2000`. Section 4 step 2. Taken.
5. T0, ticket-api: insert `RESERVATION` `PENDING` (2000 HUF, event data). History `null -> PENDING` "request accepted". Section 4 step 3.
6. T0, ticket-api to partner: `POST /hold/E2/S1`. Section 3.1 hold. `S1` is FREE: hold `tx-2000` until `T0+30`, `TICKET_HISTORY` HOLD "held until T0+30min", 200 `HELD`.
7. T0, ticket-api: `PENDING -> HELD`, `HOLD_EXPIRES_AT = T0+30`, history "seat held until T0+30min". Section 4 step 4.
8. T0, ticket-api to core-api: `POST /pay` (`tx-2000`, 2000 HUF, `C0002`). Section 3.2. Lock taken; card owned, not expired, currency matches, balance 2000 >= 2000; debit to 0; `PAYMENT` `PAID`; 200 success.
9. T0, ticket-api: `HELD -> PAID`, history "payment accepted". Section 4 step 5.
10. T0, ticket-api to partner: `POST /confirm/E2/S1` (`tx-2000`). Outage for ticket-api starts at this call and lasts to `T0+40`: connect timeout at `T0+10 s`. Unknown outcome (section 3.3, section 7).
11. T0+10 s, ticket-api: row stays `PAID` (no write). Answer 202 `20999`. Section 4 step 6 (unknown) and step 9: lock released.
12. T0+10 s, client: receives 202 `20999` with `tx-2000`.
13. T0+1, T0+2, T0+3 min, reconciler: `PAID` row has `UPDATED_AT = T0`, age not strictly older than 3 min. Not picked (section 5).
14. T0+4 min, reconciler: picked. `ATTEMPTS` 1, `UPDATED_AT = T0+4`. `PAID` -> step 6: confirm unreachable (10 s), unknown, row stays `PAID`.
15. T0+8, T0+12, ..., T0+36 min, reconciler: picks 2 to 9 (every 4 min, since each pick sets `UPDATED_AT`). Each confirm is unreachable (outage ends at `T0+40`), each stays `PAID`.
16. T0+30 min, partner expiry job: `S1` has `SOLD_TX_ID` null and `HOLD_EXPIRES_AT = T0+30 <= NOW()`. Locked (`SKIP LOCKED`), hold cleared, `TICKET_HISTORY` EXPIRE "hold expired at T0+30min" (`CALLER` EXPIRY_JOB). Section 3.1. The job is a partner job, so the ticket-api outage does not affect it. `S1` is FREE.
17. T0+35 min, OTHER-RESELLER to partner: `POST /hold/E2/S1` (`tx-other`). Section 3.1. FREE: hold until `T0+65`, history HOLD, 200 `HELD`.
18. T0+35 min, OTHER-RESELLER to partner: `POST /confirm/E2/S1` (`tx-other`). Section 3.1. `HOLD_TX_ID = tx-other`: sell, `SOLD_TX_ID = tx-other`, `RESERVATION_ID = R1`, history CONFIRM "sold", 200 `SOLD`.
19. T0+40 min, reconciler (pick 10, `ATTEMPTS` 10, `UPDATED_AT = T0+40`): `PAID` -> step 6. Partner reachable at `T0+40` (outage excludes its end). Confirm answers 422 `90010`: seat sold to another transaction. Partner history CONFIRM_REJECTED "seat sold to another transaction" (`tx-2000`, TICKET-API). Row `PAID -> REFUND_PENDING`, history "confirm rejected 90010". Section 3.3 definite rejection, step 8 follows.
20. T0+40 min, reconciler, step 8: core refund. core-api unreachable from `T0+40` (outage includes its start): connect timeout at `T0+40:10`. Unknown; row stays `REFUND_PENDING`. Section 3.3.
21. T0+44 min (pick 11) and T0+48 min (pick 12), reconciler: refund unreachable (outage until `T0+50`, excluded). Row stays `REFUND_PENDING`. Each pick sets `UPDATED_AT`.
22. T0+52 min (pick 13), reconciler: refund succeeds. core-api `PAID -> REFUNDED`, credit 2000 to `C0002`, 200 `{status: REFUNDED}`. ticket-api deletes the `RESERVATION` row in the same transaction as history `REFUND_PENDING -> REFUNDED` "payment refunded". Section 4 step 8.
23. T0+52 to T0+60 min: no `RESERVATION` rows, no locks. Settled inside the window. Attempts reached 13, below the alert threshold of 20 (section 5), so no `ERROR` entry.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (intermediate: PENDING T0, HELD T0, PAID T0, REFUND_PENDING T0+40; deleted T0+52) |
| ticket-api RESERVATION_HISTORY | no rows | 5 rows added: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> REFUND_PENDING` "confirm rejected 90010" (T0+40); `REFUND_PENDING -> REFUNDED` "payment refunded" (T0+52) |
| ticket-api RESERVATION_LOCK | no lock | no lock (taken T0, released T0+10 s) |
| partner TICKET `S1` | FREE | SOLD to `tx-other`, `RESERVATION_ID = R1`; `HOLD_TX_ID`, `HOLD_EXPIRES_AT` null. (`tx-2000` hold set at T0, cleared by the job at T0+30) |
| partner TICKET_HISTORY | no rows | 5 rows added: HOLD `tx-2000` "held until T0+30min" (TICKET-API, T0); EXPIRE `tx-2000` "hold expired at T0+30min" (EXPIRY_JOB, T0+30); HOLD `tx-other` "held until T0+65min" (OTHER-RESELLER, T0+35); CONFIRM `tx-other` "sold" (OTHER-RESELLER, T0+35); CONFIRM_REJECTED `tx-2000` "seat sold to another transaction" (TICKET-API, T0+40) |
| core-api PAYMENT `tx-2000` | no row | `PAID` (T0, 2000 HUF, `C0002`), then `REFUNDED` (T0+52) |
| core-api PAYMENT_LOCK | none | none (taken and released inside `/pay` at T0; not held by the refund) |
| card balances `C0002` | 2000 | 2000 (debited to 0 at T0, credited back at T0+52) |

### Client answers
- T0+10 s, user 2000, `POST /reservation` (`tx-2000`): HTTP 202, `errorCode` 20999, `transactionId` `tx-2000`, `success` false. No repeat in S17.

### Final state
Seat `S1` is sold to `tx-other` (`R1`). `tx-2000` was debited 2000 HUF, its confirm was rejected with 90010 at `T0+40`, and the refund succeeded at `T0+52`, so `C0002` is back at 2000. The `RESERVATION` row is deleted with its final history row, and no lock remains. The client only ever received 202 and learned the refund only by repeating the request.

### Invariants
- I1 PASS: the seat was sold only to `tx-other`.
- I2 PASS: the debit of `tx-2000` ends in a refund at `T0+52`.
- I3 PASS: hold `tx-2000` was cleared at its expiry (`T0+30`, a full-minute job run).
- I4 PASS: not applicable as a payment failure (`tx-2000` was `PAID`); its hold was released by the job anyway.
- I5 PASS: each of the 5 `RESERVATION` changes and each of the 5 partner writes has a history row with a section 3.4 reason.
- I6 PASS: the client got only 202 `20999`, which section 3.5 allows for a pending outcome.
- I7 PASS: every write is in its own transaction, and no transaction spans a remote call.
- I8 PASS: `tx-2000` was debited once, and the repeated refund and confirm calls are idempotent by design.
- I9 PASS: the answer was 202 (not definite), so I9 does not apply; the money was refunded regardless.
- I10 PASS: the row settled at `T0+52`, and the lock was released at `T0+10 s`.

### Plan gaps
none

### Verdict
CORRECT

## S18 Expiry job and confirm at the same moment

Starting state at `T0+30`, as given. Assumed (not stated in the scenario, implied by it): the `RESERVATION` history holds `null -> PENDING`, `PENDING -> HELD`, `HELD -> PAID`; the partner history holds the HOLD row of `tx-2000`; no `RESERVATION_LOCK` for (2000, E2).

### Steps
Common to both orders:
1. T0+30 min, reconciler (full-minute round): row `PAID`, `UPDATED_AT = T0+26`, age 4 min > 3 min. Picked: `ATTEMPTS` 6 -> 7, `UPDATED_AT = T0+30`. Section 5: `PAID` -> step 6.
2. T0+30 min, partner expiry job (same full minute): `S1` is a candidate (`SOLD_TX_ID` null, `HOLD_EXPIRES_AT = T0+30 <= NOW()`). The order of the two row locks decides the outcome.

Order A (confirm locks first):
3. T0+30 min, reconciler to partner: `POST /confirm/E2/S1` (`tx-2000`). Locks the `S1` row first. `HOLD_TX_ID = tx-2000`, so sell, also after the expiry because the job has not cleared it (section 3.1). `SOLD_TX_ID = tx-2000`, `RESERVATION_ID = R1`, hold cleared, history CONFIRM "sold after hold expiry". 200 `SOLD` `R1`.
4. T0+30 min, partner expiry job: `FOR UPDATE SKIP LOCKED` skips `S1`, which is locked by the confirm (or, once committed, has `SOLD_TX_ID` not null). No EXPIRE row. Section 3.1.
5. T0+30 min, reconciler: `PAID -> CONFIRMED`, `PARTNER_RESERVATION_ID = R1`, history "sale confirmed R1". Section 4 step 6.
6. T0+31 min onward: the job does not pick `S1` (sold). The row is terminal. No lock involved.

Order B (expiry job locks first):
3. T0+30 min, partner expiry job: locks the `S1` row. `SOLD_TX_ID` null and `HOLD_EXPIRES_AT <= NOW()`, so clear the hold, history EXPIRE "hold expired at T0+30min" (`tx-2000`, EXPIRY_JOB). Commit.
4. T0+30 min, reconciler to partner: `POST /confirm/E2/S1` (`tx-2000`). Waits for the row lock. After the commit the seat is FREE (no hold, no sale), so sell: `SOLD_TX_ID = tx-2000`, `RESERVATION_ID = R1`, history CONFIRM "sold from free seat" (section 3.1, 3.4). 200 `SOLD` `R1`.
5. T0+30 min, reconciler: `PAID -> CONFIRMED`, history "sale confirmed R1".
6. T0+31 min onward: nothing for the row. Terminal.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION `tx-2000` | `PAID`, `UPDATED_AT = T0+26`, `ATTEMPTS = 6` | Order A and B: `CONFIRMED`, `PARTNER_RESERVATION_ID = R1`, `UPDATED_AT = T0+30`, `ATTEMPTS = 7` |
| ticket-api RESERVATION_HISTORY | 3 prior rows (assumed) | Order A and B: +1 row `PAID -> CONFIRMED` "sale confirmed R1" |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET `S1` | HELD by `tx-2000`, `HOLD_EXPIRES_AT = T0+30`, `SOLD_TX_ID` null | Order A and B: SOLD to `tx-2000`, `RESERVATION_ID = R1`; `HOLD_TX_ID`, `HOLD_EXPIRES_AT` null |
| partner TICKET_HISTORY | 1 HOLD row (assumed) | Order A: +CONFIRM `tx-2000` "sold after hold expiry" (TICKET-API). Order B: +EXPIRE `tx-2000` "hold expired at T0+30min" (EXPIRY_JOB), +CONFIRM `tx-2000` "sold from free seat" (TICKET-API) |
| core-api PAYMENT `tx-2000` | `PAID` | `PAID` (not touched) |
| core-api PAYMENT_LOCK | none | none |
| card balance `C0002` | 0 | 0 |

### Client answers
none (no client request in S18; the reconciler never answers a client).

### Final state
In both orders `tx-2000` ends `CONFIRMED` with `R1`, and the seat is sold once to `tx-2000`. The orders differ only in the partner history: Order A records a sale of a held seat past its expiry, Order B records an expiry followed by a sale of a free seat. No money, lock or second sale is affected.

### Invariants
- I1 PASS (both orders): one sale, to `tx-2000`.
- I2 PASS (both orders): the debit of 2000 ends in the sale to `tx-2000`.
- I3 PASS: Order A, the hold is not cleared but the seat is sold, which the invariant exempts. Order B, the hold is cleared at its expiry (`T0+30`), within one interval.
- I4 PASS: not applicable, the payment did not fail.
- I5 PASS (both orders): every status change and partner write has a history row with a section 3.4 reason.
- I6 PASS: no client answer in this scenario.
- I7 PASS: the reconciler's `ATTEMPTS` write commits before the remote confirm; no transaction spans a remote call.
- I8 PASS: exactly one sale; the confirm is idempotent on a repeat (`SOLD_TX_ID` = tx).
- I9 PASS: not applicable, no definite failure.
- I10 PASS (both orders): the row is `CONFIRMED` at `T0+30`; no lock exists.

### Plan gaps
none

### Verdict
CORRECT

## S19 Seat sold between pre-check and hold

### Steps
1. T0, client: `POST /reservation` for user 3000, `E2/S1`, card `C0003`. Transaction `tx-3000`.
2. T0, ticket-api to core-api: `POST /token/validate/3000`. Section 4 step 1. SUCCESS.
3. T0, ticket-api to partner: `GET /getEvents`, `GET /getEvent/E2`. Pre-check passes: `S1` 2000 HUF, `reserved` false, not started.
4. T0, OTHER-RESELLER to partner (after the pre-check, before ticket-api's hold): `POST /hold/E2/S1` (`tx-other`). FREE: hold until `T0+30`, history HOLD, 200 `HELD`. Section 3.1.
5. T0, OTHER-RESELLER to partner: `POST /confirm/E2/S1` (`tx-other`). `HOLD_TX_ID = tx-other`: sell, `RESERVATION_ID = R1`, history CONFIRM "sold", 200 `SOLD` `R1`. Section 3.1.
6. T0, ticket-api: insert `RESERVATION_LOCK` (3000, E2) with `tx-3000`. Section 4 step 2. Taken.
7. T0, ticket-api: insert `RESERVATION` `PENDING` (2000 HUF). No row exists for `E2/S1`, so the insert succeeds. History `null -> PENDING` "request accepted". Section 4 step 3.
8. T0, ticket-api to partner: `POST /hold/E2/S1` (`tx-3000`). `SOLD_TX_ID = tx-other`, so rule "sold or held by another tx": 90010. History `HOLD_REJECTED` "seat sold" (`tx-3000`, TICKET-API). Answer 422 `90010`. Section 3.1, 3.3 (definite).
9. T0, ticket-api: definite rejection, delete the row and write `PENDING -> FAILED` "hold rejected 90010" in the same transaction. Section 4 step 4.
10. T0, ticket-api: release the own lock (`tx-3000`). Section 4 step 9.
11. T0, ticket-api to client: 400, `errorCode` 20010 (from 90010), `transactionId` `tx-3000`. Section 3.5 definite failure. The row was created by this request, which is the case section 3.5 names; the row no longer exists at answer time, and the body still carries the transaction id. Applied as written.
12. T0 to T0+60 min: no further events for `tx-3000`. `tx-other` is sold, so the expiry job does nothing for `S1`. No reconciler rows.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION `tx-3000` | no row | no row (created at T0, deleted at T0) |
| ticket-api RESERVATION_HISTORY | no rows | 2 rows added: `null -> PENDING` "request accepted"; `PENDING -> FAILED` "hold rejected 90010" |
| ticket-api RESERVATION_LOCK (3000, E2) | none | none (taken and released at T0) |
| partner TICKET `S1` | FREE | SOLD to `tx-other`, `RESERVATION_ID = R1`; hold columns null |
| partner TICKET_HISTORY | no rows | 3 rows added: HOLD `tx-other` "held until T0+30min" (OTHER-RESELLER); CONFIRM `tx-other` "sold" (OTHER-RESELLER); HOLD_REJECTED `tx-3000` "seat sold" (TICKET-API) |
| core-api PAYMENT | no row for `tx-3000` | no row (no `/pay` call) |
| core-api PAYMENT_LOCK | none | none |
| card balance `C0003` | 3000 | 3000 |

### Client answers
- T0, user 3000, `POST /reservation` (`tx-3000`): HTTP 400, `errorCode` 20010, `transactionId` `tx-3000`, `success` false.
- Not a client of ticket-api, for completeness: OTHER-RESELLER got 200 `HELD` (`holdExpiresAt = T0+30min`) and 200 `SOLD` (`reservationId = R1`) from the partner.

### Final state
`S1` is sold to `tx-other` (`R1`). User 3000 gets a definite failure 400 20010 with `tx-3000`. No money moved, no `RESERVATION` row or lock remains for `tx-3000`, and the history records the rejected hold.

### Invariants
- I1 PASS: the seat was sold only to `tx-other`.
- I2 PASS: no debit for `tx-3000`, and none is owed.
- I3 PASS: not applicable, `tx-3000` never held the seat; `tx-other`'s sale is exempt.
- I4 PASS: not applicable, `tx-3000` never held the seat.
- I5 PASS: each `RESERVATION` change and each partner write has a section 3.4 reason (`HOLD_REJECTED` "seat sold").
- I6 PASS: the answer 400 20010 with `transactionId` follows section 3.5.
- I7 PASS: each write has its own transaction; the hold call ran outside any transaction.
- I8 PASS: no repeat in this scenario; no second sale.
- I9 PASS: after the definite failure, no debit occurred.
- I10 PASS: no non-terminal row and no lock remain.

### Plan gaps
none

### Verdict
CORRECT

## S20 Client repeats after a pending answer

### Steps
1. T0, client: `POST /reservation` for user 2000, `E2/S1`, card `C0002`. Transaction `tx-2000`.
2. T0, ticket-api to core-api: token validate. SUCCESS.
3. T0, ticket-api to partner: pre-check passes (`S1` 2000 HUF, `reserved` false, not started).
4. T0, ticket-api: lock (2000, E2) with `tx-2000`. Taken.
5. T0, ticket-api: insert `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted".
6. T0, ticket-api to partner: `POST /hold/E2/S1` (`tx-2000`). FREE: hold until `T0+30`, history HOLD, 200 `HELD`. Row `PENDING -> HELD`, `HOLD_EXPIRES_AT = T0+30`, history "seat held until T0+30min".
7. T0, ticket-api to core-api: `POST /pay` (`tx-2000`, 2000 HUF, `C0002`). Core processes it: debit to 0, `PAYMENT` `PAID` stored at T0. The answer does not arrive. ticket-api's read timeout is 30 s (reached, no answer, section 7).
8. T0+30 s, ticket-api: step 5 unknown. Row stays `HELD`. Answer 202 `20999`. Step 9: lock released.
9. T0+30 s, client: receives 202 `20999`, `tx-2000`.
10. T0+1 to T0+3 min, reconciler: `HELD` row, `UPDATED_AT = T0`, not older than 3 min. Not picked.
11. T0+2 min, client repeat 1: same request. Token valid; pre-check passes (the `reserved` flag is not checked, section 4 step 1). Lock (2000, E2) with new id `tx-R1`: taken (the first lock was released at T0+30 s). Insert `RESERVATION` `PENDING` violates `UQ_EVENT_SEAT`. Existing row: same user, `HELD`, so 202 `20999`, `transactionId` `tx-2000` (section 4 step 3). Step 9: release `tx-R1`'s lock. No row or history change.
12. T0+4 min, reconciler (pick 1): age 4 min > 3 min. `ATTEMPTS` 1, `UPDATED_AT = T0+4`. `HELD` -> `GET /pay/tx-2000` on core-api: `PAID` (stored at T0). History `HELD -> PAID` "payment found paid". Section 5. Then step 6: partner `POST /confirm/E2/S1` (`tx-2000`). Hold not past expiry, so sell: `RESERVATION_ID = R1`, history CONFIRM "sold". 200 `SOLD`. Row `PAID -> CONFIRMED`, `PARTNER_RESERVATION_ID = R1`, history "sale confirmed R1".
13. T0+10 min, client repeat 2: same request. Token valid; pre-check passes (`reserved` true, not checked). Lock with `tx-R2`: taken. Insert violates `UQ_EVENT_SEAT`. Existing row: same user, `CONFIRMED`, so 200 with that reservation (section 4 step 3). Step 9: release `tx-R2`'s lock. `eventName` and `endTime` are the stored `EVENT_NAME` and `EVENT_END` (not given in the scenario).
14. T0+30 min, partner expiry job: `S1` is `SOLD`, not picked. Reconciler: row terminal, never picked again.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION `tx-2000` | no row | `CONFIRMED`, `PARTNER_RESERVATION_ID = R1` (PENDING T0, HELD T0, PAID T0+4, CONFIRMED T0+4) |
| ticket-api RESERVATION_HISTORY | no rows | 4 rows added: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment found paid" (T0+4, reconciler); `PAID -> CONFIRMED` "sale confirmed R1" (T0+4) |
| ticket-api RESERVATION_LOCK | none | none (`tx-2000` released at T0+30 s; `tx-R1` and `tx-R2` released at once) |
| partner TICKET `S1` | FREE | SOLD to `tx-2000`, `RESERVATION_ID = R1`; hold columns null |
| partner TICKET_HISTORY | no rows | 2 rows added: HOLD `tx-2000` "held until T0+30min" (TICKET-API, T0); CONFIRM `tx-2000` "sold" (TICKET-API, T0+4) |
| core-api PAYMENT `tx-2000` | no row | `PAID` (2000 HUF, `C0002`, stored at T0) |
| core-api PAYMENT_LOCK | none | none |
| card balance `C0002` | 2000 | 0 (only one debit; the repeats never reached `/pay`) |

### Client answers
- T0+30 s, user 2000, first request: HTTP 202, `errorCode` 20999, `transactionId` `tx-2000`, `success` false.
- T0+2 min, repeat 1: HTTP 202, `errorCode` 20999, `transactionId` `tx-2000`, `success` false.
- T0+10 min, repeat 2: HTTP 200, `success` true, `transactionId` `tx-2000`, `eventName` (stored), `seatCode` `S1`, `startTime` `T0+7 days`, `endTime` (stored `EVENT_END`).

### Final state
`tx-2000` is `CONFIRMED` with `R1`. The reconciler settled the pending payment at `T0+4` and sold the seat once. The repeats only read the row (202, 202, then 200), and only one debit of 2000 HUF happened, so `C0002` is at 0. No lock remains.

### Invariants
- I1 PASS: one sale, to `tx-2000`.
- I2 PASS: the single debit of 2000 ends in the sale to `tx-2000`.
- I3 PASS: not applicable, the hold was consumed by the sale before expiry.
- I4 PASS: not applicable, the payment did not fail.
- I5 PASS: each status change and partner write has a section 3.4 reason.
- I6 PASS: the 202 answers are pending outcomes; the 200 is returned only for the `CONFIRMED` row.
- I7 PASS: no transaction spans the `/pay` or hold call; the repeats make no remote calls that change state.
- I8 PASS: the repeats never reached `/pay`, and the confirm of `tx-2000` ran once.
- I9 PASS: not applicable, no definite failure.
- I10 PASS: the row was `CONFIRMED` at `T0+4`; no lock outlived the request.

### Plan gaps
none

### Verdict
CORRECT

## S21 Client repeats while the earlier attempt is released

### Steps
1. T0, client: `POST /reservation` for user 2000, `E2/S1`, card `C0002`. Transaction `tx-2000`.
2. T0, ticket-api to core-api: token validate. SUCCESS. Pre-check passes (`S1` 2000 HUF, `reserved` false).
3. T0, ticket-api: lock (2000, E2) with `tx-2000`. Taken.
4. T0, ticket-api: insert `RESERVATION` `PENDING`; history `null -> PENDING` "request accepted".
5. T0, ticket-api to partner: `POST /hold/E2/S1` (`tx-2000`). The partner stores the hold until `T0+30` and writes HOLD. Its answer is lost: read timeout 30 s (section 7). Unknown outcome (section 3.3).
6. T0+30 s, ticket-api: step 4 unknown. Row stays `PENDING` (no write, no `/pay`). Answer 503 `20404`. Step 9: lock released.
7. T0+30 s, client: receives 503 `20404`, `transactionId` `tx-2000`, `success` false.
8. T0+1 min, client repeat 1: same request. Token valid; pre-check passes (`reserved` true, not checked). Lock with `tx-R1`: taken (released at T0+30 s). Insert violates `UQ_EVENT_SEAT`. Existing row: same user, `PENDING`, so 409 `20012` with `transactionId` `tx-2000` (section 4 step 3). Step 9: release `tx-R1`'s lock. No row change.
9. T0+1 to T0+3 min, reconciler: `PENDING` row, `UPDATED_AT = T0`, not older than 3 min. Not picked.
10. T0+4 min, reconciler (pick 1): `ATTEMPTS` 1, `UPDATED_AT = T0+4`. `PENDING -> CANCELLING` "hold outcome unknown". Step 7: partner `POST /cancel/E2/S1` with reason "hold outcome unknown" (`tx-2000`). `HOLD_TX_ID = tx-2000`, so clear the hold, history CANCEL "hold outcome unknown". 200 `FREE`. Row deleted, history `CANCELLING -> CANCELLED` "seat released" in the same transaction.
11. T0+6 min, client repeat 2: a new request with a new transaction `tx-R2` (section 2.3: one id per client request). Token valid; pre-check passes (`S1` FREE, 2000 HUF). Lock `tx-R2`: taken. Insert `PENDING`: the key is free, so it succeeds; history `null -> PENDING` "request accepted".
12. T0+6 min, ticket-api to partner: `POST /hold/E2/S1` (`tx-R2`). FREE: hold until `T0+36`, history HOLD. 200 `HELD`. Row `PENDING -> HELD`, history "seat held until T0+36min".
13. T0+6 min, ticket-api to core-api: `POST /pay` (`tx-R2`, 2000 HUF, `C0002`). Core: no `PAYMENT` row for `tx-R2`, no lock; card owned, valid, currency matches, balance 2000 >= 2000. Debit to 0, `PAYMENT` `PAID`, 200. Row `HELD -> PAID`, history "payment accepted".
14. T0+6 min, ticket-api to partner: `POST /confirm/E2/S1` (`tx-R2`). Hold not past expiry, so sell: `RESERVATION_ID = R2`, history CONFIRM "sold". 200 `SOLD`. Row `PAID -> CONFIRMED`, history "sale confirmed R2".
15. T0+6 min, ticket-api: step 9, release `tx-R2`'s lock. Answer 200.
16. T0+6 min, client: receives 200 `success` true, `transactionId` `tx-R2`, `eventName` (stored), `seatCode` `S1`, `startTime` `T0+7 days`, `endTime` (stored).
17. T0+30 min, partner expiry job: no hold for `tx-2000` (cancelled at T0+4). `S1` is `SOLD`. Nothing to do.
18. T0+6 to T0+60 min, reconciler: `CONFIRMED` row is terminal. No locks.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION `tx-2000` | no row | deleted at T0+4 (`PENDING` T0; final history row in the same transaction) |
| ticket-api RESERVATION `tx-R2` | no row | `CONFIRMED`, `PARTNER_RESERVATION_ID = R2` (PENDING T0+6, HELD T0+6, PAID T0+6, CONFIRMED T0+6) |
| ticket-api RESERVATION_HISTORY | no rows | 7 rows added: `tx-2000`: `null -> PENDING` "request accepted" (T0); `PENDING -> CANCELLING` "hold outcome unknown" (T0+4); `CANCELLING -> CANCELLED` "seat released" (T0+4). `tx-R2`: `null -> PENDING` "request accepted" (T0+6); `PENDING -> HELD` "seat held until T0+36min" (T0+6); `HELD -> PAID` "payment accepted" (T0+6); `PAID -> CONFIRMED` "sale confirmed R2" (T0+6) |
| ticket-api RESERVATION_LOCK | none | none (all released within their request; the stale-lock sweep found nothing) |
| partner TICKET `S1` | FREE | `tx-2000` hold T0 to T0+4, then FREE; `tx-R2` hold T0+6, then SOLD to `tx-R2`, `RESERVATION_ID = R2` |
| partner TICKET_HISTORY | no rows | 4 rows added: HOLD `tx-2000` "held until T0+30min" (TICKET-API, T0); CANCEL `tx-2000` "hold outcome unknown" (TICKET-API, T0+4); HOLD `tx-R2` "held until T0+36min" (TICKET-API, T0+6); CONFIRM `tx-R2` "sold" (TICKET-API, T0+6) |
| core-api PAYMENT | no rows | `tx-R2` `PAID` (2000 HUF, `C0002`, T0+6); no row for `tx-2000` |
| core-api PAYMENT_LOCK | none | none |
| card balance `C0002` | 2000 | 0 (one debit, for `tx-R2`) |

### Client answers
- T0+30 s, user 2000, first request: HTTP 503, `errorCode` 20404, `transactionId` `tx-2000`, `success` false.
- T0+1 min, repeat 1: HTTP 409, `errorCode` 20012, `transactionId` `tx-2000`, `success` false.
- T0+6 min, repeat 2: HTTP 200, `success` true, `transactionId` `tx-R2`, `eventName` (stored), `seatCode` `S1`, `startTime` `T0+7 days`, `endTime` (stored).

### Final state
The seat is sold once, to `tx-R2` (`R2`), for user 2000, with one debit of 2000 HUF on `C0002` (now 0). The first attempt `tx-2000` never paid, its hold was cancelled by the reconciler at `T0+4`, and its row was deleted with a final history row. The client's second request, made after the release, succeeded. No lock remains.

### Invariants
- I1 PASS: one sale, to `tx-R2`.
- I2 PASS: the only debit (`tx-R2`) ends in the sale to `tx-R2`.
- I3 PASS: the hold of `tx-2000` was cleared at `T0+4`, before its expiry; no expiry occurred.
- I4 PASS: the hold of `tx-2000` was released (cancel) although no payment was attempted for it.
- I5 PASS: every status change and partner write has a section 3.4 reason (CANCEL "hold outcome unknown", CANCELLED "seat released").
- I6 PASS: 503 20404 and 409 20012 are definite failures listed in section 3.5 with `transactionId`; the 200 belongs to a `CONFIRMED` row.
- I7 PASS: each remote call ran outside any transaction; the cancel ran after the `CANCELLING` write committed.
- I8 PASS: `tx-2000` was never repeated and never reached `/pay`; `tx-R2` paid once.
- I9 PASS: after the 503 definite answer, `tx-2000` was never debited.
- I10 PASS: `tx-2000` was terminal at `T0+4` and `tx-R2` at `T0+6`; no lock outlived its request.

### Plan gaps
none

### Verdict
CORRECT

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S17 Refund fails at first | CORRECT | none | 0 |
| S18 Expiry job and confirm at the same moment (both orders) | CORRECT | none | 0 |
| S19 Seat sold between pre-check and hold | CORRECT | none | 0 |
| S20 Client repeats after a pending answer | CORRECT | none | 0 |
| S21 Client repeats while the earlier attempt is released | CORRECT | none | 0 |
