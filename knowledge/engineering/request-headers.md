---
title: Reading request headers in controllers
date: 2026-12-08
status: decided
source: T-23 and its revision (specs/todo-23-header-case/, ADR-0013), spring-web 7.0.11 and Tomcat 11.0.27 bytecode
---

# Reading request headers in controllers

## The user token: ADR-0013

- Read `x-user-token` only through `UserTokenHeader.read(HttpServletRequest)` (`lib/common`). It accepts one line named exactly `x-user-token`; another case counts as missing (10050), two or more lines in any case as invalid (10051).
- Map the outcome with `tokenOr(...)`: pass the service's own invalid-token exception; a missing token arrives as `null` and takes the existing missing path. core-api `/token/validate` answers a duplicate with its `FAILURE` 10051 body, not with an exception.
- Never take the token as `@RequestHeader`: Spring matches the name case-insensitively and joins repeated lines with a comma, which is what ADR-0013 rules out. Keep the `@Operation` `@Parameter(name = X_USER_TOKEN, in = HEADER)` entry for the OpenAPI document; springdoc ignores the `HttpServletRequest` parameter.

## Other headers: how Spring and Tomcat behave

- `@RequestHeader(name) String` and `request.getHeader(name)` match the name case-insensitively (RFC 9110, 5.1). `@RequestHeader` joins repeated lines into `a,b`; `getHeader` returns the first line.
- `@RequestHeader Map<String, String>` is a plain `LinkedHashMap` keyed by the names as the client sent them: `map.get("x-…")` misses `X-…`. Use `HttpHeaders` if all headers are needed.
- Tomcat lists each name once, in the case of its first line (`getHeaderNames`), and matches values case-insensitively (`getHeaders`). Before 11.0.12 it lowercased HTTP/1.1 names; HTTP/2 names are always lower case.

## Tests

- MockMvc behaves like Tomcat here: it keeps the first line's name case and matches values case-insensitively, so contract tests cover case and repetition without a server. `.header(name, a).header(name, b)` sends two lines.
- On a real Tomcat, the JDK `HttpClient` sends the name in the given case over HTTP/1.1 and repeated `.header(...)` calls as separate lines (`HeaderCaseSystemIT`).
