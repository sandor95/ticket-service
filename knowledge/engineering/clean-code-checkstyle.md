---
title: Measurable clean code with Checkstyle
date: 2026-11-26
status: proposed
source: Tickr constitution P-10 and ADR-0004 (proposed)
---

# Measurable clean code with Checkstyle

## 1. Principle

"Clean code" is a set of concrete rules (see [engineering-rules-digest.md §2](engineering-rules-digest.md#2-java-code)). Every rule a tool can check is checked by a tool; only the rest goes to review.

| Enforced by | Rules |
|---|---|
| Checkstyle | method length (fail > 50), ≤ 4 parameters (constructors exempt), nesting depth ≤ 3, no star imports, naming conventions, no `I` prefix, no empty catch blocks, restricted generic catch |
| Architecture tests | dependency rule, capability boundaries, banned package names, controller rules, cycles |
| Review | domain naming, one abstraction level, nullability, error classification, nested ternaries (no built-in check), methods between 30 and 50 lines |

## 2. Checkstyle setup

- Project-owned `config/checkstyle/checkstyle.xml`, based on the Google ruleset with 4-space indentation, line length 120 and the limits above.
- `config/checkstyle/suppressions.xml`: every entry has a reason; generated sources excluded by path.
- `maven-checkstyle-plugin` in `validate`, `failOnViolation=true`, `violationSeverity=warning`, `includeTestSourceDirectory=true`.
- Pin the Checkstyle engine explicitly to a release that parses the project's Java version (the plugin's default engine is often older).
- The IDE plugin uses the same file.
- Prove it works: a deliberately violating sample must fail the build once.
- If formatting noise dominates, add a formatter (e.g. Spotless) as a separate decision.
