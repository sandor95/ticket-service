# Architecture Decision Records

## 1. Rules

- One decision per file: `NNNN-<kebab-case-title>.md`, numbered consecutively, never renumbered or reused.
- **Required** before implementation for a one-way-door decision: schema, public API, data migration, vendor, framework, module structure, security model (constitution P-11).
- **Optional** for a two-way-door decision.
- Statuses: `proposed` → `accepted` | `rejected`; later `superseded by NNNN` or `deprecated`.
- An accepted ADR is immutable except for its status line. A changed decision is a new ADR that supersedes the old one.
- Only the product owner moves an ADR to `accepted`.
- Diagrams referenced by an ADR follow [../diagrams/README.md](../diagrams/README.md).

## 2. Index

| ADR | Title | Status |
|---|---|---|
| [0001](0001-record-architecture-decisions.md) | Record architecture decisions | accepted |
| [0002](0002-java-lts-latest-ga-frameworks-maven.md) | Latest LTS Java, latest GA frameworks, Maven Wrapper | accepted (versions pinned in the plan) |
| [0003](0003-clean-architecture-enforcement.md) | Clean architecture: multi-module back end, enforced by the compiler and architecture tests | proposed |
| [0004](0004-checkstyle-ruleset.md) | Mandatory Checkstyle with a project ruleset | proposed |
| [0005](0005-drawio-diagrams.md) | draw.io diagrams: source plus exported SVG | proposed |
| [0006](0006-isolated-maven-build-settings.md) | Isolated Maven build settings | proposed |
| [0007](0007-upgrade-to-spring-boot-4-1-and-java-25.md) | Upgrade to Spring Boot 4.1 and Java 25 | accepted |

Expected next ADRs (plan of slice 001): front-end framework, database engine, migration tool, attachment storage, authentication, front-end linting.

## 3. Template

```markdown
# NNNN. <Title>

- Status: proposed
- Date: YYYY-MM-DD
- Door: one-way | two-way

## Context

<Forces, requirements (with IDs), constraints.>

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
