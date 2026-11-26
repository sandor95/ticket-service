---
title: Isolating a private project from employer tooling and knowledge
date: 2026-11-26
status: decided
source: product-owner cornerstones, Tickr setup session 2026-11-26
---

# Isolating a private project from employer tooling and knowledge

## 1. The four cornerstones

| ID | Rule |
|---|---|
| F-01 | **No employer tooling.** The project never references, uses, wires in or depends on any tool, library, parent, starter, image, registry, repository mirror, template or convention of the author's employer or of any other organisation's internal platform. Applies to code, build files, build settings, configuration, container files, specifications, knowledge notes and commit messages. Public open source and self-written code only. |
| F-02 | **Self-contained sources.** Only own sources, only inside the project directory. |
| F-03 | **Own knowledge store.** Project knowledge lives in `knowledge/`, separate from code and specifications. |
| F-04 | **Shared knowledge base: generic only.** The machine's engineering knowledge base may be read and written, but writes are general and project-independent: no project name, domain, data model, decision or path. |

They are cornerstones: no trade-off, no exception, no "temporary" deviation.

## 2. Practical consequences

- Name nothing internal anywhere in the repository, **not even to say it is excluded**. Describe excluded rules generically ("presupposes a platform logging starter"), never by artifact name.
- Do not load the knowledge base's project folders that describe other (business) systems.
- Do not carry project knowledge back into the knowledge base's existing topic documents or business folders; a generalised lesson may be written there in project-independent words.
- A later, more restrictive statement of the product owner supersedes an earlier permission (here: "record the project as a new product in the KB" was superseded by "KB writes generic only").

## 3. Hidden coupling to watch for

| Coupling | How it sneaks in | Guard |
|---|---|---|
| Build tool settings | a user-level Maven `settings.xml` with a catch-all mirror routes **every** download through an internal repository | project-local settings forced by `.mvn/maven.config` ([../engineering/maven-isolated-build.md](../engineering/maven-isolated-build.md)) |
| IDE build | the IDE imports the project with the user-level settings | point the IDE to the wrapper and project settings |
| Base images | internal registry images in Dockerfiles | public, pinned images only |
| Parent POM / BOM | internal parent inherited out of habit | public framework parent |
| Conventions | internal package roots, logging context classes, starters | own root package, own configuration |
| Knowledge | internal rules copied verbatim from a shared knowledge base | classify (applies / replaced / irrelevant) and rewrite generically |

## 4. Verification

- Every dependency, plugin and image resolves from a public repository without credentials, through the project's own settings.
- A clean checkout builds on a machine without access to any internal network.
- A text search of the repository for the employer's names, package roots and internal artifact names returns nothing (keep the search pattern outside the repository).
