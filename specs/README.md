# Tickr specifications

## 1. Process

Tickr follows spec-driven development. Each phase has one output, and a phase starts only when the previous output is accepted by the product owner.

| # | Phase | Question it answers | Output | Gate |
|---|---|---|---|---|
| 0 | Constitution | Which principles and constraints are non-negotiable? | [constitution.md](constitution.md) | accepted once, amended by explicit decision |
| 1 | Specify | What and why, without technology | `NNN-<slice>/spec.md` | no technology names; every requirement testable |
| 2 | Clarify | What is still ambiguous? | updated `spec.md` | no `[NEEDS CLARIFICATION]` left in the slice |
| 3 | Plan | How: architecture, data model, contract, infrastructure | `plan.md`, `data-model.md`, `contracts/`, `adr/` | complies with the constitution; one-way doors have an ADR |
| 4 | Tasks | In what order, in which testable steps? | `tasks.md` | every acceptance scenario maps to at least one task and test |
| 5 | Implement | — | code, tests | all acceptance scenarios pass as automated tests |

Rules:

- **Spec first:** a behavior change updates the spec before the code. Code that contradicts the spec is a defect of one of the two; decide which, then fix it.
- **Vertical slices:** each slice delivers user-visible value end to end (UI → API → database). The first slice is a walking skeleton.
- **Living documents:** a spec is never "finished"; it is accepted for one slice and revised when the next slice reveals something.

## 2. Layout

```
specs/
  README.md                  this file
  constitution.md            principles and constraints
  000-product/spec.md        product-level spec: vision, scope, domain, NFRs, open questions
  001-<slice>/               one folder per vertical slice
    spec.md
    plan.md
    data-model.md
    contracts/
    diagrams/                slice diagrams (.drawio + .svg)
    tasks.md
  adr/                       architecture decision records, see adr/README.md
  diagrams/                  product-wide diagrams, see diagrams/README.md
```

The layout is compatible with GitHub Spec Kit (`specs/NNN-feature/`), so the tool can be adopted later without moving files.

## 3. Status labels

Every requirement and decision carries a label, aligned with the knowledge base's confidence labels:

| Label | Meaning |
|---|---|
| `proposed` | Suggested, not yet accepted by the product owner |
| `decided` | Accepted by the product owner |
| `open` | Question without an answer |
| `implemented` | Built and covered by a passing automated test |
| `superseded` | Replaced; names the replacement |

## 4. Status

| Artifact | Status |
|---|---|
| constitution.md | v0.4: cornerstones, baseline T-01…T-08 and KB applicability `decided`; principles `proposed` |
| adr/ | 0001, 0002 accepted; 0003…0006 proposed |
| 000-product/spec.md | `proposed`, with open questions |
| slices | none yet |
