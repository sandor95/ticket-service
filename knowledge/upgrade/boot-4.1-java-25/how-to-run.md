---
title: How to run the Spring Boot 4.2 / Java 25 upgrade with an agent
date: 2026-11-26
status: proposed
source: planning session of 2026-11-26
---

# How to run the upgrade with an agent

Step-by-step guide for the person who starts and steers the agent. The agent's own instructions are in [runbook.md](runbook.md).

## 1. Before the first session (you)

1. **Downloads without the machine trust store (runbook P-1).** Make Maven Central reachable for a JDK that has no trust-store setting from `MAVEN_ARGS` / `MAVEN_OPTS`. Check:
   ```bash
   bash .claude/skills/ticket-build/scripts/build.sh --online check
   ```
   It must end with `== check: OK` and no PKIX error.
2. **Docker** runs (`docker info`); the new regression tests use Testcontainers.
3. **JDKs:** Java 17 at `C:/java/temurin-17.0.11` (Phases 0 to 3) and Java 25 at `C:/java/openjdk-25.0.2` (from Phase 4).
4. **Decisions D-1 to D-5** (runbook section 2): decide them, or accept the recommendations.
5. **Clean state:** everything committed and pushed on `vibe-upgrade`.

## 2. Session plan

One session per phase group keeps each context small and gives you a review point:

| Session | Phases | What you review afterwards |
|---|---|---|
| 1 | Phase 0 (safety net) | the contract JSON files under `src/test/resources/contract/` (they define "unchanged behavior"), test count, coverage and mutation baseline |
| 2 | Phases 1 and 2 (tooling, Boot 3.5) | POM diff, removed version pins, deprecation fixes |
| 3 | Phase 3 (Boot 4.2) | forced code changes (Jackson 3, generated clients, tests); every regression difference and how it was restored |
| 4 | Phases 4 and 5 (Java 25, images) | Checkstyle config changes, coverage and mutation score versus baseline, smoke-test results |
| 5 | Phases 6 and 7 (CI, docs, ADR) | workflow; after your push: the CI run |

Between sessions: read the phase report, push the branch if you agree, and answer the open questions in the next prompt.

## 3. Prompts

Start each session in this repository (the project `CLAUDE.md` and the `ticket-build` skill load automatically).

**Session 1**

```text
Read knowledge/upgrade/boot-4.2-java-25/runbook.md completely.
Decisions: D-1 = 9.7.4-oracle, D-2 = restclient, D-3 = yes, D-4 = Jackson 3, D-5 = 4.2.0.
Check the preconditions P-1 to P-5, create the branch and the tag, then execute Phase 0.
Use the ticket-build skill for every build, the web-research skill for every "verify" item,
the review-changes-and-fix-tests skill for the new tests, and the commit-message skill for every commit.
Do not push. Stop at the end of Phase 0 and report as described in section 9.
```

**Sessions 2 to 5**

```text
Read knowledge/upgrade/boot-4.2-java-25/runbook.md completely and continue on branch
upgrade/boot-4.2-java-25 with Phase <N> (and Phase <M>).
Decisions as before: <list, or changes>. Answers to the open items of the last report: <answers>.
Same skills and rules as in the runbook. Do not push. Stop at the end of the phase and report.
```

Replace the decisions with your own if you deviate from the recommendations.

## 4. Skills used

| Step | Skill | Why |
|---|---|---|
| Before session 1 (optional) | `engineering-review` | a short risk and rollback review of the runbook |
| Every build and test run | `ticket-build` | project settings only, `clean` every step, runs in a cheaper subagent |
| Every version, option name or migration detail marked "verify" | `web-research` | facts from the source of the right version, at low token cost |
| New and migrated tests | `review-changes-and-fix-tests` | test rules, coverage of the changed classes |
| Every commit | `commit-message` | English Conventional Commits without attribution trailer |
| After the last phase | `lessons-learned` | turn the session's findings into knowledge notes |

## 5. When the agent stops

The runbook's section 7 lists the stop conditions. Typical answers from you:

- **PKIX or missing artifact:** fix the download path (section 1, step 1), then tell the agent to continue the phase.
- **A regression test shows changed behavior:** decide whether the new behavior is acceptable. If yes, say so explicitly; the agent then updates the contract file in a separate commit. If no, the agent restores the old behavior.
- **A gate fails for a pre-existing reason:** decide whether to fix it now (new task) or to continue.

## 6. After the upgrade

1. Review the whole branch (`git log pre-boot4-upgrade..upgrade/boot-4.2-java-25`), push it, and watch the CI run.
2. Merge into `vibe-upgrade` when CI is green.
3. Remove the tags `pre-boot4-upgrade` and `regression-baseline` when they are no longer needed.
