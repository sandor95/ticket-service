# Prosecution rebuttal (prosecutor, phase 2)

Verbatim final message of the prosecutor subagent, answering Brief A (the defense brief), 2026-12-08. Claim IDs P-n are the prosecutor's own (BB-n in the anonymized Brief B).

## Rebuttal to Brief A

Evidence I re-read: brief-a.md, `tools/docker-compose.yml`, ADR-0011 and ADR-0012 (greps), plus the code I cited in my own brief.

**A-C1-1, A-C1-2, A-C1-4, A-C1-5: CONCEDE, severity too.**
- ADR-0012:42 says "fractional amounts are refused by the CHECK constraints". ADR-0012:57 gives the rollback path.
- Only `HUF` is in the currency enum (T-25 plan D25-9), so no fractional price exists today.
- I never claimed otherwise.

**A-C1-3: PARTIAL.**
- Accepted:
  - T-17 and T-20 are known and owned.
  - Money is settled by FEAT-01.
  - A decided fix exists.
- Disputed, severity: "the stale lock is removed by the reconciler, only the answer is misleading, and a retry settles it" understates the case.
  - The 500 becomes main-api's 202 20999 **without `transactionId`**. The brief itself quotes TODO.md:232 for this.
  - The trigger is not only "a transient DB error". `unlock` runs `SERIALIZABLE`, `REQUIRES_NEW` (`ReservationLockServiceImpl.java:29-30`), and T-19 (deadlock) is open. That raises the likelihood. This is **inferred**, medium confidence.
- Brief A concedes in C-3 that the code is unpatched, yet rates it minor. I hold major as a priority, because the fix is decided and small.

**A-C2-1: CONCEDE.**
- ADR-0011:31 says: "the next round on another pod starts after at most `lockAtMostFor`". The pause is bounded and documented.
- I made no claim against it.

**A-C2-2: PARTIAL.**
- Accepted: the runbook exists, and the ADR erratum is corrected.
- Disputed:
  - "Handled by documentation" does not change the half-applied state. Brief A concedes this in C-6.
  - "Old pods keep serving" holds only until a restart or scale-out. New pods crash-loop on the failed migration.
  - "`docker compose down -v`" (TODO.md:90) is a local-simulation answer. It destroys payment rows and is not a repair on a shared database.
- Brief A's own check ("has V3 run in a shared environment? ask") is the deciding fact. Until it is answered, severity stays **major**, and my demand to split V3 stands.

**A-C2-3: CONCEDE.** Expand/contract is the standard pattern. My point (P-14) is only that the gate release has no date and no consumer check.

**A-C3-1: CONTEST the exposure premise.**
- Brief A says partner is "not exposed outside the compose network, and ticket-api is its only caller".
- `tools/docker-compose.yml` runs only `database` and `rabbit` (my grep for partner, core-api and ticket-api found no match). The services run as JVMs, so no compose network isolates them.
- Nothing in the repository supports the non-exposure claim.
- Severity stays minor. The "no data exposure" part is accepted for the log injection itself.

**A-C3-2: CONCEDE** that it is a decision and not claimed as a control. My P-6 argues only the misleading 10050 text.

**A-C3-3: CONCEDE.** `TraceIds.accept` validates the id.

**A-C3-4: CONTEST, and call the concession an understatement.**
- Brief A concedes "core-api and ticket-api have no service-to-service authentication" as a hypothesis ("check by grep").
- Verified: `PaymentController.java:112` and `:125` expose `@PostMapping("/pay/{transactionId}/void")` and `@PostMapping("/pay/{transactionId}/refund")` with no credential.
- That is a refund of a paid transaction, not a general gap. My P-1 (major) is not in TODO.md. "Proportionate for a simulation" ignores that the buyer knows the transaction id (TODO.md:156).

**A-C4-1: PARTIAL.**
- Accepted:
  - BUILD SUCCESS.
  - The kill counts.
  - 07aa139 fixed B-1 by killing mutants, not by an exclusion.
- Disputed: "every module at or above 97%" is measured only over the classes that are not excluded. `pom.xml:313` excludes `*Gateway*`, and `:348` excludes `*Gateway`. `*Controller*`, `*Error*`, `*Exception*` and `model/**` are excluded too.
- `PaymentGateway` (`PAY_REJECTIONS`, lines 24-26) therefore sits outside both gates. "Gates never weakened" is true; "gates cover the payment outcome decision" is unverified (my P-9 and M-3).

**A-C4-2: CONTEST "the risk is a false red, not a false green".**
- Evidence: T-31 documents `s18` as a product-state fault (TODO.md:385). The partner sold a seat "from free seat" and a sold ticket kept `HOLD_CALLER`, and the order is "not proven".
- A race in test setup can mask a real reconciler/expiry race either way.
- D28-8 (TODO.md:341) lets a red run count as green. That is exactly where a real defect on one of these four scenarios would pass.
- Also: `s15` is not in T-31 (my P-10).

**A-C4-3: CONCEDE** the fact. It is an environment issue, and Brief A concedes it is untracked.

**A-C5-1: CONCEDE.** The success contract files are unchanged.

**A-C5-2: PARTIAL.**
- Accepted: T-25 is recorded with a plan.
- Disputed: "WireMock pins what each client reads" does not pin the provider. Drift already exists (merge review n-17: ticket-api's own OpenAPI has no price bounds, the client's `swagger.json` has them). "Not an unknown" is only half true: the drift is known, but unmeasured (my M-4).

**A-C5-3: CONCEDE** the ordering of T-30 behind T-25. My P-12 argues only that the two breaking waves reach consumers separately.

**A-C6-1: PARTIAL.**
- The facts are rich.
- `TODO.md:34` lists T-27 as `open` while TODO.md:314 says "Delivered". `TODO.md:3` cites 255 tests against 1065.
- Brief A calls these "status text". A planner picking up T-25 reads status first, and the T-25 plan is still "draft, version 6" (`plan.md:3`) with v5 "Not validated" (line 9). I keep major.

**A-C7-1: PARTIAL.**
- Agreed: the ADR comes first, and T-30 follows.
- Disputed: "T-25 is independent" ignores the prerequisites I listed:
  - the core-api authentication (P-1)
  - T-20, T-17 and T-18
  - the V3 split
  - T-31
  - the status corrections
- Brief A's "do not wait" list (M-2, m-1, T-20, T-32, p-1 in T-31) overlaps my demands 2 and 3. I add P-1, P-5, P-7 and P-9, which Brief A does not list.

**C-1 to C-7: ACCEPT all.** C-1 (M-2) I did not claim; I treat it as known and open. C-2 (m-1): I accept minor, because money is correct and only the representation differs.

**Safe to wait (Brief A section 5): CONCEDE** T-30, the T-27 and T-28 residue, and the Postman variables. **CONTEST** T-18: my P-5 shows the `takeLock` catch (`ReservationServiceImpl.java:129-131`) is a second instance that T-18 does not name. Do it with T-20.

**NEW**
- **N-1 (C3, minor, verified, high).** Brief A's A-C3-1 relies on an exposure fact that the repository does not support. See A-C3-1 above and my P-3 (the `getRequestURI()` bypass, hypothesis).
  - Falsify: M-1, `curl --path-as-is` against partner.
