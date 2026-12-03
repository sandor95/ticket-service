# Validation round 7-h: plan 7.2 diagrams and scenario S29

Scope: the seven Mermaid diagrams of [plan.md](../plan.md) section 10 (10.1 to 10.5, with 10.4 holding three diagrams) and the three Mermaid diagrams of [ADR-0009](../../adr/0009-reserve-a-seat-with-hold-pay-confirm.md), checked against plan sections 1 to 6 and 9; scenario S29 of [scenarios.md](../scenarios.md) simulated strictly by plan sections 1 to 7.

## Diagrams

### plan 10.1 Components and contracts

consistent. Syntax checked by eye: valid node shapes, quoted edge labels, no unquoted semicolons.

### plan 10.2 One client request (section 4)

consistent. Checked: 7 `alt` blocks, 7 `end`; every branch that answers the client ends at its block boundary; the 90011 branch, the refund branch and the unknown branches follow steps 5 to 8 and section 3.3; the answer follows the cancel and refund steps (section 5.1 rule "answer after steps 7 and 8"). No semicolon or other breaking character in a Note.

### plan 10.3 Reconciler round (section 5)

1. The status changes `paid` (HELD to PAID), `c1` (PENDING to CANCELLING), `c2` (HELD to CANCELLING), `c3` (payment voided, HELD to CANCELLING) and `rp` (CONFIRM rejected, PAID to REFUND_PENDING) are drawn without a `RECONCILIATION` journal entry. Only the three terminal outcomes `done1` to `done3` are connected to `j`, yet the node label says "for every status change" and section 5 says "every outcome it reaches (a status change) also writes a `RECONCILIATION` journal entry" (violates section 5, the RECONCILIATION rule).
2. Syntax: unquoted `;` inside the node labels of line 402 (`pick[... oldest first; stop taking rows after 8 min]`) and line 403 (`att[ATTEMPTS plus 1; from the 20th attempt ...]`). A semicolon ends the statement in Mermaid flowchart text; quote the labels (not a plan-content contradiction, but the diagram does not render as written).

### plan 10.4a ticket RESERVATION states (section 3.4, section 4)

consistent. Every transition of section 3.4 that changes status is drawn; `FAILED`, `CANCELLED` and `REFUNDED` end at `[*]` as the row is deleted. No forbidden transition drawn (no HELD to FAILED, no PAID to CANCELLING).

### plan 10.4b partner TICKET states (section 3.1)

consistent. HELD to FREE by owner cancel and by the expiry job after `HOLD_EXPIRES_AT`; HELD to SOLD by the owner; FREE to SOLD only when the event has not started.

### plan 10.4c core-api PAYMENT and PAYMENT_LOCK states (section 3.2, section 2.1)

consistent. Lock release after success and business rejection, lock expiry to NO_ROW, void from NO_ROW, and the terminal statuses match sections 2.1 and 3.2. The diagram does not draw the retake of an expired lock by a repeated `/pay` (NO_ROW to LOCK); this is an omission of an unshown step, not a contradiction, so it is not listed.

### plan 10.5 Delivery slices (section 9)

1. Syntax: unquoted `;` inside the node labels of line 491 (`s2[2 partner: hold, ...; reserve stays]`) and line 493 (`s4[4 partner: remove reserve; Pitest at the end]`). Quote the labels.

### ADR-0009 Flow (sequence diagram)

consistent. Identical line by line to plan 10.2 (diff of the diagram bodies is empty). Same findings: none.

### ADR-0009 ticket reservation states

consistent. `CANCELLING --> CANCELLED` omits "nothing to release" (simplification, allowed). No forbidden transition.

### ADR-0009 partner seat states

consistent. `HELD --> FREE: expiry job` omits "after HOLD_EXPIRES_AT" (simplification, allowed; the job rule of plan section 3.1 applies). Labels with parentheses and commas are valid.

## S29 Inconsistent data at cancel

Assumptions where scenarios.md is silent (stated, not invented as facts): `ATTEMPTS` of the row is 0 before T0; `HOLD_TX_ID`, `HOLD_EXPIRES_AT` on partner `S1` are null (a confirm clears the hold); no `RESERVATION_LOCK` for (user 1000, E2) (released by the original request, step 9); the rounds run at the full minutes after T0, the first at T0 + 1 min (T0 itself would change only the timestamps, not the outcome). The row's reason "payment rejected 10101" is read from its `-> CANCELLING` history row (section 3.4).

### Steps

- T0: no service acts. Row: `CANCELLING`, `tx-1000`, `UPDATED_AT = T0 - 5 min`. Core: `PAYMENT` `tx-1000` `REJECTED` (10101), card C0001 balance 1000 HUF. Partner: `S1` `SOLD` (`SOLD_CALLER = TICKET-API`, `SOLD_TX_ID = tx-1000`, `RESERVATION_ID` set).
- T0 + 1 min (round 1, one pod, job lock taken): the row is picked (age 6 min > 3 min, section 5). `ATTEMPTS` 0 to 1, `UPDATED_AT = T0 + 1` (section 1). Status `CANCELLING` goes to step 7: `POST /cancel/event/E2/seat/S1` with `x-api-name = TICKET-API`, `x-transaction-id = tx-1000`, body reason `payment rejected 10101`. Partner: lock the row; `HOLD_TX_ID` null, so skip; `SOLD_TX_ID = tx-1000` gives 409 90011 (section 3.1). Ticket-api: `ERROR` journal entry (inconsistent data), row stays `CANCELLING`, no history row, no status change. No refund, no core call (section 5, CANCELLING row).
- T0 + 2 min: no round (the job runs every full minute, but the row is not older than 3 min).
- T0 + 4 min: not picked (age exactly 3 min is not "older than" 3 min, section 7).
- T0 + 5 min (round 2): picked (age 4 min). `ATTEMPTS` 2, `UPDATED_AT = T0 + 5`. Same cancel, same 409 90011, same `ERROR` entry.
- T0 + 9 min (round 3) and T0 + 13 min (round 4): same as round 2; `ATTEMPTS` 3 and 4.
- T0 + 15 min: end of the S29 timeline. Cadence from here: one round every 4 min. Over the 60-minute window of the scenario header, 15 rounds run (T0 + 1 to T0 + 57); the 20th attempt (the `RECONCILER_ALERT_ATTEMPTS` threshold, section 1) would fall at T0 + 77 min, so the alert `ERROR` is not reached in that window if `ATTEMPTS` starts at 0 (assumption).

### State changes

- Ticket RESERVATION `tx-1000`: stays `CANCELLING` for the whole run; `ATTEMPTS` 1, 2, 3, 4 at T0+1, +5, +9, +13; `UPDATED_AT` and `VERSION` change with each write.
- Ticket RESERVATION_HISTORY: no new rows (no status change).
- Ticket RESERVATION_LOCK: none.
- Partner TICKET `S1`: unchanged (`SOLD` to `tx-1000`); no TICKET_HISTORY row (409 changes nothing); the expiry job does not select it (`SOLD_TX_ID` not null).
- Core PAYMENT `tx-1000`: unchanged `REJECTED`; core PAYMENT_LOCK: none. Card C0001 balance: 1000 HUF (no debit, no refund).
- Journal: 4 `ERROR` entries by T0+15 (409 90011, one per round); 0 `RECONCILIATION` entries (no status change).
- Client: no answer (the reconciler never answers a client). The original request already answered by its own step 5/7 path.

### Invariants

Section 6 states that the invariants assume data changed only by the services; S29's `SOLD` state is a manual change. So each verdict below is given for the services' behavior, and the S29 state is shown where it breaks an invariant.

- I1 (one sale per seat): holds. One sale, to `tx-1000` only.
- I2 (debit ends in a sale or a refund): holds vacuously. No debit happened (`REJECTED`), balance unchanged.
- I3 (hold cleared after expiry): not applicable. No hold; the seat is sold.
- I4 (seat held or sold for a definitely failed payment is released): violated by the manual state (`S1` sold for a rejected payment, not released). Section 6 excludes it; reported by one `ERROR` per round. The services never create this state.
- I5 (history row for every status or partner ticket change): holds for the services (no change made). The manual sale has no TICKET_HISTORY row; manual, excluded by section 6.
- I6 (success only for CONFIRMED): holds. No client answer in this window.
- I7 (no DB transaction spans a remote call): holds. The cancel call is made outside any transaction; the `ATTEMPTS` write is a separate short transaction.
- I8 (repeat never sells or debits twice): holds. Repeated cancels only answer 90011; no sale, no debit.
- I9 (after a definite failure, no debit, or refund): holds. `tx-1000` was never debited.
- I10 (no non-terminal row forever while all services reachable): violated for S29 (`CANCELLING` until an operator acts). Excluded by the section 6 carve-out; the invariant text does not repeat the carve-out (see plan gaps).
- I11 (payment lock released after rejection): holds. The `REJECTED` payment released its lock; no PAYMENT_LOCK row.
- I12 (one writer per round, no stale VERSION): holds. One pod; each round writes a new VERSION.

### Plan gaps

1. Cancel precedence (section 3.1): cancel checks `HOLD_TX_ID = tx` before `SOLD_TX_ID = tx`, while confirm checks `SOLD_TX_ID` first and section 2.2 derives `SOLD` from `SOLD_TX_ID`. If a manual change leaves both columns set, cancel answers 200 `FREE`; the reconciler then writes `CANCELLING -> CANCELLED` and deletes the row while the partner still shows the seat sold, so no ticket-api row and no ERROR entry remain. The rule should check `SOLD_TX_ID` first (major, reachable only by manual data).
2. Blocked buyer without a bound (section 4 step 3, section 3.5): while `tx-1000` stays `CANCELLING`, the same user's repeated request for E2/S1 gets 409 20012 "the earlier attempt is being released; the client may retry later", and every other user gets 400 20010. The text promises a release that never comes and gives no bound or status for this case (major, user-facing).
3. Classification (section 3.3): the partner cancel row lists "anything else that is not 2xx" as unknown, which covers 409 90011, while step 7 treats 409 90011 as a separate case ("409 90011 is handled in step 7"). The behavior is the same, the table should exclude 90011 (minor).
4. Invariant wording (section 6): I4 and I10 are written without the S29 carve-out; section 6 carries it only in general terms (minor).
5. Scenario input (not a plan rule): S29 does not give `ATTEMPTS`, the partner `HOLD_*` columns, the history rows, or the first round time; the simulation assumes them as above. The S29 end time (T0 + 15 min) differs from the 60-minute rule in the scenarios header; both were covered.

### Verdict

DEFECT. The plan does what section 6 prescribes for S29: no money moves, no service changes the sold seat, one `ERROR` entry per round, no client answer. Plan gaps 1 and 2 are real defects; 3 and 4 are wording defects. I4 and I10 fail for this manual state by design of section 6, not by a service defect.

## Summary

| Item | Verdict | Findings |
|---|---|---|
| plan 10.1 components | CORRECT | 0 |
| plan 10.2 one client request | CORRECT | 0 |
| plan 10.3 reconciler round | DEFECT | 2 (1 contradiction of section 5, 1 syntax) |
| plan 10.4a ticket states | CORRECT | 0 |
| plan 10.4b partner states | CORRECT | 0 |
| plan 10.4c core states | CORRECT | 0 |
| plan 10.5 delivery slices | DEFECT | 1 (syntax) |
| ADR-0009 flow | CORRECT | 0 |
| ADR-0009 ticket states | CORRECT | 0 |
| ADR-0009 partner states | CORRECT | 0 |
| S29 inconsistent data at cancel | DEFECT | 4 plan gaps (2 major, 2 minor) |
