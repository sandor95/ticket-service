# FEAT-01 validation round 7-f: S25, S26, S27, S28

Design: [plan.md](../plan.md) version 7 (sections 1 to 7 are the rules; section 10 checked against the text). Scenarios: [scenarios.md](../scenarios.md).

## Common assumptions

- T0 is a full minute, so the reconciler and the expiry job run at T0+1, T0+2, ... (plan section 7).
- Local steps and successful calls take zero time; the 10 s connect timeout applies to an unreachable partner or core-api (section 7).
- Reconciler picks: UPDATED_AT is set when the row is picked (ATTEMPTS increment, section 5), and a round that changes no status writes no journal entry.
- A RECONCILIATION journal entry is written for every status change made by the reconciler (section 5: "every outcome it reaches (a status change)"), so a round that moves a row twice writes two entries.
- ShedLock: a lock is free at `lock_until` (its `lockAtMostFor` has elapsed); lockAtLeastFor 30 s is shorter than the 1 min interval, so it does not skip a round.
- Single instance of each service unless the scenario names pods.
- Partner TICKET_HISTORY `CALLER` is the `x-api-name` of the call; `TRANSACTION_ID` is the `x-transaction-id`.

## Section 10 check

Checked: 10.1 (components), 10.2 (request flow), 10.3 (reconciler), 10.4 (states of ticket-api, partner, core-api), 10.5 (slices). No contradiction with the text found. The diagrams omit detail (reconciler budget, the 409 branches of `/pay/void`, the event-start rule for `FREE` confirm) but do not contradict the rules.

---

## S25 Expiry job on two pods, the lock holder dies

### Steps
1. T0, main-api to ticket-api: user 2000 requests E2/S1 with C0002. Transaction `tx25`. Token check at core-api OK; pre-check at partner gives price 2000 HUF, currency HUF, E2 not started. (section 4 step 1) Result: continue.
2. T0, ticket-api: takes RESERVATION_LOCK (2000, E2) for tx25. (step 2) Result: taken.
3. T0, ticket-api: inserts RESERVATION PENDING, history `null -> PENDING` "request accepted". (step 3)
4. T0, ticket-api to partner: hold (TICKET-API, tx25). Partner: S1 FREE, not started; sets HOLD, `HOLD_EXPIRES_AT = T0+30 min`; TICKET_HISTORY `HOLD` "held until T0+30min". Answer 200 HELD. Ticket-api: `PENDING -> HELD` "seat held until T0+30min". (section 3.1, step 4)
5. T0, ticket-api to core-api: `/pay` 2000. Core-api takes PAYMENT_LOCK (C0002, 2000, tx25), debits C0002 2000 -> 0 with one conditional update, stores PAYMENT PAID, deletes the lock. Answer 200. Ticket-api: `HELD -> PAID` "payment accepted". (section 3.2, step 5, I11)
6. T0, ticket-api to partner: confirm (TICKET-API, tx25). Partner unreachable: connect timeout after 10 s, unknown outcome. Row stays PAID. (section 3.3, step 6)
7. T0+10 s: ticket-api answers 202 20999 with tx25. Releases RESERVATION_LOCK (2000, E2). (step 6 unknown, step 9)
8. T0+1 to T0+3 min: reconciler rounds take no row (UPDATED_AT = T0, age not strictly over 3 min at T0+3).
9. T0+4 min: reconciler picks the row; ATTEMPTS = 1, UPDATED_AT = T0+4. PAID -> confirm: partner unreachable, unknown. No status change, no journal entry.
10. T0+8, +12, +16, +20, +24, +28, +32, +36 min: same round, each picks the row (age 4 min), ATTEMPTS = 2..9, confirm unreachable (partner outage T0 to T0+40 excludes T0+40). Each round is a single increment write and a failed call.
11. T0+30 min, partner expiry job: pod A takes the job lock (lock until T0+35) and dies before clearing anything. S1 stays HELD by (TICKET-API, tx25), `HOLD_EXPIRES_AT` T0+30 (section 2.2: a hold counts until the job clears it).
12. T0+31 to T0+34 min: pod B's rounds find the lock held and skip. (section 1, section 7 of ShedLock)
13. T0+35 min: pod B takes the job lock. Expiry: S1 has SOLD null and `HOLD_EXPIRES_AT <= NOW` -> clears the hold: S1 FREE; TICKET_HISTORY `EXPIRE` "hold expired at T0+30min", CALLER `EXPIRY_JOB`, tx25. Lock held until T0+35:30 (lockAtLeastFor). Later expiry rounds find nothing to clear.
14. T0+40 min: reconciler picks the row (age 4 min; the previous pick at T0+36); ATTEMPTS = 10, UPDATED_AT = T0+40. Confirm (TICKET-API, tx25): partner reachable at exactly T0+40 (section 7, outage excludes the end). S1 FREE, event not started -> sell: SOLD_CALLER TICKET-API, SOLD_TX_ID tx25, RESERVATION_ID R25 (generated), hold columns cleared; TICKET_HISTORY `CONFIRM` "sold from free seat". Answer 200 SOLD R25. (section 3.1, section 3.4)
15. T0+40 min, reconciler: PAID -> CONFIRMED "sale confirmed R25". Writes RESERVATION_HISTORY row and one RECONCILIATION journal entry. Row stays (terminal CONFIRMED, keeps the seat key).
16. T0+40 to T0+60 min: no further reconciler or expiry work for this row. Scenario window ends at T0+60.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION (tx25) | none | CONFIRMED, ATTEMPTS 10, UPDATED_AT T0+40, PARTNER_RESERVATION_ID R25 |
| RESERVATION_HISTORY (added) | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> CONFIRMED` "sale confirmed R25" (T0+40) |
| RESERVATION_LOCK (2000, E2) | none | taken at T0, released at T0+10 s; none at end |
| partner TICKET E2/S1 | FREE | HELD by (TICKET-API, tx25) until T0+30 -> still HELD after T0+30 (no clear) -> FREE at T0+35 -> SOLD at T0+40 (SOLD_CALLER TICKET-API, SOLD_TX_ID tx25, RESERVATION_ID R25; hold cleared) |
| TICKET_HISTORY (added) | none | 3 rows: `HOLD` "held until T0+30min" (T0, TICKET-API); `EXPIRE` "hold expired at T0+30min" (T0+35, EXPIRY_JOB); `CONFIRM` "sold from free seat" (T0+40, TICKET-API) |
| core PAYMENT (tx25) | none | PAID, C0002, 2000 HUF, USER 2000 |
| PAYMENT_LOCK (C0002, 2000, tx25) | none | taken T0, deleted T0; none at end |
| card C0002 balance | 2000 | 0 (no change after the debit) |
| job locks | none | reconciler: rounds T0+4 ... T0+40, each lock held to max(work, 30 s); expiry job: pod A T0+30 (until T0+35, died), pod B T0+35 (until T0+35:30); all free at end |
| journal RECONCILIATION | none | 1 entry: PAID -> CONFIRMED (T0+40) |
| journal ERROR | none | none (ATTEMPTS 10 < 20) |

### Client answers
- T0+10 s, main-api to client: HTTP 202, errorCode 20999, transactionId tx25, body `{success: false, errorCode: 20999, transactionId: tx25}`. No repeat in this scenario.
- Partner answers to ticket-api (not client answers, for the record): confirm T0 and T0+4 ... T0+36: unreachable; T0+40: 200 SOLD R25.

### Final state
Seat E2/S1 is sold to (TICKET-API, tx25) as R25 at T0+40 after the hold was cleared by pod B at T0+35. Payment of 2000 HUF is PAID and matches the sale. Reservation is CONFIRMED. The client has only the 202 and never learns the outcome in this scenario. The pod A death delayed the clear by 5 min (lockAtMostFor), within the I3 bound.

### Invariants
- I1 PASS: the seat has one sale (tx25 at T0+40); no other sale or hold.
- I2 PASS: debit of 2000 for tx25 ends in the sale of E2/S1 to tx25.
- I3 PASS: hold expired at T0+30, cleared at T0+35; the bound is 1 min + 5 min (lockAtMostFor) = T0+36.
- I4 PASS: no definite payment failure; the seat was not held for a failed payment.
- I5 PASS: every status change has a RESERVATION_HISTORY row with a section 3.4 reason; every partner change (HOLD, EXPIRE, CONFIRM) has a TICKET_HISTORY row with its reason.
- I6 PASS: the only client answer is 202 20999 with tx25 (pending); success is not given before CONFIRMED.
- I7 PASS: each DB transaction is local; the calls to partner and core-api run between transactions.
- I8 PASS: no repeated call with the same tx id; the reconciler's confirm repeats are unknown outcomes that did not sell or debit.
- I9 PASS: no definite failure answer; no debit without sale.
- I10 PASS: the row is CONFIRMED at T0+40 (terminal); RESERVATION_LOCK released at T0+10 s.
- I11 PASS: PAYMENT_LOCK released after the successful debit at T0.
- I12 PASS: at most one job round at a time (pod B skipped T0+31 to T0+34 while pod A held the lock); the ticket-api row was moved by one writer at a time.

### Plan gaps
none

### Verdict
CORRECT

---

## S26 Event starts while the partner is down

### Steps
1. T0, client to ticket-api: user 2000 requests E4/S1 with C0002. Transaction `tx26`. Token OK; pre-check: E4 not started at T0 (start T0+20 min); price 2000 HUF. (section 4 step 1, section 3.1 started rule not applicable yet)
2. T0: RESERVATION_LOCK (2000, E4) taken for tx26. (step 2)
3. T0: RESERVATION PENDING; history `null -> PENDING` "request accepted". (step 3)
4. T0: hold (TICKET-API, tx26) on E4/S1: FREE, not started -> HELD, `HOLD_EXPIRES_AT = T0+30`; TICKET_HISTORY `HOLD` "held until T0+30min". Answer 200 HELD; ticket-api `PENDING -> HELD` "seat held until T0+30min". (step 4)
5. T0: core `/pay` 2000: lock C0002/user 2000/tx26; debit C0002 2000 -> 0; PAYMENT PAID; lock deleted; answer 200. Ticket-api `HELD -> PAID` "payment accepted". (step 5)
6. T0: confirm (TICKET-API, tx26): partner unreachable, connect timeout 10 s, unknown. Row stays PAID. (step 6 unknown)
7. T0+10 s: 202 20999 with tx26 to the client; RESERVATION_LOCK (2000, E4) released. (step 6, step 9)
8. T0+20 min: E4 starts (partner clock). No row action; the hold is still HELD.
9. T0+1 to T0+3 min: reconciler takes no row (age not over 3 min).
10. T0+4, +8, ..., +36 min: reconciler picks the row (ATTEMPTS 1..9, UPDATED_AT set at pick); confirm unreachable each time (outage excludes T0+40). No status change, no journal.
11. T0+30 min, partner expiry job (single instance, reachable): takes the job lock; S1 E4 hold has `HOLD_EXPIRES_AT <= NOW`, SOLD null -> cleared: S1 FREE; TICKET_HISTORY `EXPIRE` "hold expired at T0+30min", CALLER EXPIRY_JOB, tx26.
12. T0+40 min, reconciler pick (ATTEMPTS 10, UPDATED_AT T0+40). Confirm (TICKET-API, tx26): partner reachable at exactly T0+40. S1 is FREE (no hold of tx26 any more) and E4 started at T0+20 -> 422 90090; TICKET_HISTORY `CONFIRM_REJECTED` "event started" (TICKET-API, tx26). Ticket-api `PAID -> REFUND_PENDING` "confirm rejected 90090"; RECONCILIATION entry. (section 3.1, section 4 step 6, section 5)
13. T0+40 min, reconciler step 8: core `/pay/tx26/refund`: PAID -> REFUNDED with one credit update C0002 0 -> 2000 and PAYMENT row locked; answer 200 REFUNDED. Ticket-api row deleted; history `REFUND_PENDING -> REFUNDED` "payment refunded"; RECONCILIATION entry. (step 8)
14. T0+40 to T0+60 min: nothing left. Scenario window ends at T0+60.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION (tx26) | none | created T0 (PENDING), deleted T0+40 (REFUNDED) |
| RESERVATION_HISTORY (added) | none | 5 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0); `PAID -> REFUND_PENDING` "confirm rejected 90090" (T0+40); `REFUND_PENDING -> REFUNDED` "payment refunded" (T0+40) |
| RESERVATION_LOCK (2000, E4) | none | taken T0, released T0+10 s |
| partner TICKET E4/S1 | FREE | HELD by (TICKET-API, tx26), HOLD_EXPIRES_AT T0+30 -> FREE at T0+30 (expiry) -> stays FREE (rejected confirm) |
| TICKET_HISTORY (added) | none | 3 rows: `HOLD` "held until T0+30min" (T0, TICKET-API); `EXPIRE` "hold expired at T0+30min" (T0+30, EXPIRY_JOB); `CONFIRM_REJECTED` "event started" (T0+40, TICKET-API) |
| core PAYMENT (tx26) | none | PAID at T0, REFUNDED at T0+40 |
| PAYMENT_LOCK (C0002, 2000, tx26) | none | taken and deleted at T0 |
| card C0002 balance | 2000 | 0 (T0) -> 2000 (T0+40) |
| job locks | none | reconciler rounds T0+4 ... T0+40; partner expiry job lock T0+30 (until T0+35:30 with lockAtLeastFor); all free at end |
| journal RECONCILIATION | none | 2 entries: `PAID -> REFUND_PENDING` (T0+40), `REFUND_PENDING -> REFUNDED` (T0+40) |
| journal ERROR | none | none |

### Client answers
- T0+10 s: HTTP 202, errorCode 20999, transactionId tx26, body `{success: false, errorCode: 20999, transactionId: tx26}`. No repeat in this scenario, so the client never receives the refund as an answer.
- Partner answers (to ticket-api, for the record): confirm at T0 unreachable; T0+40: 422 `{success: false, errorCode: 90090}`; refund 200 REFUNDED (core-api, to ticket-api).

### Final state
The purchase is refunded: the seat E4/S1 is FREE, the 2000 HUF is back on C0002, no sale exists, and the ticket-api row is deleted with its final history row. The client only saw 202 at T0+10 s.

Observation (not a gap, the rules state it explicitly): the buyer's hold was valid when the event started (T0+20), but the expiry job cleared it at T0+30, before the confirm at T0+40. The rule "an own hold is confirmed also after the event started (the buyer was accepted before)" then no longer applies, so the buyer is refunded. This follows from sections 2.2 and 3.1 as written. Whether a buyer accepted before the start should keep the seat when the partner is down for more than 30 min is a business decision the plan does not record.

### Invariants
- I1 PASS: no sale of E4/S1.
- I2 PASS: the 2000 debited for tx26 ends in a refund.
- I3 PASS: hold expired at T0+30 and cleared at T0+30 (within one interval).
- I4 PASS: payment did not fail; the seat is FREE at the end, no held seat remains.
- I5 PASS: all status changes and partner changes have history rows with section 3.4 reasons.
- I6 PASS: the client got only 202 20999 (pending); no success was given.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: no repeated call with the same tx id.
- I9 PASS: no definite failure answer to the client; the debit is refunded anyway.
- I10 PASS: the row reaches a final history row at T0+40; the RESERVATION_LOCK is released at T0+10 s.
- I11 PASS: the payment lock is released after the successful payment at T0.
- I12 PASS: single job and single writer per step.

### Plan gaps
none

### Verdict
CORRECT

---

## S27 Another reseller uses the same transaction id

### Steps
1. T0, client to ticket-api: user 2000 requests E2/S1 with C0002. Transaction `tx27`. Token OK; pre-check OK (price 2000 HUF). (section 4 step 1)
2. T0: RESERVATION_LOCK (2000, E2) for tx27; RESERVATION PENDING, history `null -> PENDING`. (steps 2, 3)
3. T0: hold (TICKET-API, tx27) on E2/S1: FREE -> HELD, `HOLD_EXPIRES_AT = T0+30`; TICKET_HISTORY `HOLD`. Answer 200 HELD; ticket-api `PENDING -> HELD`. (step 4)
4. T0: core `/pay` starts (takes 5 s): PAYMENT_LOCK (C0002, 2000, tx27) taken; lock TTL 60 s is longer than the 5 s payment. (section 3.2, section 1)
5. T0+1 s: OTHER-RESELLER `POST /cancel` on E2/S1 with `x-transaction-id = tx27`, body with reason. Partner: row locked; HOLD_TX_ID equals tx27 but HOLD_CALLER is TICKET-API, not OTHER-RESELLER. "= tx" needs the same caller and the same tx id (section 2.2), so this is not the owner's hold. Rule "otherwise": nothing to do, no history row. Answer 200 NOTHING_TO_CANCEL. Hold unchanged.
6. T0+1 s: OTHER-RESELLER `POST /confirm` on E2/S1 with tx27. Partner: not sold; not "= tx" (other caller); the seat is held by another (caller, tx) pair -> 90010; TICKET_HISTORY `CONFIRM_REJECTED` "seat held by another transaction" (CALLER OTHER-RESELLER, tx27). Answer 422 90010. Hold unchanged.
7. T0+5 s: core `/pay` succeeds: debit C0002 2000 -> 0; PAYMENT PAID; lock deleted; answer 200. Ticket-api `HELD -> PAID` "payment accepted". (step 5)
8. T0+5 s: confirm (TICKET-API, tx27): HOLD_CALLER and HOLD_TX_ID match the caller and tx27; hold not past expiry (T0+5 < T0+30) -> sell: SOLD_CALLER TICKET-API, SOLD_TX_ID tx27, RESERVATION_ID R27, hold cleared; TICKET_HISTORY `CONFIRM` "sold". Answer 200 SOLD R27. Ticket-api `PAID -> CONFIRMED` "sale confirmed R27". (step 6)
9. T0+5 s: ticket-api answers 200 success to the client; releases RESERVATION_LOCK (2000, E2). (step 9)
10. Reconciler: no row is non-terminal; nothing to do. Window ends T0+60.

### State changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION (tx27) | none | PENDING -> HELD -> PAID -> CONFIRMED (T0+5), kept (seat key) |
| RESERVATION_HISTORY (added) | none | 4 rows: `null -> PENDING` "request accepted" (T0); `PENDING -> HELD` "seat held until T0+30min" (T0); `HELD -> PAID` "payment accepted" (T0+5); `PAID -> CONFIRMED` "sale confirmed R27" (T0+5) |
| RESERVATION_LOCK (2000, E2) | none | taken T0, released T0+5 s |
| partner TICKET E2/S1 | FREE | HELD by (TICKET-API, tx27) T0 -> unchanged by OTHER-RESELLER calls -> SOLD (SOLD_CALLER TICKET-API, SOLD_TX_ID tx27, RESERVATION_ID R27) at T0+5 |
| TICKET_HISTORY (added) | none | 3 rows: `HOLD` "held until T0+30min" (T0, TICKET-API, tx27); `CONFIRM_REJECTED` "seat held by another transaction" (T0+1 s, OTHER-RESELLER, tx27); `CONFIRM` "sold" (T0+5, TICKET-API, tx27). OTHER-RESELLER's cancel writes no row. |
| core PAYMENT (tx27) | none | PAID, C0002, 2000 HUF |
| PAYMENT_LOCK (C0002, 2000, tx27) | none | taken T0, deleted T0+5 s |
| card C0002 balance | 2000 | 0 |
| job locks | none | not involved |
| journal RECONCILIATION / ERROR | none | none (request-level outcome, no reconciler status change) |

### Client answers
- T0+5 s, to the client of user 2000: HTTP 200, body `{success: true, transactionId: tx27, eventName: <E2 title>, seatCode: S1, startTime: <E2 start>, endTime: <E2 end>}`.
- OTHER-RESELLER (partner answers, client of the partner; the body carries no transactionId, tx27 is in the request header):
  - T0+1 s, `POST /cancel`: HTTP 200, `{status: NOTHING_TO_CANCEL}`.
  - T0+1 s, `POST /confirm`: HTTP 422, `{success: false, errorCode: 90010}`.

### Final state
E2/S1 is sold to (TICKET-API, tx27) as R27. OTHER-RESELLER's cancel and confirm with the same transaction id changed nothing except one CONFIRM_REJECTED history row. The payment of 2000 HUF is PAID and matches the sale. Reservation is CONFIRMED.

### Invariants
- I1 PASS: one sale (tx27 by TICKET-API); the other caller's confirm was rejected.
- I2 PASS: the debit for tx27 ends in the sale of E2/S1 to tx27.
- I3 PASS: no expiry; hold was consumed by the sale before its expiry.
- I4 PASS: payment did not fail.
- I5 PASS: every change has its history row (HOLD, CONFIRM_REJECTED, CONFIRM; RESERVATION_HISTORY rows); the non-changing cancel writes no row, as section 3.1 states.
- I6 PASS: client success only for CONFIRMED.
- I7 PASS: no transaction spans a remote call.
- I8 PASS: the foreign call with the same tx id neither sold nor debited twice.
- I9 PASS: no definite failure answer to the client.
- I10 PASS: CONFIRMED at T0+5; lock released.
- I11 PASS: payment lock released after the success at T0+5 s.
- I12 PASS: no concurrent writers on the same version; the partner row is serialized by FOR UPDATE.

### Plan gaps
none

### Verdict
CORRECT

---

## S28 Refund and payment of the same card at the same moment

Shared timeline (both orders): user 3000, card C0003 (balance 3000). Tx-a is the E2/S1 purchase; tx-b is the E3/S1 purchase; tx-other is OTHER-RESELLER's purchase of E2/S1.

### Steps (common part, T0 to T0+40 before the race)
1. T0: tx-a request (E2/S1, C0003): token OK; pre-check OK (2000 HUF); RESERVATION_LOCK (3000, E2); RESERVATION PENDING; hold (TICKET-API, tx-a) -> HELD until T0+30. Answer 200 HELD. (section 4 steps 1-4)
2. T0: `/pay` 2000: PAYMENT_LOCK (C0003, 3000, tx-a); debit C0003 3000 -> 1000; PAYMENT PAID; lock deleted; 200. Ticket-api `HELD -> PAID`. (step 5)
3. T0: confirm (TICKET-API, tx-a): partner unreachable, connect timeout, unknown. Row stays PAID. (step 6)
4. T0+10 s: 202 20999 with tx-a; RESERVATION_LOCK (3000, E2) released. (step 6 unknown, step 9)
5. T0+4 ... T0+36 min: reconciler picks tx-a's row at each 4-min step (ATTEMPTS 1..9); confirm unreachable each time.
6. T0+30 min, partner expiry job: tx-a's hold has `HOLD_EXPIRES_AT <= NOW`, SOLD null -> cleared: S1 E2 FREE; TICKET_HISTORY `EXPIRE` "hold expired at T0+30min", EXPIRY_JOB, tx-a.
7. T0+35 min: OTHER-RESELLER `POST /hold` E2/S1 tx-other: FREE -> HELD (OTHER-RESELLER, tx-other), HOLD_EXPIRES_AT T0+65; TICKET_HISTORY `HOLD` "held until T0+65min". Answer 200 `{status: HELD, holdExpiresAt: T0+65}`.
8. T0+35 min: OTHER-RESELLER `POST /confirm` E2/S1 tx-other: own hold, not past expiry -> sell: SOLD (OTHER-RESELLER, tx-other), RESERVATION_ID R-other; TICKET_HISTORY `CONFIRM` "sold". Answer 200 `{status: SOLD, reservationId: R-other}`.
9. T0+40 min, reconciler pick of tx-a (ATTEMPTS 10). Confirm (TICKET-API, tx-a): partner reachable at exactly T0+40; S1 SOLD_TX_ID = tx-other, not tx-a -> 422 90010; TICKET_HISTORY `CONFIRM_REJECTED` "seat sold to another transaction" (TICKET-API, tx-a). Reconciler `PAID -> REFUND_PENDING` "confirm rejected 90010"; RECONCILIATION entry. (section 3.1, section 4 step 6, section 5)
10. T0+40 min, reconciler step 8: core refund of tx-a: PAYMENT PAID -> REFUNDED with one credit update C0003 +2000, PAYMENT row locked; does not take PAYMENT_LOCK; 200 REFUNDED. Ticket-api row of tx-a deleted; `REFUND_PENDING -> REFUNDED` "payment refunded"; RECONCILIATION entry.
11. T0+40 min: the request for tx-b (E3/S1, user 3000, C0003) starts at T0+40 with local steps at zero time: token OK (valid until T0+90); pre-check: E3 not started, price 2000 HUF; RESERVATION_LOCK (3000, E3); RESERVATION PENDING; hold (TICKET-API, tx-b) on E3/S1: FREE -> HELD until T0+70; TICKET_HISTORY `HOLD`. Answer (internal) 200 HELD; ticket-api `PENDING -> HELD`. Then tx-b's `/pay` reaches core-api at T0+40, the same moment as step 10.

### Order A: refund first

12. T0+40 min: core-api commits the refund of tx-a first (C0003 1000 -> 3000).
13. T0+40 min: tx-b `/pay` 2000: PAYMENT_LOCK (C0003, 3000, tx-b) taken (no lock held: tx-a's lock was deleted at T0); balance 3000 >= 2000 -> conditional debit -> 1000; PAYMENT PAID; lock deleted; answer 200. (section 3.2, section 3.2 debit rule)
14. T0+40 min: ticket-api `HELD -> PAID` "payment accepted". Confirm (TICKET-API, tx-b): own hold, not past expiry -> sell: SOLD (TICKET-API, tx-b), RESERVATION_ID R-b; TICKET_HISTORY `CONFIRM` "sold". Answer 200 SOLD. Ticket-api `PAID -> CONFIRMED` "sale confirmed R-b".
15. T0+40 min: ticket-api answers 200 success to the tx-b client; releases RESERVATION_LOCK (3000, E3).

Order A state changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION tx-a | PAID (T0) | deleted at T0+40 (REFUNDED) |
| ticket-api RESERVATION tx-b | none | CONFIRMED at T0+40 |
| RESERVATION_HISTORY (added) | none | tx-a: `null -> PENDING`, `PENDING -> HELD`, `HELD -> PAID` (T0), `PAID -> REFUND_PENDING` "confirm rejected 90010" and `REFUND_PENDING -> REFUNDED` "payment refunded" (T0+40); tx-b: `null -> PENDING` "request accepted", `PENDING -> HELD` "seat held until T0+70min", `HELD -> PAID` "payment accepted", `PAID -> CONFIRMED` "sale confirmed R-b" (T0+40) |
| RESERVATION_LOCK | (3000, E2) T0 -> released T0+10 s; (3000, E3) none | (3000, E3) taken and released at T0+40 |
| partner TICKET E2/S1 | HELD (tx-a) T0; FREE T0+30; HELD (OTHER-RESELLER, tx-other) T0+35; SOLD (tx-other) T0+35 | unchanged: SOLD to (OTHER-RESELLER, tx-other), R-other |
| partner TICKET E3/S1 | FREE | HELD (TICKET-API, tx-b) at T0+40 -> SOLD (TICKET-API, tx-b), RESERVATION_ID R-b |
| TICKET_HISTORY (added) | none | E2/S1: `HOLD` (T0, tx-a), `EXPIRE` (T0+30, tx-a, EXPIRY_JOB), `HOLD` (T0+35, tx-other), `CONFIRM` "sold" (T0+35, tx-other), `CONFIRM_REJECTED` "seat sold to another transaction" (T0+40, tx-a). E3/S1: `HOLD` "held until T0+70min" (T0+40, tx-b), `CONFIRM` "sold" (T0+40, tx-b) |
| core PAYMENT | tx-a PAID | tx-a REFUNDED; tx-b PAID (2000, C0003) |
| PAYMENT_LOCK | (C0003, 3000, tx-a) deleted at T0 | (C0003, 3000, tx-b) taken and deleted at T0+40 |
| card C0003 balance | 3000 -> 1000 (T0) | 1000 (T0+40 refund) -> 3000 -> 1000 (tx-b debit) |
| job locks | none | reconciler round T0+40; partner expiry job: T0+30 |
| journal RECONCILIATION | none | 2 entries for tx-a: `PAID -> REFUND_PENDING`, `REFUND_PENDING -> REFUNDED` (both T0+40) |
| journal ERROR | none | none |

### Order B: payment first

12'. T0+40 min: tx-b's `/pay` reaches core-api before the refund commits: PAYMENT_LOCK (C0003, 3000, tx-b) taken; balance 1000 < 2000 -> business rejection 10101; PAYMENT tx-b REJECTED, ERROR_CODE 10101; lock deleted; answer 400 10101. No debit.
13'. T0+40 min: ticket-api `HELD -> CANCELLING` "payment rejected 10101". Partner cancel (TICKET-API, tx-b): HOLD_TX_ID matches caller and tx-b -> clear hold; TICKET_HISTORY `CANCEL` "payment rejected 10101". Answer 200 FREE. Ticket-api deletes the row, `CANCELLING -> CANCELLED` "seat released". Releases RESERVATION_LOCK (3000, E3). Answer 400 10101 to the tx-b client (steps 7 run first, section 4).
14'. T0+40 min: core-api commits the refund of tx-a (C0003 1000 -> 3000), as in step 10. The reconciler's confirm of tx-a (step 9) and refund (step 10) run in the same round, so they are sequenced around the tx-b payment; the outcome is the same.

Order B state changes
| Store | Before | After |
|---|---|---|
| ticket-api RESERVATION tx-a | PAID (T0) | deleted at T0+40 (REFUNDED) |
| ticket-api RESERVATION tx-b | none | created T0+40 (PENDING), deleted T0+40 (CANCELLED) |
| RESERVATION_HISTORY (added) | none | tx-a: same rows as order A. tx-b: `null -> PENDING` "request accepted", `PENDING -> HELD` "seat held until T0+70min", `HELD -> CANCELLING` "payment rejected 10101", `CANCELLING -> CANCELLED` "seat released" (all T0+40) |
| RESERVATION_LOCK | (3000, E3) none | taken and released at T0+40 |
| partner TICKET E2/S1 | same as order A | same as order A |
| partner TICKET E3/S1 | FREE | HELD (TICKET-API, tx-b) at T0+40 -> FREE after cancel (T0+40) |
| TICKET_HISTORY (added) | none | E2/S1: as order A. E3/S1: `HOLD` "held until T0+70min" (T0+40, tx-b), `CANCEL` "payment rejected 10101" (T0+40, tx-b) |
| core PAYMENT | tx-a PAID | tx-a REFUNDED; tx-b REJECTED (10101), no debit |
| PAYMENT_LOCK | (C0003, 3000, tx-a) deleted at T0 | (C0003, 3000, tx-b) taken and deleted at T0+40 |
| card C0003 balance | 3000 -> 1000 (T0) | 1000 (tx-b rejected) -> 3000 (tx-a refund) |
| job locks | none | reconciler round T0+40; partner expiry job T0+30 |
| journal RECONCILIATION | none | 2 entries for tx-a (as order A) |
| journal ERROR | none | none |

### Client answers (both orders)
- tx-a client, T0+10 s: HTTP 202, errorCode 20999, transactionId tx-a. No later answer; the refund is silent.
- tx-b client, order A, T0+40: HTTP 200, `{success: true, transactionId: tx-b, eventName: <E3 title>, seatCode: S1, startTime, endTime}`.
- tx-b client, order B, T0+40: HTTP 400, `{success: false, errorCode: 10101, transactionId: tx-b}`.
- OTHER-RESELLER (partner): T0+35 `POST /hold` 200 `{status: HELD, holdExpiresAt: T0+65}`; `POST /confirm` 200 `{status: SOLD, reservationId: R-other}`.

### Final state
Order A: tx-a is refunded, tx-b is paid and sold (CONFIRMED) and the card holds 1000 HUF. Order B: tx-b is rejected for insufficient funds and released; tx-a is refunded, so the card holds 3000 HUF. In both orders the card balance reflects every update (no lost update) and E2/S1 is sold to OTHER-RESELLER.

### Invariants (both orders)
- I1 PASS: E2/S1 is sold once (tx-other); E3/S1 is sold at most once (tx-b in order A, none in order B).
- I2 PASS: order A: debit of tx-a is refunded; debit of tx-b ends in the sale of E3/S1. Order B: tx-a debit is refunded; tx-b never debited.
- I3 PASS: tx-a's hold cleared at T0+30 (expiry); tx-b's hold cleared at T0+40 (cancel) or sold.
- I4 PASS: order B: tx-b's hold is released after its definite payment rejection at T0+40.
- I5 PASS: every status change and partner change has a history row with a section 3.4 reason.
- I6 PASS: tx-b's client gets 200 only when CONFIRMED (order A) and 400 10101 for the definite rejection (order B); tx-a gets 202.
- I7 PASS: each DB transaction is local; the refund and the payment each run their own transaction.
- I8 PASS: no repeated call with the same tx id.
- I9 PASS: order B: tx-b got a definite failure and was never debited; tx-a's money is refunded.
- I10 PASS: all rows are terminal at T0+40; all RESERVATION_LOCKs released.
- I11 PASS: PAYMENT_LOCK for tx-a released at T0; for tx-b released after success (A) or rejection (B) at T0+40; the refund does not take a lock.
- I12 PASS: the card balance is changed only by single conditional updates (debit) and one credit update (refund); no lost update in either order.

### Plan gaps
none

### Verdict
CORRECT (order A) and CORRECT (order B)

---

## Summary

| Scenario | Verdict | Failed invariants | Gaps count |
|---|---|---|---|
| S25 Expiry job on two pods, lock holder dies | CORRECT | none | 0 |
| S26 Event starts while the partner is down | CORRECT | none | 0 |
| S27 Another reseller uses the same transaction id | CORRECT | none | 0 |
| S28 Refund and payment of the same card at the same moment (order A and order B) | CORRECT (both orders) | none | 0 |
