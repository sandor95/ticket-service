# 0010. Database migrations with Flyway

- Status: accepted (product owner, 2026-12-03)
- Date: 2026-12-03
- Door: one-way (how every schema changes from now on)

## Context

The schemas of core-api, partner, ticket-api and journal-api live only in the MySQL init scripts under `tools/database/` (tables and seed data together). They run once, on the first start of an empty database container; an existing database never sees a change, so every schema change so far needed `docker compose down -v`. The Testcontainers ITs copy the same scripts into the container and run them through `exec`.

FEAT-01 (ADR-0009) adds columns and tables in four services, and the services will run in several pods (decided 2026-12-03), so the schema has to evolve in place, in order, and safely when several instances start at once.

## Decision

1. Each service owns its schema and applies it with Flyway at startup (`spring-boot-starter-flyway`, which brings `flyway-core` and the Spring Boot 4 auto-configuration, and `flyway-mysql`; versions managed by the Spring Boot BOM). Migrations live in `src/main/resources/db/migration` of the service, named `V<n>__<description>.sql`, forward-only.
2. The first migration of each service is today's schema from its init script, without seed data (`V1__baseline.sql`).
3. Seed data moves to `src/main/resources/db/seed` of the service, a location that only the local profile and the ITs add (`spring.flyway.locations`). Production-like environments never load it.
4. `tools/database/init.sql` keeps only what an application cannot create for itself: databases, users and grants. The other init scripts are removed.
5. Flyway connects with a migration user that may change the schema (`FLYWAY_USER`, `FLYWAY_PASSWORD`; local default: the existing admin user); the application keeps its user with data rights only.
6. `spring.jpa.hibernate.ddl-auto` stays `none`; Hibernate never changes the schema.
7. The Testcontainers ITs run `init.sql` only; the application context migrates the schema and loads the seed location.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| **Flyway** (chosen) | plain SQL, small, Boot auto-configuration, database lock against parallel migrations | community edition has no undo migrations |
| Liquibase | rollback descriptions, database independence | XML/YAML changelogs, heavier; database independence is not needed |
| Keep the init scripts | nothing new | no change reaches an existing database; every change needs a rebuild; no order or history |

## Consequences

- Several pods may start together: Flyway takes a database lock, so one instance migrates and the others wait.
- A migration must stay compatible with the previous application version while pods are replaced one by one (expand, then contract in a later release).
- Existing local databases are rebuilt once (`docker compose down -v`), after that never again for a schema change.
- Rollback: forward-only; a faulty migration is corrected by a new migration, or the database is restored from a backup.
- The seed data uses relative dates (T-04 D7); it is loaded when the seed location runs for the first time.

## Verification

- Every service starts against an empty database and creates its schema; a second start applies nothing.
- The Testcontainers ITs pass without copying schema scripts.
- `flyway_schema_history` exists in every service database.
