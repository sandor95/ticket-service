# P3a validation: ticket-api foundation (slice 3, part a)

Date: 2026-12-03. Branch: `feature/feat-01-reservation`. Phase plan: [phases.md](../phases.md), P3a. Plan sections: 1 (database clock, `UPDATED_AT`), 2.3, 3.4 (`RESERVATION_HISTORY`), 4 (conditional update rule only), 5 (stale-lock deletion, `RECONCILIATION` journal type), 10.4; invariants I5, I12.

## What changed

| Area | Change |
|---|---|
| Migration | `V2__reservation_status_history_and_lock_owner.sql` (expand only): `RESERVATION.CARD_ID`, `AMOUNT`, `CURRENCY`, `EVENT_NAME`, `EVENT_START`, `EVENT_END`, `HOLD_EXPIRES_AT` (`TIMESTAMP(3)`), `PARTNER_RESERVATION_ID`, `ATTEMPTS`, `VERSION`, `CREATED_AT`, `UPDATED_AT` (`TIMESTAMP(3)`, database default), index (`STATUS`, `UPDATED_AT`); rows of the old flow (`STATUS = 'NEW'`) become `CONFIRMED`; new table `RESERVATION_HISTORY`; index on `RESERVATION_LOCK.CREATED_AT`. Column sizes follow the source columns (partner currency 255, event title 200). |
| Statuses | `ReservationStatus`: `PENDING`, `HELD`, `PAID`, `CONFIRMED`, `CANCELLING`, `REFUND_PENDING`, and `FAILED`, `CANCELLED`, `REFUNDED` (history only, the row is deleted); the allowed transitions are exactly plan 10.4. |
| Transitions | `ReservationTransitionService`: `accept` inserts `PENDING` with history `null -> PENDING` `request accepted`; `move` refuses a transition outside 10.4, otherwise runs one conditional update (or delete for a terminal failure) on the read status and `VERSION`, with `VERSION + 1` and `UPDATED_AT` from the database clock, and writes the history row in the same transaction. If no row changes, it throws `ReservationConflictException` and writes nothing (P3b answers 202 20999). Status, hold expiry, partner reservation id, attempts and version are `updatable = false` in the entity, so a dirty managed entity cannot overwrite another writer's change. |
| Reasons | `ReservationReasons`: the `RESERVATION_HISTORY` texts of plan 3.4. |
| Purchase lock | `unlock` deletes by the owning transaction id only; `releaseStaleLocks(minAge)` deletes locks with `CREATED_AT < NOW() - minAge` (database clock on both sides); `CREATED_AT` comes from the column default (was the application clock). The reconciler (P3c) calls the cleanup. |
| Old flow | `ReservationServiceImpl.reserve` unchanged until the row is saved; it now stores card, amount, currency, event data and the partner reservation id through `confirmWithoutHold` (`CONFIRMED`, history `null -> CONFIRMED` `reserved without hold`, see D1). `ReservationGateway` is removed. Answers unchanged. |
| Journal | `JournalType.RECONCILIATION` in `lib/journal`; journal-api stores the type as a string (`VARCHAR(255)`). |

## V3a results

### M1: `ticket-build all` with Docker

`bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 all`: BUILD SUCCESS, Checkstyle, Enforcer and JaCoCo (97% line and branch) green. Log: `.build-logs/20261203-161626-all.log`.

| Module | Unit | IT | Change against P2 |
|---|---|---|---|
| common | 5 | 0 | |
| journal | 2 | 0 | |
| core-api | 109 | 19 | |
| partner | 105 | 25 (2 skipped, `@Disabled`) | |
| journal-api | 5 | 3 | +1 unit |
| partner-api-client | 12 | 0 | |
| core-api-client | 9 | 0 | |
| ticket-api | 191 | 27 | +94 unit (81 of them the status-pair matrix), +24 IT |
| ticket-api-client | 3 | 0 | |
| main-api | 22 | 1 | |

538 tests run (463 unit, 75 IT), 0 failures, 0 errors, 2 skipped.

### Transition and lock tests

| Requirement | Test | Asserts |
|---|---|---|
| 10.4 allowed and refused transitions | `ReservationStatusTest.shouldAllowExactlyThePlannedTransitions` | all 81 status pairs against the plan's diagram |
| Every allowed transition writes one history row with its reason | `ReservationTransitionIT.shouldWriteOneHistoryRowWithTheReasonForEveryPlannedTransition` (12 cases: the 10 transitions with every reason of 3.4) | one new row `from|to|reason`; the row has the target status and version, or is deleted for `FAILED`, `CANCELLED`, `REFUNDED` |
| Refused transition | `ReservationTransitionIT.shouldRefuseTransitionsThePlanDoesNotAllowAndChangeNothing`, `ReservationTransitionServiceTest` | `IllegalStateException`; row and history unchanged |
| Stored values, database clock | `shouldStoreTheHoldExpiryAndThePartnerReservationIdWithTheirStatus` | hold expiry with milliseconds, partner reservation id; `UPDATED_AT` set by the database |
| I12: slower writer stops | `shouldStopTheSlowerWriterThatReadAnOlderVersion` | `ReservationConflictException`; status, version and history of the faster writer only |
| I12: two parallel writers from one version | `shouldLetOnlyOneOfTwoParallelWritersMoveTheRowFromTheSameVersion` | one conflict, one `HELD -> ...` history row, version 2 |
| I12: dirty managed entity | `shouldNotLetDirtyManagedEntityOverwriteTheChangeOfAnotherWriter` | the other writer's `CANCELLING` stays; the managed entity's move is a conflict |
| Terminal failure frees the seat key | `shouldFreeTheSeatKeyWhenTheReservationEndsInFailure` | a new `PENDING` row for the same seat |
| `CONFIRMED` keeps the seat key | `shouldKeepTheSeatKeyOfConfirmedReservation` | second insert refused (`UQ_EVENT_SEAT`), no history row for it |
| Lock owner | `ReservationLockIT.shouldReleaseTheLockOnlyForItsOwner`, `shouldLetTheUserLockAgainAfterTheStaleLockWasReleased` | a foreign or late unlock leaves the current owner's lock |
| Stale lock found by the cleanup | `ReservationLockIT.shouldReleaseOnlyLocksOlderThanTheReconcilerMinimumAge` | 181 s old: deleted; 170 s old and fresh: kept (`RECONCILER_MIN_AGE` 3 min) |
| Migration of old rows | `ReservationMigrationIT.shouldKeepTheReservationsOfTheOldFlowAsConfirmedSales` | V1 row `NEW` becomes `CONFIRMED`, version 0, attempts 0; existing locks kept |
| Old flow on the new model | `ReservationServiceImplTest.shouldStoreThePaidSaleWithItsPaymentAndEventDataAsConfirmed` | all stored columns |
| `RECONCILIATION` type | `QueueListenerContractTest.shouldReadTheReconciliationJournalType` | journal-api reads the new type |

### M3: contract tests

No contract file changed. `ReservationContractTest` changed only its Java fixture (`status(ReservationStatus.CONFIRMED)` instead of the string `"NEW"`); the controller does not expose the status.

### M4: plan conformance review

A reviewer subagent checked plan sections 1, 2.3, 3.4, 4 (conditional update), 5 (lock cleanup, journal type), 10.4 and the invariants I5, I7, I12 rule by rule (`rule -> file:line -> test`). I checked its findings.

| # | Finding | Severity | Resolution |
|---|---|---|---|
| r1 | The entity had setters on status and version: a caller that loads a managed row, sets the hold expiry and calls `move` flushes an unconditional full-row update first and overwrites another writer's change (lost update, I12) | major | Fixed: status, hold expiry, partner reservation id, attempts and version are `updatable = false`; test with a managed entity |
| r2 | `accept` inside an outer transaction: a `UQ_EVENT_SEAT` violation marks it rollback-only | minor | Fixed by contract: `IMPORTANT` note that `accept` runs without an outer transaction (P3b) |
| r3 | Rolling deploy across V2: an old pod keeps writing `NEW`, which the new mapping cannot read | minor | Accepted: deployment rule D3 |
| r4 | Old flow stores more columns after the payment; an oversized value fails after the debit (the old transaction still spans the remote calls until P3b) | minor | Fixed: column sizes follow the source columns; the old flow ends in P3b |
| r5 | Three reasons had no test | minor | Fixed: 12 parameterized cases cover every reason |
| r6 | `HOLD_EXPIRES_AT` in whole seconds would round the partner's expiry | nit | Fixed: `TIMESTAMP(3)` |
| r7 | `move` changes the in-memory status even if an outer transaction rolls back later | nit | Accepted: callers run without an outer transaction (I7) |
| r8 | Test lines over 130 characters | nit | Fixed (Checkstyle covers tests) |
| r9 | Plan 3.4 writes `* -> CANCELLING`; 10.4 allows it only from `PENDING` and `HELD` | nit | Fixed: plan 3.4 aligned (D4) |

## Deviations accepted by the product owner

- **D1** The old flow writes `null -> CONFIRMED` with the reason `reserved without hold` (not a 10.4 transition) until P3b replaces it, as `/reserve` does at the partner (P2 decision (a)).
- **D2** Rows of the old flow migrate from `NEW` to `CONFIRMED` without a `RESERVATION_HISTORY` row; their `CREATED_AT` and `UPDATED_AT` become the migration time and their card, price and event columns stay empty.
- **D3** V2 and the new ticket-api version must be deployed with no old ticket-api pod running (stop all, migrate, start), because an old pod writes `STATUS = 'NEW'`. journal-api must run the new `lib/journal` before ticket-api writes `RECONCILIATION` entries (P3c).
- **D4** Plan 3.4: `* -> CANCELLING` reads as `PENDING or HELD -> CANCELLING`, as in 10.4.

Product owner decisions (2026-12-03): D1 to D4 accepted. Plan section 3.4 and the change log are updated (plan version 7.5).

## Residual risks

- `releaseStaleLocks` is not scheduled yet; until P3c a crashed request's lock blocks that user and event (as before P3a).
- The transition service is not used by the request flow yet (P3b); its rules are verified by the tests above only.

## DoD P3a

- [x] V3a passed and recorded here; deviations D1 to D4 accepted by the product owner.
- [x] No client-visible change yet; all contract tests unchanged.
- [ ] Committed.
