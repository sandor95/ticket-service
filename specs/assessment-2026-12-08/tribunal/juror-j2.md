# Juror J2 (operations and reliability), phase 3

Verbatim final message of juror J2 (Plan type, sonnet), 2026-12-08. Read order: Brief B, Brief A, rebuttal by B, rebuttal by A.

I read the following for these verdicts:
- PaymentController.java:96-129
- ReservationServiceImpl.java:95-155
- ReservationLockServiceImpl.java (all)
- V3__money_as_decimal.sql (all)
- pom.xml:310-348 (grep)
- tools/docker-compose.yml (grep)

## 1. Verdicts

- **BB-1 (core-api void/refund unauthenticated):** SUPPORTED as code; reachability UNDETERMINED.
  - Verified lines 112-113 and 125-129: no credential parameter.
  - Severity: major as a design gap; minor to major in impact, depending on exposure.
  - The decisive measurement is how core-api is deployed (ingress or network policy).
  - Docker-compose has only two `ports:` entries (lines 7 and 26) and does not run the Java services, so the repo shows no isolation either way.
  - OPINION: since main-api is the gateway, "network is the control" is a legitimate answer, but it must be written in an ADR, not assumed.
- **BB-2 (default partner key):** SUPPORTED, minor. Not re-read; both sides agree.
- **BB-3 (URI `..` bypass):** UNDETERMINED.
  - Decided by B's M-1 (`curl --path-as-is`). Not evidence until run.
  - The T-32 half is known, minor.
- **BB-4 / A-C1-3 (unlock replaces a decided answer):** SUPPORTED.
  - `finally { lockService.unlock(lock); }` at ReservationServiceImpl.java:121-123 is unguarded, and `unlock` is REQUIRES_NEW/SERIALIZABLE (LockServiceImpl:30).
  - Severity is minor for money: UQ_EVENT_SEAT prevents a double sale, as A says. B's "pay twice" is unsupported.
  - Severity is major for priority: the answer is wrong and has no transactionId, the decision is made, and the fix is small.
  - T-19 raising the likelihood: hypothesis.
- **BB-5 (takeLock catch hides cause):** SUPPORTED, minor (lines 129-131 verified). Add it to T-18.
- **BB-6 (X-User-Token gives 10050):** NOT SUPPORTED as a new finding. It is decided in ADR-0013 and logged. Nit.
- **BB-7 / A-C2-2 (V3 two ALTERs):** SUPPORTED as to script shape.
  - Lines 8-14 hold two ALTERs, and line 6 sets a 30 s lock wait, which makes the timeout path real.
  - The failure chain (non-transactional DDL, half-applied, Flyway marks failed) is inferred, high-ish confidence.
  - Severity: major if V3 has run in any shared environment or will meet a rolling deploy; minor otherwise.
  - Deciding fact: has V3 run anywhere shared? Deciding measurement: B's M-2.
  - The cheapest mitigation is a split into two files, which is only possible while V3 has not run anywhere.
  - A's "handled by documentation" is NOT SUPPORTED as a mitigation for the half-applied state, and `down -v` is not a repair on shared data.
- **BB-8 (journal is fire-and-forget):** SUPPORTED as a fact, minor.
  - A is right that money state lives in the DB.
  - Operator alerts that depend on the lossy journal are an observability gap, not a correctness gap.
- **BB-9 / A-C4-1 (gate exclusions):** SUPPORTED as a fact (pom.xml:310-313 and 345-348 exclude Controller, Error, Gateway).
  - The weakness is UNDETERMINED, decided by M-3.
  - Severity: major for the test signal, since the payment-outcome mapping is outside the mutation gate.
  - At minimum CLAUDE.md should state the exclusions.
- **BB-10 / A-C4-2 (flakes):** PARTIAL, major.
  - Both agree on the facts.
  - A's "only false reds" is NOT SUPPORTED, because TODO T-31 itself says s18 is a product-state fault and D28-8 lets a red count as green.
  - The fact that s15 is missing from T-31 is SUPPORTED.
  - The decider is five consecutive runs.
- **BB-11 (drift unmeasured):** SUPPORTED, major for T-25 readiness. Known, and unmeasured until M-4.
- **BB-12 (T-25 plan v6 unrevalidated, bundled scope):** UNDETERMINED. Neither side verified plan.md:3. Severity: major as a decision, not as a defect.
- **BB-13 (stale TODO statuses):** SUPPORTED by both. Minor to major. Cheap fix.
- **BB-14 (T-25 prerequisites):** PARTIAL.
  - A is right that the T-29 gate release and the full T-31 closure need not block T-25.
  - B is right that the BB-1 policy, T-20/T-17/T-18, the V3 decision and the status fixes should come first.
- **A-C2-1 (ShedLock, dead-pod pause bounded):** SUPPORTED, no finding. ReconcilerJob has `@SchedulerLock` with lockAtMostFor 10 min and lockAtLeastFor 30 s.
- **A-C3-1 (partner "not exposed"):** NOT SUPPORTED as stated, since nothing in the repo shows it. The impact stays minor.

## 2. Claims both sides missed

- **J2-1 | C2 | minor | hypothesis | medium.** A failed `unlock` leaves the user's lock row.
  - The user is answered 409 20012 on retry until the reconciler's `releaseStaleLocks` runs.
  - That interval is bounded by the reconciler round (60 s) plus minAge (not read).
  - So T-20 has a second effect: the buyer is blocked after the 500/202.
  - Evidence: LockServiceImpl:31-35, Reconciler.java:60.
  - Falsify: read the minAge default.
- **J2-2 | C2 | minor | verified (absence) | medium.** The services include only the actuator starter (app/pom.xml:43).
  - I found no management or probe configuration in the application yml files, and no metrics registry.
  - Multi-pod readiness and liveness are therefore unconfigured, and money-path failures are observable only through logs.
  - Falsify: find the actuator exposure settings or a metrics dependency.
- **J2-3 | C2 | minor | inferred | medium.** V3 relies on `SET SESSION lock_wait_timeout`.
  - This is safe only if Flyway runs the whole script on one connection (it does by default), but nothing tests the timeout path.
  - It is an extension of M-2.

## 3. Recommendations (ordered)

1. Decide first: is core-api reachable by anything other than ticket-api? Write an ADR line or add a caller check (BB-1). Also ask whether V3 has run in a shared environment.
2. If V3 has not run, split it into two files before the first shared deploy. This is cheap now and impossible later. If it has, run M-2 in a test copy and add a repair step to the runbook.
3. Fix T-20, T-17 and T-18 (including takeLock) together, each with a failing-first test. Include a test that a failed unlock keeps the answer (M-5).
4. Run M-1 (path bypass) and M-3 (Pitest without the exclusions) as measurements. Then fix T-32 and state the exclusions in CLAUDE.md regardless.
5. Close T-31 (five green runs, s15 added), and retire the "one known failure counts as green" rule. Do this before T-25's error-body rewrite, which needs a trustworthy signal.
6. Run M-4 (spec drift), correct TODO statuses, revalidate plan v6, and decide whether ProblemDetail is split from the generator migration.
7. T-30, the T-29 gate release and the minor residues wait.

OPINION on all the ordering above: the V3 split is the only item with a closing window.

## 4. Open questions for the user

- Has core-api V3 run in any shared or long-lived database?
- How is core-api deployed, and is it reachable from outside the service network?
- Is the "one known T-31 failure counts as green" rule acceptable once the services run in several pods?
- What is the minAge default for stale locks, and is a blocked buyer for that interval acceptable?
- Are readiness probes and metrics in scope for the multi-pod rollout?
