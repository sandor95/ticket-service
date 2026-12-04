# FEAT-01 validation round 1-c: scenarios S13 to S18

Source: [plan.md](../plan.md) (version 1), [scenarios.md](../scenarios.md). Times are relative to T0. Simulated up to the end of each scenario timeline; the reconciler and the partner expiry job were followed until every row was terminal (or the timeline ended). See the S15 gap on the 60 min cap.

Common notation: "tx-N" is the transaction id of scenario N's request; "G-R" below means the REASON gap described in each scenario's Plan gaps (success transitions carry no reason text in plan.md).

## S13 Double click

### Steps
1. T0, client: request A (user 2000, E2/S1, card C0002) sent.
2. T0 to T0+0.10 s, ticket-api: A validates token via core (§4 step 1, valid until T0+90 min) and pre-checks the seat with the partner: FREE, not reserved. Pass.
3. T0+0.05 s, client: request B (same user, event, seat, card) sent 50 ms later.
4. T0+0.05 to T0+0.12 s, ticket-api: B validates token and pre-checks: FREE (A's hold is not yet placed). Pass. (Assumption, see gap 2.)
5. T0+0.12 s, ticket-api: A step 2, `RESERVATION_LOCK(2000, E2)` inserted. Taken by A (§4 step 2).
6. T0+0.13 s, ticket-api: A step 3, `RESERVATION` insert `PENDING` tx-A; history `null -> PENDING` (§4 step 3). No `UQ_EVENT_SEAT` violation.
7. T0+0.15 s, ticket-api: B step 2, lock insert violates the unique (user, event): answer 400 20012 (§4 step 2). B has no transaction row and holds no lock; it stops here (gap 3 on the release).
8. T0+0.20 s, partner: A step 4, `POST /hold`: seat FREE, so `HOLD_TX_ID = tx-A`, `HOLD_EXPIRES_AT = NOW() + 30 min`, history `HOLD` (§3.1). Answer HELD. ticket-api: `PENDING -> HELD` (§4 step 4).
9. T0+0.25 s, core-api: A step 5, `POST /pay tx-A`: no `PAYMENT` row, no lock; lock taken, token valid, card C0002 belongs to user 2000, balance 2000 >= 2000. Debit to 0, `PAYMENT` `PAID`, lock released (§3.2). ticket-api: `HELD -> PAID`.
10. T0+0.30 s, partner: A step 6, `POST /confirm`: `HOLD_TX_ID = tx-A`, so sell: `SOLD_TX_ID = tx-A`, new `RESERVATION_ID`, hold cleared, history `CONFIRM` (§3.1). ticket-api: `PAID -> CONFIRMED`, stores `PARTNER_RESERVATION_ID` (§4 step 6).
11. T0+0.35 s, ticket-api: A step 9, `RESERVATION_LOCK(2000, E2)` released. Answer 200 success to A.
12. T0+1 min, 2 min, 3 min, reconciler: row `CONFIRMED` is not a handled status (§5); no rows older than 3 min in a non-terminal status. Partner expiry job: `SOLD_TX_ID` set, skipped (§3.1).
13. T0+60 min: no further change.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | one row tx-A: EVENT E2, SEAT S1, user 2000, card C0002, 2000 HUF, `CONFIRMED`, `PARTNER_RESERVATION_ID` set. No row for tx-B. |
| ticket-api RESERVATION_HISTORY (added) | none | (1) tx-A `null -> PENDING`; (2) tx-A `PENDING -> HELD`; (3) tx-A `HELD -> PAID`; (4) tx-A `PAID -> CONFIRMED`. No row for B (it never reached step 3). |
| ticket-api RESERVATION_LOCK | none | none (taken by A at 0.12 s, released at 0.35 s; B's failed insert changed nothing). |
| partner TICKET (E2/S1) hold / sold | FREE: HOLD_TX_ID null, SOLD_TX_ID null | SOLD: SOLD_TX_ID = tx-A, RESERVATION_ID = new, HOLD_TX_ID and HOLD_EXPIRES_AT cleared. |
| partner TICKET_HISTORY (added) | none | (1) `HOLD`, tx-A, 0.20 s; (2) `CONFIRM`, tx-A, 0.30 s. Reason text: G-R. |
| core-api PAYMENT (added) | none | one row tx-A: `PAID`, user 2000, card C0002, 2000 HUF. |
| core-api PAYMENT_LOCK | none | none (taken and released for tx-A). |
| card balances | C0001 1000; C0002 2000; C0003 3000 | C0001 1000; C0002 0; C0003 3000. |

### Client answers
- Request B: 400, errorCode 20012, no transactionId (no transaction created).
- Request A: 200, success, transactionId tx-A. Body beyond the success flag is not defined (gap 4).

### Final state
One `CONFIRMED` reservation (tx-A) for E2/S1, one partner sale to tx-A, one `PAID` payment of 2000 HUF, C0002 at 0. Request B was rejected before any side effect. No row, lock or hold is left behind.

### Invariants
- I1 PASS: the seat was sold once, to tx-A.
- I2 PASS: the 2000 HUF debited for tx-A ends in the sale to tx-A.
- I3 PASS: the hold was cleared by the sale; no expiry involved.
- I4 PASS (vacuous): no payment failed definitely.
- I5 PASS with assumption: every status change and partner change has a history row; the reason text is assumed (G-R).
- I6 PASS: A got success only with `CONFIRMED`; B got 20012.
- I7 PASS: each write is a local transaction; the remote calls (hold, pay, confirm) run between transactions.
- I8 PASS: no call was repeated with the same transaction id; B never got a transaction id.
- I9 PASS: B's definite failure (20012) came before any payment; no money moved for B.
- I10 PASS: tx-A reached the terminal `CONFIRMED`; B left nothing.

### Plan gaps
1. REASON text: §2.2 and §2.3 require a reason on every history row (I5), but §4 defines reasons only for failures. Assumed a short step name for successes (e.g. `hold placed`, `paid`, `confirmed`).
2. Order of two concurrent requests: plan does not define how pre-check and lock interleave. Assumed both pre-checks saw FREE and A took the lock first. Other orders give 20010 (pre-check after A's hold) for B; no invariant changes.
3. Lock release: `RESERVATION_LOCK` has no owner column (unique user and event only), but §4 step 9 says "release" for any request that stops early. Assumed B, which never acquired the lock, releases nothing. Risk: a release by (user, event) would delete A's lock while A is still running.
4. Success body: the response of `POST /reservation` (beyond success) is not defined. Assumed 200 with transactionId.

## S14 Hold answer lost

### Steps
1. T0, client: request (user 2000, E2/S1, card C0002) sent.
2. T0 to T0+0.10 s, ticket-api: token valid; pre-check FREE (§4 step 1).
3. T0+0.10 s, ticket-api: `RESERVATION_LOCK(2000, E2)` taken (§4 step 2).
4. T0+0.12 s, ticket-api: `RESERVATION` `PENDING` tx-14 inserted, `UPDATED_AT = T0+0.12 s`, history `null -> PENDING` (§4 step 3).
5. T0+0.20 s, partner: `POST /hold`: stores `HOLD_TX_ID = tx-14`, `HOLD_EXPIRES_AT = T0+30 min + 0.2 s`, history `HOLD`. The answer is lost (§3.1).
6. T0+30.2 s, ticket-api: read timeout (30 s). Classified unknown (§3.3). Row stays `PENDING` (§4 step 4).
7. T0+30.2 s, ticket-api: answer 503 20404 with tx-14 to the client. Step 9: lock released (§4 steps 4 and 9).
8. T0+1 min, reconciler: row `UPDATED_AT` age about 60 s, not older than `RECONCILER_MIN_AGE` (3 min): skipped (§5). Partner expiry job: hold not expired (T0+30 min): nothing.
9. T0+2 min, reconciler: age about 2 min: skipped.
10. T0+3 min, reconciler: age 179.88 s, still under 3 min: skipped.
11. T0+4 min, reconciler: age 239.88 s, handled. `PENDING -> CANCELLING` (reason `hold outcome unknown`), history written, `ATTEMPTS = 1` (§5). Step 7: partner `POST /cancel` with that reason: `HOLD_TX_ID = tx-14`, so the hold is cleared, history `CANCEL` with the reason. Answer 200 `FREE`. Row deleted, history `CANCELLING -> CANCELLED` (§4 step 7).
12. T0+4 min, partner expiry job: seat FREE, nothing to do.
13. T0+5 min onward: no rows, nothing to do.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none (row PENDING from 0.12 s, CANCELLING at T0+4 min, deleted at T0+4 min). |
| ticket-api RESERVATION_HISTORY (added) | none | (1) tx-14 `null -> PENDING` at T0; (2) tx-14 `PENDING -> CANCELLING` at T0+4 min, reason `hold outcome unknown`; (3) tx-14 `CANCELLING -> CANCELLED` at T0+4 min, reason G-R. |
| ticket-api RESERVATION_LOCK | none | none (taken at 0.10 s, released at T0+30.2 s). |
| partner TICKET (E2/S1) | FREE | HELD by tx-14 from 0.20 s; FREE again at T0+4 min (hold cleared, not sold). |
| partner TICKET_HISTORY (added) | none | (1) `HOLD`, tx-14, 0.20 s; (2) `CANCEL`, tx-14, T0+4 min, reason `hold outcome unknown`. |
| core-api PAYMENT | none | none (no `/pay` was sent). |
| core-api PAYMENT_LOCK | none | none. |
| card balances | C0002 2000 | C0002 2000 (unchanged). |

### Client answers
- Request: 503, errorCode 20404, transactionId tx-14, at T0+30.2 s.

### Final state
No reservation row, no partner hold, no payment, no lock. The seat is FREE again, reached by the reconciler cancel at T0+4 min. The user's own retry before T0+4 min would see the seat as held and get 20010 (gap 2).

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit; no `/pay` was sent.
- I3 PASS: the hold was cleared at T0+4 min, well before its expiry at T0+30 min (early clearing is allowed).
- I4 PASS: no payment failed; the hold for tx-14 was released anyway.
- I5 PASS with assumption: all changes have history rows; reason text is assumed (G-R).
- I6 PASS: the client got 503 20404, not success.
- I7 PASS: the partner hold ran with no open ticket-api transaction (the `PENDING` insert was already committed).
- I8 PASS: each call was sent once; no repeat with the same transaction id.
- I9 PASS: no debit.
- I10 PASS: the row was deleted at T0+4 min, while all services were reachable.

### Plan gaps
1. REASON text for success transitions: same gap as S13 gap 1 (assumed a short step name).
2. Retry window: between T0+30 s and T0+4 min, a retry by the same user gets 20010 from the pre-check, because the partner still holds S1 for the abandoned tx-14. §3.1 and §4 do not say whether the client should be told to wait. Not an invariant failure; it is an unspecified client-facing rule.

## S15 Token expires during the purchase

### Steps
1. T0+89 min 59.0 s, client: request (user 2000, E2/S1, card C0002) sent.
2. T0+89:59.0, ticket-api: token check via core-api passes (valid until T0+90 min) (§4 step 1).
3. T0+89:59.0, ticket-api: pre-check FREE (§4 step 1).
4. T0+89:59.1, ticket-api: `RESERVATION_LOCK(2000, E2)` taken (§4 step 2).
5. T0+89:59.2, ticket-api: `PENDING` tx-15 inserted, `UPDATED_AT` set, history `null -> PENDING` (§4 step 3).
6. T0+89:59.3, partner: `POST /hold` succeeds: `HOLD_TX_ID = tx-15`, `HOLD_EXPIRES_AT = T0+119:59.3`, history `HOLD`. ticket-api: `PENDING -> HELD` (§4 step 4).
7. T0+90:00.0, the token expires.
8. T0+90:00.1, core-api: `POST /pay tx-15`: no `PAYMENT` row, no lock; lock taken, token check fails with an expired token: answer 401 with errorCode 10051 (assumed "expired", gap 2). Token errors are answered, not stored; lock released (§3.2).
9. T0+90:00.2, ticket-api: step 5 definite rejection (token error maps to 401, gap 3): `HELD -> CANCELLING` (reason `10051`), history written (§4 step 5).
10. T0+90:00.3, ticket-api, step 7: partner `POST /cancel` with reason `10051`: `HOLD_TX_ID = tx-15`, hold cleared, history `CANCEL`. Answer 200 `FREE`. Row deleted, history `CANCELLING -> CANCELLED` (§4 step 7).
11. T0+90:00.4, ticket-api, step 9: `RESERVATION_LOCK` released. Answer 401 to the client.
12. T0+90:01 onward, reconciler: no rows. Partner expiry job: seat FREE, nothing to do.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none (PENDING at 89:59.2, HELD, CANCELLING, deleted at 90:00.3). |
| ticket-api RESERVATION_HISTORY (added) | none | (1) tx-15 `null -> PENDING`; (2) tx-15 `PENDING -> HELD`; (3) tx-15 `HELD -> CANCELLING`, reason `10051`; (4) tx-15 `CANCELLING -> CANCELLED`, reason `10051`. |
| ticket-api RESERVATION_LOCK | none | none (taken at 89:59.1, released at 90:00.4). |
| partner TICKET (E2/S1) | FREE | HELD by tx-15 from 89:59.3; FREE after the cancel at 90:00.3. |
| partner TICKET_HISTORY (added) | none | (1) `HOLD`, tx-15, 89:59.3; (2) `CANCEL`, tx-15, 90:00.3, reason `10051`. |
| core-api PAYMENT | none | none (token error not stored). |
| core-api PAYMENT_LOCK | none | none (taken and released for tx-15). |
| card balances | C0002 2000 | C0002 2000 (unchanged). |

### Client answers
- Request: 401, errorCode 10051, at T0+90:00.4. No transactionId in the plan's 401 answer (gap 5).

### Final state
Nothing remains: no row, no hold, no payment, no lock. The seat is FREE. The debit never happened, and the failure was answered definitively.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit; C0002 stays at 2000.
- I3 PASS: the hold was cleared at 90:00.3, before its expiry at 119:59.3.
- I4 PASS: the payment failed definitely (token), and the hold for tx-15 was released at 90:00.3.
- I5 PASS with assumption: every change has a history row with a reason (`10051`; success reason assumed, G-R).
- I6 PASS: the client got 401, not success.
- I7 PASS: the hold call ran without an open ticket-api transaction.
- I8 PASS: no call repeated with tx-15.
- I9 PASS: definite failure, no debit.
- I10 PASS: the row was deleted at 90:00.3.

### Plan gaps
1. REASON text for success transitions (same gap as S13 gap 1).
2. Error codes 10050 and 10051 are defined only as "token errors"; plan does not say which one means "expired". Assumed 10051 = expired.
3. §3.3 lists definite rejections as "4xx with an errorCode that the tables above define as a business outcome". Token errors are answered but not stored (§3.2), so they are not clearly business outcomes. Assumed definite, because §4 step 5 maps them to 401 and the purchase must stop.
4. Simulation cap: the task caps simulation at T0+60 min, but this scenario starts at T0+89:59. Assumed the scenario timeline is simulated to its own end, and the cap limits only follow-up.
5. The 401 answer from `/pay` (step 5): plan does not say whether the client's 401 carries the transactionId. Assumed no transactionId.

## S16 Event already started

### Steps
1. T0, client: request (user 2000, E1/S1, card C0002) sent.
2. T0 to T0+0.10 s, ticket-api: token check via core-api passes (§4 step 1). No store changes at core-api (token checks write nothing).
3. T0+0.10 s, ticket-api: pre-check reads E1 from the partner: event started (started T0-30 d). Answer 20011 (§4 step 1).
4. T0+0.10 s, ticket-api: request stops with 400 20011. Steps 2 to 9 are not reached: no lock, no `RESERVATION`, no partner call that writes.
5. T0+1 min onward, reconciler: no rows. Partner expiry job: no hold on E1/S1 (no change).

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none |
| ticket-api RESERVATION_HISTORY | none | none |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET (E1/S1) | FREE (no hold, no sale) | FREE |
| partner TICKET_HISTORY | none | none |
| core-api PAYMENT | none | none |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 2000 |

### Client answers
- Request: 400, errorCode 20011, no transactionId.

### Final state
Nothing changed in any store. The request was rejected at the pre-check, before any reservation was created.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit.
- I3 PASS: no hold was created.
- I4 PASS: no payment, no hold.
- I5 PASS: no status change, so no history row is required.
- I6 PASS: the client got the mapped error code 20011, not success.
- I7 PASS: no transaction spans a remote call (no transaction was opened).
- I8 PASS: no repeated call with a transaction id.
- I9 PASS: no debit.
- I10 PASS: no non-terminal row exists.

### Plan gaps
1. The "started" check: `GET /getEvent` keeps its "unchanged shape" (§3.1) and has no defined started field, while §1 says every "now" comes from the writing service's DB clock, so ticket-api cannot compare with its own clock. Assumed the partner's pre-check answer carries a started indicator derived from its own `NOW()`.
2. HTTP status for pre-check errors (20001, 20002, 20010, 20011) is not defined in §4 step 1. Assumed 400, as for the other mapped codes.
3. Transaction id: §2.3 says the id is generated per client request, while §4 step 3 generates it after the pre-check. Assumed a pre-check failure carries no transactionId.

## S17 Refund fails at first

### Steps
1. T0, client: request via ticket-api instance A (user 2000, E2/S1, card C0002). Token valid, pre-check FREE (partner reachable before T0+1 s). Lock taken, `PENDING` tx-17A inserted, `UPDATED_AT = T0+0.1 s` (§4 steps 1 to 3).
2. T0+0.5 s, partner: `POST /hold`: `HOLD_TX_ID = tx-17A`, `HOLD_EXPIRES_AT = T0+30:00.5`, history `HOLD`. ticket-api: `PENDING -> HELD` (§4 step 4).
3. T0+1.2 s, core-api: `POST /pay tx-17A`: debit C0002 2000 to 0, `PAYMENT` `PAID` (§3.2, §4 step 5). ticket-api: `HELD -> PAID`. The partner is now unreachable (from T0+1 s).
4. T0+1.3 s, ticket-api: step 6 `POST /confirm`: connection error, unknown (§3.3). Row stays `PAID` (§4 step 6). Step 9: lock released.
5. T0+1.3 s, client: 400 20999 with tx-17A.
6. T0+4:00, reconciler (instance A, which holds the row): row age about 3 min 59 s, handled. `PAID`: step 6 confirm, partner unreachable, unknown, row stays `PAID`. `ATTEMPTS` incremented (§5). Same result at every round until the partner is reachable.
7. T0+5:00 to T0+30:00, reconciler: rounds 5 to 30 unknown, `ATTEMPTS` 2 to 27. At the 20th attempt (T0+23:00) the rounds that follow write an `ERROR` journal entry (rounds 24 to 30, 7 entries) (§5 alert rule).
8. T0+30:00, partner expiry job: `HOLD_EXPIRES_AT` is 30:00.5, not yet due: nothing.
9. T0+31:00, partner expiry job: hold due and `SOLD_TX_ID` null: hold cleared, history `EXPIRE` with reason `hold expired at T0+30:00.5`. Seat FREE.
10. T0+35:00, user 3000 via instance B (partner reachable from B): token and card C0003 valid, pre-check FREE, lock (3000, E2) taken, `PENDING` tx-3000; partner hold `HOLD_EXPIRES_AT = T0+65:00`; core `/pay` debits C0003 3000 to 1000, `PAID`; partner confirm: `HOLD_TX_ID = tx-3000`, so sell (`SOLD_TX_ID = tx-3000`, new `RESERVATION_ID`), history `CONFIRM`; row `CONFIRMED`; lock released. Answer 200 success, tx-3000.
11. T0+40:00, partner reachable for instance A. Reconciler round: row tx-17A `PAID`, step 6 confirm: `SOLD_TX_ID = tx-3000` (another transaction): 90010, definite (§3.1). History `CONFIRM_REJECTED`. Row `PAID -> REFUND_PENDING`, `UPDATED_AT = T0+40:00`. Step 8 in the same round: core refund unreachable (T0+40 to T0+50), unknown; row stays `REFUND_PENDING`.
12. T0+41:00 to T0+43:00, reconciler: `REFUND_PENDING` row updated 1 to 3 min ago: not older than 3 min, skipped (§5).
13. T0+44:00, reconciler: age 4 min, handled: step 8 refund, core unreachable, unknown; row stays `REFUND_PENDING`.
14. T0+45:00 to T0+49:00, reconciler: same, unknown.
15. T0+50:00, reconciler: core reachable. Step 8: core refund: `PAID` to `REFUNDED`, card C0002 credited 2000 (back to 2000). Row deleted, history `REFUND_PENDING -> REFUNDED`.
16. T0+50:00 onward: no rows for tx-17A. tx-3000 `CONFIRMED` remains.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | tx-17A: added at T0, deleted at T0+50 min. tx-3000: added at T0+35 min, `CONFIRMED`, remains. End: one row, tx-3000. |
| ticket-api RESERVATION_HISTORY (added) | none | tx-17A: (1) `null -> PENDING` T0; (2) `PENDING -> HELD` T0+0.5 s; (3) `HELD -> PAID` T0+1.2 s; (4) `PAID -> REFUND_PENDING` T0+40 min, reason `90010`; (5) `REFUND_PENDING -> REFUNDED` T0+50 min, reason G-R. tx-3000: (6) `null -> PENDING`; (7) `PENDING -> HELD`; (8) `HELD -> PAID`; (9) `PAID -> CONFIRMED`, all at T0+35 min. |
| ticket-api RESERVATION_LOCK | none | none (user 2000 taken T0 to T0+1.3 s; user 3000 taken and released at T0+35 min). |
| partner TICKET (E2/S1) | FREE | HELD by tx-17A (0.5 s); FREE (`EXPIRE`, T0+31 min); HELD by tx-3000 (T0+35 min); SOLD to tx-3000 (T0+35 min), stays SOLD. |
| partner TICKET_HISTORY (added) | none | (1) `HOLD` tx-17A 0.5 s; (2) `EXPIRE` tx-17A T0+31 min; (3) `HOLD` tx-3000 T0+35 min; (4) `CONFIRM` tx-3000 T0+35 min; (5) `CONFIRM_REJECTED` tx-17A T0+40 min, reason `90010`. |
| core-api PAYMENT | none | tx-17A: `PAID` at 1.2 s, then `REFUNDED` at T0+50 min. tx-3000: `PAID` at T0+35 min. |
| core-api PAYMENT_LOCK | none | none. |
| card balances | C0001 1000; C0002 2000; C0003 3000 | C0001 1000; C0002 0 at T0+1.2 s, back to 2000 at T0+50 min; C0003 1000 at T0+35 min. |

### Client answers
- User 2000 request (instance A): 400, errorCode 20999, transactionId tx-17A, at T0+1.3 s.
- User 3000 request (instance B): 200, success, transactionId tx-3000, at T0+35 min. Body beyond success not defined (S13 gap 4).

### Final state
The seat is sold to tx-3000 only. tx-17A's 2000 HUF was debited, its confirm was rejected (sold to another transaction), and the refund succeeded at T0+50 min once core-api was reachable again. C0002 is back at 2000, and tx-17A's row is deleted. The user 2000 client received 20999, not a success.

### Invariants
- I1 PASS: the seat was sold once, to tx-3000; tx-17A never got a sale.
- I2 PASS: the debit for tx-17A ends in a refund (T0+50 min); the debit for tx-3000 ends in its sale. The window in between is allowed by I2 ("after the reconciler settled").
- I3 PASS: the tx-17A hold expired at 30:00.5 and was cleared at 31:00, 59.5 s later (within 60 s). The tx-3000 hold was sold, so it is exempt.
- I4 PASS (vacuous): no payment failed; the refund after a confirm rejection is I2's path, not I4's.
- I5 PASS with assumption: every change has a history row; reason texts for successes assumed (G-R).
- I6 PASS: user 2000 got 20999 (not success); user 3000 got success only after `CONFIRMED`.
- I7 PASS: each write was a local transaction; the remote calls (hold, pay, confirm, refund) ran outside transactions.
- I8 PASS: repeated confirm attempts of tx-17A returned 90010 each time and never sold; the refund ran once successfully; unknown refund attempts left the row unchanged, so the refund is not repeated after success.
- I9 PASS: the 20999 answer is an unknown-outcome answer, not a definite failure; the debit was refunded anyway.
- I10 PASS: tx-17A reached the terminal (deleted) state at T0+50 min, while the core was reachable again; tx-3000 is `CONFIRMED`.

### Plan gaps
1. REASON text for success transitions and for the `90010` rejection: same gap as S13 gap 1 (assumed short step names; `90010` as reason).
2. Outage boundaries: "unreachable from T0+1 s to T0+40 min" and "unreachable from T0+40 to T0+50 min" do not say whether the end instant is reachable. Assumed half-open intervals: the partner is reachable at T0+40:00 and core-api is unreachable at T0+40:00 to just before T0+50:00. Other choices move the rounds by one minute; no invariant changes.
3. One reconciler: §5 says "single instance", but S17 has two ticket-api instances. Assumed the reconciler runs on instance A, which holds the row and has the partner network path.
4. Timing of `/pay` and confirm: no latency is defined. Assumed the payment returns after 1.2 s, so the confirm falls after the partner outage starts (S10 premise).
5. Attempts after 20: §5 says the reconciler stops at `RECONCILER_MAX_ATTEMPTS` 20 and writes an `ERROR` entry "per further round", but does not say whether it still calls the partner or core. Assumed it keeps calling, and writes one `ERROR` entry per further round.
6. Age gate after a status change: §5 uses `UPDATED_AT` for the age, and the status change at T0+40 min resets it. Assumed each status change resets the age, so the refund waits until T0+44 min. §2.3 implies this but does not state it.

## S18 Expiry job and confirm at the same moment

### Steps
1. T0, client: request (user 2000, E2/S1, card C0002). Token valid, pre-check FREE, lock taken, `PENDING` tx-18 inserted, `UPDATED_AT = T0+0.1 s` (§4 steps 1 to 3).
2. T0+0.5 s, partner: `POST /hold`: `HOLD_TX_ID = tx-18`, `HOLD_EXPIRES_AT = T0+30:00.5`, history `HOLD`. ticket-api: `PENDING -> HELD` (§4 step 4).
3. T0+1.2 s, core-api: `POST /pay tx-18`: debit C0002 2000 to 0, `PAYMENT` `PAID`. ticket-api: `HELD -> PAID` (§4 step 5).
4. T0+1.3 s, ticket-api: step 6 confirm: partner unreachable (from T0+1 s), unknown. Row stays `PAID`. Step 9: lock released.
5. T0+1.3 s, client: 400 20999 with tx-18.
6. T0+4:00 to T0+30:00, reconciler (every minute): `PAID`, step 6 confirm, partner unreachable, unknown, row stays `PAID`. `ATTEMPTS` 1 to 27; `ERROR` journal entries for rounds 24 to 30 (7 entries, after the 20th attempt at T0+23:00). Partner expiry job at T0+1 to T0+30 min: `HOLD_EXPIRES_AT` 30:00.5 not yet due at 30:00: nothing.
7. T0+31:00, both at the same moment: the reconciler's confirm (partner now reachable) and the partner expiry job reach the row. Two orders are checked; the row lock decides which runs first.

   **Order (a): confirm locks first.** The confirm takes the row lock (`FOR UPDATE`). `HOLD_TX_ID = tx-18` and `SOLD_TX_ID` null: sell (§3.1 confirm rule, "also after `HOLD_EXPIRES_AT`, before the job cleared it"). `SOLD_TX_ID = tx-18`, new `RESERVATION_ID`, hold cleared, history `CONFIRM`. Answer 200 `SOLD`. ticket-api: `PAID -> CONFIRMED`, stores `PARTNER_RESERVATION_ID`. The expiry job uses `FOR UPDATE SKIP LOCKED`, finds the row locked, skips it; on its run the row is SOLD, so it is not selected (§3.1). No `EXPIRE` row.

   **Order (b): expiry job locks first.** The expiry job takes the row (`SKIP LOCKED` finds it unlocked). `SOLD_TX_ID` null, `HOLD_EXPIRES_AT` 30:00.5 <= 31:00: clear hold, history `EXPIRE` with reason `hold expired at T0+30:00.5`. The confirm waits for the lock, then reads `HOLD_TX_ID` null and `SOLD_TX_ID` null: `FREE`, so sell with reason `confirmed after hold expiry` (§3.1). Answer 200 `SOLD`. ticket-api: `PAID -> CONFIRMED`.
8. T0+32:00 onward: row `CONFIRMED`, terminal. Expiry job: nothing to do.

### State changes
| store | before | after (order a: confirm first / order b: expiry first) |
|---|---|---|
| ticket-api RESERVATION | none | one row tx-18 `CONFIRMED` at T0+31 min, with `PARTNER_RESERVATION_ID`, kept. Same in both orders. |
| ticket-api RESERVATION_HISTORY (added) | none | (1) `null -> PENDING` T0; (2) `PENDING -> HELD` T0+0.5 s; (3) `HELD -> PAID` T0+1.2 s; (4) `PAID -> CONFIRMED` T0+31 min, reason G-R. Same in both orders. |
| ticket-api RESERVATION_LOCK | none | none (taken and released at T0+1.3 s). |
| partner TICKET (E2/S1) | FREE | HELD by tx-18 (0.5 s). (a) SOLD to tx-18 at T0+31 min, hold cleared. (b) FREE at T0+31 min (`EXPIRE`), then SOLD to tx-18 at T0+31 min. Both end SOLD to tx-18. |
| partner TICKET_HISTORY (added) | none | (a) `HOLD` 0.5 s, `CONFIRM` T0+31 min. (b) `HOLD` 0.5 s, `EXPIRE` T0+31 min, `CONFIRM` T0+31 min (reason `confirmed after hold expiry`). |
| core-api PAYMENT | none | one row tx-18 `PAID` at 1.2 s. Same in both orders. |
| core-api PAYMENT_LOCK | none | none. |
| card balances | C0002 2000 | C0002 0. Same in both orders. |

### Client answers
- Request: 400, errorCode 20999, transactionId tx-18, at T0+1.3 s. Same in both orders (the client is not answered again; the reconciler does not answer clients).

### Final state
In both orders tx-18 ends `CONFIRMED` with the seat sold to tx-18 and 2000 HUF debited once. The client had received 20999 at 1.3 s and never receives the success. The order decides only whether the partner history shows an `EXPIRE` row before the `CONFIRM`.

### Invariants
- I1 PASS: the seat is sold once, to tx-18, in both orders.
- I2 PASS: the debit for tx-18 ends in the sale to tx-18.
- I3 PASS: (a) the hold was past expiry at T0+30:00.5 and the seat was sold at T0+31 min: exempt. (b) the hold was cleared at T0+31 min, 59.5 s after expiry (within 60 s).
- I4 PASS (vacuous): no payment failed.
- I5 PASS with assumption: every change has a history row; reasons for successes are assumed (G-R); the confirm reason in order (a) is assumed (gap 2).
- I6 PASS: the client got 20999, never a false success; the reservation became `CONFIRMED`.
- I7 PASS: each write was a local transaction; the partner's confirm and expiry each ran their own transaction with `FOR UPDATE` (the expiry job with `SKIP LOCKED`); no ticket-api transaction spans the remote confirm.
- I8 PASS: the confirm of tx-18 sold once; a second confirm would return the idempotent success (§3.1).
- I9 PASS: 20999 is an unknown-outcome answer, not a definite failure; the debit ends in a sale.
- I10 PASS: `CONFIRMED` at T0+31 min, with all services reachable.

### Plan gaps
1. REASON text for success transitions: same gap as S13 gap 1.
2. Confirm reason in order (a): §3.1 gives the reason `confirmed after hold expiry` only for the FREE case. For a hold past expiry that the job has not cleared, no reason is defined. Assumed the same text.
3. Winner of the race: §3.1 and §4 do not state which of two same-moment writers wins. Assumed the database row lock decides (`FOR UPDATE`, `SKIP LOCKED`); both orders were simulated and both pass.
4. FREE window in order (b): between `EXPIRE` and the confirm, the seat is FREE and sellable to a third buyer. §3.1 and §5 handle this only through the 90010 path plus refund, which §5 does not spell out for a confirm that follows a FREE sale. Not simulated (no third buyer in S18).
5. Boundary at T0+31 min: the outage "to T0+31 min" is assumed to end at the instant, so the reconciler's confirm succeeds at 31:00 (same half-open assumption as S17 gap 2).
6. ERROR journal: §5 is silent on whether a round that succeeds after 20 attempts writes an `ERROR` entry. Assumed no entry for the successful round (31:00).

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S13 Double click | DEFECT (gaps only) | none | 4 |
| S14 Hold answer lost | DEFECT (gaps only) | none | 2 |
| S15 Token expires during the purchase | DEFECT (gaps only) | none | 5 |
| S16 Event already started | DEFECT (gaps only) | none | 3 |
| S17 Refund fails at first | DEFECT (gaps only) | none | 6 |
| S18 Expiry job and confirm at the same moment | DEFECT (gaps only) | none | 6 |
