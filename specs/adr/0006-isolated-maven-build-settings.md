# 0006. Isolated Maven build settings

- Status: proposed
- Date: 2026-11-26
- Door: two-way

## Context

Cornerstone F-01 forbids using any organisation's internal infrastructure, including repository mirrors. A development machine may carry user-level Maven settings with a catch-all mirror that routes every download to a non-public repository, and a local repository that already holds artifacts fetched that way. If the Tickr build used those settings, it would silently depend on that infrastructure, could pick up non-public artifacts, and would fail anywhere else.

## Decision

1. The repository contains `.mvn/settings.xml`, reproducing the developer's basic Maven settings (Maven settings cannot include another file): no mirrors, no servers, no credentials; Maven Central as the only repository; local repository `C:/maven/repository2`, the one the basic settings use.
2. `.mvn/maven.config` contains `--settings=.mvn/settings.xml`, so every `./mvnw` invocation uses it and never the user-level settings.
3. The Maven Wrapper downloads its Maven distribution from Maven Central (`.mvn/wrapper/maven-wrapper.properties`).
4. POMs declare no repositories (Maven Enforcer `requireNoRepositories`).
5. The container build uses the same wrapper and settings.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| **Project-local settings and local repository** (chosen) | isolation is part of the repository; no machine setup | a second local repository on disk |
| Documented manual switch of user settings | no extra files | easy to forget; changes the setup of other projects |
| Container-only builds | perfect isolation | slow feedback; IDE builds still use the machine settings |

## Consequences

- The local repository path is specific to this development machine; another machine needs its own value in `.mvn/settings.xml` (or the line removed to use the Maven default).
- `.mvn/maven.config` uses a path relative to the project root, so Maven is started from the project root.
- The IDE must be configured to use the Maven Wrapper and `.mvn/settings.xml`; otherwise IDE imports resolve through the user settings. This is a residual risk that only the build in point 2 guards against.

## Verification

- Resolution lists only the local repository `C:/maven/repository2` and Maven Central (checked on 2026-11-26).
- A build in a clean container without any network route other than the public internet succeeds.
