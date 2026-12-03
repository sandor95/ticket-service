# FEAT-01 Definition of Done review

Date: 2026-12-03. Branch: `feature/feat-01-reservation` at `fc207c4`. Checklist: [phases.md](../phases.md), section 5.

## Results

| # | DoD item | Result | Evidence |
|---|---|---|---|
| 1 | Phases P0 to P5 done, validations recorded | passed | `impl-P0.md` to `impl-P5.md`; every phase DoD ticked |
| 2 | 29 scenarios as system tests and component tests | passed | system tests: `impl-P4.md` M7, `.build-logs/20261203-214809-all.log`; the scenarios named in `impl-P1.md`, `impl-P2.md`, `impl-P3b.md`, `impl-P3c.md` match the coverage table of phases.md section 4 |
| 3 | Invariants I1 to I12 asserted by tests | passed | system-test `Invariants` (I1 to I6, I8 to I12); I7 by `i7ShouldCommitTheHeldRowBeforeThePaymentCall` (P3b) |
| 4 | `ticket-build all` and Pitest | passed | the `all` run started 21:48:09, after the last source change of `ae7c81a` (21:48:03); no main Java code changed after the Pitest runs; P5 changed documentation and JSON only, so no new run |
| 5 | Contract files approved | passed | P3b files approved (`impl-P3b.md`), P4 deletions approved (D7); the 13 core-api files of P1 (`impl-P1.md`) and the 11 partner files of P2 (`impl-P2.md`) approved by the product owner on 2026-12-03 in this review |
| 6 | Flyway: empty and previous-phase database | passed | see below |
| 7 | Two-pod behavior | passed | reconciler: S24, `ReconcilerTwoInstancesIT`; expiry job: S25, `HoldExpiryTwoInstancesIT`; payment lock: S22, S23; purchase lock: `ReconcilerTwoInstancesIT` (added in this review): a lock of one instance blocks the same user and event on the other until its owner releases it, locks taken on both at once let exactly one win, a stale lock of a crashed instance is released by the other |
| 8 | Compose smoke of the final flow | passed | see below; with `TODO.md` T-22 (Postman run); new findings T-23, T-24 |
| 9 | Documents match the code | passed | ADR-0009 to ADR-0011 accepted, ShedLock 7.12.0 and `lockAtMostFor` (expiry job 5 min, reconciler 10 min) as in the code; fixed in this review: plan change log 7.8 now says that P5 corrected the `E3/S1` price of scenarios.md; `validation/README.md` indexes the `impl-*` records and this review |
| 10 | `TODO.md` | passed | FEAT-01 `done` with its resolution; new findings T-23, T-24 |
| 11 | Code conventions | passed | no new Javadoc and no new `@SuppressWarnings`; comments without prefix are continuation lines of NOTE comments or the `// given`, `// when`, `// then` markers used on master; the `@Autowired` constructor of partner `ReservationIdGenerator` is gone: the random source comes from the bean method of `ReservationIdConfiguration`, the class has one constructor |
| 12 | Pull request, CI | open | on request |

## Flyway

A throwaway MySQL 9.7.4 container (`ts_dod_flyway`, port 3407, `tmpfs` data directory, `tools/database/init.sql` only), removed afterwards. The service jars of the `all` run (V3 of ticket-api and the `scenario` profile included). Each service was started with `java -Djdk.net.unixdomain.tmpdir=C:/temp/jdk-uds -jar` until `Started`, then stopped.

Every migration file is changed only by the commit that added it (`git log --follow`), so no applied checksum differs from the released file.

### Empty database

| Service | First start | Second start |
|---|---|---|
| core-api | V1, V2 applied, started | up to date, started |
| partner | V1, V2 applied, started | up to date, started |
| ticket-api | V1, V2, V3 applied, started | up to date, started |
| journal-api | V1 applied, started | up to date, started |

Default profile, no seed data.

### Previous-phase database

The databases were brought to the state of the earlier phases by the same jars with `spring.flyway.target`, data of the old flow was written, and the services were then started without a target (core-api and partner with the `local` profile, whose seed location holds the applied 1.1).

| Service | Earlier state and data | Start | Data afterwards |
|---|---|---|---|
| core-api | 1.1 (P0): seed, a `PAYMENT` row, a `PAYMENT_LOCK` row | V2 applied, started | the payment is `PAID` with `UPDATED_AT` = `TRANSACTION_TIME`; the lock has an expiry |
| partner | 1.1 (P0): seed with tickets sold through `/reserve` | V2 applied, started | every ticket with a `RESERVATION_ID` is sold to `TICKET-API` with `legacy-<id>`; none left without a sale |
| ticket-api | 1 (P0): a `NEW` reservation and a purchase lock; then 2 (P3b): a `HELD` reservation | V2 applied at the intermediate step, V3 applied at the start, started | the `NEW` row is `CONFIRMED`, the `HELD` row and the lock unchanged (the reconciler settles them later) |
| journal-api | unchanged since V1 | covered by the empty-database runs | |

`flyway_schema_history`: every version `success = 1`.

Not covered: a database created by the init scripts of master (no `flyway_schema_history`) stops the services with `Found non-empty schema(s) ... but no schema history table`, as recorded in `impl-P0.md`. ADR-0010 settles it with a one-time rebuild of the local database. An environment that kept such data would need a Flyway baseline at version 1.

## Compose smoke

Infrastructure from `tools/docker-compose.yml` as a separate compose project (`-p ts-smoke`, own container names, empty database), removed afterwards (`down -v`); the local development database stayed untouched. The five services from the jars of the `all` run, Java 25, `-Djdk.net.unixdomain.tmpdir`; core-api and partner with `local`; ticket-api with `RECONCILER_MIN_AGE` 20 s, `RECONCILER_INTERVAL` and `RECONCILER_INITIAL_DELAY` 10 s, `RECONCILER_LOCK_AT_LEAST_FOR` 0 s; every other setting at its default. Requests through main-api.

| Step | Request | Answer | State afterwards |
|---|---|---|---|
| Success | event 5 `S7`, user 2000, `C0002` | 200 with event data | `CONFIRMED`, history `PENDING, HELD, PAID, CONFIRMED`; partner `S7` sold to the transaction (`HOLD`, `CONFIRM`); payment `PAID`; balance 2000 -> 500 |
| Repeat | same request | 200, same `transactionId` | no second payment |
| Rejected payment | event 4 `S2` (4500 > 500) | 400 10101 with `transactionId` | `HELD -> CANCELLING` `payment rejected 10101`, `CANCELLED` `seat released`; payment `REJECTED`; partner `S2` free (`CANCEL`) |
| Card of another user | event 5 `S8`, user 3000, `C0002` | 400 10100 with `transactionId` | cancelled as above; partner `S8` free |
| Seat sold | event 5 `S7`, user 3000 | 400 20010 | no row |
| Started event | event 1 | 400 20011 | no row |
| Partner stopped | event 5 `S9`, user 12000, `C0004` | 503 20404 without `transactionId` | no row, no purchase lock, no payment |
| Partner started again | same request | 200 | `CONFIRMED`; balance 16000 -> 14500 |

After the run: no non-terminal reservation, no purchase lock, no payment lock, no held seat. Journal: `TOKEN_VALIDATION`, `PAYMENT`, `SEAT_RESERVATION`, `ERROR` entries from CORE-API, TICKET-API and MAIN-API. The answers with a lost hold or payment answer and the reconciler rounds are covered by the system tests (S6 to S12, S14, S17, S20, S21, S24) and by the P3c smoke.

### Postman collection (T-22)

Every request of `tools/ticket_service_requests.postman_collection_v2_1.json` was sent by a script that resolves the collection variables and sends the headers as written in the collection. Run 1 used the shipped variables; run 2 used event 5 with a free seat per folder, new transaction ids, and user 12000 with `C0004` for the ticket-api and main-api folders.

| Folder | Run 1 (shipped variables, seat `E2/S2` sold in the seed) | Run 2 (free seats) |
|---|---|---|
| Partner | events 200; hold 422 90010 and confirm 422 90010 (seat sold); cancel 200 `NOTHING_TO_CANCEL` | hold 200 `HELD`, confirm 200 `SOLD`, cancel 409 90011 |
| core-api | token 200 `SUCCESS`; `Pay`, status, void, refund answer by the stored state of `postman-pay-1` | `Pay` 400 10101 (user 2000 has 500 left), status `REJECTED`, void 200 `REJECTED`, refund 409 |
| ticket-api | events 200; reservation 400 20010 | reservation 200 |
| main-api | events 200; invalid token 401 10051; reservation 400 20010 | reservation 200 |

Every answer with an example matched one of its examples by status and `errorCode`.

### Findings

- T-23 (minor, present on master): core-api and main-api read `x-user-token` from a case-sensitive `Map`, so `X-User-Token` answers 401 10050. Found because Python `urllib` capitalizes header names; Postman and curl send them as written.
- T-24 (nit): `Pay` has `userId` and `cardId` written out instead of the variables; the default seat `E2/S2` is sold in the seed.

## Changes of this review

| Change | Verification |
|---|---|
| partner: `ReservationIdGenerator` without `@Autowired`, `ReservationIdConfiguration` | `ticket-build check unit it` for partner and ticket-api (`-am`): partner 90 unit, 25 IT (2 skipped, `@Disabled`); Pitest partner 99 of 100 killed (99%; P4: 100 of 101), the survivor is in `HoldExpiryJob.expireHolds` (integer addition replaced), not in the changed classes (log `.build-logs/20261203-224550-unit.log`) |
| ticket-api: three purchase lock tests in `ReconcilerTwoInstancesIT` | ticket-api 311 unit, 61 IT (3 new); `ReconcilerTwoInstancesIT` 5 tests green (logs `.build-logs/20261203-224242-unit.log`, `.build-logs/20261203-224344-it.log`) |
| plan.md 7.8, `validation/README.md` | text only |
