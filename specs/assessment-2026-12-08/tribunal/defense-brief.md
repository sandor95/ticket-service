# Defense brief (advocate, phase 1)

Verbatim final message of the advocate subagent (Plan type, sonnet), 2026-12-08.

ADVOCATE BRIEF (master 1092cc6)

1. SUMMARY
- The latest `ticket-build all` with Pitest on 1092cc6 is a full BUILD SUCCESS (.build-logs/20261208-164616-all.log:17890). The merge review's blocker B-1 (Pitest gate) was fixed by 07aa139. No blocker survives.
- Every open correctness, reliability and security item is already recorded in TODO.md (T-17 to T-21, T-26, T-31, T-32) with a "Done when". Most are tied to a decision or a reachability argument. The review found no new money defect that is reachable today.
- The weak spots are real but bounded: the flaky timing tests (T-31) and the unrecorded clock dependence (p-1), the ticket-api journal gap on a duplicate token (M-2), and the unnormalized seat price (m-1).
- T-25 and T-30 are one-way doors with plans and decisions already written down. T-25 should not be started before its ADR, and the T-30 `/v1` decision can follow T-25.

2. CLAIMS

**C1 Correctness and money**

A-C1-1 (minor, verified, high). The T-29 money core is sound, and fractional amounts cannot silently corrupt data.
- Evidence: TODO.md:369: "`BigDecimal` and `DECIMAL(19,4)` everywhere, `MoneyRules` validation and normalization, the expand migrations with the integer-only CHECK gate".
- Evidence: the merge review (temp/review-feature-todo-23-27-28-29.md:322) marks D29-3 done: the atomic conditional debit and credit in `BankCardRepository.java:19-25`.
- Behavior: until the gate release, a fractional amount is refused at the database CHECK (ADR-0012:42). It is not truncated.
- Why it is acceptable: this is the designed behavior during the rollout. It is fail-closed, and ADR-0012:57 gives a rollback path.
- Check: PaymentMigrationIT and DecimalAmountSpikeIT, which exercise a fractional row against the CHECK.

A-C1-2 (minor, verified, high). The review's m-2 (a whole amount of 2147483648 to 9999999999999 gives 500) is already corrected in the ADR and is not a regression.
- Evidence: review 0. section, row m-2: "megoldva `1092cc6`, új sor a viselkedéstáblában".
- Behavior: before the gate, such a `/pay` answers REJECTED at the debit, and the `store` hits the CHECK and answers 500. The old INT insert also failed. The "not a regression" statement is only inferred, and the review itself marks the old behavior "inferred, not tested".
- Why it is acceptable: the product is a simulation, and an amount above 2.1 billion is outside any seed or sensible price. The behavior is now documented.
- Check: run the old commit with `/pay` at 3 000 000 000.

A-C1-3 (minor, verified, high). The 202/500 answers for a decided request (T-17, T-20) are known, owned and decided.
- Evidence: TODO.md:214: T-17 "main-api reads a 5xx without `errorCode` as 'no answer' and answers 202 20999".
- Evidence: TODO.md:234: T-20 "Decided (product owner, 2026-12-03): ... a failed unlock writes an error log and the request keeps its answer".
- Evidence: `ReservationServiceImpl.java:121-123`: `} finally { lockService.unlock(lock); }`. The code is still unpatched, which I concede below.
- Behavior on partial failure: if `unlock` throws, the stale lock is removed by the reconciler (TODO.md:232).
- Why it is acceptable: the trigger is a transient database error exactly at the unlock. The money is already settled or compensated by FEAT-01 (hold, pay, confirm, cancel, refund). Only the answer is misleading, and it is 202 "pending", which a retry settles.
- Check: a unit test with a throwing `unlock` (T-20 "Done when").

A-C1-4 (minor, verified, high). T-26 (parallel `/pay` with the same transaction id gives 10110 for a debited payment) is not reachable today.
- Evidence: TODO.md:297: "ticket-api is the only caller of `/pay`; it generates a random transaction id per purchase ... has no retry on the call".
- Why it is acceptable: no caller can produce the interleaving. It becomes reachable only if a caller reuses an id, and it is tracked with its fix (R2).
- Check: grep for callers of `/pay`, and for a retry policy in `PaymentGateway`.

A-C1-5 (minor, inferred, medium). T-18 and T-19 describe hidden-error and deadlock risks that stay inside the 409 20012 "retry later" semantics. No money moves wrongly.
- Evidence: TODO.md:226: T-19 "not reproduced".
- Why it is acceptable: T-19 is explicitly "to investigate" and has no reproduction. T-18 hides the cause of an error but cannot produce a double sale, because the seat key `UQ_EVENT_SEAT` still holds.
- Check: a parallel lock test (T-19 "Done when").

**C2 Reliability and multi-pod safety**

A-C2-1 (minor, verified, high). The scheduled jobs are cluster-safe by design, and the dead-pod case is an accepted, documented behavior.
- Evidence: `specs/adr/0011-cluster-wide-scheduled-jobs-with-shedlock.md:31`: "If the pod holding a lock dies, the next round on another pod starts after at most `lockAtMostFor` (reconciler 10 min, expiry job 5 min)".
- Evidence: system tests `InstanceSystemIT` and `ReconcilerTwoInstancesIT` / `HoldExpiryTwoInstancesIT` run two instances. The latest all-run passed them (log:17890).
- Behavior on restart or pod death: the job pauses for at most the lock lifetime, and a hold can live that much longer. The plan's invariants count with it.
- Why it is acceptable: the delay is bounded, and no state is lost. The state lives in the database.
- Check: kill a pod mid-round and measure the next round.

A-C2-2 (major to minor, verified, high). The core-api V3 migration (M-1) is a real residual risk, but it is now handled by documentation.
- Evidence: review 0. section M-1: "dokumentációval kezelve ... `5a84391` ... új runbook ... `flyway-failed-migration.md`", with the V3 restore steps.
- Behavior on timeout: the Flyway history stays failed and the next pod does not retry. The runbook gives a manual repair. The ADR-0012 point 9 erratum corrected the false claim "a restart retries it".
- Why it is acceptable: it is a one-time expand migration, and the old pods keep serving during the failure. In a local simulation environment the repair is `docker compose down -v` (TODO.md:90). The risk applies only where core-api has real payment load during a rolling deploy.
- Residual risk: two ALTERs in one script can half-apply. I do not defend that design, only its severity.
- Check: V3 has not yet run in a shared environment (hypothesis; ask).

A-C2-3 (minor, verified, high). The T-29 gate release (step 11) is deliberately open, and the expand/CHECK design makes mixed versions safe.
- Evidence: ADR-0012:48: "mixed versions safe during the rollout; two releases (expand, then the gate)".
- Why it is acceptable: this is the standard expand/contract pattern. The open step is a decided one-way door, not neglect.

**C3 Security**

A-C3-1 (minor, verified, high). T-32 (log injection via the partner `x-api-name`) is a known open item with a narrow surface.
- Evidence: `ApiKeyFilter.java:48`: `log.warn("Rejected partner API call without valid credentials, caller name: {}, path: {}", name, ...)`.
- Evidence: TODO.md:403 records it, and states the trace id itself is safe: "only `[A-Za-z0-9._-]{1,64}` is accepted".
- Behavior: an unauthenticated caller can forge or split a WARN line on a rejected call.
- Why it is acceptable: partner is not exposed outside the compose network, and ticket-api is its only caller. The impact is a forged log line with no data exposure. The fix is one line plus a test.
- Check: send `x-api-name` with CRLF and read the partner log.

A-C3-2 (minor, verified, high). The strict `x-user-token` rule (ADR-0013) is a product-owner decision, not a defect, and it is not claimed as a security control.
- Evidence: ADR-0013:24: "Lower-case name, one line (chosen) | one exact spelling; ambiguous requests rejected explicitly | departs from RFC 9110".
- Evidence: the review (section 5) itself puts it under "Design-kockázatok (felhasználói döntés, nem hiba)".
- Behavior on a duplicate or differently cased header: 10050 or 10051 without a core-api call (D23R-4, verified by `verifyNoInteractions`).
- Why it is acceptable: ambiguity is rejected, which is the safe direction.
- Check: send `X-User-Token` through a proxy (the HTTP/2 lower-casing point is in the review).

A-C3-3 (minor, verified, high). The trace id input is validated.
- Evidence: TODO.md:403 (the accepted-character rule) and the review table row for D28-2 (MDC restored in `finally`, `TraceIds.java:33-54`).
- Why it is acceptable: the input that feeds every log line cannot be used for injection.

A-C3-4 (minor, verified, high). Authentication of service calls exists where the task requires it.
- Evidence: TODO.md:103: partner requires `x-api-name` and `x-api-key`, with a constant-time compare (T-05, done).
- Why it is acceptable: for a simulation, an API key between services is proportionate.
- Gap I concede: core-api and ticket-api have no service-to-service authentication beyond the user token (hypothesis; check by grep).

**C4 Test signal**

A-C4-1 (major strength, verified, high). A green `all` carries real signal.
- Evidence: log:17890 "BUILD SUCCESS", 19:07 min. By the review's count (inferred) 1065 tests (730 unit, 335 IT), 0 failures, 2 `@Disabled` skips (log:7114).
- Evidence: Pitest kills: trace 28/28 (log:402), common 31/31 (log:630), core-api 95/97 (log:6473), partner 99/100 (log:7272), ticket-api 161/162 (log:14725), main-api 7/7 (log:17696).
- Behavior: every module is at or above the 97% gate, and the gate was fixed by killing mutants (07aa139), not by an exclusion. Contract files and characterization tests did not change (review section 1).
- Why it is acceptable: the project rule "gates are never weakened" (CLAUDE.md) was kept.
- Check: re-run `all` on a quiet machine.

A-C4-2 (minor, verified, high). The flaky tests are known and have a policy.
- Evidence: TODO.md:381: T-31 lists the three observed signatures, with log evidence per failure.
- Evidence: TODO.md:341, D28-8: green means "the only failure is one of the known T-31 tests with its evidence recorded".
- Behavior on a loaded machine: a timing test can fail, but it fails as a named, known signature. It does not fail silently, and a red run never hides a product defect (the failures are not in mapping code, TODO.md:385).
- Why it is acceptable: the risk is a false red, not a false green.
- Check: five consecutive runs (T-31 "Done when").

A-C4-3 (minor, verified, medium). The Docker VM clock step is documented.
- Evidence: `strict-header-report.md:43`: "The Docker VM clock stepped back up to 1.27 s within 20 s (measured in a container)", and the run was green after a WSL restart.
- Why it is acceptable: an environment fact on one developer machine. CI would not have it.
- Gap I concede: it is "Not tracked in `TODO.md`" (`strict-header-report.md:49`).

**C5 Contract and consumers**

A-C5-1 (minor, verified, high). The contract-test discipline holds.
- Evidence: the review, section 1 "Ami rendben van": the contract files did not change on the whole branch.
- Evidence: ADR-0008 records the deviation from the task description, with the product-owner decision (TODO.md:160).
- Behavior: the external behavior of the success paths is pinned by contract files, and a change needs approval (CLAUDE.md).
- Why it is acceptable: consumers see no unrecorded change.

A-C5-2 (minor, verified, high). The client/provider drift risk (hand-written `swagger.json` clients) is a recorded critical item (T-25) with a written plan, not an unknown.
- Evidence: TODO.md:271: "Nothing checks these files against the provider's `/v3/api-docs`".
- Evidence: the T-25 plan is at `specs/todo-25-contract-first/plan.md`, and its scope and the three pre-implementation decisions are written (TODO.md:283-287).
- Why it is acceptable: the client contract tests (WireMock) pin what each client reads today.
- Gap I concede: the `swagger.json` diff against `/v3/api-docs` is not recorded (m-3), and n-10 (clients' header case unpinned) matters at generator change.

A-C5-3 (nit, verified, medium). The T-30 `/v1` path versioning should stay behind T-25.
- Evidence: TODO.md:375: it "needs a new ADR that supersedes the path part of ADR-0008 and a transition period".
- Why it is acceptable: doing it first would break every caller and the Postman collection with no gain until the contract-first generation exists.

**C6 Documentation fitness**

A-C6-1 (minor, verified, high). Planning input is rich and traceable.
- Evidence: ADRs 0007 to 0013, a plan, brief and report per TODO, the traceability table (review section 4), and knowledge runbooks (`flyway-failed-migration.md`, `mapstruct-mappers.md`, `trace-id.md`).
- Behavior: T-25 can be planned today from `specs/todo-25-contract-first/plan.md` and TODO.md:266-291.
- Why it is acceptable: the drift items (m-14) are status text, not missing facts.
- Concession below: the T-29 plan is still "draft" and has no implementation report.

**C7 Sequencing**

A-C7-1 (verified, high). The ordering already in the repository is defensible.
- Evidence: TODO.md:289 and 365: T-25, T-27, T-29 are independent of each other. T-25 needs its ADR first (TODO.md:283).
- Why it is acceptable: the first work item is a decision, not code. It costs little and prevents a one-way door.

3. CONCESSIONS (real problems)
- C-1 (major, verified): M-2. ticket-api writes no journal entry for a duplicate `x-user-token`, while the brief wants one (review M-2; the test asserts `verifyNoInteractions(journalService)`). It is open and unrecorded in TODO.md.
- C-2 (minor, verified): m-1. `dto.setAmount(seat.getPrice())` is copied without `MoneyRules.normalize`, so `4590.00` can reach `/pay`, the database and the response. This breaks the ADR-0012 "never `1000.0000`" rule, and the test pins the opposite (ReservationPreCheckTest 141-152).
- C-3 (minor, verified): T-20 and T-17 stay unpatched. The unlock `finally` in `ReservationServiceImpl.java:121-123` can replace a decided answer.
- C-4 (minor, verified): the p-1 clock dependence (DB `NOW()` against JVM `sysdate`) and the ShedLock IT dependence on a monotonic DB clock are not in TODO.md. T-31 has no control runs recorded on `7820e47`.
- C-5 (minor, verified): the documentation drift m-14: the T-29 plan is "draft", T-29 has no implementation report, and the frontend brief is stale.
- C-6 (minor, verified): M-1. The two-ALTER script is still half-appliable.
- C-7 (nit): m-3, m-4, m-5 are test-strength gaps in the T-29 tests (scale-insensitive stubs, no swagger diff). m-6 means the trace summary line can say 200 when an exception leaks.

4. MEASUREMENT REQUESTS
- Run `ticket-build all` twice more on 1092cc6. If every run is green, A-C4-1 and A-C4-2 hold. A repeated red in the same T-31 test refutes "flaky" and points to a product timing defect.
- Send two `x-user-token` lines to ticket-api `GET /partner/event/all` and read the journal table. No row confirms C-1.
- Call the ticket-api event-details with a partner seat price `4590.00` and read the body. `4590.00` confirms C-2.
- Run a unit test where `unlock` throws after a successful purchase. A 500 confirms C-3. A 200 refutes it.
- Ask whether core-api V3 has run in any shared environment (A-C2-2). If not, splitting it is cheap.
- Send `x-api-name` with CR and LF to partner and read its log (A-C3-1).

5. WHAT CAN SAFELY WAIT UNTIL AFTER T-25
- T-30 `/v1`: it depends on T-25's generated paths, and a transition costs more than it saves now.
- T-27 residue (n-1 to n-5): mapper comment accuracy only.
- T-28 minors (m-7 to m-10, n-6 to n-8): log and test polish. Do the m-6 fix with the next trace-module touch.
- T-29 step 11 (gate release): wait for every environment to run the new version.
- T-21, T-24, T-19 (not reproduced), T-18, and the nits n-9 to n-15.
- The Postman variables.
Do not wait: M-2, m-1, T-20, T-32 and the p-1 note in T-31. They are small, local, and cheap. Doing them first leaves T-25's contract-test baseline cleaner, since T-25 will rewrite the error bodies.
