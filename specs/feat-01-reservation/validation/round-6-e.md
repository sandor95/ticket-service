# FEAT-01 validation round 6-e: S21 to S25

Simulated strictly by [plan.md](../plan.md) version 6 (sections 1 to 7), scenarios from [scenarios.md](../scenarios.md). Times are relative to `T0`. Transaction ids are named TX-A, TX-B, ... in order of creation; partner reservation ids are RES-n. Event titles, start and end times are read from the partner pre-check and shown as "E2 title/start/end".

Assumptions used where a scenario does not say it (none of them is a plan gap; each is stated in the step where it applies):
- A fault named for one call (S14, S6, S23) applies to that call only, not to the client's repeats.
- The reconciler and the expiry job run at every full minute after `T0`.
- A `RECONCILIATION` entry is written for each status change (plan section 5, literal reading), so a round that goes CANCELLING and then CANCELLED writes two entries.

---

## S21 Client repeats while the earlier attempt is released

### Steps
1. **T0**, client to main-api to ticket-api, POST user 2000, `E2/S1`, `C0002`, transaction TX-A. Section 4 step 1: token valid (core `/token/validate`, SUCCESS); pre-check OK (partner `/getEvents`, `/getEvent`: price 2000 HUF, currency HUF). Local, no time.
2. **T0**, ticket-api, take `RESERVATION_LOCK` (2000, E2) for TX-A. Section 4 step 2: taken.
3. **T0**, ticket-api, insert `RESERVATION` TX-A `PENDING`, history `null -> PENDING` "request accepted". Section 4 step 3: committed.
4. **T0**, ticket-api to partner, `POST /hold` E2/S1 with TX-A. Section 4 step 4, 3.1: partner reached and stores the hold: `HOLD_TX_ID = TX-A`, `HOLD_EXPIRES_AT = T0+30 min`, `TICKET_HISTORY` HOLD "held until T0+30 min". The answer is lost (S14).
5. **T0+30 s**, ticket-api, read timeout (reached, no answer, section 7). Section 3.3: unknown outcome. Section 4 step 4 "unknown": row stays `PENDING` (`UPDATED_AT` = T0). Answer 503 20404 with TX-A. Step 9: TX-A lock released.
6. **T0+1 min**, client repeats, user 2000, `E2/S1`, `C0002`, transaction TX-B. Steps 1 and 2: token and pre-check OK; `RESERVATION_LOCK` (2000, E2) is free (released at T0+30 s), taken for TX-B. Step 3: insert hits `UQ_EVENT_SEAT`; the existing row TX-A is the same user and `PENDING`: 409 20012, with transactionId TX-A. Step 9: TX-B lock released. No state change.
7. **T0+4 min**, reconciler (single ticket-api instance), job lock taken, round runs. Section 5: TX-A `UPDATED_AT = T0`; at T0+3 min the age is exactly 3 min, not older, so the row is skipped; at T0+4 min it is 4 min old and eligible. `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. `PENDING -> CANCELLING` "hold outcome unknown". `RECONCILIATION` entry.
8. **T0+4 min**, reconciler to partner, step 7: `POST /cancel` E2/S1 with TX-A and reason "hold outcome unknown". Section 3.1: `HOLD_TX_ID = TX-A`, so the hold is cleared; `TICKET_HISTORY` CANCEL "hold outcome unknown"; 200 FREE. Row deleted in the same transaction as `CANCELLING -> CANCELLED` "seat released". `RECONCILIATION` entry. No `RESERVATION_LOCK` older than 3 min.
9. **T0+6 min**, client repeats, user 2000, `E2/S1`, `C0002`, transaction TX-C. Steps 1 to 3: token and pre-check OK; lock (2000, E2) taken; the seat key is free (row deleted at T0+4 min); insert `PENDING` TX-C, history `null -> PENDING` "request accepted".
10. **T0+6 min**, ticket-api to partner, `POST /hold` E2/S1 with TX-C. Section 4 step 4: seat `FREE`, so it is held: `HOLD_TX_ID = TX-C`, `HOLD_EXPIRES_AT = T0+36 min`, `TICKET_HISTORY` HOLD "held until T0+36 min". 200 HELD. `PENDING -> HELD` "seat held until T0+36 min".
11. **T0+6 min**, ticket-api to core-api, `POST /pay` TX-C, 2000 HUF, `C0002`. Section 3.2: no `PAYMENT` row, no lock of TX-C, no other active lock on the card; lock (C0002, 2000, TX-C) taken, `CREATED_AT = T0+6`, `EXPIRES_AT = T0+7 min`; checks pass; balance 2000 debited to 0; `PAYMENT` PAID; lock deleted after the success. 200 success. `HELD -> PAID` "payment accepted".
12. **T0+6 min**, ticket-api to partner, `POST /confirm` E2/S1 with TX-C. Section 3.1: own hold, not past expiry: `SOLD_TX_ID = TX-C`, `RESERVATION_ID = RES-1`, hold cleared, `TICKET_HISTORY` CONFIRM "sold"; 200 SOLD. `PAID -> CONFIRMED` "sale confirmed RES-1", `PARTNER_RESERVATION_ID` stored. Client answer 200. Step 9: TX-C lock released.
13. **T0+5 min to T0+60 min**, reconciler and partner expiry job. Section 5: no non-terminal row (TX-C is `CONFIRMED`, a terminal status), so nothing is eligible; the lock cleanup finds no lock. The expiry job finds no hold to clear (TX-A was cleared at T0+4 min, TX-C is sold).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | TX-A `PENDING` (T0), deleted at T0+4 min. TX-C `PENDING -> HELD -> PAID -> CONFIRMED` (T0+6 min), kept. End: TX-C `CONFIRMED` only. |
| ticket-api RESERVATION_HISTORY | none | TX-A: `null -> PENDING` "request accepted" (T0); `PENDING -> CANCELLING` "hold outcome unknown" (T0+4 min, reconciler); `CANCELLING -> CANCELLED` "seat released" (T0+4 min, reconciler). TX-C: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+36 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed RES-1". |
| ticket-api RESERVATION_LOCK | none | (2000, E2): TX-A from T0 to T0+30 s; TX-B from T0+1 min to T0+1 min (rejected at step 3); TX-C from T0+6 min to T0+6 min. End: none. |
| partner TICKET E2/S1 | FREE | T0: `HOLD_TX_ID = TX-A`, expires T0+30 min. T0+4 min: FREE. T0+6 min: `HOLD_TX_ID = TX-C` (expires T0+36 min), then `SOLD_TX_ID = TX-C`, `RESERVATION_ID = RES-1`, hold cleared. |
| partner TICKET_HISTORY | none | HOLD TX-A "held until T0+30 min" (T0); CANCEL TX-A "hold outcome unknown" (T0+4 min); HOLD TX-C "held until T0+36 min" (T0+6 min); CONFIRM TX-C "sold" (T0+6 min). |
| core-api PAYMENT | none | TX-C `PAID`, 2000 HUF, card C0002, user 2000 (T0+6 min). No row for TX-A or TX-B. |
| core-api PAYMENT_LOCK | none | TX-C taken T0+6 min (`EXPIRES_AT` T0+7 min), released after the success at T0+6 min. End: none. |
| card balances | C0002 = 2000 HUF | C0002 = 0 HUF (T0+6 min). |
| job locks | free | Reconciler: taken at T0+4 min, held at least until T0+4:30 (lockAtLeastFor 30 s), then free. Expiry job: free each minute, no round with work. |
| journal | none | Two `RECONCILIATION` entries at T0+4 min (TX-A `PENDING -> CANCELLING`, `CANCELLING -> CANCELLED`). No `ERROR`. |

### Client answers
- T0+30 s: HTTP 503, errorCode 20404, transactionId TX-A.
- T0+1 min: HTTP 409, errorCode 20012, transactionId TX-A.
- T0+6 min: HTTP 200, success true, transactionId TX-C, eventName/seatCode S1/startTime/endTime of E2.

### Final state
TX-C is `CONFIRMED` for user 2000 on `E2/S1` (partner `RESERVATION_ID = RES-1`). TX-A ended `CANCELLED` at T0+4 min, its row deleted and its partner hold cancelled; the seat key was free for TX-C. Card C0002 paid 2000 HUF once (TX-C). No lock or payment remains open.

### Invariants
- I1 PASS: the seat is sold to TX-C only; TX-A never reached a sale.
- I2 PASS: the only debit (TX-C, 2000 HUF) ends in the sale of E2/S1 to TX-C.
- I3 PASS: the TX-A hold was cleared at T0+4 min by the reconciler's cancel, well before its expiry at T0+30 min; TX-C's hold was sold at once.
- I4 PASS: TX-A never had a payment; its hold was released by the cancel at T0+4 min.
- I5 PASS: each status change of TX-A and TX-C has a reason from section 3.4; partner TICKET changes (HOLD, CANCEL, HOLD, CONFIRM) each have a history row.
- I6 PASS: the only success is the 200 for CONFIRMED TX-C; the 503 and 409 answers follow section 3.5 with transactionId.
- I7 PASS: every write is in its own transaction; no transaction spans a remote call.
- I8 PASS: the repeats (TX-B) did not hold, debit or sell anything; TX-C is a new transaction after TX-A was deleted.
- I9 PASS: after the 503 (definite answer under 3.5) no debit happened for TX-A.
- I10 PASS: TX-A settled at T0+4 min; its lock was released at T0+30 s; TX-C settled at T0+6 min.
- I11 PASS: the payment lock was taken and released at T0+6 min after the success; no lock exists at the end.
- I12 PASS: one reconciler round ran (single instance); no row was written by two writers.

### Plan gaps
none

### Verdict
CORRECT

---

## S22 Two purchases with one card at once

### Steps
1. **T0**, client to pod A of ticket-api, POST user 3000, `E2/S1`, `C0003`, transaction TX-A. Section 4 step 1: token valid; pre-check OK (E2 title/start/end; 2000 HUF).
2. **T0**, pod A, take `RESERVATION_LOCK` (3000, E2) for TX-A. Section 4 step 2: taken.
3. **T0**, pod A, insert `PENDING` TX-A, history `null -> PENDING`. Section 4 step 3: committed.
4. **T0**, pod A to partner, `POST /hold` E2/S1 TX-A. Section 4 step 4: FREE, held: `HOLD_EXPIRES_AT = T0+30 min`; `PENDING -> HELD` "seat held until T0+30 min"; partner HOLD row.
5. **T0**, pod A to core-api, `POST /pay` TX-A, 2000 HUF, `C0003`. Section 3.2: no row, no active lock; lock (3000, TX-A) taken and committed, `CREATED_AT = T0`, `EXPIRES_AT = T0+60 s`. The payment runs for 2 s (scenario); the debit commits inside it.
6. **T0+1 s**, client to pod B of ticket-api, POST user 3000, `E3/S1`, `C0003`, transaction TX-B. Steps 1 and 2: token valid; pre-check OK (E3 start T0+14 d, 2000 HUF); `RESERVATION_LOCK` (3000, E3) is free, taken for TX-B. Different event, so no conflict with pod A's lock.
7. **T0+1 s**, pod B, insert `PENDING` TX-B, history `null -> PENDING`. Step 3: committed.
8. **T0+1 s**, pod B to partner, `POST /hold` E3/S1 TX-B. Step 4: FREE, held until T0+30 min 1 s; `PENDING -> HELD`.
9. **T0+1 s**, pod B to core-api, `POST /pay` TX-B. Section 3.2: no row for TX-B; no active lock of TX-B; the lock of TX-A is active (`NOW = T0+1 s < EXPIRES_AT = T0+60 s`) for the same card and user, so 409 10110. Not stored, nothing debited.
10. **T0+1 s**, pod B, definite rejection (section 3.3, 409 10110): `HELD -> CANCELLING` "payment rejected 10110"; step 7.
11. **T0+1 s**, pod B to partner, `POST /cancel` E3/S1 TX-B with reason "payment rejected 10110". Section 3.1: hold cleared; `TICKET_HISTORY` CANCEL "payment rejected 10110"; 200 FREE. Row deleted in the same transaction as `CANCELLING -> CANCELLED` "seat released".
12. **T0+1 s**, pod B, step 9: lock (3000, E3) released. Client answer is sent after step 7 (plan section 4).
13. **T0+2 s**, core-api completes TX-A: balance 3000 debited to 1000; `PAYMENT` TX-A `PAID`; lock TX-A deleted (released after the success). Section 3.2: 200 success.
14. **T0+2 s**, pod A, `HELD -> PAID` "payment accepted"; step 6, partner `POST /confirm` E2/S1 TX-A: own hold, not past expiry: sold, `RESERVATION_ID = RES-2`, hold cleared, `TICKET_HISTORY` CONFIRM "sold"; `PAID -> CONFIRMED` "sale confirmed RES-2". 200. Step 9: lock (3000, E2) released.
15. **T0+2 s to T0+60 min**, reconciler and partner expiry job: no non-terminal row, no open hold, no lock to clean up. Nothing further.

Assumption: the 409 for TX-B carries transactionId TX-B although its row was deleted before the answer, because section 3.5 says "created by it" (plan text, not a gap).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | TX-A `PENDING -> HELD -> PAID -> CONFIRMED` (T0 to T0+2 s), kept. TX-B `PENDING -> HELD -> CANCELLING`, deleted at T0+1 s. End: TX-A `CONFIRMED` only. |
| ticket-api RESERVATION_HISTORY | none | TX-A: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed RES-2". TX-B: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min 1 s"; `HELD -> CANCELLING` "payment rejected 10110"; `CANCELLING -> CANCELLED` "seat released". |
| ticket-api RESERVATION_LOCK | none | (3000, E2): TX-A from T0 to T0+2 s. (3000, E3): TX-B from T0+1 s to T0+1 s. End: none. |
| partner TICKET E2/S1 | FREE | HELD by TX-A (T0), then SOLD to TX-A, `RESERVATION_ID = RES-2` (T0+2 s). |
| partner TICKET E3/S1 | FREE | HELD by TX-B (T0+1 s), then FREE (T0+1 s). |
| partner TICKET_HISTORY | none | E2/S1: HOLD TX-A "held until T0+30 min" (T0); CONFIRM TX-A "sold" (T0+2 s). E3/S1: HOLD TX-B "held until T0+30 min 1 s" (T0+1 s); CANCEL TX-B "payment rejected 10110" (T0+1 s). |
| core-api PAYMENT | none | TX-A `PAID`, 2000 HUF, C0003, user 3000 (T0+2 s). No row for TX-B. |
| core-api PAYMENT_LOCK | none | TX-A taken T0, active until released at T0+2 s; TX-B found it active at T0+1 s and was not taken. End: none. |
| card balances | C0003 = 3000 HUF | C0003 = 1000 HUF (T0+2 s). |
| job locks | free | Not used: no round had work in the window. |
| journal | none | No `RECONCILIATION` or `ERROR` entries. |

### Client answers
- T0+1 s (TX-B, pod B): HTTP 409, errorCode 10110, transactionId TX-B.
- T0+2 s (TX-A, pod A): HTTP 200, success true, transactionId TX-A, eventName/seatCode S1/startTime/endTime of E2.

### Final state
Exactly one purchase: TX-A is `CONFIRMED` for `E2/S1` (`RESERVATION_ID = RES-2`), debited 2000 HUF. TX-B on `E3/S1` was rejected by the payment lock, its hold was cancelled at T0+1 s, and its row and lock are gone; `E3/S1` is FREE. The card balance is 1000 HUF; no payment lock remains.

### Invariants
- I1 PASS: E2/S1 is sold to TX-A only; E3/S1 is never sold.
- I2 PASS: the debit of TX-A ends in the sale of E2/S1 to TX-A; TX-B was never debited.
- I3 PASS: no hold stays past its expiry; TX-B's hold was cancelled at once, TX-A's hold was sold.
- I4 PASS: TX-B's payment was definitely rejected (10110) and its hold was released by the cancel at T0+1 s.
- I5 PASS: all status changes and partner changes have history rows with section 3.4 reasons.
- I6 PASS: the success is for CONFIRMED TX-A only; TX-B's 409 10110 follows section 3.5.
- I7 PASS: no transaction spans a remote call (the lock for TX-A was held across no transaction; the core lock is its own transaction).
- I8 PASS: no call was repeated; no double debit.
- I9 PASS: TX-B's definite failure (409) was not debited.
- I10 PASS: both rows settled at T0+2 s and T0+1 s.
- I11 PASS: TX-A's payment lock blocked the card only from T0 to T0+2 s (release after success), far below the TTL; it was not blocked after its payment ended.
- I12 PASS: pods A and B wrote different rows (TX-A and TX-B), each from its own version.

### Plan gaps
none

### Verdict
CORRECT

---

## S23 core-api instance dies during a payment

### Steps
1. **T0**, client to ticket-api, POST user 3000, `E2/S1`, `C0003`, transaction TX-A. Section 4 step 1: token valid; pre-check OK.
2. **T0**, ticket-api, lock (3000, E2) for TX-A. Step 2: taken.
3. **T0**, ticket-api, insert `PENDING` TX-A, history `null -> PENDING`. Step 3: committed.
4. **T0**, ticket-api to partner, `POST /hold` E2/S1 TX-A. Step 4: FREE, held until T0+30 min; `PENDING -> HELD`.
5. **T0**, ticket-api to core-api, `POST /pay` TX-A. Section 3.2: no row, no lock; core takes lock (3000, TX-A), `CREATED_AT = T0`, `EXPIRES_AT = T0+60 s`, committed in its own transaction. The instance dies before the payment transaction commits, so the debit rolls back: no `PAYMENT` row, balance unchanged. The request was reached (the lock was taken), so the failure is a read timeout after 30 s (section 7), unknown outcome.
6. **T0+30 s**, ticket-api, read timeout. Step 5 unknown: row stays `HELD` (`UPDATED_AT = T0`). Answer 202 20999 with TX-A. Step 9: lock (3000, E2) released.
7. **T0+40 s**, client to ticket-api, POST user 3000, `E3/S1`, `C0003`, transaction TX-B. Steps 1 and 2: token valid; pre-check OK; lock (3000, E3) taken. Step 3: `PENDING` TX-B.
8. **T0+40 s**, ticket-api to partner, `POST /hold` E3/S1 TX-B. Step 4: FREE, held until T0+30 min 40 s; `PENDING -> HELD`.
9. **T0+40 s**, ticket-api to core-api, `POST /pay` TX-B. Section 3.2: no row for TX-B; the lock of TX-A is active (`NOW = T0+40 s < T0+60 s`) for the same card and user: 409 10110, not stored, nothing debited. The lock of TX-A is left as it is.
10. **T0+40 s**, ticket-api, definite rejection: `HELD -> CANCELLING` "payment rejected 10110"; step 7 partner `POST /cancel` E3/S1 TX-B: hold cleared, `TICKET_HISTORY` CANCEL "payment rejected 10110"; 200 FREE; row deleted with `CANCELLING -> CANCELLED` "seat released". Step 9: lock (3000, E3) released. Answer 409 10110 with TX-B.
11. **T0+1 min**, reconciler round: TX-A `UPDATED_AT = T0`, age 1 min, not eligible. No lock older than 3 min.
12. **T0+2 min**, client repeats, user 3000, `E3/S1`, `C0003`, transaction TX-C. Steps 1 to 3: token valid; pre-check OK; lock (3000, E3) taken; `PENDING` TX-C (TX-B's row is deleted, so the seat key is free).
13. **T0+2 min**, ticket-api to partner, `POST /hold` E3/S1 TX-C: FREE, held until T0+32 min; `PENDING -> HELD`.
14. **T0+2 min**, ticket-api to core-api, `POST /pay` TX-C, 2000 HUF. Section 3.2: no row, no active lock of TX-C; the lock of TX-A has `EXPIRES_AT = T0+60 s`, so it is expired (`NOW = T0+2 min`). The expired lock of the same card and user is replaced in the same transaction by the lock of TX-C (`CREATED_AT = T0+2 min`, `EXPIRES_AT = T0+3 min`). Checks pass; balance 3000 debited to 1000; `PAYMENT` TX-C `PAID`; lock TX-C deleted. `HELD -> PAID` "payment accepted".
15. **T0+2 min**, ticket-api to partner, `POST /confirm` E3/S1 TX-C: own hold, not past expiry: sold, `RESERVATION_ID = RES-3`, `TICKET_HISTORY` CONFIRM "sold"; `PAID -> CONFIRMED` "sale confirmed RES-3". 200. Step 9: lock (3000, E3) released.
16. **T0+2 min**, reconciler round: TX-A `UPDATED_AT = T0`, age exactly 2 min, not older, skipped.
17. **T0+4 min**, reconciler (single instance), job lock taken. TX-A age 4 min, eligible. `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Section 5 `HELD`: `GET /pay/TX-A`: no `PAYMENT` row and no lock of TX-A (it was replaced at T0+2 min), so `NOT_FOUND`. Section 5: `NOT_FOUND` -> void: `POST /pay/TX-A/void`: no row, no active lock of TX-A: store `VOIDED` (user, card and amount null); 200 VOIDED. `HELD -> CANCELLING` "payment voided". `RECONCILIATION` entry.
18. **T0+4 min**, reconciler to partner, step 7: `POST /cancel` E2/S1 TX-A with reason "payment voided": hold cleared (not yet expired, expiry T0+30 min), `TICKET_HISTORY` CANCEL "payment voided"; 200 FREE. Row deleted with `CANCELLING -> CANCELLED` "seat released". `RECONCILIATION` entry.
19. **T0+5 min to T0+60 min**, reconciler and partner expiry job: no non-terminal row, no hold, no lock. Nothing further.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | TX-A `PENDING -> HELD` (T0), deleted at T0+4 min. TX-B `PENDING -> HELD -> CANCELLING`, deleted at T0+40 s. TX-C `PENDING -> HELD -> PAID -> CONFIRMED` (T0+2 min), kept. End: TX-C `CONFIRMED` only. |
| ticket-api RESERVATION_HISTORY | none | TX-A: `null -> PENDING` "request accepted"; `PENDING -> HELD` "seat held until T0+30 min"; `HELD -> CANCELLING` "payment voided" (T0+4 min, reconciler); `CANCELLING -> CANCELLED` "seat released" (T0+4 min). TX-B: `null -> PENDING`; `PENDING -> HELD` "seat held until T0+30 min 40 s"; `HELD -> CANCELLING` "payment rejected 10110"; `CANCELLING -> CANCELLED` "seat released" (all at T0+40 s). TX-C: `null -> PENDING`; `PENDING -> HELD` "seat held until T0+32 min"; `HELD -> PAID` "payment accepted"; `PAID -> CONFIRMED` "sale confirmed RES-3" (T0+2 min). |
| ticket-api RESERVATION_LOCK | none | (3000, E2): TX-A from T0 to T0+30 s. (3000, E3): TX-B from T0+40 s to T0+40 s; TX-C from T0+2 min to T0+2 min. End: none. |
| partner TICKET E2/S1 | FREE | HELD by TX-A (T0, until T0+30 min) through T0+4 min; then FREE (T0+4 min). |
| partner TICKET E3/S1 | FREE | HELD by TX-B (T0+40 s), FREE (T0+40 s), HELD by TX-C (T0+2 min), SOLD to TX-C with `RESERVATION_ID = RES-3` (T0+2 min). |
| partner TICKET_HISTORY | none | E2/S1: HOLD TX-A (T0); CANCEL TX-A "payment voided" (T0+4 min). E3/S1: HOLD TX-B (T0+40 s); CANCEL TX-B "payment rejected 10110" (T0+40 s); HOLD TX-C (T0+2 min); CONFIRM TX-C "sold" (T0+2 min). |
| core-api PAYMENT | none | TX-A `VOIDED` (T0+4 min, user/card/amount null). TX-C `PAID`, 2000 HUF, C0003, user 3000 (T0+2 min). No row for TX-B. |
| core-api PAYMENT_LOCK | none | TX-A taken T0, `EXPIRES_AT` T0+60 s, not released (instance died); found active by TX-B at T0+40 s; expired and replaced by TX-C at T0+2 min. TX-C taken T0+2 min, released after the success. End: none. |
| card balances | C0003 = 3000 HUF | C0003 = 1000 HUF (T0+2 min). |
| job locks | free | Reconciler: taken at T0+4 min (until at least T0+4:30). Expiry job: free; no round with work. |
| journal | none | Two `RECONCILIATION` entries at T0+4 min for TX-A. No `ERROR`. |

### Client answers
- T0+30 s (TX-A): HTTP 202, errorCode 20999, transactionId TX-A.
- T0+40 s (TX-B): HTTP 409, errorCode 10110, transactionId TX-B.
- T0+2 min (TX-C): HTTP 200, success true, transactionId TX-C, eventName/seatCode S1/startTime/endTime of E3.

### Final state
TX-C is `CONFIRMED` for user 3000 on `E3/S1` (`RESERVATION_ID = RES-3`), debited 2000 HUF once. TX-A never debited: its core payment rolled back, the lock was replaced at T0+2 min, and the reconciler voided it at T0+4 min, cancelling its hold on `E2/S1` (now FREE). TX-B was rejected by the still-active lock at T0+40 s and cancelled. No ticket-api row, partner hold or core lock remains open.

### Invariants
- I1 PASS: E3/S1 is sold to TX-C only; E2/S1 is never sold.
- I2 PASS: TX-C's debit ends in the sale of E3/S1 to TX-C; TX-A and TX-B were never debited.
- I3 PASS: TX-A's hold was cleared at T0+4 min, before its expiry at T0+30 min; TX-B's hold was cleared at once.
- I4 PASS: TX-A's payment was voided and TX-B's was rejected; both holds were released by cancel.
- I5 PASS: all status and partner changes have section 3.4 reasons and history rows.
- I6 PASS: the only success is TX-C's 200; 202 and 409 follow section 3.5.
- I7 PASS: no transaction spans a remote call (the core lock of TX-A is its own committed transaction; the debit of TX-A was never committed).
- I8 PASS: no transaction was repeated with the same id; TX-C is a new transaction and debited once.
- I9 PASS: after TX-B's definite 409 no debit happened; TX-A's 202 was not a definite answer and no money moved for it.
- I10 PASS: TX-A settled at T0+4 min and TX-B and TX-C at T0+40 s and T0+2 min; no lock outlives its TTL.
- I11 PASS: TX-A's lock blocked the card from T0 until replaced at T0+2 min; from T0+60 s on it was expired and did not block TX-C; the card was blocked for TX-B only within the TTL (T0 to T0+60 s, plus the instance-stop time).
- I12 PASS: a single reconciler round at T0+4 min; each row was written from its own version.

### Plan gaps
none

### Verdict
CORRECT

---

## S24 Reconciler round on two pods

### Steps
1. **T0**, client to ticket-api pod A (the plan does not depend on which pod takes the request; pod A is assumed), POST user 2000, `E2/S1`, `C0002`, transaction TX-A. Steps 1 to 3: token valid; pre-check OK; lock (2000, E2) taken; `PENDING` TX-A.
2. **T0**, pod A to partner, `POST /hold` E2/S1 TX-A. Step 4: FREE, held until T0+30 min; `PENDING -> HELD`.
3. **T0**, pod A to core-api, `POST /pay` TX-A. Section 3.2: lock (2000, TX-A) taken; debit 2000 HUF (balance to 0); `PAYMENT` TX-A `PAID`; lock deleted after the success. The answer is lost (S6): read timeout 30 s.
4. **T0+30 s**, pod A, read timeout. Step 5 unknown: row stays `HELD` (`UPDATED_AT = T0`). Answer 202 20999 with TX-A. Step 9: lock (2000, E2) released.
5. **T0+1 min to T0+3 min**, both pods start the reconciler at every full minute; the lock is taken and the round runs on one pod, the other skips. TX-A age is 1 to 3 min: not older than 3 min at T0+3 min (exactly 3 min), not eligible.
6. **T0+4 min**, pod A takes the job lock first (ShedLock on ticket-api's database, lockAtLeastFor 30 s: held until T0+4:30). Pod B tries the same round and skips it. Round: TX-A age 4 min, eligible; `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. Section 5 `HELD`: `GET /pay/TX-A` returns `PAID` (the stored payment).
7. **T0+4 min**, reconciler, `HELD -> PAID` "payment found paid"; `RECONCILIATION` entry; step 6: partner `POST /confirm` E2/S1 TX-A: own hold, expiry T0+30 min not reached: sold, `RESERVATION_ID = RES-4`, `TICKET_HISTORY` CONFIRM "sold"; `PAID -> CONFIRMED` "sale confirmed RES-4"; `RECONCILIATION` entry. Row kept.
8. **T0+5 min to T0+8 min**: no non-terminal row. At T0+8 min pod B takes the job lock (as the scenario states); the round finds nothing.
9. **T0+8 min to T0+60 min**: no non-terminal row, no lock to clean, no expiry job work (the hold was sold). Nothing further.

Note: no client repeat is part of S24, so no further client answer is simulated.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | TX-A `PENDING -> HELD` (T0), `PAID` and `CONFIRMED` (T0+4 min), kept. End: TX-A `CONFIRMED`. |
| ticket-api RESERVATION_HISTORY | none | TX-A: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment found paid" (T0+4 min, reconciler); `PAID -> CONFIRMED` "sale confirmed RES-4" (T0+4 min, reconciler). |
| ticket-api RESERVATION_LOCK | none | (2000, E2): TX-A from T0 to T0+30 s. End: none. |
| partner TICKET E2/S1 | FREE | HELD by TX-A (T0), then SOLD to TX-A, `RESERVATION_ID = RES-4` (T0+4 min). |
| partner TICKET_HISTORY | none | HOLD TX-A "held until T0+30 min" (T0); CONFIRM TX-A "sold" (T0+4 min). |
| core-api PAYMENT | none | TX-A `PAID`, 2000 HUF, C0002, user 2000 (T0). |
| core-api PAYMENT_LOCK | none | TX-A taken and released at T0 (after the success). End: none. |
| card balances | C0002 = 2000 HUF | C0002 = 0 HUF (T0). |
| job locks | free | Reconciler: pod A at T0+4 min (until at least T0+4:30); pod B skipped that round; pod B at T0+8 min (until at least T0+8:30). |
| journal | none | Two `RECONCILIATION` entries at T0+4 min (`HELD -> PAID`, `PAID -> CONFIRMED`). No `ERROR`. |

### Client answers
- T0+30 s (TX-A, pod A): HTTP 202, errorCode 20999, transactionId TX-A.

### Final state
TX-A is `CONFIRMED` for user 2000 on `E2/S1` (`RESERVATION_ID = RES-4`), debited 2000 HUF once, settled by the reconciler at T0+4 min. Pod A ran the round; pod B skipped it and then ran an empty round at T0+8 min. No lock or payment remains open.

### Invariants
- I1 PASS: E2/S1 is sold to TX-A only.
- I2 PASS: the debit of TX-A ends in the sale to TX-A.
- I3 PASS: the hold was sold before its expiry, so no hold was cleared by the expiry job.
- I4 PASS: the payment succeeded; no hold release was needed.
- I5 PASS: every status change and partner change has a section 3.4 reason and a history row.
- I6 PASS: the client got 202 20999 with transactionId, as section 3.5 requires for a pending outcome; no success was sent for a non-CONFIRMED row.
- I7 PASS: no transaction spans a remote call; the reconciler's writes are per status change.
- I8 PASS: the reconciler read the payment with `GET /pay`; it did not repeat the debit or the sale.
- I9 PASS: the 202 is not a definite failure, and the money was not refunded; the sale is consistent with the debit.
- I10 PASS: TX-A settled at T0+4 min; its lock was released at T0+30 s.
- I11 PASS: the payment lock was released after the success at T0; it never blocked the card.
- I12 PASS: pod B skipped the T0+4 min round while pod A held the job lock; the row was moved only once, from its own VERSION.

### Plan gaps
none

### Verdict
CORRECT

---

## S25 Expiry job on two partner pods, the lock holder dies

### Steps
1. **T0**, client to ticket-api, POST user 2000, `E2/S1`, `C0002`, transaction TX-A. Steps 1 to 3: token valid; pre-check OK; lock (2000, E2) taken; `PENDING` TX-A.
2. **T0**, ticket-api to partner (either pod), `POST /hold` E2/S1 TX-A. Step 4: FREE, held until T0+30 min; `TICKET_HISTORY` HOLD; `PENDING -> HELD`.
3. **T0**, ticket-api to core-api, `POST /pay` TX-A. Section 3.2: lock (2000, TX-A) taken and released after the success; debit 2000 HUF (balance to 0); `PAYMENT` TX-A `PAID`. Status `HELD -> PAID` "payment accepted".
4. **T0**, ticket-api to partner, `POST /confirm` E2/S1 TX-A. Partner unreachable for ticket-api (scenario): connect timeout 10 s, unknown outcome (section 7). Row stays `PAID` (`UPDATED_AT = T0`).
5. **T0+10 s**, ticket-api, step 6 unknown: answer 202 20999 with TX-A. Step 9: lock (2000, E2) released.
6. **T0+1 min to T0+3 min**, reconciler: TX-A age not older than 3 min; no action. Partner expiry job runs each minute; the hold has `HOLD_EXPIRES_AT = T0+30 min`, so nothing is expired yet.
7. **T0+4 min**, reconciler (single instance): TX-A age 4 min, eligible. `ATTEMPTS = 1`, `UPDATED_AT = T0+4`. `PAID`: step 6, partner `POST /confirm` unreachable (connect timeout 10 s): unknown, row stays `PAID`. No status change, so no journal entry.
8. **T0+8, T0+12, T0+16, T0+20, T0+24, T0+28 min**, reconciler rounds, each eligible (4 min after the previous round's `UPDATED_AT`): step 6 unreachable each time; `ATTEMPTS` = 2 to 7; `UPDATED_AT` moves with each attempt.
9. **T0+30 min**, partner expiry job: pod A takes the job lock first (lockAtMostFor 5 min, so `lock_until = T0+35 min`); pod B skips the round. Pod A is due to clear the hold of TX-A (`SOLD_TX_ID` null, `HOLD_EXPIRES_AT = T0+30 min <= NOW`) but dies before clearing anything. Nothing changed in the partner tables.
10. **T0+31 min to T0+34 min**, partner expiry job: pod B runs each minute and finds the job lock held (until T0+35 min): skips. The TX-A hold stays in place (HELD, expired, not cleared).
11. **T0+32 min**, reconciler round: TX-A age 4 min, eligible (partner still unreachable). `ATTEMPTS = 8`; step 6 unreachable; row stays `PAID`.
12. **T0+35 min**, partner expiry job, pod B: the lock of pod A has expired (lockAtMostFor 5 min from T0+30 min); pod B takes it. Round: TX-A hold with `SOLD_TX_ID` null and `HOLD_EXPIRES_AT = T0+30 min <= NOW`: `HOLD_TX_ID` cleared, `TICKET_HISTORY` EXPIRE by `EXPIRY_JOB` "hold expired at T0+30 min". Seat FREE. Lock held at least until T0+35:30 (lockAtLeastFor 30 s).
13. **T0+36 min**, reconciler round: TX-A age 4 min (last `UPDATED_AT = T0+32`), eligible; `ATTEMPTS = 9`; step 6 unreachable (partner unreachable until T0+40 min, exclusive); row stays `PAID`.
14. **T0+40 min**, reconciler round: TX-A `UPDATED_AT = T0+36`, age 4 min, eligible; `ATTEMPTS = 10`. The partner is reachable (a call at exactly T0+40 min succeeds). Step 6 `POST /confirm` E2/S1 TX-A: seat FREE (hold cleared at T0+35 min), so it is sold: `SOLD_TX_ID = TX-A`, `RESERVATION_ID = RES-5`, `TICKET_HISTORY` CONFIRM "sold from free seat". 200 SOLD. Row `PAID -> CONFIRMED` "sale confirmed RES-5", `PARTNER_RESERVATION_ID` stored. `RECONCILIATION` entry.
15. **T0+41 min to T0+60 min**: no non-terminal row, no hold, no lock. Nothing further.

Note on timing: the scenario keeps pod A's lock until T0+35 min; the expiry was due at T0+30 min, so the hold was cleared 5 min after its expiry, within the bound of section 6 I3 (EXPIRY_JOB_INTERVAL plus lockAtMostFor = 6 min).

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | none | TX-A `PENDING -> HELD -> PAID` (T0), `CONFIRMED` (T0+40 min), kept. End: TX-A `CONFIRMED`. |
| ticket-api RESERVATION_HISTORY | none | TX-A: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30 min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> CONFIRMED` "sale confirmed RES-5" (T0+40 min, reconciler). |
| ticket-api RESERVATION_LOCK | none | (2000, E2): TX-A from T0 to T0+10 s. End: none. |
| partner TICKET E2/S1 | FREE | HELD by TX-A (T0, expires T0+30 min); held but expired from T0+30 min; FREE at T0+35 min (cleared by pod B); SOLD to TX-A, `RESERVATION_ID = RES-5` (T0+40 min). |
| partner TICKET_HISTORY | none | HOLD TX-A "held until T0+30 min" (T0); EXPIRE TX-A "hold expired at T0+30 min" by `EXPIRY_JOB` (T0+35 min); CONFIRM TX-A "sold from free seat" (T0+40 min). |
| core-api PAYMENT | none | TX-A `PAID`, 2000 HUF, C0002, user 2000 (T0). |
| core-api PAYMENT_LOCK | none | TX-A taken and released at T0 (after the success). End: none. |
| card balances | C0002 = 2000 HUF | C0002 = 0 HUF (T0). |
| job locks | free | Partner expiry job: pod A at T0+30 min (lock until T0+35 min, not released: pod A died); pod B from T0+35 min (until at least T0+35:30). Ticket-api reconciler: taken each 4 min from T0+4 min (rounds at T0+4, 8, ..., 40); no contention. |
| journal | none | One `RECONCILIATION` entry at T0+40 min (`PAID -> CONFIRMED`). No `ERROR` (attempts stay below 20). |

### Client answers
- T0+10 s (TX-A): HTTP 202, errorCode 20999, transactionId TX-A.

### Final state
TX-A is `CONFIRMED` for user 2000 on `E2/S1` (`RESERVATION_ID = RES-5`), debited 2000 HUF once. The partner hold of TX-A was not cleared until pod B took over the expiry job at T0+35 min, and the seat was sold by the reconciler at T0+40 min, the first round after the partner became reachable. No open lock or payment remains.

### Invariants
- I1 PASS: E2/S1 is sold to TX-A only.
- I2 PASS: the debit of TX-A ends in the sale of E2/S1 to TX-A.
- I3 PASS: the hold expired at T0+30 min and was cleared at T0+35 min, 5 min later; the bound is EXPIRY_JOB_INTERVAL (60 s) plus the expiry job's lockAtMostFor (5 min) = 6 min, so it holds.
- I4 PASS: the payment succeeded; the held seat was sold, not released.
- I5 PASS: the EXPIRE history row, the CONFIRM row and all reservation changes carry section 3.4 reasons.
- I6 PASS: the client got 202 20999 with transactionId (pending outcome, section 3.5); no success was given before CONFIRMED.
- I7 PASS: no transaction spans a remote call; the reconciler's writes are separate from its remote calls.
- I8 PASS: no repeat of the debit or the sale; the reconciler's confirm was the first successful sale.
- I9 PASS: the 202 is not a definite failure; the debit was kept and the sale followed.
- I10 PASS: TX-A settled at T0+40 min, the first round with the partner reachable; the lock of TX-A was released at T0+10 s.
- I11 PASS: the payment lock was released after the success at T0; it never blocked the card.
- I12 PASS: pod B skipped the T0+30 min round while pod A held the lock; no row was moved by two writers from one VERSION.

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
| S25 Expiry job on two pods, the lock holder dies | CORRECT | none | 0 |
