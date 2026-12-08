# 0013. User token header: lower-case name, one line

- Status: accepted (user, 2026-12-08)
- Date: 2026-12-08
- Door: two-way (code and tests only; relaxing the rule later accepts more requests and breaks no caller)

## Context

core-api, main-api and ticket-api read the user token from the `x-user-token` header. Until T-23 they read it from a `@RequestHeader Map`, which is case-sensitive, so `X-User-Token` answered 401 10050. T-23 (2026-12-08) switched to `@RequestHeader String`, which matches the name case-insensitively, as RFC 9110 (5.1) defines header names, and joins repeated lines with a comma.

After the T-23 validation the user decided that only the lower-case name is accepted and that a repeated header makes the request invalid. Record: [specs/todo-23-header-case/strict-header-brief.md](../todo-23-header-case/strict-header-brief.md).

## Decision

- Only a header line named exactly `x-user-token` is read. A line in any other case is treated as absent: the endpoint's token-missing answer (10050).
- Two or more lines whose name matches `x-user-token` in any case make the request invalid: the endpoint's token-invalid answer (10051), decided by the service itself, without a call to core-api or a database lookup.
- Every controller reads the token through `hu.otp.ticket.service.UserTokenHeader.read(HttpServletRequest)` (`lib/common`), never through `@RequestHeader`.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| Case-insensitive name, as RFC 9110 (T-23 as delivered) | standard behavior; every HTTP client works | a capitalizing client is accepted, which the user does not want; repeated lines are joined into one invalid value by accident, not by rule |
| Lower-case name, one line (chosen) | one exact spelling; ambiguous requests rejected explicitly | departs from RFC 9110; clients that capitalize header names get 10050 |
| A servlet filter rejecting other cases for every service | one place | the answer body differs per endpoint (core-api `/token/validate` answers 200 `FAILURE`), so a filter would have to know each endpoint's contract |

## Consequences

- Clients that capitalize header names (Python `urllib` sends `X-user-token`, some HTTP libraries do the same) get 401 10050 and must send the name in lower case.
- The outcome depends on the transport: over HTTP/2 every name is lower case, and a proxy that lowercases names makes `X-User-Token` acceptable. Only a direct HTTP/1.1 client sees the rejection.
- T-25 (contract-first): generated interfaces declare header parameters as `@RequestHeader`, which would read the name case-insensitively again. The provider steps must keep `UserTokenHeader`.
- Other headers (`x-trace-id`, partner's `x-api-name`, `x-api-key`, `x-transaction-id`) keep their case-insensitive reading.
- Rollback: return to `@RequestHeader String` (the T-23 commit `813f5da`).

## Verification

- `UserTokenHeaderTest` (`lib/common`): every rule, 100% line and branch coverage.
- Contract tests per endpoint: `shouldTreatNonLowerCaseTokenHeaderAsMissing*`, `shouldRejectRepeatedTokenHeaderAsInvalid*`.
- `HeaderCaseSystemIT` on a real Tomcat: `X-User-Token` answers 401 10050, a repeated header 401 10051.
- `grep -rn "@RequestHeader(name = X_USER_TOKEN\|@RequestHeader Map" app/*/src/main` is empty.
