# 0004. Mandatory Checkstyle with a project ruleset

- Status: proposed
- Date: 2026-11-26
- Door: two-way

## Context

T-06 makes Checkstyle mandatory; P-10 requires that every clean-code rule a tool can check is checked by a tool. The shared KB's Java code rules define the limits. The bundled Checkstyle rulesets (Sun, Google) do not match those limits as they are.

## Decision

1. **Ruleset:** a project-owned `config/checkstyle/checkstyle.xml`, starting from Checkstyle's Google ruleset with these changes:
   - 4-space indentation, line length 120;
   - `MethodLength` max 50 (fail), `ParameterNumber` max 4 (constructors exempt), `NestedIfDepth`/`NestedForDepth`/`NestedTryDepth` configured so that nesting depth stays at most 3;
   - nested ternaries have no built-in check; they stay a review item unless the plan finds a suitable check;
   - `AvoidStarImport`, `EmptyCatchBlock`, `IllegalCatch` (except at documented boundaries via suppression), `MissingSwitchDefault` only where the switch is not exhaustive;
   - naming checks consistent with the KB naming rules (no `I` prefix on interfaces).
2. **Suppressions:** `config/checkstyle/suppressions.xml`, each entry with a reason; generated sources are excluded by path.
3. **Build:** `maven-checkstyle-plugin` bound to `validate`, `failOnViolation=true`, `violationSeverity=warning`, `includeTestSourceDirectory=true`. The Checkstyle engine version is pinned explicitly to a release that parses the Java version of T-01.
4. **IDE:** the same file is used by the IDE plugin, so violations are visible before the build.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| Google ruleset unchanged | zero maintenance | 2-space indentation, 100 columns; does not encode the KB limits |
| Sun ruleset | bundled | outdated, noisy (Javadoc on everything) |
| Checkstyle plus a formatter (Spotless) | formatting never fails a build | another plugin; decided separately if formatting noise appears |

## Consequences

- A violation fails the build early (validate phase), before tests run.
- The method-length review threshold of 30 lines cannot fail the build; it stays a review item.
- The ruleset is project code: changing it is a reviewed change.

## Verification

`./mvnw verify` reports zero violations; a deliberately violating sample in the plan of slice 001 proves the build fails.
