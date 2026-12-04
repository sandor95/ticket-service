# FEAT-01 development phases

How [plan.md](plan.md) (version 7.7) is built: phases in order, each ending with a validation that measures whether the finished part behaves as the plan says, and a Definition of Done (DoD). The feature has its own DoD at the end. Status: decided (product owner, 2026-12-03):

- P4 gets a system test module (`app/system-test`) with all services, MySQL, RabbitMQ and Toxiproxy in Testcontainers.
- CI stays as it is (`-Pno-docker`): the Testcontainers ITs and the system tests run locally through `ticket-build` with Docker; every phase validation records that local run.
- Slice 3 is built in three phases (P3a, P3b, P3c).
- One commit (or a small series) per phase on `feature/feat-01-reservation`, one pull request at the end.

## 1. Overview

| Phase | Slice (plan section 9) | Content | Validation at the end |
|---|---|---|---|
| P0 | 0 | Flyway in core-api, partner, ticket-api, journal-api | V0: empty-database start, upgrade start, all existing tests, compose smoke |
| P1 | 1 | core-api: payment status, stored outcomes, void, refund, expiring payment lock | V1: core scenario tests, contract tests, plan conformance review |
| P2 | 2 | partner: hold, confirm, cancel, ownership, history, expiry job with ShedLock | V2: partner scenario tests incl. two application contexts, plan conformance review |
| P3a | 3 | ticket-api foundation: schema, entities, history, state transitions, purchase lock owner, journal type | V3a: transition and lock tests, plan conformance review |
| P3b | 3 | ticket-api request flow and main-api answers (202, status pass-through, timeouts) | V3b: request-flow scenario tests against stubbed core-api and partner |
| P3c | 3 | ticket-api reconciler with ShedLock | V3c: reconciler scenario tests incl. two application contexts |
| P4 | 4 | partner: remove `/reserve` and its client operation | V4: system scenario suite S1-S29 on the real services, Pitest |
| P5 | after 4 | AsciiDoc documentation and Postman collection (separate change, decided 2026-12-03) | V5: documentation review against the code |

Every phase starts from the previous phase's committed state on `feature/feat-01-reservation` and is committed only after its validation passed.

## 2. Validation methods

Each phase validation uses the methods marked in its section.

| ID | Method | What it measures |
|---|---|---|
| M1 | `ticket-build all` with Docker (unit, contract, Testcontainers ITs, Checkstyle, Enforcer, JaCoCo 97%) | nothing else broke; new code is covered |
| M2 | Scenario tests: each scenario of [scenarios.md](scenarios.md) that the phase touches becomes an automated test that asserts the plan's outcome: final states, history rows with reasons, client answers, balances, journal entries | the finished part behaves as the plan says |
| M3 | Contract tests: every new or changed answer has a contract JSON file; existing contract files change only with approval | the external interface is exactly the planned one |
| M4 | Plan conformance review: a reviewer (subagent, then me) checks every rule of the plan sections the phase implements against the code and lists `rule -> file:line -> test`; a rule without code or test is a finding | nothing in the plan was missed or implemented differently |
| M5 | Two application contexts on one database (Testcontainers) | the job lock and the row locks work with several pods (I12) |
| M6 | Compose smoke: `docker compose up` from an empty database, the five services, the flows of section 4 called with curl, results recorded | the services start and work together outside the tests |
| M7 | System scenario suite: all services, MySQL, RabbitMQ and a network fault proxy (Toxiproxy) in Testcontainers; S1-S29 as end-to-end tests with outages and instance stops | the whole feature, across services and failures |
| M8 | Pitest with `-fae` | the tests actually detect changed behavior (97% threshold) |

Time in tests: the plan's durations are configuration (`HOLD_DURATION`, intervals, `RECONCILER_MIN_AGE`, `PAYMENT_LOCK_TTL`, timeouts). Scenario tests run them scaled down (for example 30 min -> 6 s, 1 min -> 200 ms) and keep their ratios, so a scenario takes seconds; the database clock is never mocked.

## 3. Phases

### P0 Flyway (slice 0)

Tasks:
- `flyway-core` and `flyway-mysql` in the four database services; `V1__baseline.sql` per service from today's init scripts without seed data; seed data in `db/seed` (local profile and ITs only); migration user settings (ADR-0010).
- `tools/database/init.sql` keeps databases, users and grants; the other init scripts and their compose mounts are removed.
- The Testcontainers IT bases run only `init.sql`; the contexts migrate and seed.

Validation V0 (M1, M6, plus):
- Each service starts against an empty database: all tables exist, `flyway_schema_history` has `V1` and the seed version; a second start applies nothing.
- The upgrade path: a local database built by the old init scripts is rebuilt once (`docker compose down -v`, ADR-0010); after that a second start of every service applies nothing.
- All existing tests (298: 274 unit, 24 IT, 2 skipped, as on master 2026-12-02) pass unchanged; no contract file changes.
- M6 with today's flows (the 2026-12-02 smoke test results are the baseline).

DoD P0:
- [x] V0 passed and recorded in `validation/impl-P0.md`.
- [x] No schema object is created outside Flyway; `ddl-auto` stays `none`.
- [x] README note for developers: rebuild the local database once (`docker compose down -v`).
- [x] Committed on the feature branch.

### P1 core-api (slice 1)

Tasks: `PAYMENT.STATUS` and `UPDATED_AT`, stored rejections, `/pay` replay, `GET /pay/{tx}`, void, refund, expiring payment lock (`EXPIRES_AT`, takeover, release after success and rejection), atomic debit and refund, error codes 10107-10110, `swagger.json` and `CoreApiClient` of `lib/core-api-client` (plan sections 2.1, 3.2).

Validation V1 (M1, M2, M3, M4):
- Scenario tests (core-api with Testcontainers MySQL): S2 and S3 (rejection stored, replay answers the stored code), S7 (void, then the late `/pay` answers 10107 and debits nothing), S22 (second payment of the card answers 10110), S23 (lock expires, `GET /pay` answers `NOT_FOUND`, takeover by the next payment), S28 (refund and payment of one card in both orders, balance exact).
- Repeated calls with one transaction id never debit twice (I8); the lock is gone after a success and after a rejection (I11).
- M4 over plan sections 2.1 and 3.2.

DoD P1:
- [x] V1 passed and recorded in `validation/impl-P1.md`; every finding fixed or accepted by the product owner.
- [x] Existing ticket-api calls to `/pay` still work (expand only).
- [x] New contract files listed in the validation record.
- [x] Committed.

### P2 partner (slice 2)

Tasks: `TICKET` hold and sale columns with caller, `TICKET_HISTORY`, hold, confirm, cancel with the ownership and event-start rules, `reserved` for held seats, expiry job with ShedLock and `FOR UPDATE SKIP LOCKED`, `x-transaction-id` header, `swagger.json` and `PartnerClient` of `lib/partner-api-client`; `/reserve` stays (plan sections 2.2, 3.1, 3.4).

Validation V2 (M1, M2, M3, M4, M5):
- Scenario tests (partner with Testcontainers MySQL): S4 and S19 (hold rejected, `HOLD_REJECTED` row), S18 (expiry job and confirm on one row in both orders), S26 partner part (confirm of a free seat after the start answers 90090), S27 (another caller with an equal transaction id can neither cancel nor confirm), S29 partner part (cancel of a sold seat answers 90011).
- M5: two contexts run the expiry job; one round clears each expired hold once, one `EXPIRE` row (S25, I3, I12).
- Every change writes one history row with the reason of plan section 3.4 (I5).

DoD P2:
- [x] V2 passed and recorded in `validation/impl-P2.md`.
- [x] `/reserve` and today's ticket-api flow still work.
- [x] ShedLock version verified as the latest GA for the project's Spring line and pinned.
- [x] Committed.

### P3a ticket-api foundation

Tasks: `RESERVATION` columns, statuses, `VERSION`; `RESERVATION_HISTORY`; a transition service that writes the history in the same transaction and deletes terminal failures; purchase lock with owner and stale-lock cleanup query; `RECONCILIATION` journal type (plan section 2.3, 3.4). The old flow keeps running on the new model.

Validation V3a (M1, M4, plus):
- Unit and IT tests for every transition of plan section 10.4: allowed ones write one history row with the reason; others are refused; an optimistic version conflict stops the slower writer (I12).
- The purchase lock: only the owner releases it; a lock older than `RECONCILER_MIN_AGE` is found by the cleanup query.

DoD P3a:
- [x] V3a passed and recorded in `validation/impl-P3a.md`.
- [x] No client-visible change yet; all contract tests unchanged.
- [x] Committed.

### P3b ticket-api request flow and main-api answers

Tasks: the flow of plan section 4 with the classification of section 3.3 and the answers of section 3.5; pre-check data stored on the row; repeated request by the existing row; main-api passes the status code through (202), answers 202 20999 when ticket-api does not answer, and gets the 300 s read timeout.

Validation V3b (M1, M2, M3, M4):
- Scenario tests (ticket-api with Testcontainers MySQL, core-api and partner stubbed with WireMock, faults as stub delays and connection resets): S1, S2, S3, S5, S13, S14, S15, S16, S19, S20 (request part), S21 (request part), S22 (ticket-api side of 10110).
- main-api contract tests: 202 kept, no answer becomes 202 20999.
- No transaction spans a remote call (I7): checked by review and by a test that holds the stubbed call open and reads the row from another connection.

DoD P3b:
- [x] V3b passed and recorded in `validation/impl-P3b.md`.
- [x] Changed and new contract files of ticket-api and main-api approved.
- [x] Committed.

### P3c reconciler

Tasks: the reconciler of plan section 5 with ShedLock, batch size, round budget, attempts and alerts, stale-lock cleanup, `RECONCILIATION` and `ERROR` journal entries.

Validation V3c (M1, M2, M4, M5):
- Scenario tests (ticket-api, stubs as in V3b, scaled durations): S6, S7, S8, S9, S10, S11, S12, S17, S26, S29 (ticket-api side), and the settling parts of S20 and S21.
- M5: two contexts run the reconciler; one round per tick, each row handled once (S24, I12).
- After every scenario: no non-terminal row and no purchase lock left while the stubs answer (I10); every debit ends confirmed or refunded (I2).

DoD P3c:
- [x] V3c passed and recorded in `validation/impl-P3c.md`.
- [x] Compose smoke (M6) of the new flow: success, rejected payment, partner stopped during a purchase; results recorded.
- [x] Committed.

### P4 removal of `/reserve` and system validation

Tasks: remove `/reserve` from partner and from `lib/partner-api-client`; then the system scenario suite.

Validation V4 (M1, M3, M7, M8):
- M7: a new test module (for example `app/system-test`) starts the five services, MySQL, RabbitMQ and Toxiproxy in Testcontainers and runs S1-S29 end to end with scaled durations; outages through Toxiproxy, instance deaths by stopping an application container, two pods by two containers of one service.
- Every scenario asserts the plan outcome and invariants I1 to I12 on the real databases.
- M8: Pitest with `-fae` over all modules, at least 97% each.

DoD P4:
- [x] V4 passed and recorded in `validation/impl-P4.md`, with the scenario table S1-S29: test name, result.
- [x] Committed.

### P5 documentation

Tasks: AsciiDoc (flow, error codes, operations: hold length, reconciler, alerts), Postman collection (new partner operations, ticket-api answers).

Validation V5: a review of the documentation against the code and the contract files; every documented path and code exists, every new answer is documented.

DoD P5:
- [x] V5 passed; committed.

## 4. Scenario coverage by phase

| Scenario | Component test (phase) | System test (P4) |
|---|---|---|
| S1 | P3b | yes |
| S2, S3 | P1 (core part), P3b | yes |
| S4 | P2 | yes |
| S5 | P3b | yes |
| S6 | P3c | yes |
| S7 | P1 (late `/pay`), P3c | yes |
| S8, S9 | P3c | yes (container stop) |
| S10, S11, S12 | P3c | yes (Toxiproxy) |
| S13, S14, S15, S16 | P3b | yes |
| S17 | P3c | yes |
| S18 | P2 | yes |
| S19 | P2, P3b | yes |
| S20, S21 | P3b, P3c | yes |
| S22 | P1, P3b | yes (two ticket-api containers) |
| S23 | P1 | yes (core-api container stop) |
| S24 | P3c (two contexts) | yes |
| S25 | P2 (two contexts) | yes |
| S26 | P2, P3c | yes |
| S27 | P2 | yes |
| S28 | P1 | yes |
| S29 | P2, P3c | yes (data changed by hand) |

## 5. Definition of Done of the feature

- [x] Phases P0 to P5 done; every phase validation recorded under `validation/`.
- [x] All 29 scenarios pass as system tests (P4) and as component tests of their phases.
- [x] Invariants I1 to I12 asserted by tests, not only by review.
- [x] `ticket-build all` green with Docker: Checkstyle, Enforcer, JaCoCo at least 97% per class; Pitest at least 97% per module.
- [x] Contract files: every new and changed one approved by the product owner.
- [x] Flyway: every service starts against an empty database and against the previous phase's database.
- [x] Two-pod behavior proven by tests (reconciler, expiry job, purchase and payment locks).
- [x] Compose smoke of the final flow recorded.
- [x] plan.md, ADR-0009 to ADR-0011, AsciiDoc and Postman match the code; deviations found during development are in the plan's change log.
- [x] `TODO.md`: FEAT-01 done; any new finding is a new item.
- [x] No Javadoc; comments only with the agreed prefixes; no `@Autowired` on constructors; no new `@SuppressWarnings` without a reason.
- [ ] The feature branch is merged through one pull request after review; CI green (CI runs without Docker; the Docker-based ITs and the system tests are green in the recorded local runs).

Review record: [validation/dod.md](validation/dod.md).
