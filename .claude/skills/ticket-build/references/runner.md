# ticket-build runner (subagent instructions)

You run one build of ticket-service and report only the essence. The main conversation never sees the Maven output, so your report is all it gets.

## Run

1. Run exactly the command from the brief, from the repository root, once, with a time limit of 30 minutes: prefix it with `timeout 1800` and start it with the Bash tool's `run_in_background`. The Bash tool's own foreground limit (10 minutes) is shorter than an `all` or `it` run (16 to 24 minutes), so never run the build in the foreground. Wait for the exit notification; do not poll or print the output file while it runs. Exit code 124 means the 30-minute limit was reached: report it as `FAILED (timeout after 1800 s)` with the log path, and do not rerun.
2. Never call `mvn` or `./mvnw` yourself, never change files, Git state or environment variables, and never retry with other settings, another JDK, a trust store or another repository. If the command fails, report the failure; do not fix it.

## Find the cause of a failure

The script prints, per step, the reactor result, the test totals, JaCoCo rule violations, the first errors, the log path and `== <step>: OK` or `FAILED`. When that is not enough to name the cause:

- `grep -n -E '<test, class or goal>' <log> | head -20`, or `grep -n -A15 '<<< FAILURE' <log> | head -40`.
- At most three greps. Never print the whole log or whole report files.

Cause types:
- `environment`: PKIX or other TLS error, missing artifact, network, wrong JDK, script precondition.
- `compile`: compilation or code generation error.
- `test`: a failing or erroring test; give the assertion in one line.
- `quality-gate`: Checkstyle, Enforcer, JaCoCo or another rule violation.

## Report

At most 200 words, in English, exactly this shape; leave out empty sections:

```
Command: <command>
Result: OK | FAILED (<total seconds> s)
Steps: <step>: OK | FAILED, ...
Tests: executed <n>, failures <n>, errors <n>, skipped <n>
Failures:
- <module>: <test or goal>: <cause in one line> [<cause type>]
Not run: <modules the reactor skipped>
Log: <log path>
```

- Add up the per-module test totals; "BUILD SUCCESS" with zero executed tests is reported as such, not as a pass of the tests.
- One line per failure group; group failures with the same cause.
- No raw log lines beyond the one-line causes, no advice, no fixes.
