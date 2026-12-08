# Juror J1 (product and business), phase 3

Verbatim final message of juror J1 (Plan type, sonnet), 2026-12-08. Read order: Brief A, Brief B, rebuttal by A, rebuttal by B.

J1 (product and business lens). I read CLAUDE.md, the case file, all four papers, and the cited code: PaymentController.java:96-129, ReservationServiceImpl.java:105-139, docker-compose.yml (greps), TODO.md (greps). I did not re-read pom.xml, ApiKeyFilter, V3, the logs or the ADRs; verdicts on those rest on the briefs' quotes and the other side's non-contest.

## 1. Verdicts

- **BB-1 (core-api void/refund/status unauthenticated):** SUPPORTED as code, UNDETERMINED as exposure. Severity: major on money impact, conditional on reachability.
  - I read PaymentController.java:112-113 and 125-129. Both methods take only the path id and call void or refund directly, with no credential.
  - docker-compose.yml has two `ports:` entries (lines 7 and 26) and no matches for core-api, ticket-api or partner, so the repo ships no deployment topology for the services. A's "partner not exposed" premise is therefore unsupported. B's exposure claim is equally unproven.
  - It is not in TODO.md: my grep for "void|refund" finds no authentication item.
  - Deciding check: ask the user how core-api is reached in the real deployment.
- **BB-3 (`..` bypass of the partner filter):** UNDETERMINED. B's measurement M-1 decides it.
  - If it confirms, partner hold/confirm/cancel would be open without a key, which is major.
  - Today it is a hypothesis; I treat it as unproven.
- **BB-2 (default partner key):** SUPPORTED as written, minor (both agree).
- **A-C3-1 / T-32 (log injection):** minor, known item, a one-line fix.
- **BB-4 / A-C1-3 (T-17/T-20 turn a decided purchase into 500, then 202 without transactionId):** SUPPORTED.
  - I read ReservationServiceImpl.java:119-123: `finally { lockService.unlock(lock); }` is unpatched.
  - Outcome severity is minor, not major. A's point holds: a retry hits the seat key, and B's "pay twice" is unsupported.
  - Priority is major, because the fix was decided on 2026-12-03 and is small.
  - T-19 raising the likelihood stays a hypothesis.
- **BB-5 (second broad catch in `takeLock`):** SUPPORTED, minor.
  - I read lines 126-133: any DataIntegrityViolationException becomes 20012 "in progress".
  - It is a gap in the T-18 text.
- **BB-6 / A-C3-2 (strict token header):** NOT SUPPORTED as a defect, nit.
  - It is a decided product rule (ADR-0013).
  - The only residue is that the client gets "token missing" (10050) when a wrongly cased header was sent.
- **BB-7 / A-C2-2 (core-api V3, two ALTERs):** UNDETERMINED.
  - Both agree the script can half-apply, so the deciding fact is whether V3 has run in any shared environment.
  - If it has not, the split is cheap and I would call this major on money-service availability.
  - If it has, the severity drops to a historical note.
- **BB-8 (journal is fire-and-forget):** minor. Settlement state lives in the DB.
- **BB-9 (Gateway/Controller/Error excluded from the 97% gates):** SUPPORTED as a fact, and A concedes it.
  - Whether the payment-outcome rules survive mutation is UNDETERMINED (M-3).
  - Severity: minor until M-3 is run, because CLAUDE.md overstates the gates only by omission.
  - Fix the CLAUDE.md wording now.
- **BB-10 / A-C4-2 (flaky scenarios, "known red counts as green"):** PARTIAL.
  - s15 is missing from T-31 (the merge review's p-1 is open), and five green runs is unmet.
  - OPINION: B's s18 point is real. T-31 records s18 as a product-state fault, so a rule that lets that red count as green weakens the signal. It is still not a false green on money.
  - Major for C4 only if five runs are not done before T-25.
- **BB-11 (client/provider drift):** SUPPORTED, known as T-25. Drift is unmeasured (M-4). Minor today; it rises as T-25 starts.
- **BB-12 (T-25 plan is a draft v6 that bundles the error-body change):** SUPPORTED as fact. The remedy is a design decision, not a defect.
- **BB-13 (TODO.md drift):** SUPPORTED, both agree. Major for planning, cheap to fix.
- **BB-14 (T-25 blocked by all of B's items):** NOT SUPPORTED as stated.
  - T-25 does not depend on T-31 or the T-29 gate (TODO.md:365).
  - It depends only on the work that touches the same files and on the signal's trustworthiness.
- **A-C1-1 / A-C1-2 / A-C1-4 (T-29 money core, T-26):** SUPPORTED, minor.
- **A-C4-1 (all green, 1065 tests):** SUPPORTED with the exclusion caveat.
- **Concessions C-1 (M-2: no journal on a duplicate token) and C-2 (m-1: seat price not normalized):** both known and open, minor to major-small. I did not re-read the review for these.

## 2. Missed by both

- **J1-1 (C5, major, OPINION).**
  - T-25 changes every error body to ProblemDetail, and T-30 later adds /v1.
  - Neither brief asked who the consumer is. The frontend brief is stale (m-14), so no one has said which consumers must be told, or when.
  - Cost of delay is low and cost of two breaking waves is high.
  - Check: the user names the consumers of main-api.
- **J1-2 (C1, minor, inferred).**
  - The 202 20999 answer with no transactionId (TODO.md:232) leaves the buyer with nothing to query. Both sides treat it as just an answer.
  - Check: whether main-api can return the transaction id on 202.

## 3. Recommendations, ordered

1. Decide first (cheap, a policy): is core-api reachable only from inside the network? Record that in an ADR, or add a caller check (BB-1). Run M-1 on the partner filter at the same time.
2. Fix T-20, T-17, T-18 (including `takeLock`) and T-32 with failing-first tests. These are decided, small, and the user-visible money answers depend on them.
3. Ask whether V3 has run in a shared environment. If not, split it; if yes, close M-1 in the review.
4. Correct the TODO.md statuses and the headline test count, and fix the CLAUDE.md gate wording. About an hour.
5. Record s15 in T-31 and run `all` five times.
   - If any scenario is red in all five, T-25 pauses.
   - If not, T-25 may start with the D28-8 rule retired.
6. Run M-3 and M-4 as baselines for T-25, not as blockers.
7. Write the T-25 ADR, revalidate plan v6, and decide whether ProblemDetail is split from the generator. The T-29 gate and T-30 follow.

## 4. Open questions for the user

- How is core-api reached in the real deployment, and is any environment shared (outside the local simulation)?
- Has core-api V3 run in any shared environment?
- Who consumes main-api, and what notice period do they need for the T-25 and T-30 changes?
- Is a stricter T-31 exit (five green runs) a hard condition for starting T-25?
