# T-23 header case: implementation brief for a coding agent

- Status: implemented on 2026-12-08 (commits `813f5da`, `4c72d79`, `49f3a40`); record: [implementation-report.md](implementation-report.md)
- Date: 2026-12-08
- Source: [TODO.md T-23](../../TODO.md) (minor); extended to ticket-api by the FEAT-01 code review ([code-review.md](../feat-01-reservation/validation/code-review.md), line 263)
- Branch: `feature/todo-23-27-28-29`; base commit `a4061fa`
- Door: two-way. No contract file, no stored data and no client library changes; the change only accepts header spellings that are rejected today.

This brief is the work order. It reflects the code as of 2026-12-08, after T-27, T-28 and T-29 landed, and the user's answers of 2026-12-08.

## 1. Requirement

The user token header is accepted whatever the case of its name. A request with `X-User-Token`, `X-USER-TOKEN` or any other spelling of `x-user-token` behaves exactly like one with `x-user-token` today, in core-api, main-api and ticket-api. HTTP header names are case-insensitive (RFC 9110, section 5.1).

Today a client that sends `X-User-Token` (Python `urllib` does) gets 401 10050 "token missing", although it sent a valid token.

Nothing else changes: a missing token still answers 401 10050, an invalid one 401 10051, and every answer body stays byte-for-byte the same.

## 2. Cause (verified on 2026-12-08)

- The eight controller methods of section 4.1 take `@RequestHeader Map<String, String> headers` and call `headers.get(X_USER_TOKEN)` (`Const.X_USER_TOKEN = "x-user-token"`).
- **Spring Framework 7.0.11:** `RequestHeaderMapMethodArgumentResolver` fills a plain `LinkedHashMap` for a `Map` parameter, keyed by the names that `request.getHeaderNames()` returns (checked in the `spring-web-7.0.11.jar` bytecode). The lookup is therefore case-sensitive. For an `HttpHeaders` parameter it fills a case-insensitive `HttpHeaders`; a single `@RequestHeader("x-user-token")` parameter resolves through `request.getHeaderValues(name)`, which the Servlet API defines as case-insensitive (also checked in the bytecode).
- **Tomcat 11.0.12 and later** (the project runs 11.0.27) returns header names from `getHeaderNames()` in the case the client sent them over HTTP/1.1; earlier versions lowercased them, which hid the defect. Over HTTP/2 names are always lower case. Source: web research of 2026-12-08 (Tomcat PR 893 and the dev list; a secondary article of 2025-10).
- **springdoc 3.x** ignores `Map` and `HttpHeaders` parameters in the generated OpenAPI. It merges a `@RequestHeader` method parameter with an `@Operation(parameters = @Parameter(...))` entry of the same name into one parameter; the annotation's description and `in` win, and `required` comes from `@RequestHeader(required = false)`. Source: `GenericParameterService.mergeParameter` and `AbstractRequestService.isParamToIgnore` on the springdoc main branch (not the 3.1.1 tag; to be confirmed by the check in 7.3).

## 3. Decisions

| ID | Decision | Source |
|---|---|---|
| D23-1 | Each of the eight methods takes `@RequestHeader(name = X_USER_TOKEN, required = false) String token` instead of the map. `required = false` is mandatory: with the default `true`, a missing header raises `MissingRequestHeaderException` and changes the 401 10050 answer. | user, 2026-12-08 |
| D23-2 | The existing `@Parameter(name = X_USER_TOKEN, in = ParameterIn.HEADER, ...)` entries in the `@Operation` annotations stay unchanged; springdoc merges them with the method parameter. | brief |
| D23-3 | Tests first: every new test case is written and run **before** the fix and must fail with 401 10050 (or the equivalent), then pass after it. This proves the tests reach the defect. | brief |
| D23-4 | Validation: contract tests in the three services, one new system-test scenario on real Tomcat, `ticket-build all`. No local JVM smoke test, no change to the local database. | user, 2026-12-08 |
| D23-5 | `ticket-build all` counts as green when every module before system-test is green, the new scenario passes, and the only failure is one of the known T-31 tests (`InstanceSystemIT.s22`, `s25`, `AbnormalStateSystemIT.s18`) with its evidence recorded. | taken over from T-28 (D28-8); the user may overrule |
| D23-6 | One commit per work package, English Conventional Commits, no trailer of any kind (no `Co-Authored-By`). No push. | user standing rule |
| D23-7 | No Pitest run (the user runs it). | user standing rule |

## 4. Scope

### 4.1 In scope: the eight methods

| Service | Class | Method | Line today |
|---|---|---|---|
| core-api | `core/api/payment/PaymentController` | `pay` | 84-87 |
| core-api | `core/api/tokenvalidation/TokenValidationController` | `validate` | 42-43 |
| main-api | `main/api/controller/EventQueryController` | `getAllEvents` | 43-46 |
| main-api | `main/api/controller/EventQueryController` | `getEvent` | 61-64 |
| main-api | `main/api/controller/ReservationController` | `reserve` | 60-65 |
| ticket-api | `ticket/api/partnerquery/EventQueryController` | `getAllEvents` | 45-47 |
| ticket-api | `ticket/api/partnerquery/EventQueryController` | `getEvent` | 62-65 |
| ticket-api | `ticket/api/reservation/ReservationController` | `reserve` | 65-73 |

In each: replace the parameter, use `token` where `headers.get(X_USER_TOKEN)` was read, and remove the then unused `java.util.Map` import (Checkstyle `UnusedImports` fails the build otherwise). Keep the parameter order and every other parameter unchanged. Run `grep -rn "@RequestHeader Map" app/*/src/main` afterwards: it must return nothing.

### 4.2 Out of scope

- **Headers already read case-insensitively:** partner `ApiKeyFilter` (`x-api-name`, `x-api-key` through `request.getHeader`), partner `SeatHoldController` (`@RequestHeader("x-api-name")`, `@RequestHeader("x-transaction-id")`), the T-28 filter (`x-trace-id`). Do not touch them.
- **Outbound clients:** the generated clients send `x-user-token` in lower case; unchanged.
- **The static `lib/*/swagger.json` files** and the client libraries: unchanged (T-25 replaces them).
- **T-25** (contract-first): its generated interfaces will take single `@RequestHeader` parameters too, so this change is in line with it; do not start T-25 work.
- **Duplicate headers** (two `x-user-token` lines): the map took the first value, and `@RequestHeader String` with two values is not specified by this brief. Do not add handling; if a test shows a behavior change, stop and ask.
- **Contract files** (`src/test/resources/contract/**`): no change. A contract file changes only with the user's approval.

## 5. Work packages

### WP1 Tests that show the defect (no production change)

- **core-api:**
  - `TokenValidationContractTest`: a parameterized case with the header names `X-User-Token` and `X-USER-TOKEN`, asserting the same answer as `shouldReturnSuccessWhenTokenIsValid` (status, body against the same contract file, `verify(validationService).validate(USER_ID, USER_TOKEN)`).
  - `PaymentContractTest`: one case with `X-User-Token` asserting the successful payment answer of the existing success case.
- **main-api** `MainApiContractTest`: one case each for `GET /events/all`, `GET /events/{id}/details` and `POST /reservation` with `X-User-Token`, asserting the existing success answers.
- **ticket-api:**
  - `PartnerEventContractTest`: one case each for the event list and the event details with `X-User-Token`, asserting the existing success answers and `verify(commonService).validateToken(USER_ID, USER_TOKEN)`.
  - `ReservationContractTest`: one case with `X-User-Token` asserting the existing success answer.
- **Rules:**
  - reuse the existing stubs, constants and contract files; a new case may share a private helper with the existing case, but no existing assertion changes;
  - the test method names say what is proven, for example `shouldAcceptTokenHeaderWhateverItsCase`;
  - Checkstyle: 130 characters per line, 20 lines per method, test methods included.
- **Run:** `check unit it -- -pl app/core-api,app/main-api,app/ticket-api -am`. Expected: **the new cases fail** (401 10050 or the mocked validation not called), every other test passes. Record the failing case names and their messages for the report. **Do not commit WP1 alone**: it would leave a red branch; it is committed together with WP2.

### WP2 The fix

- **Changes:** section 4.1.
- **Run:** `check unit it -- -pl app/core-api,app/main-api,app/ticket-api -am`. Every test passes, the new cases included; JaCoCo "All coverage checks have been met" in the three modules (the controllers fall under the existing `*Controller*` exclusion; no gate changes).
- **Commit** WP1 and WP2 together, for example `fix: read the user token header case-insensitively`.

### WP3 System-test scenario

- **Changes in `app/system-test`:**
  - `Api`: a way to send the reservation with a given token header name, for example `reserve(User user, long eventId, String tokenHeaderName)`, which sets the token under that name instead of `x-user-token`. Do not send both names.
  - A new class, for example `HeaderCaseSystemIT extends SystemTestSupport`, with one scenario: a purchase through main-api with `X-User-Token` answers 200 (`assertSuccess()`), the seat is sold to its transaction, and `invariants.assertAll()` holds. Name it `header1…`: `S1` to `S29` are FEAT-01 scenario numbers and `trace1`, `trace2` are T-28's.
  - Fresh test data as in `RequestFlowSystemIT.s1` (user U2000, event E2); `DATA.reset()` runs before each test.
- **Proof that the header case reaches Tomcat:** the JDK `HttpClient` of the system test talks HTTP/1.1 to the services (no h2c upgrade on Tomcat). Prove it rather than assume it: **run the scenario once against the code before the fix** (for example by temporarily running it on a checkout of `a4061fa`, or before WP2 if WP3 is done first) and record that it answered 401 10050. If it passes before the fix, the scenario does not reach the defect: stop and ask.
- **Run:** `check it -- -pl app/system-test -am -Dit.test=HeaderCaseSystemIT -Dfailsafe.failIfNoSpecifiedTests=false`. The containers use the service jars under `app/*/target`, so build the services first (the WP2 run does).
- **Commit:** for example `test(system-test): buy a seat with a capitalized token header`.

### WP4 Documentation, then final verification

- **`docs/frontend/frontend-brief.md`:**
  - section 4.5: remove the T-23 row;
  - the header rule in section 5 (line 132 today): the name is matched case-insensitively; keep recommending lower case in code;
  - the branch description in the first paragraph: add T-23 to the landed items.
- **AsciiDoc** (`docs/documentation/ticket_service_documentation.adoc`, Hungarian): only if it states a header-case rule today (`grep -n -i "x-user-token" ...`); otherwise no change.
- **`TODO.md`:** T-23 `done` in the table; a "Delivered on …" paragraph like T-28's, with the commits and a pointer to the report.
- **Report:** `specs/todo-23-header-case/implementation-report.md` (English), in the shape of `specs/todo-28-trace-id/implementation-report.md`: per WP the commit and the test counts; the WP1 and WP3 red runs with their messages; the results of 7.3; deviations; open items.
- Then the final checks of section 7.3.

## 6. Coding rules

- No Javadoc; comments only with `NOTE:`, `IMPORTANT:`, `TODO:` or `FIXME:`; no `@Autowired` on constructors that do not have it today.
- English identifiers, log texts and documents (the AsciiDoc and the Hungarian README stay Hungarian).
- Import order as in the existing files: static imports, `java`, then the others alphabetically.
- Quality gates (Checkstyle, Enforcer, JaCoCo 97%, Pitest 97%) are never weakened, and no exclusion is added.

## 7. Validation and test runs (no Pitest)

### 7.1 How to run builds

- Every Maven run goes through the `ticket-build` skill: `bash .claude/skills/ticket-build/scripts/build.sh --java-home C:/java/openjdk-25.0.2 --maven-repo C:/maven/repository2 <steps> [-- <maven args>]`. Never `mvn` or `./mvnw` directly, never `-s` or `-gs`, never `javax.net.ssl.*` arguments.
- Runs go to a haiku subagent with the prompt "Read .claude/skills/ticket-build/references/runner.md and follow it. Command: …". `all` takes 17 to 25 minutes: it runs in the background, and the subagent reports only after the `== all:` line.
- Never `cd` into a `target` directory while a build runs (`clean` fails on Windows). If a subagent dies, read `.build-logs/*.log`.
- A subagent's JaCoCo summary is not evidence: "Skipping JaCoCo execution due to missing execution data file" lines belong to aggregator POMs. Check "All coverage checks have been met" per module in the unit log yourself.

### 7.2 Runs per work package

| WP | Command (steps and arguments) | Expected |
|---|---|---|
| 1 | `check unit it -- -pl app/core-api,app/main-api,app/ticket-api -am` | only the new cases fail |
| 2 | same | all green |
| 3 | `check it -- -pl app/system-test -am -Dit.test=HeaderCaseSystemIT -Dfailsafe.failIfNoSpecifiedTests=false` | red before the fix, green after |
| 4 | `all` | green by D23-5 |

### 7.3 Final checks (after WP4)

1. **`ticket-build all`** is green by D23-5, and `HeaderCaseSystemIT` passed in that run. Report no-rerun evidence: no "Flakes" or "Run N:" line in the log.
2. **Contract files unchanged:** `git diff a4061fa -- ':(glob)**/src/test/resources/contract/**'` is empty.
3. **No assertion changed:** `git diff a4061fa -- '*Test.java' '*IT.java'` shows only new cases, new helpers and new classes. List any other change with its reason.
4. **No map left:** `grep -rn "@RequestHeader Map" app/*/src/main` and `grep -rn "headers.get(X_USER_TOKEN)" app/*/src/main` return nothing.
5. **OpenAPI unchanged in substance:** for one service (main-api is enough), compare the `x-user-token` parameter of `/reservation` in the springdoc output before and after the fix. A way that needs no running landscape: a temporary `@SpringBootTest` or the existing application IT reading `/v3/api-docs`, removed after use; or the generated document of the `all` run if one exists. Expected: exactly one `x-user-token` header parameter per operation, description "User token", `required` false. Record the two excerpts in the report. If the output has two parameters or `required: true`, stop and ask.
6. **No gate change:** `git diff a4061fa -- pom.xml app/pom.xml lib/pom.xml` is empty.

## 8. When to stop and ask

- A WP1 or WP3 test passes **before** the fix (it does not reach the defect).
- An existing test fails after the fix, or would need a changed assertion.
- A contract file would change.
- The OpenAPI check of 7.3 item 5 shows a second parameter or `required: true`.
- A gate fails, and only a new exclusion or a lower threshold would make it pass.
- An `all` failure outside D23-5, or a T-31 test failing in a way the T-31 analysis does not explain.
- T-25 lands on the branch before or during the work.
- An environment failure (Docker down, a missing artifact needing `--online`, a port in use).

## 9. Report at the end

Write `specs/todo-23-header-case/implementation-report.md` (section 5 WP4) and answer in the chat with a link to it, the commits, and one line each for open items and anything not verified.
