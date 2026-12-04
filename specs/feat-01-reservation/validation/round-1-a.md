# FEAT-01 validation, round 1 (A): simulation of S1 to S6

Simulated strictly against [plan.md](../plan.md) (version 1, 2026-12-02) and [scenarios.md](../scenarios.md). Times are relative to T0. The partner's `NOW()` is taken as T0 (assumption). Simulation runs until the scenario is stable or T0 + 60 min.

## Common gaps (referenced as G1 to G9 in the scenarios)

- **G1 Reason of successful transitions.** I5 requires a reason on every history row, but plan.md gives reasons only for cancel, expire and rejection rows. Assumption: a short descriptive reason per transition (for example "partner hold granted", "payment succeeded", "partner sold seat").
- **G2 HTTP status of pre-check answers.** §4 step 1 gives an HTTP status only for 503 20404. Codes 20001, 20011, 20002 and 20010 have none. Assumption: 400, as for the step 4 mappings.
- **G3 Core codes for insufficient balance and for a card not owned.** §3.2 names 10100, 10101 and 10102 as business codes but does not say which one means insufficient balance, and names no code for a card of another user. §3.3 does not classify a 4xx whose `errorCode` is in no table. Assumption: insufficient balance is one of 10100 to 10102 (C_FUNDS); card not owned returns a code outside that set (C_CARD), treated as a definite rejection because §3.2 stores every business rejection as `REJECTED`.
- **G4 Definite rejection with a code outside the mapped set.** §4 step 5 answers such a rejection with 400 20999, which is also the answer for an unknown outcome. The client cannot tell "rejected, not charged" from "unknown". Applied as written.
- **G5 Answer bodies.** No body is defined for the success answer (§4 step 6). It is not said whether `transactionId` is in the 20999 and 20010 answers. Assumption: `transactionId` is included whenever a transaction id has been generated (from step 3 on), and not in the step 1 pre-check answers.
- **G6 Reconciler selection.** §5 omits CONFIRMED from its table and says nothing about status filtering or about `ATTEMPTS` on terminal rows. Assumption: CONFIRMED rows are neither acted on nor counted.
- **G7 Commit timing of the concurrent insert.** §4 step 3 maps a `UQ_EVENT_SEAT` violation to 20010 but does not state the isolation level. Assumption: the first insert commits within 5 ms, before the second insert runs. Otherwise the second insert would wait on the unique index.
- **G8 No outcome channel after 20999.** The plan has no call that returns the outcome of a transaction id. A retry gets a new transaction id, and once the seat is SOLD the pre-check answers 20010 "reserved" to the same user. The plan is silent on how the user learns the outcome.
- **G9 Initial state of S4.** scenarios.md says S1 is FREE in the initial state, and S4 says S1 was sold to `tx-old` before T0. Assumption: S4 overrides the seat state. The partner holds HOLD and CONFIRM rows for `tx-old` from before T0. There is no core `PAYMENT` row and no ticket-api row for `tx-old`.

Notation: `H<n>` is a RESERVATION_HISTORY row, `T<n>` a partner TICKET_HISTORY row, `P<n>` a core PAYMENT row. `R<n>` is a partner-generated `RESERVATION_ID`.

---

## S1 Happy path
### Steps
1. **T0**, client to main-api to ticket-api: `POST /reservation` (user 2000, E2/S1, C0002). Rule §4 step 1. Token is valid (until T0 + 90 min). Partner pre-check: E2 not started, S1 not reserved. Passes. No state change.
2. **T0**, ticket-api: insert `RESERVATION_LOCK` (2000, E2). Rule §4 step 2. Taken.
3. **T0**, ticket-api: insert `RESERVATION` tx-1 `PENDING`, with `H1` null to PENDING. Rule §4 step 3. Committed.
4. **T0**, ticket-api to partner: `POST /hold/event/E2/seat/S1` with `x-transaction-id` tx-1. Rule §3.1 hold, §4 step 4. The seat is FREE. Partner sets `HOLD_TX_ID` = tx-1, `HOLD_EXPIRES_AT` = T0 + 30 min, writes `T1` HOLD. Answer 200 `{HELD, holdExpiresAt T0+30}`.
5. **T0**, ticket-api: conditional update PENDING to HELD, stores `HOLD_EXPIRES_AT`, writes `H2`. Rule §4 step 4. Committed.
6. **T0**, ticket-api to core-api: `POST /pay` (tx-1, user 2000, C0002, 2000 HUF). Rule §3.2 `/pay`, §4 step 5. No `PAYMENT` row, no lock. Core takes `PAYMENT_LOCK`, token valid, card owned by 2000, balance 2000 is at least 2000. Debits 2000 (balance 0), stores `P1` PAID, releases the lock. Answer 200.
7. **T0**, ticket-api: conditional update HELD to PAID, writes `H3`. Rule §4 step 5 success. Committed.
8. **T0**, ticket-api to partner: `POST /confirm/event/E2/seat/S1` (tx-1). Rule §3.1 confirm. `HOLD_TX_ID` = tx-1, so the seat is sold: `SOLD_TX_ID` = tx-1, `RESERVATION_ID` = R1, hold cleared, writes `T2` CONFIRM. Answer 200 `{SOLD, R1}`.
9. **T0**, ticket-api: conditional update PAID to CONFIRMED, stores `PARTNER_RESERVATION_ID` = R1, writes `H4`. Rule §4 step 6 success.
10. **T0**, ticket-api: releases `RESERVATION_LOCK`, answers the client 200 success. Rule §4 step 9.
11. **T0 + 1 to T0 + 4 min**, reconciler: the row is CONFIRMED. Under 3 min old at T0 + 1, T0 + 2 and T0 + 3 min, so skipped. At T0 + 4 min it is older than 3 min but CONFIRMED, which §5 does not cover (G6). Assumed: no action. Rule §5.
12. **T0 + 1 to T0 + 60 min**, partner expiry job: the ticket is SOLD (`SOLD_TX_ID` not null), so it is not selected. Rule §3.1 expiry job. No change.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | row tx-1: E2, S1, user 2000, C0002, 2000 HUF, STATUS CONFIRMED, HOLD_EXPIRES_AT T0+30, PARTNER_RESERVATION_ID R1, ATTEMPTS 0 |
| ticket-api RESERVATION_HISTORY | no rows | added H1 null to PENDING; H2 PENDING to HELD (partner hold granted); H3 HELD to PAID (payment succeeded); H4 PAID to CONFIRMED (partner sold seat) |
| ticket-api RESERVATION_LOCK | none | none (taken at step 2, released at step 10) |
| partner TICKET E2/S1 | FREE: SOLD_TX_ID null, HOLD_TX_ID null, RESERVATION_ID null | SOLD: SOLD_TX_ID tx-1, RESERVATION_ID R1, HOLD_TX_ID null, HOLD_EXPIRES_AT null |
| partner TICKET_HISTORY | no rows | added T1 HOLD (tx-1); T2 CONFIRM (tx-1) |
| core-api PAYMENT | no rows | added P1: tx-1, PAID, user 2000, C0002, 2000 HUF |
| core-api PAYMENT_LOCK | none | none (taken and released in step 6) |
| card balances | C0002 2000; C0001 1000; C0003 3000 | C0002 0; C0001 1000; C0003 3000 |

### Client answers
- Step 10: HTTP 200, success. errorCode none. transactionId: body not defined (G5).

### Final state
The seat E2/S1 is SOLD to tx-1 with R1. The reservation is CONFIRMED and stays so. The client was charged 2000 HUF once. No lock or hold is left. Stable from T0 and unchanged up to T0 + 60 min.

### Invariants
- I1 PASS: the seat is sold only to tx-1.
- I2 PASS: 2000 HUF is debited for tx-1, and the debit ends in the sale to tx-1.
- I3 PASS: the hold was cleared by the sale long before its expiry.
- I4 PASS: no definite payment failure occurred.
- I5 PASS: every status change and partner change has a history row. Reason text for success transitions is not defined (G1).
- I6 PASS: the client got success for a CONFIRMED reservation.
- I7 PASS: every write is its own short transaction. No transaction spans steps 4, 6 or 8.
- I8 PASS: no call was repeated.
- I9 PASS: no failure answer was given, and the debit ended in a sale.
- I10 PASS: CONFIRMED is terminal.

### Plan gaps
- G1: reason text of success transitions is not defined. Assumed descriptive reasons.
- G5: the success body is not defined. Assumed `transactionId` is included.
- G6: the reconciler does not define handling of CONFIRMED rows. Assumed skipped and not counted.

### Verdict
DEFECT (gaps only). All invariants pass, but gaps G1, G5 and G6 exist.

---

## S2 Insufficient funds
### Steps
1. **T0**, client to main-api to ticket-api: `POST /reservation` (user 1000, E2/S1, C0001). Rule §4 step 1. Token valid. Pre-check passes (S1 FREE).
2. **T0**, ticket-api: insert `RESERVATION_LOCK` (1000, E2). Rule §4 step 2. Taken.
3. **T0**, ticket-api: insert `RESERVATION` tx-2 `PENDING`, writes `H1`. Rule §4 step 3.
4. **T0**, ticket-api to partner: hold (tx-2). Rule §3.1 hold. Partner sets `HOLD_TX_ID` = tx-2, `HOLD_EXPIRES_AT` = T0 + 30 min, writes `T1` HOLD. Answer 200 HELD.
5. **T0**, ticket-api: PENDING to HELD, writes `H2`. Rule §4 step 4.
6. **T0**, ticket-api to core-api: `POST /pay` (tx-2, user 1000, C0001, 2000 HUF). Rule §3.2. Core takes the lock, token valid, card owned by 1000, balance 1000 is less than 2000. Business rejection C_FUNDS (G3). Core stores `P1` REJECTED with C_FUNDS, leaves the balance at 1000, releases the lock. Answer 400 C_FUNDS.
7. **T0**, ticket-api: HELD to CANCELLING, reason C_FUNDS, writes `H3`. Rule §4 step 5, definite rejection.
8. **T0**, ticket-api to partner: `POST /cancel/event/E2/seat/S1` with reason C_FUNDS (tx-2). Rule §3.1 cancel. `HOLD_TX_ID` = tx-2, so the hold is cleared and `T2` CANCEL with reason is written. Answer 200 `{FREE}`. Rule §4 step 7.
9. **T0**, ticket-api: deletes the row and writes `H4` CANCELLING to CANCELLED, in one transaction. Rule §4 step 7 and §2.3.
10. **T0**, ticket-api: releases the lock. Rule §4 step 9. The client answer was already fixed in step 6 by the mapping of step 5.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (inserted in step 3, deleted in step 9) |
| ticket-api RESERVATION_HISTORY | no rows | added H1 null to PENDING; H2 PENDING to HELD; H3 HELD to CANCELLING (C_FUNDS); H4 CANCELLING to CANCELLED (C_FUNDS) |
| ticket-api RESERVATION_LOCK | none | none (released in step 10) |
| partner TICKET E2/S1 | FREE | FREE (hold set in step 4, cleared in step 8) |
| partner TICKET_HISTORY | no rows | added T1 HOLD (tx-2); T2 CANCEL (tx-2, reason C_FUNDS) |
| core-api PAYMENT | no rows | added P1: tx-2, REJECTED, C_FUNDS, user 1000, C0001, 2000 HUF |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0001 1000 | C0001 1000 (unchanged) |

### Client answers
- Step 6 and 10: HTTP 400, errorCode C_FUNDS (one of 10100 to 10102). No transactionId, since step 5 says "400 with the same code" (G5).

### Final state
The seat E2/S1 is FREE again, the hold is cleared, and the RESERVATION row is deleted. Core keeps a REJECTED payment record for tx-2. The card balance is unchanged at 1000. No lock is left.

### Invariants
- I1 PASS: no sale occurred.
- I2 PASS: no debit occurred, and no sale occurred, so there is no open debit.
- I3 PASS: the hold was cleared by the cancel, long before its expiry.
- I4 PASS: the held seat was released by the cancel.
- I5 PASS: every change has a history row. Reason text of success transitions is not defined (G1).
- I6 PASS: the client got 400 with a mapped code, not success.
- I7 PASS: every write is a separate transaction.
- I8 PASS: no call was repeated.
- I9 PASS: no debit occurred, and the answer was a definite failure.
- I10 PASS: the row reached the terminal deletion.

### Plan gaps
- G1: reason text of success transitions is not defined. Assumed descriptive reasons.
- G3: the core code for insufficient balance is not named. Assumed one of 10100 to 10102 (C_FUNDS).

### Verdict
DEFECT (gaps only). All invariants pass, but gaps G1 and G3 exist.

---

## S3 Card of another user
### Steps
1. **T0**, client to main-api to ticket-api: `POST /reservation` (user 2000, E2/S1, C0003). Rule §4 step 1. Token valid, pre-check passes. The plan's pre-check does not verify card ownership.
2. **T0**, ticket-api: insert `RESERVATION_LOCK` (2000, E2). Rule §4 step 2.
3. **T0**, ticket-api: insert `RESERVATION` tx-3 `PENDING`, writes `H1`. Rule §4 step 3.
4. **T0**, ticket-api to partner: hold (tx-3). Rule §3.1. Partner sets `HOLD_TX_ID` = tx-3, `HOLD_EXPIRES_AT` = T0 + 30 min, writes `T1` HOLD. Answer 200 HELD.
5. **T0**, ticket-api: PENDING to HELD, writes `H2`. Rule §4 step 4.
6. **T0**, ticket-api to core-api: `POST /pay` (tx-3, user 2000, C0003, 2000 HUF). Rule §3.2. Core takes the lock, token valid, card C0003 is not owned by 2000. Business rejection C_CARD (G3). Core stores `P1` REJECTED with C_CARD, leaves C0003 at 3000, releases the lock. Answer 400 C_CARD.
7. **T0**, ticket-api: HELD to CANCELLING, reason C_CARD, writes `H3`. Rule §4 step 5. C_CARD is outside 10050, 10051 and 10100 to 10102, so the answer is 400 20999 (G4).
8. **T0**, ticket-api to partner: cancel with reason C_CARD (tx-3). Rule §3.1. Hold cleared, `T2` CANCEL written. Answer 200 `{FREE}`. Rule §4 step 7.
9. **T0**, ticket-api: deletes the row, writes `H4` CANCELLING to CANCELLED. Rule §4 step 7.
10. **T0**, ticket-api: releases the lock. Answers the client 400 20999 with transactionId tx-3. Rule §4 step 5 "others" and step 9 (G4, G5).

Alternative reading (not used): if C_CARD were classified as unknown under §3.3, the row would stay HELD, the reconciler would read `REJECTED` at T0 + 4 min and cancel. The end state would be the same.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | no row (inserted in step 3, deleted in step 9) |
| ticket-api RESERVATION_HISTORY | no rows | added H1 null to PENDING; H2 PENDING to HELD; H3 HELD to CANCELLING (C_CARD); H4 CANCELLING to CANCELLED (C_CARD) |
| ticket-api RESERVATION_LOCK | none | none |
| partner TICKET E2/S1 | FREE | FREE (hold set in step 4, cleared in step 8) |
| partner TICKET_HISTORY | no rows | added T1 HOLD (tx-3); T2 CANCEL (tx-3, reason C_CARD) |
| core-api PAYMENT | no rows | added P1: tx-3, REJECTED, C_CARD, user 2000, C0003, 2000 HUF |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0003 3000 | C0003 3000 (unchanged) |

### Client answers
- Step 10: HTTP 400, errorCode 20999, transactionId tx-3 (G4, G5).

### Final state
The seat E2/S1 is FREE, the hold is cleared, the RESERVATION row is deleted, and no money moved. Core keeps a REJECTED record for tx-3. The client sees 20999, which the plan reserves for unknown outcomes, although the outcome is a known rejection.

### Invariants
- I1 PASS: no sale occurred.
- I2 PASS: no debit occurred, and no sale occurred.
- I3 PASS: the hold was cleared by the cancel.
- I4 PASS: the held seat was released by the cancel.
- I5 PASS: every change has a history row. Reason text of success transitions is not defined (G1).
- I6 PASS: the client got a mapped error code, not success. The code 20999 is ambiguous (G4).
- I7 PASS: every write is a separate transaction.
- I8 PASS: no call was repeated.
- I9 PASS: no debit occurred. The 400 20999 answer is a failure answer.
- I10 PASS: the row reached the terminal deletion.

### Plan gaps
- G1: reason text of success transitions is not defined. Assumed descriptive reasons.
- G3: the core code for a card not owned by the user is not defined. Assumed C_CARD, a definite rejection.
- G4: definite rejection with a code outside the mapped set is answered 20999, the same code as the unknown outcome.
- G5: the transactionId in the 20999 answer for a definite rejection is not defined. Assumed included.

### Verdict
DEFECT (gaps only). All invariants pass, but gaps G1, G3, G4 and G5 exist.

---

## S4 Seat already sold
### Steps
Preset (G9): partner E2/S1 is SOLD to tx-old with R-old, with `T1` HOLD and `T2` CONFIRM for tx-old from before T0.

1. **T0**, client to main-api to ticket-api: `POST /reservation` (user 3000, E2/S1, C0003). Rule §4 step 1. Token valid.
2. **T0**, ticket-api to partner: `GET /getEvent/E2`. E2 is not started. S1 has `reserved` = true because it is SOLD. Rule §4 step 1 gives 20010. The mapping is answered as HTTP 400 (G2).
3. **T0**, ticket-api: answers the client at once. The flow stops before step 2, so no lock, no reservation and no transaction id is created. Rule §4 step 1.

The partner's HOLD rule for a sold seat (`HOLD_REJECTED`, 90010) is not reached, because the pre-check catches the sold seat first.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no rows | no rows |
| ticket-api RESERVATION_HISTORY | no rows | no rows added |
| ticket-api RESERVATION_LOCK | none | none (never taken) |
| partner TICKET E2/S1 | SOLD to tx-old | SOLD to tx-old (unchanged) |
| partner TICKET_HISTORY | tx-old rows (G9) | unchanged |
| core-api PAYMENT | no rows for tx-3 | no rows added |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0003 3000 | C0003 3000 (unchanged) |

### Client answers
- Step 2 and 3: HTTP 400, errorCode 20010. No transactionId, because no transaction id was generated (G5).

### Final state
Nothing changed. E2/S1 stays SOLD to tx-old. User 3000 was not charged and has no reservation.

### Invariants
- I1 PASS: the seat is sold only to tx-old, and no second sale happens.
- I2 PASS: no debit occurred.
- I3 PASS: no hold was created.
- I4 PASS: no payment failure occurred.
- I5 PASS: no change was made, so no history row is required.
- I6 PASS: the client got a mapped error code, not success.
- I7 PASS: no transaction was opened.
- I8 PASS: no call was repeated.
- I9 PASS: no debit occurred.
- I10 PASS: no reservation exists in a non-terminal status.

### Plan gaps
- G2: HTTP status of the pre-check 20010 is not defined. Assumed 400.
- G9: the S4 preset conflicts with the initial state. The history of tx-old is not in the plan. Assumed as stated in G9.

### Verdict
DEFECT (gaps only). All invariants pass, but gaps G2 and G9 exist.

---

## S5 Two buyers, same seat, same moment
### Steps
1. **T0**, client A (user 2000, C0002) to ticket-api: `POST /reservation` (E2/S1). Rule §4 step 1. Pre-check passes (S1 FREE).
2. **T0**, client B (user 3000, C0003) to ticket-api: `POST /reservation` (E2/S1). Rule §4 step 1. Pre-check passes, because both pre-checks see the seat free.
3. **T0**, ticket-api (A): insert `RESERVATION_LOCK` (2000, E2). Rule §4 step 2. Taken.
4. **T0**, ticket-api (B): insert `RESERVATION_LOCK` (3000, E2). Rule §4 step 2. Taken (unique per user and event).
5. **T0**, ticket-api (A): insert `RESERVATION` tx-5a `PENDING`, writes `H1`. Rule §4 step 3. Committed (G7).
6. **T0 + 5 ms**, ticket-api (B): insert `RESERVATION` tx-5b `PENDING`. Rule §4 step 3. `UQ_EVENT_SEAT` violation. The insert is rolled back, so no row and no history row. Releases `RESERVATION_LOCK` (3000, E2). Answers 400 20010.
7. **T0 + ε**, ticket-api (A) to partner: hold (tx-5a). Rule §3.1. Partner sets `HOLD_TX_ID` = tx-5a, expiry T0 + 30 min, writes `T1` HOLD. Answer 200 HELD. Step 4 of §4.
8. **T0 + ε**, ticket-api (A): PENDING to HELD, writes `H2`.
9. **T0 + ε**, ticket-api (A) to core-api: `POST /pay` (tx-5a, user 2000, C0002, 2000 HUF). Core debits 2000, balance 0, stores `P1` PAID, releases the lock. Answer 200. Rule §3.2 and §4 step 5.
10. **T0 + ε**, ticket-api (A): HELD to PAID, writes `H3`.
11. **T0 + ε**, ticket-api (A) to partner: confirm (tx-5a). Rule §3.1. Sells the seat: `SOLD_TX_ID` = tx-5a, `RESERVATION_ID` = R5a, writes `T2` CONFIRM. Answer 200 SOLD.
12. **T0 + ε**, ticket-api (A): PAID to CONFIRMED, writes `H4`, stores `PARTNER_RESERVATION_ID` = R5a. Answers the client 200 success.
13. **T0 + ε**, ticket-api (A) and (B): releases both locks, as no other row remains. Rule §4 step 9. Lock (2000, E2) released at this point.
14. **T0 + 1 min to T0 + 60 min**, reconciler and expiry job: tx-5a CONFIRMED is skipped (G6). The seat is SOLD, so the expiry job skips it. No change.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no rows | row tx-5a: E2, S1, user 2000, C0002, 2000 HUF, CONFIRMED, PARTNER_RESERVATION_ID R5a. No row for tx-5b. |
| ticket-api RESERVATION_HISTORY | no rows | added H1 null to PENDING; H2 PENDING to HELD; H3 HELD to PAID; H4 PAID to CONFIRMED (all tx-5a). No row for tx-5b. |
| ticket-api RESERVATION_LOCK | none | none (locks of A and B taken and released) |
| partner TICKET E2/S1 | FREE | SOLD: SOLD_TX_ID tx-5a, RESERVATION_ID R5a, hold cleared |
| partner TICKET_HISTORY | no rows | added T1 HOLD (tx-5a); T2 CONFIRM (tx-5a). No row for tx-5b. |
| core-api PAYMENT | no rows | added P1: tx-5a, PAID, user 2000, C0002, 2000 HUF. No row for tx-5b. |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000; C0003 3000 | C0002 0; C0003 3000 (unchanged) |

### Client answers
- Client A, step 12: HTTP 200, success. transactionId body not defined (G5).
- Client B, step 6: HTTP 400, errorCode 20010. transactionId not defined (G5).

### Final state
The seat E2/S1 is SOLD to tx-5a with R5a. A is CONFIRMED and charged 2000 HUF. B has no reservation and no charge. No lock is left.

### Invariants
- I1 PASS: the seat is sold to tx-5a only.
- I2 PASS: 2000 HUF is debited for tx-5a, and it ends in the sale to tx-5a. B is not debited.
- I3 PASS: the hold was cleared by the sale.
- I4 PASS: no definite payment failure occurred.
- I5 PASS: every change has a history row. Reason text of success transitions is not defined (G1). B's rolled-back insert changed nothing, so no row is needed.
- I6 PASS: A got success for CONFIRMED. B got a mapped error code.
- I7 PASS: every write is a separate short transaction.
- I8 PASS: no call was repeated.
- I9 PASS: B got a failure answer and was not debited.
- I10 PASS: tx-5a is terminal.

### Plan gaps
- G1: reason text of success transitions is not defined. Assumed descriptive reasons.
- G5: the transactionId in success and failure answers is not defined.
- G7: the simulation assumes the first insert commits within 5 ms. Isolation is not stated.

### Verdict
DEFECT (gaps only). All invariants pass, but gaps G1, G5 and G7 exist.

---

## S6 Payment answer lost, payment done
### Steps
1. **T0**, client to main-api to ticket-api: `POST /reservation` (user 2000, E2/S1, C0002). Rule §4 step 1. Token valid, pre-check passes.
2. **T0**, ticket-api: insert `RESERVATION_LOCK` (2000, E2). Rule §4 step 2.
3. **T0**, ticket-api: insert `RESERVATION` tx-6 `PENDING`, writes `H1`. Rule §4 step 3.
4. **T0**, ticket-api to partner: hold (tx-6). Rule §3.1. Partner sets `HOLD_TX_ID` = tx-6, expiry T0 + 30 min, writes `T1` HOLD. Answer 200 HELD.
5. **T0**, ticket-api: PENDING to HELD, writes `H2`. Rule §4 step 4.
6. **T0**, ticket-api to core-api: `POST /pay` (tx-6, user 2000, C0002, 2000 HUF). Core takes the lock, token valid, card owned, balance 2000. Debits to 0, stores `P1` PAID, releases the lock. Core sends 200, but the answer is lost. Rule §3.2 and §4 step 5.
7. **T0 + 30 s**, ticket-api: read timeout on `/pay`. Classified as unknown (§3.3). Rule §4 step 5 unknown: the row stays HELD, no history row is written.
8. **T0 + 30 s**, ticket-api: releases `RESERVATION_LOCK`, answers the client 400 20999 with transactionId tx-6. Rule §4 step 5 unknown and step 9.
9. **T0 + 1 to T0 + 3 min**, reconciler: the row is HELD, `UPDATED_AT` is about T0, so the age is below 3 min. Skipped. Rule §5 and §4 "RECONCILER_MIN_AGE". Partner expiry job: the hold expires at T0 + 30 min, so it is not selected.
10. **T0 + 4 min**, reconciler: the row is older than 3 min. `ATTEMPTS` becomes 1. Calls `GET /pay/tx-6`, which returns PAID. Conditional update HELD to PAID, writes `H3` (reason: reconciler found payment PAID). Rule §5 HELD row, "PAID to step 6".
11. **T0 + 4 min**, reconciler to partner: confirm (tx-6). Rule §3.1 confirm, §4 step 6. `HOLD_TX_ID` = tx-6, so the seat is sold: `SOLD_TX_ID` = tx-6, `RESERVATION_ID` = R6, writes `T2` CONFIRM. Answer 200 SOLD.
12. **T0 + 4 min**, reconciler: PAID to CONFIRMED, stores `PARTNER_RESERVATION_ID` = R6, writes `H4`. No client answer (§5).
13. **T0 + 5 to T0 + 60 min**, partner expiry job: the ticket is SOLD, so it is skipped. Reconciler: the row is CONFIRMED and is skipped (G6). No change.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION | no row | row tx-6: E2, S1, user 2000, C0002, 2000 HUF, CONFIRMED, PARTNER_RESERVATION_ID R6, ATTEMPTS 1 |
| ticket-api RESERVATION_HISTORY | no rows | added H1 null to PENDING; H2 PENDING to HELD; H3 HELD to PAID (reconciler found payment PAID); H4 PAID to CONFIRMED (reconciler, partner sold seat) |
| ticket-api RESERVATION_LOCK | none | none (taken at step 2, released at step 8) |
| partner TICKET E2/S1 | FREE | SOLD: SOLD_TX_ID tx-6, RESERVATION_ID R6, hold cleared |
| partner TICKET_HISTORY | no rows | added T1 HOLD (tx-6); T2 CONFIRM (tx-6) |
| core-api PAYMENT | no rows | added P1: tx-6, PAID, user 2000, C0002, 2000 HUF |
| core-api PAYMENT_LOCK | none | none |
| card balances | C0002 2000 | C0002 0 |

### Client answers
- Step 8: HTTP 400, errorCode 20999, transactionId tx-6, at T0 + 30 s. The client is never told the reservation succeeded.

### Final state
The reservation is CONFIRMED at T0 + 4 min. The seat E2/S1 is SOLD to tx-6 with R6, and the client was charged once. The client was told 20999 at T0 + 30 s, so the client's answer and the final state disagree. A retry by the client gets 20010 from the pre-check, because the seat is SOLD (G8).

### Invariants
- I1 PASS: the seat is sold once, to tx-6.
- I2 PASS: 2000 HUF is debited for tx-6, and the debit ends in the sale to tx-6 at T0 + 4 min.
- I3 PASS: the hold was never expired. It was cleared by the sale at T0 + 4 min, before its T0 + 30 min expiry.
- I4 PASS: no definite payment failure occurred.
- I5 PASS: every change has a history row. Reason text of success transitions is not defined (G1).
- I6 PASS: the client got a mapped error code 20999, not success. This satisfies the literal rule, but the client's outcome differs from the final state (G8).
- I7 PASS: the remote calls at steps 6, 10 and 11 run outside any transaction.
- I8 PASS: the reconciler used `GET /pay` and not a second `POST /pay`. The partner confirm is keyed by tx-6. No second debit occurred.
- I9 PASS: no definite failure answer was given, so the rule does not apply.
- I10 PASS: the row reached CONFIRMED at T0 + 4 min.

### Plan gaps
- G1: reason text of success transitions is not defined. Assumed descriptive reasons.
- G5: the transactionId in the 20999 answer is taken as included, per the step 5 unknown branch.
- G8: the plan has no outcome channel after 20999. The client is told a failure for a sale that succeeds later, and a retry gets 20010.

### Verdict
DEFECT (gaps only). All invariants pass, but gaps G1, G5 and G8 exist.

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S1 Happy path | DEFECT (gaps only) | none | 3 |
| S2 Insufficient funds | DEFECT (gaps only) | none | 2 |
| S3 Card of another user | DEFECT (gaps only) | none | 4 |
| S4 Seat already sold | DEFECT (gaps only) | none | 2 |
| S5 Two buyers, same seat, same moment | DEFECT (gaps only) | none | 3 |
| S6 Payment answer lost, payment done | DEFECT (gaps only) | none | 3 |
