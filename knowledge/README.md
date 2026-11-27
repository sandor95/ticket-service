# Tickr knowledge store

Project knowledge that is neither a specification nor code (cornerstone F-03). The notes under `methodology/` and `engineering/` are written to be reusable on other projects; Tickr files are linked only as worked examples.

## 1. Index

| Note | Reusable | Content |
|---|---|---|
| [methodology/sdd-process.md](methodology/sdd-process.md) | yes | SDD phases, gates, typical mistakes, spec writing, labels, layout |
| [methodology/constitution-pattern.md](methodology/constitution-pattern.md) | yes | constitution sections, principles, classifying an external knowledge base, DoD template |
| [methodology/isolation-pattern.md](methodology/isolation-pattern.md) | yes | keeping a private project free of employer tooling and knowledge |
| [engineering/engineering-rules-digest.md](engineering/engineering-rules-digest.md) | yes | general engineering rules used: agent behavior, Java, architecture, contracts, runtime, tests, Maven, Git |
| [engineering/clean-architecture-multimodule.md](engineering/clean-architecture-multimodule.md) | yes | multi-module clean architecture with compiler, Enforcer and ArchUnit |
| [engineering/maven-isolated-build.md](engineering/maven-isolated-build.md) | yes | project-local Maven settings, wrapper, Enforcer, pitfalls |
| [engineering/clean-code-checkstyle.md](engineering/clean-code-checkstyle.md) | yes | measurable clean code, Checkstyle setup |
| [engineering/adr-practice.md](engineering/adr-practice.md) | yes | ADR rules, template, initial ADR set |
| [engineering/drawio-diagrams.md](engineering/drawio-diagrams.md) | yes | diagram storage, drawing rules, agent interpretation workflow |
| [lessons/2026-11-26-setup-session.md](lessons/2026-11-26-setup-session.md) | yes | decisions, corrections, agent working rules, findings |
| [domain/watch-collecting.md](domain/watch-collecting.md) | domain-specific | watch-collecting glossary, attributes, use cases, risks |
| [environment/local-toolchain.md](environment/local-toolchain.md) | machine-specific | JDK, Maven, settings, Docker, draw.io on the development machine |
| [lessons/2026-11-27-boot-4-1-java-25-upgrade.md](lessons/2026-11-27-boot-4-1-java-25-upgrade.md) | yes | behavior changes found by the regression net, environment traps, misleading configuration, working method |
| [upgrade/boot-4.1-java-25/runbook.md](upgrade/boot-4.1-java-25/runbook.md) | project-specific | step-by-step agent runbook: upgrade to Spring Boot 4.1, Java 25, newest plugins and images, regression safety net |
| [upgrade/boot-4.1-java-25/how-to-run.md](upgrade/boot-4.1-java-25/how-to-run.md) | project-specific | how to start and steer the upgrade agent: preconditions, session plan, prompts, skills |

## 2. What belongs here

| Belongs here | Belongs elsewhere |
|---|---|
| Domain notes | Requirements → `specs/` |
| Methodology and engineering patterns learned | Decisions → `specs/adr/` |
| Lessons learned | Code, build files, configuration → code folders |
| Environment facts | Generic rules for all projects → the shared knowledge base, written without any Tickr detail (F-04) |

## 3. Note format

```markdown
---
title: <short title>
date: YYYY-MM-DD
status: proposed | decided | open | superseded
source: <where the fact comes from>
---
```

- One topic per note; link related notes.
- Mark a replaced note `superseded` and name the replacement; never delete silently.
- No secrets, personal data or real collection data.
- No reference to any employer's tools, libraries or internal knowledge (F-01).

## 4. Promotion to the shared knowledge base

A note MAY be promoted only if it is useful beyond Tickr, rewritten in general terms: no Tickr name, domain, data model, decision or path. The Tickr note stays here.
