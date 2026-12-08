# Tribunal verdict, 2026-12-08

- Case: the state of `master` at `1092cc6`, with the emphasis on future work (case file: [case-file.md](case-file.md)).
- Records: briefs [defense-brief.md](defense-brief.md), [prosecution-brief.md](prosecution-brief.md); rebuttals [defense-rebuttal.md](defense-rebuttal.md), [prosecution-rebuttal.md](prosecution-rebuttal.md); jurors [juror-j1.md](juror-j1.md), [juror-j2.md](juror-j2.md), [juror-j3.md](juror-j3.md); anonymized copies `brief-a.md`, `brief-b.md`, `rebuttal-by-a.md`, `rebuttal-by-b.md`; key in [judge-notes.md](judge-notes.md).
- IDs:
  - `P-n` is a prosecution claim (`BB-n` in the anonymized papers).
  - `A-Cx-n` and `C-n` are defense claims and concessions.
  - `J1-n` to `J3-n` are juror findings.
  - `M-n` in "measurement" context is the prosecution's measurement request; otherwise `M-n` and `m-n` refer to the merge review.
- No build, test or measurement was run for the verdict. "Verified by the judge" means the judge re-read the cited source on 2026-12-08.

## 1. Findings

| ID | Count | Severity | Label | Raised / contested | Judge's evidence |
|---|---|---|---|---|---|
| P-1 | C3 | **major** (conditional on exposure) | verified (code), open (exposure) | P; A conceded the fact and contested the severity; J1, J2 and J3 supported the code fact and left exposure undetermined | `PaymentController.java:112-115` and `:125-128`: `voidPayment(@PathVariable String transactionId)` and `refundPayment(...)` take no credential; `GET /pay/{transactionId}` (`:99`) likewise. core-api has no filter or interceptor (grep for `OncePerRequestFilter`, `HandlerInterceptor`, `SecurityFilterChain` finds none). No ADR or document states that the network is the control (grep). Not in `TODO.md`. |
| P-4 / A-C1-3 / T-20, T-17 | C1, C7 | minor (outcome), **major (priority)** | verified | P, A (C-3), J1, J2, J3 | `ReservationServiceImpl.java:119-123`: `try { return purchase(dto); } finally { lockService.unlock(lock); }`; `TODO.md:232` describes the 202 20999 without `transactionId`. Fix decided 2026-12-03, not done. "Some will pay twice" is rejected (section 2). |
| J2-1 | C1, C2 | minor | verified (configuration), inferred (effect) | J2 | Extends T-20. A failed `unlock` leaves the lock row. The buyer then gets 409 20012 until `releaseStaleLocks(minAge)` (`Reconciler.java:60`) frees it; `min-age: ${RECONCILER_MIN_AGE:PT3M}` (ticket-api `application.yml:53`), so a block of 3 min plus one round. |
| P-5 | C1 | minor | verified | P; A conceded; J1, J2, J3 | `ReservationServiceImpl.java:126-133`: `takeLock` turns every `DataIntegrityViolationException` into `PURCHASE_IN_PROGRESS`. T-18 names only `purchase`. |
| P-7 / A-C2-2 / M-1 (review) | C2 | **major until the deciding fact is known**, then minor | verified (script), inferred (failure chain) | P; A partial (C-6); J2, J3 supported; J1 undetermined | `V3__money_as_decimal.sql:8` and `:12`: two `ALTER TABLE` statements, each adding a CHECK. The non-transactional MySQL DDL was verified earlier in the Flyway 12.4.0 bytecode (ADR-0012 point 9 erratum). The split closes a window: it is possible only while V3 has run nowhere that must keep its data (section 7). |
| P-9 | C4, C6 | minor (documentation only; M-3 found no survivor in the payment and seat rules, section 9) | verified (exclusions), hypothesis (weakness) | P; A conceded the fact; J2 major; J1, J3 minor | `pom.xml` JaCoCo excludes `*Controller*`, `*Exception*`, `*Error*`, `*Gateway*`, `model/**` (lines 310-315); Pitest excludes `*Controller`, `*Exception*`, `*Error*`, `*Gateway`, `model.*` (lines 341-350). `CLAUDE.md` states "JaCoCo 97%, Pitest 97%" without them. `PaymentGatewayTest` exists, so the code is tested, only not mutation-counted. |
| P-10 / A-C4-2 | C4 | **major** (signal) | verified | P; A partial; J1, J2, J3 | `TODO.md:383-385`, `:389`, `:391`: s22, s25 and s18 failed intermittently; s18 is described as a product-state fault (`HOLD_CALLER` kept on a sold ticket), so "only false reds" is not supported. s15 (review p-1) is not in T-31. D28-8 (`TODO.md:341`) counts a run with one known T-31 failure as green. T-31 is rated `minor` (`TODO.md:38`) although it gates trust in every later `all`. |
| P-13 / C-5 | C6 | major (planning), cheap | verified | P, A, J1, J2, J3 | `TODO.md:3` cites the review of 2026-12-02 and "255 unit tests, 21 integration tests" against 1065 tests; `TODO.md:34` lists T-27 `open`, while `:314` says "Delivered". |
| P-12 | C5, C7 | major (decision risk), not a defect | verified | P; A contested the framing; J3 supported; J2 undetermined | `plan.md:3` "draft, version 6"; v5 "Not validated" (`:9`), and `validation.md` has no validation of v6 (status report D-1). The bundling of the `ProblemDetail` change into T-25 is a **user decision** (Q25-5, Q25-8 (a), `plan.md:187-189`); see section 3. |
| P-11 | C5 | minor today, rises with T-25 | verified (partly measured) | P; A contested "unmeasured"; J2, J3 supported | No provider-vs-client check in the build (only `inputSpec ${project.basedir}/swagger.json`). Drift is **already measured for the money fields**: the WP7 swagger diff in the body of `90efe4a` (springdoc drops `exclusiveMinimum`; ticket-api exposes the generated partner `SeatDTO` without bounds). A full diff (M-4) remains open. |
| C-1 / M-2 (review) | C3 | major (review rating) | taken from the review | A conceded | ticket-api writes no journal entry for a repeated `x-user-token`. Already a user decision point in the status report. |
| J2-2 | C2 | minor | verified (absence) | J2 | `app/pom.xml:43` adds `spring-boot-starter-actuator`; no `management` setting in any `application.yml` (grep). Readiness and liveness for several pods and money-path metrics are not configured. |
| P-2 | C3 | minor | verified by both sides' quotes, not re-read | P; A conceded | A shared default partner key falls back when the variable is unset. |
| P-3 | C3 | none (refuted by M-1, section 9) | rejected | P; A contested; J1, J2, J3 undetermined | `ApiKeyFilter.java:36-38`: `shouldNotFilter` matches the raw `request.getRequestURI()` against `/swagger-ui/**`. partner has no Spring Security dependency. Tomcat's `getRequestURI()` is not normalized; routing is. M-1 refuted it: a `..` path skips the filter but reaches no handler (404). |
| T-32 | C3 | minor | verified | both | `ApiKeyFilter.java:48`: `log.warn(... caller name: {} ...", name, ...)` with the raw header. |
| P-8 | C2 | minor | verified by quote | P; A contested severity; J2 | The journal is fire-and-forget. Money state is in the database. This is an observability gap, not a correctness gap. |
| J1-1 | C5 | open | opinion | J1 | Nobody has named the consumers of main-api or their notice period for the error-body change (T-25) and `/v1` (T-30). |
| J3-1 | C7 | minor | verified | J3 | T-31's `minor` label is wrong for its role; see P-10. |
| A-C2-1, A-C2-3, A-C1-1, A-C1-2, A-C1-4, A-C3-3, A-C5-1 | various | no finding | accepted | A; P conceded | Bounded ShedLock pause (ADR-0011), the expand/contract money migration, the T-29 money core and the trace id validation hold. |

## 2. Rejected claims

| Claim | Reason |
|---|---|
| P-4 "some will pay twice" | Not supported. A retry hits `UQ_EVENT_SEAT`; no evidence of a second debit. |
| P-6 (10050 for `X-User-Token` as a defect) | Decided in ADR-0013 (lower-case name chosen; capitalized names get 10050). The residue is M-2 and m-12, already open. |
| P-14 "T-29 gate release and full T-31 closure before T-25" | `TODO.md:365`: T-29 is independent of T-25. The gate release is not a T-25 prerequisite. T-31 can run in parallel with the T-25 preparation; it must close before T-25's provider commits (section 5). |
| A-C3-1 premise "partner is not exposed outside the compose network" | `tools/docker-compose.yml` runs only `database` and `message_queue`; the Java services are not in it. Nothing in the repository supports the premise. |
| A-C3-4 "service authentication exists where the task requires it" | Retracted by the defense after P-1. |
| A-C4-2 "the risk is a false red, not a false green" | `TODO.md:385` records s18 as a product-state fault; with D28-8, such a red can pass as green. |
| A-C2-2 recovery by `docker compose down -v` | `TODO.md:90` is FEAT-01 decision D6 ("a local database is rebuilt with `docker compose down -v`"), a local rebuild note of an earlier change, not a V3 repair. It deletes data, it is not a repair on a shared database, and it is against the standing rule not to delete the local dev data. |
| A-C4-1 "every module at or above 97%" without qualification | True only on the non-excluded classes (P-9). The defense withdrew the unqualified form. |

## 3. Remaining disagreements and what settles them

| Point | Settled by |
|---|---|
| P-1 severity (minor or major) | The user: is core-api reachable by anything other than ticket-api in a planned deployment? Either an ADR "the network is the control", or a caller check (for example the partner-style API-key filter). |
| P-7 severity and the split | The user: has V3 run on any database that must keep its data (shared, or the local `ts_dev_database`)? Optionally M-2 on a Testcontainers database. |
| P-3 | Settled by M-1: refuted (section 9). |
| P-9 severity | M-3 (Pitest with the `*Gateway` exclusion removed, ticket-api and core-api). |
| P-12, J3's split of `ProblemDetail` out of T-25 | This contradicts the user's decision Q25-8 (a). The judge does not overturn it. The risk, stated once: two error contracts change per provider in one migration, and with T-30 later the consumers face two breaking waves. The user decides whether to revisit it (section 7). |
| P-10 "false green" | Five consecutive green `all` runs after the T-31 fixes. |

## 4. Measurement requests the judge accepts (only with the user's go-ahead)

| ID | What | How | Cost |
|---|---|---|---|
| M-1 | `..` bypass of the partner API-key filter | Start partner locally; `curl --path-as-is` a protected path behind `/swagger-ui/../`, without `x-api-key`. Better as a regression IT in partner (MockMvc does not normalize; a `RANDOM_PORT` IT with a raw request does). | minutes |
| M-3 | Mutation strength of `PaymentGateway` and `SeatGateway` | One Pitest run of ticket-api and core-api with the `*Gateway` exclusion removed, through `ticket-build` in a haiku subagent. Pitest is normally the user's to run. | about 15 min |
| M-4 | Full provider-vs-client spec diff | Extend the WP7 probe of `90efe4a` to all operations; it becomes T-25's baseline. | an hour |
| M-5 | Failed unlock keeps the answer | The failing-first unit test of the T-20 fix; not a separate measurement. | part of T-20 |

M-2 is not accepted as a separate measurement: the user's answer in section 7 decides the V3 question more cheaply.

## 5. Recommended order

1. **Decisions (user):** P-1 exposure; V3 history; keep or revisit Q25-8; D28-8 after T-31; readiness probes in scope (section 7).
2. **V3 split, if the answer allows it.** This is the only item with a closing window. See the note in section 7 on the local database.
3. **Hygiene, about an hour:**
   - `TODO.md`: intro, T-27, T-23 and T-29 status lines, and T-31 severity to major, with s15 and p-1 added.
   - A T-18 line for `takeLock`.
   - The gate exclusions in `CLAUDE.md`.
   - The Docker clock in `knowledge/environment/`.
   - The frontend brief header.
4. **Small fixes, each failing-test-first:**
   - T-20 with J2-1, T-17, T-18 including `takeLock`, T-32, M-2 (per the user's decision), m-1.
   - The core-api caller control per the P-1 decision.
5. **Measurements:** M-1 (with a partner regression test whatever the result), M-3.
6. **T-31 closure:** five consecutive green `all` runs, then retire D28-8. This runs in parallel with step 7, but must finish before the first T-25 provider commit.
7. **T-25 preparation:** refresh section 2 of the plan to the code of `1092cc6`, validate v6, M-4 baseline, spike, ADR. T-30 decision before the specifications fix the paths.
8. **Later:** T-29 gate release (after "every environment" is defined), T-19 measurement, T-21, T-24, T-26, J2-2 (with the multi-pod rollout), P-2 start-up guard, P-8.

## 6. Differences from `status-report.md` (self-preference check)

The judge wrote `status-report.md`; the tribunal contradicts or extends it on these points, and they are taken over:

| Point | Status report | Tribunal |
|---|---|---|
| P-1 core-api void/refund without caller auth | missing | added, major (conditional) |
| P-7 V3 | M-1 treated as closed ("documentation only") | open: the runbook does not prevent the half-applied state; the split is cheap only now |
| P-9 gate exclusions | missing; "every module at or above 97%" stated without the caveat | added; the status report's Pitest line is true only on the included classes |
| P-10 / J3-1 T-31 | minor, "worth doing before T-25" | major; s18 is not a pure false red; D28-8 must be retired after closure |
| P-5 `takeLock` | missing | added to T-18 |
| J2-1 blocked buyer after a failed unlock | missing | added to T-20 |
| J2-2 probes and metrics | missing | added, minor, for the multi-pod rollout |
| P-12 / J1-1 | T-25 risk seen only as plan drift (D-1) | adds the bundled error-body change and the unnamed consumers |
| Order | hygiene, quick fixes, test reliability, T-25 preparation | the same skeleton, with the decisions and the V3 split first and the core-api caller control among the small fixes |

**Completeness check** (status-report items no agent raised):
- D-4 (frontend brief header): raised indirectly via m-14. Kept in the hygiene step.
- D-5 (the swagger diff only in a commit body): not raised. Rightly a nit, but the tribunal missed that it is the existing M-4 baseline (P-11 row).
- T-21, T-24, T-02: not raised, or only as "can wait". Rightly left out of the priority list.
- Status-report decision 3 (which environments before the T-29 gate): raised by P-14 and kept in step 8.

## 7. Questions for the user

1. Is core-api reachable by anything other than ticket-api in any planned deployment: ADR "the network is the control", or a caller check?
2. Has core-api V3 run on any database that must keep its data?
   - If it has run only on the local `ts_dev_database`, a split changes the V3 checksum. The local database then needs a `flyway repair` or a manual history fix, not a rebuild.
   - Which is acceptable?
3. Q25-8 decided that `ProblemDetail` comes inside T-25. Does it stand, given the risk of one large migration and two breaking waves with T-30?
4. Who consumes main-api, and what notice do they need for the error-body and `/v1` changes?
5. Should D28-8 ("one known T-31 failure counts as green") be retired when T-31 closes?
6. Are readiness and liveness probes and metrics in scope for the multi-pod rollout?
7. Go-ahead for M-1 and M-3?

## 8. User decisions (2026-12-08, after the verdict)

| Question | Answer | Effect on the verdict |
|---|---|---|
| 1. core-api reachable by others | Not for now. | P-1 drops to minor; no caller check and no ADR now. Revisit when a deployment is planned. |
| 2. V3 on a database that must keep its data | No. | The V3 split is allowed. The project is in development, so the existing local database is no constraint either (answer 3). |
| 3. Q25-8, consumers and existing databases | No consumer and no existing database to protect while the project is in development. | Q25-8 stands (`ProblemDetail` inside T-25). The "two breaking waves" risk of P-12 is void for now. |
| 4. Consumers of main-api | None yet. | J1-1 is closed for now. |
| 5. D28-8 after T-31 | Retire it when T-31 closes. | Recorded in the T-31 "Done when" of `TODO.md`. |
| 6. Probes and metrics for the multi-pod rollout | Not yet. | J2-2 is deferred. |
| T-29 gate release (step 11) | Go-ahead; other currencies are planned. | Released on the assessment branch: core-api V5 and V6, partner V4, ticket-api V5. |
| T-30 (`/v1`) | Done inside T-25, `/v1` from the start, no transition. | Recorded in `TODO.md` T-30 and the T-25 plan (Q25-1, pending version 7). |
| 7. M-1 and M-3 | Go-ahead. | Run on 2026-12-08 (section 9). |
| Status report: M-2 (journal on a repeated token header in ticket-api) | Fix (option 1). | Fixed on the assessment branch: the repeated header now writes the invalid-token journal entry without calling core-api. |

## 9. Measurements run on 2026-12-08

### M-1: path bypass of the partner API-key filter (P-3)

- Method:
  - A temporary probe IT (`RANDOM_PORT`, Testcontainers MySQL) sent raw HTTP/1.1 requests over a socket, without `x-api-key`.
  - Log: `.build-logs/20261208-181328-it.log`, BUILD SUCCESS.
  - The probe was deleted afterwards.
- Result:

| Request | Answer |
|---|---|
| `GET /getEvents` | 401 90401 |
| `GET /swagger-ui/../getEvents` | 404 |
| `GET /swagger-ui/..;/getEvents` | 404 |
| `GET /swagger-ui/%2e%2e/getEvents`, `%2E%2E` | 404 |
| `GET /v3/api-docs/../getEvents` | 404 |
| `GET /swagger-ui/./../getEvents` | 404 |
| `GET /getEvents;/swagger-ui/x` | 401 90401 |
| `POST /swagger-ui/../hold/event/1/seat/S1` | 404 |
| `POST /hold/event/1/seat/S1` | 401 90401 |

- Verdict: **P-3 is refuted.** No variant reached a protected handler without a key.
  - A `..` path skips the filter, but Spring MVC does not route it to a handler (404).
  - A regression test of these cases in partner is optional; it would pin this behavior if the routing configuration changes.

### M-3: mutation strength of the gateways (P-9)

- Method: Pitest with the `*Gateway` exclusion removed from `pom.xml`. The change was temporary and has been reverted.

**First runs: Pitest with the `unit` step.** Neither produced a measurement.
- Logs: `.build-logs/20261208-180906-unit.log` and `20261208-181454-unit.log`. A control run with the original `pom.xml` is in `20261208-181907-unit.log`.
- Pitest's green-suite precondition stopped journal and partner. The failing entry was a main class of a dependency module (`UserTokenHeader`, `TraceAmqpConfiguration`), reported at the engine level.
- Root cause, verified:
  - The `unit` step ends at the `test` phase. There the reactor dependencies are `target/classes` directories, and Pitest scans them as test roots: journal was sent 14 "test classes" instead of 5, partner 92 instead of 73.
  - Ending at `verify` (the `all` or `it` step) puts the dependencies on the classpath as jars, and the counts are right.
  - The "120000 ms" is not a real duration: coverage was calculated in 4 s.
  - **Run Pitest with the `all` or `it` step, never with `unit`.**

**Run that measured.** Step `it`, `-pl app/ticket-api,app/core-api -am -fae mutationCoverage`; log `.build-logs/20261208-183702-it.log`.
- No precondition failure.
- Test classes sent: journal 5, core-api 66, ticket-api 87.

| Module | Mutations | Killed | No coverage | Score |
|---|---|---|---|---|
| ticket-api | 212 | 204 | 7 | 96% |
| core-api | 105 | 95 | 8 | 90% |

Gateway classes:

| Class | Mutations | Undetected | Undetected detail |
|---|---|---|---|
| ticket-api `remote.PaymentGateway` | 21 | 0 | none |
| ticket-api `remote.SeatGateway` | 22 | 0 | none |
| ticket-api `reservation.PartnerGateway` | 7 | 7 | `getAllEvents` (lines 32, 36) and `getEvent` (lines 41, 43, 47); all `NO_COVERAGE` |
| core-api `BankCardGateway`, `DeviceGateway`, `PaymentGateway`, `TokenGateway`, `UserGateway` | 8 | 8 | one-line delegations to the repositories; all `NO_COVERAGE` |

**Verdict: P-9's risk scenario is refuted.**
- Every mutant of the payment and seat outcome rules is killed, including `PAY_REJECTIONS`.
- The undetected mutants sit in two places, neither of which decides a payment outcome:
  - ticket-api's partner event query, which has no unit test;
  - core-api's thin persistence delegates.
- Bringing `*Gateway` into the gate would need tests for those (about 15 mutants) and adds little.
- What remains of P-9 is a minor documentation item: state the exclusions in `CLAUDE.md`.
