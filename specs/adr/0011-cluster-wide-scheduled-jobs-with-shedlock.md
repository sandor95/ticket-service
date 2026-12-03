# 0011. Cluster-wide scheduled jobs with ShedLock

- Status: accepted (product owner, 2026-12-03)
- Date: 2026-12-03
- Door: two-way (the job lock can be replaced without changing any contract)

## Context

FEAT-01 (ADR-0009) introduces two scheduled jobs: the reconciler in ticket-api and the hold expiry job in partner. The services will run in several pods (decided 2026-12-03). Without coordination, every pod would run every round: the rows are protected by row locks and optimistic versions, but duplicated remote calls, journal entries and alert noise would follow, and the order of the work becomes unpredictable.

## Decision

1. Both jobs use Spring `@Scheduled` and ShedLock (`shedlock-spring`, `shedlock-provider-jdbc-template`; the latest GA version that supports the project's Spring Framework line, verified and pinned when it is added).
2. The lock table `SHEDLOCK` lives in the service's own database and is created by a Flyway migration (ADR-0010).
3. The lock provider uses the database time (`usingDbTime()`), so clock differences between pods do not matter.
4. Every job sets `lockAtMostFor` longer than its longest round and `lockAtLeastFor` shorter than its interval (values in the FEAT-01 plan, section 1).
5. The partner expiry job additionally reads its rows with `FOR UPDATE SKIP LOCKED`, so it never waits for a ticket that a request is changing.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| **ShedLock on the service database** (chosen) | small library; no new infrastructure; works the same locally and in pods | a pod that dies while holding the lock pauses the job until `lockAtMostFor` |
| One designated instance by configuration | no dependency | breaks when that pod is down or replaced; every deployment has to keep the flag on exactly one pod |
| Quartz in cluster mode | full scheduler with persistence and misfire handling | many tables and settings for two simple fixed-rate jobs |
| Platform leader election | no lock table | ties the services to one container platform; not available locally |

## Consequences

- With one pod, the behavior is the same as without ShedLock.
- If the pod holding a lock dies, the next round on another pod starts after at most `lockAtMostFor` (reconciler 10 min, expiry job 5 min); a hold can therefore stay up to that much longer than its expiry. The plan's invariants count with it.
- Changing to another mechanism later touches only the job wiring.

## Verification

- A unit test checks the lock annotations of both jobs; an IT with two application contexts on one database shows that one round runs once.
