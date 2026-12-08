# T-23 revision: lower-case, single user token header — implementation brief

- Status: approved by the user on 2026-12-08; implemented, record: [strict-header-report.md](strict-header-report.md)
- Date: 2026-12-08
- Source: the user's decision of 2026-12-08 after the T-23 validation ([implementation-report.md](implementation-report.md) section 5): "only the lower-case version is accepted, only that may be read; if several `x-user-token` arrive, the request is invalid"
- Branch: `feature/todo-23-27-28-29`; base commit `49f3a40` (T-23 as delivered)
- Door: two-way (code and tests only; no contract file, no stored data, no client change). An ADR records the rule because it deliberately departs from RFC 9110.

This brief replaces the reading rule of [implementation-brief.md](implementation-brief.md) (D23-1). Everything else of T-23 stays: the eight methods, the red-first rule, the build rules, the stop conditions.

## 1. Requirement

| Request | Answer |
|---|---|
| exactly one header line named `x-user-token` (lower case) | as today: the token is validated |
| no such line, or the only line has another case (`X-User-Token`, `X-USER-TOKEN`, …) | the endpoint's existing **token-missing** answer (10050); the value is not read |
| two or more lines whose name matches `x-user-token` in any case, with equal or different values | the endpoint's existing **token-invalid** answer (10051) |

Per endpoint, the existing answers (the contract files do not change):

| Service | Endpoint | Missing (10050) | Invalid (10051) |
|---|---|---|---|
| core-api | `POST /token/validate/{userId}` | 200, `result: FAILURE`, `errorCode: 10050` (no contract file today) | 200, `token-invalid.json` |
| core-api | `POST /pay` | 401, `pay-token-missing.json` | 401, `pay-token-invalid.json` |
| main-api | `GET /events/all`, `GET /events/{id}/details`, `POST /reservation` | 401, `token-missing.json` | 401, `token-rejected.json` |
| ticket-api | `GET /partner/event/all`, `GET /partner/event/{id}`, `POST /reserve/...` | 401, 10050 (`ReservationError.TOKEN_MISSING`) | 401, 10051 (`ReservationError.TOKEN_INVALID`) |

The journal entries follow the same path as the existing missing and invalid cases of each endpoint.

## 2. Decisions

| ID | Decision | Source |
|---|---|---|
| D23R-1 | Only a header line named exactly `x-user-token` is read. A line in another case is treated as absent: 10050. | user, 2026-12-08 |
| D23R-2 | Two or more `x-user-token` lines, in any case, make the request invalid: 10051. | user, 2026-12-08 |
| D23R-3 | One reader in `lib/common`: `hu.otp.ticket.service.UserTokenHeader.read(HttpServletRequest)` returns one of three outcomes: `missing`, `token(value)`, `duplicate`. The eight methods take `HttpServletRequest` instead of the `@RequestHeader` parameter and map the outcome to their existing paths (section 4). | brief |
| D23R-4 | **Duplicates are rejected locally.** main-api and ticket-api answer 10051 without calling core-api; core-api answers 10051 without a database lookup. | brief |
| D23R-5 | A rejected or ignored header is logged at `WARN` without its value and without the header name the client sent: "User token header ignored: name not in lower case" and "User token header rejected: N lines". | brief |
| D23R-6 | ADR-0013 "User token header: lower-case name, one line" records the rule, its RFC 9110 departure and its consequences (section 7). | brief |
| D23R-7 | Tests first, as in T-23 (D23-3): each new or changed test fails on `49f3a40` before the change. | T-23 brief |
| D23R-8 | No Pitest run. `all` is accepted by the rule of D23-5. | T-23 brief, user |

## 3. Why the reader works on Tomcat 11.0.27 (verified in the bytecode, 2026-12-08)

- `getHeaders(name)` (Tomcat `ValuesEnumerator`) returns the values of every line whose name equals `name` ignoring case. Its size detects duplicates in any case.
- `getHeaderNames()` (Tomcat `NamesEnumerator`) returns each name once, in the case of its first line. With exactly one matching line, that name is the line's own name, so an exact `equals("x-user-token")` decides D23R-1.
- MockMvc's `MockHttpServletRequest` behaves the same way (case-insensitive values, the first name's case kept), so contract tests can cover both rules; the system test covers real Tomcat.
- Over HTTP/2 every header name is lower case, so such clients are always accepted. A proxy that lowercases names also makes `X-User-Token` acceptable. This is the transport dependence the ADR records.

## 4. Scope

### 4.1 Changes

- **`lib/common`:** `UserTokenHeader` (final class, static `read`) and its outcome type (a sealed interface or a record with an enum). Unit test with 100% line and branch coverage: no line, one lower-case line, one line in another case, two lower-case lines, a lower-case and an upper-case line, a blank value (returned as `token("")`, so the existing blank-token path still answers 10050).
- **The eight methods** (core-api `PaymentController.pay`, `TokenValidationController.validate`; main-api `EventQueryController.getAllEvents`, `getEvent`, `ReservationController.reserve`; ticket-api `partnerquery.EventQueryController.getAllEvents`, `getEvent`, `reservation.ReservationController.reserve`):
  - the `@RequestHeader(name = X_USER_TOKEN, required = false) String token` parameter becomes `HttpServletRequest request` at the same position;
  - `missing` → the existing path with a `null` token (as before T-23 for a missing header);
  - `token(value)` → the existing path with `value`;
  - `duplicate` → the endpoint's invalid answer: core-api `/pay` throws `TokenException(TokenError.EXPIRED_OR_INVALID)`; core-api `/token/validate` returns the same `TokenValidationResultDTO` (`FAILURE`, 10051) that `TokenValidationServiceImpl` builds for an invalid token, with its journal entry; main-api throws `TokenValidationException(10051)`; ticket-api throws `InvalidUserException(ReservationError.TOKEN_INVALID)`.
  - the `@Operation` `@Parameter(name = X_USER_TOKEN, in = HEADER, ...)` entries stay; springdoc ignores `HttpServletRequest`, so the OpenAPI output returns to its pre-T-23 form (one `x-user-token` parameter, no `required` field).
  - the mapping of the three outcomes lives in one private helper per controller class, not repeated per method (Checkstyle: 20 lines per method).
- **Tests changed by this decision** (they were added by T-23 in `813f5da`; no contract file is involved): the `shouldAcceptTokenHeaderWhateverItsCase*` cases become `shouldTreatNonLowerCaseTokenHeaderAsMissing*` and assert the endpoint's existing missing answer. List them in the report.
- **New tests per endpoint:** a duplicate with two lower-case lines and a duplicate with `x-user-token` plus `X-User-Token`, each asserting the endpoint's invalid answer against the existing contract file, and (main-api, ticket-api) that core-api is not called (`verifyNoInteractions` on the client or the validation service). The existing lower-case and missing cases stay unchanged.
- **System test:** `HeaderCaseSystemIT`:
  - `header1…` becomes "a purchase with `X-User-Token` is answered 401 10050 and stores nothing";
  - new `header2…`: a purchase with two `x-user-token` lines is answered 401 10051 and stores nothing (`Api` gets a variant that sends the header twice; the JDK `HttpClient` sends repeated `.header(...)` calls as separate lines).
- **Documentation:**
  - `docs/frontend/frontend-brief.md` 5.1: the name must be exactly `x-user-token` in lower case; another case answers 401 10050; a repeated header answers 401 10051; `fetch` and axios send the name as written.
  - `knowledge/engineering/request-headers.md`: the project rule (read the user token only through `UserTokenHeader`), keeping the general Spring and Tomcat facts.
  - `specs/adr/0013-…md` and its line in `specs/adr/README.md`.
  - `TODO.md` T-23: a "Revised on 2026-12-08" paragraph with the commits.
  - `specs/todo-25-contract-first/plan.md` §3 T-23: generated interfaces with a `@RequestHeader` parameter would read the header case-insensitively again; the T-25 provider steps must keep `UserTokenHeader` (for example hide the header parameter from the generated signature and read the request), and keep the cased and duplicate tests.
  - AsciiDoc: the main-api header row gets "csak kisbetűvel, egyszer"; nothing else.
  - A report: `specs/todo-23-header-case/strict-header-report.md`.

### 4.2 Out of scope

- partner's `x-api-name`, `x-api-key`, `x-transaction-id` and the trace id header keep their case-insensitive reading.
- The outbound clients already send `x-user-token` in lower case, once.
- No new error code, no contract file change.

## 5. Work packages

| WP | Content | Commit |
|---|---|---|
| 1 | `UserTokenHeader` with its unit test (red first: the test is written before the class body) | `feat(common): read the user token header only in lower case and once` |
| 2 | the changed and new contract tests, red on `49f3a40`; then the eight methods | `fix: accept only one lower-case user token header` |
| 3 | `HeaderCaseSystemIT` both scenarios, red with the jars of `49f3a40`, green after WP2 | `test(system-test): reject a capitalized or repeated token header` |
| 4 | documentation, ADR, report, final checks | `docs: record the strict user token header rule` |

## 6. Validation (no Pitest)

### 6.1 Builds, through the `ticket-build` skill and haiku subagents

| WP | Steps and arguments | Expected |
|---|---|---|
| 1 | `check unit -- -pl lib/common -am` | green; `UserTokenHeader` 100% line and branch in `lib/common/target/reports/jacoco/jacoco.csv` (or the module's report path) |
| 2 red | `unit -- -pl app/core-api,app/main-api,app/ticket-api -am -fae` on the tests before the controller change | exactly the changed and new token-header cases fail |
| 2 green | `check unit it -- -pl lib/common,app/core-api,app/main-api,app/ticket-api -am` | green, JaCoCo met in every module |
| 3 | `it -- -pl app/main-api,app/system-test -am -Dit.test=HeaderCaseSystemIT -Dfailsafe.failIfNoSpecifiedTests=false`: red for `header1` with the main-api controllers of `49f3a40` (answers 200); red for `header2` with those of `a4061fa` (the pre-T-23 `Map` took the first line and answers 200; `49f3a40` already answers 10051 by accident, because Spring joins the two values with a comma); green after WP2 | green: 401 10050 and 401 10051, nothing stored |
| 4 | `all` | green by D23-5 |

### 6.2 Final checks

1. `git diff 49f3a40 -- ':(glob)**/src/test/resources/contract/**'` is empty.
2. `git diff 49f3a40 -- '*Test.java' '*IT.java'`: only the T-23 cased cases changed (listed in the report), everything else added.
3. `grep -rn "@RequestHeader(name = X_USER_TOKEN\|@RequestHeader Map" app/*/src/main` is empty; `grep -rn "UserTokenHeader.read" app/*/src/main` shows the three services.
4. No token value and no client-sent header name in a log line: `grep -rn "UserTokenHeader" -A3` of the `WARN` calls.
5. main-api OpenAPI: one `x-user-token` header parameter per operation, as before T-23 (a temporary probe IT as in T-23, removed afterwards).
6. `git diff 49f3a40 -- '*/pom.xml' pom.xml` shows at most a `lib/common` test dependency, no gate change.

## 7. ADR-0013 content (outline)

- Context: T-23 made the token header case-insensitive (RFC 9110, 5.1); the user decided on 2026-12-08 that only the lower-case name is accepted and a repeated header is invalid.
- Decision: section 1 and D23R-1 to D23R-4.
- Consequences: clients that capitalize header names (Python `urllib`, some HTTP libraries) get 10050; the result depends on the transport (HTTP/2 and lowercasing proxies always pass); T-25's generated interfaces must not read the header through `@RequestHeader`; a later relaxation is a two-way change.

## 8. Stop and ask

- A contract file or an assertion outside the T-23 cased cases would change.
- An endpoint's duplicate answer cannot be made byte-equal to its existing invalid answer, or its journal entry differs from the invalid case.
- The WP3 red run does not fail, or the green run shows another status.
- springdoc lists `HttpServletRequest` or loses the `x-user-token` parameter.
- An `all` failure outside D23-5.

## 9. Open points for the user

- **core-api `/token/validate`** answers an invalid token with **200** and `result: FAILURE`, `errorCode: 10051` (its contract file `token-invalid.json`), not 401. The brief keeps that shape for a duplicate there, reading "401 10051" as "the endpoint's invalid-token answer". The callers (main-api, ticket-api) turn it into 401 10051.
