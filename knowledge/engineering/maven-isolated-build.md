---
title: Isolated Maven build for a private project
date: 2026-11-26
status: decided
source: the .mvn setup of this repository and session checks 2026-11-26
---

# Isolated Maven build for a private project

## 1. Problem

A user-level `~/.m2/settings.xml` may contain a catch-all mirror (`<mirrorOf>*</mirrorOf>`) to an organisation's repository. Every Maven build on the machine then resolves through it, including a private project's build. That violates isolation and fails anywhere else.

## 2. Solution

```
.mvn/
  maven.config      --settings=.mvn/settings.xml
  settings.xml      no mirrors, no servers, no credentials; Maven Central only
  wrapper/          Maven Wrapper (pins the Maven version)
```

- `.mvn/maven.config` is read by Maven ≥ 3.3.1 and by the wrapper, so every invocation from the project root uses the project settings.
- `--settings` replaces the user-level settings completely; the wrapper's Maven distribution brings a clean global settings file.
- POMs declare no repositories (Enforcer `requireNoRepositories`).
- Container builds use the same wrapper and settings.

## 3. Facts and pitfalls

- A Maven settings file **cannot include** another settings file. To "use" an existing clean settings file, reproduce its effective content.
- The relative path in `maven.config` assumes Maven is started from the project root.
- A `localRepository` path in the project settings is machine-specific: on another OS it becomes a relative directory. Keep it out of the committed settings and pass `-Dmaven.repo.local` per machine (here: `--maven-repo` of the build scripts).
- Whether Maven 3.x interpolates variables inside `maven.config` was **not verified**; do not rely on it.
- The IDE must be configured to use the wrapper and the project settings, otherwise IDE imports still use the user-level settings (residual risk).
- An agent must never work around a missing artifact by editing mirrors, proxies or truststores.

## 4. Verification

- A resolution error message or `help:effective-settings` lists only the intended local repository and Maven Central.
- A clean container build with only public internet access succeeds.

## 5. Related build rules

- Maven Wrapper only; the machine's Maven is not a build tool for the project.
- `JAVA_HOME` set explicitly to the baseline JDK; Enforcer `requireJavaVersion` and `requireMavenVersion` fail fast.
- Enforcer also: `dependencyConvergence`, `banDuplicatePomDependencyVersions`, `requireReleaseDeps`.
- Latest GA versions verified from public release sources and pinned; reviewed before each upgrade (`versions:display-dependency-updates`).
