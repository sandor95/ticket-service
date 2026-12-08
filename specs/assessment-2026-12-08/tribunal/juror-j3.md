# Juror J3 (engineering and delivery), phase 3

Verbatim final message of juror J3 (Plan type, sonnet), 2026-12-08. Read order: Brief A, Brief B, rebuttal by A, rebuttal by B.

J3 (engineering and delivery).
- Read: CLAUDE.md, the case file, the 4 papers.
- Checked directly: PaymentController.java, pom.xml, TODO.md, V3 SQL, ApiKeyFilter.java.

## 1. Verdicts

- **BB-1 (core-api void/refund unauthenticated):** SUPPORTED as a code fact.
  - I read `PaymentController.java:112` and `:125`, `@PostMapping(".../void")` and `".../refund"`. The grep shows X_USER_TOKEN is documented only at line 79, for `/pay`.
  - Severity: major as a design gap, but reachability is UNDETERMINED.
  - Deciding fact: is core-api reachable by a buyer, or is the network the control? Neither side shows this. A's compose-ports argument is inferred, and B's "JVMs, no isolation" is also unproven.
  - My severity: minor-to-major, set by that one answer. Cheap either way: one ADR line or a filter.
- **BB-2 (default partner key):** SUPPORTED, minor. Local-dev defaults in a simulation.
- **BB-3 (`..` bypass):** UNDETERMINED.
  - I read `ApiKeyFilter.java:36-37`. A raw getRequestURI is matched with AntPathMatcher, so the code path exists.
  - Whether Tomcat passes it is unproven.
  - Decider: B's M-1 (`curl --path-as-is`), about 5 minutes.
  - T-32 half: known, minor, one line.
- **BB-4 / T-20 / T-17 (500 becomes 202 without transactionId):** SUPPORTED as a fact (the code is unpatched).
  - Outcome severity is minor, because the UQ_EVENT_SEAT argument holds.
  - "Some will pay twice" is NOT SUPPORTED.
  - The priority is major only because the owner decision is 5 days old and the fix is small.
  - The T-19 likelihood link is a hypothesis.
- **BB-5 (takeLock catch not in T-18):** SUPPORTED, minor. Both sides agree. Add it to T-18.
- **BB-6 / A-C3-2:** NOT SUPPORTED as a new finding. It is the decided ADR-0013, and A conceded the residue (M-2, m-12).
- **BB-7 / A-C2-2 (V3, two ALTERs):** SUPPORTED.
  - I read the SQL: ALTER at lines 8 and 12, each adding a CHECK.
  - MySQL DDL is not transactional, so the half-applied state is real.
  - Severity depends on whether V3 has run in any shared environment, which nobody answered:
    - If not, splitting is a 10-minute edit, so do it.
    - If it has run, splitting is meaningless and only the runbook remains.
  - Rating: major until answered, then minor.
- **BB-8 (journal is lossy):** SUPPORTED as a fact, nit to minor. State lives in the DB.
- **BB-9 / A-C4-1 (gate exclusions):** SUPPORTED as a fact.
  - pom.xml:310-315 and 345-350 exclude Controller, Exception, Error, Gateway and model.
  - CLAUDE.md:23 states the gates without the exclusions.
  - Whether PaymentGateway is under-tested is UNDETERMINED. M-3 decides it: run Pitest with the Gateway exclusion removed, ticket-api only.
  - Severity: minor as a documentation gap now. It becomes major only if M-3 finds survivors.
- **BB-10 / A-C4-2 (flaky tests):** PARTIAL.
  - SUPPORTED: the fourth scenario, s15, is not in T-31 (open item p-1).
  - D28-8 ("one known failure counts as green") is a real hole for exactly these scenarios.
  - NOT SUPPORTED: "false red only". TODO.md describes s18 as a product-state fault, per B.
  - SUPPORTED as one data point: A's counter that the latest run was fully green.
  - Severity: major for the signal. T-31 is listed `minor` at TODO.md:38, so the label is wrong.
- **BB-11 (client/provider drift):** known, SUPPORTED, major.
  - n-17 shows drift exists.
  - M-4 is the cheapest measurement of all (a diff).
- **BB-12 (T-25 bundles four things; plan v6 draft):** SUPPORTED as a fact.
  - TODO.md:280 confirms the ProblemDetail error body inside T-25.
  - Splitting is a design decision, not a defect. A did not read plan.md:3.
  - Severity: minor as a defect, but major as a scoping risk.
  - OPINION: split the error body from generator adoption.
- **BB-13 (TODO.md stale):** SUPPORTED, major for planning.
  - I read TODO.md:3, "255 unit tests, 21 integration tests", against 1065.
  - Line 34 still says T-27 `open`. T-28 is already `done`, so the T-23/T-28/T-29 status text needs a sweep.
  - This is the cheapest, highest-leverage fix.
- **BB-14 (everything before T-25):** PARTIAL.
  - Not blockers:
    - The gate release: TODO.md:365 says T-25 is independent of T-29.
    - Full T-31 closure. T-25 rewrites error bodies, so the signal must be trusted, but the five green runs can run in parallel.
  - These are cheap and belong before T-25:
    - the BB-1 policy;
    - T-20, T-17 and T-18;
    - T-32;
    - the V3 split;
    - the doc corrections;
    - the T-25 ADR.
- **A-C1/C2/C5 claims:** SUPPORTED. A-C3-4 was overstated (A retracted it).
- **A-C3-1:** its "not exposed" premise is NOT SUPPORTED (nothing in the repo shows it).
- **C-1 (M-2 journal gap), C-2 (m-1 price unnormalized):** SUPPORTED by A's own concession, minor to major (M-2).

## 2. Missed

- **J3-1 (C7, minor, inferred, medium):** the TODO.md labels do not match the severities argued.
  - T-25 is `critical` and T-31 is `minor`, yet T-31 gates trust in the build.
  - Re-rate T-31 as major.
- **J3-2 (C6, minor, inferred, medium):** CLAUDE.md:23 omits the gate exclusions. This is a documentation fix, independent of M-3.
- **J3-3 (C4, minor, hypothesis, low):** the D28-8 green rule and the clock dependence (p-1) are unrecorded in TODO.md (A-C4-3, C-4). That is a tracking gap, not a product defect.

## 3. Recommendations (ordered)

1. Decide first (a 10-minute answer from the user): is core-api reachable beyond the service network, and has V3 run in any shared environment? These two answers set the severity of BB-1 and BB-7.
2. Run the cheap measurements: M-1 (the `..` bypass), M-4 (the spec diff), M-5 (an unlock-throws unit test).
3. Hour-scale edits:
   - Correct TODO.md: the header counts, the T-27 status, the "Still open" lines, the T-31 severity, and add s15 and p-1.
   - Add the gate exclusions to CLAUDE.md.
   - Add a T-18 line for takeLock.
   - Optionally write the T-29 report.
4. Small code fixes, each failing-test-first:
   - T-20, T-17, T-18 (with takeLock), T-32, M-2, m-1.
   - Add the core-api caller control (a filter, or an ADR "network is the control").
   - Split V3 only if it has not run.
5. Run M-3 once. Bring Gateway into the gates only if more than 3 mutants survive.
6. Close T-31 (five consecutive green runs, in parallel with step 7), then retire the D28-8 rule.
7. Write the T-25 ADR, revalidate plan v6, and decide the ProblemDetail split. T-30 follows T-25. Leave the T-29 gate release for later (OPINION: it is independent).

## 4. Open questions for the user

- Is core-api reachable from outside the service network in any deployment you plan?
- Has core-api V3 been applied to any shared or persistent database?
- Do you accept splitting the ProblemDetail change out of T-25, so the frontend meets one breaking wave per release?
- Should "one known T-31 failure counts as green" (D28-8) stay until T-31 closes?
