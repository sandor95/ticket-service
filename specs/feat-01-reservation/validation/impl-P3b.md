# P3b validation: ticket-api request flow and main-api answers (slice 3, part b)

Date: 2026-12-03. Branch: `feature/feat-01-reservation`. Phase plan: [phases.md](../phases.md), P3b. Plan sections: 1 (client timeouts, database clock), 3.3, 3.4, 3.5, 4 (steps 1 to 9); invariant I7.

## What changed

| Area | Change |
|---|---|
| Token check (step 1) | `CommonService.validatePurchaseToken`: only `FAILURE` with 10050 or 10051 is a 401 (journaled); core-api unreachable or any other answer is 503 20999 without `transactionId` (`CoreUnavailableException`). Event queries keep `validateToken`. |
| Pre-check (step 1) | Event and seat from the partner; started when `start <= NOW()` of the database (`DatabaseClock`); the partner's `reserved` flag is ignored; price, currency, event name, start and end are stored on the row. Every pre-check failure answers without `transactionId`. |
| Flow (steps 2 to 9) | `ReservationServiceImpl` (no transaction, `NOT_SUPPORTED`): purchase lock (409 20012 without `transactionId`), `PENDING` insert, hold, pay, confirm, each with its own short transaction through `ReservationTransitionService`; a version conflict answers 202 20999. The lock is released in `finally`. |
| Repeated request (step 3) | `RepeatedRequestAnswer`: on `UQ_EVENT_SEAT` the existing row decides: another user 400 20010 without `transactionId`; `CONFIRMED` 200 with the row's data; `HELD`, `PAID` 202 20999; `REFUND_PENDING` 400 20010; `PENDING`, `CANCELLING` 409 20012; the earlier row's `transactionId` for the same user. |
| Classification (3.3) | `RemoteCall.classify` with the rejection tables of `SeatGateway` (hold, confirm, cancel) and `PaymentGateway` (pay, refund); everything else is unknown. |
| Settlement (steps 7, 8) | `ReservationSettlement.cancel` and `refund`: success settles the row (`CANCELLED`, `REFUNDED`); a definite refusal (cancel 409 90011, refund 409) stays for an operator with an `ERROR` journal entry; unknown stays for the reconciler (P3c). |
| Answers (3.5) | New error codes 20012 (409), 10110 (409), 20999 as 202 (pending) and 503 (core-api not available). `ReservationController` builds the 200 answer from the row. |
| Client timeouts (1) | core-api client: connect 10 s, read 30 s (`core-api.connect-timeout`, `core-api.read-timeout`; it had none). main-api's ticket-api client: connect 10 s, read 300 s. |
| HTTP transport | core-api and ticket-api clients use the JDK `HttpClient` pinned to HTTP/1.1 instead of `HttpURLConnection` (D5). |
| main-api | Passes ticket-api's status through (202 kept); no answer (connection error, timeout, 5xx without a numeric `errorCode`) is 202 20999 without `transactionId`. |
| Old flow | ticket-api no longer calls the partner's `/reserve`; `confirmWithoutHold` and the reason `reserved without hold` of ticket-api are removed (the partner endpoint stays until P4). |

## V3b results

### M1: `ticket-build all` with Docker

`bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 all`: BUILD SUCCESS, Checkstyle, Enforcer and JaCoCo (97% line and branch) green. Log: `.build-logs/20261203-175901-all.log`. After the review, the gateway tests got the remaining codes of the 3.3 tables (F2); ticket-api unit tests rerun green (264).

| Module | Unit | IT | Change against P3a |
|---|---|---|---|
| common | 5 | 0 | |
| journal | 2 | 0 | |
| core-api | 109 | 19 | |
| partner | 105 | 25 (2 skipped, `@Disabled`) | |
| journal-api | 5 | 3 | |
| partner-api-client | 12 | 0 | |
| core-api-client | 12 | 0 | +3 (401 body, timeout, refused connection) |
| ticket-api | 264 | 40 | +73 unit, +13 IT (`ReservationFlowIT`) |
| ticket-api-client | 5 | 0 | +2 (202 kept, 401 body) |
| main-api | 32 | 1 | +10 |

639 tests (551 unit, 88 IT), 0 failures, 0 errors, 2 skipped.

### M2: scenario tests (`ReservationFlowIT`)

ticket-api with Testcontainers MySQL; core-api and partner are WireMock stubs; partner read timeout 1 s, core read timeout 2.5 s (scaled).

| Scenario | Test | Asserts |
|---|---|---|
| S1 | `s1ShouldHoldPayConfirmAndAnswerTheSale` | 200 with the row's event data; `CONFIRMED`; history `PENDING, HELD, PAID, CONFIRMED`; lock released |
| S2, S3, S15, S22 | `s2s3s15s22ShouldCancelTheHoldAndAnswerThePaymentRejection` | 400 10101, 400 10100, 401 10051, 409 10110 with `transactionId`; cancel sent with `payment rejected <code>`; row deleted (`CANCELLED`, `seat released`); no confirm |
| S5 | `s5ShouldAnswerSeatReservedWithoutTransactionIdToTheSecondBuyer` | second buyer 400 20010 without `transactionId`; one hold, one payment |
| S13 | `s13ShouldStopTheDoubleClickAtThePurchaseLock` | second click 409 20012 without `transactionId` while `/pay` is open; first 200; one payment |
| S14 | `s14ShouldKeepThePendingRowAndAnswerPartnerNotAvailableWhenTheHoldAnswerIsLost` | 503 20404 with `transactionId`; row stays `PENDING`; no payment; lock released |
| S16 | `s16ShouldRejectStartedEventBeforeStoringAnything` | 400 20011 without `transactionId`; no row; no hold |
| S19 | `s19ShouldDeleteTheRowAndAnswerSeatReservedWhenTheHoldIsRejected` | 400 20010 with `transactionId`; history `PENDING -> FAILED` `hold rejected 90010`; no payment |
| S20 (request part) | `s20ShouldAnswerPendingUntilTheEarlierPurchaseIsConfirmed` | `/pay` timeout 202 20999; repeat 202 20999 with the same `transactionId`; after the row is settled to `CONFIRMED`, repeat 200 with the first `transactionId` and the row's event data; one payment |
| S21 (request part) | `s21ShouldAnswerPurchaseInProgressWithTheEarlierTransactionWhileItIsPending` | 503 20404; repeat 409 20012 with the first `transactionId`; one hold |
| I7 | `i7ShouldCommitTheHeldRowBeforeThePaymentCall` | while `/pay` is open, another connection reads the row (`HELD`) and the lock with `FOR UPDATE NOWAIT`: no transaction holds them |

The settling parts of S20 and S21 (reconciler) follow in P3c.

### M3: contract tests

No existing contract file changed. New files (approved by the product owner on 2026-12-03):

| File | Answer |
|---|---|
| `app/ticket-api/.../contract/ticket/reserve-pending.json` | 202 `{success:false, errorCode:20999, transactionId}` |
| `.../ticket/reserve-purchase-in-progress.json` | 409 20012 without `transactionId` |
| `.../ticket/reserve-card-payment-in-progress.json` | 409 10110 with `transactionId` |
| `.../ticket/reserve-core-unavailable.json` | 503 20999 without `transactionId` |
| `app/main-api/.../contract/main/reservation-pending.json` | 202 20999 passed through |
| `.../main/reservation-no-answer.json` | 202 20999 without `transactionId` |

`lib/ticket-api-client/swagger.json`: the reserve operation documents 202, 409 and 503.

### M4: plan conformance review

A subagent reviewed sections 1, 3.3, 3.5 and 4 against the code (`rule -> file:line -> test`): every rule has code and a test; no transaction spans a remote call; the classification sets match 3.3; no blocker or major finding.

| ID | Severity | Finding | Status |
|---|---|---|---|
| r1 | major (found by the tests) | `Set.of(...).contains(null)` threw `NullPointerException` for an error answer without a code (`RemoteCall`, token check): 500 instead of unknown or 503 | fixed, tested |
| r2 | major (found by the tests) | `HttpURLConnection` drops the body of a 401 to a streamed POST: `/pay` 401 10051 became unknown (202), main-api lost the 10050 or 10051 of `/reserve` | fixed (D5), tested |
| r3 | major (found while writing the tests) | core-api client had no timeouts; a hanging `/pay` blocked the request forever | fixed, tested |
| F2 | minor | gateway tests covered only some codes of the 3.3 tables | fixed |
| F1 | minor | a pre-check partner answer that is neither 5xx, connection error nor a known 900xx code (2xx with unparsable body, 404 without code) escapes as 500; main-api answers 202 although nothing was stored | to fix: `TODO.md` T-17 |
| F3 | minor | an exception of `unlock` in `finally` replaces the decided answer (500, then 202 from main-api); the lock stays for the reconciler | to fix: `TODO.md` T-20 (log the error, keep the answer) |
| F4 | minor | every `DataIntegrityViolationException` of the `PENDING` insert is read as a repeated request; another violation answers 409 20012 forever | to fix: `TODO.md` T-18 |
| F5 | nit | `/pay` 409 10107 (voided) writes `payment rejected 10107`; 3.4 also has `payment voided` | to fix: `TODO.md` T-21 |
| F6 | nit | no test asserts the default timeouts from `application.yml` (core 10 s / 30 s, main-api 300 s) | not tracked (product owner) |
| F7 | nit | a repeated request answered 200 writes a second `SEAT_RESERVATION` journal entry | accepted: the repeat leaves a trace in the journal |
| F8 | minor, not reproduced | the purchase lock insert runs `SERIALIZABLE`; three parallel inserts of the same key can deadlock on MySQL, which Spring reports as a locking failure, not a duplicate: 500 instead of 409 20012 | to investigate: `TODO.md` T-19 |

## Deviations for the product owner

Decided by the product owner on 2026-12-03: D1 to D5 accepted (plan version 7.6); D6 as noted in its row.

| ID | Deviation | Proposal |
|---|---|---|
| D1 | If the existing row disappears between the refused insert and its read, the repeated request answers 409 20012 without `transactionId` | accept |
| D2 | Rows of the old flow (migrated `CONFIRMED`) answer a repeated request with 200 and empty event data | accept |
| D3 | The stricter token rule (503 20999 for any other answer) applies to the purchase only; event queries keep their answers | accept |
| D4 | Plan 3.4: remove the row `null -> CONFIRMED` `reserved without hold` (the old ticket-api flow is gone); change log 7.6 | accept |
| D5 | core-api and ticket-api clients use the JDK `HttpClient` (HTTP/1.1) instead of `HttpURLConnection`; the partner client keeps `HttpURLConnection` (its 401 is mapped by status) | accept |
| D6 | F1, F3 to F8 go to `TODO.md` as open findings instead of being fixed in P3b | F1, F4: to fix (T-17, T-18); F8: to investigate (T-19); F3, F5: to fix (T-20, T-21); F6: not tracked; F7: accepted |

## DoD

- [x] V3b passed and recorded here.
- [x] Changed and new contract files of ticket-api and main-api approved.
- [x] Committed.
