# FEAT-01 plan: reserve a seat with hold, pay, confirm

Design decisions: [ADR-0009](../adr/0009-reserve-a-seat-with-hold-pay-confirm.md). This plan is precise enough to simulate every scenario in [scenarios.md](scenarios.md) step by step. Version: 7.8 (2026-12-03): review of version 6 (section 8) and diagrams (section 10), validated in round 7; 7.3 to 7.8 record the product owner's decisions of phases P1, P2, P3a, P3b, P3c and P4; validation status in [validation/README.md](validation/README.md); the changes against earlier versions are listed in section 8. Related decisions: [ADR-0010](../adr/0010-database-migrations-with-flyway.md) (schema migrations), [ADR-0011](../adr/0011-cluster-wide-scheduled-jobs-with-shedlock.md) (scheduled jobs).

## 1. Configuration and conventions

| Name | Value | Owner |
|---|---|---|
| `HOLD_DURATION` | 30 min | partner |
| `EXPIRY_JOB_INTERVAL` | 60 s | partner |
| `RECONCILER_INTERVAL` | 60 s | ticket-api |
| `RECONCILER_MIN_AGE` | 3 min; longer than the longest synchronous request after its `PENDING` insert (at most 4 remote calls of 40 s each) | ticket-api |
| `RECONCILER_ALERT_ATTEMPTS` | 20; from then on every further round on that row also writes an `ERROR` journal entry; the reconciler keeps trying | ticket-api |
| `PAYMENT_LOCK_TTL` | 60 s; longer than one payment's processing inside core-api | core-api |
| job lock (`lockAtMostFor` / `lockAtLeastFor`) | reconciler 10 min / 30 s; expiry job 5 min / 30 s | ticket-api, partner |
| `RECONCILER_BATCH_SIZE`, `RECONCILER_ROUND_BUDGET` | 50 rows, oldest `UPDATED_AT` first; 7 min, measured as elapsed time on the instance (a round stops taking new rows after it; the last row needs at most 4 remote calls of 40 s, so the round ends by 9 min 40 s, before its job lock's `lockAtMostFor`) | ticket-api |
| partner and core client timeouts | connect 10 s, read 30 s (durations of failed calls: section 7) | ticket-api |
| ticket-api client timeout in main-api | connect 10 s, read 300 s; longer than ticket-api's longest request (at most 7 remote calls of 40 s each: token, two pre-check reads, hold, pay, confirm, and cancel or refund) | main-api |

- Every "now" comes from the database clock of the service that writes it (`NOW()`). ticket-api's pre-check is advisory and uses ticket-api's database clock; the partner's hold is the authoritative check.
- Every service may run several instances (pods) behind one address; all instances of a service share its database. No rule relies on a single instance or on memory shared between requests.
- Scheduled jobs (reconciler, expiry job) run on every instance, but a cluster lock per job (ShedLock on the service's database, database time, ADR-0011) lets only one instance run a round at a time; the others skip that round.
- Any write of a `RESERVATION` row sets `UPDATED_AT = NOW()`, including the reconciler's `ATTEMPTS` increment.

## 2. Data model

### 2.1 core-api

`PAYMENT` gets a `STATUS` column; every `/pay` outcome except token errors and invalid parameters is stored.

| Column | Notes |
|---|---|
| `PAYMENT_TRANSACTION_ID` | unique; the idempotency key |
| `STATUS` | `PAID`, `REJECTED`, `VOIDED`, `REFUNDED` |
| `ERROR_CODE` | set for `REJECTED` |
| `USER_ID`, `CARD_ID`, `AMOUNT`, `CURRENCY` | null for `VOIDED` |
| `TRANSACTION_TIME`, `UPDATED_AT` | |

`PAYMENT_LOCK`: one running payment per card and user. Columns `CARD_ID`, `USER_ID` (unique together), `TRANSACTION_ID` (unique), `CREATED_AT`, `EXPIRES_AT` (`CREATED_AT + PAYMENT_LOCK_TTL`). A lock is active while `NOW() < EXPIRES_AT`. It is taken in its own transaction before the payment and released (deleted) when the payment ends, after a success and after a business rejection alike. A lock left by a crashed instance expires after `PAYMENT_LOCK_TTL` and may then be taken over.

### 2.2 partner

`TICKET` gets hold and sale columns. The seat state is derived:

| Column | Meaning |
|---|---|
| `HOLD_CALLER`, `HOLD_TX_ID`, `HOLD_EXPIRES_AT` | set while the seat is held |
| `SOLD_CALLER`, `SOLD_TX_ID`, `RESERVATION_ID` | set when the seat is sold; `RESERVATION_ID` is generated, unique |

- `SOLD` when `SOLD_TX_ID` is not null.
- `HELD` when `SOLD_TX_ID` is null and `HOLD_TX_ID` is not null. A hold counts until the expiry job clears it, also after `HOLD_EXPIRES_AT` (job-based expiry, decided 2026-12-02).
- A hold is past its expiry when `NOW() >= HOLD_EXPIRES_AT`; the expiry job and the reasons use the same rule.
- `FREE` otherwise.
- A hold or a sale belongs to the pair (caller, transaction id): "= tx" in section 3.1 means the same caller (`x-api-name`) and the same `x-transaction-id`. A caller can never confirm or cancel another caller's hold, even with an equal transaction id.

`TICKET_HISTORY` (append-only): `ID`, `TICKET_ID`, `EVENT_ID`, `SEAT_CODE`, `TRANSACTION_ID`, `CALLER` (value of `x-api-name`, or `EXPIRY_JOB`), `ACTION`, `REASON`, `CREATED_AT`. Written in the same transaction as the change it records. The reasons are fixed in section 3.4.

The partner accepts several callers (`partner.api-keys`); ticket-api is `TICKET-API`, other resellers have their own names. All callers use the same operations.

### 2.3 ticket-api

`RESERVATION`:

| Column | Notes |
|---|---|
| `TRANSACTION_ID` | unique; generated per client request |
| `EVENT_ID`, `SEAT_CODE` | `UQ_EVENT_SEAT` over both |
| `USER_ID`, `CARD_ID`, `AMOUNT`, `CURRENCY` | kept for replays by the reconciler (no user token is stored); amount and currency are the seat's price from the pre-check |
| `EVENT_NAME`, `EVENT_START`, `EVENT_END` | from the pre-check; used in the 200 body, also for a repeated request |
| `STATUS` | non-terminal: `PENDING`, `HELD`, `PAID`, `CANCELLING`, `REFUND_PENDING`; terminal: `CONFIRMED` |
| `HOLD_EXPIRES_AT`, `PARTNER_RESERVATION_ID` | from the partner |
| `ATTEMPTS`, `VERSION`, `CREATED_AT`, `UPDATED_AT` | `VERSION` for optimistic locking |

Terminal failures (`FAILED`, `CANCELLED`, `REFUNDED`) are not kept in `RESERVATION`: the row is deleted in the same transaction that writes the final history row, so the seat key is free again. `CONFIRMED` rows stay and keep the seat key.

`RESERVATION_HISTORY` (append-only): `ID`, `TRANSACTION_ID`, `EVENT_ID`, `SEAT_CODE`, `USER_ID`, `FROM_STATUS`, `TO_STATUS`, `REASON`, `CREATED_AT`. Every status change writes one row in the same transaction; the reasons are fixed in section 3.4.

`RESERVATION_LOCK`: unique (`USER_ID`, `EVENT_ID`), with the owning `TRANSACTION_ID` and `CREATED_AT`. A request releases only its own lock (`DELETE ... WHERE TRANSACTION_ID = ?`). The reconciler deletes every lock older than `RECONCILER_MIN_AGE` (a crashed request's lock).

## 3. Contracts

### 3.1 partner (headers `x-api-name`, `x-api-key`, `x-transaction-id`)

Every operation locks the ticket row (`SELECT ... FOR UPDATE`) and runs in one local transaction. When two operations reach the same row, the database serializes them; the second sees the first one's result.

| Operation | Rules, in order | Answer |
|---|---|---|
| `POST /hold/event/{eventId}/seat/{seatCode}` | unknown event: 90001; event started (`START_TIME <= NOW()`): 90090; unknown seat: 90002; `SOLD_TX_ID` = tx: already sold to this tx; `HOLD_TX_ID` = tx: already held by this tx; sold or held by another tx: 90010, history `HOLD_REJECTED`; otherwise set the hold (`NOW() + HOLD_DURATION`), history `HOLD` | 200 `{status: HELD, holdExpiresAt}` or 200 `{status: SOLD, reservationId}`; 422 `{success: false, errorCode}` |
| `POST /confirm/event/{eventId}/seat/{seatCode}` | `SOLD_TX_ID` = tx: idempotent success; sold to another tx: 90010, history `CONFIRM_REJECTED`; `HOLD_TX_ID` = tx: sell (also after `HOLD_EXPIRES_AT`, before the job cleared it); held by another tx: 90010, history `CONFIRM_REJECTED`; `FREE` and the event started (`START_TIME <= NOW()`): 90090, history `CONFIRM_REJECTED`; `FREE`: sell. An own hold is confirmed also after the event started (the buyer was accepted before). Selling sets `SOLD_TX_ID`, a new `RESERVATION_ID`, clears the hold, history `CONFIRM` | 200 `{status: SOLD, reservationId}`; 422 `{success: false, errorCode: 90010 / 90090}` |
| `POST /cancel/event/{eventId}/seat/{seatCode}` with body `{reason}` (at most 255 characters) | `SOLD_TX_ID` = tx: 90011; `HOLD_TX_ID` = tx: clear the hold, history `CANCEL` with the caller's reason; otherwise nothing to do, no history row | 200 `{status: FREE}` or 200 `{status: NOTHING_TO_CANCEL}`; 409 `{success: false, errorCode: 90011}` |
| Expiry job, every `EXPIRY_JOB_INTERVAL`, one instance per round (job lock) | for each ticket with `SOLD_TX_ID` null and `HOLD_EXPIRES_AT <= NOW()` (`FOR UPDATE SKIP LOCKED`, batches of 100): clear the hold, history `EXPIRE` | |
| `GET /getEvent/{id}` | `reserved` is true for `SOLD` and `HELD` | unchanged shape |

`POST /reserve/...` of today is removed.

A consequence of the job-based expiry (decided 2026-12-02): when the expiry job has cleared a paid buyer's hold before the confirm reaches the partner (for example during a partner outage) and the event has started meanwhile, the confirm is rejected with 90090 and the buyer is refunded, although the buyer was accepted before the start.

### 3.2 core-api (called by ticket-api)

| Operation | Rules, in order | Answer |
|---|---|---|
| `POST /pay` (body with `paymentTransactionId`) | invalid parameters: 400 10104 (not stored); token missing: 401 10050, token expired or invalid: 401 10051 (not stored); a `PAYMENT` row with this tx exists: its stored outcome (`PAID`: 200 success; `REJECTED`: 400 with its code; `VOIDED`: 409 10107; `REFUNDED`: 409 10108); an active `PAYMENT_LOCK` with this tx: 409 10109; an active lock of another tx for the same card and user: 409 10110 (not stored, nothing debited); otherwise take the lock (an expired lock of the same card and user, or of this tx, is replaced in the same transaction) and check: card not owned by the user or not found 10100 (10103 is not used, so a caller cannot find out whether a card exists), card expired 10102, currency mismatch 10105, balance lower than the amount 10101; a business rejection stores `REJECTED` and answers 400 with the code; success debits and stores `PAID`; release the lock after the success or the business rejection. The debit is one conditional update (`AMOUNT = AMOUNT - ?` where `AMOUNT >= ?`); no update means 10101 | 200 `{success: true, paymentTransactionId}`; error `{success: false, errorCode, paymentTransactionId}` |
| `POST /token/validate/{userId}` with header `x-user-token` (existing) | | 200 `{result: SUCCESS}` or 200 `{result: FAILURE, errorCode: 10050 / 10051}` |
| `GET /pay/{transactionId}` | `IN_PROGRESS` means an active lock of this tx and no `PAYMENT` row; an expired lock without a row counts as `NOT_FOUND` (the payment transaction rolled back) | 200 `{status: PAID / REJECTED / VOIDED / REFUNDED / IN_PROGRESS / NOT_FOUND, errorCode}` |
| `POST /pay/{transactionId}/void` | no row and no active lock of this tx: store `VOIDED` (and delete an expired lock of this tx); `REJECTED` or `VOIDED`: idempotent success with the stored status (`REJECTED` keeps its code); `PAID` or `REFUNDED`: 409 with that status; active lock of this tx: 409 10109 | 200 `{status: VOIDED}` or `{status: REJECTED, errorCode}`; 409 `{status, errorCode}` |
| `POST /pay/{transactionId}/refund` | `PAID`: credit the card back with one update (`AMOUNT = AMOUNT + ?`) and set `REFUNDED` in the same transaction, with the `PAYMENT` row locked; it does not take the payment lock; `REFUNDED`: idempotent success; otherwise 409 | 200 `{status: REFUNDED}`; 409 |

### 3.3 Classifying a remote answer in ticket-api

| Call | Definite rejection | Unknown |
|---|---|---|
| partner hold | 422 with 90001, 90002, 90010, 90090 | anything else that is not 2xx: 5xx, connection error, timeout, unparsable body; a 200 `{status: SOLD}` for a new transaction id |
| core `/pay` | 400 with 10100-10105, 401 with 10050 or 10051, 409 with 10107 or 10110 | 409 10108 or 10109, 5xx, connection error, timeout, unparsable body |
| partner confirm | 422 90010 or 90090 | anything else that is not 2xx |
| partner cancel | none (409 90011 is handled in step 7) | anything else that is neither 2xx nor 409 90011 |
| core refund | none (409 means a state that needs an operator: `ERROR` journal entry, stays `REFUND_PENDING`) | anything else that is not 2xx |

### 3.4 Reasons

| Where | Change | Reason text |
|---|---|---|
| `RESERVATION_HISTORY` | `null -> PENDING` | `request accepted` |
| | `PENDING -> HELD` | `seat held until <holdExpiresAt>` |
| | `PENDING -> FAILED` | `hold rejected <partner code>` |
| | `HELD -> PAID` | `payment accepted` (request) or `payment found paid` (reconciler) |
| | `PAID -> CONFIRMED` | `sale confirmed <partner reservation id>` |
| | `PENDING` or `HELD -> CANCELLING` | `payment rejected <core code>`, `payment voided`, or `hold outcome unknown` |
| | `CANCELLING -> CANCELLED` | `seat released` or `nothing to release` |
| | `PAID -> REFUND_PENDING` | `confirm rejected <partner code>` |
| | `REFUND_PENDING -> REFUNDED` | `payment refunded` |
| `TICKET_HISTORY` | `HOLD` | `held until <HOLD_EXPIRES_AT>` |
| | `HOLD_REJECTED` | `seat sold` or `seat held by another transaction` |
| | `CONFIRM` | `sold` (own hold not past its expiry), `sold after hold expiry` (own hold past its expiry, not yet cleared), or `sold from free seat` (the seat was `FREE`: no hold of this transaction, or it was already cleared) |
| | `CONFIRM_REJECTED` | `seat sold to another transaction`, `seat held by another transaction`, or `event started` |
| | `CANCEL` | the caller's reason |
| | `EXPIRE` | `hold expired at <HOLD_EXPIRES_AT>` |

### 3.5 Client answers of ticket-api (main-api passes them through unchanged, status code included: a 202 stays 202)

An answer of ticket-api carries `transactionId` when a `RESERVATION` row exists for the request (created by it, or found in step 3 for the same user).

| Situation | HTTP | Body |
|---|---|---|
| sale confirmed | 200 | `{success: true, transactionId, eventName, seatCode, startTime, endTime}` |
| definite failure | 400, 401 (10050, 10051), 409 (20012, 10110), 503 (20404, or 20999 when core-api is unreachable at the token check) | `{success: false, errorCode, transactionId}` |
| outcome pending (reconciler will settle it) | 202 | `{success: false, errorCode: 20999, transactionId}` |
| main-api gets no answer from ticket-api (connection error, timeout, crash, a 5xx without the body above) | 202 from main-api | `{success: false, errorCode: 20999}` without `transactionId` |

The meaning of 20999 depends on the HTTP status: with 202 the outcome is pending; with 400 or 503 it is a definite failure without a more specific code.

A 202 is not a failure: the purchase may still end confirmed or cancelled. The client learns the outcome by repeating the same request (step 3). main-api cannot tell whether ticket-api started the purchase when it gets no answer, so that case is a 202 as well; any other unexpected error inside main-api stays 500 `{message: "Error", id}`.

503 20404 after an unknown hold outcome (step 4) is a definite failure: a `PENDING` row never reaches `/pay`; the reconciler only releases its hold.

## 4. ticket-api flow (one client request)

Each numbered step that writes runs in its own short transaction; no transaction spans a remote call. A status change is a conditional update on the expected status and `VERSION`; if it updates no row, the request stops and answers 202 20999 (the reconciler owns the row).

1. Validate the token through core-api `POST /token/validate/{userId}`: `FAILURE` with 10050 / 10051: 401 with that code; core-api unreachable or any other answer: 503 20999. Nothing is stored before step 2, so every answer of step 1 is a definite failure. Pre-check at the partner: `GET /getEvents` gives the event's title, start and end; `GET /getEvent/{id}` gives the seat's price, currency and `reserved` flag. Unknown event 400 20001; started (start time <= ticket-api's `NOW()`) 400 20011; unknown seat 400 20002. Partner unreachable: 503 20404. The `reserved` flag is not checked here; step 3 and the hold decide.
2. Take `RESERVATION_LOCK` (user, event) with a new transaction id; if taken: 409 20012 (nothing else changes).
3. Insert `RESERVATION` `PENDING` with the pre-check's price, currency and event data, history `null -> PENDING`. On a `UQ_EVENT_SEAT` violation, read the existing row and answer with its transaction id:
   - same user, `CONFIRMED`: 200 with that reservation (the earlier purchase succeeded);
   - same user, `HELD` or `PAID`: 202 20999 (the earlier purchase is still pending);
   - same user, `PENDING` or `CANCELLING`: 409 20012 (the earlier attempt is being released; the client may retry later);
   - same user, `REFUND_PENDING`: 400 20010 (the earlier attempt failed, its refund is running);
   - another user: 400 20010 without a transaction id.
   In every case release the own lock.
4. Partner hold.
   - 200 `HELD`: status `HELD`, store `HOLD_EXPIRES_AT`.
   - definite rejection: delete the row, history `PENDING -> FAILED`; answer 400 with 90001 -> 20001, 90002 -> 20002, 90010 -> 20010, 90090 -> 20011.
   - unknown: the row stays `PENDING`; answer 503 20404.
5. Core `/pay` with the row's amount and currency.
   - success: status `PAID`.
   - definite rejection: status `CANCELLING`, step 7; answer 401 with 10050 / 10051, 400 with 10100, 10101, 10102, 409 with 10110 (another payment of this card is running; the client may retry), otherwise 400 20999.
   - unknown: the row stays `HELD`; answer 202 20999.
6. Partner confirm.
   - success: status `CONFIRMED`, store `PARTNER_RESERVATION_ID`; answer 200.
   - definite rejection: status `REFUND_PENDING`, step 8; answer 400 20010 (90010) or 400 20011 (90090).
   - unknown: the row stays `PAID`; answer 202 20999.
7. Cancel (from `CANCELLING`): partner cancel with the reason of the `-> CANCELLING` history row (without one, from data changed by hand: `hold outcome unknown`). 200 `FREE` or `NOTHING_TO_CANCEL`: delete the row, history `CANCELLING -> CANCELLED`. 409 90011 cannot happen in normal operation (a seat is sold to a transaction only by a confirm, and a confirm only follows a successful payment); it means inconsistent data: write an `ERROR` journal entry and leave the row `CANCELLING` for an operator; the reconciler repeats the cancel and the entry. Unknown: the row stays `CANCELLING`.
8. Refund (from `REFUND_PENDING`): core refund. 200: delete the row, history `REFUND_PENDING -> REFUNDED`. Otherwise the row stays `REFUND_PENDING`.
9. Always: release the own `RESERVATION_LOCK`, also when the request stops early.

The client answer of a step is sent after the steps it starts (7 or 8) have run; their outcome does not change the answer.

## 5. Reconciler (ticket-api, cluster-wide)

Every `RECONCILER_INTERVAL` each instance tries the job lock; the instance that gets it runs the round, the others skip it. A round takes up to `RECONCILER_BATCH_SIZE` non-terminal rows whose `UPDATED_AT` is older than `RECONCILER_MIN_AGE`, oldest first, stops taking rows when `RECONCILER_ROUND_BUDGET` has passed, increments `ATTEMPTS` and `VERSION` (which also sets `UPDATED_AT`; conditioned on the read status and `VERSION`, so a row another writer moved is skipped, and a request that read the earlier version stops at its next move) and handles each by status:

| Status | Action |
|---|---|
| `PENDING` | `CANCELLING` (reason `hold outcome unknown`), then step 7 |
| `HELD` | `GET /pay/{tx}`: `PAID` -> `PAID`, step 6; `REJECTED` -> `CANCELLING` (reason with the code), step 7; `VOIDED` -> `CANCELLING`, step 7; `NOT_FOUND` -> void: 200 `VOIDED` -> `CANCELLING` (reason `payment voided`), step 7; 200 `REJECTED` -> `CANCELLING` (reason with the code), step 7; 409 `PAID` -> `PAID`, step 6; 409 10109 or any other void answer -> wait; `IN_PROGRESS` -> wait; `REFUNDED` -> `ERROR` journal entry, wait; unknown -> wait |
| `PAID` | step 6 |
| `CANCELLING` | step 7 |
| `REFUND_PENDING` | step 8 |

It also deletes every `RESERVATION_LOCK` older than `RECONCILER_MIN_AGE`. Every outcome it reaches (a status change) also writes a `RECONCILIATION` journal entry (new `JournalType`); from the `RECONCILER_ALERT_ATTEMPTS`-th attempt on a row, it writes an `ERROR` journal entry in every further round on that row. The entry names the source and target status; the reason is in `RESERVATION_HISTORY`. Journal entries are best-effort: a crash or a broker outage after the status change can lose one. An unexpected error on one row is logged and the round goes on; the row waits for the next round. The reconciler never answers a client.

An unsettled row is therefore retried about every `RECONCILER_MIN_AGE` plus `RECONCILER_INTERVAL` (4 min); within a 30-minute hold it gets about 7 attempts.

A request on another instance can touch the same row only in the window that `RECONCILER_MIN_AGE` leaves; the optimistic `VERSION` check makes the slower writer stop (section 4).

## 6. Invariants checked by the validation

The invariants assume that only the services change their data. A state that only a manual change can produce (for example a seat sold to a transaction whose payment was rejected, scenario S29) is reported with an `ERROR` journal entry in every reconciler round and waits for an operator; the services do not repair it.

| ID | Invariant |
|---|---|
| I1 | A seat is sold to at most one transaction. |
| I2 | Money debited for a transaction ends, after the reconciler settled, in a sale of the seat to that transaction or in a refund. |
| I3 | A hold is cleared at most `EXPIRY_JOB_INTERVAL` after its expiry, unless the seat is sold; if the instance holding the job lock dies, at most `EXPIRY_JOB_INTERVAL` plus the expiry job's `lockAtMostFor`. |
| I4 | A seat held for a transaction whose payment definitely failed is released (cancel or expiry); data changed by hand is excluded (see above). |
| I5 | Every change of a reservation status and of a partner ticket writes a history row with the reason of section 3.4. |
| I6 | The client gets success only for a `CONFIRMED` reservation; every answer follows section 3.5. |
| I7 | No database transaction spans a remote call. |
| I8 | Repeating any call with the same transaction id never debits or sells twice. |
| I9 | After a definite failure answer (any answer other than 200 and 202), the money of that transaction is never debited, or it is refunded. |
| I10 | A reservation does not stay in a non-terminal status forever while all services are reachable, and no `RESERVATION_LOCK` outlives `RECONCILER_MIN_AGE` plus one reconciler round. |
| I11 | A payment lock never blocks a card longer than `PAYMENT_LOCK_TTL` after its payment ended or its instance stopped; it is released after a successful and after a rejected payment. |
| I12 | With several instances, a job round runs on one instance at a time, and a row is never moved by two writers from the same `VERSION`. |

## 7. Simulation conventions

- Local steps and successful calls take no time; a scenario may give a call an explicit duration.
- A call to an unreachable service fails after the 10 s connect timeout; a call to a service that is reached but does not answer fails after the 30 s read timeout. Both are unknown outcomes (section 3.3).
- A scenario event tied to a call (for example "unreachable from the confirm call") applies to that call itself.
- "Older than `RECONCILER_MIN_AGE`" is strict.
- An outage "from A to B" includes A and excludes B: a call at exactly B succeeds.
- The reconciler and the expiry job run at every full minute after `T0`. With several instances, the instance that takes the job lock first runs the round; the others skip it.

## 8. Change log

Round 1 (version 2):

- Lock owner and stale-lock cleanup (a crash left the user blocked with 20012 for good).
- 202 20999 for a pending outcome, separate from definite failures; a repeated request of the same user returns the existing outcome (the client had no way to learn the result).
- Fixed reasons, HTTP statuses, bodies and core error codes; classification per call.
- One reconciler instance by configuration; `ATTEMPTS` sets `UPDATED_AT`; the reconciler keeps trying after the alert threshold.
- Clock and pre-check rules; the pre-check no longer rejects on `reserved`, so the hold decides.
- Several partner callers (resellers) and the `CALLER` column.

Round 2 (version 3):

- Price, currency and event data come from the pre-check and are stored on the row.
- 503 20404 after an unknown hold outcome is stated as a definite failure.
- A repeated request answers by the status of the existing row (409 20012 while the earlier attempt is being released, 400 20010 while it is refunded).
- Timing conventions: zero-time steps, events tied to calls, strict age gate.

Round 3 (version 4):

- main-api answers 202 20999 when it gets no answer from ticket-api (a crash after the payment answered 500, a definite failure, although the purchase ended confirmed); main-api's read timeout covers ticket-api's longest request.
- `transactionId` rule for answers; `sold from free seat` covers every confirm of a `FREE` seat; the expiry boundary is `NOW() >= HOLD_EXPIRES_AT`.

Round 4 (version 5):

- The token check names its core-api operation; core-api unreachable at step 1 answers 503 20999.
- Durations of failed calls: 10 s when unreachable, 30 s when not answering.
- The longest request counts 7 remote calls.

Version 5.1 (text only, no change of behavior): the meaning of 20999 by HTTP status; when the answer is sent after steps 7 and 8; the timeout row points to section 7.

Version 6 (decisions of 2026-12-03):

- Several instances per service: cluster-wide jobs with ShedLock (ADR-0011) instead of one reconciler instance; the expiry job also takes the job lock.
- The payment lock stays one per card and user, expires after `PAYMENT_LOCK_TTL`, and is released after a success or a rejection; a second payment of the same card answers 409 10110 (definite).
- New journal type `RECONCILIATION` for reconciler outcomes.
- Schema changes through Flyway migrations (ADR-0010); delivery in slices (section 9).

Version 7 and 7.1 (review of version 6, validation round 7):

- A reconciler round handles at most `RECONCILER_BATCH_SIZE` rows and stops after `RECONCILER_ROUND_BUDGET`, so it never outlives its job lock.
- A partner hold or sale belongs to (caller, transaction id); another caller cannot confirm or cancel it.
- The partner rejects a confirm of a free seat after the event started (90090); ticket-api refunds.
- Debit and refund change the balance with one conditional update each, so a refund and a payment of the same card never lose an update.
- main-api keeps the status code (202) when it passes an answer through.
- Diagrams (section 10); in 7.1 the request diagram ends the request in every early branch and releases the lock there, cancel and refund delete the row only on success, and the reconciler diagram shows its `ERROR` journal entries.
- 7.1 states the retry cadence of an unsettled row and the refund consequence of a confirm after expiry when the event has started.
- 7.1: a cancel answered with 90011 no longer moves the row to `PAID` (that would confirm a sale whose payment failed); it is reported as inconsistent data.
- 7.2: cancel checks the sale before the hold; the partner cancel classification excludes 90011; labels with commas only (a semicolon breaks a Mermaid flowchart); the request diagram nests the branches so that no branch continues after its answer; the reconciler diagram shows the round budget and the `RECONCILIATION` entries; any other void answer waits; the invariants hold for data changed only by the services (S29).
- 7.3 (product owner, phase P1): a card that is not found answers 10100 like a card of another user, so a caller cannot find out whether a card exists; a void of a rejected payment answers 200 with `REJECTED` and its code (the stored outcome), and the reconciler cancels with the rejection's reason.
- 7.4 (product owner, phase P2): until `/reserve` is removed (P4) it writes a `TICKET_HISTORY` row `RESERVE` with the reason `reserved without hold`; a missing or invalid `x-transaction-id` (blank, over 64 characters) or cancel `reason` (blank, over 255 characters) answers 400 `{message, id}`, the shape of the existing 400 answers; confirm of an unknown event or seat answers 422 90001 or 90002, cancel of an unknown event or seat answers 200 `NOTHING_TO_CANCEL`.
- 7.5 (product owner, phase P3a): until P3b replaces the old ticket-api flow, it stores its sale as `CONFIRMED` with a `RESERVATION_HISTORY` row `null -> CONFIRMED` and the reason `reserved without hold`; rows of the old flow migrate from `NEW` to `CONFIRMED` without a history row (their price, card and event columns stay empty, their times are the migration time); V2 of ticket-api is deployed with no older ticket-api instance running, and journal-api gets the `RECONCILIATION` type before ticket-api writes it; section 3.4 names the sources of `-> CANCELLING` (`PENDING`, `HELD`) as in 10.4.
- 7.6 (product owner, phase P3b): the old ticket-api flow is gone, so section 3.4 no longer has `null -> CONFIRMED` `reserved without hold`; if the existing row disappears between the refused insert and its read, a repeated request answers 409 20012 without `transactionId`; rows of the old flow (migrated `CONFIRMED`) answer a repeated request with 200 and empty event data; the token rule of step 1 (any answer other than `SUCCESS` or `FAILURE` with 10050 or 10051 is 503 20999) applies to the purchase only, event queries keep their answers; the core-api and ticket-api clients use the JDK HTTP client pinned to HTTP/1.1, because `HttpURLConnection` drops the body of a 401 to a POST.
- 7.7 (product owner, phase P3c): `RECONCILER_ROUND_BUDGET` 7 min instead of 8, so a round ends before the job lock's `lockAtMostFor` (section 1); the reconciler's attempt also increments `VERSION`; the round budget is elapsed time on the instance; an unexpected error on one row does not stop the round; `RECONCILIATION` entries name the statuses, not the reason; journal entries are best-effort; a `CANCELLING` row without a `-> CANCELLING` history row (data changed by hand) is cancelled with `hold outcome unknown`.
- 7.8 (product owner, phase P4): `/reserve` is removed, so section 3.4 no longer has the `TICKET_HISTORY` row `RESERVE`; the system scenario suite emulates what cannot be timed from outside (lost answers and requests through an HTTP proxy, a death inside a payment or a job run by the state it leaves behind) and runs on a scaled clock, set by a separate `scenario` profile of the services (the default configuration keeps the durations of section 1); the decisions D1 to D9 are in [validation/impl-P4.md](validation/impl-P4.md); scenarios.md gave price 2000 for `E3/S1`, the seed has 3000; phase P5 corrected scenarios.md to the seed.

## 9. Delivery slices

Expand and contract: every slice builds and passes all tests on its own; no slice breaks a caller before the next slice changes that caller.

| Slice | Content | Contract effect |
|---|---|---|
| 0 | Flyway in core-api, partner, ticket-api, journal-api; today's schemas as the baseline migration; seed data in a local-only migration location; Testcontainers ITs migrate through Flyway (ADR-0010) | none |
| 1 | core-api: payment status, stored rejections, replay, void, refund, expiring payment lock, 10107-10110 | additive (new operations); a repeated `/pay` answers its stored outcome |
| 2 | partner: hold, confirm, cancel, `TICKET_HISTORY`, expiry job with ShedLock, `reserved` for held seats; `/reserve` stays | additive |
| 3 | ticket-api and main-api: new flow, `RESERVATION_HISTORY`, owner-based purchase lock, reconciler with ShedLock, 202 handling, `RECONCILIATION` journal type, client timeouts | ticket-api and main-api answers as section 3.5 |
| 4 | partner: remove `/reserve` and its client operation | removal |

Documentation (AsciiDoc) and the Postman collection follow in a separate change after slice 4 (decided 2026-12-03). Pitest runs once at the end of slice 4.

The development phases, the validation at the end of each phase and the Definitions of Done are in [phases.md](phases.md).

## 10. Diagrams

The diagrams show the rules of sections 2 to 5; when a diagram and the text differ, the text wins.

### 10.1 Components and contracts

```mermaid
flowchart LR
  client([Client]) --> main[main-api]
  main -->|"POST /reservation"| ticket[ticket-api]
  ticket -->|"token, pay, GET pay, void, refund"| core[core-api]
  ticket -->|"getEvents, getEvent, hold, confirm, cancel"| partner[partner]
  reseller([Other reseller]) -->|"hold, confirm, cancel"| partner
  ticket --> tdb[(ticket DB: RESERVATION, RESERVATION_HISTORY, RESERVATION_LOCK, SHEDLOCK)]
  partner --> pdb[(partner DB: TICKET, TICKET_HISTORY, SHEDLOCK)]
  core --> cdb[(core DB: PAYMENT, PAYMENT_LOCK, BANK_CARD)]
  reconciler{{reconciler job, ShedLock}} -.-> ticket
  expiry{{expiry job, ShedLock}} -.-> partner
  main -.->|journal| mq[(RabbitMQ)]
  ticket -.->|journal| mq
  core -.->|journal| mq
  mq --> journal[journal-api]
```

### 10.2 One client request (section 4)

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

### 10.3 Reconciler round (section 5)

```mermaid
flowchart TD
  start([every minute on every pod]) --> lock{job lock taken?}
  lock -- no --> skip([skip this round])
  lock -- yes --> pick["take up to 50 rows, UPDATED_AT older than 3 min, oldest first, stop taking rows after 7 min"]
  pick --> att["ATTEMPTS plus 1, from the 20th attempt also an ERROR journal entry"]
  att --> each{status of the row}
  each -- PENDING --> c1[CANCELLING: hold outcome unknown] --> cancel[partner cancel]
  each -- HELD --> st{core GET /pay}
  st -- PAID --> paid[PAID] --> confirm[partner confirm]
  st -- REJECTED or VOIDED --> c2[CANCELLING] --> cancel
  st -- NOT_FOUND --> void{core void}
  void -- voided --> c3[CANCELLING: payment voided] --> cancel
  void -- 409 PAID --> paid
  void -- 409 in progress or any other answer --> wait([wait for the next round])
  st -- REFUNDED --> e1[ERROR journal entry] --> wait
  st -- IN_PROGRESS or unknown --> wait
  each -- PAID --> confirm
  each -- CANCELLING --> cancel
  each -- REFUND_PENDING --> refund[core refund]
  confirm -- sold --> done1([CONFIRMED])
  confirm -- 90010 or 90090 --> rp[REFUND_PENDING] --> refund
  confirm -- unknown --> wait
  cancel -- freed or nothing to cancel --> done2([CANCELLED, row deleted])
  cancel -- 90011 --> e3[ERROR journal entry: inconsistent data] --> wait
  cancel -- unknown --> wait
  refund -- refunded --> done3([REFUNDED, row deleted])
  refund -- 409 --> e2[ERROR journal entry] --> wait
  refund -- unknown --> wait
  pick --> locks[delete RESERVATION_LOCK rows older than 3 min]
```

Every status change in this diagram also writes a `RECONCILIATION` journal entry (section 5).

### 10.4 States

ticket-api `RESERVATION` (`FAILED`, `CANCELLED`, `REFUNDED` exist only in `RESERVATION_HISTORY`; the row is deleted):

```mermaid
stateDiagram-v2
  [*] --> PENDING: request accepted
  PENDING --> HELD: seat held
  PENDING --> FAILED: hold rejected
  PENDING --> CANCELLING: hold outcome unknown
  HELD --> PAID: payment accepted or found paid
  HELD --> CANCELLING: payment rejected or voided
  PAID --> CONFIRMED: sale confirmed
  PAID --> REFUND_PENDING: confirm rejected
  CANCELLING --> CANCELLED: seat released or nothing to release
  REFUND_PENDING --> REFUNDED: payment refunded
  CONFIRMED --> [*]
  FAILED --> [*]
  CANCELLED --> [*]
  REFUNDED --> [*]
```

partner `TICKET` (owner = caller and transaction id):

```mermaid
stateDiagram-v2
  [*] --> FREE
  FREE --> HELD: hold
  HELD --> SOLD: confirm by the owner
  HELD --> FREE: cancel by the owner
  HELD --> FREE: expiry job after HOLD_EXPIRES_AT
  FREE --> SOLD: confirm, event not started
  SOLD --> [*]
```

core-api `PAYMENT` and `PAYMENT_LOCK`:

```mermaid
stateDiagram-v2
  state "PAYMENT_LOCK active" as LOCK
  [*] --> LOCK: pay takes the lock (card, user), an expired lock is taken over
  LOCK --> PAID: debit succeeded, lock released
  LOCK --> REJECTED: business rejection, lock released
  LOCK --> NO_ROW: instance died, lock expires after 60 s
  [*] --> VOIDED: void before any payment
  NO_ROW --> VOIDED: void by the reconciler
  PAID --> REFUNDED: refund
  PAID --> [*]: stays paid
  REJECTED --> [*]
  VOIDED --> [*]
  REFUNDED --> [*]
```

### 10.5 Delivery slices (section 9)

```mermaid
flowchart LR
  s0[0 Flyway in core-api, partner, ticket-api, journal-api] --> s1[1 core-api: status, void, refund, expiring payment lock]
  s1 --> s2["2 partner: hold, confirm, cancel, history, expiry job, reserve stays"]
  s2 --> s3[3 ticket-api and main-api: new flow, history, reconciler, 202]
  s3 --> s4["4 partner: remove reserve, Pitest at the end"]
  s4 --> docs[afterwards: AsciiDoc and Postman, separate change]
```
