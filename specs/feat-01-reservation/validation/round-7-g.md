# FEAT-01 validation round 7-g: diagrams and S29

Basis: [plan.md](../plan.md) version 7.1, [scenarios.md](../scenarios.md), and [ADR-0009](../../adr/0009-reserve-a-seat-with-hold-pay-confirm.md) (its three Mermaid diagrams). Section references "§" are plan.md sections. Mermaid syntax was checked by eye, not by rendering.

## Diagrams

### 10.1 Components and contracts

Consistent.

Syntax: valid (stadium, hexagon, cylinder and dotted-edge forms; no reserved words, no `;`).

Nit, not a contradiction: the table name `BANK_CARD` appears only in this diagram; the plan never names it.

### 10.2 One client request (§4)

Syntax: `alt`/`opt` blocks are balanced (every `alt` and `opt` has its `end`); labels are valid; no `;` or `#` in text.

Contradictions and omissions:

1. **Hold `alt` has no stop.** The `else rejected` and `else unknown` branches are followed by the same `T->>C: pay` line as the `held` branch, so the diagram shows a pay after a rejected or unknown hold. The "request ends" text does not stop the flow. Violates §4 step 4 and step 9. (Use a nested `alt` or `break`.)
2. **Lock `opt` and seat-key `opt` have no stop.** After `409 20012` and after "answer by the existing row", the diagram continues to the insert and the hold. Violates §4 steps 2 and 3.
3. **Pay `alt` has no stop (most serious).** The `definite rejection` and `unknown` branches fall through to `T->>P: confirm`, so the diagram sells a seat after a rejected or unknown payment. Violates §4 step 5 and I9.
4. **Pay definite-rejection answer is too broad.** "400, 401 or 409 with the payment code" implies any code is returned. §4 step 5 returns 400 with 10100, 10101, 10102; 401 with 10050, 10051; 409 with 10110; and 400 with 20999 for everything else (for example 10103, 10104, 10105, 10107). §3.5 allows 409 only with 20012 or 10110.
5. **Hold-unknown answer omits transactionId.** `503 20404` is drawn without `transactionId`, but the `PENDING` row exists at that point. §3.5 says the answer carries `transactionId` when the row exists.
6. **Seat-key answer is not mapped.** "answer by the existing row" omits the §4 step 3 mapping: same user `CONFIRMED` 200; `HELD` or `PAID` 202 20999; `PENDING` or `CANCELLING` 409 20012; `REFUND_PENDING` 400 20010; another user 400 20010 without `transactionId`.
7. **Refund 409 has no ERROR entry.** The refund branch "other" omits the `ERROR` journal entry that §3.3 requires for a core refund 409. (10.3 shows it.)
8. **Stored data and reasons omitted.** `HOLD_EXPIRES_AT` on hold, the pre-check price and currency on insert, `PARTNER_RESERVATION_ID` on confirm, and the §3.4 history reasons. Minor.
9. **main-api no-answer case not drawn.** The 202 from main-api when ticket-api gives no answer (§3.5) is missing. Minor.
10. **Text ambiguity (plan §3.5).** The rule "transactionId when a RESERVATION row exists" is unclear for the hold rejection, where the row is deleted in the same step. The diagram cannot settle it either.

### 10.3 Reconciler round (§5)

Syntax: valid flowchart (diamond, stadium, chained labelled edges). Nothing breaks.

Contradictions and omissions:

1. **No RECONCILIATION journal entry.** §5 requires one for every status change the reconciler makes. The diagram has only ERROR entries.
2. **Round budget missing.** `RECONCILER_ROUND_BUDGET` (8 min: no new rows after it, §1 and §5) is not drawn. The pick box should show it, because it is what keeps a round inside `lockAtMostFor`.
3. **Void answers outside 200 and 409 are undefined.** The `void` node has no "unknown" exit. The plan (§5) does not define other void answers either (plan gap; the diagram cannot show a rule the plan lacks).

Reasons of the status changes (§3.4), such as `payment rejected <code>`, are also not drawn. Minor.

### 10.4 States (§2.3, §2.2, §3.2)

Syntax: valid (`state "..." as ID` and `[*]` forms).

Ticket-api `RESERVATION`: consistent with §2.3 and §3.4.

Partner `TICKET`: consistent with §2.2 and §3.1.

Core-api `PAYMENT` and `PAYMENT_LOCK`:

1. **Expired-lock takeover omitted.** §3.2 lets a `pay` replace an expired lock of the same card and user, or of the same transaction. The diagram has no such edge (it only shows `LOCK --> NO_ROW` on expiry).
2. **`PAID --> [*]` reads as terminal.** A `PAID` payment is refunded later (`PAID --> REFUNDED`). Drawing `PAID` as an end state is misleading, though not a contradiction of a rule.

### 10.5 Delivery slices (§9)

Syntax: valid.

1. **Pitest placed after the documentation change.** The diagram chains `s4 --> docs[docs and Postman, Pitest]`. §9 says the documentation follows as a separate change after slice 4, and "Pitest runs once at the end of slice 4". Contradiction.
2. **Slice contents abbreviated.** Slice 2 omits `TICKET_HISTORY`, ShedLock and `reserved` for held seats. Slice 3 omits `RESERVATION_HISTORY`, the owner-based purchase lock, the `RECONCILIATION` journal type and the client timeouts. The diagram also omits the "expand and contract" rule and the contract effect per slice. Omission.

### ADR-0009 flow diagram (lines 36-80)

Syntax: the `alt`/`else`/`end` blocks are balanced. **Line 78 has a `;` in a `Note`** (`GET /pay/{txId}; NOT_FOUND -> void; then ...`). Mermaid treats `;` as a statement separator in sequence diagrams, so this will most likely fail to parse. Rewrite it without `;`.

Contradictions and omissions:

1. **Hold rejection has no stop.** After the hold `alt` the `pay` line runs for every branch, including the rejected one (the `(stop)` is text only). Violates plan §4 step 4.
2. **Hold rejection keeps the row.** The diagram sets `status = FAILED`, but the plan deletes the row in the same transaction (§2.3, §4 step 4).
3. **Hold-unknown branch missing.** The unknown hold outcome (`503 20404`, row stays `PENDING`, plan §4 step 4) is not drawn.
4. **Pay definite-rejection label is wrong.** "rejected 101xx" omits 401 (10050, 10051) and 409 (10110), which are definite rejections (§3.3, §4 step 5). The answer "400 + errorCode" is wrong for them.
5. **Pay unknown label is narrow.** "timeout, 5xx" omits 409 10108 and 10109, an unparsable body and a connection error (§3.3). Minor.
6. **Confirm-rejection label is wrong.** "after the hold expired" misstates §3.1: 90010 means sold or held by another transaction; 90090 means a free seat with the event started.
7. **Confirm-unknown branch missing.** `202 20999`, row stays `PAID` (§4 step 6) is not drawn.
8. **Cancel is unconditional.** The diagram goes to `CANCELLED` always. Plan §4 step 7: 200 deletes the row; 90011 writes `ERROR` and keeps `CANCELLING`; unknown keeps `CANCELLING`.
9. **Refund is unconditional.** The diagram goes to `REFUNDED` always. Plan §4 step 8: only 200 deletes the row; otherwise it stays `REFUND_PENDING` (409 also writes `ERROR`, §3.3).
10. **Syntax.** The `;` on line 78 (see above).
11. **Omitted steps.** Token check, pre-check, `RESERVATION_LOCK` and the main-api 202 for no answer (§3.5, §4 steps 1-2) are not drawn. The ADR points to plan §10 for detail, so this is minor.

### ADR-0009 ticket-api states

Consistent with §2.3 and §3.4. (The ADR's `CANCELLING --> CANCELLED: seat released` omits "nothing to release"; nit.)

### ADR-0009 partner states

1. **Free-seat confirm restricted to "after expiry".** `FREE --> SOLD: confirm(txId) after expiry` narrows the plan. §3.1 says a confirm of a `FREE` seat sells it when the event has not started, whether or not a hold existed before (reason `sold from free seat`, §3.4). Contradiction.

Nit: the owner guard (caller and transaction id) is not visible on `HELD --> SOLD` and `HELD --> FREE`. The event-start guard for `FREE` (90090) is not expressible in the diagram.

## S29 Inconsistent data at cancel

Assumptions (not stated in the scenario): initial `ATTEMPTS = 0`; no `RESERVATION_LOCK` and no `RESERVATION_HISTORY` rows; the first round runs at `T0 + 1 min` (the plan says "every full minute after T0"). If a round also runs at `T0`, the pick times become `T0, T0+4, T0+8, T0+12`, and the count by `T0+15` is still 4. The manual `SOLD` change writes no `TICKET_HISTORY` row.

### Steps

- `T0`: row `tx-1000` `CANCELLING` (`UPDATED_AT = T0-5`); core `PAYMENT` `REJECTED` (10101), no debit, no lock; partner `S1` `SOLD` (`SOLD_TX_ID = tx-1000`, `SOLD_CALLER = TICKET-API`, `HOLD_TX_ID` null).
- `T0+1 min`, round, one instance, lock taken: row age 6 min > 3 min, picked; `ATTEMPTS` 1, `UPDATED_AT = T0+1`. No alert (below 20). Step 7: partner cancel (`TICKET-API`, `tx-1000`, reason `payment rejected 10101`). Partner: `HOLD_TX_ID` is not `tx-1000`, `SOLD_TX_ID = tx-1000`, so 409 90011; no write, no history. ticket-api: `ERROR` journal entry, row stays `CANCELLING`; no status change, so no `RECONCILIATION` entry.
- `T0+2`, `T0+3`: age 1 and 2 min, not picked.
- `T0+4`: age exactly 3 min, not strictly older, not picked.
- `T0+5`: picked, `ATTEMPTS` 2, 409 90011, `ERROR`.
- `T0+8`: age exactly 3 min, not picked. `T0+9`: picked, `ATTEMPTS` 3, 409 90011, `ERROR`.
- `T0+13`: picked, `ATTEMPTS` 4, 409 90011, `ERROR`.
- `T0+14`, `T0+15`: not picked (ages 1 and 2 min). Expiry job every minute: no effect (the expiry job selects `SOLD_TX_ID` null only).
- Core: no call in any round (the cancel path does not call core). No change.
- Client: no request in S29.

### State changes

| Time | ticket-api row | Partner `S1` | Core `PAYMENT` / balance | Journal |
|---|---|---|---|---|
| T0 | `CANCELLING`, `ATTEMPTS` 0 | `SOLD` to `tx-1000` | `REJECTED`, 1000 HUF | none |
| T0+1 | `CANCELLING`, `ATTEMPTS` 1 | unchanged | unchanged | `ERROR` x1 |
| T0+5 | `CANCELLING`, `ATTEMPTS` 2 | unchanged | unchanged | `ERROR` x2 |
| T0+9 | `CANCELLING`, `ATTEMPTS` 3 | unchanged | unchanged | `ERROR` x3 |
| T0+13 | `CANCELLING`, `ATTEMPTS` 4 | unchanged | unchanged | `ERROR` x4 |

No status change, no history row, no money movement, no lock.

### Invariants

| ID | Result | Reason |
|---|---|---|
| I1 | holds | one sale, to `tx-1000` |
| I2 | holds (vacuous) | no debit exists; the invariant does not cover a sale without a debit (plan gap G5) |
| I3 | holds | the expiry job excludes `SOLD` seats |
| I4 | **violated** | the seat of a definitely failed payment is `SOLD`; no rule can free it (the cancel rule 90011 forbids it, and the expiry job skips `SOLD`) |
| I5 | holds for the service; the setup breaks it | the manual change to `SOLD` writes no `TICKET_HISTORY` row |
| I6 | not applicable | no client request |
| I7 | holds | the row update is its own transaction; the cancel call runs outside it |
| I8 | holds | repeated cancels return 409 90011 with no effect |
| I9 | holds | no client answer; no debit |
| I10 | **violated** | `CANCELLING` for 15 min (and, by design, indefinitely) with all services reachable |
| I11 | holds | no `PAYMENT_LOCK` |
| I12 | holds | one instance; rounds sequential; `ATTEMPTS` write does not say whether it uses `VERSION` (gap) |

### Plan gaps

- G1. Step 7 says "leave the row CANCELLING for an operator", but the plan has no operator procedure and no rule that can free a `SOLD` seat. This makes I4 and I10 unfulfillable here (§4 step 7, §3.1, §6).
- G2. The reconciler writes an `ERROR` entry every round (every 4 min) with no end condition; from attempt 20 on it also writes one every round (§5). The alert never stops.
- G3. A round that makes no status change writes no `RECONCILIATION` entry (§5). It is unclear whether the 90011 outcome should be journalled other than by `ERROR`.
- G4. The scenario setup is underdetermined (initial `ATTEMPTS`, history rows, locks, the round at `T0`). The assumptions above are required.
- G5. No invariant states "a sale implies a successful debit for `SOLD_TX_ID`". I2 runs in one direction only, so this state is undetected.
- G6. A client retry is answered 409 20012 ("the client may retry later", §4 step 3) indefinitely; other buyers get 400 20010 for `E2/S1`. The plan does not say that the seat is blocked for good.

### Verdict

DEFECT. The plan produces a stable state with no exit: I4 and I10 are violated, and the operator path that step 7 relies on is not defined in the plan. Fixing this needs a rule (for example a compensating operator action with its own history reason, or a `SOLD`-without-payment alert with a defined resolution).

## Summary

| Item | Verdict | Findings |
|---|---|---|
| 10.1 Components and contracts | CORRECT | 0 |
| 10.2 One client request | DEFECT | 10 (3 missing stops) |
| 10.3 Reconciler round | DEFECT | 3 |
| 10.4 States | DEFECT | 2 (core only) |
| 10.5 Delivery slices | DEFECT | 2 |
| ADR-0009 flow | DEFECT | 11 (1 syntax error) |
| ADR-0009 ticket-api states | CORRECT | 0 |
| ADR-0009 partner states | DEFECT | 1 |
| S29 Inconsistent data at cancel | DEFECT | 2 invariant violations (I4, I10) + 6 plan gaps |
