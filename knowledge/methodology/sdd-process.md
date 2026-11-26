---
title: Spec-driven development (SDD) — process and pitfalls
date: 2026-11-26
status: decided
source: Tickr setup session 2026-11-26; reusable for any project
---

# Spec-driven development (SDD) — process and pitfalls

## 1. Core idea

The specification is the source of truth. **What and why** come first, without technology; **how** (stack, infrastructure, data model) comes after and is derived from the spec. Code follows the plan; a behavior change goes into the spec first.

## 2. Phases

| # | Phase | Question | Output | Gate |
|---|---|---|---|---|
| 0 | Constitution | Which principles and constraints are non-negotiable? | `constitution.md` | accepted once, amended only by explicit decision |
| 1 | Specify | What and why, no technology | `NNN-<slice>/spec.md` | no technology names; every requirement testable |
| 2 | Clarify | What is still ambiguous? | updated spec | no `[NEEDS CLARIFICATION]` left in the slice |
| 3 | Plan | How: architecture, data model, contract, infrastructure | `plan.md`, `data-model.md`, `contracts/`, ADRs, diagrams | complies with the constitution; one-way doors have ADRs |
| 4 | Tasks | Which ordered, testable steps? | `tasks.md` | every acceptance scenario maps to a task and a test |
| 5 | Implement | — | code, tests | acceptance scenarios pass as automated tests |

Tools that implement this flow: GitHub Spec Kit (constitution → specify → clarify → plan → tasks → implement), OpenSpec, Kiro (requirements → design → tasks). The phases are the same; a plain folder structure works without any tool. Keep the `specs/NNN-feature/` layout so Spec Kit can be adopted later.

## 3. Typical mistakes (observed and corrected)

| Mistake | Why it is wrong | Correct move |
|---|---|---|
| Describe the infrastructure first, then the technologies, then the spec | Solution-first: the spec bends to earlier tech choices; e.g. attachment storage cannot be chosen before the spec says whether and how many attachments exist | Constitution (only real constraints) → spec → plan (tech + infra) |
| "Polish the spec to perfection" before anything is built | Waterfall in disguise; the first slice always reveals gaps | Spec must be **testable**, not perfect; clarify per slice; the spec is a living document |
| Specify "everything" at once | Big bang; no feedback | Vertical slices; first a **walking skeleton** (one page → API → DB, started with one command) |
| Split into microservices / many deployables up front | No NFR justifies it for small volume; pure cost | Modular monolith; modules only for real boundaries |
| Treat decided constraints as plan items | They are not open | Put real constraints (e.g. "Java + Spring Boot", "docker compose") into the constitution |

## 4. Writing the spec

- **Users / personas**, **domain glossary**, **user stories with priorities** (P1 = MVP, P2, P3), each story an independently deliverable slice.
- **Acceptance scenarios** in Given / When / Then form, including the negative path.
- **Functional requirements** with IDs (`FR-001`), linked to stories.
- **NFRs** quantified (volume, response time, RPO/RTO, availability), each with a status.
- **Success criteria** measurable from the user's view.
- **Out of scope** list, explicit.
- **Open questions** table: question, recommendation, why it matters. Mark the spot in the text with `[NEEDS CLARIFICATION: Q-nn]`.
- Name one-way-door questions early (multi-tenancy, authentication model, delete semantics, audit): they change the data model.

## 5. Status labels

| Label | Meaning |
|---|---|
| `proposed` | suggested, not accepted by the product owner |
| `decided` | accepted by the product owner |
| `open` | question without an answer |
| `implemented` | built and covered by a passing automated test |
| `superseded` | replaced; names the replacement |

Rule: treat everything except `implemented` as unconfirmed; the current code wins over a document.

## 6. Folder layout

```
specs/
  README.md            process, layout, status table
  constitution.md
  000-product/spec.md  product-level spec
  NNN-<slice>/         spec.md, plan.md, data-model.md, contracts/, diagrams/, tasks.md
  adr/                 NNNN-<title>.md + README (rules, index, template)
  diagrams/            product-wide diagrams
knowledge/             project knowledge, separate from specs and code
```

## 7. Worked example

Tickr: [specs/README.md](../../specs/README.md), [specs/000-product/spec.md](../../specs/000-product/spec.md).
