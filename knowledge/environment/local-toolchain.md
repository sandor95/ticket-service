---
title: Local toolchain state on the development machine
date: 2026-11-26
status: decided
source: session checks on 2026-11-26
---

# Local toolchain state on the development machine

| Tool | Found | Consequence for Tickr |
|---|---|---|
| JDK 25 (T-01) | OpenJDK 25.0.2 at `C:\java\openjdk-25.0.2` (verified with `java -version`) | set `JAVA_HOME` to this path before every build; the default `java` on the PATH is an older JDK |
| Other JDKs | Temurin 8, 11, 17, 21 under the user's `.jdks` | not used for Tickr |
| Maven | System Maven 3.6.3 | not used for builds; the Maven Wrapper pins its own version once it exists (ADR-0002) |
| Maven user settings | user-level `settings.xml` with a catch-all mirror to a non-public repository | never used for Tickr (F-01) |
| Maven basic settings | `~/.m2/settings_basic.xml`: no mirror, no server, local repository `C:/maven/repository2` | reproduced in `.mvn/settings.xml`, activated by `.mvn/maven.config` (ADR-0006); verified that resolution uses only that local repository and Maven Central |
| Docker | Docker 29.x available | Docker Compose (C-03) and container builds are possible |
| draw.io | draw.io desktop installed (`C:\Program Files\draw.io\draw.io.exe`) | command-line export for ADR-0005 is available |
| Git | the project folder is not a Git repository yet | initialise before the first commit |

## Build command on this machine (bash)

```bash
JAVA_HOME="/c/java/openjdk-25.0.2" ./mvnw verify
```

PowerShell:

```powershell
$env:JAVA_HOME = 'C:\java\openjdk-25.0.2'; .\mvnw.cmd verify
```
