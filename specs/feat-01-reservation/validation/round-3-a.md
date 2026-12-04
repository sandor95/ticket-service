# FEAT-01 validation, round 3, variant a (scenarios S1-S6)

Source: [plan.md](../plan.md) version 3, [scenarios.md](../scenarios.md). Each scenario is simulated step by step by plan.md, with the section 7 conventions: successful calls and local steps take zero time, a timeout takes 30 s, the reconciler and the expiry job run at every full minute after T0, "older than RECONCILER_MIN_AGE" is strict (3 min). Clocks of all services are treated as equal. Currency is HUF. Transaction ids are named tx-A to tx-G per scenario; partner reservation ids are named PR-n.

## S1 Happy path
### Steps
1. T0 · client user 2000 · `POST /reservation` E2/S1 with C0002, through main-api to ticket-api · §4 entry · request accepted by ticket-api.
2. T0 · ticket-api · token check at core-api · §4 step 1 · token valid (valid until T0+90 min).
3. T0 · ticket-api · `GET /getEvents`, `GET /getEvent/E2` · §4 step 1 · E2 known, not started (starts T0+7 d), S1 known, price 2000 HUF, currency HUF, `reserved` = false (not checked). Pre-check passes.
4. T0 · ticket-api · insert RESERVATION_LOCK (2000, E2, tx-A) · §4 step 2 · lock taken.
5. T0 · ticket-api · insert RESERVATION `PENDING` (tx-A, 2000 HUF, event data), history `null -> PENDING` "request accepted" · §4 step 3 · committed.
6. T0 · partner (caller TICKET-API) · `POST /hold` E2/S1, tx-A · §3.1 hold · S1 FREE: sets HOLD_TX_ID tx-A, HOLD_EXPIRES_AT T0+30 min, history HOLD "held until T0+30 min" · 200 `HELD`.
7. T0 · ticket-api · `PENDING -> HELD`, stores HOLD_EXPIRES_AT · §4 step 4, §3.4 · committed with history "seat held until T0+30 min".
8. T0 · core-api · `POST /pay` tx-A, 2000 HUF, C0002 · §3.2 · no PAYMENT row, no lock; card owned by user 2000, not expired, currency matches, balance 2000 >= 2000; lock taken, debit to 0, PAYMENT `PAID`, lock released · 200 success.
9. T0 · ticket-api · `HELD -> PAID` "payment accepted" · §4 step 5 · committed.
10. T0 · partner · `POST /confirm` E2/S1, tx-A · §3.1 confirm · HOLD_TX_ID = tx-A, not expired, so sell: SOLD_TX_ID tx-A, RESERVATION_ID PR-1, hold cleared, history CONFIRM "sold" · 200 `SOLD`, PR-1.
11. T0 · ticket-api · `PAID -> CONFIRMED` "sale confirmed PR-1", stores PARTNER_RESERVATION_ID · §4 step 6 · answer 200 to client.
12. T0 · ticket-api · release own RESERVATION_LOCK · §4 step 9 · released.
13. T0+1 to T0+60 min · reconciler and expiry job · §5, §7 · no non-terminal RESERVATION row, no lock, S1 is SOLD so the expiry job skips it · nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | tx-A `CONFIRMED`, PARTNER_RESERVATION_ID PR-1, HOLD_EXPIRES_AT T0+30 min, UPDATED_AT T0 |
| ticket-api RESERVATION_HISTORY (rows added) | none | 4 rows: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed PR-1" |
| ticket-api RESERVATION_LOCK | none | taken at step 4, released at step 12; none for (2000, E2) |
| partner TICKET S1 (E2) | FREE (HOLD null, SOLD null) | SOLD: SOLD_TX_ID tx-A, RESERVATION_ID PR-1, HOLD cleared |
| partner TICKET_HISTORY (rows added) | none | 2 rows: HOLD (TICKET-API) "held until T0+30 min"; CONFIRM (TICKET-API) "sold" |
| core-api PAYMENT | none | tx-A `PAID`, USER 2000, CARD C0002, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken at step 8, released; none |
| card balances | C0002 2000; C0001 1000; C0003 3000 | C0002 0; others unchanged |

### Client answers
- Step 13 of the request: HTTP 200, body `{success: true, transactionId: tx-A, eventName (E2 title), seatCode: S1, startTime, endTime (E2 from pre-check)}`, errorCode none, transactionId tx-A.

### Final state
tx-A is CONFIRMED with PR-1; S1 is SOLD to tx-A; C0002 is debited 2000 HUF; no lock, no hold, no open row. Nothing changes during the 60 min window.

### Invariants
- I1 PASS: S1 is sold only to tx-A.
- I2 PASS: 2000 HUF debited for tx-A, and it ends in the sale of S1 to tx-A.
- I3 PASS: the hold was cleared by the sale at T0, long before its expiry at T0+30 min.
- I4 PASS: no payment failed; no hold is held for a failed payment.
- I5 PASS: each status change and each partner change has a history row with a section 3.4 reason.
- I6 PASS: the only success answer is for a CONFIRMED reservation.
- I7 PASS: each write is its own short transaction; remote calls are outside transactions.
- I8 PASS: each call with tx-A is executed once.
- I9 PASS: there is no definite failure answer.
- I10 PASS: the row is terminal at T0; the lock is released at T0.

### Plan gaps
none

### Verdict
CORRECT

## S2 Insufficient funds
### Steps
1. T0 · client user 1000 · `POST /reservation` E2/S1 with C0001 · §4 entry · request accepted by ticket-api.
2. T0 · ticket-api · token check · §4 step 1 · valid.
3. T0 · ticket-api · pre-check · §4 step 1 · passes (S1 price 2000 HUF, reserved not checked).
4. T0 · ticket-api · lock (1000, E2, tx-B) · §4 step 2 · taken.
5. T0 · ticket-api · insert RESERVATION `PENDING` (tx-B, 2000 HUF), history `null -> PENDING` · §4 step 3 · committed.
6. T0 · partner · `POST /hold` E2/S1, tx-B · §3.1 hold · FREE: hold set to T0+30 min, history HOLD "held until T0+30 min" · 200 `HELD`.
7. T0 · ticket-api · `PENDING -> HELD`, stores HOLD_EXPIRES_AT · §4 step 4 · committed.
8. T0 · core-api · `POST /pay` tx-B, 2000 HUF, C0001 · §3.2 · owned, not expired, currency matches, balance 1000 < 2000: business rejection 10101; PAYMENT `REJECTED` stored with ERROR_CODE 10101, balance unchanged; lock released · 400 `10101`.
9. T0 · ticket-api · `HELD -> CANCELLING` "payment rejected 10101" · §4 step 5 (definite rejection, 10101 is a 400 with its code) · committed.
10. T0 · partner · `POST /cancel` E2/S1, body reason "payment rejected 10101", tx-B · §3.1 cancel · HOLD_TX_ID = tx-B: hold cleared, history CANCEL "payment rejected 10101" · 200 `FREE`.
11. T0 · ticket-api · `CANCELLING -> CANCELLED` "seat released"; RESERVATION row deleted in the same transaction · §4 step 7, §2.3 · done.
12. T0 · ticket-api · release own RESERVATION_LOCK · §4 step 9 · released.
13. T0 to T0+60 min · reconciler and expiry job · §5, §7 · no RESERVATION row, no lock, no hold on S1 · nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none (row inserted at step 5, deleted at step 11) |
| ticket-api RESERVATION_HISTORY (rows added) | none | 4 rows: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> CANCELLING` "payment rejected 10101"; `CANCELLING -> CANCELLED` "seat released" |
| ticket-api RESERVATION_LOCK | none | taken at step 4, released at step 12; none |
| partner TICKET S1 (E2) | FREE | FREE (hold set at step 6, cleared at step 10) |
| partner TICKET_HISTORY (rows added) | none | 2 rows: HOLD (TICKET-API) "held until T0+30 min"; CANCEL (TICKET-API) "payment rejected 10101" |
| core-api PAYMENT | none | tx-B `REJECTED`, ERROR_CODE 10101, USER 1000, CARD C0001, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released at step 8; none |
| card balances | C0001 1000 | C0001 1000 (no debit) |

### Client answers
- Step 13 of the request: HTTP 400, body `{success: false, errorCode: 10101, transactionId: tx-B}`, errorCode 10101, transactionId tx-B.

### Final state
The reservation of tx-B is deleted; S1 is FREE again; C0001 is unchanged at 1000 HUF; the PAYMENT row records the rejection.

### Invariants
- I1 PASS: no sale of S1 happens.
- I2 PASS: no money is debited for tx-B, so nothing is owed.
- I3 PASS: the hold was cleared at T0, before its expiry.
- I4 PASS: the hold for the rejected payment is released by the cancel at T0.
- I5 PASS: every status change has its history row (4 RESERVATION rows, 2 TICKET rows), reasons from section 3.4.
- I6 PASS: the client gets a 400 definite failure with the code of section 3.5, not success.
- I7 PASS: remote calls are outside transactions.
- I8 PASS: the single /pay call is not repeated.
- I9 PASS: the definite failure at T0 is backed by no debit; C0001 stays at 1000.
- I10 PASS: the row is deleted at T0; the lock is released at T0.

### Plan gaps
none

### Verdict
CORRECT

## S3 Card of another user
### Steps
1. T0 · client user 2000 · `POST /reservation` E2/S1 with C0003 (owned by user 3000) · §4 entry · request accepted.
2. T0 · ticket-api · token check · §4 step 1 · valid.
3. T0 · ticket-api · pre-check · §4 step 1 · passes.
4. T0 · ticket-api · lock (2000, E2, tx-C) · §4 step 2 · taken.
5. T0 · ticket-api · insert RESERVATION `PENDING` (tx-C, 2000 HUF), history `null -> PENDING` · §4 step 3 · committed.
6. T0 · partner · `POST /hold` E2/S1, tx-C · §3.1 hold · FREE: hold set to T0+30 min, history HOLD · 200 `HELD`.
7. T0 · ticket-api · `PENDING -> HELD` · §4 step 4 · committed.
8. T0 · core-api · `POST /pay` tx-C, 2000 HUF, C0003, user 2000 · §3.2 · no row, no lock; the card is not owned by user 2000: rejection 10100; PAYMENT `REJECTED` stored with ERROR_CODE 10100; no debit; lock released · 400 `10100`.
9. T0 · ticket-api · `HELD -> CANCELLING` "payment rejected 10100" · §4 step 5 · committed.
10. T0 · partner · `POST /cancel` E2/S1, reason "payment rejected 10100", tx-C · §3.1 cancel · hold cleared, history CANCEL "payment rejected 10100" · 200 `FREE`.
11. T0 · ticket-api · `CANCELLING -> CANCELLED` "seat released"; row deleted · §4 step 7 · done.
12. T0 · ticket-api · release own lock · §4 step 9 · released.
13. T0 to T0+60 min · reconciler and expiry job · §5, §7 · nothing to do · nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none (inserted at step 5, deleted at step 11) |
| ticket-api RESERVATION_HISTORY (rows added) | none | 4 rows: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> CANCELLING` "payment rejected 10100"; `CANCELLING -> CANCELLED` "seat released" |
| ticket-api RESERVATION_LOCK | none | taken and released; none |
| partner TICKET S1 (E2) | FREE | FREE |
| partner TICKET_HISTORY (rows added) | none | 2 rows: HOLD (TICKET-API) "held until T0+30 min"; CANCEL (TICKET-API) "payment rejected 10100" |
| core-api PAYMENT | none | tx-C `REJECTED`, ERROR_CODE 10100, USER 2000, CARD C0003, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released; none |
| card balances | C0003 3000 | C0003 3000 (no debit) |

### Client answers
- Step 13 of the request: HTTP 400, body `{success: false, errorCode: 10100, transactionId: tx-C}`, errorCode 10100, transactionId tx-C.

### Final state
No reservation and no hold remain; S1 is FREE; C0003 (user 3000) is untouched; the rejection is recorded in PAYMENT.

### Invariants
- I1 PASS: no sale.
- I2 PASS: no debit, so nothing owed.
- I3 PASS: the hold was cleared at T0, before expiry.
- I4 PASS: the hold of the rejected payment is released at T0.
- I5 PASS: all changes have history rows with section 3.4 reasons.
- I6 PASS: a 400 definite failure, not success.
- I7 PASS: remote calls outside transactions.
- I8 PASS: the /pay call is not repeated.
- I9 PASS: no debit of C0003 or of C0002 for tx-C.
- I10 PASS: row deleted and lock released at T0.

### Plan gaps
none

### Verdict
CORRECT

## S4 Seat already sold
### Steps
1. Before T0 (pre-state) · OTHER-RESELLER · sold S1 directly with confirm, tx-old · §3.1 confirm, FREE: sell · partner SOLD_TX_ID tx-old, RESERVATION_ID 900, one CONFIRM history row (assumed reason, see Plan gaps). Not simulated further.
2. T0 · client user 3000 · `POST /reservation` E2/S1 with C0003 · §4 entry · request accepted.
3. T0 · ticket-api · token check · §4 step 1 · valid.
4. T0 · ticket-api · pre-check · §4 step 1 · E2 known, not started, S1 price 2000 HUF; `reserved` = true, not checked here; passes.
5. T0 · ticket-api · lock (3000, E2, tx-D) · §4 step 2 · taken.
6. T0 · ticket-api · insert RESERVATION `PENDING` (tx-D, 2000 HUF), history `null -> PENDING` · §4 step 3 · no UQ violation (no RESERVATION row for E2/S1) · committed.
7. T0 · partner · `POST /hold` E2/S1, tx-D · §3.1 hold · SOLD_TX_ID tx-old is not tx-D: sold to another tx, 90010; history HOLD_REJECTED "seat sold" · 422 `{success: false, errorCode: 90010}`.
8. T0 · ticket-api · definite rejection: row deleted, history `PENDING -> FAILED` "hold rejected 90010" · §4 step 4 · done.
9. T0 · ticket-api · release own lock · §4 step 9 · released.
10. T0 to T0+60 min · reconciler and expiry job · §5, §7 · no non-terminal row, no lock; S1 is SOLD and skipped by the expiry job · nothing happens.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | none (inserted at step 6, deleted at step 8) |
| ticket-api RESERVATION_HISTORY (rows added) | none | 2 rows: `null -> PENDING` "request accepted"; `PENDING -> FAILED` "hold rejected 90010" |
| ticket-api RESERVATION_LOCK | none | taken and released; none |
| partner TICKET S1 (E2) | SOLD: SOLD_TX_ID tx-old, RESERVATION_ID 900 | unchanged |
| partner TICKET_HISTORY (rows added) | one CONFIRM row for tx-old (pre-state) | 1 row added: HOLD_REJECTED (TICKET-API, tx-D) "seat sold" |
| core-api PAYMENT | none | none (no /pay call) |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0003 3000 | C0003 3000 |

### Client answers
- Step 9 of the request: HTTP 400, body `{success: false, errorCode: 20010, transactionId: tx-D}`, errorCode 20010 (partner 90010 mapped by section 4 step 4), transactionId tx-D.

### Final state
The seat stays sold to tx-old (RESERVATION_ID 900); tx-D's reservation row is deleted and no money was taken from C0003.

### Invariants
- I1 PASS: S1 remains sold only to tx-old; no second sale.
- I2 PASS: no debit for tx-D.
- I3 PASS: no hold was set for tx-D; the seat has no hold.
- I4 PASS: no payment, no hold to release.
- I5 PASS for the simulated changes: 2 RESERVATION rows and 1 partner row, each with a section 3.4 reason. The pre-state row is covered by the gap below.
- I6 PASS: a 400 definite failure with the section 3.5 body; no success.
- I7 PASS: each write is its own transaction; the 422 call is outside.
- I8 PASS: no repeated call.
- I9 PASS: no debit, so nothing to refund.
- I10 PASS: row deleted and lock released at T0.

### Plan gaps
- Reason of the pre-state CONFIRM row: section 3.4 gives `sold from free seat` only in the form "(own hold already cleared)". Section 3.1 allows a confirm of a FREE seat without any own hold ("FREE: sell"), which is the case of OTHER-RESELLER here. The plan gives no CONFIRM reason for a direct sale of a seat that was never held. Assumption for this simulation: reason `sold from free seat`. Impact: I5 for that pre-state row cannot be checked against the plan. The simulated changes in S4 are not affected.

### Verdict
DEFECT: plan gap only (no CONFIRM reason for a direct sale of a never-held FREE seat); no invariant fails.

## S5 Two buyers, same seat, same moment
### Steps
1. T0 · client user 2000 · `POST /reservation` E2/S1 with C0002 · §4 entry · accepted.
2. T0 · client user 3000 · `POST /reservation` E2/S1 with C0003 · §4 entry · accepted (both requests start at T0).
3. T0 · ticket-api (flow of user 2000) · token check and pre-check · §4 step 1 · pass; S1 FREE, price 2000 HUF.
4. T0 · ticket-api (flow of user 3000) · token check and pre-check · §4 step 1 · pass.
5. T0 · ticket-api (user 2000) · lock (2000, E2, tx-E) · §4 step 2 · taken.
6. T0 · ticket-api (user 2000) · insert RESERVATION `PENDING` (tx-E), history `null -> PENDING` · §4 step 3 · committed (t = T0).
7. T0 · ticket-api (user 3000) · lock (3000, E2, tx-F) · §4 step 2 · taken (lock is unique per user and event, no conflict).
8. T0 · partner · `POST /hold` E2/S1, tx-E · §3.1 hold · FREE: hold to T0+30 min, history HOLD · 200 `HELD`. (Zero time by section 7, so it completes before the 5 ms mark.)
9. T0 · ticket-api (user 2000) · `PENDING -> HELD` · §4 step 4 · committed.
10. T0 · core-api · `POST /pay` tx-E, 2000 HUF, C0002 · §3.2 · debit to 0, PAYMENT `PAID`, lock released · 200 success.
11. T0 · ticket-api (user 2000) · `HELD -> PAID` "payment accepted" · §4 step 5 · committed.
12. T0 · partner · `POST /confirm` E2/S1, tx-E · §3.1 confirm · HOLD_TX_ID = tx-E: sold, SOLD_TX_ID tx-E, RESERVATION_ID PR-5, hold cleared, history CONFIRM "sold" · 200 `SOLD`.
13. T0 · ticket-api (user 2000) · `PAID -> CONFIRMED` "sale confirmed PR-5"; release lock tx-E; answer 200 · §4 step 6, step 9.
14. T0 + 5 ms · ticket-api (user 3000) · insert RESERVATION `PENDING` (tx-F) · §4 step 3 · UQ_EVENT_SEAT violation; the existing row belongs to user 2000, so this is "another user" · the insert is rolled back (no row, no history row for tx-F).
15. T0 + 5 ms · ticket-api (user 3000) · release own lock (3000, E2, tx-F) · §4 step 3 (release in every case) · released; answer 400 20010 without transaction id.
16. T0 to T0+60 min · reconciler and expiry job · §5, §7 · no non-terminal row; S1 is SOLD · nothing happens.

Note on step 14: section 4 step 3 branches on the user of the existing row only, so the answer for user 3000 is the same whether the existing row is PENDING, HELD, PAID or CONFIRMED.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | tx-E `CONFIRMED`, PARTNER_RESERVATION_ID PR-5; no row for tx-F |
| ticket-api RESERVATION_HISTORY (rows added) | none | 4 rows for tx-E: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed PR-5". No rows for tx-F. |
| ticket-api RESERVATION_LOCK | none | (2000, E2, tx-E) and (3000, E2, tx-F) taken; both released; none |
| partner TICKET S1 (E2) | FREE | SOLD: SOLD_TX_ID tx-E, RESERVATION_ID PR-5, hold cleared |
| partner TICKET_HISTORY (rows added) | none | 2 rows: HOLD (TICKET-API, tx-E) "held until T0+30 min"; CONFIRM (TICKET-API, tx-E) "sold" |
| core-api PAYMENT | none | tx-E `PAID`, USER 2000, CARD C0002, 2000 HUF. No row for user 3000. |
| core-api PAYMENT_LOCK | none | taken and released at step 10; none |
| card balances | C0002 2000; C0003 3000 | C0002 0; C0003 3000 |

### Client answers
- User 2000, step 13: HTTP 200, body `{success: true, transactionId: tx-E, eventName, seatCode: S1, startTime, endTime}`, errorCode none, transactionId tx-E.
- User 3000, step 15: HTTP 400, body `{success: false, errorCode: 20010}`, errorCode 20010, no transactionId.

### Final state
S1 is sold to tx-E (PR-5). User 2000 has a CONFIRMED reservation and paid 2000 HUF. User 3000 got a definite failure without any row, debit or hold.

### Invariants
- I1 PASS: S1 is sold once, to tx-E.
- I2 PASS: 2000 HUF of user 2000 is debited and ends in the sale to tx-E; user 3000 is not debited.
- I3 PASS: the hold of tx-E was cleared by the sale at T0.
- I4 PASS: no payment failed for a held seat.
- I5 PASS: all changes of tx-E have history rows with section 3.4 reasons; the rejected request for user 3000 changed no row.
- I6 PASS: success only for the CONFIRMED reservation of user 2000; user 3000 gets the section 3.5 definite failure.
- I7 PASS: each write is its own transaction; the remote calls are outside them.
- I8 PASS: each call with tx-E is executed once; user 3000 made no remote call.
- I9 PASS: user 3000 got a definite failure and was never debited.
- I10 PASS: tx-E is terminal at T0; both locks are released at T0 and T0 + 5 ms.

### Plan gaps
none

### Verdict
CORRECT

## S6 Payment answer lost, payment done
### Steps
1. T0 · client user 2000 · `POST /reservation` E2/S1 with C0002 · §4 entry · accepted.
2. T0 · ticket-api · token check and pre-check · §4 step 1 · pass; S1 FREE, price 2000 HUF.
3. T0 · ticket-api · lock (2000, E2, tx-G) · §4 step 2 · taken.
4. T0 · ticket-api · insert RESERVATION `PENDING` (tx-G), history `null -> PENDING` · §4 step 3 · committed.
5. T0 · partner · `POST /hold` E2/S1, tx-G · §3.1 hold · FREE: hold to T0+30 min, history HOLD · 200 `HELD`.
6. T0 · ticket-api · `PENDING -> HELD` · §4 step 4 · committed (UPDATED_AT T0).
7. T0 · core-api · `POST /pay` tx-G, 2000 HUF, C0002 · §3.2 · debit to 0, PAYMENT `PAID`, lock released; the answer is lost on the way back.
8. T0 to T0 + 30 s · ticket-api · `/pay` read timeout · §3.3 (timeout is unknown) · the row stays `HELD`, no write (UPDATED_AT stays T0).
9. T0 + 30 s · ticket-api · release own lock · §4 step 5 (unknown: row stays HELD) and step 9 · released; answer 202 20999.
10. T0 + 1 min, T0 + 2 min, T0 + 3 min · reconciler · §5 · row HELD with UPDATED_AT T0; age 1, 2, 3 min; not strictly older than 3 min, so not selected · nothing happens. Expiry job: S1 HELD, hold expires T0+30 min, not yet due · nothing happens.
11. T0 + 4 min · reconciler · §5 · row HELD, age 4 min > 3 min, selected; ATTEMPTS 1, UPDATED_AT T0+4 min · status HELD: `GET /pay/tx-G` returns `PAID`.
12. T0 + 4 min · ticket-api (reconciler) · `HELD -> PAID` "payment found paid" · §5 HELD row, `PAID -> step 6` · committed.
13. T0 + 4 min · partner (caller TICKET-API) · `POST /confirm` E2/S1, tx-G · §3.1 confirm · HOLD_TX_ID = tx-G, not expired, so sell: SOLD_TX_ID tx-G, RESERVATION_ID PR-6, hold cleared, history CONFIRM "sold" · 200 `SOLD`.
14. T0 + 4 min · ticket-api (reconciler) · `PAID -> CONFIRMED` "sale confirmed PR-6", stores PARTNER_RESERVATION_ID · §4 step 6 (reconciler never answers a client) · committed.
15. T0 + 5 min to T0 + 60 min · reconciler and expiry job · §5, §7 · tx-G is CONFIRMED (terminal), no lock; S1 SOLD, skipped by the expiry job · nothing happens.

The client does not repeat the request in this scenario, so the client's only answer is the 202 of step 9.

### State changes
| store | before | after |
|---|---|---|
| ticket-api RESERVATION | none | tx-G `CONFIRMED`, PARTNER_RESERVATION_ID PR-6, ATTEMPTS 1, UPDATED_AT T0+4 min (intermediate: HELD from T0 to T0+4 min) |
| ticket-api RESERVATION_HISTORY (rows added) | none | 4 rows: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> PAID` "payment found paid" (reconciler, T0+4 min); `PAID -> CONFIRMED` "sale confirmed PR-6" (T0+4 min) |
| ticket-api RESERVATION_LOCK | none | taken at step 3, released at step 9; none |
| partner TICKET S1 (E2) | FREE | HELD by tx-G from T0 to T0+4 min, then SOLD: SOLD_TX_ID tx-G, RESERVATION_ID PR-6, hold cleared |
| partner TICKET_HISTORY (rows added) | none | 2 rows: HOLD (TICKET-API, tx-G) "held until T0+30 min" at T0; CONFIRM (TICKET-API, tx-G) "sold" at T0+4 min |
| core-api PAYMENT | none | tx-G `PAID`, USER 2000, CARD C0002, 2000 HUF |
| core-api PAYMENT_LOCK | none | taken and released at T0; none |
| card balances | C0002 2000 | C0002 0 |

### Client answers
- Step 9 of the request, at T0 + 30 s: HTTP 202, body `{success: false, errorCode: 20999, transactionId: tx-G}`, errorCode 20999, transactionId tx-G. The client never receives a success in this scenario.

### Final state
tx-G is CONFIRMED with PR-6 at T0 + 4 min; S1 is SOLD to tx-G; C0002 is debited once for 2000 HUF; the client's last answer was 202 20999 and no client repeat occurs in S6.

### Invariants
- I1 PASS: S1 is sold once, to tx-G.
- I2 PASS: the 2000 HUF debited for tx-G ends in the sale of S1 to tx-G at T0 + 4 min.
- I3 PASS: the hold was cleared by the sale at T0 + 4 min, before its expiry at T0 + 30 min.
- I4 PASS: the payment did not fail; no failed-payment hold exists.
- I5 PASS: every status change and partner change has its history row with a section 3.4 reason; the reconciler's rows are included.
- I6 PASS: the 202 20999 follows section 3.5 (outcome pending); no success is given to the client before CONFIRMED.
- I7 PASS: the request's /pay call, the reconciler's GET, its status writes and its confirm are each in their own transactions; no transaction spans a remote call.
- I8 PASS: /pay is called once; the reconciler reads its status with GET and does not repeat the debit.
- I9 PASS: the answer is not a definite failure (202); the money ends in a sale.
- I10 PASS: the row reaches CONFIRMED at T0 + 4 min; the lock is released at T0 + 30 s, well within RECONCILER_MIN_AGE plus one round.

### Plan gaps
none

### Verdict
CORRECT

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S1 Happy path | CORRECT | none | 0 |
| S2 Insufficient funds | CORRECT | none | 0 |
| S3 Card of another user | CORRECT | none | 0 |
| S4 Seat already sold | DEFECT (plan gap) | none | 1 |
| S5 Two buyers, same seat, same moment | CORRECT | none | 0 |
| S6 Payment answer lost, payment done | CORRECT | none | 0 |
