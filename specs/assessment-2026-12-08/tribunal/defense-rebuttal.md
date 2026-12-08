# Defense rebuttal (advocate, phase 2)

Verbatim final message of the advocate subagent, answering Brief B (the anonymized prosecution brief, claim IDs BB-n), 2026-12-08.

REBUTTAL TO BRIEF B (Advocate)

Checked in code: PaymentController.java, pom.xml, ApiKeyFilter.java, tools/docker-compose.yml, TODO.md.

BB-1 PARTIAL (new fact, I accept it is real; I contest "major" for now).
- Verified: `PaymentController.java:112-113` is `@PostMapping("/pay/{transactionId}/void")` with `voidPayment(@PathVariable String transactionId)`. Lines 125-126 are the same for refund. Neither takes `X_USER_TOKEN`. It is not in TODO.md. My A-C3-4 claim that "authentication of service calls exists where the task requires it" was too broad for core-api. I withdraw that sentence.
- Contest the severity: `tools/docker-compose.yml` has only two `ports:` entries (lines 7 and 26). By count these are the infrastructure containers, not core-api, so the repo ships no deployment that exposes core-api (inferred; the service names were not read). The task description required partner authentication only (T-05). Reachability is a hypothesis, which Brief B also labels low confidence.
- Fair priority: minor now, major the moment any deployment exposes core-api. Cheap action: an ADR line "the network is the control", or an API-key filter like partner's. Consider it a candidate before T-25.

BB-2 CONCEDE as minor. Local dev default keys. Same in any simulation; a start-up guard is cheap but not urgent. (I did not re-read the yml lines; I accept the quote as given.)

BB-3 CONTEST (hypothesis only).
- Verified: `ApiKeyFilter.java:28` has `OPEN_PATHS = List.of("/swagger-ui/**", ...)` and line 37 matches `request.getRequestURI()`. A raw `..` suffix would match under AntPathMatcher by its own semantics.
- Unverified: whether Tomcat lets a raw `/swagger-ui/../hold` through to routing. The brief itself says "hypothesis". M-1 decides it. If it confirms, I concede major. Until then it is not evidence.
- T-32 half: already known; agree the fix is one line.

BB-4 PARTIAL. Accept the chain (T-20 -> 500 -> 202 without `transactionId`). I conceded this in C-3. Contest "major":
- "Some will pay twice" is unsupported. A retry carries a new transaction id and runs into the PENDING/confirmed seat row (`UQ_EVENT_SEAT`), so the seat is not sold twice.
- The trigger needs a database error exactly at `unlock` (`ReservationServiceImpl.java:121-123`).
- The claim that T-19 raises its likelihood: `lock` and `unlock` differ, and T-19 is "not reproduced". Hypothesis.
- Accept the priority point: the owner decision is 5 days old and the fix is small. Minor to major-on-priority is fair; severity of the outcome stays minor.

BB-5 CONCEDE (minor). Verified: `ReservationServiceImpl.java:129-131` catches `DataIntegrityViolationException` and throws `PURCHASE_IN_PROGRESS`. T-18 names only `purchase`. A real gap in the TODO text. Add it to T-18.

BB-6 CONTEST. It is the decided ADR-0013 ("Lower-case name, one line (chosen) ... clients that capitalize header names get 10050", ADR-0013:24). The behavior is a logged warning ("name not in lower case") and a documented answer. M-2 and m-12 are already my concessions. Nothing new.

BB-7 PARTIAL. Verified by my earlier reading that the review marks M-1 "dokumentációval kezelve" (runbook `5a84391`), and that the script holds two ALTERs. Accept the residual risk (my C-6). Contest "major":
- Trigger: a metadata-lock timeout on `PAYMENT` during a rolling deploy under payment load.
- Local compose rebuilds (`down -v`, TODO.md:90) is the stated recovery path.
- BB-7 itself says "Nothing in the repository shows it has [run]", which is the open question I raised: if V3 ran nowhere shared, splitting is cheap and I would support it. Accept M-2 as the test.

BB-8 CONTEST the severity, accept the fact. The journal is a log-style audit and the rows stay queryable (BB-8 concedes). Money state lives in the database and the reconciler reads it; the journal is not the settlement mechanism. Nit to minor.

BB-9 PARTIAL (the strongest claim; I concede the fact).
- Verified: `pom.xml:310-313` excludes `*Controller*`, `*Exception*`, `*Error*`, `*Gateway*` from JaCoCo, and `:345-348` from Pitest. My A-C4-1 ("every module is at or above the 97%") is true only on the included classes. I should have said so.
- CLAUDE.md lists "JaCoCo 97%, Pitest 97%" without the exclusions (CLAUDE.md:23). A documentation gap I concede.
- Contest "major" and the mutation scenario: `PaymentGateway` is covered by contract and scenario tests (`PaymentGatewayTest.java:62` is cited by the review m-5), so the code is tested, only not mutation-counted. Whether they kill a mutant is M-3. Hypothesis until then. I would support stating the exclusions in CLAUDE.md.

BB-10 PARTIAL. Concede that s15 is a fourth flaky scenario not in T-31 (review p-1, open), and the one-known-failure rule (D28-8) exists. Contest "a green all does not show multi-pod safety": the last run was fully green including the two-instance ITs (log:17890), and every observed flake is a false red with a recorded signature, not a false green. Accept "five consecutive runs" as the unmet exit criterion.

BB-11 CONCEDE as already recorded (T-25, critical) and n-17. Not new. Contest only "major" as a today-risk: the client WireMock contract tests pin each client against fixed bodies (hypothesis for completeness; M-4 decides).

BB-12 CONTEST the framing. Plan v6 being "draft" is accurate, and T-25 is `open`, with an ADR required first (TODO.md:283). Splitting `ProblemDetail` from the generator is a fair design question and not a defect in the current state. I did not re-read the plan header (`plan.md:3`).

BB-13 CONCEDE. Verified in TODO.md: the header cites "255 unit tests, 21 integration tests" (line 3), and T-27 is `open` (line 34) while line 314 says "Delivered". My C-5 conceded drift. I accept major for C6 as a planner-misleading item; the fix is an hour of editing.

BB-14 PARTIAL. Accept: BB-1 policy, T-20/T-18, M-2, m-1 and the TODO corrections are cheap and should precede T-25 (my section 5 said so for most). Contest: T-31 closure (five runs) and the T-29 gate release should not block T-25. The gate release depends on all environments, and T-25 is independent of T-29 (TODO.md:365).

NEW (from Brief B): NEW-1, minor, verified. My claim A-C4-1 should carry the exclusion caveat. NEW-2: BB-1 shows A-C3-4 was overstated. Both retracted above.
