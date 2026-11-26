---
title: Constitution pattern for an SDD project
date: 2026-11-26
status: decided
source: Tickr setup session 2026-11-26; reusable for any project
---

# Constitution pattern for an SDD project

## 1. Sections

| § | Section | Content |
|---|---|---|
| 1 | Authority | What the constitution binds; precedence order; how it is amended |
| 2 | Cornerstones | Product-owner rules that are never traded off (e.g. isolation, see [isolation-pattern.md](isolation-pattern.md)) |
| 3 | Product constraints | Decided facts about the product (web app, back-end language, one-command start) |
| 4 | Technical baseline | Decided technical requirements (Java LTS, latest GA frameworks, build tool, Checkstyle, ADRs, diagrams), each pointing to its ADR |
| 5 | Principles | P-01…P-nn, each short, with the knowledge-base rule IDs it relies on |
| 6 | Knowledge-base applicability | Which external rules apply, which are replaced and by what, which are irrelevant |
| 7 | Definition of Done | Per-slice checklist |
| 8 | Amendment log | Date, version, change, who decided |

Precedence used: cornerstones > other product-owner decisions > rest of the constitution > applicable knowledge-base rules > industry practice.

## 2. Principles that proved useful

| ID | Principle | Essence |
|---|---|---|
| P-01 | Spec is the source of truth | spec → plan → tasks → code; a non-automated acceptance scenario is not done |
| P-02 | Simplicity first | one deployable back end, one front end; no broker, cache cluster or second service without a written requirement |
| P-03 | Contract first | OpenAPI before implementation; server interfaces and front-end client generated; `/api/v1/...` |
| P-04 | Schema by migration | versioned, ordered, reviewed scripts; no runtime schema generation; destructive change needs decision + recovery plan |
| P-05 | Clean architecture | dependency rule inward; pure domain; one use case per inbound port; capability-first packages; enforced by compiler + tests |
| P-06 | Tested by default | every acceptance scenario automated; 100% line/branch target for handwritten code; zero executed tests = failure |
| P-07 | Private by design | sensitive data never in logs/URLs; no secrets in the repository; dummy credentials in local compose |
| P-08 | Operable | health/info/prometheus on a separate management port; graceful shutdown; probes; structured logs with correlation id |
| P-09 | Reproducible | clean checkout builds without manual steps or credentials; pinned versions; no committed generated sources |
| P-10 | Clean code, measurable | tool-checkable rules are checked by tools (Checkstyle, architecture tests); only the rest is review |
| P-11 | Decisions and diagrams are product | ADR before a one-way door; immutable accepted ADRs; diagrams per plan; stale diagram = defect |

## 3. Classifying an external knowledge base

A shared knowledge base often mixes general engineering rules with rules bound to one organisation's platform (internal parent POM, internal images, platform starters, a DBA-run release process, a specific commercial database). Classify every rule you rely on:

| Class | Meaning | Record |
|---|---|---|
| Applies as written | general rule | list the rule IDs and their scope |
| Not applied — replaced | presupposes a platform the project cannot use | rule ID, reason (generic wording, no internal names), open-source substitute |
| Not relevant | technology not used | list; re-evaluate if introduced later |

Not applying a `MUST` of the knowledge base is a deviation: get the product owner's explicit decision and record it.

## 4. Definition of Done (template)

- [ ] Every acceptance scenario of the slice passes as an automated test.
- [ ] Build passes with zero Checkstyle violations and all architecture tests green.
- [ ] Contract, migrations and code agree; no generated source committed.
- [ ] One-command start works from a clean checkout, without credentials or internal network access.
- [ ] Coverage target met, or the gap reported.
- [ ] Every one-way-door decision has an accepted ADR.
- [ ] Diagrams exist, match the code, exports are current.
- [ ] No secret, personal or real data in the repository.
- [ ] Spec, plan and tasks reflect what was built; new knowledge is in `knowledge/`.

## 5. Worked example

Tickr: [specs/constitution.md](../../specs/constitution.md).
