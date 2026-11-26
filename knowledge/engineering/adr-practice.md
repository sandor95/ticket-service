---
title: ADR practice
date: 2026-11-26
status: decided
source: Tickr ADR-0001 and specs/adr/README.md
---

# ADR practice

- One decision per file `NNNN-<kebab-title>.md`; numbers never reused or renumbered.
- **Required** before implementing a one-way door: schema, public API, data migration, vendor, framework, module structure, security model. Optional for two-way doors.
- Status flow: `proposed` → `accepted` | `rejected` → later `superseded by NNNN` | `deprecated`. Only the product owner accepts.
- Accepted ADRs are immutable except for the status line; a changed decision is a new, superseding ADR.
- A user-decided requirement can be recorded as an accepted ADR, while its open details (e.g. exact versions) stay `proposed` until pinned.
- Keep an index table in `adr/README.md` and list the expected next ADRs.

Template:

```markdown
# NNNN. <Title>

- Status: proposed
- Date: YYYY-MM-DD
- Door: one-way | two-way

## Context
## Decision
## Alternatives
| Option | Pros | Cons |
|---|---|---|
## Consequences
## Verification
```

Initial ADR set that worked for a new Spring Boot project: record decisions; Java LTS + latest GA frameworks + Maven Wrapper; clean architecture module structure; Checkstyle ruleset; diagram format; isolated build settings. Next: front-end framework, database engine, migration tool, attachment storage, authentication, front-end linting.

Worked example: [specs/adr/](../../specs/adr/README.md).
