---
title: Lessons from the Tickr setup session
date: 2026-11-26
status: decided
source: Tickr setup session 2026-11-26
---

# Lessons from the Tickr setup session

## 1. Product-owner decisions and corrections

| # | What happened | Lesson |
|---|---|---|
| 1 | Plan was "infra → technologies → perfect spec" | SDD order is constitution → spec → clarify → plan → tasks → implement ([../methodology/sdd-process.md](../methodology/sdd-process.md)) |
| 2 | Isolation rules were stated as a cornerstone | Strictest reading wins: no internal names even in exclusion lists ([../methodology/isolation-pattern.md](../methodology/isolation-pattern.md)) |
| 3 | "May record as a new product in the KB" was followed by "KB writes generic only" | The later, stricter rule supersedes; no project folder in the shared KB |
| 4 | Technical requirements: latest LTS Java, latest GA frameworks, clean code, clean architecture, Checkstyle, ADRs, draw.io diagrams, Maven | Recorded as decided baseline; "clean code" made measurable; each with an ADR |
| 5 | Single-module proposal → "multi-module is fine" | Multi-module with compiler + Enforcer + ArchUnit ([../engineering/clean-architecture-multimodule.md](../engineering/clean-architecture-multimodule.md)) |
| 6 | Project settings should use the developer's basic Maven settings | Maven settings cannot include another file; the effective content is reproduced in `.mvn/settings.xml` |
| 7 | Product owner draws draw.io diagrams | Agent reads XML + PNG, writes back an interpretation, uses it only after confirmation ([../engineering/drawio-diagrams.md](../engineering/drawio-diagrams.md)) |
| 8 | "Don't deal with pre-plan items now" | Keep scope to what was asked; park open items in the spec's question table |

## 2. Agent working rules that applied

- A question ("Can we…?", "How could…?", "Lehet…?", "Hogyan…?") gets an answer, a short how-to and the hard-to-undo consequences; act only after a later confirmation. Ambiguous wording counts as a question.
- Commit, push or change Git state only when explicitly asked. Commit messages: English Conventional Commits, no co-author or attribution trailer.
- Reply in the user's language; repository artifacts in English; keep technical terms in English inside a non-English reply.
- Act as a peer reviewer: challenge the plan (XY problem, missing NFR, hidden coupling) and state severity (blocker, major, minor, nit). Once decided, disagree and commit.
- Keep observed, hypothesis and verified apart; report verification exactly as it was run.

## 3. Findings worth remembering

- **Catch-all mirror trap:** a user-level `settings.xml` with `<mirrorOf>*</mirrorOf>` silently routes a private project's build through an organisation's repository. Check it before the first build of any side project.
- **Toolchain check first:** verify the JDK required by the baseline exists; the default `java` on the PATH may be older.
- **Checkstyle limits:** there is no built-in check for nested ternaries, and a "review above 30 lines" threshold cannot fail a build; such rules stay review items.
- **Generator flags follow the framework line:** OpenAPI generator options written for one Spring Boot major line must be re-verified for the next.
- **Digest discipline:** when a knowledge base offers digests, read the digest first and grep the full document only for gaps.
