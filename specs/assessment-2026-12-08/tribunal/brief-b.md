# Brief B

Claim IDs: BB-n (claims of this brief). "Measurement request: M-n" and section 3 M-1 to M-5 are this brief's measurement requests; "Known item M-1", B-1, m-n refer to the merge review.


## 1. Summary

- The core purchase flow (hold, pay, confirm, with compensation) is well built, and the 1065-test build at `1092cc6` is green. The weak points are around it.
- Most severe, and not in TODO.md: core-api `void` and `refund` have no caller authentication. Only partner has any (T-05).
- Several FEAT-01 findings (T-17 to T-20) have been open since 2026-12-03. Together they can tell a buyer "202, pending" or 500 after a purchase was decided.
- The test signal is weaker than its headline. Four different system scenarios have flaked, and the 97% gates exclude `*Gateway*`, `*Controller*` and `*Error*`, the classes that decide the outcome of a payment.
- T-25 (plan v6, not revalidated) bundles an error-body change for all four services. It is scheduled before T-31 (flaky system tests), the T-29 gate release and the unsplit core-api V3 migration. The TODO.md statuses would mislead its planner.

## 2. Claims

### C3 Security

**BB-1 | C3 | major | verified (code), hypothesis (reachability) | confidence high (code), low (exposure)**
- Evidence: `app/core-api/src/main/java/hu/otp/ticket/service/core/api/payment/PaymentController.java:112` and `:125`:
  - `@PostMapping("/pay/{transactionId}/void")`
  - `@PostMapping("/pay/{transactionId}/refund")`
- Neither method takes the token or any credential. `GET /pay/{transactionId}` (line 99) has none either. TODO T-05 covers partner only.
- Behavior: a refund of a `PAID` transaction credits the card and marks it `REFUNDED` (`PaymentStatusServiceImpl.java:134-141`). The ticket row stays `CONFIRMED`. A void of an unseen transaction id stores `VOIDED` (`PaymentStatusServiceImpl.java:92-100`), which blocks that payment from ever debiting.
- The buyer knows the transaction id: main-api answers with a UUID `transactionId` (`TODO.md:156`).
- Business impact: any party that can reach core-api's port can pay back its own purchase and keep the ticket, or void another buyer's in-flight payment. A refund is hard to undo, and the loss repeats per transaction.
- Falsify: show that core-api is not reachable from outside the service network (compose, ingress). Or show a caller check in code; none was found.

**BB-2 | C3 | minor | verified | high**
- Evidence: `app/partner/src/main/resources/application.yml:23` and `app/ticket-api/src/main/resources/application.yml:45`:
  - `TICKET-API: ${PARTNER_API_KEY_TICKET_API:local-dev-partner-key}`
- Both services fall back to the same published key when the variable is unset, with no start-up guard. The same pattern holds for DB and RabbitMQ defaults (`api_service_123`, `DB_ADMIN_123`).
- Business impact: a deployment that forgets the variable runs with partner authentication that anyone who reads the repository can pass.
- Falsify: look for a start-up check that rejects the default under a production profile.

**BB-3 | C3 | minor | hypothesis (bypass), verified (T-32 code) | medium**
- Evidence: `ApiKeyFilter.java:37`: `return OPEN_PATHS.stream().anyMatch(pattern -> MATCHER.match(pattern, path));`, where `path` comes from `request.getRequestURI()`.
- `getRequestURI()` is not normalized by Tomcat. `/swagger-ui/../hold/event/1/seat/S1` would match `/swagger-ui/**` and skip the filter, while the container routes it to `/hold/...`. `ApiKeyFilterTest` has no `..` case (a grep of its directory finds none).
- Known item T-32: `ApiKeyFilter.java:48` logs the raw `x-api-name` (`caller name: {}`). I rate it minor for impact but fix it now, because the fix is one line, the caller is unauthenticated, and T-25 rewrites this area.
- Business impact: if the bypass holds, partner's seat hold, confirm and cancel are open without a key.
- Measurement request: M-1.

### C1 Correctness and money

**BB-4 | C1 | major (priority) | inferred | medium**
- Known items T-17, T-19 and T-20. I argue priority, and that T-19 raises T-20's likelihood.
- Evidence: `ReservationServiceImpl.java:119-123`:
  - `try { return purchase(dto); } finally { lockService.unlock(lock); }`
- `ReservationLockServiceImpl.java:29-30`: `unlock` runs `REQUIRES_NEW`, `SERIALIZABLE`. T-19 (SERIALIZABLE deadlock) is open and "not reproduced".
- Chain:
  1. An unlock that throws replaces the already decided answer (T-20).
  2. The client gets 500.
  3. main-api turns that into 202 20999 without `transactionId` (`TODO.md:232`).
- Behavior: a debited, `CONFIRMED` purchase shows the buyer "pending", with no id to ask about.
- The product owner decided the fix on 2026-12-03 ("a failed unlock writes an error log and the request keeps its answer"). It is still open after 5 days.
- Same family: T-17. An unexpected partner answer ends as 202, "pending", although nothing was stored, and a repeat gets the same answer.
- Business impact: every buyer hit by a transient DB error at the end of a purchase sees a wrong state, and some will pay twice elsewhere.
- Falsify: a unit test with a failing `unlock` after `CONFIRMED`.

**BB-5 | C1 | minor | verified | high**
- Gap in T-18's description. T-18 names only `purchase`. The same broad catch exists at `ReservationServiceImpl.java:129-131`:
  - `} catch (DataIntegrityViolationException ex) {` followed by `throw new ReservationException(PURCHASE_IN_PROGRESS, null);`
- Any integrity violation of the lock insert (for example an over-long value) answers 409 20012 "in progress" on every retry and hides the real error.
- Business impact: a permanent, misleading "retry later" for one user, with no diagnostic.
- Falsify: insert a lock row that violates a non-key constraint and observe the answer.

**BB-6 | C1 / C3 | minor | verified | medium**
- Decided item ADR-0013. I argue the gap in its description. `UserTokenHeader.java:34-36`:
  - `if (!list(request.getHeaderNames()).contains(X_USER_TOKEN)) {`
  - `log.warn("User token header ignored: name not in lower case");`
  - `return MISSING;`
- A client that sends `X-User-Token` gets 10050 ("token missing") although a token was sent. The client cannot tell.
- M-2 (no journal on a duplicate header in ticket-api) and m-12 (an intermediary joins repeated lines with a comma) stay open.
- Business impact: standard HTTP clients and some proxies fail with a misleading answer. Behavior then depends on the proxy layer, which no test exercises.
- Falsify: send `X-User-Token` through the real deployment path.

### C2 Reliability and multi-pod safety

**BB-7 | C2 | major | verified (script), inferred (failure) | medium**
- Known item M-1, only partly mitigated by `5a84391` (a runbook). Evidence: `app/core-api/src/main/resources/db/migration/V3__money_as_decimal.sql:8-14` still holds two `ALTER TABLE` statements (`BANK_CARD`, then `PAYMENT`), each adding a CHECK constraint.
- Behavior on timeout:
  1. `PAYMENT` times out on the metadata lock under payment load.
  2. `BANK_CARD` is already converted and constrained.
  3. Flyway records the migration as failed and stops (MySQL DDL is not transactional).
  4. Every new core-api pod crash-loops until someone runs a manual repair.
  5. The repair cannot simply re-run the script, because the first `ALTER` has already applied.
- core-api is the money service. The runbook's "one DDL per migration" rule applies only to future migrations. The review's own advice was to split V3 if it has run nowhere. Nothing in the repository shows it has.
- Business impact: a rolling deploy under load can leave core-api unable to scale or restart until manual database surgery.
- Measurement request: M-2.

**BB-8 | C2 | minor | verified | high**
- Evidence: `ExternalJournalService.java:28-29`: `} catch (Exception ex) { log.error("Error occurred during sending journal content", ex);`. This is fire-and-forget with no retry or outbox.
- `ReservationSettlement.java:79-89`: the operator alert for a stuck refund or cancel (409 90011, `reportInconsistency`) is only a log line plus this lossy journal. The reconciler's attempts counter is also journal-alerted.
- Business impact: while RabbitMQ is down (when failures cluster), refund, void and audit entries vanish. Operators learn of unsettled money only from logs. The rows stay queryable, so it is recoverable and I do not rate it higher.
- Falsify: stop RabbitMQ during a refund and check the journal table.

### C4 Test signal

**BB-9 | C4 | major | verified (exclusions), hypothesis (weakness) | high / low**
- Evidence: `pom.xml:313` `<param>hu/otp/**/*Gateway*</param>` and `:348` `<excludedClass>hu.otp.**.*Gateway</excludedClass>`. `*Controller*`, `*Error*`, `*Exception*`, `*Configuration*` and `model/**` are excluded from JaCoCo and Pitest too.
- `app/ticket-api/.../remote/PaymentGateway.java:24-26` holds the rule that decides "payment definitely failed, cancel the seat" versus "unknown, wait":
  - `Map.of(400, Set.of(10100...10105), 401, ..., 409, Set.of(10107, 10110))`
- CLAUDE.md states "JaCoCo 97%, Pitest 97%" without these exclusions.
- Business impact: a mutation that turns an unknown payment outcome into "rejected" would release a seat for a debited payment, and the headline gate cannot see it. The contract and scenario tests may catch it; that is unmeasured.
- Measurement request: M-3.

**BB-10 | C4 | major | verified | high**
- Known item T-31, plus an item the case file records only elsewhere. Four distinct scenarios have failed intermittently:
  - `s22`, `s25` and `s18` (`TODO.md:383-385`, `:391`)
  - `s15` (merge review line 128), which T-31 does not list (p-1 is open)
- A decision treats a run as green with one known T-31 failure (D28-8, `TODO.md:341`). T-31's own done-when ("five consecutive runs pass") is unmet, and one green run "does not show that the races are gone" (`TODO.md:389`).
- These system tests are the only evidence for the multi-pod claims. The test setup also mixes the DB clock (`Data.java:123-126`) with the JVM clock (`UserTokenBusinessValidator.java:43`), and the Docker VM clock was measured jumping 0.7 to 1.27 s.
- Business impact: a green `all` does not show multi-pod safety. A red `all` costs about 12 minutes per rerun, so the reviewer learns to rerun.
- Falsify: five consecutive `all` runs without a rerun.

### C5 Contract and consumers

**BB-11 | C5 | major | verified (absence), inferred (drift exists) | medium**
- Known item T-25. Evidence: the only link between provider and client is `lib/*-api-client/pom.xml:82` `<inputSpec>${project.basedir}/swagger.json</inputSpec>`. A grep for `v3/api-docs` in tests and poms finds only the partner open-path list.
- Drift already exists: merge review n-17 says ticket-api's own OpenAPI document has no price bounds, while the client `swagger.json` has them.
- T-23 and T-29 just changed contracts (`integer` to `number`, header rules) by hand.
- Business impact: a provider change reaches a consumer as a runtime 500 or a wrongly parsed amount, not a build error.
- Measurement request: M-4.

**BB-12 | C5 / C7 | major | verified | medium**
- Plan: `specs/todo-25-contract-first/plan.md:3` "draft, version 6". Version 5 was "Not validated" (line 9), and nothing shows version 6 was revalidated.
- T-25 bundles four things into one migration (`TODO.md:280`):
  - generator adoption
  - a client library for main-api
  - an error-body change from `errorCode` DTOs to `ProblemDetail` on every 4xx and 5xx of four services
  - a response-completeness gate
- T-30 (`/v1`) is split off, so consumers face two breaking waves.
- Business impact: the frontend adapts twice. Each provider commit needs a green `all`, which BB-10 makes unreliable.
- Falsify: show the revalidation of v6, and the consumer inventory that covers every error path.

### C6 Documentation fitness

**BB-13 | C6 | major | verified | high**
- A planner who reads `TODO.md` is misled:
  - `TODO.md:3` cites "255 unit tests, 21 integration tests", against 1065 tests (730 unit, 335 IT) in the latest run.
  - `TODO.md:34` still lists T-27 as `open`, although `TODO.md:314` says "Delivered" and only the Pitest run remained. The merge review reports Pitest green on `1092cc6`.
  - T-23, T-27, T-28 and T-29 still say "Still open: the Pitest run".
  - The T-23 body still describes the old defect (`TODO.md:254`).
  - T-29 has no implementation report; T-25 is a draft. Per m-14, the frontend brief says "none of them is implemented yet".
- Business impact: T-25's planner could re-plan T-27, miss the ADR-0013 constraint (`plan.md:124`), or take the CHECK-gated expand state for finished money handling.
- Falsify: compare each status line with the 1092cc6 log.

### C7 Sequencing

**BB-14 | C7 | major | inferred | medium**
- T-25 (critical) comes first only because of its label. Its prerequisites are open:
  1. BB-1 and BB-3 (a one-line key and logging fix, and the core-api caller check).
  2. BB-4 (T-17 to T-20), decided but not done.
  3. BB-7 (V3 migration split) and the T-29 gate release. The gate is the one-way door (`TODO.md:369`), still without a date or consumer check.
  4. BB-10 (T-31).
  5. BB-13 (status corrections).
- Business impact: T-25 touches four services' controllers, clients and error bodies on top of an unreliable signal and unfixed money-path defects. A regression would be hard to attribute.

## 3. Measurement requests

- **M-1 (BB-3).** Against a running partner, send `GET /swagger-ui/../getEvents` (raw, unencoded, e.g. `curl --path-as-is`) without `x-api-key`.
  - Confirms: 200 with events, with the filter not rejecting it.
  - Refutes: 401 or 404.
  - Repeat with `POST /hold/event/1/seat/S1`.
- **M-2 (BB-7).**
  - On a core-api database at V2, hold a metadata lock on `PAYMENT` (an open transaction with a row read), then start core-api.
  - Confirms: `flyway_schema_history` shows a failed V3, `BANK_CARD.AMOUNT` is `DECIMAL(19,4)` with `CK_BANK_CARD_AMOUNT_WHOLE`, and a restart fails on the failed migration.
  - Refutes: a clean retry on restart.
- **M-3 (BB-9).** Run Pitest once with the `*Gateway`, `*Controller` and `*Error` excludes removed, for ticket-api and core-api only.
  - Confirms: more than 3 surviving mutants in `PaymentGateway` or `SeatGateway` that no test kills.
  - Refutes: a kill rate of at least 97% there.
- **M-4 (BB-11).** Start the four services. Diff each `/v3/api-docs` against the matching `lib/*-api-client/swagger.json`, by operation, parameter, schema and constraints.
  - Confirms: any difference.
  - Refutes: an empty diff.
- **M-5 (BB-4 and BB-5).** Add a unit test with a failing `unlock` after a successful purchase. Confirms: 500 (a 202 at main-api). Refutes: 200.

## 4. Demands before T-25, in order

1. Authenticate core-api `/pay/{id}/void`, `/refund` and status (the ticket-api caller), or record in an ADR that the network is the control. Add a startup guard against the default partner key (BB-1, BB-2).
2. Fix T-32 and run M-1 (BB-3).
3. Do T-20, T-17 and T-18 (including the `takeLock` catch), each with a failing-first test. Decide T-19 by a parallel-lock test (BB-4, BB-5).
4. Split core-api V3 into one DDL per migration if it has run in no shared environment, or confirm in writing that it has. Date the T-29 gate release and record the consumer check (BB-7).
5. Close T-31 as written: remove the setup races, add `s15` to it, and show five consecutive green `all` runs. Retire the "one known failure is green" rule afterwards (BB-10).
6. Run M-3 and either bring `*Gateway` and `*Error` into the gates or state the exclusions in CLAUDE.md (BB-9).
7. Run M-4 and add a provider-vs-client spec check, so drift is a build failure. This is also T-25's baseline (BB-11).
8. Correct `TODO.md` statuses and headline, and write the T-29 report. Revalidate T-25 plan v6, and decide whether the `ProblemDetail` change is split from the generator migration and how `/v1` (T-30) is sequenced against it (BB-12, BB-13).

### Critical Files for Implementation
- C:/projects/vibe/ticket-service/app/core-api/src/main/java/hu/otp/ticket/service/core/api/payment/PaymentController.java
- C:/projects/vibe/ticket-service/app/ticket-api/src/main/java/hu/otp/ticket/service/ticket/api/reservation/ReservationServiceImpl.java
- C:/projects/vibe/ticket-service/app/core-api/src/main/resources/db/migration/V3__money_as_decimal.sql
- C:/projects/vibe/ticket-service/pom.xml
- C:/projects/vibe/ticket-service/app/partner/src/main/java/hu/otp/partner/security/ApiKeyFilter.java
