# T-23 header case: implementation report

Record of the execution of [implementation-brief.md](implementation-brief.md) on branch `feature/todo-23-27-28-29`, 2026-12-08. Section numbers refer to the brief.

## 1. Commits

| WP | Commit | Content | Build (7.2) |
|---|---|---|---|
| 1-2 | `813f5da` | `@RequestHeader(name = X_USER_TOKEN, required = false) String token` in the eight methods, unused `Map` imports removed; cased-header cases in `TokenValidationContractTest` (`X-User-Token`, `X-USER-TOKEN`), `PaymentContractTest`, `MainApiContractTest` (three endpoints), `PartnerEventContractTest` (two endpoints), `ReservationContractTest` | `check unit it -pl app/core-api,app/main-api,app/ticket-api -am`: 612 unit, 89 IT (the temporary `OpenApiProbeIT` of item 5 among them), green; JaCoCo "All coverage checks have been met" in core-api, main-api, ticket-api |
| 3 | `4c72d79` | system-test `Api.reserveWithTokenHeader`, `HeaderCaseSystemIT.header1…` | `check it -pl app/main-api,app/system-test -am -Dit.test=HeaderCaseSystemIT`: 1 IT, green |
| 4 | this commit | frontend brief, `TODO.md` (T-23 done), this report | `all`: see section 3 |

## 2. Red runs before the fix (D23-3)

- **Contract tests** (`.build-logs/20261208-122519-unit.log` for core-api, `.build-logs/20261208-122748-unit.log` for main-api and ticket-api): all nine new cases failed, and no other test failed. The token reached the controller as `null`, so the mocks stubbed for the real token did not match:
  - core-api: `PaymentContractTest#shouldAcceptTokenHeaderWhateverItsCase` ("Argument(s) are different!" on `tokenValidator.validate`); `TokenValidationContractTest#shouldAcceptTokenHeaderWhateverItsCase[1]`, `[2]` (empty body: the mocked service answered `null` for a `null` token).
  - main-api: the listing case got an empty event list, the details case an empty body, the reservation case 500 (the unstubbed client answered `null`).
  - ticket-api: the three cases failed on "Argument(s) are different!" for `validateToken` and `validatePurchaseToken`.
- **System test** (`.build-logs/20261208-130942-it.log`): with the main-api controllers of `5f1de1d` built into the jar, `HeaderCaseSystemIT` answered 401 `{"success":false,"errorCode":10050}`. This proves that the JDK `HttpClient` sends `X-User-Token` in that case over HTTP/1.1 and that Tomcat 11.0.27 hands it to Spring unchanged.

## 3. Final checks (7.3)

| Item | Result |
|---|---|
| 1. `ticket-build all` | **Green by D23-5** (`.build-logs/20261208-132145-all.log`, 24:16 min): every module before system-test green, 0 failures: 715 unit tests and 122 IT (2 skipped, partner's `@Disabled` `EventQueryControllerIT`); JaCoCo "All coverage checks have been met" in every module with counted code; 0 Checkstyle violations, no Enforcer violation. System test: 32 run, `HeaderCaseSystemIT` passed (6.0 s), one failure: `InstanceSystemIT.s22` with T-31's signature. Its service logs (`app/system-test/target/system-logs`, trace id `303a53ce-9e18-4023-9ec3-3ba2561198b9`): core-api received the payment at 13:39:31.392 and stored it as `PAID` at 13:39:32.859 (1.47 s); ticket-api answered 202 / 20999 at 13:39:32.905, after its 1500 ms scenario read timeout. The token check of the same call (lower-case header, as in every scenario except `HeaderCaseSystemIT`) succeeded in 33 ms, so the failure is not related to T-23. Recorded under T-31 in `TODO.md`. No "Flakes" or "Run N:" line, no test passed only on a rerun. |
| 2. Contract files | `git diff a4061fa -- ':(glob)**/src/test/resources/contract/**'` is empty |
| 3. Test changes | `git diff a4061fa --stat -- '*Test.java' '*IT.java'`: 6 files, 165 insertions, 3 deletions. The 3 deleted lines are `.header(USER_TOKEN_HEADER, USER_TOKEN)` in the request helpers of `PaymentContractTest`, `MainApiContractTest` and `ReservationContractTest`, which now take the header name as a parameter; the existing callers pass `USER_TOKEN_HEADER`. No assertion changed. |
| 4. No map left | both greps over `app/*/src/main` are empty |
| 5. OpenAPI | main-api `/v3/api-docs`, read by a temporary `OpenApiProbeIT` (removed before the commit) on the code before and after the fix. Before: `{"name":"x-user-token","in":"header","description":"User token","content":{"*/*":{"schema":{"type":"string"}}}}` on `/events/all`, `/events/{id}/details` and `/reservation`. After: the same, plus `"required":false`. That is the only difference in the whole document; `false` is the OpenAPI default, so the contract is unchanged. springdoc 3.1.1 merges the method parameter with the `@Operation` parameter, as section 2 of the brief expected. |
| 6. Gates | `git diff a4061fa -- '*/pom.xml' pom.xml` is empty |

## 4. Deviations from the brief

- **WP1 and WP2 in one commit**, as the brief says: WP1 alone would leave a red branch.
- **The first red run stopped at core-api** (the reactor stops at the first failing module); a second run with `-fae` on main-api and ticket-api produced their red results.
- **The `HeaderCaseSystemIT` red run** built the main-api jar from the controllers of `5f1de1d` checked out into the working tree for that run only; they were restored from `HEAD` afterwards.
- **AsciiDoc:** unchanged; it names the header (`x-user-token` instead of the task's `User-Token`) but states no case rule.
- **Environment:** the haiku build runner hit its usage limit once, and Docker Desktop was not running for one probe run; both runs were repeated after the cause was gone, no test was involved.

## 5. Open

- The Pitest run (the user's).
- **Duplicate `x-user-token` headers behave differently (validation of 2026-12-08):** the old `Map` resolver took `getHeader(name)`, the first value; `@RequestHeader String` takes `getHeaderValues(name)` and joins several values with a comma. A temporary `HeaderProbeTest` (`.build-logs/20261208-135309-unit.log`, removed afterwards) showed `first,second` for two `x-user-token` lines and for `x-user-token` plus `X-User-Token`; a blank header still arrives as `""`. Effect: a request that repeats the header now fails the token check (401 10051) instead of using the first value. The joined value is the HTTP field semantics (RFC 9110, 5.3); no client of the project sends the header twice. The brief left duplicates out of scope (4.2); no regular test pins either behavior. Decision open.
