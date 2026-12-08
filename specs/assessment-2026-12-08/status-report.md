# Project status assessment, 2026-12-08

- Scope: the state of `master` after the merge of `feature/todo-23-27-28-29`, with the emphasis on **future work**. Delivered plans are only checked for leftovers.
- Method: read-only review of `TODO.md`, `specs/`, `knowledge/`, `docs/`, the merge review `temp/review-feature-todo-23-27-28-29.md` (untracked, written by the user) and the build logs. **No build and no test was run for this report**; the build facts come from existing logs.
- Evidence labels: **verified** (checked in a file, a log or git), **inferred** (derived, not checked), **open** (needs a decision or a measurement).
- Severity: blocker, major, minor, nit.

## 1. Current state

| Item | State | Evidence | Label |
|---|---|---|---|
| Git | `master` = `origin/master` = `1092cc6`; `feature/todo-23-27-28-29` merged by fast-forward at 17:16-17:19; the four fix commits of the afternoon (`07aa139`, `5a84391`, `90efe4a`, `1092cc6`) are on `master`. Only `temp/` is untracked. | `git reflog`, `git status` | verified |
| Build | `ticket-build all` with Pitest on `1092cc6`: `BUILD SUCCESS`; system tests 33 of 33. | `.build-logs/20261208-164616-all.log` (17:05) | verified |
| Pitest | trace 28/28, common 31/31, journal 1/1, core-api 95/97, partner 99/100, journal-api 1/1, ticket-api 161/162, main-api 7/7; every module at or above 97%. | same log | verified |
| Tests | 1065 tests (730 unit, 335 IT), 2 skipped by `@Disabled`. | review chapter 0 | taken from the review, not recounted |
| Environment | The Docker VM clock steps back: 1.27 s and 0.71 s measured within 20 s windows on 2026-12-08, also after a WSL restart. It made the partner ShedLock ITs and the token-expiry system test `s15` fail intermittently. | measurement in this session; `specs/todo-23-header-case/strict-header-report.md` section 4; review p-1 | verified (measurement), inferred (cause of `s15`) |

Delivered on `master`: FEAT-01 (hold, pay, confirm), T-23 with its ADR-0013 revision, T-27 (MapStruct), T-28 (trace id), T-29 steps 1 to 10 (`BigDecimal`, expand migrations, CHECK gate), and the merge review fixes B-1, M-1 (documentation only), m-2, m-3.

## 2. Documentation drift that misleads future work

| ID | Severity | Finding | Evidence | Label |
|---|---|---|---|---|
| D-1 | major | The T-25 plan (version 6, draft) describes the code of 2026-12-04 in its section 2 "Current state". Since then MapStruct mappers, decimal amounts, the trace filter and interceptors, `UserTokenHeader` and `ErrorCodeResponseDTO` changed the boundaries the plan generates against. Version 6 is not validated (`validation.md` ends with the validation of version 5); its ADR is not written; its spike (items a to j) has not run. | `specs/todo-25-contract-first/plan.md:3-11`, `:42`, `:282-300`; `specs/todo-25-contract-first/validation.md:100` | verified |
| D-2 | minor | `TODO.md` statuses: T-27 and T-29 are `open` although delivered; T-27 now meets its "Done when" (green `all` with Pitest), T-29 only lacks step 11 (the gate release). The introduction still describes the review of 2026-12-02 and its test counts. | `TODO.md:3`, `:34`, `:36`, `:314`, `:369` | verified |
| D-3 | minor | The token-expiry clock mix (review p-1) and the Docker VM clock steps are recorded nowhere in `TODO.md` or `knowledge/environment/`. | `TODO.md` T-31; `knowledge/environment/local-toolchain.md` | verified |
| D-4 | minor | The frontend brief describes the backend "on branch `feature/todo-23-27-28-29`", which is now `master`. | `docs/frontend/frontend-brief.md:3` | verified |
| D-5 | nit | The swagger diff of T-29 WP7 is recorded only in the body of commit `90efe4a`, not in a T-29 spec file. | `git show 90efe4a` | verified |

## 3. Open work

### 3.1 Leftovers of the merge review (on `master`)

| ID | Severity | Item | Next step | Label |
|---|---|---|---|---|
| M-2 | major | ticket-api writes no journal entry for a repeated `x-user-token`; the strict-header brief asks for the same journal path as the invalid case. | Decision: fix, or record as a deliberate deviation in ADR-0013. | open |
| m-1 | minor | ticket-api copies the partner seat price without `MoneyRules.normalize` (D29-6). | Small local fix. | verified by the review |
| m-4, m-5 | minor | Scale-sensitive `BigDecimal` asserts and pre-normalized stubs cannot catch a scale defect. | Test changes. | verified by the review |
| m-6 | minor | The trace summary line logs `status 200` when an exception leaves the chain. | Code and test. | verified by the review |
| m-7 to m-14, n-1 to n-17 | minor, nit | Documentation and test gaps of T-23, T-27, T-28, T-29. | One batch. | taken from the review |

### 3.2 Small, independent fixes (`TODO.md`)

| ID | Severity | Item | Note |
|---|---|---|---|
| T-32 | minor (security) | partner logs the raw `x-api-name` (log injection). | Quick; check every log of an unvalidated header. |
| T-17 | minor | An unexpected partner answer in the pre-check answers 500, which main-api turns into a misleading 202. | Pairs with T-20. |
| T-20 | minor | A failed unlock replaces the decided answer. | Already decided by the product owner. |
| T-18 | minor | Every integrity violation of the `PENDING` insert reads as a repeated request. | Small. |
| T-21 | nit | Voided payment recorded as `payment rejected 10107`. | Small. |
| T-19 | minor | `SERIALIZABLE` lock insert may deadlock. | Measure first (parallel test), then decide. |
| T-24 | nit | Postman `Pay` ignores the variables; the default seat is sold. | Small. |
| T-26 | minor | Parallel `/pay` with one transaction id can answer 10110 for a debited payment. | Not reachable today; becomes urgent with any `/pay` retry. |

### 3.3 Large work that needs decisions

| ID | Severity | Item | Dependency | Label |
|---|---|---|---|---|
| T-30 | minor (provisional) | `/v1` paths; supersedes part of ADR-0008. | Must be decided before T-25 fixes the paths in the specifications. | open (product owner) |
| T-25 | critical | Contract-first OpenAPI for every REST API, generated clients, `ProblemDetail` errors. | Refresh and validate the plan (D-1), decide T-30, run the spike, write the ADR. | open |
| T-29 step 11 | one-way door | Gate release that drops the CHECK constraints. | Only after every environment runs the new version; what "every environment" means here is not defined. | open |
| T-31 | minor | Timing-sensitive system tests; extended by review p-1 and the Docker clock. | Worth doing before T-25, which needs many reliable `all` runs. | open |
| T-02 | major (deferred) | `release` needs `<scm>`. | none | deferred |

## 4. Recommended order

1. **Hygiene (about one session):** D-2, D-3, D-4; M-2 decision and fix; m-1.
2. **Quick fixes:** T-32; T-17 with T-20.
3. **Test reliability:** T-31 with p-1 and the Docker clock, so `all` is a trustworthy signal.
4. **T-25 preparation:** T-30 decision; refresh and validate the T-25 plan; spike; ADR.

## 5. Decisions for the user

1. M-2: fix, or a documented deviation in ADR-0013?
2. T-30: introduce `/v1` now, later as a new major path, or not at all? Confirm its severity.
3. T-29 gate: which environments must run the new version before step 11?

## 6. Limits of this report

- No build, test or Pitest was run for it; it relies on `.build-logs/20261208-164616-all.log`.
- The review's minor and nit findings were taken over without rechecking each one in the code.
- The cause of the `s15` failure (two clocks) is the review's hypothesis, not proven.
