# P2 validation: partner (slice 2)

Date: 2026-12-03. Branch: `feature/feat-01-reservation`. Phase plan: [phases.md](../phases.md), P2. Plan sections: 1 (partner items), 2.2, 3.1, 3.4. Decision: [ADR-0011](../../adr/0011-cluster-wide-scheduled-jobs-with-shedlock.md).

## What changed

| Area | Change |
|---|---|
| Migration | `V2__ticket_hold_sale_history_and_shedlock.sql` (expand only): `TICKET.HOLD_CALLER`, `HOLD_TX_ID`, `HOLD_EXPIRES_AT` (indexed), `SOLD_CALLER`, `SOLD_TX_ID`, unique key `UQ_TICKET_EVENT_SEAT` (`EVENT_ID`, `SEAT_ID`); seats reserved before this version get `SOLD_CALLER = 'TICKET-API'`, `SOLD_TX_ID = 'legacy-<RESERVATION_ID>'`; `TICKET_HISTORY`; `SHEDLOCK`. |
| Dependencies | `shedlock-spring` and `shedlock-provider-jdbc-template` 7.12.0 (`shedlock.version` in the root POM). |
| Configuration | `partner.hold-duration` (`HOLD_DURATION`, 30 min), `partner.expiry-job.interval` (`EXPIRY_JOB_INTERVAL`, 60 s), `initial-delay`, `batch-size` 100, `lock-at-most-for` 5 min, `lock-at-least-for` 30 s. |
| Seat operations | `hu.otp.partner.hold`: `POST /hold`, `/confirm`, `/cancel` `/event/{eventId}/seat/{seatCode}` with `x-transaction-id`; the caller is `x-api-name`. `SeatHoldService` locks the ticket row (`FOR UPDATE` on the unique key) in one READ COMMITTED transaction, reads the database clock after the lock, and writes one history row per change; a rejection keeps its history row (`noRollbackFor`). |
| Expiry job | `HoldExpiryJob`: `@Scheduled(fixedRate)` and `@SchedulerLock`; batches of 100 read with `FOR UPDATE SKIP LOCKED`, each batch its own transaction; history `EXPIRE` with caller `EXPIRY_JOB`. ShedLock uses the database time (`usingDbTime()`). |
| Reservation id | Random in [1, 2^31) with an existence check; the unique key is the final guard (no per-instance counter). |
| `/reserve` (stays until P4) | Locks the row, rejects a held seat with 90010, sets the sold columns (caller from `x-api-name`, generated transaction id) and writes a `RESERVE` history row. Answers unchanged. |
| `getEvent` | `reserved` is true for sold and held seats. |
| Errors | `ReservationError` carries its HTTP status; new 90011 (409). A missing or invalid `x-transaction-id` (blank, over 64 characters) or `reason` (blank, over 255 characters) answers 400 `{message, id}`, the shape of the existing 400 answers. |
| Client | `lib/partner-api-client`: `swagger.json` (three operations, `TicketStatusDTO`, `CancelRequestDTO`, `PartnerErrorDTO`; insertions only), `PartnerClient.holdSeat`, `confirmSeat`, `cancelSeat`. |

## V2 results

### M1: `ticket-build all` with Docker

`bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 all` (one earlier `--online` compile for ShedLock): BUILD SUCCESS, Checkstyle, Enforcer and JaCoCo (97% line and branch) green. Log: `.build-logs/20261203-140603-all.log`.

| Module | Unit | IT | Change against P1 |
|---|---|---|---|
| common | 5 | 0 | |
| journal | 2 | 0 | |
| core-api | 109 | 19 | |
| partner | 105 | 25 (2 skipped, `@Disabled`) | +48 unit, +16 IT |
| journal-api | 4 | 3 | |
| partner-api-client | 12 | 0 | +4 |
| core-api-client | 9 | 0 | |
| ticket-api | 97 | 3 | |
| ticket-api-client | 3 | 0 | |
| main-api | 22 | 1 | |

419 tests run (368 unit, 51 IT), 0 failures, 0 errors, 2 skipped.

### M2: scenario tests

`app/partner/src/test/java/hu/otp/partner/it/SeatHoldScenarioIT.java` (Testcontainers MySQL, full context, MockMvc, callers `TICKET-API` and `OTHER-RESELLER`; the database clock is not mocked; expiry is scaled by setting `HOLD_EXPIRES_AT` in the past).

| Scenario | Test | Asserts |
|---|---|---|
| Hold, confirm | `holdShouldBeIdempotentAndConfirmShouldSellItOnceWithOneHistoryRowEach` | repeated hold answers the same expiry; `reserved` while held; confirm and its repeat answer one reservation id; a hold after the sale answers `SOLD`; history `HOLD`, `CONFIRM` once each (I5) |
| Hold duration | `holdShouldExpireAfterTheConfiguredDurationOnTheDatabaseClock` | `holdExpiresAt` = database now + 30 min; the stored column agrees (no time-zone shift) |
| S4 | `s4ShouldRejectHoldOfSeatSoldByAnotherResellerAndRecordIt` | 422 90010, `HOLD_REJECTED` `seat sold`, sale unchanged |
| S19 | `s19ShouldRejectHoldOfSeatHeldByAnotherTransaction` | 422 90010, `HOLD_REJECTED` `seat held by another transaction` |
| Migration | `seatsSoldBeforeTheMigrationShouldStaySold` | a seat reserved before V2 is sold (`legacy-21`) and rejects a hold |
| S18, expiry first | `s18ExpiryJobFirstShouldClearTheHoldAndTheLateConfirmShouldSellTheFreeSeat` | `HOLD`, `EXPIRE`, `CONFIRM` `sold from free seat` |
| S18, confirm first | `s18ConfirmFirstShouldMakeTheExpiryJobSkipTheRowAndSellAfterHoldExpiry` | the job skips the locked row; `CONFIRM` `sold after hold expiry`; a later round clears nothing |
| S26 partner part | `s26ShouldRejectConfirmOfFreeSeatAndHoldAfterTheEventStarted` | hold 90090 without history; confirm 90090 with `CONFIRM_REJECTED` `event started` |
| S27 | `s27AnotherResellerWithAnEqualTransactionIdShouldNeitherCancelNorConfirm` | `NOTHING_TO_CANCEL`, confirm 90010; the owner still confirms |
| S29 partner part | `s29CancelOfOwnSaleShouldBeRefusedWithoutHistory` | 409 90011, no `CANCEL` row, sale unchanged |
| Cancel | `cancelShouldReleaseOwnHoldOnceWithTheCallersReason` | `FREE`, then `NOTHING_TO_CANCEL`; one `CANCEL` row with the caller's reason |
| `/reserve` | `legacyReserveShouldRespectHoldsAndRecordItsSale` | a held seat answers 90010; a free seat is sold with a `RESERVE` row |
| I12 (row lock) | `parallelHoldsOfOneSeatShouldLetExactlyOneTransactionWin` | 8 parallel holds: one `HELD`, seven 90010; one `HOLD`, seven `HOLD_REJECTED` rows |
| I12 (row lock) | `parallelHoldAndConfirmOfAnotherTransactionShouldLetExactlyOneWin` | parallel hold and foreign confirm: exactly one wins, one rejection row |

### M5: two application contexts on one database

`HoldExpiryTwoInstancesIT` starts a second `PartnerApplication` on the same Testcontainers database.

| Scenario | Test | Asserts |
|---|---|---|
| M5, I3 | `m5BothInstancesRunningTheJobAtOnceShouldClearEachExpiredHoldOnce` | both instances run the job at once: one `EXPIRE` row per hold, none left held (the log shows one round) |
| S25 | `s25ShouldPauseTheJobUntilTheLockOfTheDeadInstanceExpires` | a job lock of a dead instance (3 s, scaled `lockAtMostFor`) makes both instances skip; afterwards one round clears each hold once, and no `EXPIRE` row is older than the dead lock's end |

### M3: contract tests

New contract files in `app/partner/src/test/resources/contract/partner/` (11), asserted by `SeatHoldContractTest` and read by `PartnerClientContractTest`:

- `hold-held.json`, `hold-sold.json`, `confirm-sold.json`
- `cancel-free.json`, `cancel-nothing-to-cancel.json`, `cancel-rejected-90011.json`
- `seat-rejected-90001.json`, `seat-rejected-90002.json`, `seat-rejected-90010.json`, `seat-rejected-90090.json`
- `seat-request-invalid.json`

No existing contract file changed. `ReservationContractTest` excludes the new 90011 from its `/reserve` rejection cases (90011 is a cancel answer).

### M4: plan conformance review

A reviewer subagent checked plan sections 1, 2.2, 3.1, 3.3 (partner rows), 3.4 (`TICKET_HISTORY`), the invariants I3, I5, I12 and ADR-0011 rule by rule (`rule -> file:line -> test`); no blocker, no major. I checked its findings.

| # | Finding | Severity | Resolution |
|---|---|---|---|
| m1 | `hold` read the database clock before the row lock; a lock wait shortened the hold | minor | Fixed: the clock is read after the lock |
| m2 | No unique key on (`EVENT_ID`, `SEAT_ID`); the locking read could lock other tickets of the event | minor | Fixed: `UQ_TICKET_EVENT_SEAT`; the seat id is read first, the locking read uses the unique key |
| m4 | `fixedDelay` adds the round duration to the interval (I3) | minor | Fixed: `fixedRate`. That the scheduler fires is covered by the annotation test only (ITs call the job directly) |
| t1 | No real concurrent request on one seat | minor | Fixed: two parallel scenario tests (above) |
| d1 | History action `RESERVE` (`reserved without hold`) is not in plan section 3.4 | minor | Accepted by the product owner (a); plan 7.4 |
| d2 | `/reserve` checks the event end with the application clock | nit | Accepted: legacy until P4 (unchanged behavior) |
| m3 | ShedLock writes `UTC_TIMESTAMP(3)` into a TIMESTAMP column: correct only while the session time zone is UTC | minor | Accepted residual risk: the JDBC URL's `connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true` is a deployment requirement (below) |
| n1 | Reservation id check-then-insert across instances | nit | Accepted: a collision (about 2^-31) fails one confirm with 500; ticket-api treats it as unknown and retries |
| n2 | A delayed duplicate hold of a finished transaction holds the seat again until expiry | nit | Plan behavior; bounded by the expiry job (I4) |
| n3 | V2 mixes DDL and DML; MySQL has no transactional DDL | nit | Accepted: small migration |

### ShedLock version (DoD)

Checked on 2026-12-03 against Maven Central metadata and the ShedLock release notes and README: 7.12.0 (2026-11-23) is the latest GA; the 7.x line is tested with Spring Framework 7.0 and Spring Boot 4.x and needs Java 17 or newer; `JdbcTemplateLockProvider.usingDbTime()` supports MySQL. Java 25 is not listed as tested; the build and the ITs run on Java 25. Pinned as `shedlock.version` 7.12.0.

## Product owner decisions (2026-12-03)

- **(a)** `/reserve` writes a history row `RESERVE` with the reason `reserved without hold` until it is removed in P4.
- **(b)** A missing or invalid `x-transaction-id` or cancel `reason` answers 400 `{message: "Request not processable!", id}`, the shape of the existing 400 answers.
- **(c)** Confirm of an unknown event or seat answers 422 90001 / 90002; cancel of an unknown event or seat answers 200 `NOTHING_TO_CANCEL`.

Plan section 3.4 and the change log are updated (plan version 7.4).

## Residual risks

- The session time zone must be UTC (m3); a JDBC URL without the two parameters shifts the job lock times by the zone offset.
- That the scheduler fires is not tested end to end (m4); the ITs call the job directly.
- During the work, a faulty test setup (default properties of the second instance) connected one IT run to the local compose database and applied a first version of V2 there; V2 changed afterwards (unique key). A local database must be rebuilt once (`docker compose down -v`), as in the README.

## DoD P2

- [x] V2 passed and recorded here; deviations (a) to (c) accepted by the product owner.
- [x] `/reserve` and today's ticket-api flow still work (reserve answers and contract files unchanged; ticket-api tests green).
- [x] ShedLock version verified as the latest GA for the project's Spring line and pinned.
- [x] Committed.
