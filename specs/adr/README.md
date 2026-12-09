# Architecture Decision Records

## 1. Rules

- One decision per file: `NNNN-<kebab-case-title>.md`, numbered consecutively, never renumbered or reused. Numbers 0001 to 0006 belonged to removed records and are not reused.
- Required for a decision that is hard to reverse: schema, public API, message contract, data migration, vendor, framework, module structure, security model.
- Statuses: `proposed` → `accepted` | `rejected`; later `superseded by NNNN` or `deprecated`.
- An accepted ADR is immutable except for its status line. A changed decision is a new ADR that supersedes the old one.
- Only the product owner moves an ADR to `accepted`.

## 2. Index

| ADR | Title | Status |
|---|---|---|
| [0007](0007-upgrade-to-spring-boot-4-1-and-java-25.md) | Upgrade to Spring Boot 4.1 and Java 25 | accepted |
| [0008](0008-keep-the-implemented-api-instead-of-the-task-description.md) | Keep the implemented API instead of the task description's | accepted; partner part superseded by 0009 |
| [0009](0009-reserve-a-seat-with-hold-pay-confirm.md) | Reserve a seat with hold, pay, confirm | accepted |
| [0010](0010-database-migrations-with-flyway.md) | Database migrations with Flyway | accepted |
| [0011](0011-cluster-wide-scheduled-jobs-with-shedlock.md) | Cluster-wide scheduled jobs with ShedLock | accepted |
| [0012](0012-money-amounts-as-decimal.md) | Money amounts as decimal | accepted |
| [0013](0013-user-token-header-lower-case-one-line.md) | User token header: lower-case name, one line | accepted |

## 3. Template

```markdown
# NNNN. <Title>

- Status: proposed
- Date: YYYY-MM-DD
- Door: one-way | two-way

## Context

<Forces, requirements, constraints.>

## Decision

<What we do, stated as a rule.>

## Alternatives

| Option | Pros | Cons |
|---|---|---|

## Consequences

<Positive, negative, residual risk, rollback path.>

## Verification

<How we know the decision is followed.>
```
