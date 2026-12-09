# T-35 plan validation (version 1)

- Date: 2026-12-09
- Subject: [plan.md](plan.md) version 1
- Method:
  - An independent reviewer (subagent) checked every claim of the plan against the code and attacked the design. It saw only the plan and the repository, not this conversation.
  - The author re-checked findings 3, 4, 5 and 9 in the code:
    - `MainApiExceptionHandler.java:49-56`;
    - core-api `TokenValidationController.validate`, which journals every check;
    - `ReconciliationHandler.java:79,93`;
    - the `@RestControllerAdvice(basePackages = ...reservation)` of `ReservationExceptionHandler`.
- Result: every cited file and line was correct. The design had 6 major and 13 lesser gaps. Version 2 of the plan addresses each one as stated below.

| # | Severity | Finding | Resolution in version 2 |
|---|---|---|---|
| 1 | major | The duplicate protection of a main-api-supplied id fails for settled purchases. The `RESERVATION` row is deleted and `RESERVATION_HISTORY.TRANSACTION_ID` is not unique, so a reused id appends a second purchase to the old history. core-api `/pay` and the partner then replay the old transaction. | D35-4: ticket-api rejects a header whose id already has a history row, and an invalid header, with 400 20021 before anything is stored. Test added (step 5). |
| 2 | major | The 3-minute grace window is not an upper bound. Hikari `connectionTimeout`, InnoDB lock waits, Tomcat queueing and GC pauses are not limited, so a `PENDING` row could appear after the client concluded "not started". | New D35-10: ticket-api enforces `reservation.max-pre-insert` (120 s from arrival), checked before the lock and before the `PENDING` insert. Past it, ticket-api stores nothing and answers 503 20999. The grace window is derived from this limit. Tomcat queueing before arrival is named as residual risk. |
| 3 | major | main-api's `handleDownstreamError` copies only status and body: the `Retry-After` and `Cache-Control` headers are lost, and every 404 poll writes an ERROR journal entry. | D35-7 and §7: the main-api status endpoint handles the ticket-api answer itself, without the shared handler. It passes the headers through and writes no journal for 404 20020. ticket-api logs a 404 at info level without a stack trace. |
| 4 | major | I35-2 ignored core-api: core-api journals every token check, so each poll writes two journal rows. | I35-2 reworded, load section extended, new Q35-7 (keep or drop ticket-api's second token check for this read). |
| 5 | major | Reconciler settlements carry known codes (`ReconciliationHandler.java:79` payment rejected, `:93` confirm rejected) but would get a null `errorCode`. These are exactly the lost-answer cases. | D35-6 and §7: both handler paths write `ERROR_CODE`. A step 8 scenario: lost payment answer with a rejected payment ends `FAILED` 10101. |
| 6 | major | 503 20404 with a `transactionId` (hold outcome unknown) leaves the purchase open, but the client rule only covered 202. | §5.3: any answer that carries a `transactionId` is polled, not repeated. Frontend brief row added to the docs step. |
| 7 | minor | `ERROR_CODE` values were incomplete: token rejection at payment (10050, 10051), 10103 to 10107 → 20999, unmapped partner codes → 20999, confirm with 90001 or 90002. | §5.2 lists every value. A token rejection at payment keeps its code; the 200 status of the answer tells it apart from a 401 of the poll. |
| 8 | minor | ticket-api `validateToken` lets core-api outages escape as 500 and throws an NPE on a null result. | The query uses `validatePurchaseToken` (503 20999). |
| 9 | minor | Body shapes depend on the advice. A controller in the `reservation` package gets `ReservationExceptionHandler`'s 7-field body. | New package `status` under `TicketApiExceptionHandler` (`{success, errorCode}`). That advice gets `CoreUnavailableException` and the new `PurchaseNotFoundException`. |
| 10 | minor | A request answered by `RepeatedRequestAnswer` or with 409 20012 stores nothing under main-api's id, so 404 does not mean "you own nothing here". | §5.3: 404 means "this request started nothing"; the client refreshes the seat view. |
| 11 | minor | `settled: false` can last until an operator acts (partner refuses the cancel with 90011, refund refused with 409). | §5.2 defines `settled`. The client stops polling at `FAILED`. `Retry-After` is sent only on `PENDING` and on 404. |
| 12 | minor | The system test has no fault proxy between main-api and ticket-api. | §7 and step 8: a FaultProxy route main-api → ticket-api. |
| 13 | minor | Silently replacing an invalid header hides bugs. | Merged into 1: 400 20021. |
| 14 | minor | §6 described the duplicate case wrongly: the lock insert's unique key answers 500 without a code. | Merged into 1. |
| 15 | minor | Missing touchpoints: main-api `@ApiResponse` 202 text, frontend brief §7 and §9, `ContractJson` UUID matching, `MainApiContractTest` stubs of `reserveSeat`, `...WithHttpInfo` for headers, Checkstyle `ParameterNumber` (at most 4), a 401 while polling. | Added to §7 and §5.3. |
| 16 | nit | Timing side channel: an unknown id and a foreign id cost a different number of queries. | §5.1: both lookups always run. |
| 17 | nit | A foreign-id query leaves no trace. | Logged at info level (user, id), no journal. |
| 18 | nit | `Retry-After` was missing on 404 during the grace window. | D35-7. |
| 19 | minor | Variant missing: query by `(userid, eventid, seatcode)`. | Added as V4, with its weakness: it cannot tell a never-stored request from an earlier failed attempt. |

Unverified by the reviewer: the MySQL `innodb_lock_wait_timeout` and Hikari defaults (nothing overrides them in `application.yml`). Version 2 does not depend on their values: D35-10 bounds the phase in code.
