# 0001. Record architecture decisions

- Status: accepted
- Date: 2026-11-26
- Door: two-way

## Context

Tickr is developed spec-driven by a single product owner with AI agents. Decisions taken in conversations are lost unless written down, and agents need the reasoning, not only the result, to stay consistent. Technical baseline T-07 requires ADRs.

## Decision

Architecture decisions are recorded as ADRs in `specs/adr/`, following the rules and template in [README.md](README.md).

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| Decisions inside plans only | one document less | reasoning scattered across slices; superseding is invisible |
| Wiki outside the repository | richer editing | not versioned with the code; violates F-02 |

## Consequences

- Every one-way-door decision costs one short document before implementation.
- Superseded decisions remain readable, so the history of the architecture is traceable.

## Verification

The Definition of Done of each slice checks that its one-way-door decisions have accepted ADRs.
