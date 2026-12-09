# T-35 plan: a read-only purchase status query

- Status: decided, version 3 (ready for implementation)
  - Version 1 (2026-12-09): first draft.
  - Version 2 (2026-12-09): fixes the 19 findings of [validation.md](validation.md) (independent review of version 1); every resolution is listed there.
  - Version 3 (2026-12-09): the user decided Q35-1, Q35-2 and Q35-5, accepted the ADR and the contract-file approval before implementation, and put the database timeout defaults out of scope. The user chose K2 for Q35-7 (4.3): one token check per poll, in ticket-api, and one journal entry. The user accepted the proposed defaults of Q35-3, Q35-4, Q35-6 and Q35-8; every question of section 11 is decided.
- Date: 2026-12-09
- Source: [TODO.md T-35](../../TODO.md) (blocker)
- Door:
  - One-way for the client-facing part: a new public endpoint of main-api, a filled `transactionId` in the no-answer 202, new error codes, new contract files.
  - Two-way for the rest: an optional internal header and an additive nullable column.
  - An ADR is needed (step 1).

## 1. Requirement

User's words (2026-12-09): "az új fizetés indítás maradjon meg a mostani végponton, viszont a státusz lekérdezés kapjon külön végpontot, amit ping-ethet a hívó kliens. a státusz lekérdezés során figyelj arra, hogy lehetőség szerint minden ügyfél csak a saját vásárlását tudja lekérdezni. ha erre jelenleg nincs megoldás, akkor igazodj a projekt mostani állapotához."

- `POST /reservation` stays the only way to start a purchase; its request does not change.
- A new read-only endpoint answers the current outcome of one purchase. The client polls it; it never starts, changes or repeats anything.
- A user can query only their own purchases. The project authenticates a user by `x-user-token` plus `userid`, checked by core-api. The query uses the same check and compares the purchase's user with `userid`.
- Every purchase that may have been started can be queried, including the 202 that main-api answers when it gets no answer from ticket-api, which today has no `transactionId`.

Out of scope:
- A client-generated idempotency key on `POST /reservation` (variant V3, section 4).
- The repeat behavior of `POST /reservation` (`RepeatedRequestAnswer`); it stays as it is.
- Push notifications (webhook, SSE), a list of a user's purchases, rate limiting.
- `/v1` paths and the `ProblemDetail` error body: T-25 takes the new endpoint over (section 9).

## 2. Today (inventory, verified in [validation.md](validation.md))

| Fact | Where |
|---|---|
| main-api offers `GET /events/all`, `GET /events/{id}/details` and `POST /reservation`; there is no status query | `app/main-api/.../controller/EventQueryController.java:44,61`, `ReservationController.java:58` |
| ticket-api offers `GET /partner/event/all`, `GET /partner/event/{id}` and `POST /reserve/event/@{eventId}/seat/@{seatCode}` | `partnerquery/EventQueryController.java:45,62`, `reservation/ReservationController.java:64` |
| core-api `GET /pay/{transactionId}` is internal, answers only the payment state, and has no caller check (T-33) | `core/api/payment/PaymentController.java:99` |
| ticket-api creates the transaction id at the start of the request | `reservation/ReservationController.java:70` (`Util.randomUuid()`) |
| main-api answers 202 20999 **without** `transactionId` when ticket-api does not answer (I/O error, timeout, 5xx without an error body) | `main-api/.../ReservationController.java:69-74`, `noAnswer` at `:81-85`; contract `contract/main/reservation-no-answer.json` |
| main-api passes a ticket-api error through `MainApiExceptionHandler.handleDownstreamError`, which copies only status and body and journals each one as `ERROR` | `MainApiExceptionHandler.java:47-56` |
| Every status change writes a `RESERVATION_HISTORY` row in the same transaction, the first one (`->PENDING`) included; no other code writes status or history | `ReservationTransitionService.java` (`insert`, `move`, `record`) |
| `FAILED`, `CANCELLED` and `REFUNDED` delete the `RESERVATION` row; the history keeps them (`TO_STATUS`), with `TRANSACTION_ID`, `EVENT_ID`, `SEAT_CODE`, `USER_ID`, `REASON`, `CREATED_AT`, and no foreign key | `model/ReservationStatus.java` (`DELETED`), `db/migration/V2__reservation_status_history_and_lock_owner.sql` |
| `RESERVATION_HISTORY.TRANSACTION_ID` is indexed but **not unique**; `RESERVATION.TRANSACTION_ID` and `RESERVATION_LOCK.TRANSACTION_ID` are unique | V2, `V1__baseline.sql:14,26` |
| Rows of the pre-FEAT-01 flow are `CONFIRMED` `RESERVATION` rows **without** history | V2 header comment |
| No hold and no payment happen before the `PENDING` row and its history row are committed | `ReservationServiceImpl.reserve` (lock, `accept`, then `hold` and `pay`); the reconciler acts only on stored rows |
| The failure reason is free text owned by `ReservationReasons`; there is no error code column | `reservation/ReservationReasons.java` |
| Rejecting transitions: in the request flow (`ReservationServiceImpl.java:181` hold, `:194` payment, `:208` confirm), and in the reconciler (`ReconciliationHandler.java:79` payment rejected, `:93` confirm rejected) | as cited |
| Token check: main-api asks core-api for every call, and ticket-api asks again. ticket-api `validateToken` lets a core-api outage escape as 500; `validatePurchaseToken` answers 503 20999. core-api journals **every** check, successful ones included | `main-api/.../TokenValidationServiceImpl.java:19`, `ticket-api/.../CommonServiceImpl.java:37-65`, `core-api/.../TokenValidationController.validate` |
| Advice scope: `ReservationExceptionHandler` (`basePackages = ...reservation`) answers with the 7-field `ReservationResponseDTO`; `TicketApiExceptionHandler` (`...ticket.api`) answers `{success, errorCode}` and has no `CoreUnavailableException` mapping | `reservation/exception/ReservationExceptionHandler.java:18`, `exception/TicketApiExceptionHandler.java:15` |
| Timeouts: main-api to ticket-api 10 s connect and 300 s read; ticket-api to core-api and to partner 10 s connect and 30 s read each, per call; Hikari and InnoDB lock waits use their defaults | `app/*/src/main/resources/application.yml` |
| The system test has no fault proxy between main-api and ticket-api | `system-test/.../Landscape.java:61-63` |

## 3. Design decisions

| ID | Decision | Reason |
|---|---|---|
| D35-1 | New endpoint `GET /reservation/{transactionId}?userid=` with `x-user-token` in main-api, and the same path in ticket-api, in a new package `hu.otp.ticket.service.ticket.api.status` | Same resource name as the existing `POST /reservation`; read-only and idempotent, so safe to poll. The new package puts it under `TicketApiExceptionHandler` and its `{success, errorCode}` body. |
| D35-2 | The state is read from the **last `RESERVATION_HISTORY` row** of the transaction (highest `ID`). A `RESERVATION` row without history (pre-FEAT-01 sale) answers `CONFIRMED`. | The history holds the current state of every FEAT-01 purchase, the deleted terminal ones included. Each history row is written in the same transaction as the change, under the version check, so it is never behind the `RESERVATION` row. |
| D35-3 | Ownership: one token check per poll, in ticket-api only (K2, 4.3): core-api checks that the token belongs to `userid`, through a new `CommonService.validateStatusToken` that maps errors as `validatePurchaseToken` (401 10050 or 10051; core-api unreachable → 503 20999) but writes no journal entry of its own. main-api reads the header strictly (`UserTokenHeader`, ADR-0013) and passes it on without asking core-api. Then the purchase's `USER_ID` must equal `userid`; otherwise the answer is 404 20020, the same as for an unknown id. Both lookups (history and `RESERVATION`) always run. A foreign-id query is logged at info level with user and id, and journaled nowhere. | Matches the project's authentication model. The check sits where the data and the ownership check are, so a direct call to ticket-api is protected as well. The client cannot tell a foreign id from a missing one, neither from the answer nor from its timing. Transaction ids are random UUIDs and cannot be guessed. |
| D35-4 | main-api creates the transaction id of every `POST /reservation` and sends it to ticket-api in the internal header `x-transaction-id`. ticket-api accepts it only if it is a UUID **and** no history row exists for it; otherwise it answers 400 **20021** before storing anything. Without the header, ticket-api creates an id as today. The no-answer 202 of main-api then carries the id. | This closes the no-answer gap without changing the client's request. The reuse check is required because a settled purchase's id is no longer unique anywhere, and core-api `/pay` and the partner replay by transaction id. A direct caller (Postman, tests) keeps today's behavior. |
| D35-5 | Answer body: `{transactionId, status, settled, errorCode, eventId, seatCode, updatedAt}`. `status` is `PENDING`, `CONFIRMED` or `FAILED` (mapping in 5.2). | The client needs three outcomes plus "money still moving"; the internal states stay internal. |
| D35-6 | The `errorCode` of a failure comes from a new nullable column `RESERVATION_HISTORY.ERROR_CODE`. It is written by every rejecting transition, the reconciler's included, with the client code that `POST /reservation` answers for that rejection. It is null where no such code exists. | No parsing of free-text reasons; an additive migration (variants in 4.2). |
| D35-7 | Polling contract: `PENDING` and 404 20020 carry `Retry-After` (seconds, `reservation.status.retry-after`, default 5); every answer carries `Cache-Control: no-store`. The main-api status endpoint handles ticket-api's answer itself, without `handleDownstreamError`: it passes status, body and both headers through, 401 and 503 included, and journals nothing. | Standard back-pressure signal; a poll must never be served from a cache; a poll is not an error. |
| D35-8 | New error codes: **20020** (404, "no purchase with this id for this user") and **20021** (400, "transaction id invalid or already used", internal) | 20020 lets the client tell "not (yet) stored" from the 404 20001 of an unknown event. 20021 makes a reused id visible instead of mixing two purchases. Both need the user's approval (Q35-2). |
| D35-9 | Grace window: after a no-answer 202, the client polls a 404 for at most **3 minutes**; after that the purchase was never stored, and nothing was held or paid. | It rests on D35-10 (120 s) plus a margin; invariant I35-1. |
| D35-10 | ticket-api enforces `reservation.max-pre-insert` (default 120 s), measured from the request's arrival in the controller. It is checked right before the lock insert and right before the `PENDING` insert. Past it, ticket-api stores nothing (it releases a lock it took) and answers 503 20999. | The sum of the timeouts is not a bound: Hikari `connectionTimeout`, InnoDB lock waits and GC pauses are not covered by the 30 s read timeouts. Without an enforced limit a `PENDING` row could appear after the client concluded "not started". |

## 4. Variants

### 4.1 How the no-answer 202 becomes queryable

| Variant | Change | Pros | Cons | Effect on today's behavior |
|---|---|---|---|---|
| V1 | Query by `transactionId` only; the no-answer 202 stays without id | smallest change | the blocker case (no answer, no id) stays unsolved | none |
| **V2 (recommended)** | D35-4 and D35-10: main-api creates the id and passes `x-transaction-id`; ticket-api rejects an invalid or reused id and bounds its pre-insert phase | closes the gap; the client request does not change | internal contract change from main-api to ticket-api; `reservation-no-answer.json` changes (`transactionId` filled) | the no-answer 202 gains an id; a late pre-check answers 503 20999 instead of continuing |
| V3 | A client-generated idempotency key on `POST /reservation` (header), stored as the transaction id; a repeat with the same key answers from the history | also makes the repeat idempotent | changes the client request, which the user wants to keep; key reuse and collision rules need their own ADR | repeat behavior changes |
| V4 | Query the user's newest purchase by `(userid, eventid, seatcode)` (index `IDX_HISTORY_EVENT_SEAT`) | no internal header, no reuse risk | cannot tell "my last request was never stored" from an earlier failed attempt on the same seat | none |

V2 core in main-api (the id is created once per request):

```java
String transactionId = Util.randomUuid();
try {
    ResponseEntity<ReservationResponseDTO> answer =
            ticketApiClient.reserveSeat(new SeatPurchase(eventId, seatCode, userId, cardId), token, transactionId);
    return ResponseEntity.status(answer.getStatusCode()).body(answer.getBody());
} catch (RestClientResponseException ex) {
    if (ex.getStatusCode().is5xxServerError() && !TicketApiAnswer.hasErrorCode(ex.getResponseBodyAsString())) {
        return noAnswer(transactionId, ex);
    }
    throw ex;
} catch (RestClientException ex) {
    return noAnswer(transactionId, ex);
}
```

### 4.2 Where the failure's error code comes from

| Variant | Change | Pros | Cons |
|---|---|---|---|
| **E1 (recommended)** | `ERROR_CODE INT NULL` on `RESERVATION_HISTORY` (ticket-api V6), set by the five rejecting transitions | structured, testable, no text parsing | one migration; five call sites pass a code |
| E2 | Parse `REASON` with an inverse of `ReservationReasons` | no migration | couples an API answer to log text; old rows and reason changes break it silently |
| E3 | No `errorCode` in the answer, only `FAILED` | simplest | after a 202 the client cannot say why the purchase failed (insufficient funds, seat taken) |

### 4.3 How many token checks a poll costs (Q35-7)

Today every endpoint checks the token twice: main-api asks core-api, then ticket-api asks core-api again. Both checks validate **the same** `x-user-token` for the same `userid`; there are no two tokens. Journal entries per call today:

| Outcome | core-api | main-api | ticket-api | Total |
|---|---|---|---|---|
| token valid | 2 (core-api journals every check) | 0 | 0 | 2 |
| token invalid | 1 (ticket-api is not called) | 1 (`TOKEN_VALIDATION`, `MainApiExceptionHandler.java:66`) | 0 | 2 |

| Variant | Change for the status endpoint | Core-api calls per poll | Journal entries per poll | Pros | Cons |
|---|---|---|---|---|---|
| K1 | keep both checks | 2 | 2 (valid), 2 (invalid) | same as every other endpoint | double load and double journal on every poll |
| **K2 (recommended)** | main-api does not check; it passes `x-user-token` to ticket-api, whose check is the only one. ticket-api writes no own journal entry for a failed check on this endpoint; core-api's entry is the one record. main-api passes the 401 through without a journal. | 1 | 1 (valid or invalid; core-api's entry holds `userid`, the result and the error code) | one call, one entry; the check stays where the data and the ownership check are, so a direct call to ticket-api is protected too | the endpoint differs from the others (main-api does not check first); the 401 and 503 bodies come from ticket-api (`{success, errorCode}`), and core-api unreachable answers 503 20999 instead of main-api's 500 |
| K3 | main-api checks; ticket-api trusts it | 1 | 1 (valid), 2 (invalid) | as cheap as K2 | ticket-api answers anyone who can reach it directly with any `userid`: the ownership check (D35-3) is lost |
| K4 | one journal entry per request across services (correlated by trace id) | 2 | 1 | keeps both checks | a new cross-service journal mechanism; out of proportion for this item |

K2 changes D35-3 (the check runs only in ticket-api), D35-7 (no main-api journal for 401), I35-2 and the load bullet of section 6 (one check, one entry per poll), and the 401 and 503 rows of 5.1. Decided: K2 (user, 2026-12-09); the sections named above describe it.

One journal entry per poll in every case:

| Outcome | Entry |
|---|---|
| header missing, in another case or repeated | main-api `TOKEN_VALIDATION` (main-api rejects the header itself, as on the other endpoints; core-api is not called) |
| token valid or invalid | core-api `TOKEN_VALIDATION` (holds `userid`, the result and the error code); main-api and ticket-api journal nothing |
| core-api unreachable | none (ticket-api logs a warning, as `validatePurchaseToken` does) |

## 5. Behavior

### 5.1 Request and answers (main-api; ticket-api the same unless stated)

`GET /reservation/{transactionId}?userid=<id>` with `x-user-token`.

| Case | Status | Body | Headers |
|---|---|---|---|
| purchase found and the user matches | 200 | D35-5 body | `Cache-Control: no-store`; `Retry-After` while `PENDING` |
| header missing, in another case or repeated | 401 10050 / 10051 from main-api itself, journaled there; ticket-api the same when called directly | `{success: false, errorCode}` (ADR-0013) | `Cache-Control: no-store` |
| token invalid or expired | 401 10051 from ticket-api, passed through by main-api; journaled by core-api only | `{success: false, errorCode}` | `Cache-Control: no-store` |
| unknown id, an id that is not a UUID, or a purchase of another user | 404 20020 | `{success: false, errorCode: 20020}` | `Cache-Control: no-store`, `Retry-After` |
| core-api unreachable at the token check | 503 20999 from ticket-api, passed through by main-api (the other endpoints answer 500 from main-api) | `{success: false, errorCode: 20999}` | `Cache-Control: no-store` |
| ticket-api unreachable (main-api) | 500 `{message, id}`, like the event endpoints | the client polls again | |

### 5.2 State mapping and error codes

| Last history `TO_STATUS` | `status` | `settled` | `errorCode` |
|---|---|---|---|
| `PENDING`, `HELD`, `PAID` | `PENDING` | false | null |
| `CONFIRMED` (or a `RESERVATION` row without history) | `CONFIRMED` | true | null |
| `CANCELLING` | `FAILED` | false: the seat release is running; nothing is charged | `ERROR_CODE` of that row |
| `REFUND_PENDING` | `FAILED` | false: the refund is running | `ERROR_CODE` of that row |
| `FAILED`, `CANCELLED`, `REFUNDED` | `FAILED` | true | `ERROR_CODE` of the transaction's rejecting row (`FAILED`, `CANCELLING` or `REFUND_PENDING`) |

`settled` says whether money or the seat is still moving. It can stay false until an operator acts: the partner refuses a cancel with 90011, or core-api refuses a refund with 409. The client stops polling at `FAILED` whatever `settled` says; `Retry-After` is sent only on `PENDING` and on 404.

`ERROR_CODE` values: the same code that `POST /reservation` answers for the same rejection (`ReservationError` mapping).

| Rejection | Written by | Code |
|---|---|---|
| hold rejected | `ReservationServiceImpl.java:181` | partner code mapped: 20001, 20002, 20010, 20011; unmapped → 20999 |
| payment rejected | `ReservationServiceImpl.java:194`, `ReconciliationHandler.java:79` | 10100, 10101, 10102, 10110 passed through; 10050 and 10051 (token rejected at payment) passed through; 10103 to 10107 and others → 20999 |
| confirm rejected | `ReservationServiceImpl.java:208`, `ReconciliationHandler.java:93` | 20001, 20002, 20010, 20011; unmapped → 20999 |
| reconciler outcomes without a rejection code (`hold outcome unknown`, `payment voided`, a stale `PENDING`) | `ReconciliationHandler`, `ReservationSettlement` | null |

A 10050 or 10051 in a 200 status body describes the purchase's payment. A 401 of the poll itself describes the poll's token, so the two are distinct.

### 5.3 What the client does

- **Any** answer of `POST /reservation` that carries a `transactionId` and is not 200 is polled, not repeated. That covers every 202 (with the id, now always), 503 20404 with an id (hold outcome unknown), and the payment rejections. The first poll of a definite rejection already answers `FAILED`.
- Polling honors `Retry-After` and stops at `CONFIRMED` or `FAILED`.
- 404 20020 means "this request started nothing", not "you own nothing on this seat". A request answered by `RepeatedRequestAnswer` from an earlier purchase, or with 409 20012, stores nothing under its own id. After a no-answer 202, the client keeps polling a 404 for up to 3 minutes (D35-9). If it is still 404, nothing was held or paid; the client refreshes the seat view, and a new `POST` is safe.
- A 401 while polling: the token expired; the client refreshes it as in frontend brief §5.3 and polls again. The purchase is not affected.
- Never repeat `POST /reservation` to learn an outcome. The frontend brief and the AsciiDoc change accordingly.

## 6. Invariants and failure modes

- **I35-1:** no hold and no payment without a committed `PENDING` history row of the same transaction id, and no `PENDING` insert later than `max-pre-insert` after the request's arrival (D35-10). A 404 after the grace window therefore means there is nothing to settle. Residual risk: time spent in Tomcat's accept queue before the controller runs is not counted; the window's margin (60 s) covers short queueing only.
- **I35-2:** a query writes exactly one journal entry (core-api's, or main-api's for a malformed header; table in 4.3) and nothing else: no lock, and a read-only transaction.
- **I35-3:** a user never learns anything about another user's purchase: 404 20020, the same body as unknown, and the same lookups.
- **I35-4:** one transaction id belongs to one purchase. ticket-api rejects a header id that already has history (400 20021). Two concurrent first uses of the same crafted id meet the `RESERVATION_LOCK.TRANSACTION_ID` unique key; that answers 500 (T-18 behavior), and only a hand-made call can cause it.
- Retry of the query: idempotent; any number of polls is safe.
- Restart or another pod: the state is in the database, so every pod answers the same.
- Load: one poll costs one core-api token check, one journal message through RabbitMQ into journal-api, and two indexed selects. At the 5 s default that is 0.2 checks and 0.2 journal rows per second per waiting client. This is acceptable at the current scale, and it is a reason not to lower the default. The project has no rate limit (out of scope).
- Clock: no comparison between a database time and a JVM time; `updatedAt` is the history row's `CREATED_AT`. D35-10 measures with the JVM's monotonic clock inside one request.

## 7. Touchpoints

| Module | Change |
|---|---|
| ticket-api | New package `status`: `PurchaseStatusController`, `PurchaseStatusService(Impl)` (mapping 5.2, ownership, both lookups), `PurchaseNotFoundException`. `CommonService.validateStatusToken` (K2: error mapping of `validatePurchaseToken`, no own journal entry). `TicketApiExceptionHandler`: 404 20020 (info log, no stack trace) and `CoreUnavailableException` → 503 20999. `ReservationHistoryRepository.findFirstByTransactionIdOrderByIdDesc`, `findFirstByTransactionIdAndErrorCodeNotNullOrderByIdDesc`, `existsByTransactionId`; `ReservationRepository.findByTransactionId`. `ReservationController`: optional `x-transaction-id` (UUID check, reuse check, 400 20021), arrival time. `ReservationServiceImpl`: the D35-10 checks before `takeLock` and before `accept`. `ReservationTransitionService.move` overload with an error code; call sites `ReservationServiceImpl.java:181,194,208` and `ReconciliationHandler.java:79,93`. `ReservationError`: `PURCHASE_NOT_FOUND(20020, 404)`, `TRANSACTION_ID_REJECTED(20021, 400)`, `PRE_CHECK_TOO_LATE(20999, 503)`. `ReservationHistory` and `ReservationHistoryMapper` (`errorCode`). Migration `V6__history_error_code.sql`. `application.yml`: `reservation.status.retry-after`, `reservation.max-pre-insert`. |
| lib/ticket-api-client | `swagger.json`: the new operation and its model, and the `x-transaction-id` header on `reserveSeat`. `TicketApiClient.getReservationStatus(...)` via `...WithHttpInfo` (the headers are needed); a `reserveSeat` variant with the id that stays within Checkstyle `ParameterNumber` (at most 4, `checkstyle.xml:347`), for example a parameter object. Client contract test (WireMock), including the headers. |
| main-api | `ReservationController`: create the id, pass it, use it in `noAnswer`; the `@ApiResponse` 202 text ("repeat the request to learn it", `:42`) becomes "poll `GET /reservation/{transactionId}`". New status endpoint that reads the header strictly but does not ask core-api (K2), calls ticket-api, and handles `RestClientResponseException` itself: status, body, `Retry-After` and `Cache-Control` passed through for 200, 401, 404 and 503, no journal. `MainApiContractTest`: every `reserveSeat` stub follows the new signature. |
| contract files (user approval) | main-api: `reservation-no-answer.json` (`transactionId` filled; `ContractJson` gets a UUID matcher, today it compares `NON_EXTENSIBLE` only), new `reservation-status-pending.json`, `-confirmed.json`, `-failed.json`, `-not-found.json`. ticket-api: the same four under `contract/ticket/`, plus `reserve-transaction-id-rejected.json`. |
| system-test | `Api.status(...)`; a FaultProxy route from main-api to ticket-api in `Landscape`; new scenarios (step 8). |
| docs | ADR-0014. AsciiDoc: endpoint list, error table, request flow. Frontend brief: §4.2, §4.3 (replace "ask again" with polling; 503 with an id), §4.4, §5.3 (401 while polling), §7 items 4 and 5, §9 acceptance. README endpoint list, Postman collection (new request), `TODO.md` T-35, T-25 plan §2 (one more operation per provider). |
| core-api, partner, journal-api | none |

## 8. Steps

Every build goes through `ticket-build`; the ITs need Docker. Each step is one commit.

1. **ADR-0014** "Read-only purchase status query": D35-1 to D35-10, the chosen variants (with V4 as considered), the contract change of the no-answer 202. The product owner accepts it before step 4.
2. **Migration and error code:**
   - `V6__history_error_code.sql`: one DDL, `lock_wait_timeout = 30`, `ADD COLUMN ERROR_CODE INT NULL COMMENT ...`.
   - The entity, the mapper and the `move` overload; the five call sites.
   - Unit tests per rejecting transition and per code of the 5.2 table, the reconciler's paths included.
   - `ReservationMigrationIT` extended: the column exists, and old rows read null.
3. **ticket-api query:**
   - The repository methods; the service (5.2 mapping, ownership, both lookups always run); the controller; the advice entries; the headers.
   - Unit tests for every row of 5.1 and 5.2, and for `validateStatusToken` (401 without a journal entry, 503 on a core-api outage or an unexpected answer).
   - IT on MySQL: a purchase deleted as `FAILED`, `CANCELLED` or `REFUNDED` is still answered from history, and a legacy `RESERVATION` row without history answers `CONFIRMED`.
4. **Contract files** (approval) and the ticket-api contract tests for the four answers, the token errors and the headers.
5. **Transaction id from main-api, with the D35-10 bound:**
   - ticket-api reads `x-transaction-id` (UUID check, reuse check, 400 20021) and enforces `max-pre-insert`.
   - The client `swagger.json` and `TicketApiClient`.
   - main-api creates and passes the id and fills it in `noAnswer`.
   - Tests:
     - ticket-api contract tests with no header, a valid header, an invalid header and a header that reuses a settled purchase's id;
     - unit tests of both D35-10 checks (the lock is released when the second one fires);
     - the main-api contract test of the no-answer 202 with an id;
     - the client contract test.
6. **main-api query:** the endpoint with its own downstream handling; contract tests for the four answers, the header rejections (401, journaled), ticket-api's 401 and 503 passed through, ticket-api unreachable (→ 500), the headers on 200 and 404, a check that core-api is not called by main-api, and a check that main-api writes no journal entry except for a malformed header.
7. **Docs:** AsciiDoc, frontend brief, README, Postman, `TODO.md`, T-25 plan §2.
8. **System tests:**
   - (a) Lost payment answer, payment paid (s6 setup): 202, then polling ends `CONFIRMED`.
   - (b) Lost payment answer, payment rejected: polling ends `FAILED` with 10101 (the reconciler's error code).
   - (c) Lost hold answer (s14 setup): polling ends `FAILED`, `settled` true, `errorCode` null.
   - (d) No answer from ticket-api (the new FaultProxy route drops the answer): the 202 has an id, and polling ends with the real outcome.
   - (e) ticket-api unreachable before the request (connect refused): the 202 has an id; polling answers 404 20020 throughout; no hold and no payment exist (I35-1).
   - (f) Another user's id: 404 20020.
   - (g) The repeat scenarios s20 and s21 stay green unchanged.
9. **Full `ticket-build all` with Pitest.**

## 9. Relation to other items

- T-25 (contract-first, `/v1`): the new operations go into the main-api and ticket-api specifications, and T-25's §2 inventory and contract-file counts grow by these files. If T-25 starts first, the endpoint is specified there directly with `/v1`.
- T-33 (core-api without caller check): unchanged; the query does not use core-api's `GET /pay`.
- T-18 (integrity violations): unchanged; I35-4 relies on its server-error answer for the crafted concurrent case.
- FEAT-01 `RepeatedRequestAnswer`: unchanged. The documentation stops recommending the repeat.

## 10. Definition of done

- ADR-0014 is accepted, and the contract files are approved.
- Every purchase that `POST /reservation` answered with a `transactionId` (every 202 included) can be queried. The query answers `PENDING` until the outcome is known, then `CONFIRMED` or `FAILED`, with `settled` and, where 5.2 defines one, `errorCode`. This holds for the reconciler's outcomes too.
- A user cannot read another user's purchase: 404 20020, tested on both services.
- A reused or invalid `x-transaction-id` is rejected before anything is stored.
- No `PENDING` row is inserted later than `max-pre-insert` after the request's arrival.
- A query costs one core-api token check and writes one journal entry (I35-2). `Retry-After` is sent on `PENDING` and on 404; `Cache-Control: no-store` on every answer.
- The step 8 scenarios are green; `ticket-build all` with Pitest is green; JaCoCo and Pitest are at least 97% on the new service code.
- The frontend brief and the AsciiDoc describe polling instead of the repeat.

## 11. Decisions

| ID | Question | Proposed default | Decision |
|---|---|---|---|
| Q35-1 | Variant for the no-answer 202 (4.1) | V2 | **V2** (user, 2026-12-09) |
| Q35-2 | New error codes: 20020 (404, purchase not found) and 20021 (400, transaction id rejected, internal) | as proposed | **as proposed** (user, 2026-12-09) |
| Q35-3 | Variant for the failure's error code (4.2) | E1 | **E1** (user, 2026-12-09) |
| Q35-4 | Default poll interval (`Retry-After`) | 5 s | **5 s** (user, 2026-12-09) |
| Q35-5 | `max-pre-insert` and the client's grace window | 120 s and 3 min | **120 s and 3 min** (user, 2026-12-09) |
| Q35-6 | Path of the ticket-api endpoint: `GET /reservation/{transactionId}` or in the style of the existing `/reserve/...` | `GET /reservation/{transactionId}` | **`GET /reservation/{transactionId}`** (user, 2026-12-09) |
| Q35-7 | Token checks per poll (4.3) | K2: one check in ticket-api, one journal entry | **K2** (user, 2026-12-09) |
| Q35-8 | Answer of a pre-check that passes `max-pre-insert` | 503 20999 (as a core-api outage at the token check: nothing stored, try again) | **503 20999 (as a core-api outage at the token check: nothing stored, try again)** (user, 2026-12-09) |

Also decided (user, 2026-12-09): ADR-0014 is written and the contract-file changes are approved before implementation (steps 1 and 4); the MySQL lock-wait and Hikari timeout defaults are out of scope.
