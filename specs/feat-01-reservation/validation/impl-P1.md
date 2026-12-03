# P1 validation: core-api (slice 1)

Date: 2026-12-03. Branch: `feature/feat-01-reservation`. Phase plan: [phases.md](../phases.md), P1. Plan sections: 2.1, 3.2.

## What changed

| Area | Change |
|---|---|
| Migration | `V2__payment_status_and_lock_expiry.sql` (expand only): `PAYMENT.STATUS` (PAID, REJECTED, VOIDED, REFUNDED; existing rows derived from `ERROR_CODE`), `PAYMENT.UPDATED_AT`, `PAYMENT_LOCK.EXPIRES_AT` (existing rows `CREATED_AT + 60 s`), `PAYMENT_LOCK.OWNER`. |
| Configuration | `core-api.payment-lock-ttl: ${PAYMENT_LOCK_TTL:60s}`. |
| Model | `Payment` holds scalar `userId` and `cardId` plus `status` and `updatedAt`; new `PaymentStatus`; `PaymentLock` has `expiresAt` and `owner`; the `payments` collections of `User` and `BankCard` are removed. |
| `/pay` | `PaymentServiceImpl`: a stored row answers its outcome without a lock (replay); otherwise the expiring lock is taken, `PaymentProcessor` checks and debits in one READ COMMITTED transaction (30 s timeout) and stores PAID or REJECTED; the lock is released by its owner in `finally`. A concurrent void that stored the transaction first is answered from the stored row. |
| Lock | `PaymentLockServiceImpl`: own REQUIRES_NEW, READ COMMITTED transaction; deletes the expired lock of the transaction and of the card, inserts with `EXPIRES_AT = NOW() + TTL` and a UUID owner; a unique-key conflict, deadlock or lock timeout answers 10109 (own lock active) or 10110 (card busy). |
| Balance | `BankCardRepository.debit` (`AMOUNT >= ?` conditional) and `credit`; no read-modify-write. |
| Status, void, refund | `PaymentStatusServiceImpl`: `GET /pay/{tx}` (stored status, else `IN_PROGRESS` with an active lock, else `NOT_FOUND`); `POST /pay/{tx}/void` (stores VOIDED when nothing is stored and no lock is active); `POST /pay/{tx}/refund` (`FOR UPDATE`, credit and `REFUNDED` once). Void and refund are journalled (type `PAYMENT`). |
| Errors | `PaymentError` carries its HTTP status; new 409 codes 10107 `PAYMENT_VOIDED`, 10108 `PAYMENT_REFUNDED`, 10109 `PAYMENT_IN_PROGRESS`, 10110 `CARD_PAYMENT_IN_PROGRESS`; `PaymentStatusConflictException` answers 409 with a `PaymentStatusDTO` body. |
| Client | `lib/core-api-client`: `swagger.json` (three paths, 409 on `/pay`, `PaymentStatusDTO`; insertions only), `CoreApiClient.getPaymentStatus`, `voidPayment`, `refundPayment`. |

## V1 results

### M1: `ticket-build all` with Docker

`bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 all`: BUILD SUCCESS, 14 modules, Checkstyle, Enforcer and JaCoCo (97% line and branch) green. Log: `.build-logs/20261203-125656-all.log`.

| Module | Unit | IT | Change against P0 |
|---|---|---|---|
| common | 5 | 0 | |
| journal | 2 | 0 | |
| core-api | 109 | 19 | +37 unit, +11 IT |
| partner | 57 | 9 (2 skipped, `@Disabled`) | |
| journal-api | 4 | 3 | |
| partner-api-client | 8 | 0 | |
| core-api-client | 9 | 0 | +5 |
| ticket-api | 97 | 3 | |
| ticket-api-client | 3 | 0 | |
| main-api | 22 | 1 | |

351 tests run (316 unit, 35 IT), 0 failures, 0 errors, 2 skipped. Checkstyle findings during the work were fixed in the code; no gate was changed.

### M2: scenario tests

`app/core-api/src/test/java/.../it/PaymentScenarioIT.java` (Testcontainers MySQL, full context, MockMvc; the database clock is not mocked).

| Scenario | Test | Asserts |
|---|---|---|
| S2 | `s2ShouldStoreRejectionAndReplayItWhenBalanceIsTooLow` | 10101 first and on replay, balance unchanged, `GET /pay` `REJECTED` 10101, one row, no lock |
| S3 | `s3ShouldStoreRejectionAndReplayItWhenCardBelongsToAnotherUser` | 10100 first and on replay, balance unchanged, `REJECTED` 10100, no lock |
| S7 | `s7ShouldNeverDebitWhenLatePaymentArrivesAfterVoid` | void stores `VOIDED`; the late `/pay` answers 10107 and debits nothing |
| S22 | `s22ShouldRefuseSecondPaymentOfTheCardWithoutStoringItWhileTheFirstRuns` | second transaction of the card answers 10110, stores no row, leaves no lock |
| S22 parallel | `s22ShouldDebitOnlyAcceptedPaymentsWhenPaymentsOfOneCardRunAtOnce` | parallel payments of one card: balance = start - accepted payments, no lock left |
| I8 | `i8ShouldDebitOnceWhenOneTransactionIsSentManyTimesAtOnce` | one transaction sent in parallel: one debit, one row, no lock left |
| S23 | `s23ShouldTakeOverExpiredLockAndVoidTheDeadPaymentWhenInstanceDied` | dead lock (2 s expiry) shows `IN_PROGRESS`, then `NOT_FOUND`; the next payment of the card takes over; void succeeds; the late `/pay` answers 10107 |
| S28 | `s28ShouldKeepBalanceExactWhenRefundComesFirst`, `...WhenPaymentComesFirst`, `...WhenRefundAndPaymentOfOneCardRunAtOnce` | refund and payment of one card in both orders and 10 times in parallel: balance exact, refund applied once |
| I11 | lock count asserted in S2, S3, S22, I8, S23 | the lock is gone after a success and after a rejection |

`CorePersistenceIT` covers the repository queries (insert with the database clock, VOIDED insert, lock TTL, owner-only delete, expired-lock delete).

### M3: contract tests

New contract files in `app/core-api/src/test/resources/contract/core/` (13), asserted by `PaymentContractTest`:

- `pay-voided.json`, `pay-refunded.json`, `pay-in-progress.json`, `pay-card-payment-in-progress.json`
- `payment-status-paid.json`, `payment-status-rejected.json`, `payment-status-in-progress.json`, `payment-status-not-found.json`
- `void-voided.json`, `void-conflict-paid.json`, `void-conflict-in-progress.json`
- `refund-refunded.json`, `refund-conflict-not-found.json`

No existing contract file changed. `CoreApiClientContractTest` has 5 new tests for the three client operations.

### M4: plan conformance review

A reviewer subagent checked plan sections 2.1 and 3.2 rule by rule (`rule -> file:line -> test`), then I checked its findings.

| # | Finding | Severity | Resolution |
|---|---|---|---|
| 1 | Deleting expired locks in one statement over card and transaction could deadlock; a deadlock answered 500 | major | Fixed: two DELETEs in a READ COMMITTED REQUIRES_NEW transaction; deadlock and lock timeout answer 409 (10109/10110) |
| 2 | An unknown card answers 10100 (`USER_CARD_RELATION_MISMATCH`), the plan lists 10103 | minor | Accepted by the product owner (a); plan 7.3 |
| 3 | Void of a `REJECTED` transaction answers 200 `{status: REJECTED, errorCode}`, the plan says `{status: VOIDED}` | minor | Accepted by the product owner (b); plan 7.3 |
| 4 | `unlock` could delete a lock that another request took over after expiry | major | Fixed: `OWNER` column; only the owner deletes its lock |
| 5 | No transaction timeout: a lock could expire while its payment can still commit | major | Fixed: 30 s timeout on `PaymentProcessor.process`, below the 60 s TTL |
| 6 | A replay does not compare the request with the stored row | minor | Accepted residual risk: ticket-api uses a UUID per purchase |
| 7 | Card expiry uses the application clock | nit | Pre-existing; unchanged |
| 8 | `swagger.json`: no 401 on `/pay`, a stale 422 entry | nit | Pre-existing; unchanged (contract-adjacent) |
| 9 | A 401 body carries a null transaction id | nit | Pre-existing; unchanged |
| 10 | 10109/10110 are logged at ERROR and journalled as errors | nit | Accepted; revisit with the ticket-api retry in P3b |
| 11 | `STATUS DEFAULT 'PAID'` remains after the expand migration | minor | Accepted; drop it in a later contract migration once every writer sets the status |

### Backward compatibility

Today's ticket-api calls only `POST /pay` and reads `success`, `errorCode` and `paymentTransactionId`: the answers of the existing paths are unchanged (existing contract files untouched). Changed observable behavior: a concurrent payment of the same card now answers 409 10110 instead of a 500; ticket-api maps it to 20999 as before. The product owner rejected 20999 as the final answer: [TODO.md](../../../TODO.md) T-16. The new paths are not called by ticket-api before P3b.

## Residual risks

- Replay trusts the transaction id (finding 6).
- The lock TTL (60 s) must stay above the processing timeout (30 s); both are configuration and documented in a NOTE at the timeout.
- `STATUS` and `EXPIRES_AT` keep column defaults until a contract migration (finding 11).

## Product owner decisions (2026-12-03)

- **(a)** An unknown card answers 10100 like a card of another user, so a caller cannot find out whether a card exists; 10103 is not used.
- **(b)** A void of a rejected transaction answers 200 `{status: REJECTED, errorCode}`, the stored outcome.
- The 20999 that ticket-api answers for 10110 is not acceptable as the final behavior: [TODO.md](../../../TODO.md) T-16.

Plan section 3.2, the reconciler row of section 5 and the change log are updated (plan version 7.3).

## DoD P1

- [x] V1 passed and recorded here; every finding fixed or accepted by the product owner.
- [x] Existing ticket-api calls to `/pay` still work (expand only).
- [x] New contract files listed in this record.
- [x] Committed.
