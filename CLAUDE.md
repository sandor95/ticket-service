# ticket-service — agent instructions

ticket-service simulates a ticket reservation system as Spring Boot microservices: `main-api` (gateway), `core-api` (users, cards, payment, token validation), `ticket-api` (reservation), `partner` (fictive partner), `journal-api` (journal consumer), with shared libraries under `lib/`, MySQL and RabbitMQ. Overview: [README.md](README.md) and [docs/documentation/ticket_service_documentation.adoc](docs/documentation/ticket_service_documentation.adoc).

## Repository layout

| Path | Holds |
|---|---|
| `app/`, `lib/` | services and shared libraries (sources, build files, tests) |
| `docs/` | AsciiDoc documentation, architecture diagram, original task description |
| `tools/` | local infrastructure (`docker compose`), seed SQL, RabbitMQ definitions, Postman collection |
| `specs/adr/` | architecture decision records |
| `specs/feat-*/` | feature plans, validation scenarios and their simulation reports |
| `knowledge/` | project knowledge: environment facts, lessons learned, upgrade runbook |
| `TODO.md` | open findings to fix |

## Build

- **Every Maven run goes through the `ticket-build` skill** ([.claude/skills/ticket-build/SKILL.md](.claude/skills/ticket-build/SKILL.md)); never call `mvn` or `./mvnw` directly and never use the knowledge base's run-maven-tests skill here. The machine's `MAVEN_ARGS` and `MAVEN_OPTS` carry `javax.net.ssl.trustStore*` settings that must not reach the build; the skill's script removes them and, for `--online` runs, sets its own `MAVEN_OPTS` (the Windows certificate store) for that run only.
- **Never** build with the user-level Maven settings: they may route downloads through an organisation's repository. `.mvn/maven.config` forces `.mvn/settings.xml` (Maven Central only); do not bypass it with `-s` or `-gs`. Background: [knowledge/engineering/maven-isolated-build.md](knowledge/engineering/maven-isolated-build.md).
- Only `./mvnw`; the machine's own `mvn` is not a build tool for this project.
- Build with the JDK named in [knowledge/environment/local-toolchain.md](knowledge/environment/local-toolchain.md) (`--java-home`); the default `java` on the PATH is older than the project's Java version.
- Quality gates (Checkstyle, Enforcer, JaCoCo 97%, Pitest 97%) are never weakened to get a passing build. Both coverage gates exclude the same class groups (root `pom.xml`): `*Application*`, `*Configuration*`, `*Const*`, `*Controller*`, `*Exception*`, `*Error*`, `*Gateway*`, `*Mock*`, `model` packages and the generated `*MapperImpl`. The controllers are covered by the contract tests instead; a new exclusion is a gate change and needs the user's decision.
- **Pitest** is not bound to a step: run it as an extra goal with the `all` or `it` step (`build.sh all -- org.pitest:pitest-maven:mutationCoverage`), never with `unit`. In the `test` phase the reactor modules' `target/classes` directories are scanned as test roots, Pitest's green-suite precondition then fails on main classes, and the report shows a misleading timeout.

## Behavior and tests

- The contract tests (`src/test/resources/contract/`) define the external behavior. A contract file changes only with the user's approval.
- Known functional defects are characterized by tests marked `// characterizes current behavior, known defect`; fixing one is a reviewed change (see `TODO.md`).
- Architecture decisions that are hard to reverse get an ADR in `specs/adr/` ([specs/adr/README.md](specs/adr/README.md)).

## Shared knowledge base

- Read and apply its general topic rules (agent behavior, Java code, architecture, tests, resources, Git). A rule that presupposes an enterprise platform is not applied.
- Do not load or reuse its project folders (`projects/`): they describe other systems.
- Anything written there must be general and project-independent: no ticket-service name, domain, decision or path. Project knowledge goes to `knowledge/`.

## Language

- Repository artifacts (docs, knowledge, code, commits): English, except the existing Hungarian `README.md` and AsciiDoc documentation.
- Conversation with the user: Hungarian, technical terms in English.
