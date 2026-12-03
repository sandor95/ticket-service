# 0009. Reserve a seat with hold, pay, confirm

- Status: accepted (product owner, 2026-12-03)
- Date: 2026-12-02
- Door: one-way (partner and core-api contracts, ticket-api and partner data model)

## Context

FEAT-01 in `TODO.md`. `ReservationServiceImpl.reserve` in ticket-api runs, inside one `REQUIRES_NEW` database transaction:

1. insert a `RESERVATION_LOCK` row (one running purchase per user and event);
2. `POST /reserve/event/{eventId}/seat/{seatCode}` at the partner, which commits the seat with a random reservation id;
3. `POST /pay` at core-api, which commits the debit;
4. insert the `RESERVATION` row (status `RESERVED`);
5. delete the lock.

Failure modes, observed or derived from the code:

| Failure | Effect today |
|---|---|
| Payment rejected (10100, 10101, 10102, ...) | the seat stays reserved at the partner for good; every later attempt answers 20010 (smoke test of 2026-12-02) |
| Payment times out or core answers 5xx | the outcome is unknown; the seat stays reserved, the money may be debited |
| Step 4 fails (database error, `UQ_EVENT_SEAT`) | money debited and seat taken, no ticket record; the caller gets 500 |
| Partner times out after it committed | orphan reservation; its id is not stored anywhere |
| ticket-api crashes between steps | any of the above, with nothing that resumes the work |
| A retry with the same transaction id | core rejects it on its unique key instead of answering the first result; the partner books again (no idempotency key) |

The database transaction of steps 1-5 is held open during two remote calls; the partner call alone may take up to 30 s (read timeout, T-09). Nothing records what happened to a seat and why.

## Decision (proposed)

A merge of two options discussed on 2026-12-02: a time-limited hold at the partner (a crash never loses a seat for good) and an immediate cancel when the payment definitely failed (the seat is free again at once). Decisions of the product owner on the open points are marked (PO). The complete, validated rules are in [specs/feat-01-reservation/plan.md](../feat-01-reservation/plan.md) (version 5.1; 21 scenarios simulated, see its `validation/` folder); this ADR keeps the decisions and their reasons. The detailed diagrams are in section 10 of the plan.

### Flow

```mermaid
sequenceDiagram
  autonumber
  participant M as main-api
  participant T as ticket-api
  participant C as core-api
  participant P as partner
  M->>T: POST /reservation
  T->>C: token check
  T->>P: getEvents, getEvent (pre-check)
  Note over T: a failed check answers 401, 400 or 503 and ends the request
  T->>T: take RESERVATION_LOCK (user, event)
  alt lock held by another request
    T-->>M: 409 20012
  else lock taken
    T->>T: insert RESERVATION PENDING (txId)
    alt seat key exists
      T->>T: release own lock
      T-->>M: answer by the existing row (step 3)
    else inserted
      T->>P: hold (txId)
      alt rejected 90001, 90002, 90010 or 90090
        T->>T: delete row, history FAILED, release own lock
        T-->>M: 400 with 20001, 20002, 20010 or 20011 and txId
      else unknown
        T->>T: row stays PENDING, release own lock
        T-->>M: 503 20404 with txId (the reconciler releases the hold)
      else held
        T->>T: PENDING to HELD
        T->>C: pay (txId)
        alt definite rejection (section 3.3)
          T->>T: HELD to CANCELLING
          T->>P: cancel (txId, reason)
          alt freed or nothing to cancel
            T->>T: delete row, history CANCELLED
          else 90011 (inconsistent data)
            T->>T: ERROR journal entry, row stays CANCELLING
          else unknown
            T->>T: row stays CANCELLING for the reconciler
          end
          T->>T: release own lock
          T-->>M: 401, 400 or 409 with the payment code (step 5) and txId
        else unknown
          T->>T: row stays HELD, release own lock
          T-->>M: 202 20999 with txId (the reconciler settles)
        else paid
          T->>T: HELD to PAID
          T->>P: confirm (txId)
          alt sold
            T->>T: PAID to CONFIRMED, release own lock
            T-->>M: 200 success with txId
          else rejected 90010 or 90090
            T->>T: PAID to REFUND_PENDING
            T->>C: refund (txId)
            alt refunded
              T->>T: delete row, history REFUNDED
            else 409
              T->>T: ERROR journal entry, row stays REFUND_PENDING
            else unknown
              T->>T: row stays REFUND_PENDING for the reconciler
            end
            T->>T: release own lock
            T-->>M: 400 20010 or 20011 with txId
          else unknown
            T->>T: row stays PAID, release own lock
            T-->>M: 202 20999 with txId (the reconciler settles)
          end
        end
      end
    end
  end
  Note over M: no answer from ticket-api: main-api answers 202 20999 without txId
```

### States

ticket-api reservation (`FAILED`, `CANCELLED` and `REFUNDED` exist only in the history; the row is deleted):

```mermaid
stateDiagram-v2
  [*] --> PENDING
  PENDING --> HELD: hold ok
  PENDING --> FAILED: hold rejected
  PENDING --> CANCELLING: hold outcome unknown (reconciler)
  HELD --> PAID: payment ok or found paid
  HELD --> CANCELLING: payment rejected or voided
  PAID --> CONFIRMED: confirm ok
  PAID --> REFUND_PENDING: confirm rejected
  CANCELLING --> CANCELLED: seat released
  REFUND_PENDING --> REFUNDED: payment refunded
  CONFIRMED --> [*]
  CANCELLED --> [*]
  REFUNDED --> [*]
  FAILED --> [*]
```

partner seat (ticket):

```mermaid
stateDiagram-v2
  [*] --> FREE
  FREE --> HELD: hold(txId)
  HELD --> SOLD: confirm(txId) by the owner
  HELD --> FREE: cancel(txId) by the owner
  HELD --> FREE: expiry job
  FREE --> SOLD: confirm(txId), event not started
  SOLD --> [*]
```

### Rules

1. **Durable state in ticket-api.** Before any remote call, ticket-api inserts the `RESERVATION` row with status `PENDING` in its own short transaction; each transition is its own transaction and no database transaction spans a remote call. `UQ_EVENT_SEAT` keeps two purchases of one seat apart inside ticket-api.
2. **Idempotency key.** The transaction id travels with every remote call. A repeated hold, confirm or cancel with the same transaction id at the partner, and a repeated `/pay` or refund at core-api, answer the first result.
3. **Hold.** The partner holds the seat for **30 minutes** (PO) and stores the transaction id and the expiry on the ticket. An expiry job at the partner frees expired holds every minute (PO: job-based expiry rather than a time-based check; a hold counts until the job clears it).
4. **Confirm.** Turns the hold of that transaction id into a sale; a hold belongs to the caller and the transaction id together, so no other reseller can confirm or cancel it. When the hold has expired but the seat is still free and not held by anyone else, the confirm succeeds (PO), unless the event has started meanwhile; a seat sold or held for another transaction rejects it.
5. **Cancel.** Frees the seat only when it is held for that transaction id; answers success when there is nothing to free.
6. **Payment status, void and refund at core-api.** Every `/pay` outcome is stored; `GET /pay/{transactionId}` answers it (`NOT_FOUND` when none). When the reconciler finds no payment, it voids the transaction id first, so a late `/pay` request cannot debit afterwards. Refund credits the amount back once per transaction id. ticket-api never cancels a seat without a definite payment answer.
7. **Client answer on an unknown outcome.** HTTP 202 with 20999 and the transaction id (PO: 20999; 202 separates it from a definite failure). main-api answers the same when it gets no answer from ticket-api. The client learns the outcome by repeating the request: a purchase of the same user for the same seat answers by its state (confirmed 200, pending 202). No status endpoint for now (PO).
8. **Reconciler.** A scheduled job in ticket-api resumes rows that stay in a non-terminal status longer than a configured age (3 minutes) and removes stale purchase locks: it asks core-api for the payment status and confirms, cancels or refunds. It decides well before the 30-minute hold expires. It runs on every instance; a cluster-wide job lock lets one instance run a round at a time (ADR-0011), because the services will run in several pods (PO, 2026-12-03).
9. **Seat log (PO).** Every transition is appended, in the same transaction as the transition, to a log table: ticket-api `RESERVATION_HISTORY` (transaction id, event, seat, previous and new status, reason such as the error code or "hold expired", time) and partner `TICKET_HISTORY` (ticket, transaction id, action hold / confirm / cancel / expire, reason, time). The log is append-only. A reservation that ends in `CANCELLED`, `FAILED` or `REFUNDED` leaves the `RESERVATION` table, so the seat can be sold again; its history stays.

The central journal (RabbitMQ to `JOURNAL`) keeps its role: it is sent after the fact and may lose a message, so it does not replace the transactional log.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| A. Pay first, then reserve; refund when the partner rejects | business rejections of the payment need no compensation | money moves twice; the seat can be taken between check and reservation, so refunds are routine |
| B. Reserve, then pay; cancel the seat on a failed payment | one small partner endpoint; no refund | a crash between the steps can still lose a seat for good |
| C. Hold with expiry, pay, confirm | a crash never loses a seat | a seat stays blocked until the hold expires after a rejected payment |
| **B + C** (proposed) | no seat lost for good; a rejected payment frees the seat at once; refunds only when the seat was sold to someone else after expiry | the most new endpoints and jobs of all options |
| D. Only a reconciler on today's flow | smallest change | without idempotency keys and a status query the reconciler cannot decide safely |

## Consequences

- Partner contract: hold (replaces today's reserve), confirm, cancel, all with the transaction id; a `TICKET` hold state with expiry; `TICKET_HISTORY`; an expiry job.
- core-api contract: idempotent `/pay`, `GET /pay/{transactionId}`, refund; a refunded state of `PAYMENT`.
- ticket-api: reservation statuses, partner reservation id and transaction id on the row, `RESERVATION_HISTORY`, the reconciler; the reservation no longer runs in one long transaction.
- main-api: unchanged, except 20999 with the transaction id instead of 500 for an unknown payment outcome.
- The generated clients are regenerated from the updated `swagger.json` files; every new endpoint gets contract tests.
- Operations: the hold length, the reconciler interval and age threshold are configuration; rows that stay unresolved need an alert or a journal entry.
- Rollback: the schema changes are additive; ticket-api can switch back to today's flow while the new endpoints stay unused.

## Verification

- Unit tests for every transition, the confirm-after-expiry rule and the reconciler decisions.
- Contract tests for hold, confirm, cancel, payment status and refund, including repeated calls with the same transaction id.
- Testcontainers ITs: a rejected payment frees the seat and a second buyer gets it (the smoke-test scenario of 2026-12-02); a payment timeout followed by the reconciler ends in `CONFIRMED` or `CANCELLED`; an expired hold is freed by the partner job; every transition leaves a history row with its reason.
