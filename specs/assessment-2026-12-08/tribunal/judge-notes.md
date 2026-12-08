# Judge's notes

## Deviations from the plan

- 2026-12-08 17:45: the agent type `tribunal-reviewer` (`.claude/agents/tribunal-reviewer.md`) was created during the session, and Claude Code loads agent definitions only at start ("Agent type 'tribunal-reviewer' not found"). The reviewers run as the built-in `Plan` type (no Edit, Write or Agent tool) with model `sonnet`. `Plan` has Bash, so the read-only rule ("only Read, Grep and Glob") is enforced by the prompt, not by the tools. The definition file stays for a later run in a new session.

## Anonymization key (not shown to the agents)

- Brief A = advocate (defense); Brief B = prosecutor.
- Order per juror: J1 A then B; J2 B then A; J3 A then B.
