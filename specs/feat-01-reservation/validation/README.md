# FEAT-01 plan validation

The plan was validated by simulation: haiku models simulated every scenario of [../scenarios.md](../scenarios.md) step by step by [../plan.md](../plan.md) and reported the state changes, the client answers and the invariants I1 to I10. Each report was reviewed, and the plan or the scenarios were corrected until a full round was clean.

| Round | Plan version | Scenarios | Invariant failures | Plan gaps (real) | Main corrections |
|---|---|---|---|---|---|
| 1 | 1 | S1-S18 | 0 | about 25 | lock owner and stale-lock cleanup; 202 for a pending outcome; a repeated request returns the existing outcome; fixed reasons, statuses, codes; one reconciler instance; several partner callers |
| 2 | 2 | S1-S20 | 0 | 4 | price and event data stored on the row; repeated request by status of the existing row; timing conventions |
| 3 | 3 | S1-S21 | 1 (S9, I9) | 4 | main-api answers 202 when it gets no answer from ticket-api; expiry boundary; reason for a confirm of a free seat |
| 4 | 4 | S1-S21 | 0 | 3 | token check operation; durations of failed calls; call count |
| 5 | 5 | S1-S21 | 0 | 0 | none (text clarifications only, version 5.1) |
| 6 | 6 | S1-S25 | 0 | 0 | none; version 6 adds several pods (cluster-wide job locks, ADR-0011), the expiring payment lock and Flyway (ADR-0010); new scenarios S22-S25 cover them |
| 7 | 7 to 7.2 | S1-S29 and the diagrams | 0 | 0 after fixes | review of version 6: reconciler round budget, partner ownership (caller and transaction id), confirm of a free seat after the event started (90090, refund), atomic debit and refund, cancel answered with 90011 reported as inconsistent data; diagrams redrawn and checked against the text (rounds 7-g, 7-h); S29 shows that hand-made inconsistent data is reported, not repaired |

Reports: `round-<n>-<group>.md` in this folder.

Residual risk accepted by the design: a client that gets 202 and never repeats its request does not learn that the purchase ended confirmed or cancelled (decided 2026-12-02: no status endpoint for now).

## Implementation records

Each phase of [../phases.md](../phases.md) is validated against the plan and recorded here; the feature's Definition of Done review is in [dod.md](dod.md).

| Phase | Content | Record |
|---|---|---|
| P0 | Flyway | [impl-P0.md](impl-P0.md) |
| P1 | core-api: payment status, void, refund, expiring payment lock | [impl-P1.md](impl-P1.md) |
| P2 | partner: hold, confirm, cancel, expiry job | [impl-P2.md](impl-P2.md) |
| P3a | ticket-api: reservation status, history, purchase lock owner | [impl-P3a.md](impl-P3a.md) |
| P3b | ticket-api and main-api: request flow and answers | [impl-P3b.md](impl-P3b.md) |
| P3c | ticket-api: reconciler | [impl-P3c.md](impl-P3c.md) |
| P4 | removal of `/reserve`, system scenario suite, Pitest | [impl-P4.md](impl-P4.md) |
| P5 | documentation, Postman collection | [impl-P5.md](impl-P5.md) |
