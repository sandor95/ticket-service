# 0002. Latest LTS Java, latest GA frameworks, Maven Wrapper

- Status: accepted (decision); exact versions `proposed` until pinned in the plan of slice 001
- Date: 2026-11-26
- Door: two-way for versions; one-way for the build tool

## Context

The product owner requires the latest LTS Java (T-01), the latest available frameworks (T-02) and Maven for the Java build (T-03). Cornerstone F-01 excludes any organisation-internal parent or dependency set.

## Decision

1. **Java:** the latest LTS release, today Java 25. Compiled with `maven.compiler.release` set to that version.
2. **Frameworks and libraries:** the latest GA release line at the time of pinning: Spring Boot and every library around it. No milestone, RC or snapshot.
3. **Parent:** `spring-boot-starter-parent` of that Spring Boot line. Versions it manages are not overridden without a documented compatibility reason (KB: MAVEN-PARENT-002/003, MAVEN-VERSION-001).
4. **Build tool:** Maven, invoked only through the Maven Wrapper (`mvnw`), which pins the Maven version. The machine's own Maven installation is not used.
5. **Pinning:** the plan of slice 001 verifies the current GA versions from public release sources, checks mutual compatibility (Spring Boot ↔ Java, OpenAPI Generator ↔ Spring Boot, annotation processors ↔ Java), and pins them.
6. **Staying current:** versions are reviewed at the start of every slice; a patch upgrade is routine, a new minor or major line is a reviewed change with its own commit.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| Previous LTS (Java 21) | widest library support; installed locally | contradicts T-01 |
| Latest non-LTS Java | newest features | six-month support window; contradicts T-01 |
| Gradle | faster incremental builds | contradicts T-03 |

## Consequences

- Some libraries may lag behind the newest Java or Spring Boot line; such a library is replaced or postponed, the baseline is not lowered.
- The development machine needs a JDK for T-01; builds can also run in a container image of that JDK.
- `java.version` and the Maven version are enforced by Maven Enforcer (KB: MAVEN-ENFORCER-001), so a wrong local JDK fails fast instead of producing a subtly different build.

## Verification

- Maven Enforcer: `requireJavaVersion`, `requireMavenVersion`, `dependencyConvergence`, `banDuplicatePomDependencyVersions`, `requireReleaseDeps`.
- `./mvnw versions:display-dependency-updates` at the start of each slice.
