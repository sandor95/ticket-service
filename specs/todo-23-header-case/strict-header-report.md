# T-23 revision (ADR-0013): implementation report

Record of the execution of [strict-header-brief.md](strict-header-brief.md) on branch `feature/todo-23-27-28-29`, 2026-12-08. Section numbers refer to the brief.

## 1. Commits

| WP | Commit | Content | Build (6.1) |
|---|---|---|---|
| 1 | `9817956` | `UserTokenHeader` (`lib/common`) and `UserTokenHeaderTest` (8 cases) | red: 4 of 8 failed on the skeleton (`.build-logs/20261208-140236-unit.log`); green: `check unit -pl lib/common -am`, 41 tests, `UserTokenHeader` 19 of 19 lines and 12 of 12 branches covered |
| 2 | `1f2d4f6` | the eight methods take `HttpServletRequest` and read the token through `UserTokenHeader`; main-api `TokenValidationException.invalidToken()`; the contract tests of section 4.1 | red: exactly the 25 changed and new token-header cases failed, nothing else (`.build-logs/20261208-140446-unit.log`); green: `check unit it -pl lib/common,app/core-api,app/main-api,app/ticket-api -am`, 636 unit, 88 IT, JaCoCo met in common, core-api, main-api, ticket-api |
| 3 | `f839916` | `Api.reserveWithTokenHeaders`, `HeaderCaseSystemIT` `header1…` (capitalized, 401 10050) and `header2…` (repeated, 401 10051) | red: `header1` answered 200 with the main-api controllers of `49f3a40` (`.build-logs/20261208-141245-it.log`); `header2` answered 200 with those of `a4061fa` (`.build-logs/20261208-141600-it.log`); green: 2 of 2 (`.build-logs/20261208-141927-it.log`) |
| 4 | this commit | ADR-0013, frontend brief, AsciiDoc, knowledge note, T-25 plan, `TODO.md`, this report; also the T-23 validation corrections of `implementation-report.md` | `all`: see section 3 |

## 2. Behavior per endpoint

| Request | core-api `/token/validate` | core-api `/pay` | main-api (3 endpoints) | ticket-api (3 endpoints) |
|---|---|---|---|---|
| one `x-user-token` line | unchanged | unchanged | unchanged | unchanged |
| one line in another case | the service validates a `null` token: 200 `FAILURE` 10050 | 401 `pay-token-missing.json` | 401 `token-missing.json` | 401 10050 (`unauthorized-10050.json`, `reserve-unauthorized-10050.json`) |
| two or more lines, any case | 200 `token-invalid.json`, journaled, no validation | 401 `pay-token-invalid.json`, no validation, no payment | 401 `token-rejected.json`, journaled as `TOKEN_VALIDATION`, no call to core-api or ticket-api | 401 10051 (`unauthorized-10051.json`, `reserve-unauthorized-10051.json`), journaled as `TOKEN_VALIDATION` (`FAILURE`, 10051; added 2026-12-08, merge review M-2), no call to core-api |

The contract tests compare each body with the existing contract file; core-api's 10050 body of `/token/validate` has no contract file and is compared with an inline JSON.

## 3. Final checks (6.2)

| Item | Result |
|---|---|
| `ticket-build all` | green: 894 tests, 0 failures, 2 skipped (partner IT), `HeaderCaseSystemIT` 2 of 2 (`.build-logs/20261208-144540-all.log`). The two runs before it failed in partner ITs untouched by this change (section 4) |
| 1. Contract files | `git diff 49f3a40 -- ':(glob)**/src/test/resources/contract/**'` is empty |
| 2. Test changes | against `49f3a40`: 7 files, 252 insertions, 101 deletions; the deletions are the T-23 cases `shouldAcceptTokenHeaderWhateverItsCase*` (replaced by `shouldTreatNonLowerCaseTokenHeaderAsMissing*`), T-23's `HeaderCaseSystemIT` scenario and request helpers. Against `a4061fa` (before T-23), the only deleted test lines are the bodies of the request helpers `PaymentContractTest.performPay` and `ReservationContractTest.performReservation`, which now add the token headers in a loop; no assertion of the tests before T-23 changed. |
| 3. Reading | both greps for `@RequestHeader(name = X_USER_TOKEN` and `@RequestHeader Map` are empty; `UserTokenHeader.read` is used in the six controller classes |
| 4. Logging | the two `WARN` lines of `UserTokenHeader` log a count or a fixed text; no token value, no client-sent header name |
| 5. OpenAPI | main-api `/v3/api-docs` read by a temporary `OpenApiProbeIT` (removed): identical to the document before T-23 (`x-user-token` header parameter, no `required` field) |
| 6. Gates | `git diff 49f3a40 -- '*/pom.xml' pom.xml` is empty |

## 4. Deviations from the brief

- **WP1 red:** the first run stopped at Checkstyle (`AbbreviationAsWordInName` in two test names, "ABlank", "ADuplicate"); renamed, then the red run showed 4 failures. The 4 cases expecting `MISSING` passed on the skeleton, which returned `MISSING` for everything.
- **main-api's duplicate exception:** `TokenValidationException.invalidToken()` instead of a constant per controller, so both controllers use a method reference.
- **ticket-api `partnerquery.EventQueryController`:** one private `tokenOf(request)` serves both methods; the other controllers have one method each.
- **The red runs of WP3** built main-api with older controllers checked out into the working tree for that run only (`49f3a40` for `header1`, `a4061fa` for `header2`); they were restored from `HEAD` afterwards.

- **Two red `all` runs from the environment:** `.build-logs/20261208-142308-all.log` and `20261208-142751-all.log` failed in `SeatHoldScenarioIT.s18ExpiryJobFirst…`; a targeted run with ShedLock `DEBUG` (`.build-logs/20261208-143234-it.log`) failed `HoldExpiryTwoInstancesIT.shouldLogEachRoundWithItsOwnTraceId` instead. In both, ShedLock logged "Not executing 'partner-hold-expiry'. It's locked." right after the lock was released with `lockAtLeastFor=PT0S`. The Docker VM clock stepped back up to 1.27 s within 20 s (measured in a container), so `LOCK_UNTIL <= UTC_TIMESTAMP(3)` stayed false for that long. After the user restarted WSL and Docker, `all` was green; a 0.71 s step was still measured, so these ITs can fail again on this machine.

## 5. Open

- The Pitest run (the user's).
- The core-api and ticket-api OpenAPI documents were not compared; they follow the same mechanism as main-api's.
- The partner ShedLock ITs depend on a monotonic database clock; a Docker VM clock step makes them fail (section 4). Not tracked in `TODO.md`.
