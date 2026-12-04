---
title: Local toolchain state on the development machine
date: 2026-11-27
status: decided
source: checks during the Spring Boot 4.1 / Java 25 upgrade, 2026-11-26 and 2026-11-27
---

# Local toolchain state on the development machine

| Tool | Found | Consequence for ticket-service |
|---|---|---|
| JDK 25 | OpenJDK 25.0.2 at `C:/java/openjdk-25.0.2` | the build JDK since the upgrade: `--java-home C:/java/openjdk-25.0.2` for the `ticket-build` skill |
| JDK 17 | Temurin 17.0.11 at `C:/java/temurin-17.0.11` | only for states before the Java 25 move: tag `baseline` (original state) up to commit `91fdc5d` (the parent of `252a144`, which moved the build to Java 25); tag `spring-boot-4.x` marks the upgraded state |
| Default `java` / `JAVA_HOME` | Java 21 | not the project JDK; the build script takes the JDK from `--java-home` |
| Other JDKs | under the user's `.jdks` | non-ASCII path; not used |
| Maven | Maven Wrapper 3.3.4 with Maven 3.10.2 (`./mvnw`, downloaded to `~/.m2/wrapper`) | the build tool; the machine's Maven 3.6.3 is no longer used |
| Maven settings | `.mvn/maven.config` forces `.mvn/settings.xml` (Maven Central only, no local repository path) | the user-level settings are never read |
| Local Maven repository | `C:/maven/repository2`; the user-level `~/.m2/repository` may hold artifacts fetched through an organisation's mirror | pass `--maven-repo C:/maven/repository2` to the build scripts (or set `TS_MAVEN_REPO`) |
| `MAVEN_ARGS`, `MAVEN_OPTS` | set on the machine with `javax.net.ssl.trustStore*` | must not reach the build; `ticket-build` removes them |
| TLS to Maven Central | the JDK default trust store fails (PKIX) | `ticket-build --online` sets `MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT` for its own run only |
| User home | non-ASCII path | JDK unix-domain sockets fail in the temp directory; `ticket-build` sets `-Djdk.net.unixdomain.tmpdir=C:/temp/jdk-uds` through `JAVA_TOOL_OPTIONS`; a service started by hand (`java -jar`) needs the same option, or it stops at start (`Unable to establish loopback connection`) |
| Docker | Docker Engine 29.9.2 | Testcontainers needs 2.0.2 or later (2.0.5 in use); the Testcontainers copy API delivers no file on this host, the IT base classes copy files through `exec` |
| Time zone | Central Europe (Europe/Budapest) | the ITs pin `Europe/Budapest` explicitly |
| Git | repository-local identity configured | commits use the repository-local identity; the global identity stays unchanged |

## Build commands on this machine

All Maven work goes through the `ticket-build` skill:

```bash
bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 all
bash .claude/skills/ticket-build/scripts/build.sh --online --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 compile
```

The second form is needed when new artifacts must be downloaded.
