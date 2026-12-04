# FEAT-01 validation round 1-b: scenarios S7 to S12

Source: [plan.md](../plan.md) (version 1) and [scenarios.md](../scenarios.md). Each scenario is simulated strictly by plan.md. Times are relative to T0. Transaction ids are generated per client request and named here as `tx-S7` etc. (`tx-3` is the second buyer in S10).

## Conventions and gap catalogue

Assumptions that apply to every scenario. Each one is a plan gap; the per-scenario "Plan gaps" sections refer to these IDs.

- **G1 Reason text.** plan.md gives a REASON for some history rows only. Missing: `RESERVATION_HISTORY` `null -> PENDING`, `PENDING -> HELD`, `HELD -> PAID`, `PAID -> CONFIRMED`, `CANCELLING -> CANCELLED`, the reconciler's `HELD -> CANCELLING` (section 5 gives none); partner `HOLD` and `CONFIRM` rows (section 3.1 gives none). I5 requires a reason. Assumed: the transition name (for example `hold placed`), or the reason of the step that moved the row to `CANCELLING`. For the reconciler's void: `payment not found, voided`.
- **G2 Lock release outside the request flow.** `RESERVATION_LOCK` is released only in section 4 step 9, which belongs to the client request. After a crash (S8, S9) nothing releases it, and section 5 never mentions it. Read literally, the lock stays and every later purchase of this user for this event gets 20012. Assumed: the reconciler releases the lock when it deletes the row or sets `CONFIRMED`.
- **G3 Client answer when ticket-api crashes.** The plan has no answer for a client whose ticket-api instance dies; main-api behaviour is not described. Assumed: no business answer; the client gets a transport or gateway error.
- **G4 Reconciler placement.** Section 5 says "single instance" without saying which one. S10 and S11 depend on it. Assumed: instance 1, the one that cannot reach the partner. Alternative: instance 2 reconciles; then `tx-S10` (S11: `tx-S11`) is confirmed at T0+4 min while the hold is still `HELD` (sale by rule 3), not at T0+40 min.
- **G5 Non-terminal row blocks a seat the partner shows free.** The plan does not say whether ticket-api instances share one database. Assumed: yes, because `UQ_EVENT_SEAT` and `RESERVATION_LOCK` only work across instances on one database. With that, a `PAID` row keeps the seat key taken, so buyers get 20010 at section 4 step 3 while the partner reports `FREE`. The plan does not say whether this is intended.
- **G6 ATTEMPTS and UPDATED_AT.** Section 5 says every handled row increments `ATTEMPTS`, but not whether that write touches `UPDATED_AT`. Assumed: yes (every row write sets `UPDATED_AT`). Result: a row that keeps failing is retried every 4 min (a failed attempt at T is followed by the next eligible tick at T+4 min, because the age must be strictly more than 3 min). If not: retry every minute, `ATTEMPTS` reaches 20 after about 20 min, and `ERROR` journal entries follow.
- **G7 Balance rejection code.** Section 3.2 does not name the code for insufficient funds; section 4 step 5 maps only 10100, 10101, 10102 by name. Assumed: 10102. If it is outside 10100 to 10102, the client gets 400 20999 instead.
- **G8 HTTP status of 10107.** Section 3.2 gives "400 / 401 / 409" for `/pay` without a per-code mapping, and 10107 to 10109 have no status. Assumed: 409 for 10107.
- **G9 Client cannot learn the outcome after 20999.** The 20999 answer carries a transaction id, but the plan has no status read for a client, and section 5 says the reconciler never answers a client. Assumed: the final outcome is visible only inside the system (history, journal, support).

Other conventions:
- Timing: a remote call to an unreachable partner or core fails after the connect timeout of 10 s (section 1); the client answer is at call start + 10 s.
- The reconciler and the expiry job run at full minutes. A row written at about T0 is skipped at T0+1, T0+2, T0+3 min (age not more than 3 min) and first handled at T0+4 min.
- Where a scenario says a service is down during a call, the call is placed after the outage starts (scenario timing, not a plan rule). For S10 to S12 the confirm or cancel call is after T0+1 s.
- Holds written at about T0 expire at T0+30 min plus milliseconds. The partner expiry job at T0+30 min does not see them as expired; it clears them at T0+31 min. That is 59.x s after expiry, within `EXPIRY_JOB_INTERVAL` (I3).

---

## S7 Payment request lost, arrives late

### Steps
1. T0 | client | `POST /reservation` for user 2000, `E2/S1`, card `C0002`, via main-api | section 4 step 1 | ticket-api validates the token with core (valid to T0+90): ok. Partner pre-check: `S1` not reserved, `E2` not started: ok.
2. T0 | ticket-api | take `RESERVATION_LOCK` (2000, E2); insert `RESERVATION` `PENDING` `tx-S7`; history `null -> PENDING` | section 4 steps 2 and 3 | ok (G1 for the reason).
3. T0 | partner | `POST /hold` E2/S1 `tx-S7` | section 3.1 hold rule: no hold yet, not sold, set hold to T0+30 min; history `HOLD` | 200 `HELD`, `holdExpiresAt` T0+30 min.
4. T0 | ticket-api | conditional update `PENDING -> HELD`, store `HOLD_EXPIRES_AT`; history `PENDING -> HELD` | section 4 step 4 | ok.
5. T0 | ticket-api -> core | `POST /pay` `tx-S7`; the request is lost in the network and never reaches core; read timeout 30 s | section 4 step 5 (unknown), section 3.3 (timeout = unknown) | row stays `HELD`.
6. T0+30 s | ticket-api | answer the client; step 9: release `RESERVATION_LOCK` | section 4 step 5 (unknown: `400 20999` with the transaction id), step 9 | client gets 400 20999 `tx-S7`.
7. T0+1 to T0+3 min | reconciler | ticks; row age not more than 3 min | section 5 | row skipped.
8. T0+4 min | reconciler | row `HELD`, age more than 3 min; `ATTEMPTS` 0 -> 1; action `HELD`: `GET /pay/tx-S7` | section 5, row `HELD` | core: no `PAYMENT`, no lock -> `NOT_FOUND`.
9. T0+4 min | reconciler -> core | `POST /pay/tx-S7/void`: no row, no lock -> store `VOIDED` (user, card, amount, currency null) | section 3.2 void rule; section 5 `NOT_FOUND` -> void | 200 `VOIDED`.
10. T0+4 min | ticket-api | conditional update `HELD -> CANCELLING`, reason per G1 | section 5 `HELD`, section 4 step 7 | ok.
11. T0+4 min | reconciler -> partner | `POST /cancel` E2/S1 with reason | section 4 step 7; section 3.1 cancel rule 1 (`HOLD_TX_ID` = tx: clear hold, history `CANCEL` with reason) | 200 `FREE`.
12. T0+4 min | ticket-api | delete the `RESERVATION` row; history `CANCELLING -> CANCELLED` | section 4 step 7 (success -> delete, final history row) | seat key free.
13. T0+6 min | core | the delayed original `POST /pay` `tx-S7` arrives; invalid parameters: no; `PAYMENT` `VOIDED` exists -> answer its stored outcome 10107 | section 3.2 `/pay` rules 1 and 2 | nothing debited. The answer goes to a ticket-api call that has already ended, so no client sees it.
14. T0+30 min | partner expiry job | no hold on `S1` | section 3.1 expiry job | no change.

### State changes

| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (row inserted T0, deleted T0+4 min) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` (T0), `PENDING -> HELD` (T0), `HELD -> CANCELLING` (T0+4 min, reason per G1), `CANCELLING -> CANCELLED` (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | none (taken T0, released T0+30 s) |
| partner TICKET `S1` (hold/sold) | FREE (no hold, no sale) | FREE (HELD T0 to T0+4 min; hold cleared at T0+4 min) |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` (T0), `CANCEL` (T0+4 min, reason of the cancel) |
| core-api PAYMENT | none | 1 row added: `tx-S7`, `VOIDED` (T0+4 min); user, card, amount, currency null |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 2000 |

### Client answers
- T0+30 s: HTTP 400, `errorCode` 20999, `transactionId` `tx-S7`.

### Final state
The reservation row is deleted at T0+4 min, the seat is `FREE`, and no money moved. Core stores `tx-S7` as `VOIDED`, so the delayed `/pay` at T0+6 min is refused with 10107 and cannot debit. The client was told 20999 and has no defined way to learn that the purchase ended without a sale (G9).

### Invariants
- I1 PASS: no sale took place.
- I2 PASS: nothing was debited; the late `/pay` was refused.
- I3 PASS: the hold was cleared at T0+4 min, before its expiry at T0+30 min.
- I4 PASS: the hold of `tx-S7` was released; the payment was voided, not failed.
- I5 PASS, conditional on G1: every change has a history row; the reason is missing for some rows (G1).
- I6 PASS: the client got only 400 20999, never a success.
- I7 PASS: each step is its own transaction; core never waits on ticket-api.
- I8 PASS: the repeated `/pay` `tx-S7` was answered from the stored `VOIDED` row, with no debit.
- I9 PASS: no definite failure was answered; nothing was debited.
- I10 PASS: the reservation reached a terminal state (deleted) at T0+4 min.

### Plan gaps
- G1: reason for `null -> PENDING`, `PENDING -> HELD`, `HELD -> CANCELLING` (reconciler), `CANCELLING -> CANCELLED`, partner `HOLD` and `CANCEL`. Assumed transition names, reconciler void reason `payment not found, voided`.
- G8: HTTP status of the late `/pay` answer (10107). Assumed 409. Not visible to any client.
- G9: client has no way to learn the outcome after 20999.

### Verdict
DEFECT: no invariant fails, but there are plan gaps (G1, G8, G9).

---

## S8 ticket-api crash after hold

### Steps
1. T0 | client | `POST /reservation` for user 2000, `E2/S1`, `C0002` | section 4 steps 1 and 2 | token ok; pre-check free; `RESERVATION_LOCK` (2000, E2) taken.
2. T0 | ticket-api | insert `RESERVATION` `PENDING` `tx-S8`; history `null -> PENDING` | section 4 step 3 | ok (G1).
3. T0 | partner | `POST /hold` E2/S1 `tx-S8` | section 3.1 hold rule | 200 `HELD`, expiry T0+30 min; history `HOLD`.
4. T0 | ticket-api | `PENDING -> HELD`, store `HOLD_EXPIRES_AT`; history | section 4 step 4 | ok.
5. T0 + a few ms | ticket-api | crashes before calling `/pay` | section 4 step 5 not reached | no `/pay`, no client answer from ticket-api. `RESERVATION_LOCK` (2000, E2) stays because step 9 did not run (G2).
6. T0+1 min | ticket-api restarts; reconciler tick | row age less than 3 min | section 5 | skipped.
7. T0+2 and T0+3 min | reconciler | row age less than 3 min (at T0+3 min it is 3 min minus milliseconds) | section 5 | skipped.
8. T0+4 min | reconciler | row `HELD`, age more than 3 min; `ATTEMPTS` 0 -> 1; `GET /pay/tx-S8` | section 5 `HELD` | core: `NOT_FOUND`.
9. T0+4 min | reconciler -> core | `POST /pay/tx-S8/void` -> store `VOIDED` | section 3.2 void; section 5 | 200 `VOIDED`.
10. T0+4 min | ticket-api | `HELD -> CANCELLING`, reason per G1 | section 5 `HELD` | ok.
11. T0+4 min | reconciler -> partner | `POST /cancel` E2/S1 with reason | section 4 step 7, section 3.1 cancel rule 1 | `HOLD_TX_ID` = tx: hold cleared, history `CANCEL`; 200 `FREE`.
12. T0+4 min | ticket-api | delete row; history `CANCELLING -> CANCELLED`; release `RESERVATION_LOCK` | section 4 step 7; release by G2 assumption | seat key free; lock free.
13. T0+30 min | partner expiry job | no hold on `S1` | section 3.1 | no change.

### State changes

| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (inserted T0, deleted T0+4 min) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` (T0), `PENDING -> HELD` (T0), `HELD -> CANCELLING` (T0+4 min), `CANCELLING -> CANCELLED` (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | none (taken T0; released T0+4 min by G2 assumption; read literally, it stays forever) |
| partner TICKET `S1` | FREE | FREE (HELD T0 to T0+4 min) |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` (T0), `CANCEL` (T0+4 min) |
| core-api PAYMENT | none | 1 row added: `tx-S8`, `VOIDED` (T0+4 min) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 2000 |

### Client answers
- None from ticket-api: the instance crashed before answering. The plan defines no answer for this case (G3).

### Final state
The row is deleted at T0+4 min and the seat is `FREE`. No money moved. The lock is released only because of the G2 assumption; if the plan is taken literally, user 2000 is blocked from every future purchase of `E2` with 20012.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit.
- I3 PASS: hold cleared at T0+4 min, before expiry at T0+30 min.
- I4 PASS: hold released after the payment was voided.
- I5 PASS, conditional on G1: history written for every change; reasons are assumed (G1).
- I6 PASS: no success was given; no mapped error reached the client either (G3).
- I7 PASS: no transaction spans a remote call; the crash left no open transaction.
- I8 PASS: no repeated debit or sale.
- I9 PASS: no definite failure answer, nothing debited.
- I10 PASS: the reservation was deleted at T0+4 min.

### Plan gaps
- G1: reasons for `null -> PENDING`, `PENDING -> HELD`, `HELD -> CANCELLING`, `CANCELLING -> CANCELLED`, partner `HOLD`.
- G2: no rule releases `RESERVATION_LOCK` after a crash or in the reconciler. Assumed: released when the reconciler deletes the row. Without this rule user 2000 is locked out of `E2` with 20012 indefinitely.
- G3: no answer defined for the client when ticket-api crashes; main-api behaviour unknown.

### Verdict
DEFECT: no invariant fails; plan gaps G1, G2, G3. G2 is a serious gap (permanent lock if taken literally).

---

## S9 ticket-api crash after payment

### Steps
1. T0 | client | `POST /reservation` user 2000, `E2/S1`, `C0002` | section 4 steps 1 and 2 | token ok; pre-check free; lock taken.
2. T0 | ticket-api | insert `PENDING` `tx-S9`; history `null -> PENDING` | section 4 step 3 | ok (G1).
3. T0 | partner | `POST /hold` | section 3.1 hold rule | 200 `HELD`, expiry T0+30 min; history `HOLD`.
4. T0 | ticket-api | `PENDING -> HELD`; history | section 4 step 4 | ok.
5. T0 | ticket-api -> core | `POST /pay` `tx-S9` | section 3.2 `/pay`: lock, token, card owned by 2000, balance 2000 >= 2000 | debit: `C0002` 2000 -> 0; store `PAID`; release `PAYMENT_LOCK`; 200 success.
6. T0 + a few ms | ticket-api | crashes before writing `HELD -> PAID` | section 4 step 5 success not persisted | row stays `HELD`; no client answer; `RESERVATION_LOCK` stays (G2).
7. T0+1 to T0+3 min | reconciler | row age not more than 3 min | section 5 | skipped.
8. T0+4 min | reconciler | row `HELD`, age more than 3 min; `ATTEMPTS` 0 -> 1; `GET /pay/tx-S9` | section 5 `HELD` | core: 200 `PAID`. Row `HELD -> PAID`, history (G1), then step 6.
9. T0+4 min | reconciler -> partner | `POST /confirm` E2/S1 `tx-S9`: `HOLD_TX_ID` = tx, hold not expired (T0+30 min): sell; set `SOLD_TX_ID`, new `RESERVATION_ID`, clear hold; history `CONFIRM` | section 3.1 confirm rule 2 (held by this tx), section 5 `PAID` | 200 `SOLD`, `reservationId`.
10. T0+4 min | ticket-api | `PAID -> CONFIRMED`, store `PARTNER_RESERVATION_ID`; history; release `RESERVATION_LOCK` (G2) | section 4 step 6 success; section 5 `PAID` | `CONFIRMED` stays.
11. T0+30 min | partner expiry job | seat sold: skipped | section 3.1 | no change.

### State changes

| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | 1 row `CONFIRMED` (`tx-S9`, `PARTNER_RESERVATION_ID` set) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` (T0), `PENDING -> HELD` (T0), `HELD -> PAID` (T0+4 min), `PAID -> CONFIRMED` (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | none (taken T0, released T0+4 min by G2 assumption) |
| partner TICKET `S1` | FREE | SOLD (`SOLD_TX_ID` = `tx-S9`, `RESERVATION_ID` set; hold cleared) |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` (T0), `CONFIRM` (T0+4 min) |
| core-api PAYMENT | none | 1 row added: `tx-S9`, `PAID` (T0) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 0 |

### Client answers
- None: ticket-api crashed before answering (G3).

### Final state
The purchase completed without the client: the seat is sold to `tx-S9`, the reservation is `CONFIRMED` at T0+4 min, and the 2000 HUF debit stands as payment for that sale. The lock is released only under the G2 assumption; the client never received a reservation id.

### Invariants
- I1 PASS: one sale.
- I2 PASS: the debit ended in a sale of the seat to `tx-S9` after the reconciler settled.
- I3 PASS: the hold was turned into a sale before its expiry.
- I4 PASS: not applicable (no definite failure).
- I5 PASS, conditional on G1: history for each change; reasons assumed.
- I6 PASS: no success given to the client; no mapped error either (G3).
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the reconciler read `/pay` status and did not pay again; the confirm was applied once.
- I9 PASS: no definite failure; no refund needed.
- I10 PASS: the reservation reached `CONFIRMED` at T0+4 min.

### Plan gaps
- G1: reasons for `null -> PENDING`, `PENDING -> HELD`, `HELD -> PAID`, `PAID -> CONFIRMED`, partner `HOLD`.
- G2: `RESERVATION_LOCK` not released by the reconciler; assumed released at `CONFIRMED`.
- G3: no client answer defined for a ticket-api crash.

### Verdict
DEFECT: no invariant fails; plan gaps G1, G2, G3.

---

## S10 Partner down at confirm, seat resold

### Steps
1. T0 | client | `POST /reservation` user 2000, `E2/S1`, `C0002` | section 4 steps 1 to 3 | token ok; partner reachable; pre-check free; lock taken; insert `PENDING` `tx-S10`; history `null -> PENDING`.
2. T0 | partner | `POST /hold` E2/S1 `tx-S10` | section 3.1 hold rule | 200 `HELD`, expiry T0+30 min; history `HOLD`. ticket-api: `PENDING -> HELD` (history).
3. T0 to T0+1 s | ticket-api -> core | `POST /pay` `tx-S10` | section 3.2 `/pay` success | debit `C0002` 2000 -> 0; `PAID`; `PAYMENT_LOCK` released; 200. ticket-api: `HELD -> PAID` (history), at about T0+1 s (C-timing).
4. about T0+1 s | ticket-api -> partner | step 6: `POST /confirm` E2/S1 `tx-S10`; partner unreachable; connect timeout 10 s | section 3.3 unknown; section 4 step 6 unknown | row stays `PAID`.
5. about T0+11 s | client | answer; step 9 releases `RESERVATION_LOCK` (2000, E2) | section 4 step 6 unknown | 400 20999 `tx-S10`.
6. T0+4 min | reconciler | row `PAID`, age more than 3 min; `ATTEMPTS` 0 -> 1; step 6: `POST /confirm` unreachable | section 5 `PAID`; G6 | unknown; row stays `PAID`.
7. T0+8, +12, +16, +20, +24, +28, +32, +36 min | reconciler | same attempt, each fails; `ATTEMPTS` up to 9 | section 5; G6 | unknown.
8. T0+30 min | partner expiry job | hold expires at T0+30 min plus milliseconds; not yet expired at this tick | section 3.1 expiry | none.
9. T0+31 min | partner expiry job (keeps running during the outage) | `HOLD_EXPIRES_AT` <= NOW and `SOLD_TX_ID` null: clear hold; history `EXPIRE`, reason `hold expired at ...` | section 3.1 expiry; I3 | `S1` `FREE`; 59.x s after expiry, within the interval.
10. T0+35 min | client: user 3000, `C0003`, via second ticket-api instance | `POST /reservation` `E2/S1` | section 4 steps 1 and 2 | token ok; partner pre-check: `S1` free; `RESERVATION_LOCK` (3000, E2) taken.
11. T0+35 min | second instance | step 3: insert `RESERVATION` `PENDING` `tx-3` for `E2/S1`: `UQ_EVENT_SEAT` violated by the `PAID` row `tx-S10` (shared database, G5) -> release lock | section 4 step 3 | 400 20010. No insert, no partner hold, no `/pay`.
12. T0+36 min | reconciler | step 6 confirm: unreachable | section 5 `PAID` | unknown; `ATTEMPTS` 9.
13. T0+40 min | reconciler (instance 1, G4) | step 6: `POST /confirm` `tx-S10`; partner reachable (outage ends at T0+40 min); `S1`: `SOLD_TX_ID` null, `HOLD_TX_ID` null -> `FREE` -> sell with reason `confirmed after hold expiry`; new `RESERVATION_ID`; history `CONFIRM` | section 3.1 confirm rule 4; section 5 `PAID` | 200 `SOLD`. ticket-api: `PAID -> CONFIRMED`, `PARTNER_RESERVATION_ID`; `ATTEMPTS` 10.
14. T0+40 min | partner expiry job | seat sold: skipped | section 3.1 | none.

### State changes

| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | 1 row `CONFIRMED` (`tx-S10`) at T0+40 min |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` (T0), `PENDING -> HELD` (T0), `HELD -> PAID` (T0+1 s), `PAID -> CONFIRMED` (T0+40 min) |
| ticket-api RESERVATION_LOCK | none | none (2000's lock taken T0, released T0+11 s; user 3000's lock taken and released at T0+35 min) |
| partner TICKET `S1` | FREE | SOLD to `tx-S10` at T0+40 min (HELD T0 to T0+31 min, then FREE T0+31 to T0+40 min) |
| partner TICKET_HISTORY | none | 3 rows added: `HOLD` (T0), `EXPIRE` (T0+31 min), `CONFIRM` (T0+40 min, reason `confirmed after hold expiry`) |
| core-api PAYMENT | none | 1 row added: `tx-S10`, `PAID` (T0+1 s) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000, C0003 3000 | C0002 0, C0003 3000 |

### Client answers
- User 2000, about T0+11 s: HTTP 400, `errorCode` 20999, `transactionId` `tx-S10`.
- User 3000, T0+35 min: HTTP 400, `errorCode` 20010; no transaction id stated by the plan (step 3 has no answer body rule).

### Final state
`tx-S10` is `CONFIRMED` at T0+40 min with `S1` sold to it; the 2000 HUF debit ends in that sale, so no double sale and no money lost. Between T0+31 min and T0+40 min the partner showed `S1` free, yet user 3000 was refused with 20010 by the stuck `PAID` row (G5). User 2000 was charged, got 20999 at T0+11 s, and has no defined way to learn the seat was issued 40 min later (G9). If the reconciler runs on instance 2 (G4), `tx-S10` is confirmed at T0+4 min instead, and user 3000's answer is unchanged.

### Invariants
- I1 PASS: `S1` is sold to `tx-S10` only; the second buyer was refused before any sale.
- I2 PASS: the debit of `tx-S10` ends in its sale after the reconciler settled.
- I3 PASS: hold cleared at T0+31 min, 59.x s after its expiry; the seat was not sold then.
- I4 PASS: not applicable (no definite payment failure).
- I5 PASS, conditional on G1: history row for every change; reasons assumed for normal transitions.
- I6 PASS: user 2000 got only 20999; user 3000 got only 20010.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the confirm was applied once; repeated attempts before T0+40 min had no effect.
- I9 PASS: no definite failure answer.
- I10 PASS: `tx-S10` reached `CONFIRMED` at T0+40 min, the first moment the partner was reachable again.

### Plan gaps
- G1: reasons for normal transitions (see catalogue).
- G4: which instance runs the single reconciler (assumed instance 1; the outcome timing depends on it).
- G5: a `PAID` row blocks `UQ_EVENT_SEAT` while the partner shows the seat free; user 3000 gets 20010 for 9 min. Assumed shared database and the 20010 mapping of section 4 step 3.
- G6: `ATTEMPTS` write and `UPDATED_AT`; assumed the retry every 4 min. If `UPDATED_AT` is not touched, the row is retried every minute, reaches 20 attempts at about T0+23 min, and the `ERROR` alert fires from then on.
- G9: no client status read; user 2000 cannot learn the outcome.

### Verdict
DEFECT: no invariant fails; plan gaps G1, G4, G5, G6, G9. G5 is a design question with user impact: a seat the partner shows free is refused for 9 minutes.

---

## S11 Partner down at confirm, seat still free

### Steps
1. T0 | client | `POST /reservation` user 2000, `E2/S1`, `C0002` | section 4 steps 1 to 3 | token ok; pre-check free; lock taken; insert `PENDING` `tx-S11`.
2. T0 | partner | `POST /hold` | section 3.1 | 200 `HELD`, expiry T0+30 min; history `HOLD`. ticket-api: `PENDING -> HELD`.
3. T0 to T0+1 s | ticket-api -> core | `POST /pay` | section 3.2 success | debit `C0002` 2000 -> 0; `PAID`; `PAYMENT_LOCK` released; 200. ticket-api: `HELD -> PAID`.
4. about T0+1 s | ticket-api -> partner | step 6 `POST /confirm` unreachable; connect timeout 10 s | section 3.3, section 4 step 6 | unknown; row stays `PAID`.
5. about T0+11 s | client | answer; step 9 releases lock | section 4 step 6 | 400 20999 `tx-S11`.
6. T0+4 min | reconciler | row `PAID`, age more than 3 min; `ATTEMPTS` 1; step 6 unreachable | section 5 `PAID`; G6 | unknown.
7. T0+8 to T0+36 min | reconciler | same attempt every 4 min, all fail (9 attempts) | section 5; G6 | unknown.
8. T0+30 min | partner | hold not yet expired | section 3.1 | none.
9. T0+31 min | partner expiry job | clear hold; history `EXPIRE` with reason `hold expired at ...` | section 3.1 expiry | `S1` `FREE`.
10. T0+40 min | reconciler (instance 1, G4) | step 6 `POST /confirm` `tx-S11`; partner reachable; `S1` `FREE` -> sell, reason `confirmed after hold expiry`; history `CONFIRM` | section 3.1 confirm rule 4; section 5 `PAID` | 200 `SOLD`. ticket-api: `PAID -> CONFIRMED`, `PARTNER_RESERVATION_ID`; `ATTEMPTS` 10.
11. T0+40 min | partner expiry job | seat sold: skipped | section 3.1 | none.

### State changes

| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | 1 row `CONFIRMED` (`tx-S11`) at T0+40 min |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` (T0), `PENDING -> HELD` (T0), `HELD -> PAID` (T0+1 s), `PAID -> CONFIRMED` (T0+40 min) |
| ticket-api RESERVATION_LOCK | none | none (taken T0, released T0+11 s) |
| partner TICKET `S1` | FREE | SOLD to `tx-S11` at T0+40 min (HELD T0 to T0+31 min, FREE T0+31 to T0+40 min) |
| partner TICKET_HISTORY | none | 3 rows added: `HOLD` (T0), `EXPIRE` (T0+31 min), `CONFIRM` (T0+40 min, reason `confirmed after hold expiry`) |
| core-api PAYMENT | none | 1 row added: `tx-S11`, `PAID` (T0+1 s) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 0 |

### Client answers
- User 2000, about T0+11 s: HTTP 400, `errorCode` 20999, `transactionId` `tx-S11`.

### Final state
`tx-S11` is `CONFIRMED` at T0+40 min and the seat is sold to it, so the debit is matched by a sale. Between T0+31 min and T0+40 min the seat was `FREE` at the partner and could have been sold to someone else; in this scenario nobody buys it. The client was never told the result (G9). If the reconciler runs on instance 2 (G4), the confirm happens at T0+4 min while the hold is still `HELD`.

### Invariants
- I1 PASS: one sale.
- I2 PASS: debit ended in a sale of the seat to `tx-S11`.
- I3 PASS: hold cleared at T0+31 min, 59.x s after expiry.
- I4 PASS: not applicable.
- I5 PASS, conditional on G1.
- I6 PASS: only 20999 was given.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the confirm applied once.
- I9 PASS: no definite failure.
- I10 PASS: reached `CONFIRMED` at T0+40 min when the partner was reachable again.

### Plan gaps
- G1: reasons for normal transitions.
- G4: reconciler placement (assumed instance 1).
- G6: `UPDATED_AT` on `ATTEMPTS` write (assumed retry every 4 min).
- G9: client cannot learn the outcome.

### Verdict
DEFECT: no invariant fails; plan gaps G1, G4, G6, G9.

---

## S12 Payment rejected, partner down at cancel

### Steps
1. T0 | client | `POST /reservation` user 1000, `E2/S1`, `C0001` (balance 1000) | section 4 steps 1 to 3 | token ok (valid to T0+90); partner reachable; pre-check free; lock (1000, E2) taken; insert `PENDING` `tx-S12`; history `null -> PENDING`.
2. T0 | partner | `POST /hold` E2/S1 `tx-S12` | section 3.1 | 200 `HELD`, expiry T0+30 min; history `HOLD`. ticket-api: `PENDING -> HELD`.
3. about T0+1 s | ticket-api -> core | `POST /pay` `tx-S12` | section 3.2 `/pay`: balance 1000 < 2000 -> business rejection, code 10102 (G7) | store `REJECTED` with `ERROR_CODE` 10102, user 1000, card `C0001`, amount 2000 HUF; release `PAYMENT_LOCK`; 400 10102.
4. about T0+1 s | ticket-api | section 4 step 5 definite rejection: `HELD -> CANCELLING`, reason code 10102 | section 4 step 5 | row `CANCELLING`.
5. about T0+1 s to T0+11 s | ticket-api -> partner | step 7: `POST /cancel` E2/S1 with reason; partner unreachable; connect timeout 10 s | section 4 step 7 (unknown -> row stays `CANCELLING`) | unknown.
6. about T0+11 s | client | answer with the mapped code; step 9 releases lock | section 4 step 5 (10100 to 10102: 400 with the same code) | 400 10102 (no transaction id stated by the plan).
7. T0+4 min | reconciler | row `CANCELLING`, age more than 3 min; `ATTEMPTS` 1; step 7 cancel: unreachable | section 5 `CANCELLING`; G6 | unknown.
8. T0+8 to T0+44 min | reconciler | same attempt every 4 min; all fail (11 attempts) | section 5; G6 | unknown.
9. T0+30 min | partner | hold not yet expired | section 3.1 | none.
10. T0+31 min | partner expiry job (keeps running) | clear hold; history `EXPIRE` (reason `hold expired at ...`) | section 3.1 expiry | `S1` `FREE`.
11. T0+48 min | reconciler | `ATTEMPTS` 12; step 7: `POST /cancel` E2/S1; partner reachable; `HOLD_TX_ID` null, not sold -> "otherwise nothing to do" | section 3.1 cancel rule 3; section 4 step 7 | 200 `NOTHING_TO_CANCEL`. No partner history row (nothing changed).
12. T0+48 min | ticket-api | delete row; history `CANCELLING -> CANCELLED` | section 4 step 7 | seat key free.

### State changes

| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | none (inserted T0, deleted T0+48 min) |
| ticket-api RESERVATION_HISTORY | none | 4 rows added: `null -> PENDING` (T0), `PENDING -> HELD` (T0), `HELD -> CANCELLING` (T0+1 s, reason 10102), `CANCELLING -> CANCELLED` (T0+48 min) |
| ticket-api RESERVATION_LOCK | none | none (taken T0, released T0+11 s) |
| partner TICKET `S1` | FREE | FREE (HELD T0 to T0+31 min, cleared by expiry job) |
| partner TICKET_HISTORY | none | 2 rows added: `HOLD` (T0), `EXPIRE` (T0+31 min). No `CANCEL` row: cancel at T0+48 min found nothing to do |
| core-api PAYMENT | none | 1 row added: `tx-S12`, `REJECTED`, `ERROR_CODE` 10102, user 1000, card `C0001`, amount 2000 HUF (T0+1 s) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0001 1000 | C0001 1000 (not debited) |

### Client answers
- User 1000, about T0+11 s: HTTP 400, `errorCode` 10102; no transaction id stated by the plan.

### Final state
`tx-S12` is rejected in core and nothing was debited. The row is deleted at T0+48 min after the partner's expiry job released the hold at T0+31 min. The client got the correct business error. Observation: from T0+31 min to T0+48 min the partner showed `S1` free while ticket-api still held the `CANCELLING` row, so any buyer in that window would get 20010 (same mechanism as G5; not exercised here).

### Invariants
- I1 PASS: no sale.
- I2 PASS: nothing debited, nothing to settle.
- I3 PASS: the hold was cleared at T0+31 min, 59.x s after its expiry.
- I4 PASS: after the definite payment failure the hold was released by the expiry job at T0+31 min.
- I5 PASS, conditional on G1.
- I6 PASS: client got 400 10102, not a success.
- I7 PASS: each step is its own transaction.
- I8 PASS: repeated cancel attempts were idempotent; the final call found nothing to cancel.
- I9 PASS: definite failure answered; nothing debited.
- I10 PASS: the row became terminal at T0+48 min; the partner was reachable from T0+45 min, and the next reconciler tick closed the row.

### Plan gaps
- G1: reasons for normal transitions, including `CANCELLING -> CANCELLED` (assumed to carry the code 10102 of the `CANCELLING` row).
- G6: `UPDATED_AT` on `ATTEMPTS` write (assumed retry every 4 min; 12 attempts used, under 20).
- G7: the code for insufficient funds is not named; assumed 10102.

### Verdict
DEFECT: no invariant fails; plan gaps G1, G6, G7.

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S7 Payment request lost, arrives late | DEFECT | none | 3 (G1, G8, G9) |
| S8 ticket-api crash after hold | DEFECT | none | 3 (G1, G2, G3) |
| S9 ticket-api crash after payment | DEFECT | none | 3 (G1, G2, G3) |
| S10 Partner down at confirm, seat resold | DEFECT | none | 5 (G1, G4, G5, G6, G9) |
| S11 Partner down at confirm, seat still free | DEFECT | none | 4 (G1, G4, G6, G9) |
| S12 Payment rejected, partner down at cancel | DEFECT | none | 3 (G1, G6, G7) |
