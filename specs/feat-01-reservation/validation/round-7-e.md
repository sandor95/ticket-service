# FEAT-01 validation round 7-e: S21 to S24

Simulated strictly by [plan.md](../plan.md) version 7 and [scenarios.md](../scenarios.md). Times are relative to `T0`. Conventions of plan section 7 apply: local steps and successful calls take no time; a call to an unreachable service fails after 10 s; a call to a reached service that does not answer fails after 30 s (unknown outcome). Caller of ticket-api toward partner is `TICKET-API`. Partner TICKET_HISTORY reasons and RESERVATION_HISTORY reasons follow section 3.4.

Shared assumptions (all covered by plan text, listed here once):
- The `transactionId` of a request is generated per client request (section 2.3), so a repeated request has a new id.
- Core-api debit, `PAYMENT` row and lock release of one `/pay` happen in the payment's own transaction; the `PAYMENT_LOCK` taken in its own earlier transaction survives an instance crash until `EXPIRES_AT` (section 2.1).
- Partner and core answers are sent when the work is done; a lost answer is seen by the caller at its read timeout (section 7).
- Journal: a reconciler round writes one `RECONCILIATION` entry per status change it performs (section 5, "every outcome it reaches (a status change)").
- Job locks: a round holds its ShedLock for at least `lockAtLeastFor` (30 s), so a single-instance job holds its lock from the full minute for 30 s and then runs again at the next minute.

---

## S21 Client repeats while the earlier attempt is released

### Steps
1. T0, main-api to ticket-api, `POST /reservation` user 2000, `E2/S1`, card `C0002`, tx1. Step 1: token check to core `POST /token/validate/2000`: SUCCESS. Pre-check: `GET /getEvents` and `GET /getEvent` give E2 (start T0+7d), S1 price 2000 HUF; not started; `reserved` ignored (section 4.1). Zero time.
2. T0, ticket-api step 2: `RESERVATION_LOCK (2000, E2)` taken by tx1. Step 3: `RESERVATION` tx1 `PENDING`, `UPDATED_AT = T0`; `RESERVATION_HISTORY null -> PENDING` "request accepted".
3. T0, step 4: partner hold (TICKET-API, tx1). Partner: `S1` FREE, so it stores HELD, `HOLD_EXPIRES_AT = T0+30m`, `TICKET_HISTORY HOLD` "held until T0+30m". The answer is lost (reached, no answer).
4. T0+30 s, ticket-api read timeout = unknown outcome (3.3). Step 4: row stays `PENDING`. Step 9: release `RESERVATION_LOCK (2000, E2)` of tx1. Client answer 503 20404 with tx1 (section 3.5 and step 4).
5. T0+1m, client repeats (tx2). Token ok. Pre-check ok (price 2000). Step 2: lock `(2000, E2)` is free (released at T0+30 s), taken by tx2. Step 3: insert `PENDING` violates `UQ_EVENT_SEAT`; read tx1, same user, `PENDING`: answer 409 20012 with tx1 (section 4 step 3). Step 9: release the lock of tx2. Nothing else changes; no remote call beyond the pre-check.
6. T0+1m reconciler round (ticket-api, single instance): tx1 age 1 min, not older than 3 min: not picked. Lock purge: none exist.
7. T0+2m, T0+3m rounds: tx1 age 2 min, then exactly 3 min. Age 3 min is not "older" (strict, section 7): not picked.
8. T0+4m reconciler round: tx1 age 4 min, picked; `ATTEMPTS = 1`, `UPDATED_AT = T0+4m`. Status `PENDING`: `PENDING -> CANCELLING` with reason "hold outcome unknown" (history row). Step 7: partner cancel (TICKET-API, tx1, reason "hold outcome unknown"). Partner: `HOLD_TX_ID = tx1` with the same caller, so hold cleared, `TICKET_HISTORY CANCEL` "hold outcome unknown", answer 200 FREE. Step 7: delete row, `RESERVATION_HISTORY CANCELLING -> CANCELLED` "seat released". Two `RECONCILIATION` journal entries. Lock purge: nothing older than 3 min.
9. T0+4m partner expiry job (single instance): S1 is FREE (hold cleared at T0+4m); nothing to do. The original hold would have expired at T0+30m; it is already gone.
10. T0+6m, client repeats (tx3). Token ok. Pre-check: S1 FREE, price 2000. Step 2: lock `(2000, E2)` taken by tx3. Step 3: no row exists; insert `PENDING`; history `null -> PENDING` "request accepted". Step 4: partner hold (TICKET-API, tx3): FREE, so HELD, `HOLD_EXPIRES_AT = T0+36m`; `TICKET_HISTORY HOLD` "held until T0+36m" with answer 200 HELD. Row `PENDING -> HELD` "seat held until T0+36m".
11. T0+6m, step 5: core `POST /pay` tx3 (2000 HUF, `C0002`). No `PAYMENT` row, no lock of tx3, no other active lock on the card and user (tx1 never reached core). Lock `PAYMENT_LOCK (C0002, 2000, tx3)` taken, expires T0+7m. Checks: owned by user 2000, not expired, currency HUF, balance 2000 >= 2000: debit to 0; `PAYMENT tx3 PAID`; lock released. Answer 200 success. Row `HELD -> PAID` "payment accepted".
12. T0+6m, step 6: partner confirm (TICKET-API, tx3). `HOLD_TX_ID = tx3` (own hold, not past `HOLD_EXPIRES_AT` T0+36m): sell. `SOLD_TX_ID = tx3`, `RESERVATION_ID` generated, hold cleared; `TICKET_HISTORY CONFIRM` "sold". Answer 200 SOLD. Row `PAID -> CONFIRMED` "sale confirmed <R>", `PARTNER_RESERVATION_ID` stored. Client answer 200 success (sent after step 9).
13. T0+6m, step 9: release `RESERVATION_LOCK (2000, E2)` of tx3.
14. T0+7m to T0+60m: reconciler finds no non-terminal row (tx3 CONFIRMED, tx1 deleted). Partner expiry job at T0+36m: S1 is SOLD, so it is excluded (`SOLD_TX_ID` not null).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no rows | T0: tx1 PENDING; T0+4m: tx1 row deleted (CANCELLED). T0+6m: tx3 PENDING -> HELD -> PAID -> CONFIRMED (kept, terminal) |
| RESERVATION_HISTORY | none | added: tx1 `null -> PENDING` "request accepted" (T0); tx1 `PENDING -> CANCELLING` "hold outcome unknown" (T0+4m); tx1 `CANCELLING -> CANCELLED` "seat released" (T0+4m); tx3 `null -> PENDING` "request accepted" (T0+6m); tx3 `PENDING -> HELD` "seat held until T0+36m"; tx3 `HELD -> PAID` "payment accepted"; tx3 `PAID -> CONFIRMED` "sale confirmed <R>". The tx2 insert was rolled back, so no row |
| RESERVATION_LOCK | none | tx1 taken T0, released T0+30s; tx2 taken and released T0+1m; tx3 taken T0+6m, released T0+6m. None left |
| partner TICKET E2/S1 | FREE | T0: HELD (caller TICKET-API, tx1, until T0+30m); T0+4m: FREE (cleared by cancel); T0+6m: HELD (TICKET-API, tx3, until T0+36m); T0+6m: SOLD (SOLD_CALLER TICKET-API, SOLD_TX_ID tx3, RESERVATION_ID R), hold cleared |
| partner TICKET_HISTORY | none | added: HOLD tx1 "held until T0+30m" (T0); CANCEL tx1 "hold outcome unknown" (T0+4m); HOLD tx3 "held until T0+36m" (T0+6m); CONFIRM tx3 "sold" (T0+6m) |
| core PAYMENT | none | tx3 PAID (C0002, 2000 HUF) at T0+6m |
| core PAYMENT_LOCK | none | (C0002, 2000, tx3) T0+6m to released T0+6m |
| card balance C0002 | 2000 | 0 at T0+6m |
| job locks | none held | ticket-api reconciler: one instance, lock held from each full minute for 30 s (T0+1m ... T0+60m); partner expiry job: same pattern. No conflicts |
| journal RECONCILIATION | none | 2 entries at T0+4m (PENDING -> CANCELLING, CANCELLING -> CANCELLED) |
| journal ERROR | none | none (tx1 ATTEMPTS = 1, below 20) |

### Client answers
- T0+30s, tx1 (first request): HTTP 503, errorCode 20404, transactionId tx1 (pending outcome, row stays PENDING until the reconciler).
- T0+1m, tx2 (repeat): HTTP 409, errorCode 20012, transactionId tx1 (the existing row's id, section 3.5).
- T0+6m, tx3 (repeat): HTTP 200, success true, transactionId tx3, eventName E2 name from pre-check, seatCode S1, startTime T0+7d, endTime from pre-check.

### Final state
One purchase: user 2000 holds E2/S1 with a confirmed reservation tx3 (partner `RESERVATION_ID` R). Card C0002 is at 0 HUF, debited once for tx3. tx1 was released by the reconciler at T0+4m and its row is deleted; no debit and no lock remain. E2/S1 is SOLD to tx3.

### Invariants
- I1 PASS: E2/S1 sold only to tx3.
- I2 PASS: the single debit (tx3) ends in the sale to tx3; tx1 and tx2 never debited.
- I3 PASS: tx1's hold was cleared at T0+4m, before its expiry at T0+30m; tx3 sold, so the expiry job skipped it.
- I4 PASS: tx1's payment was never attempted; its unknown hold was released at T0+4m by the reconciler.
- I5 PASS: every status and partner change has a history row with a section 3.4 reason (see state table).
- I6 PASS: only tx3 got success, and tx3 is CONFIRMED. tx1 got 503 20404 and tx2 got 409 20012, both per section 3.5.
- I7 PASS: each write is in its own short transaction; no transaction spans a remote call.
- I8 PASS: no transaction id was repeated against a remote call (tx1 hold once; tx2 made no remote call beyond the pre-check; tx3 new id).
- I9 PASS: after the definite answers (503 20404 for tx1 is a definite failure, 409 20012 for tx2), no money moved for tx1 or tx2.
- I10 PASS: tx1 row deleted at T0+4m; tx3 CONFIRMED; the tx1 lock was released at T0+30s; no lock outlives 3 min plus one round.
- I11 PASS: PAYMENT_LOCK of tx3 was released after the success at T0+6m.
- I12 PASS: one ticket-api instance; the reconciler ran once per minute under the job lock; no two writers.

### Plan gaps
none

### Verdict
CORRECT

---

## S22 Two purchases with one card at once

### Steps
1. T0, pod A of ticket-api, user 3000, `POST /reservation` for `E2/S1`, card `C0003`, tx-a. Token ok. Pre-check: E2, price 2000 HUF, not started.
2. T0, pod A step 2: `RESERVATION_LOCK (3000, E2)` by tx-a. Step 3: `PENDING` tx-a, history `null -> PENDING`.
3. T0, pod A step 4: partner hold (TICKET-API, tx-a). E2/S1 FREE, so HELD, `HOLD_EXPIRES_AT = T0+30m`; `TICKET_HISTORY HOLD` "held until T0+30m". Answer 200 HELD. Row `PENDING -> HELD`.
4. T0, pod A step 5: core `POST /pay` tx-a (2000 HUF, `C0003`). No row, no lock of tx-a, no other lock yet. Lock `PAYMENT_LOCK (C0003, 3000, tx-a)` taken before processing, expires T0+60s. Processing takes 2 s (T0 to T0+2s, section 1 TTL is longer than processing). Checks pass: owned, not expired, HUF, balance 3000 >= 2000: debit to 1000 with the conditional update.
5. T0+1s, pod B, user 3000, `POST /reservation` for `E3/S1`, card `C0003`, tx-b. Token ok. Pre-check: E3, price 2000, not started. Step 2: `RESERVATION_LOCK (3000, E3)` by tx-b. Lock key differs from tx-a's (`E2`), so no conflict. Step 3: `PENDING` tx-b inserted, no seat-key violation.
6. T0+1s, pod B step 4: partner hold (TICKET-API, tx-b). E3/S1 FREE, so HELD, `HOLD_EXPIRES_AT = T0+30m+1s`; `TICKET_HISTORY HOLD`. Row `PENDING -> HELD`.
7. T0+1s, pod B step 5: core `POST /pay` tx-b (2000 HUF, `C0003`). No row, no lock of tx-b. Active lock of another tx for the same card and user (tx-a, expires T0+60s): answer 409 10110, not stored, nothing debited.
8. T0+1s, pod B, definite rejection: `HELD -> CANCELLING` "payment rejected 10110"; step 7 partner cancel (TICKET-API, tx-b, reason "payment rejected 10110"): hold cleared, `TICKET_HISTORY CANCEL`, answer 200 FREE. Delete row, history `CANCELLING -> CANCELLED` "seat released". Step 9: release `RESERVATION_LOCK (3000, E3)`. Client answer 409 10110 (sent after step 7).
9. T0+2s, core answers tx-a: success; `PAYMENT tx-a PAID`; `PAYMENT_LOCK` released. Pod A step 5: `HELD -> PAID` "payment accepted".
10. T0+2s, pod A step 6: partner confirm (TICKET-API, tx-a). HOLD owner, hold not past its expiry: sold. `SOLD_TX_ID = tx-a`, new `RESERVATION_ID`, hold cleared; `TICKET_HISTORY CONFIRM` "sold". Row `PAID -> CONFIRMED` "sale confirmed <R1>". Answer 200 success. Step 9: release `RESERVATION_LOCK (3000, E2)`.
11. T0+1m to T0+60m: reconciler finds no non-terminal rows (tx-a CONFIRMED, tx-b deleted). Partner expiry job: E2/S1 SOLD, E3/S1 FREE; nothing to clear.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | tx-a PENDING -> HELD -> PAID -> CONFIRMED (kept). tx-b PENDING -> HELD -> CANCELLING -> deleted at T0+1s |
| RESERVATION_HISTORY | none | added: tx-a `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30m"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed <R1>". tx-b `null -> PENDING`; `PENDING -> HELD` "seat held until T0+30m1s"; `HELD -> CANCELLING` "payment rejected 10110"; `CANCELLING -> CANCELLED` "seat released" |
| RESERVATION_LOCK | none | (3000, E2) tx-a T0 to T0+2s; (3000, E3) tx-b T0+1s to T0+1s. None left |
| partner TICKET E2/S1 | FREE | HELD (TICKET-API, tx-a) at T0; SOLD (SOLD_CALLER TICKET-API, SOLD_TX_ID tx-a, RESERVATION_ID R1) at T0+2s, hold cleared |
| partner TICKET E3/S1 | FREE | HELD (TICKET-API, tx-b) at T0+1s; FREE at T0+1s (cancelled by owner) |
| partner TICKET_HISTORY | none | added: HOLD tx-a "held until T0+30m" (T0); HOLD tx-b "held until T0+30m1s" (T0+1s); CANCEL tx-b "payment rejected 10110" (T0+1s); CONFIRM tx-a "sold" (T0+2s) |
| core PAYMENT | none | tx-a PAID (C0003, 2000) at T0+2s. No row for tx-b (10110 not stored) |
| core PAYMENT_LOCK | none | (C0003, 3000, tx-a) T0 to released T0+2s |
| card balance C0003 | 3000 | 1000 at T0+2s |
| job locks | none held | reconciler and partner expiry job: single instance, lock per full minute for 30 s, no conflicts |
| journal RECONCILIATION | none | none (no reconciler action) |
| journal ERROR | none | none |

### Client answers
- T0+1s, tx-b (pod B): HTTP 409, errorCode 10110, transactionId tx-b.
- T0+2s, tx-a (pod A): HTTP 200, success true, transactionId tx-a, eventName E2 name, seatCode S1, startTime T0+7d, endTime from pre-check.

### Final state
User 3000 holds one confirmed seat, E2/S1 (tx-a, debited 2000 HUF). E3/S1 is FREE again; tx-b's hold was cancelled at T0+1s and no debit happened for it. Card C0003 is at 1000 HUF. The payment lock blocked the second payment as designed.

### Invariants
- I1 PASS: E2/S1 sold to tx-a only; E3/S1 never sold.
- I2 PASS: the single debit (tx-a) ends in the sale to tx-a.
- I3 PASS: E3/S1 hold cleared by cancel at T0+1s, long before its expiry; E2/S1 sold, expiry skipped.
- I4 PASS: tx-b's payment definitely failed (10110); its hold was released at T0+1s.
- I5 PASS: every change has a history row with a section 3.4 reason; partner rows listed above.
- I6 PASS: tx-a got success after CONFIRMED; tx-b got 409 10110, per section 3.5.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no transaction id was repeated against a remote call.
- I9 PASS: tx-b received a definite failure (409 10110) and was never debited.
- I10 PASS: tx-b's row deleted at T0+1s; tx-a CONFIRMED; both locks released.
- I11 PASS: the payment lock of tx-a was released after success at T0+2s; it did not block the card beyond its payment.
- I12 PASS: no job round touched a row; no concurrent writers on one row.

### Plan gaps
none

### Verdict
CORRECT

---

## S23 core-api instance dies during a payment

### Steps
Assumption (scenario text): core-api runs two instances, X (dies) and Y (serves). The instant of death is taken as T0 (before any answer); a lock taken at T0 expires at T0+60s whatever the death time.
1. T0, main-api to ticket-api, user 3000, `POST /reservation` for `E2/S1`, card `C0003`, tx-c. Token ok. Pre-check: E2, 2000 HUF, not started.
2. T0, step 2: `RESERVATION_LOCK (3000, E2)` by tx-c. Step 3: `PENDING` tx-c, history `null -> PENDING`.
3. T0, step 4: partner hold (TICKET-API, tx-c). E2/S1 FREE, so HELD, `HOLD_EXPIRES_AT = T0+30m`; `TICKET_HISTORY HOLD`. Row `PENDING -> HELD`.
4. T0, step 5: core `POST /pay` tx-c sent to X. X takes `PAYMENT_LOCK (C0003, 3000, tx-c)` in its own transaction (committed, expires T0+60s), then dies before the payment transaction commits: debit rolled back, no `PAYMENT` row. The lock row remains in the database.
5. T0+30s, ticket-api read timeout on `/pay` (reached, no answer): unknown outcome (3.3). Step 5: row stays `HELD`. Step 9: release `RESERVATION_LOCK (3000, E2)`. Client answer 202 20999 with tx-c.
6. T0+40s, user 3000, `POST /reservation` for `E3/S1`, card `C0003`, tx-d. Token ok. Pre-check: E3, 2000 HUF, not started. Step 2: `RESERVATION_LOCK (3000, E3)` by tx-d (different event, no conflict). Step 3: `PENDING` tx-d inserted.
7. T0+40s, step 4: partner hold (TICKET-API, tx-d). E3/S1 FREE, so HELD, `HOLD_EXPIRES_AT = T0+30m40s`; `TICKET_HISTORY HOLD`.
8. T0+40s, step 5: core `POST /pay` tx-d to Y. No row, no lock of tx-d. Active lock of another tx for the same card and user (tx-c, expires T0+60s, `NOW() = T0+40s`, so still active): answer 409 10110, not stored, nothing debited.
9. T0+40s, definite rejection: `HELD -> CANCELLING` "payment rejected 10110"; step 7 partner cancel (TICKET-API, tx-d, reason "payment rejected 10110"): hold cleared, `TICKET_HISTORY CANCEL`, answer 200 FREE. Delete row, history `CANCELLING -> CANCELLED` "seat released". Step 9: release `RESERVATION_LOCK (3000, E3)`. Client answer 409 10110 for tx-d.
10. T0+60s, tx-c's lock is no longer active (`NOW() >= EXPIRES_AT`). The row is still physically present.
11. T0+1m, T0+2m, T0+3m reconciler rounds: tx-c is `HELD` with `UPDATED_AT = T0`; age 1, 2 and 3 min. Age 3 min is not older (strict): not picked.
12. T0+2m, user 3000 repeats the E3 request (tx-e). Token ok. Pre-check: E3 FREE, 2000 HUF. Step 2: lock `(3000, E3)` free, taken by tx-e. Step 3: `PENDING` tx-e inserted (the tx-d row is gone).
13. T0+2m, step 4: partner hold (TICKET-API, tx-e). E3/S1 FREE, so HELD, `HOLD_EXPIRES_AT = T0+32m`.
14. T0+2m, step 5: core `POST /pay` tx-e (on Y). No row, no lock of tx-e. Active lock of another tx for the same card and user: none, since tx-c's lock expired at T0+60s. The expired tx-c lock is replaced in the same transaction by `PAYMENT_LOCK (C0003, 3000, tx-e)`, expires T0+2m60s. Checks: owned, not expired, HUF, balance 3000 >= 2000 (tx-c never debited): debit to 1000; `PAYMENT tx-e PAID`; lock released. Answer 200 success. Row `HELD -> PAID` "payment accepted".
15. T0+2m, step 6: partner confirm (TICKET-API, tx-e). HOLD owner, not past expiry: sold; `SOLD_TX_ID = tx-e`, new `RESERVATION_ID`, hold cleared; `TICKET_HISTORY CONFIRM` "sold". Row `PAID -> CONFIRMED` "sale confirmed <R2>". Answer 200 success. Step 9: release `RESERVATION_LOCK (3000, E3)` of tx-e.
16. T0+3m reconciler round: tx-c age 3 min, not older: not picked.
17. T0+4m reconciler round (single ticket-api instance): tx-c age 4 min, picked; `ATTEMPTS = 1`, `UPDATED_AT = T0+4m`. Status `HELD`: core `GET /pay/tx-c` (on Y): no `PAYMENT` row, no active lock (the lock expired at T0+60s), so `NOT_FOUND`. Void `POST /pay/tx-c/void` (on Y): no row and no active lock of tx-c, so store `VOIDED` (USER_ID, CARD_ID, AMOUNT, CURRENCY null), answer 200 VOIDED. Row `HELD -> CANCELLING` "payment voided"; step 7 partner cancel (TICKET-API, tx-c, reason "payment voided"): hold on E2/S1 cleared (`TICKET_HISTORY CANCEL`), answer 200 FREE. Delete row, `CANCELLING -> CANCELLED` "seat released". Two `RECONCILIATION` entries.
18. T0+30m partner expiry job: E2/S1 FREE already; E3/S1 SOLD. Nothing to clear.
19. T0+4m to T0+60m: no non-terminal rows remain; expiry job and reconciler find nothing.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | tx-c PENDING -> HELD -> CANCELLING -> deleted (T0+4m). tx-d PENDING -> HELD -> CANCELLING -> deleted (T0+40s). tx-e PENDING -> HELD -> PAID -> CONFIRMED (kept) |
| RESERVATION_HISTORY | none | added: tx-c `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30m"; `HELD -> CANCELLING` "payment voided"; `CANCELLING -> CANCELLED` "seat released". tx-d `null -> PENDING`; `PENDING -> HELD` "seat held until T0+30m40s"; `HELD -> CANCELLING` "payment rejected 10110"; `CANCELLING -> CANCELLED` "seat released". tx-e `null -> PENDING`; `PENDING -> HELD` "seat held until T0+32m"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed <R2>" |
| RESERVATION_LOCK | none | (3000, E2) tx-c T0 to T0+30s; (3000, E3) tx-d T0+40s to T0+40s; (3000, E3) tx-e T0+2m to T0+2m. None left |
| partner TICKET E2/S1 | FREE | HELD (TICKET-API, tx-c) at T0 until T0+4m; FREE at T0+4m |
| partner TICKET E3/S1 | FREE | HELD (tx-d) T0+40s, FREE T0+40s (cancel); HELD (tx-e) T0+2m; SOLD (SOLD_CALLER TICKET-API, SOLD_TX_ID tx-e, RESERVATION_ID R2) at T0+2m, hold cleared |
| partner TICKET_HISTORY | none | added: HOLD tx-c "held until T0+30m" (T0); CANCEL tx-c "payment voided" (T0+4m); HOLD tx-d "held until T0+30m40s" (T0+40s); CANCEL tx-d "payment rejected 10110" (T0+40s); HOLD tx-e "held until T0+32m" (T0+2m); CONFIRM tx-e "sold" (T0+2m) |
| core PAYMENT | none | tx-c: none (rolled back). tx-c VOIDED row added at T0+4m (null user, card, amount). tx-e PAID (C0003, 2000) at T0+2m. No row for tx-d (10110 not stored) |
| core PAYMENT_LOCK | none (lock of X: tx-c, active T0 to T0+60s) | tx-c lock (committed at T0, expired T0+60s) replaced at T0+2m by tx-e lock; tx-e lock released at T0+2m. Also: the reconciler void at T0+4m deletes no lock (already replaced). None left |
| card balance C0003 | 3000 | 1000 at T0+2m (only tx-e debited) |
| job locks | none held | reconciler and partner expiry job: single instance per service in effect, lock per full minute for 30 s; no conflicts |
| journal RECONCILIATION | none | 2 entries at T0+4m (HELD -> CANCELLING, CANCELLING -> CANCELLED) |
| journal ERROR | none | none (ATTEMPTS = 1) |

### Client answers
- T0+30s, tx-c (first request): HTTP 202, errorCode 20999, transactionId tx-c (pending, the reconciler settles it).
- T0+40s, tx-d (E3 request): HTTP 409, errorCode 10110, transactionId tx-d.
- T0+2m, tx-e (repeat of E3): HTTP 200, success true, transactionId tx-e, eventName E3 name, seatCode S1, startTime T0+14d, endTime from pre-check.

### Final state
User 3000 holds E3/S1 (tx-e, debited 2000 HUF, card C0003 at 1000 HUF). The dead instance's debit was rolled back, and tx-c was voided by the reconciler at T0+4m and released from the E2/S1 hold. E2/S1 is FREE. The only payment lock was the tx-c lock, which blocked the card only from T0 until T0+60s and was replaced at T0+2m.

### Invariants
- I1 PASS: E3/S1 sold once (tx-e); E2/S1 never sold.
- I2 PASS: tx-c has no debit (rolled back), and its outcome was voided; tx-e debited once and was sold to tx-e.
- I3 PASS: tx-c's hold cleared at T0+4m before its expiry at T0+30m; tx-d's cleared at T0+40s; tx-e sold.
- I4 PASS: tx-d (definite 10110) released at T0+40s; tx-c (voided) released at T0+4m.
- I5 PASS: every change has its history row (section 3.4 reasons above).
- I6 PASS: tx-e got success only after CONFIRMED; tx-c got 202 20999; tx-d got 409 10110.
- I7 PASS: no transaction spanned a remote call.
- I8 PASS: no transaction id was reused against a remote call; the reconciler's void was called once for tx-c.
- I9 PASS: tx-d (definite answer 409 10110) was not debited.
- I10 PASS: tx-c and tx-d rows deleted; tx-e CONFIRMED; RESERVATION_LOCK rows released (tx-c's at T0+30s).
- I11 PASS: the dead instance's lock blocked the card from T0 until its expiry at T0+60s (= TTL) and was replaced at T0+2m; no longer.
- I12 PASS: one reconciler round per minute; no row moved from the same VERSION by two writers.

### Plan gaps
none

### Verdict
CORRECT

---

## S24 Reconciler round on two pods

### Steps
Scenario = S6 (core debits and stores PAID, its answer to ticket-api times out) with two ticket-api pods A and B. Which pod serves the original request is not stated and does not change the outcome.
1. T0, user 2000, `POST /reservation` for `E2/S1`, card `C0002`, tx-6. Token ok; pre-check E2 price 2000 HUF.
2. T0, step 2: `RESERVATION_LOCK (2000, E2)` by tx-6; step 3: `PENDING` tx-6, history `null -> PENDING`.
3. T0, step 4: partner hold (TICKET-API, tx-6): FREE to HELD, `HOLD_EXPIRES_AT = T0+30m`. Answer 200. Row `PENDING -> HELD` "seat held until T0+30m".
4. T0, step 5: core `POST /pay` tx-6 (2000 HUF, `C0002`): lock `PAYMENT_LOCK (C0002, 2000, tx-6)` taken, debit to 0, `PAYMENT tx-6 PAID`, lock released. The answer does not reach ticket-api.
5. T0+30s, ticket-api read timeout (unknown). Step 5: row stays `HELD`. Step 9: release `RESERVATION_LOCK (2000, E2)`. Client answer 202 20999 with tx-6.
6. T0+1m to T0+3m, reconciler rounds on both pods: each minute one pod takes the job lock and the other skips. Row tx-6 has `UPDATED_AT = T0`, age 1 to 3 min, not older than 3 min (strict): not picked.
7. T0+4m, both pods start the reconciler at the same moment. Pod A takes the job lock first and runs the round (lock held until at least T0+4m30s). Pod B skips.
8. T0+4m, pod A: pick tx-6 (age 4 min); `ATTEMPTS = 1`, `UPDATED_AT = T0+4m`. Status `HELD`: core `GET /pay/tx-6` gives `PAID` (`PAYMENT` row). Row `HELD -> PAID` "payment found paid". Journal RECONCILIATION.
9. T0+4m, pod A step 6: partner confirm (TICKET-API, tx-6). HOLD owner; hold not past expiry (T0+30m): sold; `SOLD_TX_ID = tx-6`, new `RESERVATION_ID` R; `TICKET_HISTORY CONFIRM` "sold". Row `PAID -> CONFIRMED` "sale confirmed R". Journal RECONCILIATION. Step 9 is not run by the reconciler (no request lock).
10. T0+4m, lock purge: no `RESERVATION_LOCK` older than 3 min (the tx-6 lock was released at T0+30s).
11. T0+5m to T0+7m, reconciler rounds: row tx-6 is terminal (CONFIRMED); nothing picked. Which pod wins these rounds is not stated; it has no effect because no row is eligible.
12. T0+8m, pod B takes the job lock first (per scenario) and runs the round; nothing picked.
13. T0+30m, partner expiry job: S1 is SOLD (`SOLD_TX_ID` not null), so excluded. Nothing else to clear. Expiry job runs each minute on one partner instance.
14. T0+8m to T0+60m: no further events.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | tx-6 PENDING (T0) -> HELD (T0) -> PAID (T0+4m) -> CONFIRMED (T0+4m, kept) |
| RESERVATION_HISTORY | none | added: tx-6 `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30m" (T0); `HELD -> PAID` "payment found paid" (T0+4m); `PAID -> CONFIRMED` "sale confirmed R" (T0+4m) |
| RESERVATION_LOCK | none | (2000, E2) tx-6 T0 to T0+30s. None left |
| partner TICKET E2/S1 | FREE | HELD (TICKET-API, tx-6, until T0+30m) at T0; SOLD (SOLD_CALLER TICKET-API, SOLD_TX_ID tx-6, RESERVATION_ID R), hold cleared at T0+4m |
| partner TICKET_HISTORY | none | added: HOLD tx-6 "held until T0+30m" (T0); CONFIRM tx-6 "sold" (T0+4m) |
| core PAYMENT | none | tx-6 PAID (C0002, 2000) at T0 |
| core PAYMENT_LOCK | none | (C0002, 2000, tx-6) T0 to released T0 |
| card balance C0002 | 2000 | 0 at T0 |
| job locks | none held | reconciler: pod A holds lock T0+4m to at least T0+4m30s; pod B skipped at T0+4m; pod B takes T0+8m (to at least T0+8m30s). Expiry job: one partner instance, lock each minute for 30 s |
| journal RECONCILIATION | none | 2 entries at T0+4m (HELD -> PAID, PAID -> CONFIRMED) |
| journal ERROR | none | none (ATTEMPTS = 1) |

### Client answers
- T0+30s, tx-6: HTTP 202, errorCode 20999, transactionId tx-6 (pending; the reconciler settles it, and the client gets no further answer in this scenario).

### Final state
Single debit of 2000 HUF for tx-6 (card C0002 at 0 HUF), sold to tx-6 as RESERVATION_ID R, row CONFIRMED at T0+4m. Only pod A's round did work; pod B's round at T0+4m was skipped and its T0+8m round found nothing to do. The client still has only the 202 answer.

### Invariants
- I1 PASS: E2/S1 sold once, to tx-6.
- I2 PASS: the debit of tx-6 ends in its sale.
- I3 PASS: the hold was converted to a sale at T0+4m, before its expiry; the expiry job skipped SOLD.
- I4 PASS: no failed payment; the seat is not released.
- I5 PASS: every status and partner change has its history row (section 3.4 reasons above).
- I6 PASS: the client got 202 (pending) only; the reservation is CONFIRMED, consistent with 3.5 (success only for CONFIRMED).
- I7 PASS: each reconciler write is in its own transaction; the remote calls are outside transactions.
- I8 PASS: the reconciler's GET and confirm did not debit or sell twice; one debit, one sale.
- I9 PASS: the 202 is not a definite failure; money was not refunded and is correctly sold.
- I10 PASS: the row reached CONFIRMED at T0+4m; the lock was released at T0+30s.
- I11 PASS: the payment lock was released at the success at T0; it did not block the card.
- I12 PASS: pod B skipped the round the lock winner ran; only one writer touched the row, from VERSION of the row at T0+4m.

### Plan gaps
none

### Verdict
CORRECT

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S21 Client repeats while the earlier attempt is released | CORRECT | none | 0 |
| S22 Two purchases with one card at once | CORRECT | none | 0 |
| S23 core-api instance dies during a payment | CORRECT | none | 0 |
| S24 Reconciler round on two pods | CORRECT | none | 0 |

## Diagram check (section 10)

No diagram contradicts the text for the paths these scenarios use. Omissions only, not contradictions: 10.3 has no branch for `GET /pay` returning `REFUNDED` (text: `ERROR` journal entry, wait); 10.2 does not show the 409 90011 branch of cancel (text: step 7).
