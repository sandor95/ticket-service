# P3c validation: ticket-api reconciler (slice 3, part c)

Date: 2026-12-03. Branch: `feature/feat-01-reservation`. Phase plan: [phases.md](../phases.md), P3c. Plan sections: 1 (reconciler values, job lock), 3.3, 3.4, 4 (steps 6 to 8), 5; invariants I2, I10, I12.

## What changed

| Area | Change |
|---|---|
| Job (5) | `ReconcilerJob`: `@Scheduled` every `reconciler.interval` (60 s), ShedLock `ticket-api-reconciler` (`lockAtMostFor` 10 min, `lockAtLeastFor` 30 s) on the new `SHEDLOCK` table (`V3__reconciler_job_lock.sql`), database time (`usingDbTime()`). |
| Round (5) | `Reconciler.runRound`: deletes purchase locks older than `reconciler.min-age` (3 min), takes up to `reconciler.batch-size` (50) non-terminal rows with `UPDATED_AT` older than the min age (strict, `NOW(3)`), oldest first, stops taking rows after `reconciler.round-budget` (8 min). |
| Attempt (5) | `ReservationTransitionService.countAttempt`: `ATTEMPTS + 1`, `VERSION + 1`, `UPDATED_AT`, conditioned on the read status and `VERSION`; a row another writer moved is skipped. From `reconciler.alert-attempts` (20) on, every round writes an `ERROR` journal entry for the row. |
| Actions (5) | `ReconciliationHandler`: `PENDING` cancel (`hold outcome unknown`); `HELD` payment status (`PAID` confirm, `REJECTED` and `VOIDED` cancel, `NOT_FOUND` void, `IN_PROGRESS` and unknown wait, `REFUNDED` `ERROR` entry); `PAID` confirm (rejection: refund); `CANCELLING` cancel with the reason of the last move to `CANCELLING`; `REFUND_PENDING` refund. |
| core-api client use (3.2, 3.3) | `PaymentGateway.status` (`GET /pay/{tx}`) and `voidPayment` (`POST /pay/{tx}/void`; 409 with `status` `PAID` is a paid payment, any other answer unknown). `RemoteErrorCode.readStatus` reads the `status` of an error body. |
| Settlement | `ReservationSettlement.cancel` and `refund` report whether this call settled the row, so the reconciler journals only its own moves. |
| Journal (5) | `ReconciliationJournal`: one `RECONCILIATION` entry per status change of the reconciler, `ERROR` entries for alerts (also logged as errors). |
| Dependencies | ticket-api: `shedlock-spring`, `shedlock-provider-jdbc-template` (root `shedlock.version`, as the partner). |

## V3c results

### M1: `ticket-build all` with Docker

`bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 all`: BUILD SUCCESS; Checkstyle, Enforcer and JaCoCo (97% line and branch per class) green. Log: `.build-logs/20261203-184857-all.log`. After the plan review, three integration tests were added to `ReconcilerIT` (F2, F3); the class ran green again (16 tests, log `.build-logs/20261203-185405-it.log`). After D6, the ticket-api tests ran again: 311 unit (`.build-logs/20261203-192306-unit.log`) and 58 IT (`.build-logs/20261203-192138-it.log`), green.

| Module | Unit | IT | Change against P3b |
|---|---|---|---|
| common | 5 | 0 | |
| journal | 2 | 0 | |
| core-api | 109 | 19 | |
| partner | 105 | 25 (2 skipped, `@Disabled`) | |
| journal-api | 5 | 3 | |
| partner-api-client | 12 | 0 | |
| core-api-client | 12 | 0 | |
| ticket-api | 311 | 58 | +47 unit, +18 IT (`ReconcilerIT` 16, `ReconcilerTwoInstancesIT` 2) |
| ticket-api-client | 5 | 0 | |
| main-api | 32 | 1 | |

704 tests (598 unit, 106 IT), 0 failures, 0 errors, 2 skipped.

### M2: scenario tests (`ReconcilerIT`)

ticket-api with Testcontainers MySQL; core-api and partner are WireMock stubs (as in V3b). The scheduled round is off in the tests; each test runs `Reconciler.runRound()` and ages its rows past `RECONCILER_MIN_AGE` instead of waiting. Rows a request cannot reach (crash, manual change) are written directly. Every scenario that ends settled asserts I10: no row outside `CONFIRMED` and no purchase lock left.

| Scenario | Test | Asserts |
|---|---|---|
| S6, S20 (settling) | `s6s20ShouldConfirmThePaidPaymentWhoseAnswerWasLostAndAnswerTheRepeatWithTheSale` | `/pay` timeout 202; core reports `PAID`; `HELD -> PAID` `payment found paid`, `PAID -> CONFIRMED`; repeat 200 with the first `transactionId`; one confirm; one `RECONCILIATION` entry for the confirm (I2: debit ends in a sale) |
| S7 | `s7ShouldVoidTheLostPaymentAndReleaseTheSeat` | core `NOT_FOUND`, void `VOIDED`; `HELD -> CANCELLING` `payment voided`, `CANCELLED` `seat released`; row deleted |
| S8 | `s8ShouldReleaseTheStaleLockAndCancelTheHoldWithoutPayment` | stale purchase lock deleted; void, cancel, row deleted |
| S9 | `s9ShouldConfirmTheHeldRowWhosePaymentIsPaid` | `HELD -> PAID -> CONFIRMED` |
| S10, S26 | `s10s26ShouldRefundWhenThePartnerRefusesTheConfirm` (90010, 90090) | `PAID -> REFUND_PENDING` `confirm rejected <code>`, `REFUNDED` `payment refunded`; one refund (I2: debit ends refunded) |
| S11 | `s11ShouldKeepThePaidRowWhileThePartnerIsDownAndConfirmItLater` | confirm 503: stays `PAID`; a round right after leaves the row (min age); after the min age `CONFIRMED`, `ATTEMPTS` 2 |
| S12 | `s12ShouldFinishTheCancelWithThePaymentRejectionReasonWhenThePartnerIsBack` | request: `/pay` 400 10101, cancel 503, row `CANCELLING`; round: cancel 503, stays; round: `NOTHING_TO_CANCEL`, `CANCELLED` `nothing to release`; all three cancels carry `payment rejected 10101` |
| S17 | `s17ShouldRetryTheFailedRefund` | refund 503: stays `REFUND_PENDING`; next round `REFUNDED`; one confirm, two refunds |
| S21 (settling) | `s21ShouldReleaseThePendingRowSoTheRepeatBuysAnew` | hold timeout 503 20404; round: `PENDING -> CANCELLING` `hold outcome unknown`, `CANCELLED`; repeat 200 with a new `transactionId` |
| S29 | `s29ShouldReportTheRefusedCancelInEveryRoundAndKeepTheRow` | cancel 409 90011 in two rounds: row stays `CANCELLING`, one `ERROR` entry per round, reason from history sent |
| Alert | `shouldAlertWhenTheRowReachesTheAttemptThreshold` | 20th attempt: `ERROR` entry `still PAID after 20 reconciliation attempts` |
| Min age | `shouldLeaveRowsYoungerThanTheMinimumAge` | a fresh row is not touched, no journal entry |
| Selection | `shouldSelectTheOldestDueRowsUpToTheBatchSize` | real query: oldest first, batch limit, young row left out |
| I10 lock | `i10ShouldKeepThePurchaseLockYoungerThanTheMinimumAge` | a lock younger than the min age stays |
| I12 request | `i12ShouldAnswerPendingWhenTheReconcilerTookTheRowOverDuringThePayment` | while `/pay` is open, the reconciler claims the row and confirms it; the request's `HELD -> PAID` finds no row and answers 202 20999; one confirm |

### M5: two instances (`ReconcilerTwoInstancesIT`)

Pod `A` is the test context, pod `B` a second application context on the same database and stubs; five aged `PAID` rows, each confirm answered after 200 ms.

| Scenario | Test | Asserts |
|---|---|---|
| S24 | `m5s24BothInstancesStartingTheJobAtOnceShouldRunOneRoundThatConfirmsEachRowOnce` | both jobs start at once: one round log line, each row confirmed once, one `PAID -> CONFIRMED` per row |
| I12 | `i12RoundsRunningAtOnceWithoutTheJobLockShouldStillMoveEachRowOnce` | both rounds called directly (no job lock): handled counts add up to 5, each row confirmed once (the version-checked attempt claim) |

### M4: plan conformance review

A subagent reviewed section 5 (and the related parts of 1, 3.3, 3.4, I2, I10, I12) against the code (`rule -> file:line -> test`): every rule has code and a test; the claim of a row happens before any remote call; the reasons match 3.4; the end states of simulation round 7 match the test assertions. No blocker or major finding.

| ID | Severity | Finding | Status |
|---|---|---|---|
| F1 | minor (fixed by D6) | Plan 1 says a round always ends before the job lock's `lockAtMostFor`; with the 8 min budget, a row taken just before 8 min can need 4 remote calls of 40 s, so the round can end at about 10 min 40 s, after the 10 min `lockAtMostFor`, and another instance may start a round alongside it. Rows stay safe (the version-checked claim), "one round at a time" (I12) does not | D6 |
| F2 | minor | no integration test of a request racing the reconciler on the same row | fixed: `i12ShouldAnswerPendingWhenTheReconcilerTookTheRowOverDuringThePayment` |
| F3 | minor | selection order and batch limit on the real query, and a young lock being kept, were not tested | fixed: two tests |
| F4 | minor | journal entries are written after the status change and `JournalService.save` swallows publishing errors: a crash or broker outage in between loses the `RECONCILIATION` or alert entry (the status change is safe) | D7 |
| F5 | nit | core-api `REJECTED` without a code would write `payment rejected null` (core-api always stores a code, 3.2) | accept |
| F6 | nit | the S24 test relies on the first round outlasting the other instance's lock attempt (5 × 200 ms) | accept |
| F7 | nit | the alert of the 20th attempt is written before the row is handled, so a row settled in that round still gets one `ERROR` entry (as plan 5 says) | accept |

## M6: compose smoke

Infrastructure from `tools/docker-compose.yml` started as a separate compose project (`-p ts-smoke`, own container names, empty database), so the local development database stayed untouched; removed afterwards (`down -v`). The five services from the `all` build, Java 25; core-api and partner with `local`. ticket-api with scaled reconciler values: `min-age` 20 s, `interval` 10 s, `initial-delay` 10 s, `lock-at-least-for` 0 s. Requests through main-api.

| Step | Call or event | Result |
|---|---|---|
| Start | empty database, first start | each service migrated its schema (ticket-api `V1` to `V3`); a later restart: `up to date` |
| Hold answer lost | event 5 `S8` and event 4 `S1`, user 2000 (a test proxy in front of the partner reset the connection after the hold) | 503 20404 with `transactionId`; partner seats held; rows `PENDING`; locks released |
| Reconciler, partner unreachable | rounds | `PENDING -> CANCELLING` `hold outcome unknown`, cancel unknown, rows stay `CANCELLING` (`ATTEMPTS` up to 9); `RECONCILIATION` entries |
| Success | event 5 `S7`, user 2000, `C0002` | 200 with event data; `CONFIRMED`, history `PENDING, HELD, PAID, CONFIRMED`; partner `S7` sold; payment `PAID`; balance 2000 -> 500 |
| Repeat | same request | 200 with the same `transactionId` |
| Rejected payment | event 4 `S2` (4500 > 500), user 2000 | 400 10101 with `transactionId`; payment `REJECTED` 10101; `HELD -> CANCELLING` `payment rejected 10101`, `CANCELLED` `seat released`; partner `S2` free (the known defect of the old flow is gone) |
| ticket-api killed | the instance holding the job lock | the restarted instance ran no round until the lock's `lockAtMostFor` (10 min) passed; first round 2 s after `LOCK_UNTIL` (S25 behavior) |
| Partner stopped | event 5 `S9`, user 12000 | 503 20404 without `transactionId`; no row, no lock, no payment |
| Partner stopped, reconciler | rounds | cancel unknown, rows stay `CANCELLING` |
| Partner started | next round | both rows `CANCELLING -> CANCELLED` `seat released`, rows deleted, partner seats free; no purchase lock left |

Journal: `TOKEN_VALIDATION`, `PAYMENT`, `SEAT_RESERVATION`, `RECONCILIATION` and `ERROR` entries from CORE-API, TICKET-API and MAIN-API.

Not covered by the smoke: a partner outage exactly at confirm (S11). The test proxy could not forward the partner client's chunked `POST` bodies, so it was dropped; S10, S11 and S26 are covered by `ReconcilerIT`.

## Observations

- Services started by hand on this machine need `-Djdk.net.unixdomain.tmpdir=C:/temp/jdk-uds` (non-ASCII user home), like the build: without it every service stops at start (`Unable to establish loopback connection`). Recorded in `knowledge/environment/local-toolchain.md`.
- A killed instance's job lock pauses the reconciler of every instance for up to `lockAtMostFor` (10 min); this is the designed behavior (S25) and matches I10's bound only with that pause added.

## Deviations for the product owner

Decided by the product owner on 2026-12-03: D1 to D7 accepted (plan version 7.7); D6 applied (`reconciler.round-budget` `PT7M`), D7 not tracked in `TODO.md`.

| ID | Deviation | Proposal |
|---|---|---|
| D1 | The attempt claim also increments `VERSION` (plan 5 names `ATTEMPTS` and `UPDATED_AT`): the reconciler takes the row over, and a request that read the earlier version stops at its next move (202 20999) | accept; plan 5 wording |
| D2 | The round budget is measured on the instance (monotonic elapsed time), not with the database clock of plan 1 | accept: it is a duration, not a point in time |
| D3 | An unexpected error on one row is logged and the round goes on; the row waits for the next round | accept |
| D4 | `RECONCILIATION` entries name the source and target status, not the reason (the reason is in `RESERVATION_HISTORY`) | accept |
| D5 | A `CANCELLING` row is cancelled with the reason of its last move to `CANCELLING`; without one (data changed by hand), `hold outcome unknown` | accept |
| D6 | F1: the round budget does not keep a round inside `lockAtMostFor` | `RECONCILER_ROUND_BUDGET` 7 min (7 min + 160 s = 9 min 40 s < 10 min); plan 1 and 10.3, change log 7.7 |
| D7 | F4: journal entries of the reconciler are best-effort | accept |

## DoD

- [x] V3c passed and recorded here.
- [x] Compose smoke (M6) of the new flow: success, rejected payment, partner stopped during a purchase; results recorded.
- [ ] Committed.
