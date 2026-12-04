# P4 validation: removal of `/reserve` and system scenario suite (slice 4)

Date: 2026-12-03. Branch: `feature/feat-01-reservation`. Phase plan: [phases.md](../phases.md), P4. Plan sections: 2.2, 3.4, 9 (slice 4); scenarios S1-S29 of [scenarios.md](../scenarios.md); invariants I1 to I12.

## What changed

| Area | Change |
|---|---|
| partner | `POST /reserve/...` removed: `ReservationController`, `ReservationService`, `ReservationExceptionHandler`, `ReservationDTO`, `TicketPersistentLayerGateway`, the `TicketAction.RESERVE` value, their tests (`ReservationServiceTest`, `ReservationContractTest`). `SeatHoldScenarioIT` asserts that `/reserve` now answers 404 and sells nothing; `ApiKeyFilterTest` uses `/hold`. |
| partner contract files | `contract/partner/reserve-success.json`, `reserve-rejected-90001.json`, `-90002`, `-90010`, `-90090.json` deleted (product owner approval: D7). |
| `lib/partner-api-client` | `/reserve` path and `ReservationDTO` schema removed from `swagger.json`; `PartnerClient.reserveSeat` removed; the client contract test uses `holdSeat`. |
| `lib/common` | `Util.nextReservationId` (used only by the removed partner flow) removed with its test. |
| plan | section 3.4: the `RESERVE` history row is gone. |
| ticket-api tests | the reconciler's waiting log lines and the stale-lock warning are asserted (M8). |
| scenario profile | `application-scenario.yml` in core-api, partner, ticket-api and main-api: the scaled durations of the system scenario suite (D2). The default configuration keeps the real durations of plan section 1. |
| `app/system-test` (new) | system scenario suite, see M7. Last module of `app/pom.xml`, because it starts the packaged jars of the services (D8). |

## V4 results

### M1: `ticket-build all` with Docker

`bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 all`: BUILD SUCCESS in 16 min 8 s, with the `scenario` profile and the M8 test changes; Checkstyle, Enforcer and JaCoCo (97% line and branch per class) green. Log: `.build-logs/20261203-214809-all.log` (the run before D2, with the durations passed as environment variables: `.build-logs/20261203-210935-all.log`, same results).

| Module | Unit | IT | Change against P3c |
|---|---|---|---|
| common | 4 | 0 | -1 (`nextReservationId`) |
| journal | 2 | 0 | |
| core-api | 109 | 19 | |
| partner | 90 | 25 (2 skipped, `@Disabled`) | -15 unit (`/reserve` service and contract tests); one IT replaced |
| journal-api | 5 | 3 | |
| partner-api-client | 11 | 0 | -1 (`reserveSeat`) |
| core-api-client | 12 | 0 | |
| ticket-api | 311 | 58 | |
| ticket-api-client | 5 | 0 | |
| main-api | 32 | 1 | |
| system-test | 0 | 29 | new |

716 tests (581 unit, 135 IT), 0 failures, 0 errors, 2 skipped.

### M3: contracts

No contract file was added or changed. The five partner `/reserve` contract files were deleted with the operation (D7). The partner-api-client contract test runs against the `hold-held.json` contract file of P2.

### M7: system scenario suite (`app/system-test`)

Landscape (`Landscape`, started once per JVM in Testcontainers, one Docker network):

| Container | Role |
|---|---|
| MySQL 9.7.4 | the four service databases, seeded by `tools/` `init.sql` |
| RabbitMQ 4.4.1 | the journal queues, definitions imported |
| core-api `a`, `b`; partner `a`, `b`; ticket-api `a`, `b` | the packaged service jars (`eclipse-temurin` 25 JRE); `b` pods start only in the two-pod scenarios |
| journal-api, main-api | one pod each; main-api calls core-api `a` and ticket-api `a` |
| WireMock `wiremock-core`, `wiremock-partner` (`FaultProxy`) | HTTP proxies between ticket-api and core-api / partner: forward everything, or answer one operation late, or lose one request (D1) |
| Toxiproxy 2.12.0 (`Outages`) | ticket-api -> Toxiproxy -> WireMock: cuts the connection to core-api or partner for an outage |

- Time scale: the services run with the `scenario` profile (`application-scenario.yml`), one scenario minute is one second: hold 30 s, expiry job and reconciler every 1 s, `RECONCILER_MIN_AGE` 5 s, read timeouts 1.5 s, payment lock TTL 3 s, main-api's ticket-api read timeout 20 s (D2). `Timing` mirrors the profile for the waits of the tests.
- Every test starts from the seed (`Data.reset`): outages restored, dead `a` pods restarted, `b` pods stopped, rows of the run deleted, balances and token validity restored, job locks released (not deleted: the JDBC lock provider only updates an existing row).
- An instance death is `docker kill` (SIGKILL) of the container; the killed pod's database sessions are then dropped by the test (D6).
- Every test asserts the plan outcome (client answer, status history with reasons, payment status, balance, partner seat and its history) and the invariants on the real databases (`Invariants`): I1 to I4 (seats), I5 (every status has its history), I6 and I9 (client answers), I8 (balance = initial balance - paid payments), I10 to I12 (settled: no non-terminal row, no purchase lock). S29 asserts I8 only: its hand-made data is outside I4, I5 and I10 by definition (plan 7.2).
- On a failure `ContainerLogs` writes the log of every pod to `target/system-logs/`.

| Scenario | Test | Class | Result |
|---|---|---|---|
| S1 | `s1HappyPathShouldSellTheSeatAndDebitTheCard` | `RequestFlowSystemIT` | passed |
| S2 | `s2InsufficientFundsShouldReleaseTheSeatAndAnswerTheRejection` | `RequestFlowSystemIT` | passed |
| S3 | `s3CardOfAnotherUserShouldReleaseTheSeatAndAnswerTheRejection` | `RequestFlowSystemIT` | passed |
| S4 | `s4SeatSoldByAnotherResellerShouldFailAtTheHold` | `RequestFlowSystemIT` | passed |
| S5 | `s5TwoBuyersOfOneSeatShouldLetExactlyOneBuy` | `RequestFlowSystemIT` | passed |
| S6 | `s6LostPaymentAnswerShouldBeSettledBySellingTheSeat` | `LostAnswerSystemIT` | passed |
| S7 | `s7LostPaymentRequestShouldBeVoidedSoTheLateRequestDebitsNothing` | `LostAnswerSystemIT` | passed |
| S8 | `s8TicketApiDyingAfterTheHoldShouldVoidThePaymentAndReleaseTheSeat` | `InstanceSystemIT` | passed |
| S9 | `s9TicketApiDyingAfterThePaymentShouldSellTheSeatAfterTheRestart` | `InstanceSystemIT` | passed |
| S10 | `s10SeatResoldWhileThePartnerWasDownShouldRefundThePayment` | `OutageSystemIT` | passed |
| S11 | `s11SeatStillFreeAfterThePartnerOutageShouldBeSold` | `OutageSystemIT` | passed |
| S12 | `s12RejectedPaymentWhileThePartnerIsDownShouldFinishTheCancelLater` | `OutageSystemIT` | passed |
| S13 | `s13DoubleClickShouldBeStoppedByThePurchaseLock` | `RequestFlowSystemIT` | passed |
| S14 | `s14LostHoldAnswerShouldBeSettledByReleasingTheSeat` | `LostAnswerSystemIT` | passed |
| S15 | `s15TokenExpiringDuringThePurchaseShouldRejectThePaymentAndReleaseTheSeat` | `RequestFlowSystemIT` | passed |
| S16 | `s16StartedEventShouldBeRejectedBeforeAnythingIsStored` | `RequestFlowSystemIT` | passed |
| S17 | `s17RefundFailingAtFirstShouldBeRetriedUntilItSucceeds` | `OutageSystemIT` | passed |
| S18 | `s18ExpiryJobAndConfirmAtTheSameMomentShouldSellTheSeatInEitherOrder` | `AbnormalStateSystemIT` | passed (D3) |
| S19 | `s19SeatSoldBetweenPreCheckAndHoldShouldFailTheReservation` | `RequestFlowSystemIT` | passed |
| S20 | `s20RepeatsAfterLostPaymentAnswerShouldAnswerPendingThenTheSale` | `LostAnswerSystemIT` | passed |
| S21 | `s21RepeatsAfterLostHoldAnswerShouldWaitForTheReleaseThenBuyAnew` | `LostAnswerSystemIT` | passed |
| S22 | `s22TwoPaymentsOfOneCardOnTwoPodsShouldRejectTheSecond` | `InstanceSystemIT` | passed (D5) |
| S23 | `s23CoreApiDyingDuringPaymentShouldBlockTheCardOnlyUntilTheLockExpires` | `InstanceSystemIT` | passed (D4, D5) |
| S24 | `s24ReconcilerOnTwoPodsShouldSettleTheRowOnce` | `InstanceSystemIT` | passed |
| S25 | `s25ExpiryJobLockOfDeadPodShouldDelayTheExpiryOnlyUntilTheLockEnds` | `InstanceSystemIT` | passed (D4) |
| S26 | `s26EventStartedWhileThePartnerWasDownShouldRefundThePayment` | `OutageSystemIT` | passed |
| S27 | `s27AnotherResellerWithTheSameTransactionIdShouldNeitherCancelNorBuy` | `RequestFlowSystemIT` | passed |
| S28 | `s28RefundAndPaymentOfOneCardAtOnceShouldKeepTheBalanceExact` | `OutageSystemIT` | passed (D3) |
| S29 | `s29SeatSoldByHandToCancelledPurchaseShouldBeReportedInEveryRound` | `AbnormalStateSystemIT` | passed |

Runs: the suite failed at first in 26 of 29 scenarios, because the reset deleted the `SHEDLOCK` rows and the JDBC lock provider then skipped every job run silently (it inserts a lock row once and afterwards only updates it); the reset now releases the locks. S25 failed once in a full run: the dead pod's lock was written after the kill and its session drop, by which time pod `b` had already cleared the hold; the lock is now written before the kill, as a crash leaves it. S25 then passed twice alone and in the full run above.

### M8: Pitest

`build.sh unit -- org.pitest:pitest-maven:mutationCoverage -fae` over all modules (log `.build-logs/20261203-212524-unit.log`): every module at or above 97% except ticket-api (150 of 159, 94%). The survivors were in the P3c reconciler (Pitest runs only at the end of the feature): six removed calls of `ReconciliationHandler.waitFor` and the negated and boundary-changed `released > 0` of `ReservationLockServiceImpl.releaseStaleLocks`, both of which only decide a log line. That log line is the operator's only trace of a waiting row or a stale lock (a crashed request), so the tests now assert it (`ReconciliationHandlerTest` waiting tests, `ReservationLockServiceImplTest` with and without stale locks, through `OutputCaptureExtension`). ticket-api rerun: 311 unit tests green, 158 of 159 killed (log `.build-logs/20261203-213159-unit.log`).

| Module | Mutations | Killed | Score |
|---|---|---|---|
| common | 3 | 3 | 100% |
| journal | 1 | 1 | 100% |
| core-api | 95 | 93 | 98% |
| partner | 101 | 100 | 99% |
| journal-api | 2 | 2 | 100% |
| ticket-api | 159 | 158 | 99% |
| main-api | 7 | 7 | 100% |
| partner-api-client, core-api-client, ticket-api-client | - | - | skipped by their pom (generated clients) |
| system-test | - | - | skipped by its pom (no production code) |

Remaining ticket-api survivor: `Reconciler.runRound` `System.nanoTime() - deadline >= 0` changed to `> 0`. It differs only when two `nanoTime` readings are equal to the nanosecond, which a test cannot force without a clock abstraction for this one comparison; accepted as equivalent.

## Product owner decisions (D1 to D9, approved 2026-12-03)

| ID | Decision | Why |
|---|---|---|
| D1 | A WireMock HTTP proxy per downstream (`wiremock-core`, `wiremock-partner`) in addition to Toxiproxy, in the system tests only: no service depends on it and the normal landscape (`tools/`) has no proxy. | Toxiproxy cuts or delays a connection, not one HTTP operation; S6, S7, S8, S9, S14, S20, S21 need "answer lost" or "request lost" of one call (`/pay`, `/hold`). |
| D2 | The default configuration of every service keeps the real durations of plan section 1; the scaled durations live in a separate `scenario` profile (`application-scenario.yml`) that only the system tests activate. Time scale 1 scenario minute = 1 s; read timeouts 1.5 s, `RECONCILER_MIN_AGE` 5 s and the payment lock TTL 3 s are not scaled by that ratio. | 30 s read timeouts and 3 min ages scaled to 0.5 s and 3 s would make the order of steps depend on scheduling noise; the outcomes depend on the order of the steps, not on the absolute durations. |
| D3 | S18 and S28 do not control the order of the two racing operations end to end; each test accepts both valid outcomes of the plan. | The race is inside one service (expiry job against confirm; refund against payment of one card); the component tests of P2 (S18) and P1 (S28) force each order. |
| D4 | A death "at an exact moment" is emulated: S23 holds the card row lock (`SELECT ... FOR UPDATE`) so core-api `a` is inside the payment when it is killed; S25 writes the dead pod's `SHEDLOCK` row (`LOCKED_BY` `partner-a`, `LOCK_UNTIL` now + 5 s) just before the kill. | A kill cannot be timed to a point inside a transaction or inside a job run from outside; the state left behind is the same. |
| D5 | S22 and S23 call the ticket-api pods directly, not through main-api. | main-api has one ticket-api and one core-api URL; S22 needs both ticket-api pods, and in S23 main-api's core-api (`a`) is dead. |
| D6 | The test drops the database sessions of a killed pod (`KILL` of the sessions from its IP). | A killed container leaves its TCP connections open in Docker; MySQL would hold its locks until its dead-peer detection, which in production takes the role of this step. |
| D7 | The partner `/reserve` removal deletes its five contract files, the `TicketAction.RESERVE` value, `Util.nextReservationId` and `TicketPersistentLayerGateway`. | Nothing calls them after slice 4. |
| D8 | The system tests need the packaged service jars; `system-test` is the last module of `app/pom.xml` and has no Maven dependency on the services (their `pom` artifacts would not resolve). | The reactor order relies on the module order. |
| D9 | scenarios.md gives price 2000 for `E3/S1`; the seed has 3000. The tests follow the seed (S22, S23, S28 assert balances by the paid amounts). | The seed is the runtime truth; scenarios.md is to be corrected in P5. |

## Open items

- P5: AsciiDoc and Postman still describe the partner `/reserve`; scenarios.md `E3` price (D9).
- `TODO.md` T-17 to T-21 unchanged.
