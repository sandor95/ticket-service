# P0 validation: Flyway (slice 0)

Date: 2026-12-03. Branch: `feature/feat-01-reservation`. Phase plan: [phases.md](../phases.md), P0. Decision: [ADR-0010](../../adr/0010-database-migrations-with-flyway.md).

## What changed

| Area | Change |
|---|---|
| Dependencies | `spring-boot-starter-flyway` and `flyway-mysql` in core-api, partner, ticket-api, journal-api (Flyway 12.4.0 from the Spring Boot 4.1.3 BOM). Spring Boot 4 needs the starter for the auto-configuration; `flyway-core` alone does not migrate (ADR-0010 wording updated). |
| Migrations | `src/main/resources/db/migration/V1__baseline.sql` per service: the tables, keys and comments of the former `tools/database/<service>_db.sql`, without `SET NAMES`, `USE` and seed data. |
| Seed data | `src/main/resources/db/seed/V1_1__seed_data.sql` in core-api and partner (ticket-api and journal-api had none); loaded only by the `local` profile (`application-local.yml`) and the ITs (`spring.flyway.locations`). |
| Migration user | `spring.flyway.user` / `password` = `${FLYWAY_USER:DB_ADMIN}` / `${FLYWAY_PASSWORD:DB_ADMIN_123}`; the applications keep their DML-only users. `ddl-auto` stays `none`. |
| Local infrastructure | `tools/database/init.sql` keeps databases, users and grants; `core_db.sql`, `partner_db.sql`, `ticket_db.sql`, `journal_db.sql` and their compose mounts are removed. |
| IT bases | The four Testcontainers bases run only `init.sql`; the application context migrates (and seeds in core-api and partner). |
| README | Schemas come from Flyway; start core-api and partner with `--spring.profiles.active=local`; a database built by the old scripts is rebuilt once with `docker compose down -v`. |

## V0 results

### M1: `ticket-build all` with Docker

`bash .claude/skills/ticket-build/scripts/build.sh --online --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 all` (online once, for Flyway 12.4.0 and `spring-boot-flyway`): BUILD SUCCESS, 14 modules, Checkstyle, Enforcer and JaCoCo green.

| Module | Unit | IT |
|---|---|---|
| common | 5 | 0 |
| journal | 2 | 0 |
| core-api | 72 | 8 |
| partner | 57 | 9 (2 skipped, `@Disabled`) |
| journal-api | 4 | 3 |
| partner-api-client | 8 | 0 |
| core-api-client | 4 | 0 |
| ticket-api | 97 | 3 |
| ticket-api-client | 3 | 0 |
| main-api | 22 | 1 |

298 tests run, 0 failures, 0 errors, 2 skipped: the same totals as the last build on master (2026-12-02 17:13). The counts in phases.md (255 unit, 23 IT) were stale and are corrected there. No test and no contract file changed except the four IT bases.

The ITs of ticket-api and journal-api log `Migrating schema ... to version "1 - baseline"` on an empty schema; core-api and partner log no Flyway lines in tests (their test `logback.xml`), but their ITs read the seeded users, cards, events and tickets, which exist only after `V1` and `V1_1`.

### Empty database, first start (M6 setup)

`docker compose up` from an empty volume: only `init.sql` runs, the four service databases exist with 0 tables. Each service started and migrated:

| Database | Applied | Tables (incl. `flyway_schema_history`) |
|---|---|---|
| CORE_DEV | 1 baseline, 1.1 seed data | 7 |
| PARTNER | 1 baseline, 1.1 seed data | 4 |
| TICKET_DEV | 1 baseline | 4 |
| JOURNAL_DEV | 1 baseline | 2 |

### Second start

All five services restarted against the same database: every schema logged `is up to date. No migration necessary`; `flyway_schema_history` still has 6 rows; the seed is not loaded twice (6 users, 50 tickets).

### Upgrade path

`CORE_DEV` filled by the former `core_db.sql` (from `HEAD`), then core-api started: it stops with `Found non-empty schema(s) CORE_DEV but no schema history table`. After `docker compose down -v` and `docker compose up` (README procedure) the first and second starts above succeeded.

### M6: compose smoke through main-api (baseline: smoke test of 2026-12-02)

| Call | Answer |
|---|---|
| `GET /events/all` (user 2000) | 200, five events ordered by id |
| `GET /events/5/details` | 200, seats S1 to S10 in order |
| `GET /events/5/details`, invalid token | 401, 10051 |
| `POST /reservation` event 5, S8, C0002 | 200, transaction id, event name, start and end time |
| same seat again | 400, 20010 |
| event 5, S7 with C0001 (card of another user) | 400, 10100 |
| event 4, S1 with C0002 (4500 > 500) | 400, 10101 |
| event 1 (started) | 400, 20011 |

Afterwards: C0002 balance 500 (2000 - 1500), one `RESERVATION` row (event 5, S8, `NEW`), journal entries from CORE-API, TICKET-API and MAIN-API (`TOKEN_VALIDATION`, `PAYMENT`, `SEAT_RESERVATION`, `ERROR`). The behavior equals the baseline, including the known defect that FEAT-01 removes (a seat stays reserved at the partner after a rejected payment).

## Observations

- Flyway warns `Using MySQL 9.7 which is newer than the version Flyway has been verified with (9.4)`; migrations work. Revisit when the BOM brings a newer Flyway.
- The baseline keeps `INT(10)` display widths, so MySQL warns 1681 (deprecated display width) during `V1`; the schema is unchanged on purpose. A later migration may drop the widths.
- During the online build Maven tried the repository `flyway-community-db-support` (GitHub Packages) declared in a Flyway POM and got 401; every artifact came from Maven Central. `.mvn/settings.xml` has no mirror, so POM-declared repositories are contacted. A `mirrorOf` `*` to Central would block that; not changed in P0.

## DoD P0

- [x] V0 passed and recorded here.
- [x] No schema object is created outside Flyway; `ddl-auto` stays `none`.
- [x] README note for developers: rebuild the local database once (`docker compose down -v`).
- [x] Committed on the feature branch.
