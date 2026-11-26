# Tickr — agent instructions

Tickr is a private, self-contained side project: a web application for cataloguing a personal watch collection. It is developed spec-driven (SDD).

## Cornerstones (MUST, non-negotiable)

These rules come from the product owner and override every other instruction, plan or knowledge-base rule. See [specs/constitution.md §2](specs/constitution.md#2-cornerstones).

1. **No employer tooling.** Tickr MUST NOT reference, use, wire in or depend on any tool, library, parent, starter, image, registry, template or convention of the author's employer, nor of any other organisation's internal platform. This applies to code, build files, configuration, container files, specifications, knowledge notes and commit messages alike. Only public open-source or self-written components are allowed.
2. **Self-contained sources.** Tickr produces only its own sources, inside this project directory.
3. **Own knowledge store, separated.** Project-specific knowledge lives in [knowledge/](knowledge/README.md), kept apart from the code and from the specifications.
4. **Shared knowledge base: generic only.** The engineering knowledge base on this machine (`$AGENTS_KB`) MAY be read and MAY be written, but anything written there MUST be general and project-independent: no Tickr name, domain, data model, decision or file path. Tickr-specific knowledge goes to `knowledge/`.

## Using the shared knowledge base

- Read and apply its general topic rules (agent behavior, Java code, architecture, tests, resources, Git) as classified in [specs/constitution.md §5](specs/constitution.md#5-knowledge-base-applicability).
- Do not load or reuse its project folders (`projects/`): they describe other systems.
- A rule that presupposes an enterprise platform is not applied; the constitution names the open-source substitute.

## Repository layout

| Path | Holds | Must not hold |
|---|---|---|
| `specs/` | constitution, specifications, plans, contracts, tasks, ADRs (`specs/adr/`), draw.io diagrams (`specs/diagrams/`, `specs/NNN-*/diagrams/`) | learned notes, code |
| `knowledge/` | project knowledge: domain notes, lessons learned, environment facts | specifications, code |
| code folders (decided in the plan) | sources, build files, tests | specifications, knowledge notes |

## Technical baseline (summary)

Latest LTS Java, latest GA frameworks, Maven via `./mvnw` only, clean code and clean architecture enforced by Checkstyle and architecture tests, ADRs for decisions, draw.io diagrams. Details: [specs/constitution.md §4](specs/constitution.md#4-technical-baseline).

- **Every Maven run goes through the `ticket-build` skill** ([.claude/skills/ticket-build/SKILL.md](.claude/skills/ticket-build/SKILL.md)); never call `mvn` or `./mvnw` directly and never use the knowledge base's run-maven-tests skill here. The machine's `MAVEN_ARGS` and `MAVEN_OPTS` carry `javax.net.ssl.trustStore*` settings that must not reach the build; the skill's script removes them and, for `--online` runs, sets its own `MAVEN_OPTS` (the Windows certificate store) for that run only.
- **Never** build with the user-level Maven settings: they may route downloads through an organisation's repository (F-01, ADR-0006). `.mvn/maven.config` forces `.mvn/settings.xml`; do not bypass it with `-s` or `-gs`.
- Use `./mvnw` once it exists; the machine's own `mvn` is not a build tool for Tickr.
- Set `JAVA_HOME` to the JDK named in [knowledge/environment/local-toolchain.md](knowledge/environment/local-toolchain.md) before every build; the default `java` on the PATH is older than T-01.

## SDD workflow

Read [specs/README.md](specs/README.md) before any change. The order is always: spec → clarify → plan → tasks → implement. A behavior change goes into the spec first, then into the code.

## Language

- Repository artifacts (specs, knowledge, code, commits): English.
- Conversation with the user: Hungarian, technical terms in English.
