---
title: The Docker VM clock steps back on the development machine
date: 2026-12-08
status: open
source: measurements in a container on 2026-12-08 during T-23 (specs/todo-23-header-case/strict-header-report.md section 4); project status assessment of 2026-12-08
---

# The Docker VM clock steps back on the development machine

## Observed

- The clock of the Docker VM (WSL 2) stepped back by up to 1.27 s within a 20 s window, measured inside a container.
- After a restart of WSL and Docker a step of 0.71 s was still measured. A restart reduces it; it does not remove it.
- The JVMs of the build run on the Windows clock, the MySQL containers on the VM clock. The two can disagree by more than a second, in either direction.

## Effect on the build

| Test | How it fails |
|---|---|
| partner ShedLock ITs (`SeatHoldScenarioIT.s18…`, `HoldExpiryTwoInstancesIT`) | ShedLock with `usingDbTime` releases with `LOCK_UNTIL = UTC_TIMESTAMP(3)`; after a step back the next round sees `LOCK_UNTIL <= UTC_TIMESTAMP(3)` false and logs "It's locked." |
| `RequestFlowSystemIT.s15` (token expiry) | a 1 s token validity window could be stretched by a step back (core-api and MySQL share the VM clock, so the clock mix of review p-1 was not the cause); fixed in T-31 |
| any assertion that compares a database time with a JVM time | a margin under about 1.5 s is not safe on this machine |

## Rules

- A red `all` with one of these signatures is checked against this note before it is read as a product defect; the build log and the service logs are kept as evidence.
- Do not raise a product timeout or job interval to hide it (`CLAUDE.md`, quality gates). The fix belongs in the tests: one clock per assertion, or a margin above the measured step (TODO T-31).
- Done in T-31 (2026-12-08): the token-expiry scenario expires the token by a whole minute, and the partner ShedLock ITs repeat a skipped direct job call for up to 5 s.
- Do not start, stop or reconfigure Docker or WSL from an agent session; a restart is the user's step.
